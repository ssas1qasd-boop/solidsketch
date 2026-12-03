// Step 8.5: STEP export (AP214, mm). See ss_step.h.
#include "ss_step.h"
#include "ss_brep.h"
#include "brep_internal.hpp"

#include <cmath>
#include <algorithm>
#include <cstdio>
#include <cstring>
#include <vector>

#include <BRepBndLib.hxx>
#include <BRepBuilderAPI_MakePolygon.hxx>
#include <BRepBuilderAPI_MakeFace.hxx>
#include <BRepBuilderAPI_MakeSolid.hxx>
#include <BRepBuilderAPI_Sewing.hxx>
#include <BRepGProp.hxx>
#include <BRepLib.hxx>
#include <Bnd_Box.hxx>
#include <GProp_GProps.hxx>
#include <Interface_Static.hxx>
#include <STEPControl_Reader.hxx>
#include <STEPControl_StepModelType.hxx>
#include <STEPControl_Writer.hxx>
#include <Standard_Failure.hxx>
#include <TopExp_Explorer.hxx>
#include <TopoDS.hxx>
#include <TopoDS_Shell.hxx>
#include <TopoDS_Solid.hxx>
#include <gp_Pnt.hxx>

struct ss_step {
    STEPControl_Writer writer;
    int bodies = 0;
    ss_cancel *cancel = nullptr;  // M8 gap 4 (ss_step_set_cancel)
};

namespace {
void say(char *err, int cap, const char *s) { if (err && cap > 0) std::snprintf(err, static_cast<std::size_t>(cap), "%s", s); }

double volume_of(const TopoDS_Shape &s) {
    GProp_GProps p;
    BRepGProp::VolumeProperties(s, p);
    return p.Mass();
}

// every triangle a planar face, sewn into a closed shell and made a solid (the fallback when the recovery fails)
TopoDS_Shape faceted_solid(const ss_mesh *m, int *tris) {
    double *vp = nullptr;
    int *tv = nullptr, nv = 0, nt = 0;
    if (!ss_mesh_encode(m, &vp, &nv, &tv, &nt)) return {};
    BRepBuilderAPI_Sewing sew(1e-6);
    for (int t = 0; t < nt; ++t) {
        if ((t & 255) == 0 && ss_brep_cancelled()) break;
        const int *f = tv + 3 * t;
        gp_Pnt a(vp[3 * f[0]], vp[3 * f[0] + 1], vp[3 * f[0] + 2]), b(vp[3 * f[1]], vp[3 * f[1] + 1], vp[3 * f[1] + 2]),
            c(vp[3 * f[2]], vp[3 * f[2] + 1], vp[3 * f[2] + 2]);
        if (a.Distance(b) < 1e-12 || b.Distance(c) < 1e-12 || c.Distance(a) < 1e-12) continue;
        BRepBuilderAPI_MakePolygon poly(a, b, c, Standard_True);
        if (!poly.IsDone()) continue;
        BRepBuilderAPI_MakeFace face(poly.Wire(), Standard_True);
        if (face.IsDone()) sew.Add(face.Face());
    }
    ss_free(vp);
    ss_free(tv);
    if (tris) *tris = nt;
    { Handle(SsCancelWatch) w = new SsCancelWatch; sew.Perform(w->Start()); }
    if (ss_brep_cancelled()) return {};
    TopoDS_Shape sewed = sew.SewedShape();
    for (TopExp_Explorer e(sewed, TopAbs_SHELL); e.More(); e.Next()) {
        BRepBuilderAPI_MakeSolid ms(TopoDS::Shell(e.Current()));
        if (!ms.IsDone()) return {};
        TopoDS_Solid solid = ms.Solid();
        BRepLib::OrientClosedSolid(solid);
        return solid;
    }
    return {};
}
} // namespace

extern "C" ss_step *ss_step_new(void) {
    try {
        ss_step *s = new ss_step();
        Interface_Static::SetCVal("write.step.schema", "AP214IS");  // owner: AP214 (docs/M8-PLAN.md)
        Interface_Static::SetCVal("write.step.unit", "MM");
        Interface_Static::SetCVal("xstep.cascade.unit", "MM");
        return s;
    } catch (...) {
        return nullptr;
    }
}

extern "C" void ss_step_free(ss_step *s) { delete s; }

extern "C" void ss_step_set_cancel(ss_step *s, ss_cancel *c) { if (s) s->cancel = c; }

extern "C" int ss_step_add(ss_step *s, const ss_mesh *m, ss_step_body *b) {
    ss_step_body local;
    if (!b) b = &local;
    std::memset(b, 0, sizeof *b);
    if (!s || !m) { say(b->err, sizeof b->err, "No body"); return 0; }
    b->volume_mesh = ss_mesh_volume(m);
    SsCancelScope scope(s->cancel);
    if (ss_brep_cancelled()) { say(b->err, sizeof b->err, "Cancelled"); return 0; }
    try {
        TopoDS_Shape solid;
        ss_brep_report rep;
        ss_brep *br = ss_brep_from_mesh(m, &rep);
        if (br && rep.valid && rep.free_edges == 0) {
            solid = br->solid;
            b->true_faces = rep.planar + rep.cylinders + rep.tori + rep.spheres + rep.cones + rep.filled;
            b->filled_faces = rep.filled;
            b->faceted_faces = rep.faceted_faces;
            b->faceted_tris = rep.faceted_tris;
            b->exact = rep.faceted_faces == 0 && rep.filled == 0;
        }
        if (br) ss_brep_free(br);
        if (ss_brep_cancelled()) { say(b->err, sizeof b->err, "Cancelled"); return 0; }
        if (solid.IsNull()) {  // the recovery failed: the triangles as they are
            int tris = 0;
            solid = faceted_solid(m, &tris);
            if (ss_brep_cancelled()) { say(b->err, sizeof b->err, "Cancelled"); return 0; }
            if (solid.IsNull()) { say(b->err, sizeof b->err, rep.err[0] ? rep.err : "This body could not be made a solid"); return 0; }
            b->fallback = 1;
            b->faceted_tris = tris;
            b->faceted_faces = tris;
        }
        b->volume = volume_of(solid);
        Handle(SsCancelWatch) w = new SsCancelWatch;
        const IFSelect_ReturnStatus st = s->writer.Transfer(solid, STEPControl_ManifoldSolidBrep, Standard_True, w->Start());
        if (ss_brep_cancelled()) { say(b->err, sizeof b->err, "Cancelled"); return 0; }
        if (st != IFSelect_RetDone) {
            say(b->err, sizeof b->err, "The STEP writer refused this body");
            return 0;
        }
        ++s->bodies;
        return 1;
    } catch (const Standard_Failure &e) {
        say(b->err, sizeof b->err, e.GetMessageString() ? e.GetMessageString() : "OpenCASCADE failed");
        return 0;
    } catch (...) {
        say(b->err, sizeof b->err, "OpenCASCADE failed");
        return 0;
    }
}

extern "C" int ss_step_write(ss_step *s, const char *path, char *err, int err_cap) {
    if (!s || !path) { say(err, err_cap, "No file"); return 0; }
    if (s->bodies == 0) { say(err, err_cap, "Nothing to export yet"); return 0; }
    try {
        if (s->writer.Write(path) != IFSelect_RetDone) { say(err, err_cap, "The STEP file could not be written"); return 0; }
        return 1;
    } catch (...) {
        say(err, err_cap, "The STEP file could not be written");
        return 0;
    }
}

extern "C" int ss_step_read_info(const char *path, int *solids, double *volume, double bbox[6]) {
    try {
        STEPControl_Reader r;
        if (r.ReadFile(path) != IFSelect_RetDone) return 0;
        r.TransferRoots();
        const TopoDS_Shape shape = r.OneShape();
        int n = 0;
        double v = 0;
        for (TopExp_Explorer e(shape, TopAbs_SOLID); e.More(); e.Next()) { ++n; v += volume_of(e.Current()); }
        Bnd_Box box;
        BRepBndLib::AddOptimal(shape, box, Standard_False, Standard_False);
        if (solids) *solids = n;
        if (volume) *volume = v;
        if (bbox && !box.IsVoid()) box.Get(bbox[0], bbox[1], bbox[2], bbox[3], bbox[4], bbox[5]);
        return 1;
    } catch (...) {
        return 0;
    }
}

extern "C" int ss_step_read_meshes(const char *path, ss_mesh **out, int max, char *err, int err_cap) {
    try {
        STEPControl_Reader r;
        if (r.ReadFile(path) != IFSelect_RetDone) { say(err, err_cap, "The STEP file could not be read"); return 0; }
        r.TransferRoots();
        const TopoDS_Shape shape = r.OneShape();
        int n = 0;
        char merr[256] = "";
        for (TopExp_Explorer e(shape, TopAbs_SOLID); e.More() && n < max; e.Next()) {
            Bnd_Box box;
            BRepBndLib::Add(e.Current(), box);
            if (box.IsVoid()) continue;
            double x0, y0, z0, x1, y1, z1;
            box.Get(x0, y0, z0, x1, y1, z1);
            ss_brep b;
            b.solid = e.Current();
            b.diag = std::max(1e-6, std::sqrt((x1 - x0) * (x1 - x0) + (y1 - y0) * (y1 - y0) + (z1 - z0) * (z1 - z0)));
            ss_mesh *m = ss_brep_to_mesh(&b, 150000, nullptr, nullptr, merr, sizeof merr);
            if (m) out[n++] = m;
        }
        if (n == 0) say(err, err_cap, merr[0] ? merr : "The STEP file has no solid");
        return n;
    } catch (...) {
        say(err, err_cap, "The STEP file could not be read");
        return 0;
    }
}
