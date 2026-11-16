// Step 8.1: mesh to B-rep recovery and back (see ss_brep.h). Works only through the public C API (encode, faces,
// cylinders), so it does not depend on the mesh internals.
#include "ss_brep.h"

#include <algorithm>
#include <chrono>
#include <cmath>
#include <cstdio>
#include <cstring>
#include <cstdlib>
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
#include <Geom_ConicalSurface.hxx>
#include <Geom_CylindricalSurface.hxx>
#include <Geom_SphericalSurface.hxx>
#include <Geom_ToroidalSurface.hxx>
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

    // ---- faces of revolution ----
    const bool dbg = std::getenv("SS_BREP_DEBUG") != nullptr;
    const double ftol = std::max(1e-6, 2e-5 * diag);  // vertices of a recovered surface lie on it within this
    std::vector<Rev> rev(F);
    std::vector<std::vector<int>> faceVerts(F);
    for (int f = 0; f < F; ++f) {
        std::vector<int> &vs = faceVerts[f];
        for (int t : faceTris[f]) for (int k = 0; k < 3; ++k) vs.push_back(tv[3 * t + k]);
        std::sort(vs.begin(), vs.end());
        vs.erase(std::unique(vs.begin(), vs.end()), vs.end());
    }
    // finish a candidate (kind, axis, profile numbers set): the profile range, the turn, and the check that the boundary is
    // exactly the parameter rectangle. False if the face is not such a patch.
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
        const double stol = rv.kind == 2 || rv.kind == 3 ? 1e-5 : ftol;
        auto atEnd = [&](int v) {
            double x = sOf(v);
            if (rv.kind == 2) x = rv.s0 + std::fmod(std::fmod(x - rv.s0, 2 * M_PI) + 2 * M_PI, 2 * M_PI);
            return std::fabs(x - rv.s0) < stol || std::fabs(x - rv.s1) < stol;
        };
        bool seams = false;
        std::vector<double> seamAng;
        for (const Seg &sg : bnd[f]) {
            const bool endA = atEnd(sg.a), endB = atEnd(sg.b);
            double sa = sOf(sg.a), sb = sOf(sg.b);
            bool same = std::fabs(sa - sb) < stol;
            if (rv.kind == 2) same = std::fabs(std::remainder(sa - sb, 2 * M_PI)) < stol;
            if (endA && endB && same) continue;
            seams = true;
            for (int v : {sg.a, sg.b}) { V3 d = vp[v] - rv.c; seamAng.push_back(std::atan2(dot(d, e2), dot(d, e1))); }
        }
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
    // fit a profile (rho, z) of the face's vertices about the axis (c, a) as a line (cone, cylinder) or a circle (torus, sphere)
    auto tryAxis = [&](int f, V3 c, V3 a, Rev &out) -> bool {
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
        if (lineRes < ftol && szz > 1e-12) {
            const double k = srz / szz, b = mr - k * mz;
            if (std::fabs(k) < 1e-6) return false;  // a cylinder: handled by the API fit
            rv.kind = 4;
            rv.semi = std::atan(k);
            double zmin = 1e300;
            for (double v : z) zmin = std::min(zmin, v);
            rv.zref = zmin; rv.refR = b + k * zmin;
            if (rv.refR < -ftol) return false;
            if (!finish(f, rv)) return false;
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
        if (res > ftol || rr < 1e-6 || rr > 20 * diag) return false;
        const double R0 = mr + cx, Z0 = mz + cy;
        rv.r = rr; rv.z0 = Z0;
        if (std::fabs(R0) < std::max(ftol, 1e-4 * rr)) { rv.kind = 3; rv.R = 0; }
        else if (R0 > 0) { rv.kind = 2; rv.R = R0; }
        else return false;
        if (!finish(f, rv)) return false;
        out = rv; return true;
    };
    // pass 1: cylinders from the API's fit
    for (int f = 0; f < F; ++f) {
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
        if (!onSurface || !finish(f, rv)) continue;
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
            for (int nb : nbrs) {
                if (flat[nb]) continue;
                V3 c{}, a{};
                if (rev[nb].kind) { c = rev[nb].c; a = rev[nb].ax; }
                else {
                    double ci[8];
                    if (!ss_mesh_face_cylinder(m, nb, ci)) continue;
                    c = {ci[1], ci[2], ci[3]}; a = {ci[4], ci[5], ci[6]};
                }
                Rev rv;
                if (tryAxis(f, c, a, rv)) { rev[f] = rv; found = true; break; }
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
                        if (res <= ftol && rr > 1e-6 && rr < 20 * diag && tryAxis(f, ctr, V3{0, 0, 1}, rv) && rv.kind == 3) { rev[f] = rv; found = true; }
                    }
                }
            }
            if (found) changed = true;
        }
        if (!changed) break;
    }
    // a revolved face is only kept if every neighbour is a flat face or a kept revolved face (the circles must match)
    for (bool changed = true; changed;) {
        changed = false;
        for (int f = 0; f < F; ++f) {
            if (!rev[f].kind) continue;
            for (const Seg &sg : bnd[f])
                if (!(flat[sg.nbr] || rev[sg.nbr].kind)) { rev[f].kind = 0; changed = true; break; }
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
                bool arcRun = false;
                if (rev[nb].kind && segs >= 2) {
                    arcRun = true;
                    if (segs != L) {  // a straight run (a meridian seam) stays lines
                        const V3 pa = vp[loop[i].a], pe = vp[loop[j].b];
                        const V3 ch = pe - pa;
                        double dev = 0;
                        for (size_t k = i; k <= j; ++k) {
                            const V3 q = vp[loop[k].b] - pa;
                            dev = std::max(dev, len(q - ch * (dot(q, ch) / std::max(1e-30, dot(ch, ch)))));
                        }
                        if (dev < ftol) arcRun = false;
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
        bool done = false;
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
                if (mf.IsDone()) ++rep->cylinders;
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
            if (mf.IsDone()) { faces.push_back(mf.Face()); done = true; }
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
    if (rep->planar + rep->cylinders + rep->tori + rep->spheres + rep->cones + rep->faceted_faces != F) { fail(rep, "a face was not counted"); }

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
