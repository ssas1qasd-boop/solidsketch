// Move / Rotate one face of a body (milestone 6, step 6.6), ported from the web build v27
// (reference/solidsketch_v27.html: applyMove for a face, movePlanarFace, moveCylinderFace with fillBore / boreTool /
// cutBore, moveHole, transformSurface, warpChecked / warpIsValid / trianglesIntersect, findCylSurf, resolveSurf, clean).
// Every step works on the body's welded mesh (Topo: the same triangles as ss_mesh_render_data) and Manifold (double
// precision), as the web build does with its display mesh and Manifold.
#include "sscore.h"

#include "manifold_bridge.hpp"
#include "mesh_handle.hpp"
#include "surfaces.hpp"

#include <algorithm>
#include <array>
#include <cmath>
#include <cstdint>
#include <map>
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
            if (r != t && dot(N1[r], N1[t]) < -0.94 && (moved[a] || moved[b] || is_touched[t] || is_touched[r]) && !folded_before(r, t))
                return false;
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
int move_planar_face(const Topo &T, int surf, const double M[16], manifold::Manifold *out) {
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
    // every wall meeting the face must run straight along its normal
    const std::vector<char> keys = surface_vertices(T, surf);
    std::set<int> touching;
    for (int t = 0; t < nt; ++t) {
        if (T.surf[t] == surf) continue;
        for (int e = 0; e < 3; ++e)
            if (keys[I[3 * t + e]]) { touching.insert(T.surf[t]); break; }
    }
    if (touching.empty()) return -1;
    for (int t = 0; t < nt; ++t) {
        if (!touching.count(T.surf[t])) continue;
        const V3 a = at(P, I[3 * t]);
        const V3 m = cross(sub(at(P, I[3 * t + 1]), a), sub(at(P, I[3 * t + 2]), a));
        const double ml = len(m);
        if (ml < 1e-12 * diag * diag) continue;
        if (std::fabs(dot(m, n) / ml) > 2e-3) return -1;
    }
    if (cosT < 0.15) return 0;  // turned almost edge-on (over ~80 degrees)
    const auto tAt = [&](const V3 &p) { return dot(sub(c2, p), n2) / cosT; };
    // where the plane dips below the face it must stay short of the walls' far end (web: the outline's points, each
    // tried 1 % in from the rim; here every point of the face, the outline's among them)
    const double eps = 1e-5 * diag;
    V3 cen{0, 0, 0};
    int cnt = 0;
    for (size_t v = 0; v < keys.size(); ++v)
        if (keys[v]) cen = add(cen, at(P, static_cast<int>(v))), ++cnt;
    cen = mul(cen, 1.0 / std::max(1, cnt));
    for (size_t v = 0; v < keys.size(); ++v) {
        if (!keys[v]) continue;
        const V3 p = at(P, static_cast<int>(v));
        const double tt = tAt(p);
        if (tt < 0) {
            const V3 pin = add(p, mul(sub(cen, p), 0.01));
            const double h = ray_mesh(T, sub(pin, mul(n, eps)), mul(n, -1));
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
        if (keys[v]) q = add(p, mul(n, tAt(p)));
        else if (wall[v] && dot(sub(p, c), n) < -eps && tAt(p) < 0) q = add(p, mul(n, tAt(p)));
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
    manifold::Manifold r = clean(solid_of(P1, I));
    if (!(r.Volume() > 1e-9 * diag * diag * diag)) return 0;
    *out = r;
    return 1;
}

// ---- web warpChecked: only the face's points move, the faces round it stretch; refused if the body turns invalid ----
manifold::Manifold warp_checked(const Topo &T, int surf, const double M[16]) {
    const std::vector<char> keys = surface_vertices(T, surf);
    std::vector<double> P1 = T.P;
    for (size_t v = 0; v < keys.size(); ++v)
        if (keys[v]) {
            const V3 q = xform(M, at(T.P, static_cast<int>(v)));
            for (int k = 0; k < 3; ++k) P1[3 * v + k] = q[k];
        }
    if (!warp_is_valid(T.P, P1, T.I)) throw Refused();
    const manifold::Manifold r = solid_of(P1, T.I);
    if (!(r.Volume() > 1e-12)) throw Refused();
    return r;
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

} // namespace
} // namespace ss

extern "C" {

ss_mesh *ss_mesh_move_face(const ss_mesh *m, int face, const double M[16], int *new_face) {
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
        if (S.planar) {
            const int pf = move_planar_face(*T, face, M, &r);
            if (pf == 0) throw Refused();
            done = pf == 1;
        }
        manifold::Manifold body;
        bool have_body = false;
        const auto get_body = [&]() -> const manifold::Manifold & {
            if (!have_body) body = to_manifold(m->mesh), have_body = true;
            return body;
        };
        if (!done && hole) r = move_bore(*T, face, bore, get_body(), M), done = true;
        // a flat face kept in its own plane (slid along it or turned in it): rebuilding the body from its bounding planes
        // would give the same body back (none of them moved; owner's m6.6 phone test). The face's points move instead
        // and the faces round it stretch to follow, as the web build's panel says ("the neighbouring faces stretch")
        bool same_plane = false;
        if (S.planar) {
            const V3 n{S.n[0], S.n[1], S.n[2]}, c{S.c[0], S.c[1], S.c[2]};
            const V3 c2 = xform(M, c), n2 = unit(sub(xform(M, add(c, n)), c2));
            same_plane = dot(n, n2) > 1 - 1e-12 && std::fabs(dot(n2, c2) - dot(n, c)) < 1e-9 * (T->diag > 0 ? T->diag : 1);
        }
        if (!done && !same_plane) {
            try {
                done = transform_surface(*T, face, get_body(), M, &r);  // an outer wall, or a flat face whose walls are not straight
            } catch (const Refused &) {
                throw;
            } catch (...) {
                done = false;
            }
        }
        if (!done) r = warp_checked(*T, face, M);
        auto *out = new ss_mesh{from_manifold(r)};
        if (new_face) {
            const Topo *T2 = topo_of(out);
            if (hole) {
                Bore now = bore;
                now.c = xform(M, bore.c);
                now.a = unit(sub(xform(M, add(bore.c, bore.a)), now.c));
                *new_face = find_cyl_surf(*T2, now);
            } else {
                const V3 c{S.c[0], S.c[1], S.c[2]}, n{S.n[0], S.n[1], S.n[2]};
                const V3 c2 = xform(M, c);
                *new_face = resolve_surf(*T2, c2, unit(sub(xform(M, add(c, n)), c2)));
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
