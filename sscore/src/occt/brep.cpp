// Step 8.1: mesh to B-rep recovery and back (see ss_brep.h). Works only through the public C API (encode, faces,
// cylinders), so it does not depend on the mesh internals.
#include "ss_brep.h"
#include "brep_internal.hpp"

#include <algorithm>
#include <array>
#include <chrono>
#include <cmath>
#include <cstdio>
#include <cstring>
#include <cstdlib>
#include <functional>
#include <string>
#include <map>
#include <set>
#include <tuple>
#include <unordered_map>
#include <vector>

#include <BRepBndLib.hxx>
#include <BRepTools.hxx>
#include <BRepBuilderAPI_MakeEdge.hxx>
#include <GeomAbs_Shape.hxx>
#include <GeomAPI_PointsToBSplineSurface.hxx>
#include <GeomAPI_ProjectPointOnCurve.hxx>
#include <GeomAPI_ProjectPointOnSurf.hxx>
#include <Geom_Curve.hxx>
#include <Geom_BSplineCurve.hxx>
#include <Geom_BSplineSurface.hxx>
#include <TColgp_Array2OfPnt.hxx>
#include <BRepBuilderAPI_MakeFace.hxx>
#include <BRepBuilderAPI_MakePolygon.hxx>
#include <BRepBuilderAPI_MakeSolid.hxx>
#include <BRepBuilderAPI_MakeWire.hxx>
#include <BRepBuilderAPI_Sewing.hxx>
#include <BRepCheck_Analyzer.hxx>
#include <BRepCheck_Result.hxx>
#include <BRepGProp.hxx>
#include <BRepMesh_IncrementalMesh.hxx>
#include <BRep_Builder.hxx>
#include <BRep_Tool.hxx>
#include <Bnd_Box.hxx>
#include <GC_MakeArcOfCircle.hxx>
#include <GProp_GProps.hxx>
#include <Geom_ConicalSurface.hxx>
#include <Geom_Surface.hxx>
#include <Geom_CylindricalSurface.hxx>
#include <Geom_SphericalSurface.hxx>
#include <Geom_ToroidalSurface.hxx>
#include <Poly_Triangulation.hxx>
#include <ShapeFix_Face.hxx>
#include <ShapeFix_Shape.hxx>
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

// A face of revolution about an axis: a cylinder, a torus (a fillet round a circle), a sphere or a cone. Its boundary is
// two circles about the axis (and, for a partial turn, two meridian lines): the parameter rectangle of the surface.
struct Rev {
    int kind = 0;  // 1 cylinder, 2 torus, 3 sphere, 4 cone
    V3 c{}, ax{}, xdir{};
    double r = 0;       // cylinder radius, torus minor radius, sphere radius
    double R = 0;       // torus major radius
    double z0 = 0;      // torus / sphere centre height along ax from c
    double semi = 0, refR = 0, zref = 0;  // cone
    double s0 = 0, s1 = 0;  // profile range (axial for cylinder / cone, tube angle for a torus, latitude for a sphere)
    double span = 2 * M_PI;  // turn about the axis
    bool trimmed = false;    // a cylinder with holes: the rectangle plus inner polyline wires
};

V3 canonAxis(V3 a) {
    a = unit(a);
    const double ax = std::fabs(a.x), ay = std::fabs(a.y), az = std::fabs(a.z), m = std::max(ax, std::max(ay, az));
    const double sgn = m == ax ? a.x : (m == ay ? a.y : a.z);
    return sgn < 0 ? a * -1 : a;
}
V3 frameX(V3 a) {  // the same x direction for every face about the same axis (so seams meet)
    const V3 ref = std::fabs(a.z) < 0.9 ? V3{0, 0, 1} : V3{1, 0, 0};
    return unit(cross(a, ref));
}

void fail(ss_brep_report *rep, const char *why) {
    if (rep) std::snprintf(rep->err, sizeof rep->err, "%s", why);
}

} // namespace

thread_local const ss_cancel *ss_brep_cancel_token = nullptr;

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

    auto key = [](int a, int b) { return (static_cast<unsigned long long>(a) << 32) | static_cast<unsigned int>(b); };
    // Step 8.1e: needle triangles. Where two surfaces meet tangentially the web mesher leaves sliver triangles whose third
    // vertex lies (within hundredths of a millimetre) on their longest edge; their short edges make the boundaries of the faces
    // around double back 180 degrees (a hairpin) and no surface can follow that. Each such triangle is removed by splitting the
    // triangle across its longest edge at that vertex: the shape does not change, the mesh stays closed, the faces keep their ids.
    if (!std::getenv("SS_BREP_NOFIXNEEDLES")) {
        std::vector<std::array<int, 3>> tri(nt);
        std::vector<int> tface(triFace);
        std::vector<char> alive(nt, 1);
        std::unordered_map<unsigned long long, int> et;
        et.reserve(nt * 3);
        for (int t = 0; t < nt; ++t) {
            tri[t] = {tv[3 * t], tv[3 * t + 1], tv[3 * t + 2]};
            for (int k = 0; k < 3; ++k) et[key(tri[t][k], tri[t][(k + 1) % 3])] = t;
        }
        auto isNeedle = [&](int t, int &k, double &h) {
            const V3 &a = vp[tri[t][0]], &b = vp[tri[t][1]], &c = vp[tri[t][2]];
            const double l[3] = {len(b - a), len(c - b), len(a - c)};
            k = 0;
            for (int i = 1; i < 3; ++i) if (l[i] > l[k]) k = i;
            const double ar = 0.5 * len(cross(b - a, c - a));
            h = l[k] > 0 ? 2 * ar / l[k] : 0;
            return ar < 1e-3 * l[k] * l[k] && l[k] > 1e-6;
        };
        int fixedCount = 0;
        for (int pass = 0; pass < 8; ++pass) {
            int fixedThis = 0;
            const int n0 = static_cast<int>(tri.size());
            for (int t = 0; t < n0; ++t) {
                if (!alive[t]) continue;
                int k;
                double h;
                if (!isNeedle(t, k, h) || h > 0.05) continue;
                const int p = tri[t][k], q = tri[t][(k + 1) % 3], r = tri[t][(k + 2) % 3];
                const V3 pq = vp[q] - vp[p];
                const double par = dot(vp[r] - vp[p], pq) / dot(pq, pq);
                if (par < 1e-3 || par > 1 - 1e-3) continue;  // r not between p and q
                auto it = et.find(key(q, p));
                if (it == et.end()) continue;
                const int w = it->second;
                if (w == t || !alive[w]) continue;
                int m = -1;
                for (int i = 0; i < 3; ++i) if (tri[w][i] == q && tri[w][(i + 1) % 3] == p) m = i;
                if (m < 0) continue;
                const int apex = tri[w][(m + 2) % 3];
                if (apex == r) continue;
                // remove t and w, add (q, r, apex) and (r, p, apex), both in w's face
                for (int tt : {t, w}) for (int i = 0; i < 3; ++i) et.erase(key(tri[tt][i], tri[tt][(i + 1) % 3]));
                alive[t] = 0;
                alive[w] = 0;
                const int fw = tface[w];
                const std::array<int, 3> n1 = {q, r, apex}, n2 = {r, p, apex};
                for (const auto &nn : {n1, n2}) {
                    tri.push_back(nn);
                    tface.push_back(fw);
                    alive.push_back(1);
                    const int id = static_cast<int>(tri.size()) - 1;
                    for (int i = 0; i < 3; ++i) et[key(nn[i], nn[(i + 1) % 3])] = id;
                }
                ++fixedThis;
            }
            fixedCount += fixedThis;
            if (!fixedThis) break;
        }
        if (fixedCount) {
            std::vector<int> ntv, ntf;
            for (size_t t = 0; t < tri.size(); ++t) {
                if (!alive[t]) continue;
                ntv.push_back(tri[t][0]); ntv.push_back(tri[t][1]); ntv.push_back(tri[t][2]);
                ntf.push_back(tface[t]);
            }
            tv = ntv;
            triFace = ntf;
            nt = static_cast<int>(triFace.size());
        }
        rep->needles_fixed = fixedCount;
        if (std::getenv("SS_BREP_DEBUG")) std::fprintf(stderr, "needles fixed: %d (triangles %d)\n", fixedCount, nt);
    }
    // directed edge -> triangle
    std::unordered_map<unsigned long long, int> edgeTri;
    edgeTri.reserve(nt * 3);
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

    if (std::getenv("SS_BREP_NEEDLE_ONLY")) {  // diagnostics: the needle triangles of the mesh
        const V3 T{-107.40, 2.75, 110.82};
        int count = 0;
        for (int t = 0; t < nt; ++t) {
            const V3 &a = vp[tv[3 * t]], &b = vp[tv[3 * t + 1]], &c = vp[tv[3 * t + 2]];
            const double ar = 0.5 * len(cross(b - a, c - a));
            const double le = std::max(len(b - a), std::max(len(c - b), len(a - c)));
            if (ar < 1e-3 * le * le) {
                ++count;
                if (len((a + b + c) * (1.0 / 3) - T) < 12) {
                    std::fprintf(stderr, "needle tri %d (face %d): area %.2e, longest edge %.3f; vertices %d (%.3f %.3f %.3f) %d (%.3f %.3f %.3f) %d (%.3f %.3f %.3f)\n", t, triFace[t], ar, le,
                                 tv[3 * t], a.x, a.y, a.z, tv[3 * t + 1], b.x, b.y, b.z, tv[3 * t + 2], c.x, c.y, c.z);
                    for (int k = 0; k < 3; ++k) {
                        auto it = edgeTri.find(key(tv[3 * t + (k + 1) % 3], tv[3 * t + k]));
                        std::fprintf(stderr, "    edge %d->%d: twin tri %d in face %d\n", tv[3 * t + k], tv[3 * t + (k + 1) % 3], it == edgeTri.end() ? -1 : it->second, it == edgeTri.end() ? -1 : triFace[it->second]);
                    }
                }
            }
        }
        std::fprintf(stderr, "%d needle triangles in %d\n", count, nt);
        fail(rep, "needle diagnostics only");
        return nullptr;
    }
    // face kinds
    std::vector<char> flat(F, 0);
    std::vector<V3> fnormal(F, V3{0, 0, 1}), fcentre(F, V3{0, 0, 0});
    for (int f = 0; f < F; ++f) {
        if (ss_brep_cancelled()) { fail(rep, "Cancelled"); return nullptr; }
        double info[8];
        if (!ss_mesh_face_info(m, f, info)) continue;
        flat[f] = info[7] > 0.5;
        fcentre[f] = {info[1], info[2], info[3]};
        fnormal[f] = unit({info[4], info[5], info[6]});
    }
    // flat faces: refine the plane from the triangles (area weighted normal, centroid of the corners)
    for (int f = 0; f < F; ++f) {
        if (ss_brep_cancelled()) { fail(rep, "Cancelled"); return nullptr; }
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

    // the boundary of face f as closed loops of directed segments (empty if it does not close)
    auto loopsOf = [&](int f) -> std::vector<std::vector<Seg>> {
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
            if (loop.size() < 3 || loop.front().a != loop.back().b) return {};
            // a spike (the boundary runs out along a line and straight back, 180 degrees at the tip: a needle triangle of the web
            // mesh) is cut off; every face sharing it sees the same hairpin the other way round, so they stay consistent
            for (bool changed = std::getenv("SS_BREP_DESPIKE") != nullptr; changed && loop.size() > 3;) {  // off: cutting it in one face and not the others left free edges
                changed = false;
                for (size_t i = 0; i < loop.size(); ++i) {
                    const size_t j = (i + 1) % loop.size();
                    const V3 a = vp[loop[i].a], tip = vp[loop[i].b], b = vp[loop[j].b];
                    const V3 d1 = tip - a, d2 = b - tip;
                    const double l1 = len(d1), l2 = len(d2);
                    if (l1 < 1e-9 || l2 < 1e-9 || dot(d1, d2) / (l1 * l2) > -0.9999) continue;
                    const double t = dot(b - a, d1) / (l1 * l1);
                    if (t < -1e-6 || t > 1.0 || len(b - (a + d1 * t)) > 1e-3) continue;  // the way back must run along the way out
                    if (loop[j].b == loop[i].a) {  // out and back to the same vertex: both segments go
                        const size_t hi = std::max(i, j), lo = std::min(i, j);
                        loop.erase(loop.begin() + hi);
                        loop.erase(loop.begin() + lo);
                    } else {
                        loop[i].b = loop[j].b;
                        loop.erase(loop.begin() + j);
                    }
                    changed = true;
                    break;
                }
            }
            if (loop.size() < 3) continue;
            if (std::getenv("SS_BREP_SPIKE") && (f == 49 || f == 51 || f == 53 || f == 63)) {
                const V3 T{-107.40, 2.75, 110.82};
                std::fprintf(stderr, "  loop of face %d (%zu segs) near the spike tip:", f, loop.size());
                for (const Seg &sg : loop)
                    if (len(vp[sg.a] - T) < 8.0 && len(vp[sg.b] - T) < 8.0)
                        std::fprintf(stderr, " [%d->%d (%.2f %.2f %.2f)->(%.2f %.2f %.2f) nbr %d]", sg.a, sg.b, vp[sg.a].x, vp[sg.a].y, vp[sg.a].z, vp[sg.b].x, vp[sg.b].y, vp[sg.b].z, sg.nbr);
                std::fprintf(stderr, "\n");
            }
            loops.push_back(loop);
        }
        return loops;
    };
    // ---- faces of revolution ----
    const bool dbg = std::getenv("SS_BREP_DEBUG") != nullptr;
    std::vector<std::string> why(F);  // debug: why a face of revolution was not recognised
    const double ftolScale = std::getenv("SS_BREP_FTOL") ? std::atof(std::getenv("SS_BREP_FTOL")) : 2e-5;
    const bool noRefine = std::getenv("SS_BREP_REFINE") == nullptr;  // refining each face's axis made things worse on the web crankshaft
    const double ftol = std::max(1e-6, ftolScale * diag);  // vertices of a recovered surface lie on it within this
    std::vector<Rev> rev(F);
    std::vector<std::vector<int>> faceVerts(F);
    for (int f = 0; f < F; ++f) {
        if (ss_brep_cancelled()) { fail(rep, "Cancelled"); return nullptr; }
        std::vector<int> &vs = faceVerts[f];
        for (int t : faceTris[f]) for (int k = 0; k < 3; ++k) vs.push_back(tv[3 * t + k]);
        std::sort(vs.begin(), vs.end());
        vs.erase(std::unique(vs.begin(), vs.end()), vs.end());
    }
    // finish a candidate (kind, axis, profile numbers set): the profile range, the turn, and the check that the boundary is
    // exactly the parameter rectangle. False if the face is not such a patch.
    int dbgFinish = dbg ? 1 : 0;
    const int dbgFace = std::getenv("SS_BREP_FACE") ? std::atoi(std::getenv("SS_BREP_FACE")) : -1;
    auto finish = [&](int f, Rev &rv) -> bool {
        const std::vector<int> &vs = faceVerts[f];
        const V3 e1 = frameX(rv.ax), e2 = cross(rv.ax, e1);
        auto zOf = [&](int v) { return dot(vp[v] - rv.c, rv.ax); };
        auto rhoOf = [&](int v) { V3 d = vp[v] - rv.c; return len(d - rv.ax * dot(d, rv.ax)); };
        // profile coordinate of a vertex
        auto sOf = [&](int v) {
            switch (rv.kind) {
                case 2: return std::atan2(zOf(v) - rv.z0, rhoOf(v) - rv.R);
                case 3: return std::atan2(zOf(v) - rv.z0, rhoOf(v));
                default: return zOf(v);
            }
        };
        std::vector<double> sv;
        for (int v : vs) sv.push_back(sOf(v));
        double sStart = 0, sSpan = 0;
        if (rv.kind == 2) {  // an angle: find where the range starts (largest gap)
            std::vector<double> sorted = sv;
            std::sort(sorted.begin(), sorted.end());
            double bestGap = -1;
            for (size_t i = 0; i < sorted.size(); ++i) {
                const double next = i + 1 < sorted.size() ? sorted[i + 1] : sorted[0] + 2 * M_PI;
                if (next - sorted[i] > bestGap) { bestGap = next - sorted[i]; sStart = next; }
            }
            sSpan = 2 * M_PI - bestGap;
            if (sSpan < 1e-6 || bestGap < 1e-9) return false;
            rv.s0 = sStart; rv.s1 = sStart + sSpan;
        } else {
            rv.s0 = *std::min_element(sv.begin(), sv.end());
            rv.s1 = *std::max_element(sv.begin(), sv.end());
            sSpan = rv.s1 - rv.s0;
            if (sSpan < 1e-9) return false;
        }
        // the web file's vertices are simplified at 2e-6 x diagonal, so they sit that far from the true surface: compare in mm
        // a boundary segment on an end circle keeps its distance from the axis and its height: compare in mm (the web file's
        // vertices sit up to its simplify tolerance, 2e-6 x diagonal, off the true surface)
        const double tz = std::max(1e-3, 0.5 * ftol);
        auto circleSeg = [&](int a, int b) { return std::fabs(zOf(a) - zOf(b)) < tz && std::fabs(rhoOf(a) - rhoOf(b)) < tz; };
        bool seams = false;
        int notEnd = 0;
        std::vector<double> seamAng;
        for (const Seg &sg : bnd[f]) {
            if (circleSeg(sg.a, sg.b)) continue;
            seams = true;
            ++notEnd;
            for (int v : {sg.a, sg.b}) { V3 d = vp[v] - rv.c; seamAng.push_back(std::atan2(dot(d, e2), dot(d, e1))); }
        }
        if (dbgFace == f) std::fprintf(stderr, "  finish face %d kind %d: s0 %.6f s1 %.6f span %.6f bnd %zu notEnd %d seams %d ax %.6f %.6f %.6f c %.4f %.4f %.4f r %.5f R %.5f z0 %.5f\n", f, rv.kind, rv.s0, rv.s1, sSpan, bnd[f].size(), notEnd, seams, rv.ax.x, rv.ax.y, rv.ax.z, rv.c.x, rv.c.y, rv.c.z, rv.r, rv.R, rv.z0);
        if (!seams) {
            rv.xdir = e1;
            rv.span = 2 * M_PI;
        } else {
            std::vector<double> ang;
            for (int v : vs) { if (rhoOf(v) < 1e-9) continue; V3 d = vp[v] - rv.c; ang.push_back(std::atan2(dot(d, e2), dot(d, e1))); }
            if (ang.size() < 2) return false;
            std::sort(ang.begin(), ang.end());
            double bestGap = -1, startAng = ang[0];
            for (size_t i = 0; i < ang.size(); ++i) {
                const double next = i + 1 < ang.size() ? ang[i + 1] : ang[0] + 2 * M_PI;
                if (next - ang[i] > bestGap) { bestGap = next - ang[i]; startAng = next; }
            }
            if (bestGap < 1e-6 || bestGap > 2 * M_PI - 1e-3) return false;
            const double endAng = startAng + (2 * M_PI - bestGap);
            for (double a : seamAng) {
                const double d0 = std::fabs(std::remainder(a - startAng, 2 * M_PI)), d1 = std::fabs(std::remainder(a - endAng, 2 * M_PI));
                if (d0 > 1e-6 && d1 > 1e-6) return false;
            }
            rv.xdir = e1 * std::cos(startAng) + e2 * std::sin(startAng);
            rv.span = 2 * M_PI - bestGap;
        }
        return true;
    };
    // RMS residual of the profile (rho, z) of the vertices of face f about the axis (c, a) as a line (circle = false) or a
    // circle (circle = true); used to refine an axis that came from a neighbour's mesh fit
    auto profileRms = [&](int f, V3 c, V3 a, bool circle, const std::vector<int> &sub) -> double {
        a = unit(a);
        const int n = static_cast<int>(sub.size());
        std::vector<double> rho(n), z(n);
        double mr = 0, mz = 0;
        for (int i = 0; i < n; ++i) {
            V3 d = vp[sub[i]] - c;
            z[i] = dot(d, a);
            rho[i] = len(d - a * z[i]);
            mr += rho[i]; mz += z[i];
        }
        mr /= n; mz /= n;
        if (!circle) {
            double szz = 0, srr = 0, srz = 0;
            for (int i = 0; i < n; ++i) { szz += (z[i] - mz) * (z[i] - mz); srr += (rho[i] - mr) * (rho[i] - mr); srz += (z[i] - mz) * (rho[i] - mr); }
            const double tr = szz + srr, det = szz * srr - srz * srz;
            return std::sqrt(std::max(0.0, tr / 2 - std::sqrt(std::max(0.0, tr * tr / 4 - det))) / n);
        }
        double a11 = 0, a12 = 0, a22 = 0, b1 = 0, b2 = 0;
        for (int i = 0; i < n; ++i) {
            const double x = rho[i] - mr, y = z[i] - mz, q = x * x + y * y;
            a11 += x * x; a12 += x * y; a22 += y * y; b1 += x * q; b2 += y * q;
        }
        const double dt = a11 * a22 - a12 * a12;
        if (std::fabs(dt) < 1e-18) return 1e30;
        const double cx = (b1 * a22 - b2 * a12) / dt / -2, cy = (a11 * b2 - a12 * b1) / dt / -2;
        double rr = 0;
        for (int i = 0; i < n; ++i) rr += std::hypot(rho[i] - mr - cx, z[i] - mz - cy);
        rr /= n;
        double sq = 0;
        for (int i = 0; i < n; ++i) { const double e = std::hypot(rho[i] - mr - cx, z[i] - mz - cy) - rr; sq += e * e; }
        return std::sqrt(sq / n);
    };
    // Nelder-Mead over (tilt1, tilt2, offset1, offset2) of the axis; returns the refined axis in c, a
    auto refineAxis = [&](int f, V3 &c, V3 &a, bool circle) {
        a = unit(a);
        if (noRefine) return;
        const V3 u = unit(cross(a, std::fabs(a.z) < 0.9 ? V3{0, 0, 1} : V3{1, 0, 0})), w = cross(a, u);
        std::vector<int> sub;
        const std::vector<int> &vs = faceVerts[f];
        const size_t step = std::max<size_t>(1, vs.size() / 1500);
        for (size_t i = 0; i < vs.size(); i += step) sub.push_back(vs[i]);
        if (sub.size() < 8) return;
        auto cost = [&](const double *x) {
            const V3 an = unit(a + u * x[0] + w * x[1]);
            return profileRms(f, c + u * x[2] + w * x[3], an, circle, sub);
        };
        double sp[5][4] = {{0, 0, 0, 0}, {2e-3, 0, 0, 0}, {0, 2e-3, 0, 0}, {0, 0, 0.1, 0}, {0, 0, 0, 0.1}};
        double fv[5];
        for (int i = 0; i < 5; ++i) fv[i] = cost(sp[i]);
        for (int it = 0; it < 300; ++it) {
            int lo = 0, hi = 0;
            for (int i = 1; i < 5; ++i) { if (fv[i] < fv[lo]) lo = i; if (fv[i] > fv[hi]) hi = i; }
            if (fv[hi] - fv[lo] < 1e-13 || fv[hi] < 1e-9) break;
            double cen[4] = {0, 0, 0, 0};
            for (int i = 0; i < 5; ++i) if (i != hi) for (int k = 0; k < 4; ++k) cen[k] += sp[i][k] / 4;
            double xr[4], xe[4], xc[4];
            for (int k = 0; k < 4; ++k) xr[k] = cen[k] + (cen[k] - sp[hi][k]);
            const double fr = cost(xr);
            if (fr < fv[lo]) {
                for (int k = 0; k < 4; ++k) xe[k] = cen[k] + 2 * (cen[k] - sp[hi][k]);
                const double fe = cost(xe);
                if (fe < fr) { std::copy(xe, xe + 4, sp[hi]); fv[hi] = fe; } else { std::copy(xr, xr + 4, sp[hi]); fv[hi] = fr; }
            } else if (fr < fv[hi]) { std::copy(xr, xr + 4, sp[hi]); fv[hi] = fr; }
            else {
                for (int k = 0; k < 4; ++k) xc[k] = cen[k] + 0.5 * (sp[hi][k] - cen[k]);
                const double fc = cost(xc);
                if (fc < fv[hi]) { std::copy(xc, xc + 4, sp[hi]); fv[hi] = fc; }
                else for (int i = 0; i < 5; ++i) if (i != lo) { for (int k = 0; k < 4; ++k) sp[i][k] = sp[lo][k] + 0.5 * (sp[i][k] - sp[lo][k]); fv[i] = cost(sp[i]); }
            }
        }
        int lo = 0;
        for (int i = 1; i < 5; ++i) if (fv[i] < fv[lo]) lo = i;
        c = c + u * sp[lo][2] + w * sp[lo][3];
        a = unit(a + u * sp[lo][0] + w * sp[lo][1]);
    };
    // fit a profile (rho, z) of the face's vertices about the axis (c, a) as a line (cone, cylinder) or a circle (torus, sphere)
    std::function<bool(int, V3, V3, Rev &, int)> tryAxisR;
    auto tryAxis = [&](int f, V3 c, V3 a, Rev &out) -> bool { return tryAxisR(f, c, a, out, 0); };
    tryAxisR = [&](int f, V3 c, V3 a, Rev &out, int refined) -> bool {
        a = canonAxis(a);
        const std::vector<int> &vs = faceVerts[f];
        const int n = static_cast<int>(vs.size());
        if (n < 6) return false;
        std::vector<double> rho(n), z(n);
        double mr = 0, mz = 0;
        for (int i = 0; i < n; ++i) {
            V3 d = vp[vs[i]] - c;
            z[i] = dot(d, a);
            rho[i] = len(d - a * z[i]);
            mr += rho[i]; mz += z[i];
        }
        mr /= n; mz /= n;
        // line rho = k z + b (total least squares in (z, rho))
        double szz = 0, srr = 0, srz = 0;
        for (int i = 0; i < n; ++i) { szz += (z[i] - mz) * (z[i] - mz); srr += (rho[i] - mr) * (rho[i] - mr); srz += (z[i] - mz) * (rho[i] - mr); }
        const double tr = szz + srr, det = szz * srr - srz * srz;
        const double lmin = tr / 2 - std::sqrt(std::max(0.0, tr * tr / 4 - det));
        const double lineRes = std::sqrt(std::max(0.0, lmin) / n);
        Rev rv;
        rv.c = c; rv.ax = a;
        if ((lineRes < ftol || (!refined && lineRes < 30 * ftol)) && szz > 1e-12) {
            if (!refined) { V3 c2 = c, a2 = a; refineAxis(f, c2, a2, false); return tryAxisR(f, c2, a2, out, 1); }
            if (lineRes >= ftol) { why[f] += " line-res"; return false; }
            const double k = srz / szz, b = mr - k * mz;
            if (std::fabs(k) < 1e-6) {  // a cylinder (a ring strip the API could not fit)
                rv.kind = 1; rv.r = mr;
                double zmin = 1e300, zmax = -1e300;
                for (double v : z) { zmin = std::min(zmin, v); zmax = std::max(zmax, v); }
                if (mr < 1e-6) return false;
                if (!finish(f, rv)) { why[f] += " cyl-strip:boundary"; return false; }
                out = rv; return true;
            }
            rv.kind = 4;
            rv.semi = std::atan(k);
            double zmin = 1e300;
            for (double v : z) zmin = std::min(zmin, v);
            rv.zref = zmin; rv.refR = b + k * zmin;
            if (rv.refR < -ftol) return false;
            if (!finish(f, rv)) { why[f] += " cone:boundary"; return false; }
            out = rv; return true;
        }
        // circle (Kasa fit, centred on the means)
        double a11 = 0, a12 = 0, a13 = 0, a22 = 0, a23 = 0, b1 = 0, b2 = 0;
        for (int i = 0; i < n; ++i) {
            const double x = rho[i] - mr, y = z[i] - mz, q = x * x + y * y;
            a11 += x * x; a12 += x * y; a22 += y * y; a13 += x; a23 += y; b1 += x * q; b2 += y * q;
        }
        // solve [a11 a12; a12 a22] [D E]' = -[b1 b2]' (the means are removed so the F term decouples)
        const double dt = a11 * a22 - a12 * a12;
        if (std::fabs(dt) < 1e-18) return false;
        const double D = -(b1 * a22 - b2 * a12) / dt, E = -(a11 * b2 - a12 * b1) / dt;
        const double cx = -D / 2, cy = -E / 2;
        double rr = 0;
        for (int i = 0; i < n; ++i) rr += std::hypot(rho[i] - mr - cx, z[i] - mz - cy);
        rr /= n;
        double res = 0;
        for (int i = 0; i < n; ++i) res = std::max(res, std::fabs(std::hypot(rho[i] - mr - cx, z[i] - mz - cy) - rr));
        if (!refined && res < 0.2 * rr && rr > 1e-6 && rr < 20 * diag) { V3 c2 = c, a2 = a; refineAxis(f, c2, a2, true); return tryAxisR(f, c2, a2, out, 1); }
        if (res > ftol || rr < 1e-6 || rr > 20 * diag) {
            char b[120]; std::snprintf(b, sizeof b, " axis:line %.2g circle res %.2g r %.3g", lineRes, res, rr); why[f] += b; return false;
        }
        if (!refined) { V3 c2 = c, a2 = a; refineAxis(f, c2, a2, true); return tryAxisR(f, c2, a2, out, 1); }
        const double R0 = mr + cx, Z0 = mz + cy;
        rv.r = rr; rv.z0 = Z0;
        if (std::fabs(R0) < std::max(ftol, 1e-4 * rr)) { rv.kind = 3; rv.R = 0; }
        else if (R0 > 0) { rv.kind = 2; rv.R = R0; }
        else { why[f] += " torus:R<0"; return false; }
        if (!finish(f, rv)) { char b[120]; std::snprintf(b, sizeof b, " %s:boundary(r %.3g R %.3g)", rv.kind == 2 ? "torus" : "sphere", rv.r, rv.R); why[f] += b; return false; }
        out = rv; return true;
    };
    // a cylinder with holes: two end circles and other closed loops (the holes' edges)
    auto finishTrimmed = [&](int f, Rev &rv) -> bool {
        if (rv.kind != 1) return false;
        const auto loops = loopsOf(f);
        if (loops.empty()) return false;
        const double tzr = std::max(1e-3, 0.5 * ftol);
        std::vector<double> zc;
        for (const auto &loop : loops) {
            const V3 d0 = vp[loop[0].a] - rv.c;
            const double z0 = dot(d0, rv.ax), r0 = len(d0 - rv.ax * z0);
            bool circ = loop.size() >= 8;
            for (const Seg &sg : loop) {
                const V3 d = vp[sg.b] - rv.c;
                const double z = dot(d, rv.ax);
                if (std::fabs(z - z0) > tzr || std::fabs(len(d - rv.ax * z) - r0) > tzr) { circ = false; break; }
            }
            if (circ) zc.push_back(z0);
        }
        if (zc.size() != 2 || std::fabs(zc[0] - zc[1]) < ftol) return false;
        rv.s0 = std::min(zc[0], zc[1]); rv.s1 = std::max(zc[0], zc[1]);
        rv.xdir = frameX(rv.ax);
        rv.span = 2 * M_PI;
        rv.trimmed = true;
        return true;
    };
    // pass 1: cylinders from the API's fit
    for (int f = 0; f < F; ++f) {
        if (ss_brep_cancelled()) { fail(rep, "Cancelled"); return nullptr; }
        if (flat[f]) continue;
        double ci[8];
        if (!ss_mesh_face_cylinder(m, f, ci) || !(ci[0] > 0)) continue;
        Rev rv;
        rv.kind = 1; rv.r = ci[0];
        rv.c = {ci[1], ci[2], ci[3]};
        rv.ax = canonAxis({ci[4], ci[5], ci[6]});
        bool onSurface = true;
        for (int v : faceVerts[f]) {
            V3 d = vp[v] - rv.c;
            V3 pr = d - rv.ax * dot(d, rv.ax);
            if (std::fabs(len(pr) - rv.r) > 1e-4 * rv.r + ftol) { onSurface = false; break; }
        }
        if (!onSurface) { why[f] += " cyl:not-on-surface"; continue; }
        if (!finish(f, rv)) {
            if (!finishTrimmed(f, rv)) { why[f] += " cyl:boundary-not-rectangular"; continue; }
        }
        rev[f] = rv;
    }
    // pass 2..: the other surfaces of revolution; their axis is a neighbour's axis (a fillet shares its cylinder's axis)
    for (int pass = 0; pass < 6; ++pass) {
        bool changed = false;
        for (int f = 0; f < F; ++f) {
            if (flat[f] || rev[f].kind) continue;
            std::vector<int> nbrs;
            for (const Seg &sg : bnd[f]) if (std::find(nbrs.begin(), nbrs.end(), sg.nbr) == nbrs.end()) nbrs.push_back(sg.nbr);
            bool found = false;
            std::vector<std::pair<V3, V3>> cands;  // (point on the axis, axis direction)
            for (int nb : nbrs) if (rev[nb].kind) cands.push_back({rev[nb].c, rev[nb].ax});
            for (int nb : nbrs) {  // a flat neighbour: the axis is its normal, the ring centre from the shared boundary
                if (!flat[nb]) continue;
                std::vector<int> ring;
                for (const Seg &sg : bnd[f]) if (sg.nbr == nb) { ring.push_back(sg.a); ring.push_back(sg.b); }
                std::sort(ring.begin(), ring.end());
                ring.erase(std::unique(ring.begin(), ring.end()), ring.end());
                if (ring.size() < 6) continue;
                const V3 nrm = unit(fnormal[nb]);
                const V3 u = unit(cross(nrm, std::fabs(nrm.z) < 0.9 ? V3{0, 0, 1} : V3{1, 0, 0})), w = cross(nrm, u);
                V3 mean{0, 0, 0};
                for (int v : ring) mean = mean + vp[v];
                mean = mean * (1.0 / ring.size());
                double a11 = 0, a12 = 0, a22 = 0, b1 = 0, b2 = 0;
                for (int v : ring) {
                    const double x = dot(vp[v] - mean, u), y = dot(vp[v] - mean, w), q = x * x + y * y;
                    a11 += x * x; a12 += x * y; a22 += y * y; b1 += x * q; b2 += y * q;
                }
                const double dt = a11 * a22 - a12 * a12;
                if (std::fabs(dt) < 1e-18) continue;
                const double cx = (b1 * a22 - b2 * a12) / dt / -2, cy = (a11 * b2 - a12 * b1) / dt / -2;
                double rr = 0;
                for (int v : ring) rr += std::hypot(dot(vp[v] - mean, u) - cx, dot(vp[v] - mean, w) - cy);
                rr /= ring.size();
                double res = 0;
                for (int v : ring) res = std::max(res, std::fabs(std::hypot(dot(vp[v] - mean, u) - cx, dot(vp[v] - mean, w) - cy) - rr));
                if (res > ftol || rr < 1e-6) continue;  // not a circle
                cands.push_back({mean + u * cx + w * cy, nrm});
            }
            for (auto &cd : cands) {
                Rev rv;
                if (tryAxis(f, cd.first, cd.second, rv)) { rev[f] = rv; found = true; break; }
            }
            if (!found) {  // a lone sphere: centre from an algebraic fit, axis z
                Rev rv;
                const std::vector<int> &vs = faceVerts[f];
                if (vs.size() >= 10) {
                    // fit |p - q|^2 = r^2 by least squares on the means: solve the 3x3 normal equations
                    V3 mean{0, 0, 0};
                    for (int v : vs) mean = mean + vp[v];
                    mean = mean * (1.0 / vs.size());
                    double A[3][3] = {{0, 0, 0}, {0, 0, 0}, {0, 0, 0}}, B[3] = {0, 0, 0};
                    for (int v : vs) {
                        V3 d = vp[v] - mean;
                        const double q = dot(d, d), dd[3] = {d.x, d.y, d.z};
                        for (int i = 0; i < 3; ++i) { for (int j = 0; j < 3; ++j) A[i][j] += dd[i] * dd[j]; B[i] += dd[i] * q; }
                    }
                    // Cramer's rule for A * u = B, centre = mean + u / 2
                    auto det3 = [](double M[3][3]) { return M[0][0] * (M[1][1] * M[2][2] - M[1][2] * M[2][1]) - M[0][1] * (M[1][0] * M[2][2] - M[1][2] * M[2][0]) + M[0][2] * (M[1][0] * M[2][1] - M[1][1] * M[2][0]); };
                    const double dA = det3(A);
                    if (std::fabs(dA) > 1e-18) {
                        double u[3];
                        for (int k = 0; k < 3; ++k) { double M[3][3]; for (int i = 0; i < 3; ++i) for (int j = 0; j < 3; ++j) M[i][j] = j == k ? B[i] : A[i][j]; u[k] = det3(M) / dA; }
                        const V3 ctr = mean + V3{u[0], u[1], u[2]} * 0.5;
                        double rr = 0;
                        for (int v : vs) rr += len(vp[v] - ctr);
                        rr /= vs.size();
                        double res = 0;
                        for (int v : vs) res = std::max(res, std::fabs(len(vp[v] - ctr) - rr));
                        if (res <= ftol && rr > 1e-6 && rr < 20 * diag && len(ctr - mean) < 20 * diag && tryAxis(f, ctr, V3{0, 0, 1}, rv) && rv.kind == 3) { rev[f] = rv; found = true; }
                    }
                }
            }
            if (found) changed = true;
        }
        if (!changed) break;
    }
    if (dbg) {
        for (int f = 0; f < F; ++f)
            if (!flat[f] && !rev[f].kind) {
                std::set<int> nb; for (const Seg &sg : bnd[f]) nb.insert(sg.nbr);
                std::fprintf(stderr, "  no surface: face %d, %zu tris, %zu bnd segs, %zu nbrs:", f, faceTris[f].size(), bnd[f].size(), nb.size());
                for (int q : nb) std::fprintf(stderr, " %d%s", q, flat[q] ? "p" : (rev[q].kind ? "r" : "?"));
                std::fprintf(stderr, " |%s\n", why[f].c_str());
            }
    }
    // a recognised surface OCCT cannot build (a pole, a degenerate range) is faceted
    for (int f = 0; f < F; ++f) {
        if (ss_brep_cancelled()) { fail(rep, "Cancelled"); return nullptr; }
        if (!rev[f].kind) continue;
        const Rev &rv = rev[f];
        try {
            const gp_Ax3 fr(P(rv.kind >= 2 && rv.kind <= 3 ? rv.c + rv.ax * rv.z0 : rv.c), D(rv.ax), D(rv.xdir));
            BRepBuilderAPI_MakeFace mf;
            if (rv.kind == 1) mf.Init(new Geom_CylindricalSurface(fr, rv.r), 0.0, rv.span, rv.s0, rv.s1, 1e-7);
            else if (rv.kind == 2) mf.Init(new Geom_ToroidalSurface(fr, rv.R, rv.r), 0.0, rv.span, rv.s0, rv.s1, 1e-7);
            else if (rv.kind == 3) mf.Init(new Geom_SphericalSurface(fr, rv.r), 0.0, rv.span, rv.s0, rv.s1, 1e-7);
            else {
                const double cs = std::cos(rv.semi);
                mf.Init(new Geom_ConicalSurface(gp_Ax3(P(rv.c + rv.ax * rv.zref), D(rv.ax), D(rv.xdir)), rv.semi, rv.refR), 0.0, rv.span, (rv.s0 - rv.zref) / cs, (rv.s1 - rv.zref) / cs, 1e-7);
            }
            if (!mf.IsDone()) rev[f].kind = 0;
        } catch (const Standard_Failure &e) {
            if (dbg) std::fprintf(stderr, "  face %d: OCCT cannot build the recognised surface (%s)\n", f, e.GetMessageString());
            rev[f].kind = 0;
        }
    }
    // A revolved face has true circles on its end edges. Next to a face that stays faceted (chords) the two edges differ
    // by the chord's sagitta; where that is more than the sewing can close (coarse meshes: a 48-gon, not the web's 419),
    // the revolved face is faceted too. Flat faces and other revolved faces build arcs and match.
    const double sewTol = std::max(1e-7, (std::getenv("SS_BREP_SEWTOL") ? std::atof(std::getenv("SS_BREP_SEWTOL")) : 1.5e-5) * diag);
    const double sagLimit = 0.5 * sewTol;
    for (bool changed = true; changed;) {
        changed = false;
        for (int f = 0; f < F; ++f) {
            if (!rev[f].kind) continue;
            const Rev &rv = rev[f];
            const double tzr = std::max(1e-3, 0.5 * ftol);
            for (const Seg &sg : bnd[f]) {
                if (flat[sg.nbr] || rev[sg.nbr].kind) continue;
                const V3 da = vp[sg.a] - rv.c, db = vp[sg.b] - rv.c;
                const double za = dot(da, rv.ax), zb = dot(db, rv.ax);
                const double ra = len(da - rv.ax * za), rb = len(db - rv.ax * zb);
                if (std::fabs(za - zb) > tzr || std::fabs(ra - rb) > tzr) continue;  // not on an end circle
                const double L = len(vp[sg.b] - vp[sg.a]);
                const double sag = ra - std::sqrt(std::max(0.0, ra * ra - L * L / 4));
                if (sag > sagLimit) { rev[f].kind = 0; changed = true; break; }
            }
        }
    }
    if (dbg) {
        int k[5] = {0, 0, 0, 0, 0};
        for (int f = 0; f < F; ++f) ++k[rev[f].kind];
        std::fprintf(stderr, "brep: %d faces: flat %d, cylinders %d, tori %d, spheres %d, cones %d, left %d\n", F,
                     static_cast<int>(std::count(flat.begin(), flat.end(), 1)), k[1], k[2], k[3], k[4], 0);
        for (int f = 0; f < F; ++f)
            if (!flat[f] && !rev[f].kind)
                std::fprintf(stderr, "  left faceted: face %d, %zu tris, %zu boundary segs, neighbours:", f, faceTris[f].size(), bnd[f].size());
        std::fprintf(stderr, "\n");
    }

    if (std::getenv("SS_BREP_STOP")) { fail(rep, "stopped after recognition (SS_BREP_STOP)"); return nullptr; }
    // build the faces
    std::vector<TopoDS_Shape> faces;
    std::map<int, std::pair<TopoDS_Face, bool>> coons;  // free-form blends as B-spline patches (face, weak)
    auto planarFace = [&](int f) -> bool {
        std::vector<std::vector<Seg>> loops = loopsOf(f);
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
                bool arcRun = false;
                if (rev[nb].kind && segs >= 2) {  // an arc only where the run really is a circle about the neighbour's axis
                    const Rev &cy = rev[nb];
                    const double tzr = std::max(1e-3, 0.5 * ftol);
                    const V3 d0 = vp[loop[i].a] - cy.c;
                    const double z0 = dot(d0, cy.ax), r0 = len(d0 - cy.ax * z0);
                    arcRun = true;
                    for (size_t k = i; k <= j && arcRun; ++k) {
                        const V3 d = vp[loop[k].b] - cy.c;
                        const double z = dot(d, cy.ax);
                        if (std::fabs(z - z0) > tzr || std::fabs(len(d - cy.ax * z) - r0) > tzr) arcRun = false;
                    }
                }
                if (arcRun) {
                    const Rev &cy = rev[nb];
                    const bool closed = (segs == L);
                    if (closed) {
                        const V3 p0 = vp[loop[i].a];
                        const V3 d0 = p0 - cy.c;
                        const double t = dot(d0, cy.ax);
                        const V3 centre = cy.c + cy.ax * t;
                        gp_Circ circ(gp_Ax2(P(centre), D(cy.ax), D(frameX(cy.ax))), len(d0 - cy.ax * t));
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
        if (ss_brep_cancelled()) { fail(rep, "Cancelled"); return nullptr; }
        bool done = false;
        try {
        if (flat[f]) {
            done = planarFace(f);
            if (done) ++rep->planar;
        } else if (rev[f].kind) {
            const Rev &rv = rev[f];
            BRepBuilderAPI_MakeFace mf;
            const gp_Ax3 frame0(P(rv.c), D(rv.ax), D(rv.xdir));
            if (rv.kind == 1) {
                Handle(Geom_CylindricalSurface) surf = new Geom_CylindricalSurface(frame0, rv.r);
                mf.Init(surf, 0.0, rv.span, rv.s0, rv.s1, 1e-7);
                if (mf.IsDone() && rv.trimmed) {  // the holes: closed polyline wires on the surface
                    const double tzr = std::max(1e-3, 0.5 * ftol);
                    for (const auto &loop : loopsOf(f)) {
                        const V3 d0 = vp[loop[0].a] - rv.c;
                        const double z0 = dot(d0, rv.ax), r0 = len(d0 - rv.ax * z0);
                        bool circ = loop.size() >= 8;
                        for (const Seg &sg : loop) {
                            const V3 d = vp[sg.b] - rv.c;
                            const double z = dot(d, rv.ax);
                            if (std::fabs(z - z0) > tzr || std::fabs(len(d - rv.ax * z) - r0) > tzr) { circ = false; break; }
                        }
                        if (circ) continue;
                        BRepBuilderAPI_MakeWire mw;
                        for (const Seg &sg : loop) {
                            if (len(vp[sg.b] - vp[sg.a]) < 1e-12) continue;
                            mw.Add(BRepBuilderAPI_MakeEdge(P(vp[sg.a]), P(vp[sg.b])));
                        }
                        if (mw.IsDone()) mf.Add(mw.Wire());
                    }
                    ShapeFix_Face fix(mf.Face());
                    fix.Perform();
                    TopoDS_Face ff = fix.Face();
                    faces.push_back(ff);
                    ++rep->cylinders;
                    done = true;
                } else if (mf.IsDone()) ++rep->cylinders;
            } else if (rv.kind == 2) {
                Handle(Geom_ToroidalSurface) surf = new Geom_ToroidalSurface(gp_Ax3(P(rv.c + rv.ax * rv.z0), D(rv.ax), D(rv.xdir)), rv.R, rv.r);
                mf.Init(surf, 0.0, rv.span, rv.s0, rv.s1, 1e-7);
                if (mf.IsDone()) ++rep->tori;
            } else if (rv.kind == 3) {
                Handle(Geom_SphericalSurface) surf = new Geom_SphericalSurface(gp_Ax3(P(rv.c + rv.ax * rv.z0), D(rv.ax), D(rv.xdir)), rv.r);
                mf.Init(surf, 0.0, rv.span, rv.s0, rv.s1, 1e-7);
                if (mf.IsDone()) ++rep->spheres;
            } else {
                const double cs = std::cos(rv.semi);
                Handle(Geom_ConicalSurface) surf = new Geom_ConicalSurface(gp_Ax3(P(rv.c + rv.ax * rv.zref), D(rv.ax), D(rv.xdir)), rv.semi, rv.refR);
                mf.Init(surf, 0.0, rv.span, (rv.s0 - rv.zref) / cs, (rv.s1 - rv.zref) / cs, 1e-7);
                if (mf.IsDone()) ++rep->cones;
            }
            if (!done && mf.IsDone()) { faces.push_back(mf.Face()); done = true; }
        }
        if (!done && !flat[f] && !std::getenv("SS_BREP_NOCOONS")) {
            // a free-form blend of 3 or 4 sides (a side = the run along one neighbour): a Coons patch between its boundary curves
            auto loops = loopsOf(f);
            if (loops.size() == 1 && faceTris[f].size() <= 600) {
                std::vector<Seg> &loop = loops[0];
                const size_t L = loop.size();
                size_t start = 0;
                for (size_t i = 0; i < L; ++i) if (loop[i].nbr != loop[(i + L - 1) % L].nbr) { start = i; break; }
                std::rotate(loop.begin(), loop.begin() + start, loop.end());
                std::vector<std::vector<V3>> runs;
                std::vector<int> runNbr;
                for (size_t i = 0; i < L;) {
                    size_t j = i;
                    while (j + 1 < L && loop[j + 1].nbr == loop[i].nbr) ++j;
                    std::vector<V3> pts;
                    pts.push_back(vp[loop[i].a]);
                    for (size_t k = i; k <= j; ++k) pts.push_back(vp[loop[k].b]);
                    runs.push_back(pts);
                    runNbr.push_back(loop[i].nbr);
                    i = j + 1;
                }
                if (dbg) {
                    std::fprintf(stderr, "  blend face %d: %zu runs, %zu tris; run lengths (points):", f, runs.size(), faceTris[f].size());
                    for (auto &r : runs) { double ln = 0; for (size_t i = 1; i < r.size(); ++i) ln += len(r[i] - r[i - 1]); std::fprintf(stderr, " %.2f(%zu)", ln, r.size()); }
                    std::fprintf(stderr, "\n");
                    for (size_t ri = 0; ri < runs.size(); ++ri) {
                        const auto &r = runs[ri];
                        std::fprintf(stderr, "    run %zu (nbr %d): from %.2f %.2f %.2f to %.2f %.2f %.2f; sharp corners:", ri, runNbr[ri], r.front().x, r.front().y, r.front().z, r.back().x, r.back().y, r.back().z);
                        for (size_t i = 1; i + 1 < r.size(); ++i) {
                            const V3 d1 = unit(r[i] - r[i - 1]), d2 = unit(r[i + 1] - r[i]);
                            const double ang = std::acos(std::max(-1.0, std::min(1.0, dot(d1, d2)))) * 180 / M_PI;
                            if (ang > 12) std::fprintf(stderr, " [%zu: %.0f deg at %.2f %.2f %.2f]", i, ang, r[i].x, r[i].y, r[i].z);
                        }
                        std::fprintf(stderr, "\n");
                    }
                }
                if (runs.size() == 4) {
                    // transfinite (Coons) grid from the four sides resampled by arc length, then a B-spline surface through the grid.
                    // The corner the grid starts at is tried four ways; the one whose surface area matches the mesh patch best is kept.
                    const int N = 64;
                    int sampleMode = 0;  // 0: by arc length, 1: by vertex index
                    std::vector<double> fracU, fracV;  // mode 2: the grid lines are the union of the vertices' arc-length fractions
                    auto cleaned = [&](const std::vector<V3> &pts, bool reverse) {
                        std::vector<V3> q;
                        for (const V3 &p : pts) if (q.empty() || len(p - q.back()) > 1e-9) q.push_back(p);
                        if (reverse) std::reverse(q.begin(), q.end());
                        return q;
                    };
                    auto fractionsOf = [&](const std::vector<V3> &q) {
                        std::vector<double> fr(q.size(), 0.0);
                        for (size_t i = 1; i < q.size(); ++i) fr[i] = fr[i - 1] + len(q[i] - q[i - 1]);
                        for (double &x : fr) x /= std::max(1e-30, fr.back());
                        return fr;
                    };
                    auto sample = [&](const std::vector<V3> &pts, bool reverse, const std::vector<double> *fr = nullptr) {
                        std::vector<V3> q;
                        for (const V3 &p : pts) if (q.empty() || len(p - q.back()) > 1e-9) q.push_back(p);
                        if (reverse) std::reverse(q.begin(), q.end());
                        std::vector<double> cum(q.size(), 0.0);
                        for (size_t i = 1; i < q.size(); ++i) cum[i] = cum[i - 1] + (sampleMode == 0 ? len(q[i] - q[i - 1]) : 1.0);
                        const int cnt = fr ? static_cast<int>(fr->size()) : N;
                        std::vector<V3> out(cnt);
                        for (int k = 0; k < cnt; ++k) {
                            const double target = cum.back() * (fr ? (*fr)[k] : static_cast<double>(k) / (N - 1));
                            size_t i = 1;
                            while (i + 1 < q.size() && cum[i] < target) ++i;
                            const double seg = cum[i] - cum[i - 1];
                            const double t = seg > 0 ? (target - cum[i - 1]) / seg : 0;
                            out[k] = q[i - 1] + (q[i] - q[i - 1]) * std::min(1.0, std::max(0.0, t));
                        }
                        return out;
                    };
                    double meshArea = 0;
                    for (int t : faceTris[f]) meshArea += 0.5 * len(cross(vp[tv[3 * t + 1]] - vp[tv[3 * t]], vp[tv[3 * t + 2]] - vp[tv[3 * t]]));
                    TopoDS_Face best;
                    double bestErr = 1e300;
                    static const int order[12] = {0, 1, 2, 3, 8, 9, 10, 11, 4, 5, 6, 7};  // arc length, then the vertices' union, then the index parametrisation
                    for (int vi = 0; vi < 12; ++vi) {
                        const int variant = order[vi];
                        if (bestErr < 0.05 && vi >= 4) break;  // a good one among the first four: no need for the slower ones
                        const int rot = variant % 4;
                        sampleMode = variant / 4 == 2 ? 0 : variant / 4;
                        const bool unionMode = variant >= 8;
                        const auto &r0 = runs[rot], &r1 = runs[(rot + 1) % 4], &r2 = runs[(rot + 2) % 4], &r3 = runs[(rot + 3) % 4];
                        std::vector<double> fu, fv;
                        if (unionMode) {
                            std::vector<double> a = fractionsOf(cleaned(r0, false)), b = fractionsOf(cleaned(r2, true));
                            fu = a; fu.insert(fu.end(), b.begin(), b.end());
                            std::vector<double> c = fractionsOf(cleaned(r1, false)), d = fractionsOf(cleaned(r3, true));
                            fv = c; fv.insert(fv.end(), d.begin(), d.end());
                            for (int k = 1; k < 10; ++k) fv.push_back(k / 10.0);
                            for (auto *v : {&fu, &fv}) {
                                std::sort(v->begin(), v->end());
                                std::vector<double> u2;
                                for (double x : *v) if (u2.empty() || x - u2.back() > 1e-6) u2.push_back(x);
                                *v = u2;
                            }
                        }
                        const std::vector<V3> B = sample(r0, false, unionMode ? &fu : nullptr), R = sample(r1, false, unionMode ? &fv : nullptr), T = sample(r2, true, unionMode ? &fu : nullptr), Lf = sample(r3, true, unionMode ? &fv : nullptr);
                        const int NU = static_cast<int>(B.size()), NV = static_cast<int>(R.size());
                        const V3 P0 = B[0], P1 = B[NU - 1], P2 = T[NU - 1], P3 = T[0];
                        const double cornerErr = std::max(std::max(len(R[0] - P1), len(R[NV - 1] - P2)), std::max(len(Lf[0] - P0), len(Lf[NV - 1] - P3)));
                        if (cornerErr >= 1e-6) continue;
                        TColgp_Array2OfPnt grid(1, NU, 1, NV);
                        const std::vector<double> uf = unionMode ? fu : std::vector<double>(), vf = unionMode ? fv : std::vector<double>();
                        for (int i = 0; i < NU; ++i)
                            for (int j = 0; j < NV; ++j) {
                                const double u = unionMode ? uf[i] : static_cast<double>(i) / (NU - 1), v = unionMode ? vf[j] : static_cast<double>(j) / (NV - 1);
                                const V3 pt = B[i] * (1 - v) + T[i] * v + Lf[j] * (1 - u) + R[j] * u
                                              - (P0 * ((1 - u) * (1 - v)) + P1 * (u * (1 - v)) + P2 * (u * v) + P3 * ((1 - u) * v));
                                grid.SetValue(i + 1, j + 1, P(pt));
                            }
                        GeomAPI_PointsToBSplineSurface fit(grid, 3, 8, GeomAbs_C2, 1e-3);
                        if (!fit.IsDone()) continue;
                        BRepBuilderAPI_MakeFace mfc(fit.Surface(), 1e-7);
                        if (!mfc.IsDone()) continue;
                        // how well the surface follows the mesh patch: the farthest triangle centre from the surface
                        double err = 0;
                        for (int t : faceTris[f]) {
                            {  // a needle triangle (the spike that was cut off the boundary) says nothing about the surface
                                const V3 &ta = vp[tv[3 * t]], &tb = vp[tv[3 * t + 1]], &tc = vp[tv[3 * t + 2]];
                                const double ar = 0.5 * len(cross(tb - ta, tc - ta));
                                const double le = std::max(len(tb - ta), std::max(len(tc - tb), len(ta - tc)));
                                if (std::getenv("SS_BREP_NEEDLES") && ar < 1e-3 * le * le) continue;  // off: it made face 51 look good and the shell then did not close
                            }
                            const V3 cen = (vp[tv[3 * t]] + vp[tv[3 * t + 1]] + vp[tv[3 * t + 2]]) * (1.0 / 3);
                            GeomAPI_ProjectPointOnSurf proj(P(cen), fit.Surface());
                            err = std::max(err, proj.NbPoints() > 0 ? proj.LowerDistance() : 1e9);
                        }
                        // and how well its four boundary curves follow the mesh boundary (they must sew to the neighbours' edges)
                        double bErr = 0;
                        {
                            Handle(Geom_BSplineSurface) bs = fit.Surface();
                            Standard_Real u0, u1, v0, v1;
                            bs->Bounds(u0, u1, v0, v1);
                            Handle(Geom_Curve) iso[4] = {bs->UIso(u0), bs->UIso(u1), bs->VIso(v0), bs->VIso(v1)};
                            for (const Seg &sg : loop) {
                                double dmin = 1e9;
                                for (auto &c : iso) {
                                    GeomAPI_ProjectPointOnCurve pc(P(vp[sg.a]), c);
                                    if (pc.NbPoints() > 0) dmin = std::min(dmin, pc.LowerDistance());
                                }
                                bErr = std::max(bErr, dmin);
                            }
                        }
                        if (dbg) std::fprintf(stderr, "  coons face %d variant %d: farthest triangle centre %.4f mm, boundary off by up to %.4f mm\n", f, variant, err, bErr);
                        if (bErr > 0.5 * sewTol) continue;
                        {  // the surface must stay inside the patch's box (a fit can swing far outside it)
                            Bnd_Box bb;
                            BRepBndLib::Add(mfc.Face(), bb);
                            double x0, y0, z0, x1, y1, z1;
                            bb.Get(x0, y0, z0, x1, y1, z1);
                            V3 plo = vp[tv[3 * faceTris[f][0]]], phi = plo;
                            for (int v : faceVerts[f]) {
                                plo = {std::min(plo.x, vp[v].x), std::min(plo.y, vp[v].y), std::min(plo.z, vp[v].z)};
                                phi = {std::max(phi.x, vp[v].x), std::max(phi.y, vp[v].y), std::max(phi.z, vp[v].z)};
                            }
                            const double mg = 0.05 * len(phi - plo) + 0.5;
                            const bool inside = x0 > plo.x - mg && y0 > plo.y - mg && z0 > plo.z - mg && x1 < phi.x + mg && y1 < phi.y + mg && z1 < phi.z + mg;
                            if (dbg && !inside) std::fprintf(stderr, "  coons face %d variant %d: surface leaves the patch box\n", f, variant);
                            if (!inside) continue;
                        }
                        // prefer the arc-length parametrisation (it keeps the boundary shape); the index one only if it is clearly better
                        const double penalty = (variant >= 4 && variant < 8) ? 0.05 : 0.0;
                        if (err + penalty < bestErr) { bestErr = err + penalty; best = mfc.Face(); }
                    }
                    if (!best.IsNull() && bestErr < 1.0) {  // a patch with no interior vertices is a coarse fan: the exact boundary matters more (checked above), the centres only within a millimetre
                        coons[f] = {best, bestErr > 0.05};  // weak: it follows the mesh's triangle centres only loosely
                        done = true;
                    }
                }
            }
        }
        } catch (const Standard_Failure &e) {
            if (dbg) std::fprintf(stderr, "  face %d: OCCT %s, faceted instead\n", f, e.GetMessageString());
            done = false;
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
    if (rep->planar + rep->cylinders + rep->tori + rep->spheres + rep->cones + static_cast<int>(coons.size()) + rep->faceted_faces != F) { fail(rep, "a face was not counted"); }

    // the blends as B-spline patches; if the shell does not close with them, the weak ones, then all of them, go back to triangles
    auto trianglesOf = [&](int f, std::vector<TopoDS_Shape> &out) {
        for (int t : faceTris[f]) {
            const V3 &a = vp[tv[3 * t]], &b = vp[tv[3 * t + 1]], &c = vp[tv[3 * t + 2]];
            if (len(cross(b - a, c - a)) < 1e-14) continue;
            BRepBuilderAPI_MakePolygon poly(P(a), P(b), P(c), true);
            BRepBuilderAPI_MakeFace mf(poly.Wire(), true);
            if (mf.IsDone()) out.push_back(mf.Face());
        }
    };
    const int nCoons = static_cast<int>(coons.size());
    bool anyWeak = false;
    for (auto &kv : coons) anyWeak = anyWeak || kv.second.second;
    ss_brep *result = nullptr;
    for (int mode = 0; mode < 3 && !result; ++mode) {
        if (mode == 1 && !anyWeak) continue;
        if (mode == 2 && coons.empty()) break;
    const auto t1 = Clock::now();
    try {
        std::vector<TopoDS_Shape> all = faces;
        int used = 0, fallback = 0, fallbackTris = 0;
        for (auto &kv : coons) {
            if (mode == 0 || (mode == 1 && !kv.second.second)) { all.push_back(kv.second.first); ++used; }
            else { const size_t before = all.size(); trianglesOf(kv.first, all); ++fallback; fallbackTris += static_cast<int>(all.size() - before); }
        }
        rep->filled = used;
        rep->faceted_faces = (rep->faceted_faces - (mode == 0 ? 0 : 0));
        rep->brep_faces = 0;
        std::snprintf(rep->err, sizeof rep->err, "%s", "");
        BRepBuilderAPI_Sewing sew(sewTol);
        for (const TopoDS_Shape &f : all) sew.Add(f);
        { Handle(SsCancelWatch) w = new SsCancelWatch; sew.Perform(w->Start()); }
        if (ss_brep_cancelled()) { fail(rep, "Cancelled"); return nullptr; }
        rep->free_edges = sew.NbFreeEdges();
        if (std::getenv("SS_BREP_DEBUG"))
            for (int i = 1; i <= std::min(12, sew.NbFreeEdges()); ++i) {
                GProp_GProps lp;
                BRepGProp::LinearProperties(sew.FreeEdge(i), lp);
                const gp_Pnt c = lp.CentreOfMass();
                std::fprintf(stderr, "  free edge %d: length %.3f centre %.2f %.2f %.2f\n", i, lp.Mass(), c.X(), c.Y(), c.Z());
                std::set<int> near;
                for (int ff = 0; ff < F; ++ff)
                    for (const Seg &sg : bnd[ff]) {
                        const V3 mid = (vp[sg.a] + vp[sg.b]) * 0.5;
                        if (len(mid - V3{c.X(), c.Y(), c.Z()}) < 3.0) near.insert(ff);
                    }
                std::fprintf(stderr, "    mesh faces with boundary within 3 mm:");
                for (int q : near) std::fprintf(stderr, " %d%s", q, flat[q] ? "p" : (rev[q].kind ? (rev[q].trimmed ? "t" : "r") : (coons.count(q) ? "c" : "?")));
                std::fprintf(stderr, "\n");
            }
        rep->multiple_edges = sew.NbMultipleEdges();
        TopoDS_Shape sewn = sew.SewedShape();
        rep->ms_sew = msSince(t1);
        TopoDS_Shell shell;
        int shells = 0;
        if (sewn.ShapeType() == TopAbs_SHELL) { shell = TopoDS::Shell(sewn); shells = 1; }
        else for (TopExp_Explorer ex(sewn, TopAbs_SHELL); ex.More(); ex.Next()) { shell = TopoDS::Shell(ex.Current()); ++shells; }
        if (shells != 1) { std::snprintf(rep->err, sizeof rep->err, "sewing gave %d shells (free edges %d)", shells, rep->free_edges); continue; }
        BRepBuilderAPI_MakeSolid ms(shell);
        TopoDS_Solid solid = ms.Solid();
        ShapeFix_Solid sfs(solid);
        sfs.Perform();
        TopoDS_Shape fixed = sfs.Solid();
        if (!BRepCheck_Analyzer(fixed).IsValid() && !std::getenv("SS_BREP_NOFIX")) {  // tolerances and pcurves of the sewn edges
            ShapeFix_Shape sfsh(fixed);
            sfsh.Perform();
            fixed = sfsh.Shape();
        }
        for (TopExp_Explorer ex(fixed, TopAbs_FACE); ex.More(); ex.Next()) ++rep->brep_faces;
        rep->valid = BRepCheck_Analyzer(fixed).IsValid() ? 1 : 0;
        if (!rep->valid && std::getenv("SS_BREP_DEBUG")) {  // which faces fail the check
            int bad = 0;
            for (TopExp_Explorer ex(fixed, TopAbs_FACE); ex.More(); ex.Next()) {
                BRepCheck_Analyzer one(ex.Current());
                if (!one.IsValid()) {
                    ++bad;
                    if (bad <= 12) {
                        GProp_GProps g;
                        BRepGProp::SurfaceProperties(ex.Current(), g);
                        const gp_Pnt c = g.CentreOfMass();
                        Handle(Geom_Surface) sf = BRep_Tool::Surface(TopoDS::Face(ex.Current()));
                        std::fprintf(stderr, "  invalid face: %s area %.2f centre %.1f %.1f %.1f\n", sf.IsNull() ? "?" : sf->DynamicType()->Name(), g.Mass(), c.X(), c.Y(), c.Z());
                        const Handle(BRepCheck_Result) &res = one.Result(ex.Current());
                        for (const auto &st : res->Status()) std::fprintf(stderr, "    status %d\n", static_cast<int>(st));
                        for (TopExp_Explorer ew(ex.Current(), TopAbs_WIRE); ew.More(); ew.Next())
                            for (const auto &st : one.Result(ew.Current())->Status()) std::fprintf(stderr, "    wire status %d\n", static_cast<int>(st));
                        for (TopExp_Explorer ee(ex.Current(), TopAbs_EDGE); ee.More(); ee.Next())
                            for (const auto &st : one.Result(ee.Current())->Status()) if (st != BRepCheck_NoError) std::fprintf(stderr, "    edge status %d\n", static_cast<int>(st));
                    }
                }
            }
            std::fprintf(stderr, "  %d invalid faces\n", bad);
        }
        GProp_GProps gp;
        BRepGProp::VolumeProperties(fixed, gp);
        rep->volume_brep = gp.Mass();
        if (rep->volume_brep < 0) { fixed.Reverse(); rep->volume_brep = -rep->volume_brep; }
        if (rep->free_edges != 0 && mode < 2 && nCoons > 0) continue;  // try again with fewer B-spline patches
        rep->faceted_faces += fallback;
        rep->faceted_tris += fallbackTris;
        ss_brep *b = new ss_brep;
        b->solid = fixed;
        b->diag = diag;
        result = b;
    } catch (const Standard_Failure &e) {
        std::snprintf(rep->err, sizeof rep->err, "OCCT: %s", e.GetMessageString());
        continue;
    }
    }
    (void)nCoons;
    return result;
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
