// Move / Rotate one face of a body (milestone 6, step 6.6), ported from the web build v27
// (reference/solidsketch_v27.html: applyMove for a face, movePlanarFace, moveCylinderFace with fillBore / boreTool /
// cutBore, moveHole, transformSurface, warpChecked / warpIsValid / trianglesIntersect, findCylSurf, resolveSurf, clean).
// Every step works on the body's welded mesh (Topo: the same triangles as ss_mesh_render_data) and Manifold (double
// precision), as the web build does with its display mesh and Manifold.
#include "sscore.h"

#include "manifold_bridge.hpp"
#include "mesh_handle.hpp"
#include "surfaces.hpp"
#include "facemove.hpp"

#include <algorithm>
#include <array>
#include <cmath>
#include <cstdint>
#include <functional>
#include <map>
#include <memory>
#include <set>
#include <stdexcept>
#include <string>
#include <unordered_map>
#include <unordered_set>
#include <vector>

namespace ss {
namespace {

using V3 = std::array<double, 3>;
constexpr double kPi = 3.14159265358979323846;

V3 sub(const V3 &a, const V3 &b) { return {a[0] - b[0], a[1] - b[1], a[2] - b[2]}; }
V3 add(const V3 &a, const V3 &b) { return {a[0] + b[0], a[1] + b[1], a[2] + b[2]}; }
V3 mul(const V3 &a, double s) { return {a[0] * s, a[1] * s, a[2] * s}; }
double dot(const V3 &a, const V3 &b) { return a[0] * b[0] + a[1] * b[1] + a[2] * b[2]; }
V3 cross(const V3 &a, const V3 &b) { return {a[1] * b[2] - a[2] * b[1], a[2] * b[0] - a[0] * b[2], a[0] * b[1] - a[1] * b[0]}; }
double len(const V3 &a) { return std::sqrt(dot(a, a)); }
V3 unit(const V3 &a) {
    const double l = len(a);
    return l > 0 ? mul(a, 1 / l) : a;
}
V3 xform(const double M[16], const V3 &p) {
    return {M[0] * p[0] + M[4] * p[1] + M[8] * p[2] + M[12], M[1] * p[0] + M[5] * p[1] + M[9] * p[2] + M[13],
            M[2] * p[0] + M[6] * p[1] + M[10] * p[2] + M[14]};
}
V3 at(const std::vector<double> &P, int v) { return {P[3 * v], P[3 * v + 1], P[3 * v + 2]}; }
V3 lerp(const V3 &a, const V3 &b, double f) { return {a[0] + (b[0] - a[0]) * f, a[1] + (b[1] - a[1]) * f, a[2] + (b[2] - a[2]) * f}; }

// A result the web build refuses ("Operation failed because the resulting body wouldn't be valid").
struct Refused : std::runtime_error {
    Refused() : std::runtime_error("Operation failed because the resulting body wouldn't be valid") {}
};

manifold::mat3x4 frame_of(const double M[16]) {
    return manifold::mat3x4({M[0], M[1], M[2]}, {M[4], M[5], M[6]}, {M[8], M[9], M[10]}, {M[12], M[13], M[14]});
}

double box_diag(const manifold::Manifold &m) {
    const manifold::Box b = m.BoundingBox();
    return std::hypot(std::hypot(b.max.x - b.min.x, b.max.y - b.min.y), b.max.z - b.min.z);
}

// web clean: Manifold's simplify at 2e-6 of the size, kept only if something is left
manifold::Manifold clean(const manifold::Manifold &m) {
    try {
        const manifold::Manifold r = m.Simplify(std::max(1e-9, 2e-6 * box_diag(m)));
        return r.Volume() > 1e-12 ? r : m;
    } catch (...) {
        return m;
    }
}

// A solid from welded points and triangles (web: Manifold.ofMesh / manifold.warp, the triangles kept as they are).
manifold::Manifold solid_of(const std::vector<double> &P, const std::vector<int> &I) {
    manifold::MeshGL64 g;
    g.numProp = 3;
    g.vertProperties.assign(P.begin(), P.end());
    g.triVerts.assign(I.begin(), I.end());
    manifold::Manifold m(g);
    if (m.Status() != manifold::Manifold::Error::NoError) throw std::runtime_error("Manifold: mesh rejected");
    return m;
}

// Runs of a face move's result (owner 6.6g): the moved face is a run of its own (one face, never joined to a wall it
// meets at a shallow angle, so it is found again exactly), and the runs the body had (a lifted hole's wall, a face moved
// before) are carried on. face_run: the moved face's run; old: the body's runs per triangle (or null); id_run: filled
// with Manifold original id -> run.
struct FaceRuns {
    const std::vector<int> *old = nullptr;
    int face_run = 0;
    std::map<std::uint32_t, int> id_run;
};

// solid_of with a run per triangle: the triangles go in grouped by run, each run its own Manifold original id
manifold::Manifold solid_of(const std::vector<double> &P, const std::vector<int> &I, const std::vector<int> &run, FaceRuns *fr) {
    if (!fr || run.size() * 3 != I.size()) return solid_of(P, I);
    std::map<int, std::vector<int>> by;
    for (size_t t = 0; t < run.size(); ++t) by[run[t]].push_back(static_cast<int>(t));
    manifold::MeshGL64 g;
    g.numProp = 3;
    g.vertProperties.assign(P.begin(), P.end());
    g.triVerts.reserve(I.size());
    g.runIndex = {0};
    const std::uint32_t id0 = manifold::Manifold::ReserveIDs(static_cast<std::uint32_t>(by.size()));
    std::uint32_t k = 0;
    for (const auto &kv : by) {
        for (int t : kv.second) g.triVerts.insert(g.triVerts.end(), {static_cast<std::uint64_t>(I[3 * t]), static_cast<std::uint64_t>(I[3 * t + 1]), static_cast<std::uint64_t>(I[3 * t + 2])});
        g.runIndex.push_back(g.triVerts.size());
        g.runOriginalID.push_back(id0 + k);
        fr->id_run[id0 + k] = kv.first;
        ++k;
    }
    manifold::Manifold m(g);
    if (m.Status() != manifold::Manifold::Error::NoError) throw std::runtime_error("Manifold: mesh rejected");
    return m;
}

// the run of each of the topology's triangles in a face move of surf: the face's own, else the body's
std::vector<int> tri_runs(const Topo &T, int surf, const FaceRuns &fr) {
    std::vector<int> r(T.surf.size(), 0);
    for (size_t t = 0; t < r.size(); ++t)
        r[t] = T.surf[t] == surf ? fr.face_run : fr.old && fr.old->size() == r.size() ? (*fr.old)[t] : 0;
    return r;
}

// ---- web trianglesIntersect and warpIsValid: a moved mesh must not collapse, turn over, fold or pierce itself ----

bool triangles_intersect(const std::vector<double> &P, int a0, int a1, int a2, int b0, int b1, int b2, double eps) {
    const auto S = [&](int i, int j) { return V3{P[i] - P[j], P[i + 1] - P[j + 1], P[i + 2] - P[j + 2]}; };
    const auto A = [&](int i) { return V3{P[i], P[i + 1], P[i + 2]}; };
    const V3 N2 = cross(S(b1, b0), S(b2, b0));
    const double d2 = -dot(N2, A(b0));
    {
        const V3 N1p = cross(S(a1, a0), S(a2, a0));
        if (len(cross(N1p, N2)) < 1e-6 * len(N1p) * len(N2)) return false;  // parallel planes: the fold check's case
    }
    double dv0 = dot(N2, A(a0)) + d2, dv1 = dot(N2, A(a1)) + d2, dv2 = dot(N2, A(a2)) + d2;
    const double e2 = eps * len(N2);
    const V3 N1 = cross(S(a1, a0), S(a2, a0));
    const double d1 = -dot(N1, A(a0));
    double du0 = dot(N1, A(b0)) + d1, du1 = dot(N1, A(b1)) + d1, du2 = dot(N1, A(b2)) + d1;
    const double e1 = eps * len(N1);
    if (std::max({std::fabs(dv0), std::fabs(dv1), std::fabs(dv2)}) < 20 * e2 &&
        std::max({std::fabs(du0), std::fabs(du1), std::fabs(du2)}) < 20 * e1)
        return false;
    if (std::fabs(dv0) < e2) dv0 = 0;
    if (std::fabs(dv1) < e2) dv1 = 0;
    if (std::fabs(dv2) < e2) dv2 = 0;
    if ((dv0 > 0 && dv1 > 0 && dv2 > 0) || (dv0 < 0 && dv1 < 0 && dv2 < 0)) return false;
    if (std::fabs(du0) < e1) du0 = 0;
    if (std::fabs(du1) < e1) du1 = 0;
    if (std::fabs(du2) < e1) du2 = 0;
    if ((du0 > 0 && du1 > 0 && du2 > 0) || (du0 < 0 && du1 < 0 && du2 < 0)) return false;
    const V3 D = cross(N1, N2);
    int idx = 0;
    if (std::fabs(D[1]) > std::fabs(D[idx])) idx = 1;
    if (std::fabs(D[2]) > std::fabs(D[idx])) idx = 2;
    const auto iv = [](double v0, double v1, double v2, double D0, double D1, double D2, double out[2]) {
        if (D0 * D1 > 0) { out[0] = v2 + (v0 - v2) * D2 / (D2 - D0); out[1] = v2 + (v1 - v2) * D2 / (D2 - D1); return true; }
        if (D0 * D2 > 0) { out[0] = v1 + (v0 - v1) * D1 / (D1 - D0); out[1] = v1 + (v2 - v1) * D1 / (D1 - D2); return true; }
        if (D1 * D2 > 0 || D0 != 0) { out[0] = v0 + (v1 - v0) * D0 / (D0 - D1); out[1] = v0 + (v2 - v0) * D0 / (D0 - D2); return true; }
        if (D1 != 0) { out[0] = v1 + (v0 - v1) * D1 / (D1 - D0); out[1] = v1 + (v2 - v1) * D1 / (D1 - D2); return true; }
        if (D2 != 0) { out[0] = v2 + (v0 - v2) * D2 / (D2 - D0); out[1] = v2 + (v1 - v2) * D2 / (D2 - D1); return true; }
        return false;  // coplanar
    };
    double Ai[2], Bi[2];
    if (!iv(P[a0 + idx], P[a1 + idx], P[a2 + idx], dv0, dv1, dv2, Ai)) return false;
    if (!iv(P[b0 + idx], P[b1 + idx], P[b2 + idx], du0, du1, du2, Bi)) return false;
    const double a_lo = std::min(Ai[0], Ai[1]), a_hi = std::max(Ai[0], Ai[1]);
    const double b_lo = std::min(Bi[0], Bi[1]), b_hi = std::max(Bi[0], Bi[1]);
    const double tol = eps * 10;
    return !(a_hi < b_lo + tol || b_hi < a_lo + tol);
}

bool warp_is_valid(const std::vector<double> &P0, const std::vector<double> &P1, const std::vector<int> &I) {
    const int nt = static_cast<int>(I.size() / 3), nv = static_cast<int>(P0.size() / 3);
    double vol = 0;
    for (int t = 0; t < nt; ++t) {
        const V3 a = at(P1, I[3 * t]), b = at(P1, I[3 * t + 1]), c = at(P1, I[3 * t + 2]);
        vol += dot(a, cross(b, c));
    }
    if (!(vol / 6 > 1e-12)) return false;
    std::vector<char> moved(nv, 0);
    V3 mn{INFINITY, INFINITY, INFINITY}, mx{-INFINITY, -INFINITY, -INFINITY};
    for (int v = 0; v < nv; ++v) {
        for (int k = 0; k < 3; ++k) mn[k] = std::min(mn[k], P1[3 * v + k]), mx[k] = std::max(mx[k], P1[3 * v + k]);
        for (int k = 0; k < 3; ++k)
            if (std::fabs(P0[3 * v + k] - P1[3 * v + k]) > 1e-12) moved[v] = 1;
    }
    double diag = len(sub(mx, mn));
    if (!(diag > 0)) diag = 1;
    const double eps = 2e-6 * diag;
    const auto nrm = [](const std::vector<double> &P, int i, int j, int k) {
        const V3 a = at(P, i);
        return cross(sub(at(P, j), a), sub(at(P, k), a));
    };
    std::vector<int> touched;
    std::vector<V3> N1(nt, V3{0, 0, 0});
    for (int t = 0; t < nt; ++t) {
        const int i = I[3 * t], j = I[3 * t + 1], k = I[3 * t + 2];
        const V3 n1 = nrm(P1, i, j, k);
        const double l1 = len(n1);
        if (l1 > 0) N1[t] = mul(n1, 1 / l1);
        if (!(moved[i] || moved[j] || moved[k])) continue;
        touched.push_back(t);
        const V3 n0 = nrm(P0, i, j, k);
        const double l0 = len(n0);
        if (l0 < 1e-30) continue;
        if (l1 < 1e-9 * l0 || dot(n0, n1) / (l0 * l1) < 0.02) return false;
    }
    // folds: two triangles sharing an edge folded flat onto each other (a knife edge the body had stays allowed)
    const auto folded_before = [&](int r, int t) {
        const V3 a = nrm(P0, I[3 * r], I[3 * r + 1], I[3 * r + 2]), b = nrm(P0, I[3 * t], I[3 * t + 1], I[3 * t + 2]);
        const double la = len(a), lb = len(b);
        if (la < 1e-30 || lb < 1e-30) return true;
        return dot(a, b) / (la * lb) < -0.9;
    };
    std::vector<char> is_touched(nt, 0);
    for (int t : touched) is_touched[t] = 1;
    std::unordered_map<std::uint64_t, int> edge_tri;
    for (int t = 0; t < nt; ++t)
        for (int e = 0; e < 3; ++e) {
            const int a = I[3 * t + e], b = I[3 * t + (e + 1) % 3];
            const std::uint64_t key = (static_cast<std::uint64_t>(std::min(a, b)) << 32) | static_cast<std::uint32_t>(std::max(a, b));
            const auto it = edge_tri.find(key);
            if (it == edge_tri.end()) { edge_tri.emplace(key, t); continue; }
            const int r = it->second;
            if (r != t && dot(N1[r], N1[t]) < -0.94 && (moved[a] || moved[b] || is_touched[t] || is_touched[r]) && !folded_before(r, t)) {
                // owner 6.6g: a sharp convex edge (a thin wedge: a face turned 81 degrees meets a wall at 9) is no fold;
                // a fold is the other way, t's far corner in front of r (the surface doubled back onto itself)
                int q = -1;
                for (int e2 = 0; e2 < 3; ++e2) if (I[3 * t + e2] != a && I[3 * t + e2] != b) q = I[3 * t + e2];
                if (q < 0 || dot(N1[r], sub(at(P1, q), at(P1, a))) >= -eps) return false;
            }
        }
    // piercing: a touched triangle crossing one it shares no corner with (candidates from a uniform grid)
    const auto shares = [&](int t, int u) {
        for (int e = 0; e < 3; ++e) {
            const int v = I[3 * t + e];
            if (v == I[3 * u] || v == I[3 * u + 1] || v == I[3 * u + 2]) return true;
        }
        return false;
    };
    std::vector<double> bb(6 * static_cast<size_t>(nt));
    for (int t = 0; t < nt; ++t)
        for (int k = 0; k < 3; ++k) {
            const double a = P1[3 * I[3 * t] + k], b = P1[3 * I[3 * t + 1] + k], c = P1[3 * I[3 * t + 2] + k];
            bb[6 * t + k] = std::min({a, b, c}) - eps;
            bb[6 * t + 3 + k] = std::max({a, b, c}) + eps;
        }
    const auto overlap = [&](int t, int u) {
        for (int k = 0; k < 3; ++k)
            if (!(bb[6 * t + k] <= bb[6 * u + 3 + k] && bb[6 * u + k] <= bb[6 * t + 3 + k])) return false;
        return true;
    };
    const int G = std::max(4, std::min(64, static_cast<int>(std::lround(std::cbrt(static_cast<double>(nt)) * 1.5))));
    double cell[3];
    for (int k = 0; k < 3; ++k) cell[k] = (mx[k] - mn[k]) / G > 0 ? (mx[k] - mn[k]) / G : 1;
    const auto ci = [&](double v, int k) { return std::max(0, std::min(G - 1, static_cast<int>(std::floor((v - mn[k]) / cell[k])))); };
    std::unordered_map<int, std::vector<int>> grid;
    for (int u = 0; u < nt; ++u)
        for (int x = ci(bb[6 * u], 0); x <= ci(bb[6 * u + 3], 0); ++x)
            for (int y = ci(bb[6 * u + 1], 1); y <= ci(bb[6 * u + 4], 1); ++y)
                for (int z = ci(bb[6 * u + 2], 2); z <= ci(bb[6 * u + 5], 2); ++z) grid[(x * G + y) * G + z].push_back(u);
    std::vector<int> stamp(nt, -1);
    for (int t : touched)
        for (int x = ci(bb[6 * t], 0); x <= ci(bb[6 * t + 3], 0); ++x)
            for (int y = ci(bb[6 * t + 1], 1); y <= ci(bb[6 * t + 4], 1); ++y)
                for (int z = ci(bb[6 * t + 2], 2); z <= ci(bb[6 * t + 5], 2); ++z) {
                    const auto it = grid.find((x * G + y) * G + z);
                    if (it == grid.end()) continue;
                    for (int u : it->second) {
                        if (stamp[u] == t) continue;
                        stamp[u] = t;
                        if (u == t || (is_touched[u] && u < t) || !overlap(t, u) || shares(t, u)) continue;
                        if (triangles_intersect(P1, 3 * I[3 * t], 3 * I[3 * t + 1], 3 * I[3 * t + 2], 3 * I[3 * u], 3 * I[3 * u + 1], 3 * I[3 * u + 2], eps) &&
                            !triangles_intersect(P0, 3 * I[3 * t], 3 * I[3 * t + 1], 3 * I[3 * t + 2], 3 * I[3 * u], 3 * I[3 * u + 1], 3 * I[3 * u + 2], eps))
                            return false;
                    }
                }
    return true;
}

// web rayMesh: the nearest hit at t > 1e-6 along unit d from o, or a negative number
double ray_mesh(const Topo &T, const V3 &o, const V3 &d) {
    double best = -1;
    const int nt = static_cast<int>(T.I.size() / 3);
    for (int t = 0; t < nt; ++t) {
        const V3 a = at(T.P, T.I[3 * t]), e1 = sub(at(T.P, T.I[3 * t + 1]), a), e2 = sub(at(T.P, T.I[3 * t + 2]), a);
        const V3 p = cross(d, e2);
        const double det = dot(e1, p);
        if (std::fabs(det) < 1e-12) continue;
        const V3 s = sub(o, a);
        const double u = dot(s, p) / det;
        if (u < 0 || u > 1) continue;
        const V3 q = cross(s, e1);
        const double v = dot(d, q) / det;
        if (v < 0 || u + v > 1) continue;
        const double tt = dot(e2, q) / det;
        if (tt <= 1e-6) continue;
        if (best < 0 || tt < best) best = tt;
    }
    return best;
}

std::vector<char> surface_vertices(const Topo &T, int surf) {
    std::vector<char> on(T.P.size() / 3, 0);
    for (size_t t = 0; t < T.surf.size(); ++t)
        if (T.surf[t] == surf)
            for (int e = 0; e < 3; ++e) on[T.I[3 * t + e]] = 1;
    return on;
}

// ---- web movePlanarFace: the face is a plane; moved or turned, the straight walls round it run on or are cut back ----
// 1: done (out), 0: refused, -1: not this method's case.
int move_planar_face(const Topo &T, int surf, const double M[16], manifold::Manifold *out, FaceRuns *fr = nullptr) {
    const Surface &S = T.surfs[surf];
    if (!S.planar) return -1;
    const auto &P = T.P;
    const auto &I = T.I;
    const int nt = static_cast<int>(I.size() / 3);
    const double diag = T.diag > 0 ? T.diag : 1;
    const V3 n{S.n[0], S.n[1], S.n[2]}, c{S.c[0], S.c[1], S.c[2]};
    const V3 c2 = xform(M, c);
    const V3 n2 = unit(sub(xform(M, add(c, n)), c2));
    const double cosT = dot(n, n2);
    const double offOld = dot(n, c), offNew = dot(n2, c2);
    if (cosT > 1 - 1e-12 && std::fabs(offNew - offOld) < 1e-9 * diag) return -1;  // same plane: a twist or a slide
    // every wall meeting the face must run straight along one direction d: the face's normal (web), or, owner 6.6g,
    // the walls' own direction once the face has been turned before (a prism whose end is already slanted: the walls
    // still run straight along the prism, so its end is moved along them; web: only along the normal, so a second turn
    // fell to transformSurface and the walls came out twisted)
    const std::vector<char> keys = surface_vertices(T, surf);
    std::set<int> touching;
    for (int t = 0; t < nt; ++t) {
        if (T.surf[t] == surf) continue;
        for (int e = 0; e < 3; ++e)
            if (keys[I[3 * t + e]]) { touching.insert(T.surf[t]); break; }
    }
    if (touching.empty()) return -1;
    std::vector<V3> wn;  // the walls' facet normals (slivers have no say: their normals are noise)
    for (int t = 0; t < nt; ++t) {
        if (!touching.count(T.surf[t])) continue;
        const V3 a = at(P, I[3 * t]), b = at(P, I[3 * t + 1]), cc = at(P, I[3 * t + 2]);
        const V3 m = cross(sub(b, a), sub(cc, a));
        const double ml = len(m), longest = std::max({len(sub(b, a)), len(sub(cc, a)), len(sub(cc, b))});
        if (ml < 1e-12 * diag * diag || ml / std::max(longest, 1e-300) < 2e-6 * diag) continue;
        wn.push_back(mul(m, 1 / ml));
    }
    V3 d = n;
    bool along_n = true;
    for (const V3 &w : wn) along_n = along_n && std::fabs(dot(w, n)) <= 2e-3;
    if (!along_n) {
        double best = 0;
        for (size_t i = 0; i < wn.size(); ++i)
            for (size_t j = i + 1; j < wn.size(); ++j) {
                const V3 x = cross(wn[i], wn[j]);
                if (len(x) > best) best = len(x), d = x;
            }
        if (!(best > 0.1)) return -1;  // the walls lie in one plane family: no direction they share
        d = unit(d);
        if (dot(d, n) < 0) d = mul(d, -1);
        for (const V3 &w : wn) if (std::fabs(dot(w, d)) > 2e-3) return -1;  // not a straight prism: not this case
        if (dot(d, n) < 0.15) return -1;
    }
    const double cosD = dot(d, n2);  // web: cosT (d = n)
    if (cosD < 0.15) return 0;  // turned almost edge-on (over ~80 degrees from the walls)
    const auto tAt = [&](const V3 &p) { return dot(sub(c2, p), n2) / cosD; };
    // where the plane dips below the face it must stay short of the walls' far end (web: the outline's points, each
    // tried 1 % in from the rim toward the outline's centre; here every point of the face, tried 1 % in toward the
    // middle of one of the face's own triangles at that point. Owner 6.6g: on a face with notches the step toward the
    // outline's centre can land in a notch, outside the face; the probe then met nothing below and every tilt was
    // refused. A point inside one of the face's triangles is always on the face.)
    const double eps = 1e-5 * diag;
    std::vector<int> inTri(keys.size(), -1);  // a face triangle at each face point (the biggest, so its middle is well in)
    std::vector<double> inArea(keys.size(), 0);
    for (int t = 0; t < nt; ++t) {
        if (T.surf[t] != surf) continue;
        const V3 a = at(P, I[3 * t]);
        const double ar = len(cross(sub(at(P, I[3 * t + 1]), a), sub(at(P, I[3 * t + 2]), a)));
        for (int e = 0; e < 3; ++e)
            if (ar > inArea[I[3 * t + e]]) inArea[I[3 * t + e]] = ar, inTri[I[3 * t + e]] = t;
    }
    for (size_t v = 0; v < keys.size(); ++v) {
        if (!keys[v] || inTri[v] < 0) continue;
        const V3 p = at(P, static_cast<int>(v));
        const double tt = tAt(p);
        if (tt < 0) {
            const int t = inTri[v];
            const V3 mid = mul(add(add(at(P, I[3 * t]), at(P, I[3 * t + 1])), at(P, I[3 * t + 2])), 1.0 / 3);
            const V3 pin = add(p, mul(sub(mid, p), 0.01));
            const double h = ray_mesh(T, sub(pin, mul(d, eps)), mul(d, -1));
            if (h < 0 || h + eps <= -tt + 10 * eps) return 0;
        }
    }
    // the face's points slide along the normal onto the new plane; so does every wall point the plane now passes above
    std::vector<char> wall(keys.size(), 0);
    for (int t = 0; t < nt; ++t)
        if (touching.count(T.surf[t]))
            for (int e = 0; e < 3; ++e) wall[I[3 * t + e]] = 1;
    std::vector<double> P1 = P;
    std::vector<char> moved(keys.size(), 0);
    for (size_t v = 0; v < keys.size(); ++v) {
        const V3 p = at(P, static_cast<int>(v));
        V3 q;
        if (keys[v]) q = add(p, mul(d, tAt(p)));
        else if (wall[v] && dot(sub(p, c), n) < -eps && tAt(p) < 0) q = add(p, mul(d, tAt(p)));
        else continue;
        for (int k = 0; k < 3; ++k) P1[3 * v + k] = q[k];
        moved[v] = 1;
    }
    // no triangle may turn over
    for (int t = 0; t < nt; ++t) {
        const int i = I[3 * t], j = I[3 * t + 1], k = I[3 * t + 2];
        if (!(moved[i] || moved[j] || moved[k])) continue;
        const V3 n0 = cross(sub(at(P, j), at(P, i)), sub(at(P, k), at(P, i)));
        const V3 n1 = cross(sub(at(P1, j), at(P1, i)), sub(at(P1, k), at(P1, i)));
        const double l0 = len(n0), l1 = len(n1);
        if (l0 < 1e-14 || l1 < 1e-14 * diag * diag) continue;
        if (dot(n0, n1) / (l0 * l1) < -1e-6) return 0;
    }
    // owner 6.6g: the same validity check as every other move (no fold, no piercing). A wall triangle wholly beyond the
    // new plane is pressed flat onto it (no area: the web build makes the same and the solid drops it); it is left out
    // of the check, which would read it as a collapse
    {
        std::vector<int> Ik;
        Ik.reserve(I.size());
        for (int t = 0; t < nt; ++t) {
            const int i = I[3 * t], j = I[3 * t + 1], k = I[3 * t + 2];
            const double a1 = len(cross(sub(at(P1, j), at(P1, i)), sub(at(P1, k), at(P1, i))));
            const double a0 = len(cross(sub(at(P, j), at(P, i)), sub(at(P, k), at(P, i))));
            if ((moved[i] || moved[j] || moved[k]) && a1 <= 1e-9 * a0) continue;
            Ik.insert(Ik.end(), {i, j, k});
        }
        if (!warp_is_valid(P, P1, Ik)) return 0;
    }
    manifold::Manifold r = clean(fr ? solid_of(P1, I, tri_runs(T, surf, *fr), fr) : solid_of(P1, I));
    if (!(r.Volume() > 1e-9 * diag * diag * diag)) return 0;
    *out = r;
    return 1;
}

// ---- web warpChecked: only the face's points move, the faces round it stretch; refused if the body turns invalid ----
manifold::Manifold warp_checked(const Topo &T, int surf, const double M[16], FaceRuns *fr = nullptr) {
    const std::vector<char> keys = surface_vertices(T, surf);
    std::vector<double> P1 = T.P;
    for (size_t v = 0; v < keys.size(); ++v)
        if (keys[v]) {
            const V3 q = xform(M, at(T.P, static_cast<int>(v)));
            for (int k = 0; k < 3; ++k) P1[3 * v + k] = q[k];
        }
    if (!warp_is_valid(T.P, P1, T.I)) throw Refused();
    const manifold::Manifold r = fr ? solid_of(P1, T.I, tri_runs(T, surf, *fr), fr) : solid_of(P1, T.I);
    if (!(r.Volume() > 1e-12)) throw Refused();
    return r;
}

// ---- web deformMesh / deformWarp: the faces round a moved face bend into smooth surfaces instead of folding ----
// A convex four-sided face becomes a bilinear (ruled) patch, gridded so each cell turns only a few degrees; any other
// flat face is resampled and placed by mean-value interpolation of its moved outline; a curved surface bent before
// (it carries interior points) blends them between its fixed and moved rims; faces that only share a cut edge are
// fanned. The free points are then relaxed toward a harmonic field (cotangent weights). Returns false when no face
// needs to bend (a plain warp is then exact), else the mesh before (P0) and after (P1) the move with shared indices.
struct Deformed {
    std::vector<double> P0, P1;
    std::vector<int> idx;
    std::vector<int> src;  // per triangle of idx: the body's triangle it is (kept as it was), or -1 (a resampled face)
    bool ok = true;
};

bool deform_mesh(const Topo &T, const std::vector<char> &test, const double M[16], bool live_drag, Deformed *res) {
    const auto &P = T.P;
    const auto &I = T.I;
    const int nv = static_cast<int>(P.size() / 3), nt = static_cast<int>(I.size() / 3);
    const int maxTris = live_drag ? 3500 : 9000;
    double step = (live_drag ? 4.5 : 3) * kPi / 180;
    std::vector<char> moved(nv, 0);
    bool anyMoved = false, anyFixed = false;
    for (int v = 0; v < nv; ++v) {
        if (test[v]) moved[v] = 1, anyMoved = true;
        else anyFixed = true;
    }
    if (!anyMoved || !anyFixed) return false;
    std::vector<int> tv(I.begin(), I.end());
    std::vector<char> live(nt, 0);
    for (int t = 0; t < nt; ++t) live[t] = tv[3 * t] != tv[3 * t + 1] && tv[3 * t + 1] != tv[3 * t + 2] && tv[3 * t] != tv[3 * t + 2];
    const auto ek = [](int a, int b) { return (static_cast<std::uint64_t>(std::min(a, b)) << 32) | static_cast<std::uint32_t>(std::max(a, b)); };
    std::unordered_map<std::uint64_t, std::vector<int>> edgeTris;
    std::vector<std::uint64_t> edgeOrder;
    for (int t = 0; t < nt; ++t)
        if (live[t])
            for (int e = 0; e < 3; ++e) {
                const std::uint64_t k = ek(tv[3 * t + e], tv[3 * t + (e + 1) % 3]);
                auto &v = edgeTris[k];
                if (v.empty()) edgeOrder.push_back(k);
                v.push_back(t);
            }
    for (const auto &kv : edgeTris)
        if (kv.second.size() != 2) return false;  // not a closed manifold: the plain move
    const double diag = T.diag > 0 ? T.diag : 1;
    const auto Vp = [&](int c) { return at(P, c); };
    const auto lerp3 = [](const V3 &a, const V3 &b, double f) { return V3{a[0] + (b[0] - a[0]) * f, a[1] + (b[1] - a[1]) * f, a[2] + (b[2] - a[2]) * f}; };
    const auto angle = [](const V3 &a, const V3 &b) {
        const double la = len(a), lb = len(b);
        if (la < 1e-30 || lb < 1e-30) return 0.0;
        return std::acos(std::max(-1.0, std::min(1.0, dot(a, b) / (la * lb))));
    };
    std::vector<V3> TN(nt, V3{0, 0, 0});
    std::vector<char> sliver(nt, 0);
    for (int t = 0; t < nt; ++t) {
        if (!live[t]) continue;
        const V3 a = Vp(tv[3 * t]), b = Vp(tv[3 * t + 1]), c = Vp(tv[3 * t + 2]);
        const V3 n = cross(sub(b, a), sub(c, a));
        const double l = len(n);
        double longest = std::max({len(sub(b, a)), len(sub(c, b)), len(sub(a, c))});
        if (!(longest > 0)) longest = 1;
        if (l < 1e-30 || l / longest < 2e-6 * diag) sliver[t] = 1;
        else TN[t] = mul(n, 1 / l);
    }
    // curved surfaces bent before (they carry interior points): blended by distance, not resampled
    const int ns = static_cast<int>(T.surfs.size());
    std::vector<char> sMoved(ns, 0), sFixed(ns, 0), sInterior(ns, 0);
    std::vector<int> vA(nv, -1), vB(nv, -1);
    std::vector<char> vN(nv, 0);
    for (int t = 0; t < nt; ++t) {
        if (!live[t]) continue;
        const int sid = T.surf[t];
        for (int e = 0; e < 3; ++e) {
            const int c = tv[3 * t + e];
            if (moved[c]) sMoved[sid] = 1;
            else sFixed[sid] = 1;
            if (vA[c] < 0) vA[c] = sid, vN[c] = 1;
            else if (vA[c] != sid) {
                if (vB[c] < 0) vB[c] = sid, vN[c] = 2;
                else if (vB[c] != sid) vN[c] = 3;
            }
        }
    }
    for (int c = 0; c < nv; ++c)
        if (vN[c] == 1 && !moved[c]) sInterior[vA[c]] = 1;
    std::vector<char> isD(ns, 0);
    bool anyD = false;
    for (int sid = 0; sid < ns; ++sid)
        if (!T.surfs[sid].planar && sMoved[sid] && sFixed[sid] && sInterior[sid]) isD[sid] = 1, anyD = true;
    std::vector<char> Dtri(nt, 0), nonD(nv, 0), freeD(nv, 0);
    for (int t = 0; t < nt; ++t) {
        if (!live[t]) continue;
        if (isD[T.surf[t]]) Dtri[t] = 1;
        else for (int e = 0; e < 3; ++e) nonD[tv[3 * t + e]] = 1;
    }
    if (anyD)
        for (int t = 0; t < nt; ++t)
            if (Dtri[t])
                for (int e = 0; e < 3; ++e) {
                    const int c = tv[3 * t + e];
                    if (!moved[c] && !nonD[c] && vN[c] <= 2) freeD[c] = 1;
                }
    // planar faces: adjacent coplanar triangles
    std::vector<int> par(nt);
    for (int t = 0; t < nt; ++t) par[t] = t;
    const std::function<int(int)> find = [&](int t) {
        while (par[t] != t) par[t] = par[par[t]], t = par[t];
        return t;
    };
    const double tol = 4e-6 * diag;
    const auto offPlane = [&](int t, int c) { return std::fabs(dot(TN[t], sub(Vp(c), Vp(tv[3 * t])))); };
    for (std::uint64_t k : edgeOrder) {
        const auto &ts = edgeTris[k];
        const int s0 = ts[0], u0 = ts[1];
        if (Dtri[s0] || Dtri[u0]) continue;
        if (!sliver[s0] && !sliver[u0]) {
            if (dot(TN[s0], TN[u0]) < 0.9999) continue;
            bool ok = true;
            for (int e = 0; e < 3; ++e) if (offPlane(s0, tv[3 * u0 + e]) > tol) ok = false;
            if (!ok) continue;
        } else if (sliver[s0] != sliver[u0]) {
            const int g = sliver[s0] ? u0 : s0, b = sliver[s0] ? s0 : u0;
            bool ok = true;
            for (int e = 0; e < 3; ++e) if (offPlane(g, tv[3 * b + e]) > tol) ok = false;
            if (!ok) continue;
        } else continue;
        const int a = find(s0), b = find(u0);
        if (a != b) par[a] = b;
    }
    std::vector<int> groupRoots;
    std::unordered_map<int, std::vector<int>> groups;
    for (int t = 0; t < nt; ++t)
        if (live[t] && !Dtri[t]) {
            const int r = find(t);
            auto &g = groups[r];
            if (g.empty()) groupRoots.push_back(r);
            g.push_back(t);
        }
    // mixed faces (some corners moved, some fixed) and their outlines
    struct Face {
        int id = 0, root = 0;
        std::vector<int> ts;
        std::vector<std::vector<int>> loops;
        std::set<std::uint64_t> bset;
        V3 n{0, 0, 0}, o{0, 0, 0}, u{0, 0, 0}, w{0, 0, 0};
        std::array<int, 4> corners{0, 0, 0, 0};
        double bend = 0;
        std::vector<std::vector<std::array<double, 2>>> L2;
        std::vector<std::vector<V3>> L3;
        std::array<double, 2> to2(const V3 &p) const { const V3 d = sub(p, o); return {dot(d, u), dot(d, w)}; }
    };
    std::vector<Face> quads, polys;
    std::vector<int> faceOf(nt, -1);
    for (int root : groupRoots) {
        const auto &ts = groups[root];
        bool hm = false, hf = false;
        for (int t : ts) for (int e = 0; e < 3; ++e) (moved[tv[3 * t + e]] ? hm : hf) = true;
        if (!(hm && hf) || ts.size() < 2) continue;
        std::unordered_map<int, int> next;
        std::vector<int> nextOrder;
        bool bad = false;
        std::set<std::uint64_t> bset;
        for (int t : ts)
            for (int e = 0; e < 3; ++e) {
                const int a = tv[3 * t + e], b = tv[3 * t + (e + 1) % 3];
                const auto &et = edgeTris[ek(a, b)];
                const int other = et[0] == t ? et[1] : et[0];
                if (find(other) == root) continue;
                if (next.count(a)) bad = true;
                else nextOrder.push_back(a);
                next[a] = b;
                bset.insert(ek(a, b));
            }
        if (bad || next.empty()) continue;
        std::vector<std::vector<int>> loops;
        std::set<int> used;
        for (int s0 : nextOrder) {
            if (used.count(s0)) continue;
            std::vector<int> loop;
            int c = s0;
            while (!used.count(c)) {
                used.insert(c);
                loop.push_back(c);
                const auto it = next.find(c);
                if (it == next.end()) { bad = true; break; }
                c = it->second;
            }
            if (bad || c != s0) { bad = true; break; }
            loops.push_back(loop);
        }
        if (bad) continue;
        V3 n{0, 0, 0};
        for (int t : ts) if (!sliver[t]) n = add(n, TN[t]);
        const double nl = len(n);
        if (nl < 1e-12) continue;
        n = mul(n, 1 / nl);
        const V3 e1 = len(cross(n, V3{1, 0, 0})) > 0.3 ? cross(n, V3{1, 0, 0}) : cross(n, V3{0, 1, 0});
        Face f;
        f.root = root;
        f.ts = ts;
        f.loops = loops;
        f.bset = bset;
        f.n = n;
        f.u = mul(e1, 1 / len(e1));
        f.w = cross(n, f.u);
        f.o = Vp(loops[0][0]);
        f.id = static_cast<int>(quads.size() + polys.size());
        bool convex = ts.size() == 2 && loops.size() == 1 && loops[0].size() == 4;
        if (convex) {
            std::array<std::array<double, 2>, 4> q;
            for (int i = 0; i < 4; ++i) q[i] = f.to2(Vp(loops[0][i]));
            for (int i = 0; i < 4 && convex; ++i) {
                const auto &a = q[i], &b = q[(i + 1) % 4], &c = q[(i + 2) % 4];
                if ((b[0] - a[0]) * (c[1] - b[1]) - (b[1] - a[1]) * (c[0] - b[0]) <= 1e-12 * diag * diag) convex = false;
            }
        }
        for (int t : ts) faceOf[t] = f.id;
        (convex ? quads : polys).push_back(std::move(f));
    }
    if (quads.empty() && polys.empty() && !anyD) return false;
    // where each moved corner goes
    std::unordered_map<int, V3> over, mv;
    const auto atc = [&](int c) -> V3 {
        const auto it = over.find(c);
        if (it != over.end()) return it->second;
        if (!moved[c]) return Vp(c);
        const auto jt = mv.find(c);
        if (jt != mv.end()) return jt->second;
        const V3 r = xform(M, Vp(c));
        mv.emplace(c, r);
        return r;
    };
    // points along an edge between two surfaces (left by an earlier resampling) slide along the line between its ends
    std::unordered_map<int, std::vector<int>> fadj;
    for (std::uint64_t k : edgeOrder) {
        const auto &ts = edgeTris[k];
        if (T.surf[ts[0]] == T.surf[ts[1]]) continue;
        const int a = static_cast<int>(k >> 32), b = static_cast<int>(k & 0xffffffffu);
        fadj[a].push_back(b);
        fadj[b].push_back(a);
    }
    std::vector<char> pinned(nv, 0);
    const auto isInner = [&](int c) {
        if (moved[c] || vN[c] != 2) return false;
        const auto it = fadj.find(c);
        return it != fadj.end() && it->second.size() == 2;
    };
    {
        std::vector<char> visited(nv, 0);
        for (std::uint64_t k : edgeOrder) {  // fadj's vertices, in a fixed order
            for (int c : {static_cast<int>(k >> 32), static_cast<int>(k & 0xffffffffu)}) {
                if (!isInner(c) || visited[c]) continue;
                const auto &nbs = fadj[c];
                const auto side = [&](int dir, std::vector<int> *seq) {
                    int prev = c, cur = dir;
                    while (isInner(cur) && cur != c && !visited[cur]) {
                        visited[cur] = 1;
                        seq->push_back(cur);
                        const auto &nb = fadj[cur];
                        const int nx = nb[0] == prev ? nb[1] : nb[0];
                        prev = cur;
                        cur = nx;
                    }
                    return cur;
                };
                visited[c] = 1;
                std::vector<int> As, Bs;
                const int Ae = side(nbs[0], &As), Be = side(nbs[1], &Bs);
                if (Ae == c || Be == c || isInner(Ae) || isInner(Be)) continue;
                if (!moved[Ae] && !moved[Be]) continue;
                std::vector<int> pts{Ae};
                pts.insert(pts.end(), As.rbegin(), As.rend());
                pts.push_back(c);
                pts.insert(pts.end(), Bs.begin(), Bs.end());
                pts.push_back(Be);
                std::vector<double> L{0};
                for (size_t i = 1; i < pts.size(); ++i) L.push_back(L[i - 1] + len(sub(Vp(pts[i]), Vp(pts[i - 1]))));
                const double tot = L.back() > 0 ? L.back() : 1;
                const V3 q0 = atc(Ae), q1 = atc(Be);
                for (size_t i = 1; i + 1 < pts.size(); ++i) over[pts[i]] = lerp3(q0, q1, L[i] / tot), pinned[pts[i]] = 1;
            }
        }
    }
    // curved surfaces bent before: free points blend between the fixed rim (weight 0) and the moved rim (weight 1)
    if (anyD) {
        struct Rim {
            std::vector<int> ms, as, mp, ap;
            std::set<std::uint64_t> e;
            std::set<int> v;
        };
        std::map<int, Rim> rims;
        for (int t = 0; t < nt; ++t)
            if (Dtri[t]) {
                Rim &r = rims[T.surf[t]];
                for (int e = 0; e < 3; ++e) {
                    const int a = tv[3 * t + e], b = tv[3 * t + (e + 1) % 3];
                    if (r.e.insert(ek(a, b)).second) {
                        if (moved[a] && moved[b]) r.ms.insert(r.ms.end(), {a, b});
                        else if (!moved[a] && !moved[b] && !freeD[a] && !freeD[b]) r.as.insert(r.as.end(), {a, b});
                    }
                    if (r.v.insert(a).second) {
                        if (moved[a]) r.mp.push_back(a);
                        else if (!freeD[a]) r.ap.push_back(a);
                    }
                }
            }
        const auto nearest = [&](const V3 &p, const std::vector<int> &segs, const std::vector<int> &pts, V3 *bq) {
            double bd = INFINITY;
            bool have = false;
            for (size_t i = 0; i + 1 < segs.size(); i += 2) {
                const V3 a = Vp(segs[i]), b = Vp(segs[i + 1]), ab = sub(b, a);
                const double l2 = dot(ab, ab);
                const double f = l2 > 0 ? std::max(0.0, std::min(1.0, dot(sub(p, a), ab) / l2)) : 0;
                const V3 q = lerp3(a, b, f);
                const double d = len(sub(p, q));
                if (d < bd) bd = d, *bq = q, have = true;
            }
            for (int c : pts) {
                const V3 q = Vp(c);
                const double d = len(sub(p, q));
                if (d < bd) bd = d, *bq = q, have = true;
            }
            return have ? bd : INFINITY;
        };
        for (int c = 0; c < nv; ++c) {
            if (!freeD[c] || pinned[c]) continue;
            std::vector<int> ms, mp, as, ap;
            for (int sid : {vA[c], vB[c]}) {
                if (sid < 0) continue;
                const auto it = rims.find(sid);
                if (it == rims.end()) continue;
                const Rim &r = it->second;
                ms.insert(ms.end(), r.ms.begin(), r.ms.end());
                mp.insert(mp.end(), r.mp.begin(), r.mp.end());
                as.insert(as.end(), r.as.begin(), r.as.end());
                ap.insert(ap.end(), r.ap.begin(), r.ap.end());
            }
            const V3 p = Vp(c);
            V3 q1{0, 0, 0}, q0{0, 0, 0};
            const double d1 = nearest(p, ms, mp, &q1);
            if (!std::isfinite(d1)) continue;
            const double d0 = nearest(p, as, ap, &q0);
            const double sum = d0 + d1;
            const double wgt = std::isfinite(d0) ? d0 / (sum != 0 ? sum : 1) : 1;
            const V3 q2 = xform(M, q1);
            over[c] = add(p, mul(sub(q2, q1), wgt));
        }
    }
    // the extra bend the curved surfaces take on (a robust high percentile of the fold growth)
    double dBend = 0;
    if (anyD) {
        const double small = 1e-7 * diag * diag;
        std::vector<double> growth;
        for (std::uint64_t k : edgeOrder) {
            const auto &ts = edgeTris[k];
            const int s0 = ts[0], u0 = ts[1];
            if (!Dtri[s0] || !Dtri[u0] || sliver[s0] || sliver[u0]) continue;
            const auto nrm0 = [&](int t) { const V3 a = Vp(tv[3 * t]); return cross(sub(Vp(tv[3 * t + 1]), a), sub(Vp(tv[3 * t + 2]), a)); };
            const auto nrm1 = [&](int t) { const V3 a = atc(tv[3 * t]); return cross(sub(atc(tv[3 * t + 1]), a), sub(atc(tv[3 * t + 2]), a)); };
            const V3 a1 = nrm1(s0), b1 = nrm1(u0);
            if (len(a1) < small || len(b1) < small) continue;
            growth.push_back(angle(a1, b1) - angle(nrm0(s0), nrm0(u0)));
        }
        std::sort(growth.begin(), growth.end());
        if (!growth.empty()) dBend = std::max(0.0, std::min(kPi / 3, growth[static_cast<size_t>(std::floor(growth.size() * 0.9))]));
    }
    // how finely each face is cut: edge classes (opposite sides of a quad, every edge of a polygon face) share a count
    std::unordered_map<std::uint64_t, int> cls;
    std::vector<int> cpar;
    const auto cid = [&](std::uint64_t k) {
        const auto it = cls.find(k);
        if (it != cls.end()) return it->second;
        const int i = static_cast<int>(cpar.size());
        cls.emplace(k, i);
        cpar.push_back(i);
        return i;
    };
    const auto cfind = [&](int i) {
        while (cpar[i] != i) cpar[i] = cpar[cpar[i]], i = cpar[i];
        return i;
    };
    const auto cunion = [&](std::uint64_t a, std::uint64_t b) {
        const int x = cfind(cid(a)), y = cfind(cid(b));
        if (x != y) cpar[x] = y;
    };
    std::vector<std::pair<std::uint64_t, double>> needs;
    for (Face &f : quads) {
        const int A = f.loops[0][0], B = f.loops[0][1], Cc = f.loops[0][2], D = f.loops[0][3];
        const V3 a = atc(A), b = atc(B), c = atc(Cc), d = atc(D);
        f.corners = {A, B, Cc, D};
        const V3 N00 = cross(sub(b, a), sub(d, a)), N10 = cross(sub(b, a), sub(c, b)), N01 = cross(sub(c, d), sub(d, a)),
                 N11 = cross(sub(c, d), sub(c, b));
        const double fu = std::max(angle(N00, N10), angle(N01, N11)), fv = std::max(angle(N00, N01), angle(N10, N11));
        cunion(ek(A, B), ek(D, Cc));
        cunion(ek(A, D), ek(B, Cc));
        needs.push_back({ek(A, B), fu});
        needs.push_back({ek(A, D), fv});
        f.bend = std::max(fu, fv);
    }
    for (Face &f : polys) {
        std::vector<V3> cn;
        for (const auto &loop : f.loops)
            for (size_t i = 0; i < loop.size(); ++i) {
                const int p = loop[(i + loop.size() - 1) % loop.size()], c = loop[i], q = loop[(i + 1) % loop.size()];
                const V3 ep = sub(Vp(c), Vp(p)), eq = sub(Vp(q), Vp(c));
                const double s0 = dot(cross(ep, eq), f.n);
                if (std::fabs(s0) < 1e-3 * len(ep) * len(eq)) continue;  // not a real corner
                const V3 n1 = mul(cross(sub(atc(c), atc(p)), sub(atc(q), atc(c))), s0 > 0 ? 1 : -1);
                const double l = len(n1);
                if (l < 1e-30) continue;
                cn.push_back(mul(n1, 1 / l));
            }
        double bend = 0;
        for (size_t i = 0; i < cn.size(); ++i)
            for (size_t j = i + 1; j < cn.size(); ++j) bend = std::max(bend, angle(cn[i], cn[j]));
        f.bend = bend;
        std::vector<std::uint64_t> keys;
        for (int t : f.ts) for (int e = 0; e < 3; ++e) keys.push_back(ek(tv[3 * t + e], tv[3 * t + (e + 1) % 3]));
        for (std::uint64_t k : keys) cunion(keys[0], k);
        needs.push_back({keys[0], bend});
    }
    bool haveDEdge = false;
    std::uint64_t dEdge = 0;
    if (anyD) {
        for (int t = 0; t < nt; ++t)
            if (Dtri[t])
                for (int e = 0; e < 3; ++e) {
                    const std::uint64_t k = ek(tv[3 * t + e], tv[3 * t + (e + 1) % 3]);
                    if (!haveDEdge) dEdge = k, haveDEdge = true;
                    cunion(dEdge, k);
                }
        if (haveDEdge) needs.push_back({dEdge, dBend});
    }
    int nD = 0;
    for (int t = 0; t < nt; ++t) nD += Dtri[t];
    std::unordered_map<int, int> counts;
    const double MIN_BEND = 0.6 * kPi / 180;
    const auto computeCounts = [&]() {
        const int floor_ = step > 15 * kPi / 180 ? 1 : 2;
        counts.clear();
        for (const auto &nd : needs) {
            const int r = cfind(cid(nd.first));
            const int want = nd.second < MIN_BEND ? 1 : std::min(40, std::max(floor_, static_cast<int>(std::ceil(nd.second / step - 1e-9))));
            auto it = counts.find(r);
            counts[r] = std::max(it == counts.end() ? 1 : it->second, want);
        }
    };
    const auto cnt = [&](std::uint64_t k) {
        const auto it = cls.find(k);
        if (it == cls.end()) return 1;
        const auto jt = counts.find(cfind(it->second));
        return jt == counts.end() ? 1 : jt->second;
    };
    const auto estimate = [&]() {
        long long n = nt;
        for (const Face &f : quads) n += 2LL * cnt(ek(f.corners[0], f.corners[1])) * cnt(ek(f.corners[0], f.corners[3]));
        for (const Face &f : polys) {
            const long long k = cnt(ek(tv[3 * f.ts[0]], tv[3 * f.ts[0] + 1]));
            n += static_cast<long long>(f.ts.size()) * k * k;
        }
        if (haveDEdge) {
            const long long k = cnt(dEdge);
            n += nD * k * k;
        }
        return n;
    };
    const long long allowed = std::max<long long>(maxTris, std::llround(nt * 1.3));
    computeCounts();
    while (estimate() > allowed && step < kPi / 2) step *= 1.35, computeCounts();
    bool bends = anyD;
    for (const auto &kv : counts) if (kv.second > 1) bends = true;
    if (!bends) return false;  // every face stays flat: a plain move is exact
    // mean-value interpolation of a polygon face's moved outline (Hormann & Floater; holes and concave outlines too)
    for (Face &f : polys) {
        for (const auto &l : f.loops) {
            std::vector<std::array<double, 2>> a;
            std::vector<V3> b;
            for (int c : l) a.push_back(f.to2(Vp(c))), b.push_back(atc(c));
            f.L2.push_back(a);
            f.L3.push_back(b);
        }
    }
    const auto mvc = [&](const Face &f, const V3 &p3) -> V3 {
        const auto x = f.to2(p3);
        double sw = 0;
        V3 acc{0, 0, 0};
        for (size_t li = 0; li < f.L2.size(); ++li) {
            const auto &L = f.L2[li];
            const auto &T3 = f.L3[li];
            const size_t m = L.size();
            std::vector<double> sx(m), sy(m), r(m), tn(m);
            for (size_t i = 0; i < m; ++i) {
                sx[i] = L[i][0] - x[0];
                sy[i] = L[i][1] - x[1];
                r[i] = std::hypot(sx[i], sy[i]);
                if (r[i] < 1e-12 * diag) return T3[i];
            }
            for (size_t i = 0; i < m; ++i) {
                const size_t j = (i + 1) % m;
                const double A = sx[i] * sy[j] - sy[i] * sx[j], D = sx[i] * sx[j] + sy[i] * sy[j];
                const double den = r[i] * r[j] + D;
                if (std::fabs(den) < 1e-14 * r[i] * r[j]) return lerp3(T3[i], T3[j], r[i] / (r[i] + r[j]));
                tn[i] = A / den;
            }
            for (size_t i = 0; i < m; ++i) {
                const double wi = (tn[(i + m - 1) % m] + tn[i]) / r[i];
                sw += wi;
                acc = add(acc, mul(T3[i], wi));
            }
        }
        return std::fabs(sw) < 1e-300 ? p3 : mul(acc, 1 / sw);
    };
    for (const Face &f : polys) {
        std::set<int> onLoop;
        for (const auto &l : f.loops) onLoop.insert(l.begin(), l.end());
        for (int t : f.ts)
            for (int e = 0; e < 3; ++e) {
                const int c = tv[3 * t + e];
                if (!onLoop.count(c) && !over.count(c)) over[c] = mvc(f, Vp(c));
            }
    }
    // emit the resampled mesh (P0 before, P1 after, shared indices)
    std::vector<double> &P0 = res->P0, &P1 = res->P1;
    std::vector<int> &out = res->idx;
    P0.clear(), P1.clear(), out.clear();
    res->src.clear();
    int curSrc = -1;
    std::map<std::array<long long, 5>, int> vmap;
    std::vector<int> freeV;
    const auto addV = [&](const std::array<long long, 5> &key, const V3 &p0, const V3 &p1, bool relax) {
        const auto it = vmap.find(key);
        if (it != vmap.end()) return it->second;
        const int i = static_cast<int>(P0.size() / 3);
        vmap.emplace(key, i);
        P0.insert(P0.end(), p0.begin(), p0.end());
        P1.insert(P1.end(), p1.begin(), p1.end());
        if (relax) freeV.push_back(i);
        return i;
    };
    std::vector<char> inner(nv, 0);
    for (const Face &f : polys) {
        std::set<int> onLoop;
        for (const auto &l : f.loops) onLoop.insert(l.begin(), l.end());
        for (int t : f.ts) for (int e = 0; e < 3; ++e) if (!onLoop.count(tv[3 * t + e])) inner[tv[3 * t + e]] = 1;
    }
    const auto base = [&](int c) { return addV({'v', c, 0, 0, 0}, Vp(c), atc(c), (freeD[c] && !pinned[c]) || inner[c]); };
    std::function<int(int, int, int, int, const Face *, bool)> edgePt = [&](int a, int b, int j, int n, const Face *inf, bool relax) -> int {
        if (j == 0) return base(a);
        if (j == n) return base(b);
        if (a > b) return edgePt(b, a, n - j, n, inf, relax);
        const std::array<long long, 5> key{'e', a, b, j, n};
        const auto it = vmap.find(key);
        if (it != vmap.end()) return it->second;
        const V3 p0 = lerp3(Vp(a), Vp(b), static_cast<double>(j) / n);
        return addV(key, p0, inf ? mvc(*inf, p0) : lerp3(atc(a), atc(b), static_cast<double>(j) / n), inf != nullptr || relax);
    };
    const auto tri = [&](int a, int b, int c) { out.insert(out.end(), {a, b, c}); res->src.push_back(curSrc); };
    for (const Face &f : quads) {
        const int A = f.corners[0], B = f.corners[1], Cc = f.corners[2], D = f.corners[3];
        const int nu = cnt(ek(A, B)), nw = cnt(ek(A, D));
        const std::array<V3, 4> o{Vp(A), Vp(B), Vp(Cc), Vp(D)}, d{atc(A), atc(B), atc(Cc), atc(D)};
        const auto bil = [&](const std::array<V3, 4> &q, double s, double r) { return lerp3(lerp3(q[0], q[1], s), lerp3(q[3], q[2], s), r); };
        const auto g = [&](int i, int j) {
            if (j == 0) return edgePt(A, B, i, nu, nullptr, false);
            if (j == nw) return edgePt(D, Cc, i, nu, nullptr, false);
            if (i == 0) return edgePt(A, D, j, nw, nullptr, false);
            if (i == nu) return edgePt(B, Cc, j, nw, nullptr, false);
            return addV({'q', f.id, i, j, 0}, bil(o, static_cast<double>(i) / nu, static_cast<double>(j) / nw),
                        bil(d, static_cast<double>(i) / nu, static_cast<double>(j) / nw), false);
        };
        const auto dd = [&](int x, int y) { return std::hypot(std::hypot(P1[3 * x] - P1[3 * y], P1[3 * x + 1] - P1[3 * y + 1]), P1[3 * x + 2] - P1[3 * y + 2]); };
        for (int j = 0; j < nw; ++j)
            for (int i = 0; i < nu; ++i) {
                const int a = g(i, j), b = g(i + 1, j), c = g(i + 1, j + 1), e = g(i, j + 1);
                if (dd(a, c) <= dd(b, e)) tri(a, b, c), tri(a, c, e);
                else tri(a, b, e), tri(b, c, e);
            }
    }
    for (const Face &f : polys) {
        const int k = cnt(ek(tv[3 * f.ts[0]], tv[3 * f.ts[0] + 1]));
        for (int t : f.ts) {
            const int v0 = tv[3 * t], v1 = tv[3 * t + 1], v2 = tv[3 * t + 2];
            const V3 p0 = Vp(v0), p1 = Vp(v1), p2 = Vp(v2);
            const auto innerFn = [&](int a, int b) -> const Face * { return f.bset.count(ek(a, b)) ? nullptr : &f; };
            const auto pt = [&](int i, int j) {
                if (j == 0) return edgePt(v0, v1, i, k, innerFn(v0, v1), false);
                if (i == 0) return edgePt(v0, v2, j, k, innerFn(v0, v2), false);
                if (i + j == k) return edgePt(v1, v2, j, k, innerFn(v1, v2), false);
                const V3 q = add(p0, add(mul(sub(p1, p0), static_cast<double>(i) / k), mul(sub(p2, p0), static_cast<double>(j) / k)));
                return addV({'p', t, i, j, 0}, q, mvc(f, q), true);
            };
            for (int j = 0; j < k; ++j)
                for (int i = 0; i < k - j; ++i) {
                    tri(pt(i, j), pt(i + 1, j), pt(i, j + 1));
                    if (i + j < k - 1) tri(pt(i + 1, j), pt(i + 1, j + 1), pt(i, j + 1));
                }
        }
    }
    if (haveDEdge) {  // curved surfaces bent before: every triangle cut k x k; points inside are free to relax
        const int k = cnt(dEdge);
        for (int t = 0; t < nt; ++t) {
            if (!Dtri[t]) continue;
            const int v0 = tv[3 * t], v1 = tv[3 * t + 1], v2 = tv[3 * t + 2];
            if (k == 1) { tri(base(v0), base(v1), base(v2)); continue; }
            const auto inside = [&](int a, int b) {
                const auto &ts = edgeTris[ek(a, b)];
                return Dtri[ts[0]] && Dtri[ts[1]] && T.surf[ts[0]] == T.surf[ts[1]];
            };
            const auto pt = [&](int i, int j) {
                if (j == 0) return edgePt(v0, v1, i, k, nullptr, inside(v0, v1));
                if (i == 0) return edgePt(v0, v2, j, k, nullptr, inside(v0, v2));
                if (i + j == k) return edgePt(v1, v2, j, k, nullptr, inside(v1, v2));
                const double fa = 1 - static_cast<double>(i + j) / k, fb = static_cast<double>(i) / k, fc = static_cast<double>(j) / k;
                const auto bary = [&](const V3 &A, const V3 &B, const V3 &Cq) { return add(add(mul(A, fa), mul(B, fb)), mul(Cq, fc)); };
                return addV({'d', t, i, j, 0}, bary(Vp(v0), Vp(v1), Vp(v2)), bary(atc(v0), atc(v1), atc(v2)), true);
            };
            for (int j = 0; j < k; ++j)
                for (int i = 0; i < k - j; ++i) {
                    tri(pt(i, j), pt(i + 1, j), pt(i, j + 1));
                    if (i + j < k - 1) tri(pt(i + 1, j), pt(i + 1, j + 1), pt(i, j + 1));
                }
        }
    }
    // every other triangle keeps its shape; edges it shares with a resampled face are fanned so no crack is left
    for (int t = 0; t < nt; ++t) {
        if (!live[t] || faceOf[t] >= 0 || Dtri[t]) continue;
        curSrc = t;
        const int v[3] = {tv[3 * t], tv[3 * t + 1], tv[3 * t + 2]};
        int ns3[3];
        int nsub = 0;
        for (int e = 0; e < 3; ++e) ns3[e] = cnt(ek(v[e], v[(e + 1) % 3])), nsub += ns3[e] > 1;
        if (!nsub) { tri(base(v[0]), base(v[1]), base(v[2])); continue; }
        const auto chain = [&](int e) {
            std::vector<int> r;
            for (int j = 0; j < ns3[e]; ++j) r.push_back(edgePt(v[e], v[(e + 1) % 3], j, ns3[e], nullptr, false));
            return r;
        };
        if (nsub == 1) {
            const int e = ns3[0] > 1 ? 0 : ns3[1] > 1 ? 1 : 2;
            std::vector<int> ch = chain(e);
            ch.push_back(base(v[(e + 1) % 3]));
            const int apex = base(v[(e + 2) % 3]);
            for (size_t j = 0; j + 1 < ch.size(); ++j) tri(ch[j], ch[j + 1], apex);
            continue;
        }
        std::vector<int> ring;
        for (int e = 0; e < 3; ++e) { const auto c = chain(e); ring.insert(ring.end(), c.begin(), c.end()); }
        const int cen = addV({'f', t, 0, 0, 0}, mul(add(add(Vp(v[0]), Vp(v[1])), Vp(v[2])), 1.0 / 3),
                             mul(add(add(atc(v[0]), atc(v[1])), atc(v[2])), 1.0 / 3), false);
        for (size_t i = 0; i < ring.size(); ++i) tri(ring[i], ring[(i + 1) % ring.size()], cen);
    }
    // relax the free points toward a harmonic field (cotangent weights from the shape before, Gauss-Seidel)
    if (!freeV.empty()) {
        const int nvo = static_cast<int>(P0.size() / 3);
        std::vector<char> isFree(nvo, 0);
        for (int i : freeV) isFree[i] = 1;
        std::unordered_map<std::uint64_t, double> W;
        const auto addW = [&](int i, int j, double w) {
            if (!isFree[i] && !isFree[j]) return;
            W[ek(i, j)] += w;
        };
        const auto cot = [&](int o, int a, int b) {
            const V3 u = sub(at(P0, a), at(P0, o)), v = sub(at(P0, b), at(P0, o));
            const double c = len(cross(u, v));
            return c > 1e-30 ? dot(u, v) / c : 0.0;
        };
        for (size_t i = 0; i < out.size(); i += 3) {
            const int a = out[i], b = out[i + 1], c = out[i + 2];
            addW(b, c, 0.5 * cot(a, b, c));
            addW(c, a, 0.5 * cot(b, c, a));
            addW(a, b, 0.5 * cot(c, a, b));
        }
        std::vector<std::vector<std::pair<int, double>>> nbr(nvo);
        for (const auto &kv : W) {
            const int i = static_cast<int>(kv.first >> 32), j = static_cast<int>(kv.first & 0xffffffffu);
            if (isFree[i]) nbr[i].push_back({j, kv.second});
            if (isFree[j]) nbr[j].push_back({i, kv.second});
        }
        std::vector<double> D3(P0.size());
        for (size_t i = 0; i < P0.size(); ++i) D3[i] = P1[i] - P0[i];
        const int sweeps = live_drag ? 40 : 150;
        const double stop = 1e-7 * diag;
        for (int it = 0; it < sweeps; ++it) {
            double change = 0;
            for (int i : freeV) {
                double x = 0, y = 0, z = 0, ws = 0;
                for (const auto &q : nbr[i]) {
                    x += q.second * D3[3 * q.first];
                    y += q.second * D3[3 * q.first + 1];
                    z += q.second * D3[3 * q.first + 2];
                    ws += q.second;
                }
                if (!(ws > 1e-12)) continue;
                x /= ws, y /= ws, z /= ws;
                change = std::max({change, std::fabs(x - D3[3 * i]), std::fabs(y - D3[3 * i + 1]), std::fabs(z - D3[3 * i + 2])});
                D3[3 * i] = x, D3[3 * i + 1] = y, D3[3 * i + 2] = z;
            }
            if (change < stop) break;
        }
        for (int i : freeV) for (int k = 0; k < 3; ++k) P1[3 * i + k] = P0[3 * i + k] + D3[3 * i + k];
    }
    // no resampled triangle may collapse or turn inside out
    res->ok = true;
    for (size_t i = 0; i < out.size() && res->ok; i += 3) {
        const V3 a0 = at(P0, out[i]), a1 = at(P1, out[i]);
        const V3 n0 = cross(sub(at(P0, out[i + 1]), a0), sub(at(P0, out[i + 2]), a0));
        const V3 n1 = cross(sub(at(P1, out[i + 1]), a1), sub(at(P1, out[i + 2]), a1));
        const double l0 = len(n0), l1 = len(n1);
        if (l0 < 1e-30) continue;
        if (l1 < 1e-9 * l0 || dot(n0, n1) / (l0 * l1) < 0.02) res->ok = false;
    }
    return true;
}

// web deformWarp: the smooth result must pass the same body checks as a plain move; when no face bends, the plain move
manifold::Manifold deform_warp(const Topo &T, int surf, const double M[16], bool live_drag, FaceRuns *fr = nullptr) {
    const std::vector<char> keys = surface_vertices(T, surf);
    Deformed dm;
    if (!deform_mesh(T, keys, M, live_drag, &dm)) return warp_checked(T, surf, M, fr);
    if (!dm.ok || !warp_is_valid(dm.P0, dm.P1, dm.idx)) throw Refused();
    try {
        manifold::Manifold out;
        if (fr && dm.src.size() * 3 == dm.idx.size()) {
            const std::vector<int> base = tri_runs(T, surf, *fr);
            std::vector<int> run(dm.src.size(), 0);
            for (size_t k = 0; k < run.size(); ++k) run[k] = dm.src[k] >= 0 ? base[dm.src[k]] : 0;
            out = solid_of(dm.P1, dm.idx, run, fr);
        } else out = solid_of(dm.P1, dm.idx);
        if (!(out.Volume() > 1e-12)) return warp_checked(T, surf, M, fr);
        return out;
    } catch (const Refused &) {
        throw;
    } catch (...) {
        return warp_checked(T, surf, M, fr);
    }
}

// ---- a round hole as a feature (web: surfCylinder's frame, fillBore, boreTool, cutBore, moveHole) ----
struct Bore {
    V3 c, a, u, v;
    double r = 0, h0 = 0, h1 = 0;
    int N = 96;
    double phase = 0;
};

bool bore_of(const Topo &T, int surf, Bore *b) {
    Cylinder cy;
    if (!surface_cylinder(T, surf, &cy) || !cy.hole) return false;
    b->c = {cy.c[0], cy.c[1], cy.c[2]};
    b->a = unit(V3{cy.a[0], cy.a[1], cy.a[2]});
    b->r = cy.r;
    b->h0 = cy.h0;
    b->h1 = cy.h1;
    const V3 ref = std::fabs(b->a[2]) < 0.9 ? V3{0, 0, 1} : V3{1, 0, 0};
    b->u = unit(cross(ref, b->a));
    b->v = cross(b->a, b->u);
    // its facets: the corners' angles round the axis (the tool is cut with the same corners, so the walls line up)
    const std::vector<char> on = surface_vertices(T, surf);
    std::vector<double> ang;
    for (size_t v = 0; v < on.size(); ++v)
        if (on[v]) {
            const V3 d = sub(at(T.P, static_cast<int>(v)), b->c);
            double t = std::atan2(dot(d, b->v), dot(d, b->u));
            if (t < 0) t += 2 * kPi;
            ang.push_back(t);
        }
    std::sort(ang.begin(), ang.end());
    std::vector<double> uniq;
    for (double t : ang)
        if (uniq.empty() || t - uniq.back() > 1e-6) uniq.push_back(t);
    if (uniq.size() > 1 && uniq.back() - uniq.front() > 2 * kPi - 1e-6) uniq.pop_back();
    if (cy.full && uniq.size() >= 3 && uniq.size() <= 4096) {
        b->N = static_cast<int>(uniq.size());
        b->phase = uniq.front();
    }
    return true;
}

// web boreTool: an N-sided prism round the axis from lo to hi, corners at phase + 2 pi k / N
manifold::Manifold bore_tool(const Bore &b, double r, double lo, double hi) {
    manifold::SimplePolygon pts;
    for (int k = 0; k < b.N; ++k) {
        const double t = b.phase + 2 * kPi * k / b.N;
        pts.push_back({r * std::cos(t), r * std::sin(t)});
    }
    const manifold::Manifold pr = manifold::Manifold::Extrude({pts}, hi - lo).Translate({0, 0, lo});
    return pr.Transform(manifold::mat3x4({b.u[0], b.u[1], b.u[2]}, {b.v[0], b.v[1], b.v[2]}, {b.a[0], b.a[1], b.a[2]},
                                         {b.c[0], b.c[1], b.c[2]}));
}

// web fillBore: the body with the bore filled, rebuilt as a mesh (the wall and a blind bore's floor go, each open rim
// gets a flat cap fanned from its centre). False when a rim is not flat (the bore breaks out through a wall).
bool fill_bore(const Topo &T, int surf, const Bore &b, double body_volume, manifold::Manifold *out) {
    const auto &P = T.P;
    const auto &I = T.I;
    const int nt = static_cast<int>(I.size() / 3), nv = static_cast<int>(P.size() / 3);
    const double diag = T.diag > 0 ? T.diag : 1;
    std::vector<char> on(nv, 0);
    for (int v = 0; v < nv; ++v) {
        const V3 x = sub(at(P, v), b.c);
        const double h = dot(x, b.a);
        on[v] = std::fabs(len(sub(x, mul(b.a, h))) - b.r) <= 2e-3 * b.r + 1e-6 * diag;
    }
    const auto across = [&](int t) {
        const V3 a = at(P, I[3 * t]);
        const V3 n = cross(sub(at(P, I[3 * t + 1]), a), sub(at(P, I[3 * t + 2]), a));
        const double l = len(n);
        return l < 1e-7 * diag * diag || std::fabs(dot(n, b.a)) / l < 0.5;
    };
    std::vector<char> keep(nt, 1);
    bool any = false;
    for (int t = 0; t < nt; ++t) {
        const bool w = T.surf[t] == surf || (on[I[3 * t]] && on[I[3 * t + 1]] && on[I[3 * t + 2]] && across(t));
        keep[t] = !w;
        any = any || w;
    }
    if (!any) return false;
    struct Loop {
        std::vector<int> L, T;
    };
    const auto open_loops = [&](std::vector<Loop> *loops) {
        std::map<std::pair<int, int>, int> dir;
        for (int t = 0; t < nt; ++t)
            if (keep[t])
                for (int e = 0; e < 3; ++e) dir[{I[3 * t + e], I[3 * t + (e + 1) % 3]}] = t;
        std::map<int, int> next, owner;
        for (const auto &kv : dir) {
            const int p = kv.first.first, q = kv.first.second;
            if (dir.count({q, p})) continue;
            if (next.count(p)) return false;
            next[p] = q;
            owner[p] = kv.second;
        }
        loops->clear();
        std::set<int> used;
        for (const auto &kv : next) {
            const int st = kv.first;
            if (used.count(st)) continue;
            Loop lp;
            int v = st;
            while (!used.count(v)) {
                used.insert(v);
                lp.L.push_back(v);
                lp.T.push_back(owner[v]);
                const auto it = next.find(v);
                if (it == next.end()) return false;
                v = it->second;
            }
            if (v != st) return false;
            loops->push_back(lp);
        }
        return true;
    };
    std::vector<Loop> loops;
    if (!open_loops(&loops) || loops.empty()) return false;
    // a blind bore: a flat face whose whole outline is one rim is its floor; it goes with the wall
    for (const Loop &lp : loops) {
        std::set<int> sids;
        for (int t : lp.T) sids.insert(T.surf[t]);
        if (sids.size() != 1) continue;
        const int fs = *sids.begin();
        if (fs < 0 || !T.surfs[fs].planar) continue;
        const std::set<int> ring(lp.L.begin(), lp.L.end());
        std::set<std::pair<int, int>> dir;
        for (int t = 0; t < nt; ++t)
            if (keep[t] && T.surf[t] == fs)
                for (int e = 0; e < 3; ++e) dir.insert({I[3 * t + e], I[3 * t + (e + 1) % 3]});
        bool inner = true;
        for (const auto &e : dir)
            if (!dir.count({e.second, e.first}) && !(ring.count(e.first) && ring.count(e.second))) { inner = false; break; }
        if (inner)
            for (int t = 0; t < nt; ++t)
                if (T.surf[t] == fs) keep[t] = 0;
    }
    if (!open_loops(&loops)) return false;
    std::vector<double> pos = P;
    std::vector<int> tri;
    for (int t = 0; t < nt; ++t)
        if (keep[t]) tri.insert(tri.end(), {I[3 * t], I[3 * t + 1], I[3 * t + 2]});
    for (const Loop &lp : loops) {
        const auto &L = lp.L;
        if (L.size() < 3) return false;
        V3 nn{0, 0, 0}, cc{0, 0, 0};
        for (size_t i = 0; i < L.size(); ++i) {
            const V3 p = at(pos, L[i]), q = at(pos, L[(i + 1) % L.size()]);
            nn[0] += (p[1] - q[1]) * (p[2] + q[2]);
            nn[1] += (p[2] - q[2]) * (p[0] + q[0]);
            nn[2] += (p[0] - q[0]) * (p[1] + q[1]);
            cc = add(cc, p);
        }
        if (len(nn) < 1e-12) return false;
        nn = unit(nn);
        cc = mul(cc, 1.0 / L.size());
        for (int v : L)
            if (std::fabs(dot(sub(at(pos, v), cc), nn)) > 1e-5 * diag) return false;  // the rim is not flat
        const V3 ref = std::fabs(nn[2]) < 0.9 ? V3{0, 0, 1} : V3{1, 0, 0};
        const V3 u = unit(cross(ref, nn)), v = cross(nn, u);
        std::vector<int> R(L.rbegin(), L.rend());
        int sgn = 0;
        for (size_t k = 0; k < R.size(); ++k) {
            const V3 p = sub(at(pos, R[k]), cc), q = sub(at(pos, R[(k + 1) % R.size()]), cc);
            const double ar = dot(p, u) * dot(q, v) - dot(p, v) * dot(q, u);
            const int sg = ar > 0 ? 1 : ar < 0 ? -1 : 0;
            if (!sg) continue;
            if (!sgn) sgn = sg;
            else if (sg != sgn) return false;
        }
        const int ci = static_cast<int>(pos.size() / 3);
        pos.insert(pos.end(), cc.begin(), cc.end());
        for (size_t k = 0; k < R.size(); ++k) tri.insert(tri.end(), {ci, R[k], R[(k + 1) % R.size()]});
    }
    // vertices the dropped triangles used alone are left out (Manifold wants every vertex used)
    std::vector<int> remap(pos.size() / 3, -1);
    std::vector<double> P2;
    for (int &v : tri) {
        if (remap[v] < 0) {
            remap[v] = static_cast<int>(P2.size() / 3);
            P2.insert(P2.end(), {pos[3 * v], pos[3 * v + 1], pos[3 * v + 2]});
        }
        v = remap[v];
    }
    try {
        const manifold::Manifold m = solid_of(P2, tri);
        if (!(m.Volume() > body_volume)) return false;
        *out = m;
        return true;
    } catch (...) {
        return false;
    }
}

// is p inside the body? (a ray a hair off the axis, odd crossings; web moveCylinderFace's insideAt)
bool inside_at(const Topo &T, const V3 &p, const V3 &d) {
    int hits = 0;
    const int nt = static_cast<int>(T.I.size() / 3);
    for (int t = 0; t < nt; ++t) {
        const V3 a = at(T.P, T.I[3 * t]), e1 = sub(at(T.P, T.I[3 * t + 1]), a), e2 = sub(at(T.P, T.I[3 * t + 2]), a);
        const V3 pv = cross(d, e2);
        const double det = dot(e1, pv);
        if (std::fabs(det) < 1e-15) continue;
        const V3 s = sub(p, a);
        const double uu = dot(s, pv) / det;
        if (uu < 0 || uu > 1) continue;
        const V3 qv = cross(s, e1);
        const double vv = dot(d, qv) / det;
        if (vv < 0 || uu + vv > 1) continue;
        if (dot(e2, qv) / det > 1e-9) ++hits;
    }
    return hits % 2 == 1;
}

// web moveCylinderFace (a plain bore) + cutBore: the hole filled, then cut again along its new axis. A through hole
// stays through (its open ends run on through the body); a blind one keeps its depth. Refused when the hole left the
// body altogether or cut it in two.
manifold::Manifold move_bore(const Topo &T, int surf, const Bore &b, const manifold::Manifold &body, const double M[16]) {
    const double diag = T.diag > 0 ? T.diag : 1;
    manifold::Manifold filled;
    if (!fill_bore(T, surf, b, body.Volume(), &filled)) {
        // a bore already broken out through a wall: a prism just outside it, kept inside the body's hull
        const double rf = b.r / std::cos(kPi / b.N) * (1 + 1e-4);
        manifold::Manifold plug = bore_tool(b, rf, b.h0, b.h1);
        try { plug = plug ^ body.Hull(); } catch (...) {}
        filled = clean(body + plug);
    }
    const auto open_at = [&](double h) {
        const V3 p = add(b.c, mul(b.a, h));
        const double sg = h < 0 ? -1 : 1;
        const V3 d = unit(add(add(mul(b.a, sg), mul(b.u, 0.013)), mul(b.v, 0.007)));
        return !inside_at(T, p, d);
    };
    const double eps = 1e-3 * diag;
    const bool open0 = open_at(b.h0 - eps), open1 = open_at(b.h1 + eps);
    const double L = 3 * diag + (b.h1 - b.h0);
    const manifold::Manifold tool = bore_tool(b, b.r, b.h0 - (open0 ? L : 0), b.h1 + (open1 ? L : 0)).Transform(frame_of(M));
    manifold::Manifold out = clean(filled - tool);
    const double v = out.Volume();
    if (!(v > 1e-9 * diag * diag * diag)) throw Refused();
    if (v >= filled.Volume() * (1 - 1e-9)) throw Refused();  // the hole left the body altogether
    if (out.Decompose().size() > 1) throw Refused();        // it cut the body in two
    return out;
}

// ---- lifting a hole along its axis (web: shoulderSetup, shoulderBuild, meshCrossesItself, liftBore; Plasticity) ----
// The flat ring round each rim of the hole (the face whose outline is the rim and one outer loop) becomes a swept
// surface from its fixed outer loop to the moved rim (a cubic Bezier sweep: a straight cone the first time); a blind
// hole's floor travels with it. The result remembers the rings (LiftState on the mesh), so the hole moved again is
// rebuilt from them: a cone stays a cone, not stacked.
std::array<double, 16> mul4(const double *A, const double *B) {
    std::array<double, 16> R{};
    for (int c = 0; c < 4; ++c)
        for (int r = 0; r < 4; ++r) {
            double v = 0;
            for (int k = 0; k < 4; ++k) v += A[k * 4 + r] * B[c * 4 + k];
            R[c * 4 + r] = v;
        }
    return R;
}

int segments_cross(const std::vector<double> &pos, const std::vector<std::array<int, 3>> &tris,
                   const std::vector<std::array<int, 2>> &edges) {
    V3 mn{INFINITY, INFINITY, INFINITY}, mx{-INFINITY, -INFINITY, -INFINITY};
    for (size_t i = 0; i < pos.size(); i += 3)
        for (int j = 0; j < 3; ++j) mn[j] = std::min(mn[j], pos[i + j]), mx[j] = std::max(mx[j], pos[i + j]);
    const int G = 24;
    double sz[3];
    for (int j = 0; j < 3; ++j) sz[j] = std::max(1e-9, (mx[j] - mn[j]) / G);
    const auto cell = [&](double v, int j) { return std::max(0, std::min(G - 1, static_cast<int>(std::floor((v - mn[j]) / sz[j])))); };
    std::unordered_map<int, std::vector<int>> grid;
    const auto Pp = [&](int i) { return at(pos, i); };
    for (size_t ti = 0; ti < tris.size(); ++ti) {
        const V3 a = Pp(tris[ti][0]), b = Pp(tris[ti][1]), c = Pp(tris[ti][2]);
        int lo[3], hi[3];
        for (int j = 0; j < 3; ++j) lo[j] = cell(std::min({a[j], b[j], c[j]}), j), hi[j] = cell(std::max({a[j], b[j], c[j]}), j);
        for (int x = lo[0]; x <= hi[0]; ++x)
            for (int y = lo[1]; y <= hi[1]; ++y)
                for (int z = lo[2]; z <= hi[2]; ++z) grid[(x * G + y) * G + z].push_back(static_cast<int>(ti));
    }
    const double eps = 1e-7;
    for (const auto &ed : edges) {
        const int i0 = ed[0], i1 = ed[1];
        const V3 o = Pp(i0), e = Pp(i1), d = sub(e, o);
        int lo[3], hi[3];
        for (int j = 0; j < 3; ++j) lo[j] = cell(std::min(o[j], e[j]), j), hi[j] = cell(std::max(o[j], e[j]), j);
        std::unordered_set<int> seen;
        for (int x = lo[0]; x <= hi[0]; ++x)
            for (int y = lo[1]; y <= hi[1]; ++y)
                for (int z = lo[2]; z <= hi[2]; ++z) {
                    const auto it = grid.find((x * G + y) * G + z);
                    if (it == grid.end()) continue;
                    for (int ti : it->second) {
                        if (!seen.insert(ti).second) continue;
                        const auto &T3 = tris[ti];
                        if (T3[0] == i0 || T3[1] == i0 || T3[2] == i0 || T3[0] == i1 || T3[1] == i1 || T3[2] == i1) continue;
                        const V3 a = Pp(T3[0]), e1 = sub(Pp(T3[1]), a), e2 = sub(Pp(T3[2]), a);
                        const V3 pv = cross(d, e2);
                        const double det = dot(e1, pv);
                        if (std::fabs(det) < 1e-18) continue;
                        const V3 s0 = sub(o, a);
                        const double u = dot(s0, pv) / det;
                        if (u <= eps || u >= 1 - eps) continue;
                        const V3 qv = cross(s0, e1);
                        const double v = dot(d, qv) / det;
                        if (v <= eps || u + v >= 1 - eps) continue;
                        const double t = dot(e2, qv) / det;
                        if (t > eps && t < 1 - eps) return 1;
                    }
                }
    }
    return 0;
}

} // namespace

struct LiftRing {
    bool cap = false, round = false;
    std::vector<int> outer;
    std::vector<double> outerAng;
    std::vector<V3> inner0, row0;
    // step 6.6c: which edge of the outer loop each row0 sample lies on (outer[seg] to outer[seg + 1]) and how far along
    std::vector<int> seg;
    std::vector<double> segf;
};

struct LiftState {
    Bore cyl;
    std::vector<double> pos;
    std::vector<std::array<int, 3>> keepTri;
    std::vector<int> keepSurf;  // step 6.6d: the face of each kept triangle (a wall split by the rings is rebuilt whole)
    std::vector<LiftRing> rings;
    std::vector<double> TH;
    double diag = 1;
    std::array<double, 16> M{1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1};
};

namespace {

bool faces_axis(const Topo &T, int surf, const V3 &c, const V3 &a) {
    double side = 0;
    for (size_t t = 0; t < T.surf.size(); ++t) {
        if (T.surf[t] != surf) continue;
        const V3 pa = at(T.P, T.I[3 * t]);
        const V3 n = cross(sub(at(T.P, T.I[3 * t + 1]), pa), sub(at(T.P, T.I[3 * t + 2]), pa));
        const V3 w = sub(pa, c);
        side += dot(n, sub(w, mul(a, dot(w, a))));
    }
    return side < 0;
}

// web liftedFrame: the lifted hole's axis and centre now
void lifted_frame(const LiftState &st, V3 *c, V3 *a) {
    const double *M = st.M.data();
    const V3 &d = st.cyl.a;
    *a = unit(V3{M[0] * d[0] + M[4] * d[1] + M[8] * d[2], M[1] * d[0] + M[5] * d[1] + M[9] * d[2], M[2] * d[0] + M[6] * d[1] + M[10] * d[2]});
    *c = xform(M, st.cyl.c);
}

bool is_lifted_wall(const LiftState &st, const Topo &T, int surf) {
    if (surf < 0 || surf >= static_cast<int>(T.surfs.size()) || T.surfs[surf].planar) return false;
    V3 c, a;
    lifted_frame(st, &c, &a);
    if (!faces_axis(T, surf, c, a)) return false;
    Cylinder q;
    if (!surface_cylinder(T, surf, &q)) return false;
    return std::fabs(q.a[0] * a[0] + q.a[1] * a[1] + q.a[2] * a[2]) > 0.98;
}

// web shoulderSetup: the hole wall, the flat ring beside each rim and its outer loop, sampled at 512 angles
std::shared_ptr<LiftState> shoulder_setup(const Topo &T, int surf, const Bore &cyl) {
    const auto &P = T.P;
    const int nt0 = static_cast<int>(T.I.size() / 3);
    auto st = std::make_shared<LiftState>();
    st->cyl = cyl;
    st->diag = T.diag > 0 ? T.diag : 1;
    st->pos = P;
    const auto &pos = st->pos;
    std::vector<std::array<int, 3>> tri;
    std::vector<int> ts;
    for (int t = 0; t < nt0; ++t) {
        const int a = T.I[3 * t], b = T.I[3 * t + 1], c = T.I[3 * t + 2];
        if (a == b || b == c || a == c) continue;
        tri.push_back({a, b, c});
        ts.push_back(T.surf[t]);
    }
    struct Loop {
        std::vector<int> L, A;
    };
    const auto loops_of = [&](const std::vector<char> &keep, std::vector<Loop> *out) {
        std::map<std::pair<int, int>, int> dir;
        for (size_t i = 0; i < tri.size(); ++i)
            if (keep[i])
                for (int e = 0; e < 3; ++e) dir[{tri[i][e], tri[i][(e + 1) % 3]}] = static_cast<int>(i);
        std::map<int, int> next, across;
        for (const auto &kv : dir) {
            const int p = kv.first.first, q = kv.first.second;
            if (dir.count({q, p})) continue;
            if (next.count(p)) return false;
            next[p] = q;
            across[p] = kv.second;
        }
        out->clear();
        std::set<int> used;
        for (const auto &kv : next) {
            const int s0 = kv.first;
            if (used.count(s0)) continue;
            Loop lp;
            int v = s0;
            while (!used.count(v)) {
                used.insert(v);
                lp.L.push_back(v);
                lp.A.push_back(across[v]);
                const auto it = next.find(v);
                if (it == next.end()) return false;
                v = it->second;
            }
            if (v != s0) return false;
            out->push_back(lp);
        }
        return true;
    };
    const size_t ntr = tri.size();
    std::vector<char> isWall(ntr), keep1(ntr);
    for (size_t i = 0; i < ntr; ++i) isWall[i] = ts[i] == surf, keep1[i] = !isWall[i];
    std::vector<Loop> rims;
    if (!loops_of(keep1, &rims) || rims.size() != 2) return nullptr;
    struct Ring {
        int f = -1;
        std::vector<int> rim;
        bool cap = false;
        double h = 0;
        std::vector<int> outer;
    };
    std::vector<Ring> rings;
    std::vector<char> removed = isWall;
    for (const Loop &rim : rims) {
        std::set<int> fs;
        for (int i : rim.A) fs.insert(ts[i]);
        if (fs.size() != 1) return nullptr;
        const int f = *fs.begin();
        if (f < 0 || !T.surfs[f].planar) return nullptr;
        for (const Ring &r : rings) if (r.f == f) return nullptr;
        std::vector<char> own(ntr);
        for (size_t i = 0; i < ntr; ++i) own[i] = ts[i] == f;
        std::vector<Loop> ol;
        const bool cap = loops_of(own, &ol) && ol.size() == 1;
        Ring r;
        r.f = f;
        r.rim = rim.L;
        r.cap = cap;
        rings.push_back(r);
        for (size_t i = 0; i < ntr; ++i) if (ts[i] == f) removed[i] = 1;
    }
    int nRing = 0;
    for (const Ring &r : rings) nRing += !r.cap;
    if (!nRing) return nullptr;
    std::vector<char> rest(ntr);
    for (size_t i = 0; i < ntr; ++i) rest[i] = !removed[i];
    std::vector<Loop> outers;
    if (!loops_of(rest, &outers) || static_cast<int>(outers.size()) != nRing) return nullptr;
    const V3 &u = cyl.u, &v = cyl.v, &a = cyl.a, &c = cyl.c;
    const auto ang = [&](int i) { const V3 w = sub(at(pos, i), c); return std::atan2(dot(w, v), dot(w, u)); };
    const auto hOf = [&](const std::vector<int> &L) {
        double s = 0;
        for (int i : L) s += dot(sub(at(pos, i), c), a);
        return s / L.size();
    };
    for (Ring &r : rings) {
        r.h = hOf(r.rim);
        if (r.cap) continue;
        const Surface &sf = T.surfs[r.f];
        const V3 n{sf.n[0], sf.n[1], sf.n[2]}, pc{sf.c[0], sf.c[1], sf.c[2]};
        const Loop *best = nullptr;
        double bd = INFINITY;
        for (const Loop &o : outers) {
            double d = 0;
            for (int i : o.L) d = std::max(d, std::fabs(dot(sub(at(pos, i), pc), n)));
            if (d < bd) bd = d, best = &o;
        }
        if (!best || bd > 1e-4 * st->diag) return nullptr;
        r.outer = best->L;
    }
    if (nRing == 2 && rings[0].outer == rings[1].outer) return nullptr;
    std::stable_sort(rings.begin(), rings.end(), [](const Ring &p, const Ring &q) { return p.h > q.h; });  // top first
    const auto atAngle = [&](const std::vector<int> &L, double th, V3 *out, int *edge = nullptr, double *along = nullptr) {
        std::vector<double> A(L.size());
        for (size_t k = 0; k < L.size(); ++k) A[k] = ang(L[k]);
        for (size_t k = 0; k < L.size(); ++k) {
            const double a0 = A[k], a1 = A[(k + 1) % L.size()];
            double d = a1 - a0;
            while (d > kPi) d -= 2 * kPi;
            while (d < -kPi) d += 2 * kPi;
            if (std::fabs(d) < 1e-12) continue;
            double t = th - a0;
            while (t > kPi) t -= 2 * kPi;
            while (t < -kPi) t += 2 * kPi;
            const double f = t / d;
            if (f >= -1e-9 && f <= 1 + 1e-9) {
                *out = lerp(at(pos, L[k]), at(pos, L[(k + 1) % L.size()]), f);
                if (edge) *edge = static_cast<int>(k);
                if (along) *along = std::max(0.0, std::min(1.0, f));
                return true;
            }
        }
        return false;
    };
    const int NT = 512;
    const double ph = ang(rings[0].rim[0]);
    for (int k = 0; k < NT; ++k) {
        double t = ph + 2 * kPi * k / NT;
        while (t > kPi) t -= 2 * kPi;
        while (t <= -kPi) t += 2 * kPi;
        st->TH.push_back(t);
    }
    std::sort(st->TH.begin(), st->TH.end());
    const auto roundLoop = [&](const std::vector<int> &L) {
        if (L.size() < 24) return 0.0;
        double lo = INFINITY, hi = -INFINITY;
        for (int i : L) {
            const V3 w = sub(at(pos, i), c);
            const double r = len(sub(w, mul(a, dot(w, a))));
            lo = std::min(lo, r), hi = std::max(hi, r);
        }
        return hi - lo < 2e-3 * hi ? hi : 0.0;
    };
    const auto toCircle = [&](const V3 &p, double R) {
        if (!R) return p;
        const V3 w = sub(p, c);
        const double h = dot(w, a);
        const V3 rr = sub(w, mul(a, h));
        double l = len(rr);
        if (!(l > 0)) l = 1;
        return add(add(c, mul(a, h)), mul(rr, R / l));
    };
    for (const Ring &r : rings) {
        LiftRing lr;
        lr.cap = r.cap;
        const double R = roundLoop(r.rim);
        for (double th : st->TH) {
            V3 p;
            if (!atAngle(r.rim, th, &p)) return nullptr;
            lr.inner0.push_back(toCircle(p, R));
        }
        if (!r.cap) {
            for (double th : st->TH) {
                V3 p;
                int e = -1;
                double f = 0;
                if (!atAngle(r.outer, th, &p, &e, &f)) return nullptr;
                lr.row0.push_back(p);
                lr.seg.push_back(e);
                lr.segf.push_back(f);
            }
            lr.round = roundLoop(r.outer) > 0;
            lr.outer = r.outer;
            for (int i : r.outer) lr.outerAng.push_back(ang(i));
        }
        st->rings.push_back(lr);
    }
    for (size_t i = 0; i < ntr; ++i)
        if (rest[i]) st->keepTri.push_back(tri[i]), st->keepSurf.push_back(ts[i]);
    return st;
}

// web shoulderBuild: the body with the rings swept to the hole moved by Mt. 1 ok (*out), 0 failed, 2 crosses itself
// step 6.6d: a flat kept face whose outline got the rings' points (a side wall) triangulated again as a whole: ear
// clipping of its one outline, the best-shaped ear first (largest smallest angle), so the triangles are even strips and
// not fans of slivers. False when the face is not one simple outline (the caller then fans the split edges).
bool retriangulate(const std::vector<double> &pos, const std::vector<std::array<int, 3>> &tris, const std::vector<size_t> &group,
                   const std::map<std::pair<int, int>, std::vector<int>> &splits, std::vector<std::array<int, 3>> *out) {
    std::set<std::pair<int, int>> dir;
    for (size_t t : group)
        for (int q = 0; q < 3; ++q) dir.insert({tris[t][q], tris[t][(q + 1) % 3]});
    std::map<int, int> next;
    for (const auto &e : dir)
        if (!dir.count({e.second, e.first})) {
            if (next.count(e.first)) return false;
            next[e.first] = e.second;
        }
    if (next.size() < 3) return false;
    std::vector<int> loop;
    const int start = next.begin()->first;
    int v = start;
    do {
        loop.push_back(v);
        const auto it = next.find(v);
        if (it == next.end() || loop.size() > next.size()) return false;
        v = it->second;
    } while (v != start);
    if (loop.size() != next.size()) return false;  // more than one outline (a face with holes)
    std::vector<int> poly;
    for (size_t i = 0; i < loop.size(); ++i) {
        const int a = loop[i], b = loop[(i + 1) % loop.size()];
        const auto it = splits.find({a, b});
        if (it == splits.end()) poly.push_back(a);
        else for (size_t k = 0; k + 1 < it->second.size(); ++k) poly.push_back(it->second[k]);
    }
    const size_t m = poly.size();
    V3 nn{0, 0, 0};
    for (size_t i = 0; i < m; ++i) {
        const V3 p = at(pos, poly[i]), q = at(pos, poly[(i + 1) % m]);
        nn[0] += (p[1] - q[1]) * (p[2] + q[2]);
        nn[1] += (p[2] - q[2]) * (p[0] + q[0]);
        nn[2] += (p[0] - q[0]) * (p[1] + q[1]);
    }
    if (!(len(nn) > 0)) return false;
    nn = unit(nn);
    const V3 ref = std::fabs(nn[2]) < 0.9 ? V3{0, 0, 1} : V3{1, 0, 0};
    const V3 u = unit(cross(ref, nn)), w = cross(nn, u);
    std::vector<std::array<double, 2>> q2(m);
    double scale = 0;
    for (size_t i = 0; i < m; ++i) {
        const V3 p = at(pos, poly[i]);
        q2[i] = {dot(p, u), dot(p, w)};
    }
    for (size_t i = 0; i < m; ++i) scale = std::max(scale, std::hypot(q2[i][0] - q2[0][0], q2[i][1] - q2[0][1]));
    const double eps = 1e-12 * scale * scale;  // the outline runs counter-clockwise about nn (Newell): ears turn left
    const auto turn = [&](int a, int b, int c) {
        return (q2[b][0] - q2[a][0]) * (q2[c][1] - q2[b][1]) - (q2[b][1] - q2[a][1]) * (q2[c][0] - q2[b][0]);
    };
    const auto inside = [&](int p, int a, int b, int c) {
        const auto side = [&](int x, int y) { return (q2[y][0] - q2[x][0]) * (q2[p][1] - q2[x][1]) - (q2[y][1] - q2[x][1]) * (q2[p][0] - q2[x][0]); };
        return side(a, b) > eps && side(b, c) > eps && side(c, a) > eps;
    };
    const auto minAngle = [&](int a, int b, int c) {
        const auto ang = [&](int o, int x, int y) {
            const double ux = q2[x][0] - q2[o][0], uy = q2[x][1] - q2[o][1], vx = q2[y][0] - q2[o][0], vy = q2[y][1] - q2[o][1];
            return std::atan2(std::fabs(ux * vy - uy * vx), ux * vx + uy * vy);
        };
        return std::min({ang(a, b, c), ang(b, c, a), ang(c, a, b)});
    };
    std::vector<int> idx(m);
    for (size_t i = 0; i < m; ++i) idx[i] = static_cast<int>(i);
    std::vector<std::array<int, 3>> res;
    while (idx.size() > 3) {
        const size_t k = idx.size();
        bool reflex = false;
        for (size_t i = 0; i < k && !reflex; ++i) reflex = turn(idx[(i + k - 1) % k], idx[i], idx[(i + 1) % k]) < -eps;
        int best = -1;
        double bq = -1;
        for (size_t i = 0; i < k; ++i) {
            const int a = idx[(i + k - 1) % k], b = idx[i], c = idx[(i + 1) % k];
            if (turn(a, b, c) <= eps) continue;  // reflex, or a point along a straight edge
            bool ok = true;
            if (reflex)
                for (size_t j = 0; j < k && ok; ++j) {
                    const int p = idx[j];
                    if (p != a && p != b && p != c && inside(p, a, b, c)) ok = false;
                }
            if (!ok) continue;
            const double qa = minAngle(a, b, c);
            if (qa > bq) bq = qa, best = static_cast<int>(i);
        }
        if (best < 0) return false;
        const size_t i = static_cast<size_t>(best);
        res.push_back({poly[idx[(i + k - 1) % k]], poly[idx[i]], poly[idx[(i + 1) % k]]});
        idx.erase(idx.begin() + static_cast<long>(i));
    }
    if (turn(idx[0], idx[1], idx[2]) <= eps) return false;
    res.push_back({poly[idx[0]], poly[idx[1]], poly[idx[2]]});
    *out = std::move(res);
    return true;
}

// The ids (Manifold original ids) of a lifted result's runs: the hole wall and a blind hole's floor (web: shoulderBuild's
// runIndex / runOriginalID, step 6.6d): each is a face of its own by construction.
struct LiftRuns {
    std::uint32_t wall = 0, floor = 0;
    std::uint32_t ring[2] = {0, 0};  // step 6.6e: each swept ring is one face too (web: the rings' runs in WHOLE_RUNS)
};

int shoulder_build(const LiftState &st, const double *Mt, bool check, manifold::Manifold *out, LiftRuns *runs = nullptr) {
    std::vector<double> pos = st.pos;
    std::vector<std::array<int, 3>> tris = st.keepTri;
    const auto addp = [&](const V3 &p) { pos.insert(pos.end(), p.begin(), p.end()); return static_cast<int>(pos.size() / 3 - 1); };
    const int n = static_cast<int>(st.TH.size()), S = 18;
    std::vector<std::array<int, 2>> testEdges;
    bool outside = false;
    const V3 &AX = st.cyl.a, &UX = st.cyl.u, &VX = st.cyl.v, &CX = st.cyl.c;
    const auto polar = [&](const V3 &p, double *th, double *r) {
        const V3 w = sub(p, CX);
        const double x = dot(w, UX), y = dot(w, VX);
        *th = std::atan2(y, x);
        *r = std::hypot(x, y);
    };
    (void)AX;
    const auto outerRadiusAt = [&](const LiftRing &rg, double th) {
        const auto &TH = st.TH;
        const auto &R0 = rg.row0;
        int k = 0;
        while (k < static_cast<int>(TH.size()) && TH[k] < th) ++k;
        const int k1 = k % TH.size(), k0 = (k - 1 + static_cast<int>(TH.size())) % TH.size();
        double d = TH[k1] - TH[k0];
        while (d <= 0) d += 2 * kPi;
        double t = th - TH[k0];
        while (t < 0) t += 2 * kPi;
        while (t > 2 * kPi) t -= 2 * kPi;
        t = std::max(0.0, std::min(1.0, t / d));
        double a0, r0, a1, r1;
        polar(R0[k0], &a0, &r0);
        polar(R0[k1], &a1, &r1);
        return r0 * (1 - t) + r1 * t;
    };
    const auto Bz = [](double t) { return std::array<double, 4>{(1 - t) * (1 - t) * (1 - t), 3 * t * (1 - t) * (1 - t), 3 * t * t * (1 - t), t * t * t}; };
    std::vector<std::vector<int>> innerIdx;
    const size_t nk0 = tris.size();
    std::vector<std::array<int, 3>> keptExtra;  // the kept walls' triangles rebuilt across a split outer edge (6.6c, 6.6d)
    std::map<std::pair<int, int>, std::vector<int>> splits;  // outer edge a0 -> a1: a0, the ring's points on it, a1
    size_t nkKept = nk0;
    std::vector<size_t> ringStart;
    std::vector<int> capAt;
    (void)nk0;
    for (size_t ri = 0; ri < st.rings.size(); ++ri) {
        const LiftRing &rg = st.rings[ri];
        ringStart.push_back(tris.size());
        std::vector<V3> R3;
        for (const V3 &p : rg.inner0) R3.push_back(xform(Mt, p));
        if (rg.cap) {
            std::vector<int> idx;
            for (const V3 &p : R3) idx.push_back(addp(p));
            innerIdx.push_back(idx);
            capAt.push_back(static_cast<int>(ri));
            continue;
        }
        const auto &R0 = rg.row0;
        if (check) {  // the hole's rim must stay inside the outer rim it is swept from (worse than at the start: refused)
            const auto over = [&](const std::vector<V3> &R) {
                double worst = 0;
                for (const V3 &p : R) {
                    double th, r;
                    polar(p, &th, &r);
                    worst = std::max(worst, r - outerRadiusAt(rg, th) * 0.999);
                }
                return worst;
            };
            std::vector<V3> startR3;
            for (const V3 &p : rg.inner0) startR3.push_back(xform(st.M.data(), p));
            if (over(R3) > std::max(0.0, over(startR3)) + 1e-9 * st.diag) outside = true;
        }
        std::vector<V3> R1(n), R2(n);
        for (int k = 0; k < n; ++k) R1[k] = add(R0[k], mul(sub(R3[k], R0[k]), 1.0 / 3)), R2[k] = add(R0[k], mul(sub(R3[k], R0[k]), 2.0 / 3));
        const int Sr = !rg.round ? S : 1;  // one row only from a round body edge
        std::vector<std::vector<int>> rowIdx;
        for (int sI = 1; sI <= Sr; ++sI) {
            const auto b = Bz(static_cast<double>(sI) / Sr);
            std::vector<int> row;
            for (int k = 0; k < n; ++k)
                row.push_back(addp(add(add(mul(R0[k], b[0]), mul(R1[k], b[1])), add(mul(R2[k], b[2]), mul(R3[k], b[3])))));
            rowIdx.push_back(row);
        }
        innerIdx.push_back(rowIdx[Sr - 1]);
        // step 6.6c (owner's m6.6b phone test: dark wedges and teeth along the plate's edges): the samples of row 0 are put
        // on the outer loop itself, so each joins its own point of the first swept row (an even strip, no long thin fans
        // from the loop's corners); the kept triangle on each split edge is fanned across the new points (still closed)
        std::vector<std::pair<int, double>> O, A;
        for (size_t k = 0; k < rg.outer.size(); ++k) O.push_back({rg.outer[k], rg.outerAng[k]});
        {
            const size_t no0 = rg.outer.size();
            std::vector<std::vector<std::pair<double, int>>> onEdge(no0);
            // step 6.6d: a sample within a quarter of the sample spacing of a corner is the corner (a point a hair from it
            // made a sliver at the plate's corner that joined the side wall)
            double perim = 0;
            for (size_t e = 0; e < no0; ++e) perim += len(sub(at(pos, rg.outer[(e + 1) % no0]), at(pos, rg.outer[e])));
            const double tolp = std::max(1e-9 * st.diag, 0.25 * perim / n);
            for (int k = 0; k < n; ++k) {
                const int e = rg.seg[k];
                const int a0 = rg.outer[e], a1 = rg.outer[(e + 1) % no0];
                const V3 p = R0[k];
                if (len(sub(p, at(pos, a0))) <= tolp || len(sub(p, at(pos, a1))) <= tolp) continue;  // on a corner already
                onEdge[e].push_back({rg.segf[k], addp(p)});
                O.push_back({onEdge[e].back().second, st.TH[k]});
            }
            for (size_t e = 0; e < no0; ++e) {
                if (onEdge[e].empty()) continue;
                std::sort(onEdge[e].begin(), onEdge[e].end());
                const int a0 = rg.outer[e], a1 = rg.outer[(e + 1) % no0];
                // the kept face on this edge is rebuilt after both rings (it may be split by both: a side wall)
                std::vector<int> chain{a0};
                for (const auto &pt : onEdge[e]) chain.push_back(pt.second);
                chain.push_back(a1);
                splits[{a0, a1}] = chain;
            }
        }
        std::stable_sort(O.begin(), O.end(), [](const auto &p, const auto &q) { return p.second < q.second; });
        for (int k = 0; k < n; ++k) A.push_back({rowIdx[0][k], st.TH[k]});
        size_t io = 0, ia = 0;
        const size_t no = O.size(), na = A.size();
        std::vector<std::pair<char, size_t>> ring;
        while (io < no || ia < na) {
            const double ao = io < no ? O[io].second : INFINITY, aa = ia < na ? A[ia].second : INFINITY;
            if (ao <= aa) ring.push_back({'o', io++});
            else ring.push_back({'a', ia++});
        }
        size_t po = no - 1, pa = na - 1;
        for (const auto &rk : ring) {
            if (rk.first == 'o') { tris.push_back({O[po].first, O[rk.second].first, A[pa].first}); po = rk.second; }
            else { tris.push_back({O[po].first, A[rk.second].first, A[pa].first}); pa = rk.second; }
        }
        for (int sI = 0; sI + 1 < Sr; ++sI) {
            const auto &r0 = rowIdx[sI], &r1 = rowIdx[sI + 1];
            for (int k = 0; k < n; ++k) {
                const int k2 = (k + 1) % n;
                tris.push_back({r0[k], r0[k2], r1[k2]});
                tris.push_back({r0[k], r1[k2], r1[k]});
                if (k % 3 == 0) testEdges.push_back({r0[k], r1[k]});
            }
        }
    }
    // step 6.6d: every kept face with a split edge (a side wall) is triangulated again as a whole, with well-shaped
    // triangles (the 6.6c fans from one corner were long slivers across the wall)
    {
        std::vector<char> gone(nk0, 0);
        std::set<int> done;
        for (const auto &sp : splits) {
            int f = -1;
            for (size_t t = 0; t < nk0 && f < 0; ++t)
                for (int q = 0; q < 3; ++q)
                    if (tris[t][q] == sp.first.first && tris[t][(q + 1) % 3] == sp.first.second) { f = st.keepSurf[t]; break; }
            if (f < 0 || done.count(f)) continue;
            done.insert(f);
            std::vector<size_t> group;
            for (size_t t = 0; t < nk0; ++t) if (st.keepSurf[t] == f) group.push_back(t);
            std::vector<std::array<int, 3>> out;
            if (retriangulate(pos, tris, group, splits, &out)) {
                for (size_t t : group) gone[t] = 1;
                keptExtra.insert(keptExtra.end(), out.begin(), out.end());
            } else {  // not one simple outline: the edges are fanned as in 6.6c
                for (size_t t : group)
                    for (int q = 0; q < 3; ++q) {
                        const auto it = splits.find({tris[t][q], tris[t][(q + 1) % 3]});
                        if (it == splits.end()) continue;
                        const auto &chain = it->second;
                        const int c = tris[t][(q + 2) % 3];
                        gone[t] = 1;
                        for (size_t k = 0; k + 1 < chain.size(); ++k) keptExtra.push_back({chain[k], chain[k + 1], c});
                        break;
                    }
            }
        }
        std::vector<std::array<int, 3>> kept;
        for (size_t t = 0; t < nk0; ++t) if (!gone[t]) kept.push_back(tris[t]);
        const long delta = static_cast<long>(kept.size()) - static_cast<long>(nk0);
        tris.erase(tris.begin(), tris.begin() + static_cast<long>(nk0));
        tris.insert(tris.begin(), kept.begin(), kept.end());
        for (size_t &r : ringStart) r = static_cast<size_t>(static_cast<long>(r) + delta);
        nkKept = kept.size();
    }
    // both rings were swept with the same handedness: the bottom one faces the other way round the hole wall
    if (st.rings.size() > 1 && !st.rings[1].cap)
        for (size_t t = ringStart[1]; t < tris.size(); ++t) std::swap(tris[t][1], tris[t][2]);
    const size_t tube0 = tris.size();  // from here: the hole wall, then a blind hole's floor (runs of their own)
    const auto &ti = innerIdx[0], &bi = innerIdx[1];
    for (int k = 0; k < n; ++k) {
        const int k2 = (k + 1) % n;
        tris.push_back({ti[k], ti[k2], bi[k2]});
        tris.push_back({ti[k], bi[k2], bi[k]});
        testEdges.push_back({ti[k], bi[k]});
    }
    const size_t cap0 = tris.size();
    for (int ri : capAt) {  // a blind hole's floor: a flat fan across its moved rim
        const auto &L = innerIdx[ri];
        V3 cx{0, 0, 0};
        for (int i : L) cx = add(cx, at(pos, i));
        const int ci = addp(mul(cx, 1.0 / L.size()));
        for (int k = 0; k < n; ++k) {
            const int k2 = (k + 1) % n;
            if (ri == 1) tris.push_back({ci, L[k], L[k2]});
            else tris.push_back({ci, L[k2], L[k]});
        }
    }
    // the walls' rebuilt triangles belong to the kept part (they keep its winding)
    tris.insert(tris.begin() + static_cast<long>(nkKept), keptExtra.begin(), keptExtra.end());
    // orient: the kept part fixes the winding; the new part is flipped if it runs a kept boundary edge the same way
    const size_t nk = nkKept + keptExtra.size();
    std::set<std::pair<int, int>> dir;
    for (size_t t = 0; t < nk; ++t) for (int e = 0; e < 3; ++e) dir.insert({tris[t][e], tris[t][(e + 1) % 3]});
    bool flip = false;
    for (size_t t = nk; t < tris.size() && !flip; ++t)
        for (int e = 0; e < 3; ++e)
            if (dir.count({tris[t][e], tris[t][(e + 1) % 3]})) { flip = true; break; }
    if (flip) for (size_t t = nk; t < tris.size(); ++t) std::swap(tris[t][1], tris[t][2]);
    // vertices no triangle uses any more (the old rings' and the wall's own) are left out
    std::vector<int> remap(pos.size() / 3, -1);
    std::vector<double> P2;
    std::vector<int> I2;
    for (auto &T3 : tris)
        for (int &v : T3) {
            if (remap[v] < 0) remap[v] = static_cast<int>(P2.size() / 3), P2.insert(P2.end(), {pos[3 * v], pos[3 * v + 1], pos[3 * v + 2]});
            I2.push_back(remap[v]);
        }
    manifold::Manifold m;
    try {
        // the kept part's rebuilt triangles went in before the rings: the wall and floor runs moved on by as many
        const size_t w0 = tube0 + keptExtra.size(), f0 = cap0 + keptExtra.size(), end = tris.size();
        manifold::MeshGL64 g;
        g.numProp = 3;
        g.vertProperties.assign(P2.begin(), P2.end());
        g.triVerts.assign(I2.begin(), I2.end());
        // runs: the body's kept part, each swept ring, the hole wall, a blind hole's floor (owner 6.6e: a ring's triangle
        // at the outer loop's corner bends unlike its neighbours and became a face of its own, a tooth; the web build
        // keeps each ring one face by its run, WHOLE_RUNS)
        const size_t r0 = ringStart[0] + keptExtra.size(), r1 = (ringStart.size() > 1 ? ringStart[1] : tube0) + keptExtra.size();
        const std::uint32_t id0 = manifold::Manifold::ReserveIDs(5);
        const size_t cuts[6] = {0, r0, r1, w0, f0, end};
        g.runIndex = {0};
        g.runOriginalID.clear();
        std::uint32_t ids[5] = {0, 0, 0, 0, 0};
        for (int k = 0; k < 5; ++k)
            if (cuts[k + 1] > cuts[k]) {  // empty runs (a blind hole's ring, no floor) are left out
                g.runIndex.push_back(3 * cuts[k + 1]);
                g.runOriginalID.push_back(id0 + k);
                ids[k] = id0 + k;
            }
        m = manifold::Manifold(g);
        if (m.Status() != manifold::Manifold::Error::NoError) return 0;
        if (runs) runs->ring[0] = ids[1], runs->ring[1] = ids[2], runs->wall = ids[3], runs->floor = ids[4];
    } catch (...) {
        return 0;
    }
    if (m.Volume() < 0) return 0;
    *out = m;
    if (check && (outside || segments_cross(pos, tris, testEdges))) return 2;
    return 1;
}

// web liftBore: 1 lifted (*out, *next: what the result remembers), 0 refused, -1 not a hole that can be lifted
int lift_bore(const ss_mesh *host, const Topo &T, int surf, const Bore &bore, const double M[16], manifold::Manifold *out,
              std::shared_ptr<const LiftState> *next, LiftRuns *runs) {
    std::shared_ptr<const LiftState> st = host->lift;
    std::array<double, 16> Mt;
    if (st) Mt = mul4(M, st->M.data());
    else {
        st = shoulder_setup(T, surf, bore);
        if (!st) return -1;
        std::copy(M, M + 16, Mt.begin());
    }
    if (shoulder_build(*st, Mt.data(), true, out, runs) != 1) return 0;  // failed, or the hole runs out through the body's wall
    const double d = st->diag;
    if (!(out->Volume() > 1e-9 * d * d * d)) return 0;
    auto nx = std::make_shared<LiftState>(*st);
    nx->M = Mt;
    *next = nx;
    return 1;
}

bool rigid_move(const double M[16]) {
    const auto col = [&](int k) { return std::sqrt(M[4 * k] * M[4 * k] + M[4 * k + 1] * M[4 * k + 1] + M[4 * k + 2] * M[4 * k + 2]); };
    const auto dc = [&](int i, int j) { return M[4 * i] * M[4 * j] + M[4 * i + 1] * M[4 * j + 1] + M[4 * i + 2] * M[4 * j + 2]; };
    return std::fabs(col(0) - 1) < 1e-6 && std::fabs(col(1) - 1) < 1e-6 && std::fabs(col(2) - 1) < 1e-6 && std::fabs(dc(0, 1)) < 1e-6 &&
           std::fabs(dc(0, 2)) < 1e-6 && std::fabs(dc(1, 2)) < 1e-6;
}

// web invAffine
bool inv_affine(const double *M, double *R) {
    const double a = M[0], b = M[4], c = M[8], d = M[1], e = M[5], f = M[9], g = M[2], h = M[6], k = M[10];
    const double A = e * k - f * h, B = -(d * k - f * g), C = d * h - e * g;
    const double det = a * A + b * B + c * C;
    if (std::fabs(det) < 1e-14) return false;
    const double i00 = A / det, i01 = -(b * k - c * h) / det, i02 = (b * f - c * e) / det, i10 = B / det, i11 = (a * k - c * g) / det,
                 i12 = -(a * f - c * d) / det, i20 = C / det, i21 = -(a * h - b * g) / det, i22 = (a * e - b * d) / det;
    const double tx = M[12], ty = M[13], tz = M[14];
    const double out[16] = {i00, i10, i20, 0, i01, i11, i21, 0, i02, i12, i22, 0,
                            -(i00 * tx + i01 * ty + i02 * tz), -(i10 * tx + i11 * ty + i12 * tz), -(i20 * tx + i21 * ty + i22 * tz), 1};
    std::copy(out, out + 16, R);
    return true;
}

} // namespace

// web carryRigid: a whole body moved or turned keeps what its lifted hole remembers, carried along (a move or turn only)
std::shared_ptr<const LiftState> carry_lift(const std::shared_ptr<const LiftState> &st, const double M[16]) {
    if (!st || !rigid_move(M)) return nullptr;
    double Ti[16];
    if (!inv_affine(M, Ti)) return nullptr;
    auto nx = std::make_shared<LiftState>(*st);
    for (size_t i = 0; i + 2 < nx->pos.size(); i += 3) {
        const V3 q = xform(M, V3{nx->pos[i], nx->pos[i + 1], nx->pos[i + 2]});
        nx->pos[i] = q[0], nx->pos[i + 1] = q[1], nx->pos[i + 2] = q[2];
    }
    const auto lin = [&](const V3 &d) { return unit(V3{M[0] * d[0] + M[4] * d[1] + M[8] * d[2], M[1] * d[0] + M[5] * d[1] + M[9] * d[2], M[2] * d[0] + M[6] * d[1] + M[10] * d[2]}); };
    nx->cyl.c = xform(M, nx->cyl.c);
    nx->cyl.a = lin(nx->cyl.a);
    nx->cyl.u = lin(nx->cyl.u);
    nx->cyl.v = lin(nx->cyl.v);
    for (LiftRing &rg : nx->rings) {
        for (V3 &p : rg.inner0) p = xform(M, p);
        for (V3 &p : rg.row0) p = xform(M, p);
    }
    const auto TM = mul4(M, st->M.data());
    nx->M = mul4(TM.data(), Ti);
    return nx;
}

namespace {
// ---- web transformSurface: an outer surface moved as one, the body rebuilt from its bounding planes ----
struct Plane {
    V3 n, p, t1, t2;
    double d = 0;
    bool on_wall = false;
};

bool plane_of(const V3 &a, const V3 &b, const V3 &c, double size, Plane *q) {
    const V3 u = sub(b, a), v = sub(c, a);
    V3 n = cross(u, v);
    const double l = len(n);
    if (l < 1e-12 * size * size) return false;
    n = mul(n, 1 / l);
    q->n = n;
    q->d = dot(n, a);
    q->p = a;
    q->t1 = u;
    q->t2 = v;
    return true;
}

bool transform_surface(const Topo &T, int surf, const manifold::Manifold &body, const double M[16], manifold::Manifold *result) {
    const manifold::Box bx = body.BoundingBox();
    double size = std::max({bx.max.x - bx.min.x, bx.max.y - bx.min.y, bx.max.z - bx.min.z});
    if (!(size > 0)) size = 1;
    const auto same = [&](const Plane &q, const Plane &r) { return dot(q.n, r.n) > 1 - 1e-4 && std::fabs(q.d - r.d) < 2e-4 * size; };
    const int nt = static_cast<int>(T.I.size() / 3);
    std::vector<Plane> facets;
    for (int t = 0; t < nt; ++t) {
        if (T.surf[t] != surf) continue;
        Plane q;
        if (plane_of(at(T.P, T.I[3 * t]), at(T.P, T.I[3 * t + 1]), at(T.P, T.I[3 * t + 2]), size, &q) &&
            std::none_of(facets.begin(), facets.end(), [&](const Plane &r) { return same(q, r); }))
            facets.push_back(q);
    }
    if (facets.empty()) return false;
    const manifold::Manifold hull = body.Hull();
    const manifold::Manifold D = hull - body;
    const manifold::MeshGL64 g = hull.GetMeshGL64();
    using Key = std::array<long long, 3>;
    const auto wk = [](const V3 &p) { return Key{std::llround(p[0] * 1e4), std::llround(p[1] * 1e4), std::llround(p[2] * 1e4)}; };
    std::set<Key> wall_pts;
    for (int t = 0; t < nt; ++t)
        if (T.surf[t] == surf)
            for (int e = 0; e < 3; ++e) wall_pts.insert(wk(at(T.P, T.I[3 * t + e])));
    std::map<Key, std::set<int>> touches;
    for (int t = 0; t < nt; ++t) {
        if (T.surf[t] == surf) continue;
        for (int e = 0; e < 3; ++e) {
            const Key k = wk(at(T.P, T.I[3 * t + e]));
            if (wall_pts.count(k)) touches[k].insert(T.surf[t]);
        }
    }
    const auto along_one_edge = [&](const std::array<Key, 3> &ks) {
        const auto it = touches.find(ks[0]);
        if (it == touches.end()) return false;
        for (int sf : it->second) {
            bool all = true;
            for (const Key &k : ks) {
                const auto jt = touches.find(k);
                all = all && jt != touches.end() && jt->second.count(sf);
            }
            if (all) return true;
        }
        return false;
    };
    std::vector<Plane> planes;
    for (size_t i = 0; i + 2 < g.triVerts.size(); i += 3) {
        const auto hp = [&](size_t k) { const double *q = &g.vertProperties[g.triVerts[i + k] * g.numProp]; return V3{q[0], q[1], q[2]}; };
        Plane q;
        if (!plane_of(hp(0), hp(1), hp(2), size, &q)) continue;
        const std::array<Key, 3> ks{wk(hp(0)), wk(hp(1)), wk(hp(2))};
        q.on_wall = wall_pts.count(ks[0]) && wall_pts.count(ks[1]) && wall_pts.count(ks[2]) && !along_one_edge(ks);
        const auto prev = std::find_if(planes.begin(), planes.end(), [&](const Plane &r) { return same(q, r); });
        if (prev == planes.end()) planes.push_back(q);
        else if (q.on_wall) prev->on_wall = true;
    }
    int matched = 0;
    std::vector<Plane> moved;
    for (const Plane &q : planes) {
        const auto f = std::find_if(facets.begin(), facets.end(), [&](const Plane &r) { return same(q, r); });
        const Plane *src = f != facets.end() ? &*f : q.on_wall ? &q : nullptr;
        if (!src) { moved.push_back(q); continue; }
        ++matched;
        const V3 p = xform(M, src->p), p1 = xform(M, add(src->p, src->t1)), p2 = xform(M, add(src->p, src->t2));
        Plane r;
        moved.push_back(plane_of(p, p1, p2, size, &r) ? r : q);
    }
    if (matched < std::max(1.0, facets.size() * 0.5)) return false;  // the wall is not on the outside of the body
    const double ext = 4 * size + 4 * std::hypot(std::hypot(bx.max.x - bx.min.x, bx.max.y - bx.min.y), bx.max.z - bx.min.z);
    manifold::Manifold out = manifold::Manifold::Cube({ext, ext, ext}, true)
                                 .Translate({(bx.min.x + bx.max.x) / 2, (bx.min.y + bx.max.y) / 2, (bx.min.z + bx.max.z) / 2});
    for (const Plane &q : moved) {
        out = out.TrimByPlane({-q.n[0], -q.n[1], -q.n[2]}, -q.d);
        if (!(out.Volume() > 1e-12)) throw std::runtime_error("That move leaves nothing of the body");
    }
    if (D.Volume() > 1e-9 * std::max(1.0, hull.Volume())) {
        manifold::Manifold hollow;
        bool have = false;
        for (const manifold::Manifold &part : D.Decompose()) {
            const double v = part.Volume(), a = part.SurfaceArea();
            if (2 * v / (a > 0 ? a : 1) > 1e-4 * size) hollow = have ? hollow + part : part, have = true;
        }
        if (have) out = out - hollow;
    }
    *result = clean(out);
    return true;
}

// ---- which face the moved one is in the result (web: findCylSurf for a hole, resolveSurf for any other) ----
int find_cyl_surf(const Topo &T, const Bore &now) {
    int best = -1;
    double bs = INFINITY;
    for (int i = 0; i < static_cast<int>(T.surfs.size()); ++i) {
        if (T.surfs[i].planar) continue;
        Cylinder q;
        if (!surface_cylinder(T, i, &q) || !q.hole) continue;
        const V3 qa{q.a[0], q.a[1], q.a[2]}, qc{q.c[0], q.c[1], q.c[2]};
        if (std::fabs(dot(qa, now.a)) < 0.999) continue;
        const V3 w = sub(qc, now.c);
        const double al = dot(w, now.a);
        const double off = len(sub(w, mul(now.a, al))), dr = std::fabs(q.r - now.r);
        if (off > 0.05 * now.r + 1e-6 || dr > 0.02 * now.r + 1e-6) continue;
        const double score = off + dr + 1e-3 * std::fabs(al);
        if (score < bs) bs = score, best = i;
    }
    return best;
}

int resolve_surf(const Topo &T, const V3 &c, const V3 &n) {
    int best = -1;
    double bs = INFINITY;
    for (int i = 0; i < static_cast<int>(T.surfs.size()); ++i) {
        const Surface &s = T.surfs[i];
        const double d = len(sub(V3{s.c[0], s.c[1], s.c[2]}, c));
        const double score = d - 0.25 * dot(V3{s.n[0], s.n[1], s.n[2]}, n);
        if (score < bs) bs = score, best = i;
    }
    return best;
}

// ---- owner 6.6g: a face turned about its own normal makes a twist, as the 3ds Max Twist modifier about that axis ----
// (a decision that differs from the web build on purpose: there it bends the walls; owner, 2026-11-10)
// The axis is the face's normal through its centre; a point at distance d from the body's far end along the axis turns
// by Angle x d / L about it (L: the body's length along the axis), so every cross-section keeps its shape and size and is
// only turned. The untwisted body is cut into rings across the axis first (at most 5 degrees of turn per ring, at least
// 8), and into sectors round it (every 10 degrees) so the walls look smooth.

// cuts every triangle into the pieces between the parallel planes dot(p, dir) = lev[k] (lev sorted): each piece lies
// between two neighbouring planes, so the triangles do not multiply across planes; a cut point is shared along its
// edge, and a point within eps of a plane counts as on it (no sliver beside it)
void slab_cut(std::vector<double> &P, std::vector<int> &I, std::vector<int> &run, const V3 &dir, const std::vector<double> &lev, double eps) {
    if (lev.empty()) return;
    const int nv0 = static_cast<int>(P.size() / 3);
    std::vector<double> d(nv0);
    for (int v = 0; v < nv0; ++v) {
        d[v] = dot(at(P, v), dir);
        const auto it = std::lower_bound(lev.begin(), lev.end(), d[v]);  // snap onto a plane it nearly lies on
        if (it != lev.end() && *it - d[v] < eps) d[v] = *it;
        if (it != lev.begin() && d[v] - *(it - 1) < eps) d[v] = *(it - 1);
    }
    const auto slab = [&](double x) { return static_cast<int>(std::upper_bound(lev.begin(), lev.end(), x) - lev.begin()); };  // 0..lev.size()
    std::map<std::array<int, 3>, int> cache;  // (edge, level) -> cut point
    const auto cutAt = [&](int a, int b, int k) {
        if (a > b) std::swap(a, b);
        const std::array<int, 3> key{a, b, k};
        const auto it = cache.find(key);
        if (it != cache.end()) return it->second;
        const double t = (lev[k] - d[a]) / (d[b] - d[a]);
        const V3 q = lerp(at(P, a), at(P, b), t);
        const int i = static_cast<int>(P.size() / 3);
        P.insert(P.end(), q.begin(), q.end());
        cache.emplace(key, i);
        return i;
    };
    std::vector<int> I2, R2;
    I2.reserve(I.size() * 2);
    R2.reserve(run.size() * 2);
    const int nt = static_cast<int>(I.size() / 3);
    for (int t = 0; t < nt; ++t) {
        const int v[3] = {I[3 * t], I[3 * t + 1], I[3 * t + 2]};
        double lo = std::min({d[v[0]], d[v[1]], d[v[2]]}), hi = std::max({d[v[0]], d[v[1]], d[v[2]]});
        // the planes strictly inside the triangle's span
        const int k0 = slab(lo), k1 = static_cast<int>(std::lower_bound(lev.begin(), lev.end(), hi) - lev.begin());
        if (k0 >= k1) {
            I2.insert(I2.end(), v, v + 3), R2.push_back(run[t]);
            continue;
        }
        // walk the slabs between consecutive cut levels (the triangle's own span split at levels k0..k1-1)
        for (int s = k0; s <= k1; ++s) {
            const double a0 = s == k0 ? -INFINITY : lev[s - 1], a1 = s == k1 ? INFINITY : lev[s];
            std::vector<int> poly;
            for (int e = 0; e < 3; ++e) {
                const int p = v[e], q = v[(e + 1) % 3];
                const double dp = d[p], dq = d[q];
                if (dp >= a0 && dp <= a1) poly.push_back(p);
                // the levels this edge crosses strictly, in order from p to q, that bound this slab
                for (int bound = 0; bound < 2; ++bound) {
                    const int kk = bound == 0 ? (dp < dq ? s - 1 : s) : (dp < dq ? s : s - 1);
                    if (kk < k0 || kk >= k1) continue;
                    const double L = lev[kk];
                    if ((dp < L && L < dq) || (dq < L && L < dp)) poly.push_back(cutAt(p, q, kk));
                }
            }
            // drop repeats (a point listed twice in a row)
            std::vector<int> clean;
            for (int x : poly) if (clean.empty() || clean.back() != x) clean.push_back(x);
            while (clean.size() > 1 && clean.front() == clean.back()) clean.pop_back();
            for (size_t k = 1; k + 1 < clean.size(); ++k) I2.insert(I2.end(), {clean[0], clean[k], clean[k + 1]}), R2.push_back(run[t]);
        }
    }
    I.swap(I2), run.swap(R2);
}

// owner's m6.6g check (2026-11-10): each wall cell of a twisted body (one ring high: two corners on one ring, two on the
// next) is a warped quad; the slab cut split it on a diagonal chosen before the turn, so turned one way every cell bulged
// out and turned the other way every cell caved in (-0.34 % volume at -2077 degrees, +0.04 % at +134). Each cell now
// takes the diagonal that stays closer to the true twisted wall (its middle against where the twist puts the middle of
// the untwisted diagonal), whichever way it was turned. P0: the untwisted points (the cell must be a convex quad there),
// P: twisted, tw: the twist of an untwisted point; I edited in place.
template <class Tw>
void flip_wall_diagonals(const std::vector<double> &P0, const std::vector<double> &P, std::vector<int> &I,
                         const std::vector<int> &run, const V3 &n, double eps, const Tw &tw) {
    const int nt = static_cast<int>(I.size() / 3);
    const auto h = [&](int v) { return dot(at(P0, v), n); };
    std::unordered_map<std::uint64_t, int> half;  // directed edge (a -> b) -> 3 x triangle + corner of a
    half.reserve(static_cast<size_t>(nt) * 3);
    const auto key = [](int a, int b) { return (static_cast<std::uint64_t>(static_cast<std::uint32_t>(a)) << 32) | static_cast<std::uint32_t>(b); };
    for (int t = 0; t < nt; ++t)
        for (int e = 0; e < 3; ++e) half[key(I[3 * t + e], I[3 * t + (e + 1) % 3])] = 3 * t + e;
    std::vector<char> done(nt, 0);
    const auto miss = [&](int p, int q) {  // how far the middle of the twisted diagonal p-q is from the twisted wall
        return len(sub(mul(add(at(P, p), at(P, q)), 0.5), tw(mul(add(at(P0, p), at(P0, q)), 0.5))));
    };
    for (int t = 0; t < nt; ++t) {
        if (done[t]) continue;
        for (int e = 0; e < 3 && !done[t]; ++e) {
            const int a = I[3 * t + e], b = I[3 * t + (e + 1) % 3], cc = I[3 * t + (e + 2) % 3];
            if (std::fabs(h(a) - h(b)) <= eps) continue;  // only a diagonal: its ends on two rings
            const auto it = half.find(key(b, a));
            if (it == half.end()) continue;
            const int u = it->second / 3, g = it->second % 3;
            if (u == t || done[u] || run[u] != run[t]) continue;
            const int d = I[3 * u + (g + 2) % 3];
            // one ring high: c beside one end, d beside the other
            const bool cell = (std::fabs(h(cc) - h(a)) <= eps && std::fabs(h(d) - h(b)) <= eps) ||
                              (std::fabs(h(cc) - h(b)) <= eps && std::fabs(h(d) - h(a)) <= eps);
            if (!cell || half.count(key(cc, d)) || half.count(key(d, cc))) continue;
            // convex before the turn: the other diagonal c-d crosses a-b inside the cell
            const V3 A = at(P0, a), B = at(P0, b), C = at(P0, cc), D = at(P0, d);
            const V3 nq = cross(sub(B, A), sub(C, A));
            if (!(len(nq) > 0)) continue;
            const auto side = [&](const V3 &p, const V3 &q, const V3 &x) { return dot(cross(sub(q, p), sub(x, p)), nq); };
            if (!(side(A, B, C) * side(A, B, D) < 0 && side(C, D, A) * side(C, D, B) < 0)) continue;
            // (a, b, c) + (b, a, d) -> (a, d, c) + (d, b, c) when c-d stays closer to the wall
            if (!(miss(cc, d) < miss(a, b))) continue;
            I[3 * t] = a, I[3 * t + 1] = d, I[3 * t + 2] = cc;
            I[3 * u] = d, I[3 * u + 1] = b, I[3 * u + 2] = cc;
            done[t] = done[u] = 1;
        }
    }
}

// a triangle crossing another it shares no corner with (a uniform grid of boxes)
bool self_pierces(const std::vector<double> &P, const std::vector<int> &I) {
    const int nt = static_cast<int>(I.size() / 3);
    if (!nt) return false;
    V3 mn{INFINITY, INFINITY, INFINITY}, mx{-INFINITY, -INFINITY, -INFINITY};
    for (size_t i = 0; i + 2 < P.size(); i += 3)
        for (int k = 0; k < 3; ++k) mn[k] = std::min(mn[k], P[i + k]), mx[k] = std::max(mx[k], P[i + k]);
    const double eps = 2e-7 * std::max(len(sub(mx, mn)), 1e-12), same = 1e-5 * std::max(len(sub(mx, mn)), 1e-12);
    std::vector<double> bb(6 * static_cast<size_t>(nt));
    for (int t = 0; t < nt; ++t)
        for (int k = 0; k < 3; ++k) {
            const double a = P[3 * I[3 * t] + k], b = P[3 * I[3 * t + 1] + k], c = P[3 * I[3 * t + 2] + k];
            bb[6 * t + k] = std::min({a, b, c}) - eps, bb[6 * t + 3 + k] = std::max({a, b, c}) + eps;
        }
    const int G = std::max(4, std::min(96, static_cast<int>(std::lround(std::cbrt(static_cast<double>(nt)) * 1.5))));
    double cell[3];
    for (int k = 0; k < 3; ++k) cell[k] = (mx[k] - mn[k]) / G > 0 ? (mx[k] - mn[k]) / G : 1;
    const auto ci = [&](double v, int k) { return std::max(0, std::min(G - 1, static_cast<int>(std::floor((v - mn[k]) / cell[k])))); };
    std::unordered_map<int, std::vector<int>> grid;
    for (int u = 0; u < nt; ++u)
        for (int x = ci(bb[6 * u], 0); x <= ci(bb[6 * u + 3], 0); ++x)
            for (int y = ci(bb[6 * u + 1], 1); y <= ci(bb[6 * u + 4], 1); ++y)
                for (int z = ci(bb[6 * u + 2], 2); z <= ci(bb[6 * u + 5], 2); ++z) grid[(x * G + y) * G + z].push_back(u);
    std::vector<int> stamp(nt, -1);
    for (int t = 0; t < nt; ++t)
        for (int x = ci(bb[6 * t], 0); x <= ci(bb[6 * t + 3], 0); ++x)
            for (int y = ci(bb[6 * t + 1], 1); y <= ci(bb[6 * t + 4], 1); ++y)
                for (int z = ci(bb[6 * t + 2], 2); z <= ci(bb[6 * t + 5], 2); ++z) {
                    const auto it = grid.find((x * G + y) * G + z);
                    if (it == grid.end()) continue;
                    for (int u : it->second) {
                        if (u <= t || stamp[u] == t) continue;
                        stamp[u] = t;
                        // neighbours: a shared corner, or corners at the same spot (cuts close together leave points a
                        // hair apart; touching there is no crossing)
                        bool share = false;
                        for (int e = 0; e < 3 && !share; ++e)
                            for (int g = 0; g < 3 && !share; ++g)
                                share = I[3 * t + e] == I[3 * u + g] || len(sub(at(P, I[3 * t + e]), at(P, I[3 * u + g]))) < same;
                        if (share) continue;
                        bool over = true;
                        for (int k = 0; k < 3 && over; ++k) over = bb[6 * t + k] <= bb[6 * u + 3 + k] && bb[6 * u + k] <= bb[6 * t + 3 + k];
                        if (over && triangles_intersect(P, 3 * I[3 * t], 3 * I[3 * t + 1], 3 * I[3 * t + 2], 3 * I[3 * u], 3 * I[3 * u + 1], 3 * I[3 * u + 2], eps))
                            return true;
                    }
                }
    return false;
}

} // namespace

// what a twisted body remembers (owner 6.6g): the body before the twist, its turned face, the axis and the total angle,
// so the same face turned again adds to the angle and a pull of it spreads the same angle over the new length
struct TwistState {
    std::shared_ptr<ss_mesh> base;
    int baseFace = -1;
    double c[3] = {0, 0, 0}, n[3] = {0, 0, 1};
    double deg = 0;
    int faceRun = 0;
};

namespace {

// the twist of base's flat face baseFace by deg degrees in all (owner's rule above); null if it cannot be made
ss_mesh *twist_build(const std::shared_ptr<ss_mesh> &base, int baseFace, double deg, bool live, int *new_face) {
    const Topo *T = topo_of(base.get());
    if (!T || baseFace < 0 || baseFace >= static_cast<int>(T->surfs.size()) || !T->surfs[baseFace].planar) throw Refused();
    const Surface &S = T->surfs[baseFace];
    const V3 c{S.c[0], S.c[1], S.c[2]}, n = unit(V3{S.n[0], S.n[1], S.n[2]});
    std::vector<double> P = T->P;
    std::vector<int> I = T->I;
    const double diag = T->diag > 0 ? T->diag : 1;
    double smin = 0;
    for (size_t v = 0; v < P.size() / 3; ++v) smin = std::min(smin, dot(sub(at(P, static_cast<int>(v)), c), n));
    const double L = -smin;  // from the far end to the turned face
    if (!(L > 1e-9 * diag)) throw Refused();
    const int nt = static_cast<int>(I.size() / 3);
    // every face of the untwisted body becomes a run of its own: twisted, each wall stays one face however steep the
    // twist (a run is one face by construction), and the turned face is found again by its run
    std::vector<int> run(nt, 0);
    int top = 0;
    if (base->run.size() == static_cast<size_t>(nt))
        for (int r : base->run) top = std::max(top, r);
    for (int t = 0; t < nt; ++t) run[t] = top + 1 + T->surf[t];
    const int faceRun = top + 1 + baseFace;
    const double eps = 1e-6 * diag;  // a point this close to a cut plane is on it: no sliver beside it
    // round the axis: two crossing families of planes along it, about 10 degrees of arc apart at the body's widest, so
    // the walls look smooth; then rings across it (at most 5 degrees of turn each, at least 8; while dragging at most
    // 10 degrees, so the live result keeps up)
    const V3 e1 = unit(cross(std::fabs(n[2]) < 0.9 ? V3{0, 0, 1} : V3{1, 0, 0}, n)), e2 = cross(n, e1);
    double rmax = 0;
    for (size_t v = 0; v < P.size() / 3; ++v) {
        const V3 w = sub(at(P, static_cast<int>(v)), c);
        rmax = std::max(rmax, len(sub(w, mul(n, dot(w, n)))));
    }
    const double gap = std::max(rmax * (live ? 20.0 : 10.0) * kPi / 180, 1e-6 * diag);
    for (const V3 &e : {e1, e2}) {
        double lo = INFINITY, hi = -INFINITY;
        for (size_t v = 0; v < P.size() / 3; ++v) {
            const double x = dot(at(P, static_cast<int>(v)), e);
            lo = std::min(lo, x), hi = std::max(hi, x);
        }
        std::vector<double> lev;
        const int nl = static_cast<int>(std::ceil((hi - lo) / gap));
        for (int k = 1; k < nl; ++k) lev.push_back(lo + (hi - lo) * k / nl);
        slab_cut(P, I, run, e, lev, eps);
    }
    const int rings = std::max(8, static_cast<int>(std::ceil(std::fabs(deg) / (live ? 10.0 : 5.0) - 1e-9)));
    {
        std::vector<double> lev;
        for (int j = 1; j < rings; ++j) lev.push_back(dot(n, c) - L + L * j / rings);
        slab_cut(P, I, run, n, lev, eps);
    }
    const double rad = deg * kPi / 180;
    const auto twist_of = [&](const V3 &p) {
        const V3 w = sub(p, c);
        const double h = dot(w, n);
        const V3 r = sub(w, mul(n, h));
        const double phi = rad * (h + L) / L;
        return add(add(c, mul(n, h)), add(mul(r, std::cos(phi)), mul(cross(n, r), std::sin(phi))));
    };
    const std::vector<double> P0 = P;  // untwisted
    for (size_t v = 0; v < P.size() / 3; ++v) {
        const V3 q = twist_of(at(P0, static_cast<int>(v)));
        for (int k = 0; k < 3; ++k) P[3 * v + k] = q[k];
    }
    flip_wall_diagonals(P0, P, I, run, n, eps, twist_of);
    if (!live && self_pierces(P, I)) throw Refused();  // only a real self-intersection is refused
    FaceRuns fr;
    const manifold::Manifold mf = solid_of(P, I, run, &fr);
    if (!(mf.Volume() > 1e-12)) throw Refused();
    std::vector<std::uint32_t> orig;
    auto *out = new ss_mesh{from_manifold(mf, &orig)};
    out->run.resize(orig.size());
    for (size_t i = 0; i < orig.size(); ++i) {
        const auto it = fr.id_run.find(orig[i]);
        out->run[i] = it == fr.id_run.end() ? 0 : it->second;
    }
    auto st = std::make_shared<TwistState>();
    st->base = base;
    st->baseFace = baseFace;
    for (int k = 0; k < 3; ++k) st->c[k] = c[k], st->n[k] = n[k];
    st->deg = deg;
    st->faceRun = faceRun;
    out->twist = st;
    if (new_face) {
        *new_face = -1;
        const Topo *T2 = topo_of(out);
        for (size_t t = 0; T2 && t < out->run.size() && *new_face < 0; ++t)
            if (out->run[t] == faceRun) *new_face = T2->surf[t];
    }
    return out;
}

// is face the turned face of m's twist?
bool is_twisted_end(const ss_mesh *m, const Topo &T, int face) {
    if (!m->twist || m->run.size() != T.surf.size()) return false;
    for (size_t t = 0; t < m->run.size(); ++t)
        if (m->run[t] == m->twist->faceRun && T.surf[t] == face) return true;
    return false;
}

std::shared_ptr<ss_mesh> held(const ss_mesh *m) { return std::shared_ptr<ss_mesh>(ss_mesh_retain(const_cast<ss_mesh *>(m)), ss_mesh_free); }

} // namespace

// a twisted body carried by a whole-body move or turn: its untwisted body and axis go with it (a mirror drops it)
std::shared_ptr<const TwistState> carry_twist(const std::shared_ptr<const TwistState> &st, const double M[16]) {
    if (!st || !rigid_move(M)) return nullptr;
    ss_mesh *b = ss_mesh_transform(st->base.get(), M);
    if (!b) return nullptr;
    auto nx = std::make_shared<TwistState>(*st);
    nx->base = std::shared_ptr<ss_mesh>(b, ss_mesh_free);
    const V3 c2 = xform(M, V3{st->c[0], st->c[1], st->c[2]});
    const V3 n2 = unit(sub(xform(M, V3{st->c[0] + st->n[0], st->c[1] + st->n[1], st->c[2] + st->n[2]}), c2));
    for (int k = 0; k < 3; ++k) nx->c[k] = c2[k], nx->n[k] = n2[k];
    return nx;
}

namespace {

// owner 6.6h (2026-11-12, beyond the web build like the twist): a rotary-draw tube bend. The body's neutral axis is the
// line through origin along axis (t = 0 at the body's start); the bend centre lies at t = start, radius along toward.
// Before start nothing moves (the clamp). A point at t in [start, start + R phi] goes round the centre by (t - start) / R
// at its own distance R - y from it (y = its offset towards the centre); after that the free leg goes on straight at
// the angle phi. So the neutral axis keeps its length and every section keeps its shape and size.
struct BendMap {
    V3 o, a, b, w, cc;
    double start, R, phi;
    V3 operator()(const V3 &p) const {
        const V3 d = sub(p, o);
        const double t = dot(d, a), y = dot(d, b), z = dot(d, w);
        if (t <= start) return p;
        const double s = std::min(t - start, R * phi), th = s / R, rest = t - start - s;
        const V3 radial = add(mul(b, -std::cos(th)), mul(a, std::sin(th)));  // from the centre towards the axis point
        const V3 tang = add(mul(a, std::cos(th)), mul(b, std::sin(th)));
        return add(add(add(cc, mul(radial, R - y)), mul(w, z)), mul(tang, rest));
    }
};

ss_mesh *bend_build(const ss_mesh *m, const double origin[3], const double axis[3], const double toward[3], double start,
                    double R, double deg, bool live, double *applied) {
    const Topo *T = topo_of(m);
    if (!T) throw Refused();
    BendMap f;
    f.o = V3{origin[0], origin[1], origin[2]};
    f.a = unit(V3{axis[0], axis[1], axis[2]});
    f.b = unit(sub(V3{toward[0], toward[1], toward[2]}, mul(f.a, dot(V3{toward[0], toward[1], toward[2]}, f.a))));
    f.w = cross(f.a, f.b);
    f.start = start;
    f.R = R;
    std::vector<double> P = T->P;
    std::vector<int> I = T->I;
    const double diag = T->diag > 0 ? T->diag : 1;
    double tmax = -INFINITY, ymax = -INFINITY;
    for (size_t v = 0; v < P.size() / 3; ++v) {
        const V3 d = sub(at(P, static_cast<int>(v)), f.o);
        tmax = std::max(tmax, dot(d, f.a));
        if (dot(d, f.a) > start - 1e-9 * diag) ymax = std::max(ymax, dot(d, f.b));
    }
    if (!(start < tmax)) throw Refused();
    if (!(R > ymax)) {
        set_error(SS_ERR_INVALID, "invalid · R < half thickness");
        return nullptr;
    }
    // the angle stops where the free part is used up
    const double maxPhi = (tmax - start) / R;
    f.phi = std::min(std::fabs(deg) * kPi / 180, maxPhi);
    if (applied) *applied = f.phi * 180 / kPi;
    f.cc = add(add(f.o, mul(f.a, start)), mul(f.b, R));
    // every face a run of its own (a bent wall stays one face), rings across the axis at most 3 degrees (6 live)
    const int nt = static_cast<int>(I.size() / 3);
    std::vector<int> run(nt, 0);
    int top = 0;
    if (m->run.size() == static_cast<size_t>(nt))
        for (int r : m->run) top = std::max(top, r);
    for (int t = 0; t < nt; ++t) run[t] = top + 1 + T->surf[t];
    if (f.phi > 0) {
        const int rings = std::max(1, static_cast<int>(std::ceil(f.phi * 180 / kPi / (live ? 6.0 : 3.0) - 1e-9)));
        std::vector<double> lev;
        const double t0 = dot(f.o, f.a) + start;
        for (int j = 0; j <= rings; ++j) lev.push_back(t0 + R * f.phi * j / rings);
        slab_cut(P, I, run, f.a, lev, 1e-6 * diag);
    }
    for (size_t v = 0; v < P.size() / 3; ++v) {
        const V3 q = f(at(P, static_cast<int>(v)));
        for (int k = 0; k < 3; ++k) P[3 * v + k] = q[k];
    }
    if (!live && self_pierces(P, I)) throw Refused();  // only a real self-intersection is refused
    FaceRuns fr;
    const manifold::Manifold mf = solid_of(P, I, run, &fr);
    if (!(mf.Volume() > 1e-12)) throw Refused();
    std::vector<std::uint32_t> orig;
    auto *out = new ss_mesh{from_manifold(mf, &orig)};
    out->run.resize(orig.size());
    for (size_t i = 0; i < orig.size(); ++i) {
        const auto it = fr.id_run.find(orig[i]);
        out->run[i] = it == fr.id_run.end() ? 0 : it->second;
    }
    return out;
}

} // namespace

} // namespace ss

extern "C" {

ss_mesh *ss_mesh_twist_face(const ss_mesh *m, int face, double deg, int live, int *new_face) {
    if (new_face) *new_face = -1;
    ss::set_error(SS_OK, "");
    const ss::Topo *T = m ? ss::topo_of(m) : nullptr;
    if (!T || face < 0 || face >= static_cast<int>(T->surfs.size()) || !std::isfinite(deg)) {
        ss::set_error(SS_ERR_ARGS, "ss_mesh_twist_face: bad arguments");
        return nullptr;
    }
    using namespace ss;
    try {
        if (!T->surfs[face].planar) throw Refused();
        // the same face turned again: the angle adds to the one already there, made again from the untwisted body
        if (is_twisted_end(m, *T, face)) {
            const double total = m->twist->deg + deg;
            if (std::fabs(total) < 1e-9) {
                ss_mesh *b = ss_mesh_retain(m->twist->base.get());
                if (new_face) *new_face = m->twist->baseFace;
                return b;
            }
            return twist_build(m->twist->base, m->twist->baseFace, total, live != 0, new_face);
        }
        if (std::fabs(deg) < 1e-9) {
            if (new_face) *new_face = face;
            return ss_mesh_retain(const_cast<ss_mesh *>(m));
        }
        return twist_build(held(m), face, deg, live != 0, new_face);
    } catch (const Refused &e) {
        ss::set_error(SS_ERR_INVALID, e.what());
    } catch (const std::bad_alloc &) {
        ss::set_error(SS_ERR_MEMORY, "Not enough memory for this operation. Use fewer segments or close other apps.");
    } catch (const std::exception &e) {
        ss::set_error(SS_ERR_FAILED, e.what());
    }
    return nullptr;
}

// owner 6.6h: the bend frame and the bend (sscore.h)
int ss_mesh_bend_frame(const ss_mesh *m, double out[14]) {
    using namespace ss;
    const Topo *T = m ? topo_of(m) : nullptr;
    if (!T || !out || T->P.empty()) return 0;
    const int nt = static_cast<int>(T->I.size() / 3);
    const auto extent = [&](const V3 &d) {
        double lo = INFINITY, hi = -INFINITY;
        for (size_t v = 0; v < T->P.size() / 3; ++v) {
            const double x = dot(at(T->P, static_cast<int>(v)), d);
            lo = std::min(lo, x), hi = std::max(hi, x);
        }
        return hi - lo;
    };
    // the extrusion direction: every face is either across it (a cap) or along it (a wall); the longest such
    // direction; else the box's longest axis
    V3 best{0, 0, 0};
    double bestLen = -1;
    for (const Surface &S : T->surfs) {
        if (!S.planar) continue;
        const V3 d = unit(V3{S.n[0], S.n[1], S.n[2]});
        bool prism = true;
        for (int t = 0; t < nt && prism; ++t) {
            const V3 p0 = at(T->P, T->I[3 * t]), p1 = at(T->P, T->I[3 * t + 1]), p2 = at(T->P, T->I[3 * t + 2]);
            const V3 n = cross(sub(p1, p0), sub(p2, p0));
            const double l = len(n);
            if (!(l > 0)) continue;
            const double c = std::fabs(dot(n, d)) / l;
            prism = c < 1e-6 || c > 1 - 1e-9;
        }
        if (!prism) continue;
        const double e = extent(d);
        if (e > bestLen * (1 + 1e-9)) bestLen = e, best = d[0] + d[1] + d[2] < 0 ? mul(d, -1) : d;
    }
    if (bestLen < 0)
        for (const V3 &d : {V3{1, 0, 0}, V3{0, 1, 0}, V3{0, 0, 1}}) {
            const double e = extent(d);
            if (e > bestLen) bestLen = e, best = d;
        }
    const V3 a = best;
    const V3 ref = std::fabs(a[2]) < 0.9 ? V3{0, 0, 1} : V3{0, 1, 0};
    const V3 up = unit(sub(ref, mul(a, dot(ref, a))));
    const V3 w = cross(a, up);
    double lo[3] = {INFINITY, INFINITY, INFINITY}, hi[3] = {-INFINITY, -INFINITY, -INFINITY};
    for (size_t v = 0; v < T->P.size() / 3; ++v) {
        const V3 p = at(T->P, static_cast<int>(v));
        const double c[3] = {dot(p, a), dot(p, up), dot(p, w)};
        for (int k = 0; k < 3; ++k) lo[k] = std::min(lo[k], c[k]), hi[k] = std::max(hi[k], c[k]);
    }
    // the neutral axis through the middle of the section, from the body's start
    const V3 o = add(add(mul(a, lo[0]), mul(up, (lo[1] + hi[1]) / 2)), mul(w, (lo[2] + hi[2]) / 2));
    for (int k = 0; k < 3; ++k) out[k] = o[k], out[3 + k] = a[k], out[7 + k] = up[k];
    out[6] = hi[0] - lo[0];
    // the half thickness from the neutral axis towards up, down, w (= axis x up) and -w
    out[10] = (hi[1] - lo[1]) / 2, out[11] = (hi[1] - lo[1]) / 2, out[12] = (hi[2] - lo[2]) / 2, out[13] = (hi[2] - lo[2]) / 2;
    return 1;
}

ss_mesh *ss_mesh_bend(const ss_mesh *m, const double origin[3], const double axis[3], const double toward[3], double start,
                      double radius, double deg, int live, double *applied_deg) {
    ss::set_error(SS_OK, "");
    if (applied_deg) *applied_deg = 0;
    if (!m || !origin || !axis || !toward || !std::isfinite(start) || !std::isfinite(radius) || !std::isfinite(deg) || !(radius > 0)) {
        ss::set_error(SS_ERR_ARGS, "ss_mesh_bend: bad arguments");
        return nullptr;
    }
    try {
        return ss::bend_build(m, origin, axis, toward, start, radius, deg, live != 0, applied_deg);
    } catch (const ss::Refused &) {
        ss::set_error(SS_ERR_INVALID, "Operation failed because the resulting body wouldn't be valid");
    } catch (const std::bad_alloc &) {
        ss::set_error(SS_ERR_MEMORY, "Out of memory");
    } catch (const std::exception &e) {
        ss::set_error(SS_ERR_FAILED, e.what());
    }
    return nullptr;
}

int ss_mesh_face_twist(const ss_mesh *m, int face, double out[2]) {
    const ss::Topo *T = m ? ss::topo_of(m) : nullptr;
    if (!T || !out || face < 0 || face >= static_cast<int>(T->surfs.size()) || !T->surfs[face].planar) return 0;
    using namespace ss;
    if (is_twisted_end(m, *T, face)) {
        const Topo *Tb = topo_of(m->twist->base.get());
        double smin = 0;
        const V3 c{m->twist->c[0], m->twist->c[1], m->twist->c[2]}, n{m->twist->n[0], m->twist->n[1], m->twist->n[2]};
        for (size_t v = 0; Tb && v < Tb->P.size() / 3; ++v) smin = std::min(smin, dot(sub(at(Tb->P, static_cast<int>(v)), c), n));
        out[0] = m->twist->deg, out[1] = -smin;
        return 1;
    }
    const Surface &S = T->surfs[face];
    const V3 c{S.c[0], S.c[1], S.c[2]}, n = unit(V3{S.n[0], S.n[1], S.n[2]});
    double smin = 0;
    for (size_t v = 0; v < T->P.size() / 3; ++v) smin = std::min(smin, dot(sub(at(T->P, static_cast<int>(v)), c), n));
    out[0] = 0, out[1] = -smin;
    return 1;
}

ss_mesh *ss_mesh_move_face(const ss_mesh *m, int face, const double M[16], int *new_face) {
    return ss_mesh_move_face_ex(m, face, M, 0, new_face);
}

ss_mesh *ss_mesh_move_face_ex(const ss_mesh *m, int face, const double M[16], int live, int *new_face) {
    if (new_face) *new_face = -1;
    ss::set_error(SS_OK, "");
    const ss::Topo *T = m ? ss::topo_of(m) : nullptr;
    if (!T || !M || face < 0 || face >= static_cast<int>(T->surfs.size())) {
        ss::set_error(SS_ERR_ARGS, "ss_mesh_move_face: bad arguments");
        return nullptr;
    }
    for (int i = 0; i < 16; ++i)
        if (!std::isfinite(M[i])) {
            ss::set_error(SS_ERR_ARGS, "ss_mesh_move_face: matrix not finite");
            return nullptr;
        }
    using namespace ss;
    try {
        const Surface &S = T->surfs[face];
        manifold::Manifold r;
        bool done = false;
        Bore bore;
        const bool hole = !S.planar && bore_of(*T, face, &bore);
        // owner 6.6g: the moved face becomes a run of its own; the body's runs go on (see FaceRuns)
        FaceRuns fruns;
        fruns.old = m->run.size() == T->surf.size() ? &m->run : nullptr;
        fruns.face_run = 1;
        if (fruns.old) for (int x : *fruns.old) fruns.face_run = std::max(fruns.face_run, x + 1);
        if (S.planar) {
            const V3 nn = unit(V3{S.n[0], S.n[1], S.n[2]}), cc{S.c[0], S.c[1], S.c[2]};
            const V3 lin_n = sub(xform(M, add(cc, nn)), xform(M, cc));
            // owner 6.6g: turned about its own normal: a twist (3ds Max Twist), not a bend (differs from the web build)
            if (rigid_move(M) && dot(unit(lin_n), nn) > 1 - 1e-12) {
                const V3 u = unit(cross(std::fabs(nn[2]) < 0.9 ? V3{0, 0, 1} : V3{1, 0, 0}, nn));
                const V3 u2 = sub(xform(M, add(cc, u)), xform(M, cc));
                const double ang = std::atan2(dot(cross(u, u2), nn), dot(u, u2)) * 180 / kPi;
                if (std::fabs(ang) > 1e-9) return ss_mesh_twist_face(m, face, ang, live, new_face);
            }
            // owner 6.6g: a twisted body's turned face pulled along its axis: the untwisted body is pulled and twisted
            // again by the same angle, now spread over the new length (3ds Max: the angle stays when Height changes)
            if (is_twisted_end(m, *T, face) && rigid_move(M)) {
                const V3 tn{m->twist->n[0], m->twist->n[1], m->twist->n[2]};
                const V3 d = sub(xform(M, cc), cc);
                const bool pure = len(sub(lin_n, nn)) < 1e-12 && len(cross(d, tn)) < 1e-9 * (T->diag > 0 ? T->diag : 1);
                if (pure && len(d) > 0) {
                    int bf = -1;
                    ss_mesh *nb = ss_mesh_move_face_ex(m->twist->base.get(), m->twist->baseFace, M, live, &bf);
                    if (!nb) throw Refused();
                    const std::shared_ptr<ss_mesh> hb(nb, ss_mesh_free);
                    return twist_build(hb, bf, m->twist->deg, live != 0, new_face);
                }
            }
            // owner 2026-11-16, Stretch body with a tilt (web draftMatrix): a face that is also scaled is warped (web pushPull with draft:
            // the walls lean from their base), not rebuilt from its moved plane, which would drop the scale
            if (rigid_move(M)) {
                const int pf = move_planar_face(*T, face, M, &r, &fruns);
                if (pf == 0) throw Refused();
                done = pf == 1;
            }
        }
        manifold::Manifold body;
        bool have_body = false;
        const auto get_body = [&]() -> const manifold::Manifold & {
            if (!have_body) body = to_manifold(m->mesh), have_body = true;
            return body;
        };
        std::shared_ptr<const LiftState> lifted;  // what a lifted hole's result remembers
        LiftRuns liftRuns;
        if (!done && hole) {
            // web moveCylinderFace: a lifted hole moved straight along its axis again rebuilds its rings; slid sideways or
            // turned, it is cut again; a plain hole moved along its axis is lifted (its flat rings become cones)
            const V3 c1 = xform(M, bore.c);
            const double dz = dot(sub(c1, bore.c), bore.a);
            int lr = -1;
            if (m->lift) {
                if (is_lifted_wall(*m->lift, *T, face) && rigid_move(M)) {
                    const V3 a1 = unit(sub(xform(M, add(bore.c, bore.a)), c1));
                    const double lateral = len(sub(sub(c1, bore.c), mul(bore.a, dz)));
                    const bool turned = std::fabs(dot(a1, bore.a)) < 1 - 1e-9;
                    if (!(lateral > 1e-6 * bore.r) && !turned) lr = lift_bore(m, *T, face, bore, M, &r, &lifted, &liftRuns);
                }
            } else if (std::fabs(dz) > 1e-3 * bore.r) lr = lift_bore(m, *T, face, bore, M, &r, &lifted, &liftRuns);
            if (lr == 0) throw Refused();
            if (lr == 1) done = true;
            else r = move_bore(*T, face, bore, get_body(), M), done = true;
        }
        // a flat face kept in its own plane (slid along it or turned in it): rebuilding the body from its bounding planes
        // would give the same body back (none of them moved; owner's m6.6 phone test). The face's points move instead
        // and the faces round it stretch to follow, as the web build's panel says ("the neighbouring faces stretch")
        bool same_plane = false;
        if (S.planar) {
            const V3 n{S.n[0], S.n[1], S.n[2]}, c{S.c[0], S.c[1], S.c[2]};
            const V3 c2 = xform(M, c), n2 = unit(sub(xform(M, add(c, n)), c2));
            same_plane = dot(n, n2) > 1 - 1e-12 && std::fabs(dot(n2, c2) - dot(n, c)) < 1e-9 * (T->diag > 0 ? T->diag : 1);
        }
        if (!done && !same_plane && !(S.planar && !rigid_move(M))) {  // a scaled flat face (tilt) is warped, see above
            try {
                done = transform_surface(*T, face, get_body(), M, &r);  // an outer wall, or a flat face whose walls are not straight
            } catch (const Refused &) {
                throw;
            } catch (...) {
                done = false;
            }
        }
        bool runs = false;  // this result carries runs (built by move_planar_face / deform_warp / warp_checked)
        if (!done) r = deform_warp(*T, face, M, live != 0, &fruns), runs = true;  // web deformWarp (smooth bending), else warpChecked
        else if (S.planar && !fruns.id_run.empty()) runs = true;
        runs = runs && !fruns.id_run.empty() && !lifted;
        std::vector<std::uint32_t> orig;
        auto *out = new ss_mesh{from_manifold(r, lifted || runs ? &orig : nullptr)};
        out->lift = lifted;
        if (runs) {
            out->run.resize(orig.size());
            bool any = false;
            for (size_t i = 0; i < orig.size(); ++i) {
                const auto it = fruns.id_run.find(orig[i]);
                out->run[i] = it == fruns.id_run.end() ? 0 : it->second;
                any = any || out->run[i] > 0;
            }
            if (!any) out->run.clear();
        }
        if (lifted) {  // step 6.6d: the hole wall and a blind hole's floor are faces of their own (web runs)
            out->run.resize(orig.size());
            for (size_t i = 0; i < orig.size(); ++i)
                out->run[i] = orig[i] == 0 ? 0 : orig[i] == liftRuns.wall ? 1 : orig[i] == liftRuns.floor ? 2
                            : orig[i] == liftRuns.ring[0] ? 3 : orig[i] == liftRuns.ring[1] ? 4 : 0;
        }
        if (new_face) {
            const Topo *T2 = topo_of(out);
            if (hole) {
                Bore now = bore;
                now.c = xform(M, bore.c);
                now.a = unit(sub(xform(M, add(bore.c, bore.a)), now.c));
                *new_face = find_cyl_surf(*T2, now);
            } else {
                // owner 6.6g: the moved face is found again by its run (exactly its own triangles), else by where it went
                if (runs && out->run.size() == T2->surf.size())
                    for (size_t t = 0; t < out->run.size() && *new_face < 0; ++t)
                        if (out->run[t] == fruns.face_run) *new_face = T2->surf[t];
                if (*new_face < 0) {
                    const V3 c{S.c[0], S.c[1], S.c[2]}, n{S.n[0], S.n[1], S.n[2]};
                    const V3 c2 = xform(M, c);
                    *new_face = resolve_surf(*T2, c2, unit(sub(xform(M, add(c, n)), c2)));
                }
            }
        }
        return out;
    } catch (const Refused &e) {
        ss::set_error(SS_ERR_INVALID, e.what());
    } catch (const std::bad_alloc &) {
        ss::set_error(SS_ERR_MEMORY, "Not enough memory for this operation. Use fewer segments or close other apps.");
    } catch (const std::exception &e) {
        ss::set_error(SS_ERR_FAILED, e.what());
    } catch (...) {
        ss::set_error(SS_ERR_FAILED, "unknown error");
    }
    return nullptr;
}

} // extern "C"
