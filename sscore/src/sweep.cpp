// M9 items 9 and 10: Sweep and Loft (web v27 startSweep / swBuild, startLoft; reference/solidsketch_v27.html ~12050).
// Sweep: a closed profile carried along a path of straight edges; at each corner the profile is cut by the mitre plane
// (Sharp) or the corner is first replaced by an arc of the given radius (Round). Loft: a skin through two or more closed
// profiles in order, ruled between neighbours (Straight) or a Catmull-Rom curve through them (Smooth). Both are capped
// at the ends and built as one closed mesh through ss_mesh_decode (Manifold), wound outward.
#include "mesh_handle.hpp"
#include "sscore.h"

#include <algorithm>
#include <array>
#include <cmath>
#include <cstdio>
#include <string>
#include <vector>

#include <manifold/polygon.h>

namespace {
using V = std::array<double, 3>;
constexpr double kPi = 3.14159265358979323846;

V add(const V &a, const V &b) { return {a[0] + b[0], a[1] + b[1], a[2] + b[2]}; }
V sub(const V &a, const V &b) { return {a[0] - b[0], a[1] - b[1], a[2] - b[2]}; }
V mul(const V &a, double s) { return {a[0] * s, a[1] * s, a[2] * s}; }
double dot(const V &a, const V &b) { return a[0] * b[0] + a[1] * b[1] + a[2] * b[2]; }
V cross(const V &a, const V &b) { return {a[1] * b[2] - a[2] * b[1], a[2] * b[0] - a[0] * b[2], a[0] * b[1] - a[1] * b[0]}; }
double len(const V &a) { return std::sqrt(dot(a, a)); }
V unit(const V &a) { const double l = len(a); return l > 0 ? mul(a, 1 / l) : V{0, 0, 0}; }

void put(char *err, int cap, const char *s) { if (err && cap > 0) std::snprintf(err, static_cast<std::size_t>(cap), "%s", s); }

std::vector<V> points(const double *p, int n) {
    std::vector<V> out;
    for (int i = 0; i < n; ++i) {
        const V q{p[3 * i], p[3 * i + 1], p[3 * i + 2]};
        if (out.empty() || len(sub(q, out.back())) > 1e-9) out.push_back(q);
    }
    return out;
}

// a closed loop without the repeated last point
std::vector<V> loop(const double *p, int n) {
    std::vector<V> l = points(p, n);
    while (l.size() > 1 && len(sub(l.front(), l.back())) < 1e-9) l.pop_back();
    return l;
}

V newell(const std::vector<V> &l) {
    V n{0, 0, 0};
    for (std::size_t i = 0; i < l.size(); ++i) {
        const V &a = l[i], &b = l[(i + 1) % l.size()];
        n[0] += (a[1] - b[1]) * (a[2] + b[2]);
        n[1] += (a[2] - b[2]) * (a[0] + b[0]);
        n[2] += (a[0] - b[0]) * (a[1] + b[1]);
    }
    return n;
}

V centroid(const std::vector<V> &l) {
    V c{0, 0, 0};
    for (const V &p : l) c = add(c, p);
    return mul(c, 1.0 / static_cast<double>(l.size()));
}

// rotate v about the unit axis k by angle t (Rodrigues)
V rotate(const V &v, const V &k, double t) {
    const double c = std::cos(t), s = std::sin(t);
    return add(add(mul(v, c), mul(cross(k, v), s)), mul(k, dot(k, v) * (1 - c)));
}

// the triangles of a planar loop (indices into it), from its plane
std::vector<std::array<int, 3>> capTris(const std::vector<V> &l) {
    const V n = unit(newell(l));
    const V ref = std::fabs(n[2]) < 0.9 ? V{0, 0, 1} : V{1, 0, 0};
    const V u = unit(cross(n, ref)), w = cross(n, u);
    manifold::Polygons polys(1);
    for (const V &p : l) polys[0].push_back(manifold::vec2(dot(p, u), dot(p, w)));
    std::vector<std::array<int, 3>> out;
    for (const manifold::ivec3 &t : manifold::Triangulate(polys)) out.push_back({t[0], t[1], t[2]});
    return out;
}

// rings (each the same number of points, in the same order) skinned, both ends capped, wound outward, made a body
ss_mesh *round_skin(const std::vector<std::vector<V>> &rings, char *err, int cap);  // the ends rounded instead of flat

ss_mesh *skin(const std::vector<std::vector<V>> &rings, char *err, int cap) {
    const int m = static_cast<int>(rings[0].size());
    std::vector<double> pos;
    for (const auto &r : rings) for (const V &p : r) { pos.push_back(p[0]); pos.push_back(p[1]); pos.push_back(p[2]); }
    std::vector<int> tri;
    auto addT = [&](int a, int b, int c) { tri.push_back(a); tri.push_back(b); tri.push_back(c); };
    const int k = static_cast<int>(rings.size());
    for (int i = 0; i + 1 < k; ++i)
        for (int j = 0; j < m; ++j) {
            const int a = i * m + j, b = i * m + (j + 1) % m, a2 = (i + 1) * m + j, b2 = (i + 1) * m + (j + 1) % m;
            addT(a, a2, b2);
            addT(a, b2, b);
        }
    const auto caps = capTris(rings[0]);
    if (caps.empty()) { put(err, cap, "The profile could not be filled (it crosses itself?)"); return nullptr; }
    // the sides face inward when the rings advance along the first ring's (Newell) normal; the caps must match them before
    // the one flip below: the start cap then faces along that normal, the end cap against it
    const bool along = dot(newell(rings[0]), sub(centroid(rings[1]), centroid(rings[0]))) > 0;
    for (const auto &t : caps) {
        if (along) { addT(t[0], t[1], t[2]); addT((k - 1) * m + t[0], (k - 1) * m + t[2], (k - 1) * m + t[1]); }
        else { addT(t[0], t[2], t[1]); addT((k - 1) * m + t[0], (k - 1) * m + t[1], (k - 1) * m + t[2]); }
    }
    double vol = 0;
    for (std::size_t t = 0; t < tri.size(); t += 3) {
        const double *A = &pos[3 * tri[t]], *B = &pos[3 * tri[t + 1]], *C = &pos[3 * tri[t + 2]];
        vol += A[0] * (B[1] * C[2] - B[2] * C[1]) - A[1] * (B[0] * C[2] - B[2] * C[0]) + A[2] * (B[0] * C[1] - B[1] * C[0]);
    }
    if (vol < 0) for (std::size_t t = 0; t < tri.size(); t += 3) std::swap(tri[t + 1], tri[t + 2]);
    // Studio's wires: the side's own four-sided cells and each end as one, not guessed from the triangles
    ss_mesh *out = ss_mesh_decode_cells(pos.data(), static_cast<int>(pos.size() / 3), tri.data(), static_cast<int>(tri.size() / 3), (k - 1) * m);
    if (!out) put(err, cap, "Operation produced invalid geometry");
    return out;
}

// A loft with Round ends: past each end profile a cap that leaves it along the skin's own slope and closes smoothly, on an
// even net of four-sided cells (a square net pressed into the disc, its rim points the profile's own), so no fan of thin
// triangles meets at the tip. The profiles have 4 q points.
ss_mesh *round_skin(const std::vector<std::vector<V>> &rings, char *err, int cap) {
    const int m = static_cast<int>(rings[0].size()), k = static_cast<int>(rings.size()), q = m / 4;
    std::vector<V> pos;
    std::vector<int> tri, id;
    int cells = 0;
    for (const auto &r : rings) pos.insert(pos.end(), r.begin(), r.end());
    auto quad = [&](int a, int b, int c, int d) {
        // cut along the shorter way across
        if (len(sub(pos[a], pos[c])) <= len(sub(pos[b], pos[d]))) for (int v : {a, b, c, a, c, d}) tri.push_back(v);
        else for (int v : {a, b, d, b, c, d}) tri.push_back(v);
        id.push_back(cells); id.push_back(cells++);
    };
    for (int i = 0; i + 1 < k; ++i)
        for (int j = 0; j < m; ++j) quad(i * m + j, (i + 1) * m + j, (i + 1) * m + (j + 1) % m, i * m + (j + 1) % m);
    for (int end = 0; end < 2; ++end) {
        const std::vector<V> &R = end ? rings[k - 1] : rings[0], &I = end ? rings[k - 2] : rings[1];
        const V c = centroid(R);
        V n = unit(newell(R));
        if (dot(n, sub(c, centroid(I))) < 0) n = mul(n, -1);
        // how steeply the skin arrives at each point of the rim: s = rise along n per unit of radius toward the centre
        std::vector<double> rise(m), rad(m);
        double mean = 0;
        for (int j = 0; j < m; ++j) {
            const V e = sub(R[j], c), t = sub(R[j], I[j]);
            rad[j] = len(e);
            const double in = -dot(t, e) / std::max(1e-12, rad[j]), up = std::max(0.0, dot(t, n));
            rise[j] = rad[j] * std::min(2.5, in > 1e-12 ? up / in : 2.5);
            mean += rise[j] / m;
        }
        const double a = mean / 2;  // one height at the middle, the slope kept on the rim
        // the rim at a point between two of its own points: a smooth curve through them
        auto rim = [&](double x, V &e, double &b) {
            const int j = static_cast<int>(std::floor(x));
            const double t = x - j, t2 = t * t, t3 = t2 * t;
            const double w[4] = {0.5 * (-t + 2 * t2 - t3), 0.5 * (2 - 5 * t2 + 3 * t3), 0.5 * (t + 4 * t2 - 3 * t3), 0.5 * (t3 - t2)};
            e = V{0, 0, 0}; b = -a;
            for (int h = 0; h < 4; ++h) { const int g = ((j - 1 + h) % m + m) % m; e = add(e, mul(sub(R[g], c), w[h])); b += w[h] * rise[g] / 2; }
        };
        const int base = end ? (k - 1) * m : 0, first = static_cast<int>(pos.size());
        auto at = [&](int x, int y) {  // the net's point (x, y), 0..q: on its border the rim's own point, a quarter turn a side
            if (y == 0) return base + x;
            if (x == q) return base + q + y;
            if (y == q) return base + 2 * q + (q - x);
            if (x == 0) return base + (4 * q - y) % m;
            return first + (y - 1) * (q - 1) + x - 1;
        };
        auto line = [&](int i) { return std::sqrt(2.0) * std::sin((static_cast<double>(i) / q - 0.5) * kPi / 2); };
        for (int y = 1; y < q; ++y)
            for (int x = 1; x < q; ++x) {
                const double u = line(x), v = line(y), X = u * std::sqrt(1 - v * v / 2), Y = v * std::sqrt(1 - u * u / 2), r2 = X * X + Y * Y;
                double g = std::atan2(Y, X) / (kPi / 2) * q + 1.5 * q;  // the corner (0, 0) is the rim's first point
                g -= m * std::floor(g / m);
                V e; double b;
                rim(g, e, b);
                pos.push_back(add(add(c, mul(e, std::sqrt(r2))), mul(n, a * (1 - r2) + b * r2 * (1 - r2))));
            }
        for (int y = 0; y < q; ++y)
            for (int x = 0; x < q; ++x) {
                if (end) quad(at(x, y), at(x, y + 1), at(x + 1, y + 1), at(x + 1, y));
                else quad(at(x, y), at(x + 1, y), at(x + 1, y + 1), at(x, y + 1));
            }
    }
    double vol = 0;
    for (std::size_t t = 0; t < tri.size(); t += 3) vol += dot(pos[tri[t]], cross(pos[tri[t + 1]], pos[tri[t + 2]]));
    if (vol < 0) for (std::size_t t = 0; t < tri.size(); t += 3) std::swap(tri[t + 1], tri[t + 2]);
    std::vector<double> flat;
    for (const V &p : pos) flat.insert(flat.end(), p.begin(), p.end());
    ss_mesh *out = ss_mesh_decode_ids(flat.data(), static_cast<int>(pos.size()), tri.data(), static_cast<int>(tri.size() / 3), id.data());
    if (!out) put(err, cap, "The ends could not be rounded");
    return out;
}

// the path with each corner replaced by an arc of radius r (smaller where the edges are short), web "Round corners"
std::vector<V> roundPath(const std::vector<V> &P, double r) {
    if (r <= 0 || P.size() < 3) return P;
    // each corner's tangent length r tan(turn / 2); where two corners want more of a leg than it has, they share it in
    // proportion (an end leg is the corner's alone): r is kept wherever the legs allow it (z2c 2026-12-04: an arc written
    // as its corner + round takes both legs whole; the old 0.49-of-a-leg cap made it a smaller arc)
    const std::size_t n = P.size();
    std::vector<double> want(n, 0.0), turn(n, 0.0);
    for (std::size_t i = 1; i + 1 < n; ++i) {
        const V d1 = unit(sub(P[i], P[i - 1])), d2 = unit(sub(P[i + 1], P[i]));
        turn[i] = std::acos(std::max(-1.0, std::min(1.0, dot(d1, d2))));
        if (turn[i] >= 1e-6 && turn[i] <= kPi - 1e-6) want[i] = r * std::tan(turn[i] / 2);
    }
    std::vector<V> out{P.front()};
    auto put_pt = [&](const V &q) { if (len(sub(q, out.back())) > 1e-9) out.push_back(q); };
    for (std::size_t i = 1; i + 1 < n; ++i) {
        const V d1 = unit(sub(P[i], P[i - 1])), d2 = unit(sub(P[i + 1], P[i]));
        const double th = turn[i];
        if (want[i] <= 0) { put_pt(P[i]); continue; }
        const double l1 = len(sub(P[i], P[i - 1])), l2 = len(sub(P[i + 1], P[i]));
        const double t = std::min({want[i], l1 * want[i] / (want[i] + want[i - 1]), l2 * want[i] / (want[i] + want[i + 1])});
        const double rr = t / std::tan(th / 2);
        const V A = sub(P[i], mul(d1, t));
        const V axis = unit(cross(d1, d2));
        const V C = add(A, mul(unit(cross(axis, d1)), rr));  // the centre, on the inside of the turn
        const int k = std::max(2, static_cast<int>(std::ceil(th / (2 * kPi / 96))));  // 3.75 deg steps (z2c: within 0.1 % of the true arc)
        for (int j = 0; j <= k; ++j) put_pt(add(C, rotate(sub(A, C), axis, th * j / k)));
    }
    put_pt(P.back());
    return out;
}

// the loop resampled to n points evenly by length, starting at its first point
std::vector<V> resample(const std::vector<V> &l, int n) {
    std::vector<double> at{0};
    for (std::size_t i = 0; i < l.size(); ++i) at.push_back(at.back() + len(sub(l[(i + 1) % l.size()], l[i])));
    const double total = at.back();
    std::vector<V> out;
    std::size_t seg = 0;
    for (int k = 0; k < n; ++k) {
        const double s = total * k / n;
        while (seg + 1 < at.size() - 1 && at[seg + 1] < s) ++seg;
        const double f = at[seg + 1] > at[seg] ? (s - at[seg]) / (at[seg + 1] - at[seg]) : 0;
        out.push_back(add(l[seg], mul(sub(l[(seg + 1) % l.size()], l[seg]), f)));
    }
    return out;
}
}  // namespace

extern "C" ss_mesh *ss_sweep(const double *profile, int n, const double *path, int m, double round_r, char *err, int err_cap) {
    if (err && err_cap > 0) err[0] = 0;
    if (!profile || !path || n < 3 || m < 2) { put(err, err_cap, "Tap one profile and the path edges to sweep it along"); return nullptr; }
    std::vector<V> prof = loop(profile, n);
    std::vector<V> P = points(path, m);
    // a profile turning clockwise seen along the path gave an inside-out skin ("invalid geometry"): turn it to match
    if (prof.size() >= 3 && P.size() >= 2 && dot(newell(prof), sub(P[1], P[0])) < 0) std::reverse(prof.begin(), prof.end());
    if (prof.size() < 3 || P.size() < 2) { put(err, err_cap, "Tap one profile and the path edges to sweep it along"); return nullptr; }
    P = roundPath(P, round_r);
    std::vector<std::vector<V>> rings{prof};
    const V n0 = unit(newell(prof));
    if (std::fabs(dot(n0, unit(sub(P[1], P[0])))) < 1e-6) { put(err, err_cap, "The path runs along the profile's plane — start it across the profile"); return nullptr; }
    for (std::size_t i = 1; i < P.size(); ++i) {
        const V din = unit(sub(P[i], P[i - 1]));
        V nm = din;
        if (i + 1 < P.size()) {
            const V dout = unit(sub(P[i + 1], P[i]));
            const V s = add(din, dout);
            if (len(s) < 1e-9) { put(err, err_cap, "The path turns back on itself"); return nullptr; }
            nm = unit(s);  // the mitre plane
        }
        const double dn = dot(din, nm);
        std::vector<V> r;
        for (const V &x : rings.back()) r.push_back(add(x, mul(din, dot(sub(P[i], x), nm) / dn)));
        rings.push_back(r);
    }
    return skin(rings, err, err_cap);
}

namespace {
// the profiles as loops of N points each, turned the same way and started at matching points (ss_loft); empty on refusal
std::vector<std::vector<V>> loft_loops(const double *pts, const int *counts, int k, char *err, int err_cap, bool fours = false) {
    if (err && err_cap > 0) err[0] = 0;
    if (!pts || !counts || k < 2) { put(err, err_cap, "Tap at least two profiles, in the order the loft passes through them"); return {}; }
    std::vector<std::vector<V>> L;
    int at = 0, nmax = 0;
    bool same = true;
    for (int i = 0; i < k; ++i) {
        L.push_back(loop(pts + 3 * at, counts[i]));
        at += counts[i];
        if (L.back().size() < 3) { put(err, err_cap, "A profile needs at least 3 points"); return {}; }
        if (i && L.back().size() != L[0].size()) same = false;
        nmax = std::max(nmax, static_cast<int>(L.back().size()));
    }
    int N = same ? static_cast<int>(L[0].size()) : std::min(256, std::max(64, 4 * nmax));
    if (fours && (N % 4 || N < 12)) { N = std::max(12, (N + 3) / 4 * 4); same = false; }
    for (int i = 0; i < k; ++i) {
        // every loop turns the same way about the loft direction, then starts at the point nearest the previous loop's start
        const V dir = i + 1 < k ? sub(centroid(L[i + 1]), centroid(L[i])) : sub(centroid(L[i]), centroid(L[i - 1]));
        if (dot(newell(L[i]), dir) < 0) std::reverse(L[i].begin(), L[i].end());
        if (!same) L[i] = resample(L[i], N);
        if (i) {
            const V c0 = centroid(L[i - 1]), c1 = centroid(L[i]);
            int best = 0;
            double bd = 1e300;
            for (int s = 0; s < N; ++s) {
                double d = 0;
                for (int j = 0; j < N; ++j) d += len(sub(sub(L[i][(j + s) % N], c1), sub(L[i - 1][j], c0)));
                if (d < bd) { bd = d; best = s; }
            }
            std::rotate(L[i].begin(), L[i].begin() + best, L[i].end());
        }
    }
    return L;
}

// [S] rings per span between the loops: Catmull-Rom (smooth, 3+ loops) or straight; the last loop closes the list
std::vector<std::vector<V>> loft_spans(const std::vector<std::vector<V>> &L, int smooth, int S) {
    const int k = static_cast<int>(L.size()), N = static_cast<int>(L[0].size());
    std::vector<std::vector<V>> rings;
    for (int i = 0; i + 1 < k; ++i)
        for (int s = 0; s < S; ++s) {
            const double t = static_cast<double>(s) / S, t2 = t * t, t3 = t2 * t;
            std::vector<V> r;
            for (int j = 0; j < N; ++j) {
                const V &p0 = L[std::max(0, i - 1)][j], &p1 = L[i][j], &p2 = L[i + 1][j], &p3 = L[std::min(k - 1, i + 2)][j];
                V q{0, 0, 0};
                for (int a = 0; a < 3; ++a)
                    q[a] = smooth && k > 2 ? 0.5 * (2 * p1[a] + (-p0[a] + p2[a]) * t + (2 * p0[a] - 5 * p1[a] + 4 * p2[a] - p3[a]) * t2 +
                                                    (-p0[a] + 3 * p1[a] - 3 * p2[a] + p3[a]) * t3)
                                           : p1[a] + (p2[a] - p1[a]) * t;
                r.push_back(q);
            }
            rings.push_back(r);
        }
    rings.push_back(L.back());
    return rings;
}
}  // namespace

extern "C" ss_mesh *ss_loft(const double *pts, const int *counts, int k, int smooth, char *err, int err_cap) {
    if (err && err_cap > 0) err[0] = 0;
    const bool round = smooth & 2;
    smooth &= 1;
    const std::vector<std::vector<V>> L = loft_loops(pts, counts, k, err, err_cap, round);
    if (L.empty()) return nullptr;
    if (round) return round_skin(smooth && k > 2 ? loft_spans(L, 1, 8) : L, err, err_cap);
    if (!smooth || k == 2) return skin(L, err, err_cap);
    return skin(loft_spans(L, 1, 8), err, err_cap);
}

namespace {
// L3: every ring between the end profiles scaled about its centre, in its plane, so its far side toward the rail lies on it
void apply_rail(std::vector<std::vector<V>> &rings, const std::vector<std::vector<V>> &L, const double *rail, int m) {
    const V c0 = centroid(L.front()), ax = unit(sub(centroid(L.back()), c0));
    std::vector<std::pair<double, V>> R;
    for (int i = 0; i < m; ++i) { const V p{rail[3 * i], rail[3 * i + 1], rail[3 * i + 2]}; R.push_back({dot(sub(p, c0), ax), p}); }
    std::sort(R.begin(), R.end(), [](const auto &a, const auto &b) { return a.first < b.first; });
    auto railAt = [&](double s) {
        if (s <= R.front().first) return R.front().second;
        if (s >= R.back().first) return R.back().second;
        std::size_t i = 1; while (R[i].first < s) ++i;
        const double t = (s - R[i - 1].first) / std::max(1e-12, R[i].first - R[i - 1].first);
        return add(R[i - 1].second, mul(sub(R[i].second, R[i - 1].second), t));
    };
    for (std::size_t r = 1; r + 1 < rings.size(); ++r) {
        std::vector<V> &q = rings[r];
        const V c = centroid(q), n = unit(newell(q)), p = railAt(dot(sub(c, c0), ax));
        V u = sub(p, c); u = unit(sub(u, mul(n, dot(u, n))));
        double ext = 0;
        for (const V &x : q) ext = std::max(ext, dot(sub(x, c), u));
        const double want = dot(sub(p, c), u);
        if (ext < 1e-9 || want < 1e-9) continue;
        for (V &x : q) x = add(c, mul(sub(x, c), want / ext));
    }
}
}  // namespace

extern "C" ss_mesh *ss_loft_rail(const double *pts, const int *counts, int k, int smooth, const double *rail, int m, char *err, int err_cap) {
    if (!rail || m < 2) return ss_loft(pts, counts, k, smooth, err, err_cap);
    if (err && err_cap > 0) err[0] = 0;
    const std::vector<std::vector<V>> L = loft_loops(pts, counts, k, err, err_cap);
    if (L.empty()) return nullptr;
    std::vector<std::vector<V>> rings = loft_spans(L, smooth, 16);
    apply_rail(rings, L, rail, m);
    return skin(rings, err, err_cap);
}

extern "C" ss_mesh *ss_loft_tangent(const double *pts, const int *counts, int k, int smooth, const double *rail, int m,
                                    const double *t0, double w0, const double *t1, double w1, char *err, int err_cap) {
    if (!t0 && !t1) return ss_loft_rail(pts, counts, k, smooth, rail, m, err, err_cap);
    if (err && err_cap > 0) err[0] = 0;
    const std::vector<std::vector<V>> L = loft_loops(pts, counts, k, err, err_cap);
    if (L.empty()) return nullptr;
    const int S = 16, N = static_cast<int>(L[0].size());
    std::vector<std::vector<V>> rings = loft_spans(L, smooth, S);
    // a Hermite span at an end with a given direction: p(t) = h00 p0 + h10 m0 + h01 p1 + h11 m1 (per vertex)
    auto span = [&](int i, const V *ta, double wa, const V *tb, double wb) {
        const double ln = len(sub(centroid(L[i + 1]), centroid(L[i])));
        for (int s = 0; s <= S; ++s) {
            const double t = static_cast<double>(s) / S, t2 = t * t, t3 = t2 * t;
            const double h00 = 2 * t3 - 3 * t2 + 1, h10 = t3 - 2 * t2 + t, h01 = -2 * t3 + 3 * t2, h11 = t3 - t2;
            for (int j = 0; j < N; ++j) {
                const V &p0 = L[i][j], &p1 = L[i + 1][j];
                const V chord = sub(p1, p0);
                const V m0 = ta ? mul(*ta, wa * ln) : (i > 0 && smooth ? mul(sub(p1, L[i - 1][j]), 0.5) : chord);
                const V m1 = tb ? mul(*tb, wb * ln) : (i + 2 < static_cast<int>(L.size()) && smooth ? mul(sub(L[i + 2][j], p0), 0.5) : chord);
                rings[static_cast<std::size_t>(i) * S + s][j] = add(add(mul(p0, h00), mul(m0, h10)), add(mul(p1, h01), mul(m1, h11)));
            }
        }
    };
    const int last = static_cast<int>(L.size()) - 2;
    V a0{0, 0, 0}, a1{0, 0, 0};
    if (t0) a0 = unit(V{t0[0], t0[1], t0[2]});
    if (t1) a1 = unit(V{t1[0], t1[1], t1[2]});
    if (last == 0) span(0, t0 ? &a0 : nullptr, w0, t1 ? &a1 : nullptr, w1);
    else { if (t0) span(0, &a0, w0, nullptr, 0); if (t1) span(last, nullptr, 0, &a1, w1); }
    if (rail && m >= 2) apply_rail(rings, L, rail, m);
    return skin(rings, err, err_cap);
}
