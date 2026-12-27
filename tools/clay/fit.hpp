// Host fitter for docs/CLAY.md: where a cage's points go so that its smooth body lies on a target. Nothing but the
// standard library and the app's own cage code (sscore/src/clay_geom.hpp), so what is solved here is what the app builds.
#pragma once
#include <functional>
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
    std::vector<int> sharp;  // how many sharp edges meet at each point of the body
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
        sharp.assign(n, 0);
        for (const auto &[e, k] : base.crease) if (k > 0) { ++sharp[int(e >> 32)]; ++sharp[int(e & 0xffffffffu)]; }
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

/** The target's own sharp edges and corners. */
struct Sharp {
    std::vector<std::pair<V3, V3>> e; std::vector<V3> corner, end;  // end: where a sharp edge fades out into the round
    explicit Sharp(const std::vector<Tri> &t, double deg = 35, double least = 0) {  // least: a run of sharp edges shorter than this is only a wrinkle
        using K = std::array<long long, 3>;
        const auto k = [](const V3 &p) { return K{std::llround(p[0] * 1e4), std::llround(p[1] * 1e4), std::llround(p[2] * 1e4)}; };
        std::map<std::pair<K, K>, std::vector<std::pair<V3, std::pair<V3, V3>>>> at;
        for (const Tri &x : t) { const V3 n = unit(cross(x[1] - x[0], x[2] - x[0])); if (norm(n) < .5) continue; for (int i = 0; i < 3; ++i) { K a = k(x[i]), b = k(x[(i + 1) % 3]); if (a != b) at[a < b ? std::pair{a, b} : std::pair{b, a}].push_back({n, {x[i], x[(i + 1) % 3]}}); } }
        std::map<K, std::pair<int, V3>> ends; const double c = std::cos(deg / 57.29578);
        std::map<K, K> up; const auto root = [&](K a) { while (up.count(a) && up[a] != a) a = up[a]; return a; };
        const auto is = [&](const auto &l) { return l.size() == 2 && dot(l[0].first, l[1].first) < c; };
        for (const auto &[q, l] : at) if (is(l)) { const K a = root(q.first), b = root(q.second); if (a != b) up[a] = b; }
        std::map<K, double> run; for (const auto &[q, l] : at) if (is(l)) run[root(q.first)] += norm(l[0].second.first - l[0].second.second);
        for (const auto &[q, l] : at) if (is(l) && run[root(q.first)] >= least) { e.push_back(l[0].second); for (const V3 &p : {l[0].second.first, l[0].second.second}) { auto &z = ends[k(p)]; ++z.first; z.second = p; } }
        for (const auto &[q, z] : ends) { if (z.first > 2) corner.push_back(z.second); if (z.first == 1) end.push_back(z.second); }
    }
    /** The place on a sharp edge for [p], or false: none within [reach], or past the end of one (it must not gather there). */
    bool place(const V3 &p, bool at_corner, double reach, V3 &q) const {
        if (at_corner && !corner.empty()) { q = near(p, true); if (norm(q - p) < reach) return true; }
        q = near(p, false); if (norm(q - p) >= reach) return false;
        for (const V3 &x : end) if (norm(x - q) < 1e-6) return false;
        return true;
    }
    V3 near(const V3 &p, bool at_corner) const {
        double b = 1e300; V3 o = p;
        if (at_corner) { for (const V3 &q : corner) { const double d = norm(q - p); if (d < b) { b = d; o = q; } } return o; }
        for (const auto &[x, y] : e) { const V3 u = y - x; const double k = std::clamp(dot(p - x, u) / std::max(1e-300, dot(u, u)), 0.0, 1.0); const V3 q = x + u * k; const double d = norm(q - p); if (d < b) { b = d; o = q; } }
        return o;
    }
};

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

namespace fit {
/** Each point's twin across y = 0, at most 1e-3 mm off; -1: none. */
inline std::vector<int> twins(const std::vector<V3> &v) {
    std::vector<int> t(v.size(), -1);
    for (std::size_t i = 0; i < v.size(); ++i) { double b = 1e-3; for (std::size_t j = 0; j < v.size(); ++j) { const double d = norm(v[j] - V3{v[i][0], -v[i][1], v[i][2]}); if (d < b) { b = d; t[i] = int(j); } } }
    return t;
}
struct Plan { int rounds = 40, level = 2; double even = 0.02, even0 = 50, gap = 6; bool mirror = true; double cos = 0.2; double least = 0, edge = 4, reach = 3, hold = 0.03, deg = 35, push = 0; std::vector<std::pair<V3, V3>> flat; std::function<double(const V3 &)> size; };  // push: places more than this far off count for more, round after round; flat: planes (point, normal), what lies on one stays on it; size: how far apart the points should stand there, next to elsewhere (none: the same everywhere)

/** The cage's points moved until its smooth body lies on the target: every place of the body to the nearest place of the
 *  target and the other way round, with the lines kept even (strongly at first, then less and less). */
inline void onto(Cage &c, const Tree &tgt, const Plan &o) {
    const Smooth S(c, o.level);
    const int nv = int(c.v.size());
    std::vector<int> twin(nv, -1);
    if (o.mirror) {
        twin = twins(c.v);
        if (std::count(twin.begin(), twin.end(), -1)) std::cerr << "not the same on both sides\n";
    }
    std::vector<std::vector<int>> nb(nv);
    for (const auto &f : c.f) for (std::size_t k = 0; k < f.size(); ++k) nb[f[k]].push_back(f[(k + 1) % f.size()]);
    std::vector<char> sharp(nv, 0);
    for (const auto &[e, s] : c.crease) if (s > 0) sharp[e.first] = sharp[e.second] = 1;
    std::vector<std::vector<int>> along(nv);
    for (const auto &[e, s] : c.crease) if (s > 0) { along[e.first].push_back(e.second); along[e.second].push_back(e.first); }
    const std::vector<V3> samples = spread(tgt.t, o.gap);
    const Sharp edges(c.crease.empty() ? std::vector<Tri>{} : tgt.t, o.deg, o.least);
    std::vector<int> corner;
    for (const auto &q : S.f) for (std::size_t k = 1; k + 1 < q.size(); ++k) { corner.push_back(q[0]); corner.push_back(q[k]); corner.push_back(q[k + 1]); }
    std::vector<V3> x = c.v;
    const auto heavy = [&](double d) { return o.push > 0 ? std::min(60.0, 1 + d * d / (o.push * o.push)) : 1.0; };
    std::vector<int> on(nv, -1);
    for (int i = 0; i < nv; ++i) for (std::size_t k = 0; k < o.flat.size(); ++k) if (std::fabs(dot(c.v[i] - o.flat[k].first, o.flat[k].second)) < 2e-3) on[i] = int(k);
    for (int r = 0; r < o.rounds; ++r) {
        const std::vector<V3> s = S.at(x), n = S.normals(s);
        std::vector<Wish> w(s.size());
        std::vector<std::pair<bool, V3>> rim(s.size(), {false, {}});  // sharp in both: edge to edge; sharp here, round there: like any other place
        if (!edges.e.empty()) parallel(int(s.size()), [&](int i) { if (S.sharp[i] > 1) rim[i].first = edges.place(s[i], S.sharp[i] > 2, o.reach, rim[i].second); });
        const double cs = r < o.rounds / 5 ? -0.2 : o.cos;
        parallel(int(s.size()), [&](int i) {
            auto h = tgt.near(s[i], n[i], cs);
            const auto any = tgt.near(s[i]);
            if (h.tri < 0 || h.d > 2 * any.d + o.reach) h = any;
            w[i] = {S.row[i], h.d > 2 ? unit(s[i] - h.p) : h.n, h.p, rim[i].first ? 0.0 : heavy(h.d), true};
        });
        std::vector<Tri> mt; std::vector<int> cn;
        for (std::size_t i = 0; i < corner.size(); i += 3) { const Tri t{s[corner[i]], s[corner[i + 1]], s[corner[i + 2]]}; if (norm(cross(t[1] - t[0], t[2] - t[0])) > 1e-12) { mt.push_back(t); cn.insert(cn.end(), {corner[i], corner[i + 1], corner[i + 2]}); } }
        const Tree me(std::move(mt));
        std::vector<Wish> back(samples.size());
        parallel(int(samples.size()), [&](int i) {
            const auto h = me.near(samples[i]);
            const Tri &t = me.t[h.tri]; const V3 N = cross(t[1] - t[0], t[2] - t[0]); const double A = dot(N, N);
            double l[3] = {dot(cross(t[2] - t[1], h.p - t[1]), N) / A, dot(cross(t[0] - t[2], h.p - t[2]), N) / A, 0}; l[2] = 1 - l[0] - l[1];
            { double z = 0; for (double &q : l) { q = std::isfinite(q) ? std::clamp(q, 0.0, 1.0) : 0; z += q; } if (z < 0.5) { l[0] = l[1] = l[2] = 1.0 / 3; z = 1; } for (double &q : l) q /= z; }
            std::map<int, double> m;
            for (int k = 0; k < 3; ++k) for (const auto &[p, q] : S.row[cn[3 * h.tri + k]]) m[p] += q * l[k];
            back[i] = {{m.begin(), m.end()}, h.d > 1e-9 ? unit(samples[i] - h.p) : h.n, samples[i], 0.5 * heavy(h.d) * double(s.size()) / double(samples.size()), true};
        });
        w.insert(w.end(), back.begin(), back.end());
        const double k = o.even * std::max(1.0, o.even0 * std::pow(0.8, r)) * double(s.size()) / nv;
        for (int i = 0; i < nv; ++i) {
            const std::vector<int> &near = along[i].size() == 2 ? along[i] : nb[i];
            Wish q{{{i, 1.0}}, {0, 0, 0}, {0, 0, 0}, along[i].size() > 2 || along[i].size() == 1 ? 0.0 : k, false};
            std::vector<double> g; double all = 0;
            for (int j : near) { g.push_back(o.size ? 1 / o.size((x[i] + x[j]) * 0.5) : 1); all += g.back(); }
            for (std::size_t j = 0; j < near.size(); ++j) q.w.push_back({near[j], -g[j] / all});
            w.push_back(std::move(q));
        }
        const double hold = o.hold * double(s.size()) / nv;  // no point slides far in one round
        for (int i = 0; i < nv; ++i) w.push_back({{{i, 1.0}}, {0, 0, 0}, x[i], hold, false});
        for (std::size_t i = 0; i < s.size(); ++i) if (rim[i].first) w.push_back({S.row[i], {0, 0, 0}, rim[i].second, o.edge, false});
        solve(x, w, 60);
        for (int i = 0; i < nv; ++i) if (on[i] >= 0) { const auto &[p, n] = o.flat[on[i]]; x[i] = x[i] - n * dot(x[i] - p, n); }
        for (int i = 0; i < nv; ++i) if (twin[i] >= i) {
            V3 b = x[twin[i]]; b[1] = -b[1];
            V3 m = (x[i] + b) * 0.5; if (twin[i] == i) m[1] = 0;
            x[i] = m; m[1] = -m[1]; x[twin[i]] = m;
        }
    }
    c.v = x;
}

inline std::string say(const Cage &c, const Tree &tgt, int level = 3) {
    const clay::Triangles T = clay::surface(c, level);
    std::vector<Tri> t; for (const auto &q : T.t) t.push_back({T.v[q[0]], T.v[q[1]], T.v[q[2]]});
    const Tree body(t);
    const Report a = far(T.v, tgt), b = far(spread(tgt.t, 2), body);
    double skew = 0, ratio = 0; int n = 0;
    for (const auto &f : c.f) if (f.size() == 4) {
        double lo = 1e300, hi = 0;
        for (int k = 0; k < 4; ++k) { const V3 p = c.v[f[(k + 1) % 4]] - c.v[f[k]], q = c.v[f[(k + 3) % 4]] - c.v[f[k]]; skew += std::fabs(std::acos(std::clamp(dot(unit(p), unit(q)), -1.0, 1.0)) * 57.29578 - 90) / 4; lo = std::min(lo, norm(p)); hi = std::max(hi, norm(p)); }
        ratio += hi / std::max(lo, 1e-9); ++n;
    }
    char s[400];
    std::snprintf(s, sizeof s, "%zu points %zu faces | body to target mean %.3f p95 %.3f worst %.3f (%.0f %.0f %.0f) | target to body mean %.3f p95 %.3f worst %.3f (%.0f %.0f %.0f) | off square %.1f, long/short %.2f",
                  c.v.size(), c.f.size(), a.mean, a.p95, a.worst, a.where[0], a.where[1], a.where[2], b.mean, b.p95, b.worst, b.where[0], b.where[1], b.where[2], skew / n, ratio / n);
    return s;
}
} // namespace fit
