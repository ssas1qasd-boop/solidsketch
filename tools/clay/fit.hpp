// Host fitter for docs/CLAY.md: where a cage's points go so that its smooth body lies on a target. Nothing but the
// standard library and the app's own cage code (sscore/src/clay_geom.hpp), so what is solved here is what the app builds.
#pragma once
#include "../../sscore/src/clay_geom.hpp"
#include <algorithm>
#include <cstdio>
#include <fstream>
#include <iostream>
#include <sstream>
#include <thread>

namespace fit {
using namespace clay;
using Tri = std::array<V3, 3>;

inline V3 closest(const Tri &t, const V3 &p) {  // on a triangle (Ericson)
    const V3 a = t[0], b = t[1], c = t[2], ab = b - a, ac = c - a, ap = p - a;
    const double d1 = dot(ab, ap), d2 = dot(ac, ap);
    if (d1 <= 0 && d2 <= 0) return a;
    const V3 bp = p - b; const double d3 = dot(ab, bp), d4 = dot(ac, bp);
    if (d3 >= 0 && d4 <= d3) return b;
    const double vc = d1 * d4 - d3 * d2;
    if (vc <= 0 && d1 >= 0 && d3 <= 0) return a + ab * (d1 / (d1 - d3));
    const V3 cp = p - c; const double d5 = dot(ab, cp), d6 = dot(ac, cp);
    if (d6 >= 0 && d5 <= d6) return c;
    const double vb = d5 * d2 - d1 * d6;
    if (vb <= 0 && d2 >= 0 && d6 <= 0) return a + ac * (d2 / (d2 - d6));
    const double va = d3 * d6 - d5 * d4;
    if (va <= 0 && d4 - d3 >= 0 && d5 - d6 >= 0) return b + (c - b) * ((d4 - d3) / ((d4 - d3) + (d5 - d6)));
    const double k = 1 / (va + vb + vc);
    return a + ab * (vb * k) + ac * (vc * k);
}

/** Triangles in a tree of boxes: the nearest place on them to a point. */
struct Tree {
    std::vector<Tri> t; std::vector<V3> n;
    struct Node { double b[6]; int l = -1, r = -1, a = 0, z = 0; };
    std::vector<Node> nodes; std::vector<int> id;
    explicit Tree(std::vector<Tri> tris) : t(std::move(tris)) {
        std::vector<Tri> keep;
        for (const Tri &x : t) if (norm(cross(x[1] - x[0], x[2] - x[0])) > 1e-12) keep.push_back(x);
        t = std::move(keep);
        for (const Tri &x : t) n.push_back(unit(cross(x[1] - x[0], x[2] - x[0])));
        id.resize(t.size());
        for (std::size_t i = 0; i < t.size(); ++i) id[i] = int(i);
        if (!t.empty()) make(0, int(t.size()));
    }
    int make(int a, int z) {
        const int me = int(nodes.size()); nodes.push_back({});
        Node q; q.a = a; q.z = z;
        for (int d = 0; d < 3; ++d) { q.b[d] = 1e300; q.b[3 + d] = -1e300; }
        for (int i = a; i < z; ++i) for (const V3 &p : t[id[i]]) for (int d = 0; d < 3; ++d) { q.b[d] = std::min(q.b[d], p[d]); q.b[3 + d] = std::max(q.b[3 + d], p[d]); }
        if (z - a > 8) {
            int d = 0; for (int e = 1; e < 3; ++e) if (q.b[3 + e] - q.b[e] > q.b[3 + d] - q.b[d]) d = e;
            const int m = (a + z) / 2;
            std::nth_element(id.begin() + a, id.begin() + m, id.begin() + z, [&](int i, int j) { return t[i][0][d] + t[i][1][d] + t[i][2][d] < t[j][0][d] + t[j][1][d] + t[j][2][d]; });
            q.l = make(a, m); q.r = make(m, z);
        }
        nodes[me] = q;
        return me;
    }
    static double far(const Node &q, const V3 &p) { double s = 0; for (int d = 0; d < 3; ++d) { const double e = std::max({q.b[d] - p[d], 0.0, p[d] - q.b[3 + d]}); s += e * e; } return s; }
    struct Hit { V3 p{0, 0, 0}, n{0, 0, 0}; double d = 1e300; int tri = -1; };
    /** The nearest place whose side looks the same way as [w] (its cosine at least [cos]); w = 0: any. */
    Hit near(const V3 &p, const V3 &w = {0, 0, 0}, double cos = -2) const {
        Hit h; double best = 1e300;
        int st[128], k = 0; st[k++] = 0;
        while (k) {
            const Node &q = nodes[st[--k]];
            if (far(q, p) >= best) continue;
            if (q.l < 0) { for (int i = q.a; i < q.z; ++i) { if (dot(n[id[i]], w) < cos) continue; const V3 c = closest(t[id[i]], p); const V3 e = p - c; const double d = dot(e, e); if (d < best) { best = d; h.p = c; h.n = n[id[i]]; h.tri = id[i]; } } }
            else { const bool l = far(nodes[q.l], p) < far(nodes[q.r], p); st[k++] = l ? q.r : q.l; st[k++] = l ? q.l : q.r; }
        }
        h.d = std::sqrt(best);
        return h;
    }
};

/** One line per triangle, nine numbers. */
inline std::vector<Tri> read(const std::string &file) {
    std::ifstream f(file); std::vector<Tri> t; Tri x;
    while (f >> x[0][0]) { for (int i = 1; i < 9; ++i) f >> x[i / 3][i % 3]; t.push_back(x); }
    if (t.empty()) { std::cerr << "no triangles in " << file << "\n"; std::exit(1); }
    return t;
}

template <class F> void parallel(int n, F f) {
    const int k = std::max(1u, std::thread::hardware_concurrency());
    std::vector<std::thread> w;
    for (int c = 0; c < k; ++c) w.emplace_back([=] { for (int i = c; i < n; i += k) f(i); });
    for (auto &x : w) x.join();
}

/** The smooth body as a matrix: point i of the body = sum of w x cage point. */
struct Smooth {
    std::vector<std::vector<std::pair<int, double>>> row;
    std::vector<std::vector<int>> f;
    int nv = 0;
    Smooth(const Cage &c, int level) : nv(int(c.v.size())) {
        const auto run = [&](const std::vector<V3> &v) {
            clay::Surface s; s.v = v; s.f = c.f;
            for (const auto &[e, k] : c.crease) s.crease[clay::key(e.first, e.second)] = k;
            for (int i = 0; i < level; ++i) s = clay::step(s);
            return s;
        };
        const clay::Surface base = run(c.v);
        f = base.f;
        const int n = int(base.v.size()), m = (nv + 2) / 3;
        std::vector<std::vector<std::array<double, 4>>> got(m);
        parallel(m, [&](int b) {
            std::vector<V3> v(nv, V3{0, 0, 0});
            for (int d = 0; d < 3; ++d) if (3 * b + d < nv) v[3 * b + d][d] = 1;
            const clay::Surface s = run(v);
            for (int i = 0; i < n; ++i) for (int d = 0; d < 3; ++d) if (s.v[i][d] != 0) got[b].push_back({double(i), double(3 * b + d), s.v[i][d], 0});
        });
        row.resize(n);
        for (const auto &g : got) for (const auto &x : g) row[int(x[0])].push_back({int(x[1]), x[2]});
    }
    std::vector<V3> at(const std::vector<V3> &c) const {
        std::vector<V3> o(row.size(), V3{0, 0, 0});
        for (std::size_t i = 0; i < row.size(); ++i) for (const auto &[p, w] : row[i]) o[i] = o[i] + c[p] * w;
        return o;
    }
    std::vector<V3> normals(const std::vector<V3> &v) const {
        std::vector<V3> n(v.size(), V3{0, 0, 0});
        for (const auto &q : f) { V3 s{0, 0, 0}; for (std::size_t k = 0; k < q.size(); ++k) s = s + cross(v[q[k]], v[q[(k + 1) % q.size()]]); for (int p : q) n[p] = n[p] + s; }
        for (V3 &x : n) x = unit(x);
        return n;
    }
    std::vector<Tri> tris(const std::vector<V3> &v) const {
        std::vector<Tri> t;
        for (const auto &q : f) for (std::size_t k = 1; k + 1 < q.size(); ++k) t.push_back({v[q[0]], v[q[k]], v[q[k + 1]]});
        return t;
    }
};

/** One wish: along direction n (or all three ways when free is false) the mix of cage points comes to q. */
struct Wish { std::vector<std::pair<int, double>> w; V3 n, q; double k; bool plane; };

/** Least squares over all wishes, by conjugate gradients from where the points are. */
inline void solve(std::vector<V3> &x, const std::vector<Wish> &ws, int steps) {
    const std::size_t n = x.size();
    const auto normal = [&](const std::vector<V3> &p, bool rhs) {
        std::vector<V3> o(n, V3{0, 0, 0});
        for (const Wish &w : ws) {
            V3 a{0, 0, 0};
            for (const auto &[i, k] : w.w) a = a + p[i] * k;
            V3 r = rhs ? w.q - a : a;
            r = w.plane ? w.n * (dot(w.n, r) * w.k) : r * w.k;
            for (const auto &[i, k] : w.w) o[i] = o[i] + r * k;
        }
        return o;
    };
    const auto ip = [](const std::vector<V3> &a, const std::vector<V3> &b) { double s = 0; for (std::size_t i = 0; i < a.size(); ++i) s += dot(a[i], b[i]); return s; };
    std::vector<V3> r = normal(x, true), p = r;
    double rr = ip(r, r); const double first = rr;
    for (int s = 0; s < steps && rr > first * 1e-12 && rr > 1e-18; ++s) {
        const std::vector<V3> a = normal(p, false);
        const double al = rr / std::max(1e-300, ip(p, a));
        for (std::size_t i = 0; i < n; ++i) { x[i] = x[i] + p[i] * al; r[i] = r[i] - a[i] * al; }
        const double q = ip(r, r), be = q / rr; rr = q;
        for (std::size_t i = 0; i < n; ++i) p[i] = r[i] + p[i] * be;
    }
}

struct Report { double mean, p95, worst; V3 where; };
inline Report far(const std::vector<V3> &p, const Tree &t) {
    std::vector<double> d(p.size());
    parallel(int(p.size()), [&](int i) { d[i] = t.near(p[i]).d; });
    Report r{0, 0, 0, {0, 0, 0}};
    for (std::size_t i = 0; i < d.size(); ++i) { r.mean += d[i] / double(d.size()); if (d[i] > r.worst) { r.worst = d[i]; r.where = p[i]; } }
    std::nth_element(d.begin(), d.begin() + std::ptrdiff_t(d.size() * 0.95), d.end());
    r.p95 = d[std::size_t(d.size() * 0.95)];
    return r;
}
/** Places all over the triangles, about [gap] mm apart. */
inline std::vector<V3> spread(const std::vector<Tri> &t, double gap) {
    std::vector<V3> o;
    for (const Tri &x : t) {
        const double l = std::max({norm(x[1] - x[0]), norm(x[2] - x[0]), norm(x[2] - x[1])});
        const int n = std::max(1, int(std::ceil(l / gap)));
        for (int i = 0; i < n; ++i) for (int j = 0; i + j < n; ++j) o.push_back(x[0] + (x[1] - x[0]) * ((i + 1.0 / 3) / n) + (x[2] - x[0]) * ((j + 1.0 / 3) / n));
    }
    return o;
}
} // namespace fit
