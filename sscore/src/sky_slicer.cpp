// M10 K4 (agent B): the Sky slicer (plan, Shared engines item 4) and the section effects ported from
// reference/sky/solidsketch-sky.html: section(rr) (Round), draw()'s inner() (Shell: the outline offset inward; Hole: a
// round hole along the axis), the emboss ribbons (Emboss). The prototype applies them to the rings of its one column;
// here the body is cut into slices across its axis (Manifold Slice), the per-ring step runs on every loop of every slice
// (Clipper2, the one copy shared with Manifold's CrossSection), and neighbouring slices are joined loop to loop where the
// loops match. Where a slice splits or merges (a branched body) the slab is an extrusion, joined with Manifold.
//   Round:  each region opened by r = amount x its half width (Clipper2 inflate -r then +r, round joins): convex corners
//           become arcs of radius r, 1 = a circle on a square (HTML section(rr)). The rebuilt body is the loft.
//   Shell:  inner solid = loft of the slices shrunk by the wall (miter joins: the HTML's square inner wall), each slice
//           first intersected with its neighbours within one wall (so floors and overhangs keep a wall too), from one
//           wall above the bottom end to past the top end (open there); result = body minus inner (Manifold).
//   Hole:   a cylinder along the axis at the middle across, through the whole length; result = body minus it.
//   Emboss: one box per stroke segment on the top end (HTML: width 0.07, height 0.06 x the half width); union.
// Shell, Hole and Emboss keep every surviving base face as it was (Manifold's faceID); Round rebuilds the outside.
#include "sky_slicer.hpp"

#include <clipper2/clipper.h>
#include <manifold/manifold.h>
#include <manifold/polygon.h>

#include <algorithm>
#include <cmath>
#include <cstdint>
#include <functional>
#include <map>
#include <numeric>
#include <unordered_map>

namespace sky {
namespace {

using Clipper2Lib::PathD;
using Clipper2Lib::PathsD;
using Clipper2Lib::PointD;
constexpr int kPrec = 4;          // Clipper2 on integers: 0.0001 mm
constexpr double kArcTol = 0.004;  // mm: round joins stay this close to the true arc
constexpr int kSlices = 64;       // slices along the axis (plus the body's flat steps)
constexpr double kPi = 3.14159265358979323846;

struct Loc {
    double o[3], t[3], u[3], v[3], len;
    explicit Loc(const double f[SKY_FRAME]) {
        for (int k = 0; k < 3; ++k) o[k] = f[k], t[k] = f[3 + k], u[k] = f[6 + k], v[k] = f[9 + k];
        len = f[12];
    }
    void local(const double *p, double *q) const {
        const double d[3] = {p[0] - o[0], p[1] - o[1], p[2] - o[2]};
        q[0] = d[0] * u[0] + d[1] * u[1] + d[2] * u[2];
        q[1] = d[0] * v[0] + d[1] * v[1] + d[2] * v[2];
        q[2] = d[0] * t[0] + d[1] * t[1] + d[2] * t[2];
    }
    void world(const double *q, double *p) const {
        for (int k = 0; k < 3; ++k) p[k] = o[k] + q[0] * u[k] + q[1] * v[k] + q[2] * t[k];
    }
};

manifold::Manifold mesh_of(const std::vector<double> &L, const std::vector<int> &I, bool ids, int *id = nullptr) {
    manifold::MeshGL64 g;
    g.numProp = 3;
    g.vertProperties = L;
    g.triVerts.assign(I.begin(), I.end());
    if (ids) {
        g.faceID.resize(I.size() / 3);
        std::iota(g.faceID.begin(), g.faceID.end(), 0);
    }
    if (id) {  // one run with its own original id: the result's runs say which triangles come from this body
        *id = static_cast<int>(manifold::Manifold::ReserveIDs(1));
        g.runOriginalID = {static_cast<std::uint32_t>(*id)};
        g.runIndex = {0, static_cast<std::uint64_t>(I.size())};
    }
    return manifold::Manifold(g);
}

// the result back in world space; par from the base's faceIDs (run of the body), -1 for the tools' faces
void take(const manifold::Manifold &r, int bodyId, const Loc &F, const std::vector<int> &parIn, std::vector<double> &P,
          std::vector<int> &I, std::vector<int> &par) {
    const manifold::MeshGL64 g = r.GetMeshGL64();
    const std::size_t np = g.numProp, nv = g.vertProperties.size() / np, nt = g.triVerts.size() / 3;
    P.resize(3 * nv);
    for (std::size_t k = 0; k < nv; ++k) F.world(&g.vertProperties[np * k], &P[3 * k]);
    I.assign(g.triVerts.begin(), g.triVerts.end());
    par.assign(nt, -1);
    if (g.faceID.size() != nt) return;
    for (std::size_t run = 0; run < g.runOriginalID.size(); ++run) {
        if (static_cast<int>(g.runOriginalID[run]) != bodyId) continue;
        for (std::size_t t = g.runIndex[run] / 3; t < g.runIndex[run + 1] / 3; ++t) {
            const std::uint64_t f = g.faceID[t];
            par[t] = f < parIn.size() ? parIn[f] : -1;
        }
    }
}

// ---- 2D on a slice ----

PathsD slice(const manifold::Manifold &m, double z) {
    PathsD ps;
    for (const auto &poly : m.Slice(z)) {
        PathD p;
        p.reserve(poly.size());
        for (const auto &q : poly) p.emplace_back(q.x, q.y);
        ps.push_back(std::move(p));
    }
    return Clipper2Lib::Union(ps, Clipper2Lib::FillRule::NonZero, kPrec);
}

PathsD inflate(const PathsD &r, double d, Clipper2Lib::JoinType jt) {
    if (r.empty()) return r;
    return Clipper2Lib::InflatePaths(r, d, jt, Clipper2Lib::EndType::Polygon, 2.0, kPrec, kArcTol);
}

// morphological opening: convex corners become arcs of radius r, the rest stays
PathsD open(const PathsD &r, double rad) {
    if (rad < 1e-4) return r;
    return inflate(inflate(r, -rad, Clipper2Lib::JoinType::Round), rad, Clipper2Lib::JoinType::Round);
}

// Round on one slice (HTML section(rr), per region: an outer loop and its holes; h = the half width (smaller half extent))
PathsD round_slice(const PathsD &reg, double rr) {
    Clipper2Lib::ClipperD c(kPrec);
    c.AddSubject(reg);
    Clipper2Lib::PolyTreeD tree;
    c.Execute(Clipper2Lib::ClipType::Union, Clipper2Lib::FillRule::NonZero, tree);
    PathsD out;
    std::function<void(const Clipper2Lib::PolyPathD &)> walk = [&](const Clipper2Lib::PolyPathD &node) {
        for (const auto &outer : node) {
            PathsD region{outer->Polygon()};
            for (const auto &h : *outer) region.push_back(h->Polygon());
            double lo[2] = {1e300, 1e300}, hi[2] = {-1e300, -1e300};
            for (const auto &q : outer->Polygon()) lo[0] = std::min(lo[0], q.x), lo[1] = std::min(lo[1], q.y), hi[0] = std::max(hi[0], q.x), hi[1] = std::max(hi[1], q.y);
            const double h = std::min(hi[0] - lo[0], hi[1] - lo[1]) / 2, r = rr * h;
            // Round never splits a section or loses a loop: past the region's limit (a circle on a square; on a ring, half
            // its wall: further on only its corners would stay) r is the largest opening that keeps every loop
            const auto keeps = [&](const PathsD &q) { return q.size() == region.size(); };
            PathsD op = open(region, r);
            if (!keeps(op) && r > 1e-4) {
                double a = 0, b = r;
                for (int it = 0; it < 16; ++it) { const double m = (a + b) / 2; (keeps(open(region, m)) ? a : b) = m; }
                // just under the limit the eroded core is thinner than the arc tolerance and Clipper2 can drop parts of it:
                // step back until the opening keeps its loops and its area against a slightly smaller one (openings
                // shrink by about (4 - pi) r^2 per corner, never by a large part: under 80 % of it = parts dropped)
                for (const double f : {0.999, 0.99, 0.97, 0.94, 0.9, 0.8, 0.6, 0.0}) {
                    op = open(region, a * f);
                    if (f == 0.0 || (keeps(op) && std::fabs(Clipper2Lib::Area(op)) >= 0.8 * std::fabs(Clipper2Lib::Area(open(region, a * f * 0.9))))) break;
                }
            }
            out.insert(out.end(), op.begin(), op.end());
            for (const auto &h : *outer) walk(*h);  // islands inside the holes
        }
    };
    walk(tree);
    return Clipper2Lib::Union(out, Clipper2Lib::FillRule::NonZero, kPrec);
}

// ---- loft: slices joined loop to loop ----

struct Loop { PathD p; double area = 0, cx = 0, cy = 0, per = 0; };

std::vector<Loop> loops_of(const PathsD &r) {
    std::vector<Loop> out;
    for (const auto &p : r) {
        if (p.size() < 3) continue;
        Loop l;
        l.p = p;
        double a = 0, cx = 0, cy = 0;
        for (std::size_t k = 0; k < p.size(); ++k) {
            const PointD &q = p[k], &w = p[(k + 1) % p.size()];
            const double c = q.x * w.y - w.x * q.y;
            a += c, cx += (q.x + w.x) * c, cy += (q.y + w.y) * c;
            l.per += std::hypot(w.x - q.x, w.y - q.y);
        }
        l.area = a / 2;
        if (std::fabs(l.area) < 1e-6) continue;
        l.cx = cx / (3 * a), l.cy = cy / (3 * a);
        out.push_back(std::move(l));
    }
    return out;
}

// M points by arc length from the loop's first point; sharp corners (turning > 20 deg) keep their exact place
PathD resample(const PathD &q, int M) {
    const std::size_t n = q.size();
    std::vector<double> s(n + 1, 0);
    for (std::size_t k = 0; k < n; ++k) s[k + 1] = s[k] + std::hypot(q[(k + 1) % n].x - q[k].x, q[(k + 1) % n].y - q[k].y);
    const double T = s[n];
    PathD out(M);
    std::size_t seg = 0;
    for (int j = 0; j < M; ++j) {
        const double at = T * j / M;
        while (seg + 1 < n && s[seg + 1] < at) ++seg;
        const double l = s[seg + 1] - s[seg], f = l > 0 ? (at - s[seg]) / l : 0;
        const PointD &a = q[seg], &b = q[(seg + 1) % n];
        out[j] = PointD(a.x + f * (b.x - a.x), a.y + f * (b.y - a.y));
    }
    std::vector<char> snapped(M, 0);
    for (std::size_t k = 0; k < n; ++k) {
        const PointD &a = q[(k + n - 1) % n], &b = q[k], &c = q[(k + 1) % n];
        const double ux = b.x - a.x, uy = b.y - a.y, vx = c.x - b.x, vy = c.y - b.y;
        const double ang = std::atan2(ux * vy - uy * vx, ux * vx + uy * vy);
        if (std::fabs(ang) < 0.35) continue;
        const int j = static_cast<int>(std::lround(s[k] / T * M)) % M;
        if (!snapped[j]) out[j] = b, snapped[j] = 1;
    }
    return out;
}

// the shift k so that b[(j + k) % M] lies nearest a[j] (rings that turned between slices)
int best_shift(const PathD &a, const PathD &b) {
    const int M = static_cast<int>(a.size());
    int best = 0;
    double bd = 1e300;
    for (int k = 0; k < M; ++k) {
        double d = 0;
        for (int j = 0; j < M && d < bd; ++j) {
            const PointD &p = a[j], &q = b[(j + k) % M];
            d += (p.x - q.x) * (p.x - q.x) + (p.y - q.y) * (p.y - q.y);
        }
        if (d < bd) bd = d, best = k;
    }
    return best;
}

manifold::Polygons polys_of(const PathsD &r) {
    manifold::Polygons out;
    for (const auto &p : r) {
        manifold::SimplePolygon sp;
        for (const auto &q : p) sp.push_back({q.x, q.y});
        out.push_back(std::move(sp));
    }
    return out;
}

// One closed solid from slices R at heights z (local: x y across, z along). Loops are matched slice to slice (same
// number, same sense, nearest centre); a run of matching slices becomes walls + two caps; where they do not match, the
// lower slice is extruded up to the next one. Every piece is joined with Manifold.
bool loft(const std::vector<double> &z, const std::vector<PathsD> &R, manifold::Manifold &out, std::string &err) {
    const int L = static_cast<int>(z.size());
    std::vector<std::vector<Loop>> lp(L);
    for (int i = 0; i < L; ++i) {
        lp[i] = loops_of(R[i]);
        double big = 0;
        for (const auto &l : lp[i]) if (std::fabs(l.area) > std::fabs(big)) big = l.area;
        if (big < 0) for (auto &l : lp[i]) std::reverse(l.p.begin(), l.p.end()), l.area = -l.area;  // outer loops counter-clockwise
    }
    auto match = [&](int i, std::vector<int> &m) {
        const auto &A = lp[i], &B = lp[i + 1];
        if (A.empty() || A.size() != B.size()) return false;
        m.assign(A.size(), -1);
        std::vector<char> used(B.size(), 0);
        for (std::size_t k = 0; k < A.size(); ++k) {
            int bj = -1;
            double bd = 1e300;
            for (std::size_t j = 0; j < B.size(); ++j) {
                if (used[j] || (A[k].area > 0) != (B[j].area > 0)) continue;
                const double d = std::hypot(A[k].cx - B[j].cx, A[k].cy - B[j].cy);
                if (d < bd) bd = d, bj = static_cast<int>(j);
            }
            if (bj < 0 || bd > 0.75 * std::sqrt(std::max(std::fabs(A[k].area), std::fabs(B[bj].area))) + 1e-6) return false;
            used[bj] = 1, m[k] = bj;
        }
        return true;
    };
    std::vector<manifold::Manifold> parts;
    for (int i = 0; i < L;) {
        if (lp[i].empty()) { ++i; continue; }
        std::vector<std::vector<int>> idx(1, std::vector<int>(lp[i].size()));
        std::iota(idx[0].begin(), idx[0].end(), 0);
        int j = i;
        std::vector<int> m;
        while (j + 1 < L && match(j, m)) {
            std::vector<int> nx(m.size());
            for (std::size_t k = 0; k < m.size(); ++k) nx[k] = m[idx.back()[k]];
            idx.push_back(std::move(nx));
            ++j;
        }
        if (j > i) {
            const int K = static_cast<int>(lp[i].size()), NR = j - i + 1;
            std::vector<int> Mk(K), koff(K + 1, 0);
            for (int k = 0; k < K; ++k) {
                double per = 0;
                for (int r = 0; r < NR; ++r) per = std::max(per, lp[i + r][idx[r][k]].per);
                Mk[k] = std::min(512, std::max(32, 4 * static_cast<int>(std::ceil(per / 0.3 / 4))));
                koff[k + 1] = koff[k] + Mk[k];
            }
            const int perRing = koff[K];
            std::vector<std::vector<PathD>> ring(NR, std::vector<PathD>(K));
            for (int r = 0; r < NR; ++r)
                for (int k = 0; k < K; ++k) {
                    ring[r][k] = resample(lp[i + r][idx[r][k]].p, Mk[k]);
                    if (r > 0) {
                        const int s = best_shift(ring[r - 1][k], ring[r][k]);
                        std::rotate(ring[r][k].begin(), ring[r][k].begin() + s, ring[r][k].end());
                    }
                }
            manifold::MeshGL64 g;
            g.numProp = 3;
            g.vertProperties.reserve(3 * static_cast<std::size_t>(perRing) * NR);
            for (int r = 0; r < NR; ++r)
                for (int k = 0; k < K; ++k)
                    for (const auto &q : ring[r][k]) g.vertProperties.insert(g.vertProperties.end(), {q.x, q.y, z[i + r]});
            auto vid = [&](int r, int k, int jj) { return static_cast<std::uint64_t>(r * perRing + koff[k] + (jj % Mk[k])); };
            auto pos = [&](std::uint64_t v) { return &g.vertProperties[3 * v]; };
            auto d2 = [&](std::uint64_t a, std::uint64_t b) {
                const double *p = pos(a), *q = pos(b);
                return (p[0] - q[0]) * (p[0] - q[0]) + (p[1] - q[1]) * (p[1] - q[1]) + (p[2] - q[2]) * (p[2] - q[2]);
            };
            for (int r = 0; r + 1 < NR; ++r)
                for (int k = 0; k < K; ++k)
                    for (int jj = 0; jj < Mk[k]; ++jj) {
                        const auto a = vid(r, k, jj), b = vid(r, k, jj + 1), c = vid(r + 1, k, jj + 1), d = vid(r + 1, k, jj);
                        if (d2(a, c) <= d2(b, d)) g.triVerts.insert(g.triVerts.end(), {a, b, c, a, c, d});
                        else g.triVerts.insert(g.triVerts.end(), {a, b, d, b, c, d});
                    }
            for (int end = 0; end < 2; ++end) {
                const int r = end ? NR - 1 : 0;
                manifold::PolygonsIdx pi;
                for (int k = 0; k < K; ++k) {
                    manifold::SimplePolygonIdx sp;
                    for (int jj = 0; jj < Mk[k]; ++jj) sp.push_back({{ring[r][k][jj].x, ring[r][k][jj].y}, static_cast<int>(vid(r, k, jj))});
                    pi.push_back(std::move(sp));
                }
                for (const auto &t : manifold::TriangulateIdx(pi)) {
                    if (end) g.triVerts.insert(g.triVerts.end(), {static_cast<std::uint64_t>(t[0]), static_cast<std::uint64_t>(t[1]), static_cast<std::uint64_t>(t[2])});
                    else g.triVerts.insert(g.triVerts.end(), {static_cast<std::uint64_t>(t[0]), static_cast<std::uint64_t>(t[2]), static_cast<std::uint64_t>(t[1])});
                }
            }
            manifold::Manifold run(g);
            if (run.Status() != manifold::Manifold::Error::NoError) {
                err = "a slab between slices is not closed (Manifold " + std::to_string(static_cast<int>(run.Status())) + ")";
                return false;
            }
            parts.push_back(std::move(run));
        }
        if (j + 1 < L && !lp[j + 1].empty())  // the slices split or merge here: this slice's extrusion up to the next one
            parts.push_back(manifold::Manifold::Extrude(polys_of(R[j]), z[j + 1] - z[j]).Translate({0, 0, z[j]}));
        i = j + 1;
    }
    if (parts.empty()) { err = "nothing left"; return false; }
    out = parts.size() == 1 ? parts[0] : manifold::Manifold::BatchBoolean(parts, manifold::OpType::Add);
    out = out.Simplify(1e-3);  // straight walls: the slices' points in a line go (a column keeps its 2 x 4 side triangles)
    if (out.Status() != manifold::Manifold::Error::NoError || out.IsEmpty()) { err = "the joined slices are not a solid"; return false; }
    return true;
}

// ---- levels ----

// the heights of the body's flat faces across the axis (a step, a branch's floor): slices go just below and above them
std::vector<double> flat_levels(const std::vector<double> &L, const std::vector<int> &I, double zmin, double zmax) {
    std::vector<double> f;
    const double tol = 1e-7 * std::max(1.0, zmax - zmin);
    for (std::size_t k = 0; k + 2 < I.size(); k += 3) {
        const double *a = &L[3 * I[k]], *b = &L[3 * I[k + 1]], *c = &L[3 * I[k + 2]];
        if (std::fabs(a[2] - b[2]) > tol || std::fabs(a[2] - c[2]) > tol) continue;
        if (a[2] - zmin < 1e-4 || zmax - a[2] < 1e-4) continue;
        f.push_back(a[2]);
    }
    std::sort(f.begin(), f.end());
    std::vector<double> u;
    for (double x : f) if (u.empty() || x - u.back() > 1e-6) u.push_back(x);
    return u;
}

// heights from a to b: every (b - a) / kSlices, and the extras inside (each with its own neighbours just below and above)
std::vector<double> heights(double a, double b, const std::vector<double> &extra, double delta) {
    std::vector<double> h;
    for (int k = 0; k <= kSlices; ++k) h.push_back(a + (b - a) * k / kSlices);
    for (double x : extra)
        for (double y : {x - delta, x + delta})
            if (y > a + delta / 2 && y < b - delta / 2) h.push_back(y);
    std::sort(h.begin(), h.end());
    std::vector<double> u;
    for (double x : h) if (u.empty() || x - u.back() > delta / 4) u.push_back(x);
    return u;
}

// ---- nearest base triangle (Round's rebuilt faces map to it: MAPPING section 4) ----

double pt_tri(const double *p, const double *a, const double *b, const double *c) {
    double ab[3], ac[3], ap[3];
    for (int j = 0; j < 3; ++j) ab[j] = b[j] - a[j], ac[j] = c[j] - a[j], ap[j] = p[j] - a[j];
    auto d3 = [](const double *x, const double *y) { return x[0] * y[0] + x[1] * y[1] + x[2] * y[2]; };
    const double d1 = d3(ab, ap), d2 = d3(ac, ap), aa = d3(ab, ab), bb = d3(ac, ac), abac = d3(ab, ac), den = aa * bb - abac * abac;
    const double v = den > 0 ? (bb * d1 - abac * d2) / den : -1, w = den > 0 ? (aa * d2 - abac * d1) / den : -1;
    if (v >= 0 && w >= 0 && v + w <= 1) return std::hypot(ap[0] - v * ab[0] - w * ac[0], ap[1] - v * ab[1] - w * ac[1], ap[2] - v * ab[2] - w * ac[2]);
    auto seg = [&](const double *x, const double *y) {
        double xy[3], xp[3];
        for (int j = 0; j < 3; ++j) xy[j] = y[j] - x[j], xp[j] = p[j] - x[j];
        const double t = std::max(0.0, std::min(1.0, d3(xy, xp) / std::max(1e-300, d3(xy, xy))));
        return std::hypot(xp[0] - t * xy[0], xp[1] - t * xy[1], xp[2] - t * xy[2]);
    };
    return std::min({seg(a, b), seg(b, c), seg(c, a)});
}

std::vector<int> nearest_tris(const std::vector<double> &P0, const std::vector<int> &I0, const std::vector<double> &Q) {
    double lo[3] = {1e300, 1e300, 1e300}, hi[3] = {-1e300, -1e300, -1e300};
    for (std::size_t k = 0; k < P0.size(); k += 3)
        for (int j = 0; j < 3; ++j) lo[j] = std::min(lo[j], P0[k + j]), hi[j] = std::max(hi[j], P0[k + j]);
    const double cell = std::max({hi[0] - lo[0], hi[1] - lo[1], hi[2] - lo[2], 1e-6}) / 40;
    auto ci = [&](double x, int j) { return static_cast<long>(std::floor((x - lo[j]) / cell)); };
    auto key = [](long x, long y, long z) { return (static_cast<std::uint64_t>(x + 1024) << 42) | (static_cast<std::uint64_t>(y + 1024) << 21) | static_cast<std::uint64_t>(z + 1024); };
    std::unordered_map<std::uint64_t, std::vector<int>> grid;
    for (std::size_t t = 0; t + 2 < I0.size(); t += 3) {
        long a[3], b[3];
        for (int j = 0; j < 3; ++j) {
            const double x0 = P0[3 * I0[t] + j], x1 = P0[3 * I0[t + 1] + j], x2 = P0[3 * I0[t + 2] + j];
            a[j] = ci(std::min({x0, x1, x2}), j), b[j] = ci(std::max({x0, x1, x2}), j);
        }
        for (long x = a[0]; x <= b[0]; ++x)
            for (long y = a[1]; y <= b[1]; ++y)
                for (long z = a[2]; z <= b[2]; ++z) grid[key(x, y, z)].push_back(static_cast<int>(t / 3));
    }
    std::vector<int> out(Q.size() / 3, -1);
    for (std::size_t q = 0; q < out.size(); ++q) {
        const double *p = &Q[3 * q];
        const long c[3] = {ci(p[0], 0), ci(p[1], 1), ci(p[2], 2)};
        double best = 1e300;
        for (long r = 0; r < 64; ++r) {
            if (best < (r - 1) * cell) break;
            for (long x = c[0] - r; x <= c[0] + r; ++x)
                for (long y = c[1] - r; y <= c[1] + r; ++y)
                    for (long z = c[2] - r; z <= c[2] + r; ++z) {
                        if (std::max({std::labs(x - c[0]), std::labs(y - c[1]), std::labs(z - c[2])}) != r) continue;
                        const auto it = grid.find(key(x, y, z));
                        if (it == grid.end()) continue;
                        for (int t : it->second) {
                            const double d = pt_tri(p, &P0[3 * I0[3 * t]], &P0[3 * I0[3 * t + 1]], &P0[3 * I0[3 * t + 2]]);
                            if (d < best) best = d, out[q] = t;
                        }
                    }
        }
    }
    return out;
}

// the footprint of one emboss segment p1 -> p2 (local), width w: a rectangle, counter-clockwise
PathD ribbon_foot(double ax, double ay, double bx, double by, double w) {
    const double dx = bx - ax, dy = by - ay, l = std::hypot(dx, dy), lx = -dy / l * w / 2, ly = dx / l * w / 2;
    return PathD{{ax - lx, ay - ly}, {bx - lx, by - ly}, {bx + lx, by + ly}, {ax + lx, ay + ly}};
}

}  // namespace

bool slicer_apply(const double frame[SKY_FRAME], const sky_op *ops, int n, std::vector<double> &P, std::vector<int> &I,
                  std::vector<int> &par, bool near, std::string &err) {
    if (n < 1) return true;
    const sky_op &op = ops[0];
    const Loc F(frame);
    // nothing to do: the body as it is (zero = unchanged)
    if ((op.type == SKY_OP_ROUND || op.type == SKY_OP_SHELL || op.type == SKY_OP_HOLE) && !(op.p[0] > 1e-4)) return true;
    std::vector<double> L(P.size());
    for (std::size_t k = 0; k < P.size(); k += 3) F.local(&P[k], &L[k]);
    double zmin = 1e300, zmax = -1e300;
    for (std::size_t k = 2; k < L.size(); k += 3) zmin = std::min(zmin, L[k]), zmax = std::max(zmax, L[k]);
    int bodyId = -1;
    const manifold::Manifold body = mesh_of(L, I, true, &bodyId);
    if (body.Status() != manifold::Manifold::Error::NoError) { err = "the body is not a closed solid"; return false; }
    const double len = zmax - zmin, eps = 1e-5 * std::max(1.0, len), delta = std::max(1e-3, 1e-3 * len);
    std::map<long long, PathsD> cache;
    auto sl = [&](double z) -> const PathsD & {
        z = std::max(zmin + eps, std::min(zmax - eps, z));
        const long long key = std::llround(z * 1e6);
        auto it = cache.find(key);
        if (it != cache.end()) return it->second;
        return cache.emplace(key, slice(body, z)).first->second;
    };
    manifold::Manifold res;
    if (op.type == SKY_OP_ROUND) {
        const double rr = std::min(1.0, op.p[0]);
        const std::vector<double> z = heights(zmin, zmax, flat_levels(L, I, zmin, zmax), delta);
        std::vector<PathsD> R(z.size());
        for (std::size_t i = 0; i < z.size(); ++i) R[i] = round_slice(sl(z[i]), rr);
        if (!loft(z, R, res, err)) { err = "Round: " + err; return false; }
        const std::vector<double> P0 = P;
        const std::vector<int> I0 = I, par0 = par;
        take(res, -2, F, par0, P, I, par);
        if (near) {  // the rebuilt faces map to the nearest base face (no face exists only in a Round result)
            std::vector<double> c(I.size());
            for (std::size_t t = 0; t < I.size(); t += 3)
                for (int j = 0; j < 3; ++j) c[t + j] = (P[3 * I[t] + j] + P[3 * I[t + 1] + j] + P[3 * I[t + 2] + j]) / 3;
            const std::vector<int> nt = nearest_tris(P0, I0, c);
            for (std::size_t t = 0; t < nt.size(); ++t) par[t] = nt[t] >= 0 ? par0[nt[t]] : -1;
        }
        return true;
    }
    if (op.type == SKY_OP_SHELL) {
        const double w = op.p[0];
        if (2 * w >= len) { err = "Shell: the wall is thicker than half the body"; return false; }
        std::vector<double> ex;
        for (double f : flat_levels(L, I, zmin, zmax)) ex.insert(ex.end(), {f - w, f, f + w});
        std::vector<double> z = heights(zmin + w, zmax, ex, delta);
        std::vector<PathsD> R;
        for (double zz : z) {
            PathsD win = sl(zz);
            for (double d : {-w, -w / 2, w / 2, w}) {
                if (zz + d > zmax - eps && d > 0) continue;  // past the top end: open there
                win = Clipper2Lib::Intersect(win, sl(zz + d), Clipper2Lib::FillRule::NonZero, kPrec);
            }
            R.push_back(inflate(win, -w, Clipper2Lib::JoinType::Miter));
        }
        z.push_back(zmax + std::max(w, 1.0));  // through the top end
        R.push_back(R.back());
        manifold::Manifold inner;
        if (!loft(z, R, inner, err)) { err = "Shell: " + err; return false; }
        res = body - inner;
    } else if (op.type == SKY_OP_HOLE) {
        const double r = op.p[0];
        int seg = static_cast<int>(std::ceil(kPi / std::acos(std::max(-1.0, 1 - 0.01 / r))));
        seg = std::min(256, std::max(16, (seg + 7) / 8 * 8));
        res = body - manifold::Manifold::Cylinder(len + 2, r, r, seg).Translate({0, 0, zmin - 1});
    } else if (op.type == SKY_OP_EMBOSS) {
        std::vector<manifold::Manifold> parts{body};
        // the ribbons stand only on the top face (HTML topHit): each one is clipped to the slice just under the top
        // end, so a stroke across an open end or past the rim adds nothing that floats
        const PathsD top = sl(zmax);
        if (top.empty()) { err = "Emboss: no top face"; return false; }
        for (int i = 0; i < n; ++i) {
            const sky_op &e = ops[i];
            const int np = std::max(2, std::min(4, static_cast<int>(e.region[0])));
            const double w = e.region[2], hh = e.region[3];
            if (!(w > 0) || !(hh > 0)) continue;
            const double z0 = F.len - std::min(0.05, 0.2 * hh), z1 = F.len + hh;
            for (int j = 1; j < np; ++j) {
                const double *a = &e.p[2 * (j - 1)], *b = &e.p[2 * j];
                if (std::hypot(b[0] - a[0], b[1] - a[1]) < 1e-6) continue;
                const PathsD foot = Clipper2Lib::Intersect(PathsD{ribbon_foot(a[0], a[1], b[0], b[1], w)}, top, Clipper2Lib::FillRule::NonZero, kPrec);
                if (std::fabs(Clipper2Lib::Area(foot)) < 1e-9) continue;
                parts.push_back(manifold::Manifold::Extrude(polys_of(foot), z1 - z0).Translate({0, 0, z0}));
            }
        }
        if (parts.size() == 1) return true;
        res = manifold::Manifold::BatchBoolean(parts, manifold::OpType::Add);
    } else {
        err = "not a slicer op";
        return false;
    }
    if (res.Status() != manifold::Manifold::Error::NoError || res.IsEmpty()) { err = "the result is not a closed solid"; return false; }
    const std::vector<int> par0 = par;
    take(res, bodyId, F, par0, P, I, par);
    return true;
}

}  // namespace sky
