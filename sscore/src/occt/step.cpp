// Step 8.5: STEP export. Each body: B-rep recovered from its mesh (brep.cpp); if that fails, a faceted solid made of its
// triangles. All bodies go into one STEP file, AP242, millimetres, one product (named) per body.
#include "ss_step.h"
#include "ss_brep.h"
#include "brep_internal.hpp"

#include <chrono>
#include <cmath>
#include <cstdio>
#include <string>
#include <vector>

#include <BRepBndLib.hxx>
#include <BRepBuilderAPI_MakeFace.hxx>
#include <BRepBuilderAPI_MakePolygon.hxx>
#include <BRepBuilderAPI_MakeSolid.hxx>
#include <BRepBuilderAPI_Sewing.hxx>
#include <BRepGProp.hxx>
#include <Bnd_Box.hxx>
#include <GProp_GProps.hxx>
#include <IFSelect_ReturnStatus.hxx>
#include <Interface_Static.hxx>
#include <STEPControl_Reader.hxx>
#include <STEPControl_StepModelType.hxx>
#include <STEPControl_Writer.hxx>
#include <ShapeFix_Solid.hxx>
#include <Standard_Failure.hxx>
#include <TColStd_SequenceOfAsciiString.hxx>
#include <TopExp_Explorer.hxx>
#include <TopoDS.hxx>
#include <TopoDS_Shell.hxx>
#include <TopoDS_Solid.hxx>
#include <gp_Pnt.hxx>

namespace {
using Clock = std::chrono::steady_clock;

void say(char *err, int cap, const std::string &text) {
    if (err && cap > 0) std::snprintf(err, cap, "%s", text.c_str());
}

// a closed body as a solid of flat triangles (the fallback when its faces cannot be recovered); null shape on failure
TopoDS_Shape facetedSolid(const ss_mesh *m) {
    double *vp = nullptr;
    int *tv = nullptr, nv = 0, nt = 0;
    if (!ss_mesh_encode(m, &vp, &nv, &tv, &nt) || nt == 0) {
        ss_free(vp);
        ss_free(tv);
        return TopoDS_Shape();
    }
    double lo[3] = {1e300, 1e300, 1e300}, hi[3] = {-1e300, -1e300, -1e300};
    for (int i = 0; i < nv; ++i)
        for (int k = 0; k < 3; ++k) { lo[k] = std::fmin(lo[k], vp[3 * i + k]); hi[k] = std::fmax(hi[k], vp[3 * i + k]); }
    const double diag = std::sqrt((hi[0] - lo[0]) * (hi[0] - lo[0]) + (hi[1] - lo[1]) * (hi[1] - lo[1]) + (hi[2] - lo[2]) * (hi[2] - lo[2]));
    BRepBuilderAPI_Sewing sew(std::fmax(1e-6, diag * 1e-7));
    for (int t = 0; t < nt; ++t) {
        const double *a = vp + 3 * tv[3 * t], *b = vp + 3 * tv[3 * t + 1], *c = vp + 3 * tv[3 * t + 2];
        const double ux = b[0] - a[0], uy = b[1] - a[1], uz = b[2] - a[2], wx = c[0] - a[0], wy = c[1] - a[1], wz = c[2] - a[2];
        const double cx = uy * wz - uz * wy, cy = uz * wx - ux * wz, cz = ux * wy - uy * wx;
        if (std::sqrt(cx * cx + cy * cy + cz * cz) < 1e-14) continue;
        BRepBuilderAPI_MakePolygon poly(gp_Pnt(a[0], a[1], a[2]), gp_Pnt(b[0], b[1], b[2]), gp_Pnt(c[0], c[1], c[2]), true);
        BRepBuilderAPI_MakeFace mf(poly.Wire(), true);
        if (mf.IsDone()) sew.Add(mf.Face());
    }
    ss_free(vp);
    ss_free(tv);
    sew.Perform();
    TopoDS_Shape sewn = sew.SewedShape();
    TopoDS_Shell shell;
    int shells = 0;
    if (sewn.ShapeType() == TopAbs_SHELL) { shell = TopoDS::Shell(sewn); shells = 1; }
    else for (TopExp_Explorer ex(sewn, TopAbs_SHELL); ex.More(); ex.Next()) { shell = TopoDS::Shell(ex.Current()); ++shells; }
    if (shells != 1) return TopoDS_Shape();
    BRepBuilderAPI_MakeSolid ms(shell);
    if (!ms.IsDone()) return TopoDS_Shape();
    ShapeFix_Solid fix(ms.Solid());
    fix.Perform();
    TopoDS_Shape solid = fix.Solid();
    GProp_GProps gp;
    BRepGProp::VolumeProperties(solid, gp);
    if (gp.Mass() < 0) solid.Reverse();
    return solid;
}
} // namespace

extern "C" int ss_step_write(const ss_mesh *const *meshes, const char *const *names, int n, const char *path, int time_limit_ms,
                             ss_cancel *cancel, ss_step_report *rep, char *err, int cap) {
    const auto t0 = Clock::now();
    ss_step_report local{};
    if (!rep) rep = &local;
    *rep = ss_step_report{};
    rep->bodies = n;
    say(err, cap, "");
    if (!meshes || n <= 0) { say(err, cap, "Nothing to export yet"); return 1; }
    if (!path || !*path) { say(err, cap, "No file to write to"); return 1; }
    const auto deadline = t0 + std::chrono::milliseconds(time_limit_ms > 0 ? time_limit_ms : 60000);
    try {
        STEPControl_Writer writer;  // its constructor loads the STEP controller, so the parameters below exist
        Interface_Static::SetIVal("write.step.schema", 5);          // 5 = AP242 (DIS)
        Interface_Static::SetCVal("write.step.unit", "MM");
        Interface_Static::SetIVal("write.surfacecurve.mode", 1);
        for (int i = 0; i < n; ++i) {
            if (ss_cancel_requested(cancel)) { say(err, cap, "STEP export cancelled"); return 2; }
            if (Clock::now() > deadline) { say(err, cap, "STEP export took too long; nothing was saved"); return 3; }
            const std::string name = names && names[i] && *names[i] ? names[i] : "Body " + std::to_string(i + 1);
            TopoDS_Shape shape;
            ss_brep_report br{};
            ss_brep *b = meshes[i] ? ss_brep_from_mesh(meshes[i], &br) : nullptr;
            if (b && br.free_edges == 0 && !b->solid.IsNull()) { shape = b->solid; ++rep->exact; }
            ss_brep_free(b);
            if (shape.IsNull() && meshes[i]) {
                shape = facetedSolid(meshes[i]);
                if (!shape.IsNull()) ++rep->faceted;
            }
            if (shape.IsNull()) { say(err, cap, "Could not export " + name + ": it is not a closed solid"); return 4; }
            Interface_Static::SetCVal("write.step.product.name", name.c_str());
            if (writer.Transfer(shape, STEPControl_AsIs) != IFSelect_RetDone) {
                say(err, cap, "Could not export " + name + " (STEP transfer failed)");
                return 5;
            }
        }
        const std::string tmp = std::string(path) + ".part";
        if (writer.Write(tmp.c_str()) != IFSelect_RetDone) {
            std::remove(tmp.c_str());
            say(err, cap, "Could not write the STEP file");
            return 6;
        }
        std::remove(path);
        if (std::rename(tmp.c_str(), path) != 0) {
            std::remove(tmp.c_str());
            say(err, cap, "Could not write the STEP file");
            return 6;
        }
    } catch (const Standard_Failure &e) {
        say(err, cap, std::string("STEP export failed: ") + e.GetMessageString());
        return 7;
    }
    rep->ms = std::chrono::duration<double, std::milli>(Clock::now() - t0).count();
    return 0;
}

extern "C" int ss_step_read_info(const char *path, int *solids, double *volume, double bbox[6], char *unit, int unit_cap,
                                 char *err, int cap) {
    try {
        STEPControl_Reader reader;
        if (reader.ReadFile(path) != IFSelect_RetDone) { say(err, cap, "not a readable STEP file"); return 1; }
        if (unit && unit_cap > 0) {
            TColStd_SequenceOfAsciiString len, ang, sol;
            reader.FileUnits(len, ang, sol);
            std::snprintf(unit, unit_cap, "%s", len.IsEmpty() ? "" : len.First().ToCString());
        }
        reader.TransferRoots();
        TopoDS_Shape all = reader.OneShape();
        int count = 0;
        double vol = 0;
        for (TopExp_Explorer ex(all, TopAbs_SOLID); ex.More(); ex.Next()) {
            ++count;
            GProp_GProps gp;
            BRepGProp::VolumeProperties(ex.Current(), gp);
            vol += std::fabs(gp.Mass());
        }
        if (solids) *solids = count;
        if (volume) *volume = vol;
        if (bbox) {
            Bnd_Box box;
            BRepBndLib::AddOptimal(all, box, false, false);
            if (box.IsVoid()) for (int k = 0; k < 6; ++k) bbox[k] = 0;
            else box.Get(bbox[0], bbox[1], bbox[2], bbox[3], bbox[4], bbox[5]);
        }
    } catch (const Standard_Failure &e) {
        say(err, cap, std::string("OCCT: ") + e.GetMessageString());
        return 2;
    }
    return 0;
}
