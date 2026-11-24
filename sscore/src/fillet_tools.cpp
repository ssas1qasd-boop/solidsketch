// Step 8.2a: Fillet and Chamfer, a port of the web build v27's algorithm (reference/solidsketch_v27.html: filletTools, solveSection,
// sliceSurface, filletEdges; the owner's decision of 2026-11-16: the web's behaviour, on Manifold, no OpenCASCADE).
// The faces next to an edge are sliced with planes across it; in each slice a circle (or a conic, or a chamfer line) is rolled between the two
// real profile curves; the section rings are lofted into a thin solid along the edge, which is cut from the body (convex edge) or added to it
// (concave edge). Names follow the web code so the two can be compared line by line.
#include "sscore.h"

#include <algorithm>
#include <array>
#include <cmath>
#include <cstdio>
#include <cstdint>
#include <cstring>
#include <limits>
#include <map>
#include <memory>
#include <stdexcept>
#include <string>
#include <unordered_map>
#include <vector>

namespace {

using V2 = std::array<double, 2>;
using V3 = std::array<double, 3>;
using Poly2 = std::vector<V2>;
const double kPi = 3.14159265358979323846;

V2 sub(const V2 &a, const V2 &b) { return {a[0] - b[0], a[1] - b[1]}; }
V2 add(const V2 &a, const V2 &b) { return {a[0] + b[0], a[1] + b[1]}; }
V2 mul(const V2 &a, double f) { return {a[0] * f, a[1] * f}; }
double dot(const V2 &a, const V2 &b) { return a[0] * b[0] + a[1] * b[1]; }
double crs(const V2 &a, const V2 &b) { return a[0] * b[1] - a[1] * b[0]; }
double len(const V2 &a) { return std::hypot(a[0], a[1]); }
V2 nrm(const V2 &a) { double l = len(a); if (l == 0) l = 1; return {a[0] / l, a[1] / l}; }

V3 sub3(const V3 &a, const V3 &b) { return {a[0] - b[0], a[1] - b[1], a[2] - b[2]}; }
V3 add3(const V3 &a, const V3 &b) { return {a[0] + b[0], a[1] + b[1], a[2] + b[2]}; }
V3 mul3(const V3 &a, double f) { return {a[0] * f, a[1] * f, a[2] * f}; }
double dot3(const V3 &a, const V3 &b) { return a[0] * b[0] + a[1] * b[1] + a[2] * b[2]; }
V3 cross3(const V3 &a, const V3 &b) { return {a[1] * b[2] - a[2] * b[1], a[2] * b[0] - a[0] * b[2], a[0] * b[1] - a[1] * b[0]}; }
double len3(const V3 &a) { return std::sqrt(dot3(a, a)); }
V3 nrm3(const V3 &a) { double l = len3(a); if (l == 0) l = 1; return {a[0] / l, a[1] / l, a[2] / l}; }
double dist3(const V3 &a, const V3 &b) { return len3(sub3(a, b)); }

struct Fail : std::runtime_error { using std::runtime_error::runtime_error; };
// M8 gap 4: Cancel. The token of the running call (this thread), polled per section and between the booleans.
thread_local const ss_cancel *g_cancel = nullptr;
void pollCancel() { if (ss_cancel_requested(g_cancel)) throw Fail("Cancelled"); }

// ---- the welded mesh (W in the web code): positions, triangles, the surface (face) of every triangle, edge -> triangles
struct Weld {
    std::vector<double> P;
    std::vector<int> tv, surf;
    std::vector<char> flat;  // per surface: planar
    int nt = 0;
    std::unordered_map<uint64_t, std::vector<int>> edgeTris;
    static uint64_t ek(int a, int b) { if (a > b) std::swap(a, b); return (static_cast<uint64_t>(a) << 32) | static_cast<uint32_t>(b); }
    V3 V(int c) const { return {P[3 * c], P[3 * c + 1], P[3 * c + 2]}; }
    V3 triN(int t) const { V3 a = V(tv[3 * t]), b = V(tv[3 * t + 1]), c = V(tv[3 * t + 2]); return nrm3(cross3(sub3(b, a), sub3(c, a))); }
    const std::vector<int> *tris(int a, int b) const { auto it = edgeTris.find(ek(a, b)); return it == edgeTris.end() ? nullptr : &it->second; }
};

struct Chain {
    int sA = 0, sB = 0;
    bool closed = false, convex = false;
    double length = 0;
    std::vector<V3> pts;
    std::vector<int> ids;  // vertex ids of the points (same count as pts)
};

struct Opts {
    bool chamfer = false;
    double r = 0, r2 = 0, angle = 0, rho = 0;
    bool live = false;
};

// ---- slice of a surface by the plane (p, t), walked from p away from the edge (web sliceSurface)
bool sliceSurface(const Weld &W, int sid, const V3 &p, const V3 &t, double reach, double diag, std::vector<V3> &out) {
    const double tol = 1e-9 * diag;
    std::unordered_map<std::string, V3> pts;
    std::unordered_map<std::string, std::vector<std::string>> adj;
    auto add2 = [&](const std::string &ka, const V3 &pa, const std::string &kb, const V3 &pb) {
        pts[ka] = pa; pts[kb] = pb; adj[ka].push_back(kb); adj[kb].push_back(ka);
    };
    auto d = [&](int c) { return (W.P[3 * c] - p[0]) * t[0] + (W.P[3 * c + 1] - p[1]) * t[1] + (W.P[3 * c + 2] - p[2]) * t[2]; };
    const double R2 = reach * reach * 4;
    for (int tr = 0; tr < W.nt; ++tr) {
        if (W.surf[tr] != sid) continue;
        const int v[3] = {W.tv[3 * tr], W.tv[3 * tr + 1], W.tv[3 * tr + 2]};
        if (v[0] == v[1] || v[1] == v[2] || v[0] == v[2]) continue;
        double bx, by, bz;
        {
            auto gap = [&](double q, int i) {
                const double lo = std::min({W.P[3 * v[0] + i], W.P[3 * v[1] + i], W.P[3 * v[2] + i]});
                const double hi = std::max({W.P[3 * v[0] + i], W.P[3 * v[1] + i], W.P[3 * v[2] + i]});
                return q < lo ? lo - q : (q > hi ? q - hi : 0.0);
            };
            bx = gap(p[0], 0); by = gap(p[1], 1); bz = gap(p[2], 2);
        }
        if (bx * bx + by * by + bz * bz >= R2) continue;
        double dv[3];
        for (int e = 0; e < 3; ++e) { const double x = d(v[e]); dv[e] = std::fabs(x) < tol ? 0 : x; }
        std::vector<std::pair<std::string, V3>> hit;
        for (int e = 0; e < 3; ++e) if (dv[e] == 0) hit.push_back({"v" + std::to_string(v[e]), W.V(v[e])});
        for (int e = 0; e < 3; ++e) {
            const int a = v[e], b = v[(e + 1) % 3];
            const double da = dv[e], db = dv[(e + 1) % 3];
            if (da * db < 0) {
                const double f = da / (da - db);
                const V3 A = W.V(a), B = W.V(b);
                hit.push_back({"e" + std::to_string(std::min(a, b)) + "_" + std::to_string(std::max(a, b)), {A[0] + (B[0] - A[0]) * f, A[1] + (B[1] - A[1]) * f, A[2] + (B[2] - A[2]) * f}});
            }
        }
        if (hit.size() == 2) add2(hit[0].first, hit[0].second, hit[1].first, hit[1].second);
    }
    std::string start;
    double best = std::numeric_limits<double>::infinity();
    for (auto &kv : pts) { const double dd = dist3(kv.second, p); if (dd < best) { best = dd; start = kv.first; } }
    if (start.empty() || best > 1e-6 * diag) return false;
    out.clear();
    out.push_back(p);
    std::unordered_map<std::string, bool> seen;
    seen[start] = true;
    std::string cur = start;
    V3 prevDir{0, 0, 0};
    bool havePrev = false;
    double total = 0;
    while (total < reach && out.size() < 600) {
        std::vector<std::string> cand;
        for (auto &k : adj[cur]) if (!seen.count(k)) cand.push_back(k);
        if (cand.empty()) break;
        const V3 c0 = pts[cur];
        std::string pick = cand[0];
        if (cand.size() > 1 && havePrev) {
            double bd = -std::numeric_limits<double>::infinity();
            for (auto &k : cand) {
                const V3 dd = nrm3(sub3(pts[k], c0));
                const double s = dot3(dd, prevDir);
                if (s > bd) { bd = s; pick = k; }
            }
        }
        const V3 q = pts[pick];
        const double seg = dist3(q, c0);
        seen[pick] = true;
        cur = pick;
        if (seg < 1e-12 * diag) continue;
        prevDir = nrm3(sub3(q, c0));
        havePrev = true;
        total += seg;
        out.push_back(q);
    }
    return out.size() >= 2;
}

// ---- 2D helpers for a section
struct Along { V2 pt, tn; bool ext; };
Along along(const Poly2 &C, double s) {
    double acc = 0;
    for (size_t i = 1; i < C.size(); ++i) {
        const V2 d = sub(C[i], C[i - 1]);
        const double l = len(d);
        if (acc + l >= s || i == C.size() - 1) {
            const V2 tn = nrm(d);
            const double f = s - acc;
            return {add(C[i - 1], mul(tn, f)), tn, f > l + 1e-12};
        }
        acc += l;
    }
    return {C[0], {1, 0}, true};
}
double polyLen(const Poly2 &C) { double l = 0; for (size_t i = 1; i < C.size(); ++i) l += len(sub(C[i], C[i - 1])); return l; }
struct Foot { V2 pt; double s, dist; };
Foot footOn(const Poly2 &C, const V2 &q) {
    double best = std::numeric_limits<double>::infinity();
    V2 bp = C[0];
    double bs = 0, acc = 0;
    for (size_t i = 1; i < C.size(); ++i) {
        const V2 a = C[i - 1], d = sub(C[i], a);
        const double l2 = dot(d, d);
        const double f = l2 > 0 ? std::max(0.0, std::min(1.0, dot(sub(q, a), d) / l2)) : 0;
        const V2 pt = add(a, mul(d, f));
        const double dd = len(sub(q, pt));
        if (dd < best) { best = dd; bp = pt; bs = acc + f * std::sqrt(l2); }
        acc += std::sqrt(l2);
    }
    return {bp, bs, best};
}
Poly2 resample(const Poly2 &C, double s, int m) { Poly2 out; for (int i = 0; i <= m; ++i) out.push_back(along(C, s * i / m).pt); return out; }

struct SecOpts { Opts o; int segs = 0; bool hasFixed = false; double fixedS[2] = {0, 0}; };
struct Sol {
    Poly2 profile;
    double sA = 0, sB = 0, lenA = 0, lenB = 0, side = 1, opening = 0;
    V2 tA{}, tB{}, center{};
    bool hasCenter = false, blended = false;
};

bool solveSection(const Poly2 &CA0, const Poly2 &CB0, const SecOpts &so, Sol &out) {
    const Opts &o = so.o;
    const V2 dA = nrm(sub(CA0[1], CA0[0])), dB = nrm(sub(CB0[1], CB0[0]));
    double side = crs(dA, dB) > 0 ? 1 : (crs(dA, dB) < 0 ? -1 : 1);
    const double opening = std::acos(std::max(-1.0, std::min(1.0, dot(dA, dB))));
    if (opening < 1e-3 || opening > kPi - 1e-3) return false;
    const double lenA = polyLen(CA0), lenB = polyLen(CB0);
    auto ext = [&](const Poly2 &C, double far) { Poly2 r = C; const size_t n = C.size(); const V2 tn = nrm(sub(C[n - 1], C[n - 2])); r.push_back(add(C[n - 1], mul(tn, far))); return r; };
    const double far = 50 * (o.r + o.r2) + 1;
    const Poly2 CA = ext(CA0, far), CB = ext(CB0, far);
    V2 tA{}, tB{}, center{};
    double sA = 0, sB = 0;
    bool hasCenter = false;
    Poly2 profile;
    if (o.chamfer) {
        sA = o.r;
        tA = along(CA, sA).pt;
        if (o.angle != 0) {
            const V2 tanA = along(CA, sA).tn;
            const double a = o.angle * kPi / 180;
            const V2 back = mul(tanA, -1);
            const V2 nIn = side > 0 ? V2{-tanA[1], tanA[0]} : V2{tanA[1], -tanA[0]};
            const V2 dir = add(mul(back, std::cos(a)), mul(nIn, std::sin(a)));
            bool found = false;
            V2 hit{};
            for (size_t i = 1; i < CB.size() && !found; ++i) {
                const V2 p0 = CB[i - 1], d = sub(CB[i], p0);
                const double den = crs(dir, d);
                if (std::fabs(den) < 1e-15) continue;
                const V2 w = sub(p0, tA);
                const double u = crs(w, d) / den, s = crs(w, dir) / den;
                if (u > 0 && s >= 0 && s <= 1) { hit = add(tA, mul(dir, u)); found = true; }
            }
            if (!found) return false;
            tB = hit;
            sB = footOn(CB, tB).s;
        } else {
            sB = o.r2 != 0 ? o.r2 : o.r;
            tB = along(CB, sB).pt;
        }
        const int n = so.segs ? so.segs : 2;
        for (int i = 0; i <= n; ++i) profile.push_back(add(tA, mul(sub(tB, tA), static_cast<double>(i) / n)));
    } else {
        auto off = [&](const Poly2 &C, double s) {
            std::vector<std::array<V2, 2>> segs;
            for (size_t i = 1; i < C.size(); ++i) {
                const V2 d = nrm(sub(C[i], C[i - 1]));
                const V2 nn = s > 0 ? V2{-d[1], d[0]} : V2{d[1], -d[0]};
                segs.push_back({add(C[i - 1], mul(nn, o.r)), add(C[i], mul(nn, o.r))});
            }
            return segs;
        };
        const auto OA = off(CA, side), OB = off(CB, -side);
        double best = std::numeric_limits<double>::infinity();
        for (size_t i = 0; i < OA.size(); ++i)
            for (size_t j = 0; j < OB.size(); ++j) {
                const V2 a0 = OA[i][0], a1 = OA[i][1], b0 = OB[j][0], b1 = OB[j][1];
                const V2 da = sub(a1, a0), db = sub(b1, b0);
                const double den = crs(da, db);
                if (std::fabs(den) < 1e-15) continue;
                const V2 w = sub(b0, a0);
                const double u = crs(w, db) / den, s = crs(w, da) / den;
                const double pad = 1e-9;
                if (u < -pad || u > 1 + pad || s < -pad || s > 1 + pad) continue;
                const V2 c = add(a0, mul(da, u));
                const double score = len(c);
                if (score < best) { best = score; center = c; hasCenter = true; }
            }
        if (!hasCenter) return false;
        Foot fa = footOn(CA, center), fb = footOn(CB, center);
        tA = fa.pt; sA = fa.s; tB = fb.pt; sB = fb.s;
        if (so.hasFixed) { sA = so.fixedS[0]; sB = so.fixedS[1]; tA = along(CA, sA).pt; tB = along(CB, sB).pt; }
        const int n = so.segs ? so.segs : 16;
        if (o.rho != 0) {
            const V2 ta = along(CA, sA).tn, tb = along(CB, sB).tn;
            const double den = crs(ta, tb);
            V2 P1{0, 0};
            if (std::fabs(den) > 1e-12) { const V2 w0 = sub(tB, tA); const double u = crs(w0, tb) / den; P1 = add(tA, mul(ta, u)); }
            const double w = o.rho / (1 - o.rho);
            for (int i = 0; i <= n; ++i) {
                const double u = static_cast<double>(i) / n, b0 = (1 - u) * (1 - u), b1 = 2 * u * (1 - u) * w, b2 = u * u, s = b0 + b1 + b2;
                profile.push_back({(b0 * tA[0] + b1 * P1[0] + b2 * tB[0]) / s, (b0 * tA[1] + b1 * P1[1] + b2 * tB[1]) / s});
            }
        } else if (so.hasFixed) {
            const V2 ta = along(CA, sA).tn, tb = along(CB, sB).tn;
            const double den = crs(ta, tb);
            V2 P1 = mul(add(tA, tB), 0.5);
            if (std::fabs(den) > 1e-12) { const V2 w0 = sub(tB, tA); const double u = crs(w0, tb) / den; P1 = add(tA, mul(ta, u)); }
            const V2 d0 = nrm(sub(tA, P1)), d1 = nrm(sub(tB, P1));
            const double sweep = kPi - std::acos(std::max(-1.0, std::min(1.0, dot(d0, d1))));
            const double w = std::max(0.05, std::cos(sweep / 2));
            for (int i = 0; i <= n; ++i) {
                const double u = static_cast<double>(i) / n, b0 = (1 - u) * (1 - u), b1 = 2 * u * (1 - u) * w, b2 = u * u, sm = b0 + b1 + b2;
                profile.push_back({(b0 * tA[0] + b1 * P1[0] + b2 * tB[0]) / sm, (b0 * tA[1] + b1 * P1[1] + b2 * tB[1]) / sm});
            }
        } else {
            const double a0 = std::atan2(tA[1] - center[1], tA[0] - center[0]);
            const double a1 = std::atan2(tB[1] - center[1], tB[0] - center[0]);
            double da = a1 - a0;
            while (da > kPi) da -= 2 * kPi;
            while (da < -kPi) da += 2 * kPi;
            for (int i = 0; i <= n; ++i) { const double a = a0 + da * i / n; profile.push_back({center[0] + o.r * std::cos(a), center[1] + o.r * std::sin(a)}); }
        }
    }
    out.profile = profile; out.sA = sA; out.sB = sB; out.tA = tA; out.tB = tB; out.lenA = lenA; out.lenB = lenB; out.side = side;
    out.opening = opening; out.center = center; out.hasCenter = hasCenter;
    out.blended = sA <= lenA + 1e-9 && sB <= lenB + 1e-9;
    return true;
}

// ---- ear clipping of a 2D polygon (web earClip)
std::vector<std::array<int, 3>> earClip(const Poly2 &poly) {
    const int n = static_cast<int>(poly.size());
    std::vector<int> idx(n);
    for (int i = 0; i < n; ++i) idx[i] = i;
    std::vector<std::array<int, 3>> tris;
    double area = 0;
    for (int i = 0; i < n; ++i) { const V2 &p = poly[i], &q = poly[(i + 1) % n]; area += p[0] * q[1] - q[0] * p[1]; }
    if (area < 0) std::reverse(idx.begin(), idx.end());
    auto inside = [&](const V2 &p, const V2 &a, const V2 &b, const V2 &c) {
        const double s1 = crs(sub(b, a), sub(p, a)), s2 = crs(sub(c, b), sub(p, b)), s3 = crs(sub(a, c), sub(p, c));
        return s1 > 1e-14 && s2 > 1e-14 && s3 > 1e-14;
    };
    int guard = 0;
    while (idx.size() > 3 && guard++ < 10000) {
        bool clipped = false;
        for (size_t i = 0; i < idx.size(); ++i) {
            const int ia = idx[(i + idx.size() - 1) % idx.size()], ib = idx[i], ic = idx[(i + 1) % idx.size()];
            const V2 &a = poly[ia], &b = poly[ib], &c = poly[ic];
            if (crs(sub(b, a), sub(c, b)) <= 1e-14) continue;
            bool ok = true;
            for (int j : idx) if (j != ia && j != ib && j != ic && inside(poly[j], a, b, c)) { ok = false; break; }
            if (!ok) continue;
            tris.push_back({ia, ib, ic});
            idx.erase(idx.begin() + i);
            clipped = true;
            break;
        }
        if (!clipped) {
            const int ia = idx[0];
            for (size_t i = 1; i + 1 < idx.size(); ++i) tris.push_back({ia, idx[i], idx[i + 1]});
            idx.clear();
            break;
        }
    }
    if (idx.size() == 3) tris.push_back({idx[0], idx[1], idx[2]});
    return tris;
}

bool pointInside(const Weld &W, const V3 &q) {
    const V3 dir = nrm3({0.5773, 0.5774, 0.5775});
    int hits = 0;
    for (int t = 0; t < W.nt; ++t) {
        const V3 a = W.V(W.tv[3 * t]), b = W.V(W.tv[3 * t + 1]), c = W.V(W.tv[3 * t + 2]);
        const V3 e1 = sub3(b, a), e2 = sub3(c, a);
        const V3 h = cross3(dir, e2);
        const double det = dot3(e1, h);
        if (std::fabs(det) < 1e-14) continue;
        const V3 s = sub3(q, a);
        const double u = dot3(s, h) / det;
        if (u < 0 || u > 1) continue;
        const V3 qq = cross3(s, e1);
        const double v = dot3(dir, qq) / det;
        if (v < 0 || u + v > 1) continue;
        if (dot3(e2, qq) / det > 1e-12) ++hits;
    }
    return hits % 2 == 1;
}

V3 closestOnTri(const V3 &q, const V3 &a, const V3 &b, const V3 &c) {
    const V3 ab = sub3(b, a), ac = sub3(c, a), ap = sub3(q, a);
    auto at = [&](double s, double t) { return V3{a[0] + ab[0] * s + ac[0] * t, a[1] + ab[1] * s + ac[1] * t, a[2] + ab[2] * s + ac[2] * t}; };
    const double d1 = dot3(ab, ap), d2 = dot3(ac, ap);
    if (d1 <= 0 && d2 <= 0) return a;
    const V3 bp = sub3(q, b);
    const double d3 = dot3(ab, bp), d4 = dot3(ac, bp);
    if (d3 >= 0 && d4 <= d3) return b;
    const double vc = d1 * d4 - d3 * d2;
    if (vc <= 0 && d1 >= 0 && d3 <= 0) return at(d1 / (d1 - d3), 0);
    const V3 cp = sub3(q, c);
    const double d5 = dot3(ab, cp), d6 = dot3(ac, cp);
    if (d6 >= 0 && d5 <= d6) return c;
    const double vb = d5 * d2 - d1 * d6;
    if (vb <= 0 && d2 >= 0 && d6 <= 0) return at(0, d2 / (d2 - d6));
    const double va = d3 * d6 - d5 * d4;
    if (va <= 0 && d4 - d3 >= 0 && d5 - d6 >= 0) {
        const double w = (d4 - d3) / ((d4 - d3) + (d5 - d6));
        return {b[0] + (c[0] - b[0]) * w, b[1] + (c[1] - b[1]) * w, b[2] + (c[2] - b[2]) * w};
    }
    const double den = 1 / (va + vb + vc);
    return at(vb * den, vc * den);
}
double distToSurface(const Weld &W, int sid, const V3 &q, double near) {
    double best = std::numeric_limits<double>::infinity();
    const double n2 = near * near;
    for (int t = 0; t < W.nt; ++t) {
        if (W.surf[t] != sid) continue;
        const V3 a = W.V(W.tv[3 * t]), b = W.V(W.tv[3 * t + 1]), c = W.V(W.tv[3 * t + 2]);
        const double mx = (a[0] + b[0] + c[0]) / 3 - q[0], my = (a[1] + b[1] + c[1]) / 3 - q[1], mz = (a[2] + b[2] + c[2]) / 3 - q[2];
        if (mx * mx + my * my + mz * mz > n2) continue;
        const double dd = dist3(closestOnTri(q, a, b, c), q);
        if (dd < best) best = dd;
    }
    return best;
}

struct Section { V3 p, t, e1, e2; Poly2 CA, CB; Sol sol; bool has = false; bool hasFix = false; double fixS[2] = {0, 0}; };

struct Tool { std::vector<double> pos; std::vector<int> idx; bool convex = true; };

// the web filletTools for one chain; throws Fail with the web's messages
void toolForChain(const Weld &W, const Chain &ch, const Opts &opts, double diag, Tool &tool, bool &warn) {
    const double eps = 2e-4 * diag;
    Opts o = opts;
    o.r = std::max(1e-6, o.r);
    o.rho = o.rho != 0 ? std::max(0.02, std::min(0.98, o.rho)) : 0;
    const double stepDeg = opts.live ? 8 : 4;
    const bool flat = W.flat[ch.sA] && W.flat[ch.sB];
    const std::vector<V3> &base = ch.pts;
    const int n0 = static_cast<int>(base.size());
    const int segCount = ch.closed ? n0 : n0 - 1;
    double maxStep = flat ? std::numeric_limits<double>::infinity() : std::max(ch.length / 64, o.r * 0.75) / (opts.live ? 1 : 2);
    const double mid = flat ? 0 : 0.02;
    struct Smp { V3 p; bool lean; };
    // owner 2026-11-16 (test.ss): along a curved, faceted face the line between two sections' tangent points leaves the face by a gap
    // and the tool is pushed off by 3x that gap. Sections are made denser (up to 3 halvings, at Apply) while that makes the gap clearly
    // smaller (a twisted wall); where it does not (a faceted cylinder: denser sections only see the facets), the best spacing is kept.
    double prevGap = std::numeric_limits<double>::infinity();
    bool lastPass = false;
    for (int pass = 0;; ++pass) {
    std::vector<Smp> samples;
    if (!ch.closed && mid != 0) samples.push_back({base[0], false});
    for (int i = 0; i < segCount; ++i) {
        const V3 &a = base[i], &b = base[(i + 1) % n0];
        const double l = dist3(a, b);
        const int k = std::max(1, std::min(32, static_cast<int>(std::ceil(l / maxStep))));
        for (int j = 0; j < k; ++j) {
            const double f = (j + mid) / k;
            samples.push_back({{a[0] + (b[0] - a[0]) * f, a[1] + (b[1] - a[1]) * f, a[2] + (b[2] - a[2]) * f}, !ch.closed && mid != 0 && i == 0 && j == 0});
        }
    }
    if (!ch.closed && mid != 0) {
        const V3 &a = base[n0 - 2], &b = base[n0 - 1];
        const double f = 1 - mid;
        samples.push_back({{a[0] + (b[0] - a[0]) * f, a[1] + (b[1] - a[1]) * f, a[2] + (b[2] - a[2]) * f}, true});
    }
    if (!ch.closed) samples.push_back({base[n0 - 1], false});
    auto tanAt = [&](size_t k) {
        const size_t m = samples.size();
        const V3 &p = samples[k].p;
        const V3 &prev = ch.closed ? samples[(k + m - 1) % m].p : samples[k == 0 ? 0 : k - 1].p;
        const V3 &next = ch.closed ? samples[(k + 1) % m].p : samples[std::min(m - 1, k + 1)].p;
        const V3 d1 = nrm3(sub3(p, prev)), d2 = nrm3(sub3(next, p));
        if (&prev == &p || (!ch.closed && k == 0)) return d2;
        if (&next == &p || (!ch.closed && k == m - 1)) return d1;
        return nrm3(add3(d1, d2));
    };
    const double leanTan = o.angle != 0 ? std::tan(std::min(80.0, o.angle) * kPi / 180) : 0;
    const double reach = 6 * (o.r + o.r2) + (o.angle != 0 ? 6 * o.r * leanTan : 0);
    std::vector<double> at{0};
    for (size_t k = 1; k < samples.size(); ++k) at.push_back(at[k - 1] + dist3(samples[k].p, samples[k - 1].p));
    const double zone = 2.5 * (o.r + o.r2) + (o.angle != 0 ? 2 * o.r * leanTan : 0);
    auto nearEnd = [&](size_t k) { return !ch.closed && std::min(at[k], ch.length - at[k]) < zone; };
    std::vector<Section> secs;
    std::vector<size_t> weak;
    for (size_t k = 0; k < samples.size(); ++k) {
        pollCancel();
        const V3 p = samples[k].p;
        const V3 t = tanAt(k);
        std::vector<V3> A3, B3;
        const bool okA = sliceSurface(W, ch.sA, p, t, reach, diag, A3);
        const bool okB = sliceSurface(W, ch.sB, p, t, reach, diag, B3);
        Section sec;
        double lim = std::numeric_limits<double>::infinity();
        bool blended = false;
        if (okA && okB) {
            const V3 e1 = nrm3(sub3(A3[1], p));
            const V3 e2 = cross3(t, e1);
            auto to2 = [&](const V3 &q) { const V3 d = sub3(q, p); return V2{dot3(d, e1), dot3(d, e2)}; };
            Poly2 CA, CB;
            for (auto &q : A3) CA.push_back(to2(q));
            for (auto &q : B3) CB.push_back(to2(q));
            SecOpts so; so.o = o; so.segs = 1;
            Sol sol;
            if (solveSection(CA, CB, so, sol)) {
                sec.p = p; sec.t = t; sec.e1 = e1; sec.e2 = e2; sec.CA = CA; sec.CB = CB; sec.sol = sol; sec.has = true;
                lim = std::max(sol.sA / (sol.lenA != 0 ? sol.lenA : 1e-12), sol.sB / (sol.lenB != 0 ? sol.lenB : 1e-12));
                blended = sol.blended;
            }
        }
        if (sec.has && !blended && !ch.closed) {
            const V3 &e0 = base[0], &e1b = base[n0 - 1];
            const double reachEnd = std::min(2.5 * (o.r + o.r2), 0.25 * ch.length);
            auto exitNearEnd = [&](const std::vector<V3> &C3) { const V3 &q = C3.back(); return std::min(dist3(q, e0), dist3(q, e1b)) < reachEnd; };
            const bool shortA = sec.sol.sA > sec.sol.lenA + 1e-9, shortB = sec.sol.sB > sec.sol.lenB + 1e-9;
            if ((!shortA || exitNearEnd(A3)) && (!shortB || exitNearEnd(B3))) { secs.push_back(sec); continue; }
        }
        if (nearEnd(k) && (!sec.has || !blended)) { secs.push_back(sec); weak.push_back(k); continue; }
        if (!sec.has) throw Fail(okA && okB ? "Operation failed because the resulting body wouldn't be valid" : "Could not follow the faces along this edge");
        if (lim > 1.5) throw Fail("That size is too big for the faces next to this edge");
        if (!blended) warn = true;
        secs.push_back(sec);
    }
    if (!weak.empty()) {
        std::vector<size_t> good;
        for (size_t k = 0; k < secs.size(); ++k) if (secs[k].has && std::find(weak.begin(), weak.end(), k) == weak.end()) good.push_back(k);
        if (good.empty()) throw Fail("That size is too big for the faces next to this edge");
        for (size_t k : weak) {
            size_t j = good[0];
            for (size_t g : good) if (std::fabs(at[g] - at[k]) < std::fabs(at[j] - at[k])) j = g;
            Section s0 = secs[j];
            s0.p = samples[k].p;
            secs[k] = s0;
        }
    }
    {   // the sections just inside each end only lend themselves to the end
        std::vector<char> keep(samples.size());
        bool dropSome = false;
        for (size_t k = 0; k < samples.size(); ++k) { keep[k] = !samples[k].lean || secs.size() <= 3; if (!keep[k]) dropSome = true; }
        if (dropSome) {
            std::vector<int> remap;
            int j = 0;
            for (size_t k = 0; k < secs.size(); ++k) { remap.push_back(keep[k] ? j : -1); if (keep[k]) ++j; }
            std::vector<size_t> nw;
            for (size_t k : weak) if (remap[k] >= 0) nw.push_back(static_cast<size_t>(remap[k]));
            std::vector<Section> s2; std::vector<double> at2; std::vector<Smp> smp2;
            for (size_t k = 0; k < secs.size(); ++k) if (keep[k]) { s2.push_back(secs[k]); at2.push_back(at[k]); smp2.push_back(samples[k]); }
            secs = s2; at = at2; samples = smp2; weak = nw;
        }
    }
    double turn = 0;
    for (auto &s : secs) turn = std::max(turn, kPi - s.sol.opening);
    const int nProf = o.chamfer ? 2 : std::max(4, std::min(48, static_cast<int>(std::ceil(turn * 180 / kPi / stepDeg))));
    const int mSide = flat ? 1 : 8;
    std::vector<double> clearAt(secs.size(), 0.0);
    if (!flat && !o.chamfer) {
        auto t3 = [&](const Section &s, const V2 &q) { return V3{s.p[0] + q[0] * s.e1[0] + q[1] * s.e2[0], s.p[1] + q[0] * s.e1[1] + q[1] * s.e2[1], s.p[2] + q[0] * s.e1[2] + q[1] * s.e2[2]}; };
        const int pairs = ch.closed ? static_cast<int>(secs.size()) : static_cast<int>(secs.size()) - 1;
        const double near = 4 * (o.r + o.r2) + ch.length / std::max(1, pairs);
        std::vector<char> isWeak(secs.size(), 0);
        for (size_t k : weak) isWeak[k] = 1;
        std::vector<double> gap(std::max(0, pairs), -1.0);
        for (int k = 0; k < pairs; ++k) {
            const size_t k1 = (k + 1) % secs.size();
            if (isWeak[k] || isWeak[k1]) continue;
            const Section &s0 = secs[k], &s1 = secs[k1];
            double g = 0;
            for (int w = 0; w < 2; ++w) {
                const int sid = w == 0 ? ch.sA : ch.sB;
                const V3 a = t3(s0, w == 0 ? s0.sol.tA : s0.sol.tB), b = t3(s1, w == 0 ? s1.sol.tA : s1.sol.tB);
                for (double f : {0.25, 0.5, 0.75, 0.97}) {
                    const V3 m = {a[0] + (b[0] - a[0]) * f, a[1] + (b[1] - a[1]) * f, a[2] + (b[2] - a[2]) * f};
                    const double d = distToSurface(W, sid, m, near);
                    if (std::isfinite(d)) g = std::max(g, d);
                }
            }
            gap[k] = g;
        }
        const double cap = 0.05 * o.r, floorv = 3e-6 * diag;
        for (size_t k = 0; k < secs.size(); ++k) {
            const int prev = ch.closed ? static_cast<int>((k + pairs - 1) % std::max(1, pairs)) : static_cast<int>(k) - 1;
            double g = std::max(prev >= 0 ? gap[prev] : -1.0, static_cast<int>(k) < pairs ? gap[k] : -1.0);
            clearAt[k] = g;
        }
        for (size_t k = 0; k < secs.size(); ++k)
            if (clearAt[k] < 0) {
                int best = -1;
                double bd = std::numeric_limits<double>::infinity();
                for (size_t j = 0; j < secs.size(); ++j)
                    if (clearAt[j] >= 0 && !isWeak[j] && std::fabs(static_cast<double>(j) - static_cast<double>(k)) < bd) { bd = std::fabs(static_cast<double>(j) - static_cast<double>(k)); best = static_cast<int>(j); }
                clearAt[k] = best >= 0 ? clearAt[best] : 0;
            }
        const double factor = 3;
        const double gmax = *std::max_element(clearAt.begin(), clearAt.end());
        if (!lastPass && std::isfinite(maxStep)) {
            if (pass > 0 && gmax > 0.7 * prevGap) { maxStep *= 2; lastPass = true; continue; }   // denser did not help: back to the last spacing
            if (gmax > 0.002 * o.r && pass < (opts.live ? 0 : 3) && samples.size() * 2 < 1200) { prevGap = gmax; maxStep /= 2; continue; }
        }
        std::fill(clearAt.begin(), clearAt.end(), gmax);
        for (size_t k = 0; k < secs.size(); ++k) clearAt[k] = std::min(factor * clearAt[k] + floorv, cap);
    }
    if (!flat && !o.chamfer && secs.size() > 4) {   // smooth the tangent points along the edge (Gaussian, as wide as the fillet)
        std::vector<char> isWeak(secs.size(), 0);
        for (size_t k : weak) isWeak[k] = 1;
        const size_t n2 = secs.size();
        std::vector<double> pos{0};
        for (size_t k = 1; k < n2; ++k) pos.push_back(pos[k - 1] + dist3(secs[k].p, secs[k - 1].p));
        const double total = ch.closed ? pos[n2 - 1] + dist3(secs[0].p, secs[n2 - 1].p) : pos[n2 - 1];
        const double sig = 0.8 * (o.r + o.r2);
        std::vector<double> SA, SB;
        for (size_t k = 0; k < n2; ++k) {
            if (isWeak[k]) { SA.push_back(secs[k].sol.sA); SB.push_back(secs[k].sol.sB); continue; }
            double wa = 0, sa = 0, sb = 0;
            const double reachK = ch.closed ? std::numeric_limits<double>::infinity() : std::min(pos[k], total - pos[k]);
            const double sg = std::max(1e-9, std::min(sig, reachK / 2));
            for (size_t j = 0; j < n2; ++j) {
                if (isWeak[j]) continue;
                double d = std::fabs(pos[j] - pos[k]);
                if (ch.closed) d = std::min(d, total - d);
                if (d > 3 * sg) continue;
                const double w = std::exp(-0.5 * (d / sg) * (d / sg));
                wa += w; sa += w * secs[j].sol.sA; sb += w * secs[j].sol.sB;
            }
            SA.push_back(wa != 0 ? sa / wa : secs[k].sol.sA);
            SB.push_back(wa != 0 ? sb / wa : secs[k].sol.sB);
        }
        for (size_t k = 0; k < n2; ++k) { secs[k].hasFix = true; secs[k].fixS[0] = SA[k]; secs[k].fixS[1] = SB[k]; }
    }
    // the rings
    std::vector<std::vector<V3>> rings;
    for (size_t si = 0; si < secs.size(); ++si) {
        const Section &s = secs[si];
        const double clear = clearAt[si];
        SecOpts so; so.o = o; so.segs = nProf; so.hasFixed = s.hasFix; so.fixedS[0] = s.fixS[0]; so.fixedS[1] = s.fixS[1];
        Sol sol;
        if (!solveSection(s.CA, s.CB, so, sol)) throw Fail("Operation failed because the resulting body wouldn't be valid");
        const Poly2 A = resample(s.CA, sol.sA, mSide), B = resample(s.CB, sol.sB, mSide);
        auto pushOut = [&](const V2 &pt, const Poly2 &C, double sgn, double sArc, double e) {
            const V2 tn = along(C, std::max(0.0, std::min(sArc, polyLen(C)))).tn;
            const V2 nn = sgn > 0 ? V2{tn[1], -tn[0]} : V2{-tn[1], tn[0]};
            return add(pt, mul(nn, e));
        };
        const double tip = o.chamfer ? 0 : 3e-6 * diag;
        const double skin = std::max(eps, 0.08 * (o.r + o.r2));
        Poly2 ring;
        const V2 bis = nrm(add(nrm(sub(s.CA[1], s.CA[0])), nrm(sub(s.CB[1], s.CB[0]))));
        ring.push_back(mul(bis, -skin * 1.5));
        for (int i = 1; i < mSide; ++i) ring.push_back(pushOut(A[i], s.CA, sol.side, sol.sA * i / mSide, skin));
        ring.push_back(pushOut(A[mSide], s.CA, sol.side, sol.sA, skin));
        V2 shift{0, 0};
        if (clear > 0 && sol.hasCenter) { const double cl = len(sol.center) != 0 ? len(sol.center) : 1; shift = mul(nrm(mul(sol.center, -1)), clear * cl / o.r); }
        // owner 2026-11-16 (test.ss): the web pushes the whole profile off by `clear` (3x the gap between neighbouring sections' tangent
        // lines and a curved or faceted face, up to 5 % of R). That leaves a step at both tangent lines: the fillet starts at ~19 degrees
        // to its faces and its edges look wavy. Here the push fades to nothing at both ends (sin), so the fillet leaves its faces
        // tangentially; the middle keeps the web's clearance.
        for (int i = 0; i <= nProf; ++i) {
            const double fade = nProf > 0 ? std::sin(kPi * i / nProf) : 0;
            const V2 q = add(sol.profile[i], mul(shift, fade));
            if (tip != 0 && i == 0) ring.push_back(pushOut(q, s.CA, sol.side, sol.sA, tip));
            else if (tip != 0 && i == nProf) ring.push_back(pushOut(q, s.CB, -sol.side, sol.sB, tip));
            else ring.push_back(q);
        }
        ring.push_back(pushOut(B[mSide], s.CB, -sol.side, sol.sB, skin));
        for (int i = mSide - 1; i >= 1; --i) ring.push_back(pushOut(B[i], s.CB, -sol.side, sol.sB * i / mSide, skin));
        double ar = 0;
        for (size_t i = 0; i < ring.size(); ++i) { const V2 &a = ring[i], &b = ring[(i + 1) % ring.size()]; ar += a[0] * b[1] - b[0] * a[1]; }
        if (ar < 0) std::reverse(ring.begin(), ring.end());
        std::vector<V3> r3;
        for (auto &q : ring) r3.push_back({s.p[0] + q[0] * s.e1[0] + q[1] * s.e2[0], s.p[1] + q[0] * s.e1[1] + q[1] * s.e2[1], s.p[2] + q[0] * s.e1[2] + q[1] * s.e2[2]});
        rings.push_back(r3);
    }
    const int N = static_cast<int>(rings[0].size());
    if (!ch.closed) {
        auto endPlane = [&](int v, const V3 &t, V3 &nOut) {
            double bestAl = -1;
            int bestSid = -1;
            V3 bestN{0, 0, 0};
            for (int tr = 0; tr < W.nt; ++tr) {
                const int sid = W.surf[tr];
                if (sid == ch.sA || sid == ch.sB) continue;
                if (W.tv[3 * tr] != v && W.tv[3 * tr + 1] != v && W.tv[3 * tr + 2] != v) continue;
                const V3 n = W.triN(tr);
                const double al = std::fabs(dot3(n, t));
                if (bestSid < 0 || al > bestAl) { bestAl = al; bestN = n; bestSid = sid; }
            }
            if (bestSid >= 0 && bestAl > 0.3 && W.flat[bestSid]) { nOut = bestN; return true; }
            return false;
        };
        auto flush = [&](size_t k, int v) {
            V3 n;
            if (!endPlane(v, secs[k].t, n)) return;
            const V3 t = secs[k].t, q0 = W.V(v);
            const double nt2 = dot3(n, t);
            for (auto &q : rings[k]) { const double lam = dot3(n, sub3(q0, q)) / nt2; q = {q[0] + t[0] * lam, q[1] + t[1] * lam, q[2] + t[2] * lam}; }
        };
        flush(0, ch.ids.front());
        flush(rings.size() - 1, ch.ids.back());
        auto extend = [&](const std::vector<V3> &ring, const V3 &t, double sgn) {
            V3 c{0, 0, 0};
            for (auto &q : ring) c = {c[0] + q[0] / N, c[1] + q[1] / N, c[2] + q[2] / N};
            const double far = 2 * (o.r + o.r2) + reach * 0.2;
            const V3 probe = {c[0] + t[0] * sgn * far * 0.5, c[1] + t[1] * sgn * far * 0.5, c[2] + t[2] * sgn * far * 0.5};
            const bool out = ch.convex ? !pointInside(W, probe) : pointInside(W, probe);
            const double d = out ? far : eps * 2;
            std::vector<V3> r2;
            for (auto &q : ring) r2.push_back({q[0] + t[0] * sgn * d, q[1] + t[1] * sgn * d, q[2] + t[2] * sgn * d});
            return r2;
        };
        auto first = extend(rings.front(), secs.front().t, -1), lastR = extend(rings.back(), secs.back().t, 1);
        rings.insert(rings.begin(), first);
        rings.push_back(lastR);
    }
    const int nr = static_cast<int>(rings.size());
    std::vector<double> pos;
    for (auto &ring : rings) for (auto &q : ring) { pos.push_back(q[0]); pos.push_back(q[1]); pos.push_back(q[2]); }
    std::vector<int> tri;
    const int segs = ch.closed ? nr : nr - 1;
    for (int k = 0; k < segs; ++k) {
        const int k2 = (k + 1) % nr;
        for (int i = 0; i < N; ++i) {
            const int i2 = (i + 1) % N;
            const int a = k * N + i, b = k * N + i2, c = k2 * N + i2, d = k2 * N + i;
            tri.insert(tri.end(), {a, b, c, a, c, d});
        }
    }
    if (!ch.closed) {
        const Section &s0 = secs.front();
        Poly2 cap2;
        for (auto &q : rings[0]) { const V3 d = sub3(q, s0.p); cap2.push_back({dot3(d, s0.e1), dot3(d, s0.e2)}); }
        const auto ears = earClip(cap2);
        const int last = (nr - 1) * N;
        for (auto &e : ears) { tri.insert(tri.end(), {e[0], e[2], e[1]}); tri.insert(tri.end(), {last + e[0], last + e[1], last + e[2]}); }
    }
    double vol = 0;
    for (size_t i = 0; i < tri.size(); i += 3) {
        const double *a = &pos[3 * tri[i]], *b = &pos[3 * tri[i + 1]], *c = &pos[3 * tri[i + 2]];
        vol += a[0] * (b[1] * c[2] - b[2] * c[1]) - a[1] * (b[0] * c[2] - b[2] * c[0]) + a[2] * (b[0] * c[1] - b[1] * c[0]);
    }
    if (vol < 0) for (size_t i = 0; i < tri.size(); i += 3) std::swap(tri[i + 1], tri[i + 2]);
    tool.pos = pos; tool.idx = tri; tool.convex = ch.convex;
    return;
    }
}

} // namespace

extern "C" ss_mesh *ss_mesh_fillet_edges(const ss_mesh *m, const int *chain_ids, int n, int chamfer, double r, double r2, double angle_deg, double rho,
                                          int live, int *warn_out, char *err, int err_cap) {
    return ss_mesh_fillet_edges_ex(m, chain_ids, n, chamfer, r, r2, angle_deg, rho, live, nullptr, warn_out, err, err_cap);
}

extern "C" ss_mesh *ss_mesh_fillet_edges_ex(const ss_mesh *m, const int *chain_ids, int n, int chamfer, double r, double r2, double angle_deg,
                                             double rho, int live, ss_cancel *cancel, int *warn_out, char *err, int err_cap) {
    struct Scope { const ss_cancel *prev; ~Scope() { g_cancel = prev; } } scope{g_cancel};
    g_cancel = cancel;
    auto say = [&](const char *t) { if (err && err_cap > 0) std::snprintf(err, err_cap, "%s", t); };
    if (warn_out) *warn_out = 0;
    if (!m || !chain_ids || n <= 0 || !(r > 0)) { say("Set a size first"); return nullptr; }
    try {
        Weld W;
        double *vp = nullptr;
        int *tv = nullptr, nv = 0, nt = 0;
        if (!ss_mesh_encode(m, &vp, &nv, &tv, &nt)) { say("The body could not be read"); return nullptr; }
        W.P.assign(vp, vp + 3 * nv);
        W.tv.assign(tv, tv + 3 * nt);
        W.nt = nt;
        ss_free(vp); ss_free(tv);
        W.surf.resize(nt);
        if (ss_mesh_tri_faces(m, W.surf.data(), nt) != nt) { say("The body could not be read"); return nullptr; }
        const int F = ss_mesh_face_count(m);
        W.flat.assign(F, 0);
        for (int f = 0; f < F; ++f) { double info[8]; if (ss_mesh_face_info(m, f, info)) W.flat[f] = info[7] > 0.5; }
        for (int t = 0; t < nt; ++t) {
            const int a = W.tv[3 * t], b = W.tv[3 * t + 1], c = W.tv[3 * t + 2];
            if (a == b || b == c || a == c) continue;
            for (auto e : {std::make_pair(a, b), std::make_pair(b, c), std::make_pair(c, a)}) W.edgeTris[Weld::ek(e.first, e.second)].push_back(t);
        }
        V3 lo{1e300, 1e300, 1e300}, hi{-1e300, -1e300, -1e300};
        for (int v = 0; v < nv; ++v) for (int k = 0; k < 3; ++k) { lo[k] = std::min(lo[k], W.P[3 * v + k]); hi[k] = std::max(hi[k], W.P[3 * v + k]); }
        const double diag = len3(sub3(hi, lo)) != 0 ? len3(sub3(hi, lo)) : 1;
        // vertex lookup by position
        std::map<std::array<int64_t, 3>, int> vmap;
        const double q = std::max(1e-9, 1e-9 * diag);
        auto vkey = [&](const V3 &p) { return std::array<int64_t, 3>{std::llround(p[0] / q), std::llround(p[1] / q), std::llround(p[2] / q)}; };
        for (int v = 0; v < nv; ++v) vmap.emplace(vkey(W.V(v)), v);
        auto vid = [&](const V3 &p) {
            auto it = vmap.find(vkey(p));
            if (it != vmap.end()) return it->second;
            int best = 0; double bd = 1e300;
            for (int v = 0; v < nv; ++v) { const double d = dist3(W.V(v), p); if (d < bd) { bd = d; best = v; } }
            return best;
        };
        const int nChains = ss_mesh_chain_count(m);
        Opts o; o.chamfer = chamfer != 0; o.r = r; o.r2 = r2; o.angle = angle_deg; o.rho = rho; o.live = live != 0;
        std::vector<Tool> cut, fill;
        bool warn = false;
        for (int c = 0; c < n; ++c) {
            pollCancel();
            const int ci = chain_ids[c];
            if (ci < 0 || ci >= nChains) continue;
            int info[3];
            double length = 0;
            const int np = ss_mesh_chain(m, ci, info, &length, nullptr, 0);
            if (np < 2) continue;
            std::vector<double> pts(3 * np);
            ss_mesh_chain(m, ci, info, &length, pts.data(), np);
            Chain ch;
            ch.sA = info[0]; ch.sB = info[1]; ch.closed = info[2] != 0; ch.length = length;
            for (int i = 0; i < np; ++i) { ch.pts.push_back({pts[3 * i], pts[3 * i + 1], pts[3 * i + 2]}); ch.ids.push_back(vid(ch.pts.back())); }
            // convex: the second surface falls away below the first one's tangent plane (web edgeChains)
            {
                std::vector<int> ids = ch.ids;
                if (ch.closed) ids.push_back(ids.front());
                const int mid = static_cast<int>((ids.size() - 1) / 2);
                const std::vector<int> *ts = W.tris(ids[mid], ids[mid + 1]);
                if (!ts || ts->size() < 2) throw Fail("Could not follow the faces along this edge");
                int tA = W.surf[(*ts)[0]] == ch.sA ? (*ts)[0] : (*ts)[1];
                int tB = (*ts)[0] == tA ? (*ts)[1] : (*ts)[0];
                const V3 nA = W.triN(tA), e0 = W.V(ids[mid]);
                int far = -1;
                for (int e = 0; e < 3; ++e) { const int cc = W.tv[3 * tB + e]; if (cc != ids[mid] && cc != ids[mid + 1]) { far = cc; break; } }
                ch.convex = far >= 0 && dot3(nA, sub3(W.V(far), e0)) < 0;
            }
            Tool tool;
            toolForChain(W, ch, o, diag, tool, warn);
            (tool.convex ? cut : fill).push_back(std::move(tool));
        }
        if (cut.empty() && fill.empty()) { say("Tap an edge first"); return nullptr; }
        auto meshOf = [&](const Tool &t) -> ss_mesh * {
            ss_mesh *mm = ss_mesh_decode(t.pos.data(), static_cast<int>(t.pos.size() / 3), t.idx.data(), static_cast<int>(t.idx.size() / 3));
            if (!mm || !(ss_mesh_volume(mm) > 0)) { if (mm) ss_mesh_free(mm); throw Fail("Operation failed because the resulting body wouldn't be valid"); }
            return mm;
        };
        ss_mesh *result = nullptr;
        auto unite = [&](const std::vector<Tool> &tools) -> ss_mesh * {
            ss_mesh *acc = nullptr;
            for (auto &t : tools) {
                if (ss_cancel_requested(g_cancel)) { if (acc) ss_mesh_free(acc); throw Fail("Cancelled"); }
                ss_mesh *mm = meshOf(t);
                if (!acc) { acc = mm; continue; }
                ss_mesh *u = ss_boolean_engine(SS_ENGINE_MANIFOLD, acc, mm, SS_UNION);
                ss_mesh_free(acc); ss_mesh_free(mm);
                if (!u) throw Fail("Operation failed because the resulting body wouldn't be valid");
                acc = u;
            }
            return acc;
        };
        ss_mesh *cutAll = unite(cut);
        ss_mesh *fillAll = nullptr;
        try { fillAll = unite(fill); } catch (...) { if (cutAll) ss_mesh_free(cutAll); throw; }
        if (ss_cancel_requested(g_cancel)) { if (cutAll) ss_mesh_free(cutAll); if (fillAll) ss_mesh_free(fillAll); throw Fail("Cancelled"); }
        ss_mesh *cur = ss_mesh_retain(const_cast<ss_mesh *>(m));
        if (cutAll) { ss_mesh *r1 = ss_boolean_engine(SS_ENGINE_MANIFOLD, cur, cutAll, SS_SUBTRACT); ss_mesh_free(cur); ss_mesh_free(cutAll); cur = r1; if (!cur) { if (fillAll) ss_mesh_free(fillAll); throw Fail("Operation failed because the resulting body wouldn't be valid"); } }
        (void)ss_mesh_volume(cur);  // Manifold is lazy: evaluate the cut here, so the cancel check below comes after the work (emulator run 10)
        if (ss_cancel_requested(g_cancel)) { ss_mesh_free(cur); if (fillAll) ss_mesh_free(fillAll); throw Fail("Cancelled"); }
        if (fillAll) { ss_mesh *r2m = ss_boolean_engine(SS_ENGINE_MANIFOLD, cur, fillAll, SS_UNION); ss_mesh_free(cur); ss_mesh_free(fillAll); cur = r2m; if (!cur) throw Fail("Operation failed because the resulting body wouldn't be valid"); }
        result = cur;
        const double vol = ss_mesh_volume(result);  // evaluates the lazy result before the last check
        if (ss_cancel_requested(g_cancel)) { ss_mesh_free(result); throw Fail("Cancelled"); }
        if (!(vol > 1e-9)) { ss_mesh_free(result); throw Fail("Operation failed because the resulting body wouldn't be valid"); }
        if (warn_out) *warn_out = warn ? 1 : 0;
        return result;
    } catch (const Fail &e) {
        say(e.what());
        return nullptr;
    } catch (const std::exception &e) {
        say("Operation failed because the resulting body wouldn't be valid");
        return nullptr;
    }
}
