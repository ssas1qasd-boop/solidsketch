// Step 8.1: mesh to B-rep recovery and back (see ss_brep.h). Works only through the public C API (encode, faces,
// cylinders), so it does not depend on the mesh internals.
#include "ss_brep.h"

#include <algorithm>
#include <chrono>
#include <cmath>
#include <cstdio>
#include <cstring>
#include <map>
#include <tuple>
#include <unordered_map>
#include <vector>

#include <BRepBndLib.hxx>
#include <BRepTools.hxx>
#include <BRepBuilderAPI_MakeEdge.hxx>
#include <BRepBuilderAPI_MakeFace.hxx>
#include <BRepBuilderAPI_MakePolygon.hxx>
#include <BRepBuilderAPI_MakeSolid.hxx>
#include <BRepBuilderAPI_MakeWire.hxx>
#include <BRepBuilderAPI_Sewing.hxx>
#include <BRepCheck_Analyzer.hxx>
#include <BRepGProp.hxx>
#include <BRepMesh_IncrementalMesh.hxx>
#include <BRep_Builder.hxx>
#include <BRep_Tool.hxx>
#include <Bnd_Box.hxx>
#include <GC_MakeArcOfCircle.hxx>
#include <GProp_GProps.hxx>
#include <Geom_CylindricalSurface.hxx>
#include <Poly_Triangulation.hxx>
#include <ShapeFix_Face.hxx>
#include <ShapeFix_Solid.hxx>
#include <Standard_Failure.hxx>
#include <TopAbs.hxx>
#include <TopExp_Explorer.hxx>
#include <TopLoc_Location.hxx>
#include <TopoDS.hxx>
#include <TopoDS_Compound.hxx>
#include <TopoDS_Face.hxx>
#include <TopoDS_Shape.hxx>
#include <TopoDS_Shell.hxx>
#include <TopoDS_Solid.hxx>
#include <TopoDS_Wire.hxx>
#include <gp_Ax2.hxx>
#include <gp_Ax3.hxx>
#include <gp_Circ.hxx>
#include <gp_Pln.hxx>
#include <gp_Trsf.hxx>

struct ss_brep {
    TopoDS_Shape solid;
    double diag = 1;
};

namespace {

using Clock = std::chrono::steady_clock;
double msSince(Clock::time_point t) { return std::chrono::duration<double, std::milli>(Clock::now() - t).count(); }

struct V3 {
    double x, y, z;
};
V3 operator+(V3 a, V3 b) { return {a.x + b.x, a.y + b.y, a.z + b.z}; }
V3 operator-(V3 a, V3 b) { return {a.x - b.x, a.y - b.y, a.z - b.z}; }
V3 operator*(V3 a, double k) { return {a.x * k, a.y * k, a.z * k}; }
double dot(V3 a, V3 b) { return a.x * b.x + a.y * b.y + a.z * b.z; }
V3 cross(V3 a, V3 b) { return {a.y * b.z - a.z * b.y, a.z * b.x - a.x * b.z, a.x * b.y - a.y * b.x}; }
double len(V3 a) { return std::sqrt(dot(a, a)); }
V3 unit(V3 a) { double l = len(a); return l > 0 ? a * (1 / l) : V3{0, 0, 1}; }
gp_Pnt P(V3 a) { return gp_Pnt(a.x, a.y, a.z); }
gp_Dir D(V3 a) { V3 u = unit(a); return gp_Dir(u.x, u.y, u.z); }

struct Seg {
    int a, b, nbr;  // directed boundary edge a -> b of the face, the face on the other side
};

struct Cyl {
    bool ok = false;
    V3 c{}, ax{}, xdir{};
    double r = 0, tmin = 0, tmax = 0, span = 0;
};

void fail(ss_brep_report *rep, const char *why) {
    if (rep) std::snprintf(rep->err, sizeof rep->err, "%s", why);
}

} // namespace

extern "C" ss_brep *ss_brep_from_mesh(const ss_mesh *m, ss_brep_report *rep) {
    ss_brep_report local;
    if (!rep) rep = &local;
    std::memset(rep, 0, sizeof *rep);
    const auto t0 = Clock::now();
    double *vpRaw = nullptr;
    int *tvRaw = nullptr, nv = 0, nt = 0;
    if (!ss_mesh_encode(m, &vpRaw, &nv, &tvRaw, &nt) || nv < 4 || nt < 4) { fail(rep, "encode failed"); return nullptr; }
    std::vector<V3> vp(nv);
    for (int i = 0; i < nv; ++i) vp[i] = {vpRaw[3 * i], vpRaw[3 * i + 1], vpRaw[3 * i + 2]};
    std::vector<int> tv(tvRaw, tvRaw + 3 * nt);
    ss_free(vpRaw);
    ss_free(tvRaw);
    std::vector<int> triFace(nt);
    if (ss_mesh_tri_faces(m, triFace.data(), nt) != nt) { fail(rep, "tri_faces failed"); return nullptr; }
    const int F = ss_mesh_face_count(m);
    rep->mesh_faces = F;
    rep->volume_mesh = ss_mesh_volume(m);
    V3 lo = vp[0], hi = vp[0];
    for (const V3 &p : vp) {
        lo = {std::min(lo.x, p.x), std::min(lo.y, p.y), std::min(lo.z, p.z)};
        hi = {std::max(hi.x, p.x), std::max(hi.y, p.y), std::max(hi.z, p.z)};
    }
    const double diag = len(hi - lo);
    const double eps = std::max(1e-9, 1e-7 * diag);

    // directed edge -> triangle
    std::unordered_map<unsigned long long, int> edgeTri;
    edgeTri.reserve(nt * 3);
    auto key = [](int a, int b) { return (static_cast<unsigned long long>(a) << 32) | static_cast<unsigned int>(b); };
    for (int t = 0; t < nt; ++t)
        for (int k = 0; k < 3; ++k) edgeTri[key(tv[3 * t + k], tv[3 * t + (k + 1) % 3])] = t;
    std::vector<std::vector<int>> faceTris(F);
    for (int t = 0; t < nt; ++t) {
        if (triFace[t] < 0 || triFace[t] >= F) { fail(rep, "triangle without a face"); return nullptr; }
        faceTris[triFace[t]].push_back(t);
    }
    std::vector<std::vector<Seg>> bnd(F);
    for (int t = 0; t < nt; ++t)
        for (int k = 0; k < 3; ++k) {
            const int a = tv[3 * t + k], b = tv[3 * t + (k + 1) % 3];
            auto it = edgeTri.find(key(b, a));
            if (it == edgeTri.end()) { fail(rep, "open mesh (an edge has no twin)"); return nullptr; }
            const int nf = triFace[it->second];
            if (nf != triFace[t]) bnd[triFace[t]].push_back({a, b, nf});
        }

    // face kinds
    std::vector<char> flat(F, 0);
    std::vector<V3> fnormal(F, V3{0, 0, 1}), fcentre(F, V3{0, 0, 0});
    for (int f = 0; f < F; ++f) {
        double info[8];
        if (!ss_mesh_face_info(m, f, info)) continue;
        flat[f] = info[7] > 0.5;
        fcentre[f] = {info[1], info[2], info[3]};
        fnormal[f] = unit({info[4], info[5], info[6]});
    }
    // flat faces: refine the plane from the triangles (area weighted normal, centroid of the corners)
    for (int f = 0; f < F; ++f) {
        if (!flat[f]) continue;
        V3 n{0, 0, 0}, c{0, 0, 0};
        double w = 0;
        for (int t : faceTris[f]) {
            const V3 &a = vp[tv[3 * t]], &b = vp[tv[3 * t + 1]], &d = vp[tv[3 * t + 2]];
            V3 cr = cross(b - a, d - a);
            n = n + cr;
            const double ar = len(cr);
            c = c + (a + b + d) * (ar / 3);
            w += ar;
        }
        if (w > 0) { fnormal[f] = unit(n); fcentre[f] = c * (1 / w); }
    }

    std::vector<Cyl> cyl(F);
    for (int f = 0; f < F; ++f) {
        if (flat[f]) continue;
        double ci[8];
        if (!ss_mesh_face_cylinder(m, f, ci)) continue;
        Cyl &cy = cyl[f];
        cy.r = ci[0];
        cy.c = {ci[1], ci[2], ci[3]};
        cy.ax = unit({ci[4], ci[5], ci[6]});
        if (!(cy.r > 0)) continue;
        // axial range and angles of the face's vertices
        V3 e1 = unit(cross(cy.ax, std::fabs(cy.ax.z) < 0.9 ? V3{0, 0, 1} : V3{1, 0, 0}));
        V3 e2 = cross(cy.ax, e1);
        std::vector<int> vs;
        for (int t : faceTris[f]) for (int k = 0; k < 3; ++k) vs.push_back(tv[3 * t + k]);
        std::sort(vs.begin(), vs.end());
        vs.erase(std::unique(vs.begin(), vs.end()), vs.end());
        double tmin = 1e300, tmax = -1e300;
        for (int v : vs) { double t = dot(vp[v] - cy.c, cy.ax); tmin = std::min(tmin, t); tmax = std::max(tmax, t); }
        const double tol = std::max(1e-6, 1e-6 * diag);
        cy.tmin = tmin; cy.tmax = tmax;
        // every vertex must sit on the cylinder
        bool onSurface = true;
        for (int v : vs) {
            V3 d = vp[v] - cy.c;
            V3 pr = d - cy.ax * dot(d, cy.ax);
            if (std::fabs(len(pr) - cy.r) > 1e-4 * cy.r + tol) { onSurface = false; break; }
        }
        if (!onSurface) continue;
        // boundary: edges along the two end circles, the rest are seams (partial wall)
        bool seams = false;
        std::vector<double> seamAng;
        for (const Seg &s : bnd[f]) {
            const double ta = dot(vp[s.a] - cy.c, cy.ax), tb = dot(vp[s.b] - cy.c, cy.ax);
            const bool endA = std::fabs(ta - tmin) < tol || std::fabs(ta - tmax) < tol;
            const bool endB = std::fabs(tb - tmin) < tol || std::fabs(tb - tmax) < tol;
            const bool same = std::fabs(ta - tb) < tol;
            if (endA && endB && same) continue;
            seams = true;
            for (int v : {s.a, s.b}) {
                V3 d = vp[v] - cy.c;
                seamAng.push_back(std::atan2(dot(d, e2), dot(d, e1)));
            }
        }
        std::vector<double> ang;
        for (int v : vs) { V3 d = vp[v] - cy.c; ang.push_back(std::atan2(dot(d, e2), dot(d, e1))); }
        if (!seams) {
            V3 d = vp[vs[0]] - cy.c;
            cy.xdir = unit(d - cy.ax * dot(d, cy.ax));
            cy.span = 2 * M_PI;
        } else {
            std::sort(ang.begin(), ang.end());
            double bestGap = -1, startAng = ang[0];
            for (size_t i = 0; i < ang.size(); ++i) {
                const double next = i + 1 < ang.size() ? ang[i + 1] : ang[0] + 2 * M_PI;
                if (next - ang[i] > bestGap) { bestGap = next - ang[i]; startAng = next; }
            }
            if (bestGap < 1e-6 || bestGap > 2 * M_PI - 1e-3) continue;
            // the seams must lie at the two ends of the angular range
            const double endAng = startAng + (2 * M_PI - bestGap);
            bool seamOk = true;
            for (double a : seamAng) {
                double d0 = std::fabs(std::remainder(a - startAng, 2 * M_PI)), d1 = std::fabs(std::remainder(a - endAng, 2 * M_PI));
                if (d0 > 1e-6 && d1 > 1e-6) { seamOk = false; break; }
            }
            if (!seamOk) continue;
            cy.xdir = e1 * std::cos(startAng) + e2 * std::sin(startAng);
            cy.span = 2 * M_PI - bestGap;
        }
        cy.ok = true;
    }
    // a cylinder is only kept if every neighbour is a flat face or a kept cylinder (the arcs must match)
    for (bool changed = true; changed;) {
        changed = false;
        for (int f = 0; f < F; ++f) {
            if (!cyl[f].ok) continue;
            for (const Seg &s : bnd[f])
                if (!(flat[s.nbr] || cyl[s.nbr].ok)) { cyl[f].ok = false; changed = true; break; }
        }
    }

    // build the faces
    std::vector<TopoDS_Shape> faces;
    auto planarFace = [&](int f) -> bool {
        // loops of the boundary
        std::multimap<int, Seg> next;
        for (const Seg &s : bnd[f]) next.insert({s.a, s});
        std::vector<std::vector<Seg>> loops;
        std::vector<char> used(bnd[f].size(), 0);
        std::map<std::pair<int, int>, size_t> idx;
        for (size_t i = 0; i < bnd[f].size(); ++i) idx[{bnd[f][i].a, bnd[f][i].b}] = i;
        for (size_t i = 0; i < bnd[f].size(); ++i) {
            if (used[i]) continue;
            std::vector<Seg> loop;
            size_t cur = i;
            while (!used[cur]) {
                used[cur] = 1;
                loop.push_back(bnd[f][cur]);
                const int b = bnd[f][cur].b;
                size_t nxt = bnd[f].size();
                auto range = next.equal_range(b);
                for (auto it = range.first; it != range.second; ++it) {
                    size_t j = idx[{it->second.a, it->second.b}];
                    if (!used[j]) { nxt = j; break; }
                }
                if (nxt == bnd[f].size()) break;
                cur = nxt;
            }
            if (loop.size() < 3 || loop.front().a != loop.back().b) return false;
            loops.push_back(loop);
        }
        if (loops.empty()) return false;
        const V3 n = fnormal[f];
        std::vector<double> area(loops.size(), 0);
        for (size_t l = 0; l < loops.size(); ++l)
            for (const Seg &s : loops[l]) area[l] += 0.5 * dot(cross(vp[s.a], vp[s.b]), n);
        size_t outer = 0;
        for (size_t l = 1; l < loops.size(); ++l) if (area[l] > area[outer]) outer = l;
        if (area[outer] <= 0) return false;
        for (size_t l = 0; l < loops.size(); ++l) if (l != outer && area[l] >= 0) return false;  // two outlines: not one face
        auto wireOf = [&](std::vector<Seg> loop) -> TopoDS_Wire {
            // rotate so the loop starts where the neighbour changes
            const size_t L = loop.size();
            size_t start = 0;
            for (size_t i = 0; i < L; ++i)
                if (loop[i].nbr != loop[(i + L - 1) % L].nbr) { start = i; break; }
            std::rotate(loop.begin(), loop.begin() + start, loop.end());
            BRepBuilderAPI_MakeWire mw;
            size_t i = 0;
            while (i < L) {
                size_t j = i;
                while (j + 1 < L && loop[j + 1].nbr == loop[i].nbr) ++j;
                const int nb = loop[i].nbr;
                const size_t segs = j - i + 1;
                if (cyl[nb].ok && segs >= 2) {
                    const Cyl &cy = cyl[nb];
                    const bool closed = (segs == L);
                    if (closed) {
                        const V3 p0 = vp[loop[i].a];
                        const double t = dot(p0 - cy.c, cy.ax);
                        const V3 centre = cy.c + cy.ax * t;
                        gp_Circ circ(gp_Ax2(P(centre), D(cy.ax), D(cy.xdir)), cy.r);
                        mw.Add(BRepBuilderAPI_MakeEdge(circ));
                    } else {
                        const V3 pa = vp[loop[i].a], pe = vp[loop[j].b], pm = vp[loop[i + segs / 2].a];
                        GC_MakeArcOfCircle arc(P(pa), P(pm), P(pe));
                        if (!arc.IsDone()) return TopoDS_Wire();
                        mw.Add(BRepBuilderAPI_MakeEdge(arc.Value()));
                    }
                } else {
                    for (size_t k = i; k <= j; ++k) {
                        const V3 pa = vp[loop[k].a], pb = vp[loop[k].b];
                        if (len(pb - pa) < 1e-12) continue;
                        mw.Add(BRepBuilderAPI_MakeEdge(P(pa), P(pb)));
                    }
                }
                i = j + 1;
            }
            return mw.IsDone() ? mw.Wire() : TopoDS_Wire();
        };
        TopoDS_Wire ow = wireOf(loops[outer]);
        if (ow.IsNull()) return false;
        BRepBuilderAPI_MakeFace mf(gp_Pln(P(fcentre[f]), D(n)), ow, true);
        if (!mf.IsDone()) return false;
        for (size_t l = 0; l < loops.size(); ++l) {
            if (l == outer) continue;
            TopoDS_Wire hw = wireOf(loops[l]);
            if (hw.IsNull()) return false;
            mf.Add(hw);
        }
        ShapeFix_Face fix(mf.Face());
        fix.FixOrientation();
        fix.Perform();
        faces.push_back(fix.Face());
        return true;
    };
    for (int f = 0; f < F; ++f) {
        bool done = false;
        if (flat[f]) {
            done = planarFace(f);
            if (done) ++rep->planar;
        } else if (cyl[f].ok) {
            const Cyl &cy = cyl[f];
            Handle(Geom_CylindricalSurface) surf = new Geom_CylindricalSurface(gp_Ax3(P(cy.c), D(cy.ax), D(cy.xdir)), cy.r);
            BRepBuilderAPI_MakeFace mf(surf, 0.0, cy.span, cy.tmin, cy.tmax, 1e-7);
            if (mf.IsDone()) { faces.push_back(mf.Face()); ++rep->cylinders; done = true; }
        }
        if (!done) {
            ++rep->faceted_faces;
            for (int t : faceTris[f]) {
                const V3 &a = vp[tv[3 * t]], &b = vp[tv[3 * t + 1]], &c = vp[tv[3 * t + 2]];
                if (len(cross(b - a, c - a)) < 1e-14) continue;
                BRepBuilderAPI_MakePolygon poly(P(a), P(b), P(c), true);
                BRepBuilderAPI_MakeFace mf(poly.Wire(), true);
                if (mf.IsDone()) { faces.push_back(mf.Face()); ++rep->faceted_tris; }
            }
        }
    }
    rep->ms_build = msSince(t0);
    // a flat or cylinder face that could not be built broke the neighbours' arcs: report it
    if (rep->planar + rep->cylinders + rep->faceted_faces != F) { fail(rep, "a face was not counted"); }

    const auto t1 = Clock::now();
    try {
        BRepBuilderAPI_Sewing sew(std::max(1e-7, 2e-6 * diag));
        for (const TopoDS_Shape &f : faces) sew.Add(f);
        sew.Perform();
        rep->free_edges = sew.NbFreeEdges();
        rep->multiple_edges = sew.NbMultipleEdges();
        TopoDS_Shape sewn = sew.SewedShape();
        rep->ms_sew = msSince(t1);
        TopoDS_Shell shell;
        int shells = 0;
        if (sewn.ShapeType() == TopAbs_SHELL) { shell = TopoDS::Shell(sewn); shells = 1; }
        else for (TopExp_Explorer ex(sewn, TopAbs_SHELL); ex.More(); ex.Next()) { shell = TopoDS::Shell(ex.Current()); ++shells; }
        if (shells != 1) { std::snprintf(rep->err, sizeof rep->err, "sewing gave %d shells (free edges %d)", shells, rep->free_edges); return nullptr; }
        BRepBuilderAPI_MakeSolid ms(shell);
        TopoDS_Solid solid = ms.Solid();
        ShapeFix_Solid sfs(solid);
        sfs.Perform();
        TopoDS_Shape fixed = sfs.Solid();
        for (TopExp_Explorer ex(fixed, TopAbs_FACE); ex.More(); ex.Next()) ++rep->brep_faces;
        rep->valid = BRepCheck_Analyzer(fixed).IsValid() ? 1 : 0;
        GProp_GProps gp;
        BRepGProp::VolumeProperties(fixed, gp);
        rep->volume_brep = gp.Mass();
        if (rep->volume_brep < 0) { fixed.Reverse(); rep->volume_brep = -rep->volume_brep; }
        ss_brep *b = new ss_brep;
        b->solid = fixed;
        b->diag = diag;
        return b;
    } catch (const Standard_Failure &e) {
        std::snprintf(rep->err, sizeof rep->err, "OCCT: %s", e.GetMessageString());
        return nullptr;
    }
}

extern "C" void ss_brep_free(ss_brep *b) { delete b; }

extern "C" double ss_brep_volume(const ss_brep *b) {
    if (!b) return 0;
    GProp_GProps gp;
    BRepGProp::VolumeProperties(b->solid, gp);
    return std::fabs(gp.Mass());
}

extern "C" ss_mesh *ss_brep_to_mesh(const ss_brep *b, int tri_budget, int *tris, double *ms, char *err, int cap) {
    auto bad = [&](const char *why) -> ss_mesh * { if (err && cap > 0) std::snprintf(err, cap, "%s", why); return nullptr; };
    if (!b) return bad("no body");
    const auto t0 = Clock::now();
    try {
        TopoDS_Shape s = b->solid;
        double lin = std::max(1e-4, b->diag * 5e-4);
        std::vector<double> vp;
        std::vector<int> tv;
        for (int attempt = 0; attempt < 6; ++attempt) {
            BRepTools::Clean(s);
            BRepMesh_IncrementalMesh mesh(s, lin, false, 0.03 * (1 << std::min(attempt, 3)), false);
            vp.clear(); tv.clear();
            const double q = std::max(1e-9, b->diag * 1e-7);
            std::map<std::tuple<long long, long long, long long>, int> weld;
            auto nodeId = [&](const gp_Pnt &p) {
                auto k = std::make_tuple(std::llround(p.X() / q), std::llround(p.Y() / q), std::llround(p.Z() / q));
                auto it = weld.find(k);
                if (it != weld.end()) return it->second;
                int id = static_cast<int>(vp.size() / 3);
                vp.push_back(p.X()); vp.push_back(p.Y()); vp.push_back(p.Z());
                weld[k] = id;
                return id;
            };
            for (TopExp_Explorer ex(s, TopAbs_FACE); ex.More(); ex.Next()) {
                const TopoDS_Face face = TopoDS::Face(ex.Current());
                TopLoc_Location loc;
                Handle(Poly_Triangulation) T = BRep_Tool::Triangulation(face, loc);
                if (T.IsNull()) return bad("a face was not meshed");
                const gp_Trsf tr = loc.Transformation();
                const bool rev = face.Orientation() == TopAbs_REVERSED;
                std::vector<int> id(T->NbNodes() + 1);
                for (int i = 1; i <= T->NbNodes(); ++i) id[i] = nodeId(T->Node(i).Transformed(tr));
                for (int i = 1; i <= T->NbTriangles(); ++i) {
                    int a, c, d;
                    T->Triangle(i).Get(a, c, d);
                    if (rev) std::swap(c, d);
                    if (id[a] == id[c] || id[c] == id[d] || id[a] == id[d]) continue;
                    tv.push_back(id[a]); tv.push_back(id[c]); tv.push_back(id[d]);
                }
            }
            if (static_cast<int>(tv.size() / 3) <= tri_budget) break;
            lin *= 2;
        }
        const int nt = static_cast<int>(tv.size() / 3);
        if (nt > tri_budget) return bad("over the triangle budget");
        ss_mesh *out = ss_mesh_decode(vp.data(), static_cast<int>(vp.size() / 3), tv.data(), nt);
        if (!out) return bad("the meshed B-rep is not a closed solid");
        if (tris) *tris = nt;
        if (ms) *ms = msSince(t0);
        return out;
    } catch (const Standard_Failure &e) {
        if (err && cap > 0) std::snprintf(err, cap, "OCCT: %s", e.GetMessageString());
        return nullptr;
    }
}
