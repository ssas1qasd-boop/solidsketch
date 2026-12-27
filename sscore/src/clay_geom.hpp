// Clay (docs/CLAY.md, owner 2026-12-27): the geometry without Manifold or CGAL, so it builds and is tested on its own.
//  - a control cage (3ds Max Editable Poly): points, polygon faces, edges with a crease; extrude, inset, ring, divide;
//    the shown body is its Catmull-Clark surface (3ds Max TurboSmooth) with semi-sharp creases;
//  - the lattice on a part of a body: a triangle mesh refined only where a region box touches it, and moved with a
//    weight that is 1 inside, falls smoothly to 0 at the region's border and is exactly 0 outside.
// Every function throws std::runtime_error with a message for the person when it cannot do what was asked.
#pragma once

#include <algorithm>
#include <array>
#include <cmath>
#include <cstddef>
#include <cstdint>
#include <map>
#include <set>
#include <stdexcept>
#include <unordered_map>
#include <utility>
#include <vector>

namespace clay {

using V3 = std::array<double, 3>;
inline V3 operator+(const V3 &a, const V3 &b) { return {a[0] + b[0], a[1] + b[1], a[2] + b[2]}; }
inline V3 operator-(const V3 &a, const V3 &b) { return {a[0] - b[0], a[1] - b[1], a[2] - b[2]}; }
inline V3 operator*(const V3 &a, double k) { return {a[0] * k, a[1] * k, a[2] * k}; }
inline double dot(const V3 &a, const V3 &b) { return a[0] * b[0] + a[1] * b[1] + a[2] * b[2]; }
inline V3 cross(const V3 &a, const V3 &b) { return {a[1] * b[2] - a[2] * b[1], a[2] * b[0] - a[0] * b[2], a[0] * b[1] - a[1] * b[0]}; }
inline double norm(const V3 &a) { return std::sqrt(dot(a, a)); }
inline V3 unit(const V3 &a) { const double l = norm(a); return l > 1e-300 ? a * (1 / l) : V3{0, 0, 0}; }

[[noreturn]] inline void refuse(const char *s) { throw std::runtime_error(s); }

using Edge = std::pair<int, int>;  // smaller point number first
inline Edge edge(int a, int b) { return a < b ? Edge{a, b} : Edge{b, a}; }

constexpr int kMaxCage = 20000;   // cage points
constexpr int kMaxTris = 400000;  // triangles of the shown body
constexpr double kSharp = 10;     // a crease this strong stays sharp at every level

struct Cage {
    std::vector<V3> v;
    std::vector<std::vector<int>> f;   // each face's points, counter-clockwise from outside
    std::map<Edge, double> crease;     // sharpness > 0
};

// [nv, nf, nc, x y z ..., (size, points ...) ..., (a, b, sharpness) ...]
inline std::vector<double> pack(const Cage &c) {
    std::vector<double> d{double(c.v.size()), double(c.f.size()), double(c.crease.size())};
    for (const V3 &p : c.v) d.insert(d.end(), p.begin(), p.end());
    for (const auto &f : c.f) { d.push_back(double(f.size())); for (int i : f) d.push_back(i); }
    for (const auto &[e, s] : c.crease) { d.push_back(e.first); d.push_back(e.second); d.push_back(s); }
    return d;
}

// Closed, every edge between exactly two faces that run along it in opposite directions.
inline void check(const Cage &c) {
    std::set<Edge> dir;  // directed here: first -> second
    std::vector<char> used(c.v.size(), 0);
    for (const auto &f : c.f) {
        if (f.size() < 3) refuse("A face needs three points");
        for (std::size_t i = 0; i < f.size(); ++i) {
            const int a = f[i], b = f[(i + 1) % f.size()];
            if (a < 0 || b < 0 || a >= int(c.v.size()) || b >= int(c.v.size()) || a == b) refuse("Bad cage");
            if (!dir.insert({a, b}).second) refuse("The cage would touch itself along an edge");
            used[a] = 1;
        }
    }
    for (const Edge &e : dir) if (!dir.count({e.second, e.first})) refuse("The cage is not closed");
    for (char u : used) if (!u) refuse("Bad cage");
    for (const V3 &p : c.v) for (double x : p) if (!std::isfinite(x)) refuse("Bad cage");
}

inline Cage unpack(const double *d, std::size_t n) {
    if (!d || n < 3) refuse("No cage");
    const auto whole = [&](std::size_t i) { if (i >= n || !(d[i] >= 0) || d[i] > 1e7 || d[i] != std::floor(d[i])) refuse("Bad cage"); return static_cast<std::size_t>(d[i]); };
    const std::size_t nv = whole(0), nf = whole(1), nc = whole(2);
    if (nv < 4 || nv > kMaxCage || nf < 4) refuse("Bad cage");
    Cage c;
    std::size_t k = 3;
    if (k + 3 * nv > n) refuse("Bad cage");
    for (std::size_t i = 0; i < nv; ++i, k += 3) c.v.push_back({d[k], d[k + 1], d[k + 2]});
    for (std::size_t i = 0; i < nf; ++i) {
        const std::size_t m = whole(k++);
        std::vector<int> f;
        for (std::size_t j = 0; j < m; ++j) f.push_back(static_cast<int>(whole(k++)));
        c.f.push_back(std::move(f));
    }
    for (std::size_t i = 0; i < nc; ++i, k += 3) {
        const int a = static_cast<int>(whole(k)), b = static_cast<int>(whole(k + 1));
        if (k + 2 >= n || !std::isfinite(d[k + 2])) refuse("Bad cage");
        if (d[k + 2] > 0) c.crease[edge(a, b)] = d[k + 2];
    }
    if (k != n) refuse("Bad cage");
    check(c);
    return c;
}

// ---- the starting solids ----

// A box of nx x ny x nz faces a side; put(i, j, k) places grid point (i, j, k).
template <class Put> Cage grid(int nx, int ny, int nz, Put put) {
    if (nx < 1 || ny < 1 || nz < 1 || nx > 200 || ny > 200 || nz > 200) refuse("Type 1 to 200 parts a side");
    Cage c;
    std::map<std::array<int, 3>, int> id;
    const auto at = [&](int i, int j, int k) {
        const auto [it, fresh] = id.insert({{i, j, k}, int(c.v.size())});
        if (fresh) c.v.push_back(put(i, j, k));
        return it->second;
    };
    // written in braces: points are numbered in the order they are written, whatever the compiler (arguments of a call have no order)
    for (int j = 0; j < ny; ++j) for (int i = 0; i < nx; ++i) {
        c.f.push_back({at(i, j, 0), at(i, j + 1, 0), at(i + 1, j + 1, 0), at(i + 1, j, 0)});
        c.f.push_back({at(i, j, nz), at(i + 1, j, nz), at(i + 1, j + 1, nz), at(i, j + 1, nz)});
    }
    for (int k = 0; k < nz; ++k) for (int i = 0; i < nx; ++i) {
        c.f.push_back({at(i, 0, k), at(i + 1, 0, k), at(i + 1, 0, k + 1), at(i, 0, k + 1)});
        c.f.push_back({at(i, ny, k), at(i, ny, k + 1), at(i + 1, ny, k + 1), at(i + 1, ny, k)});
    }
    for (int k = 0; k < nz; ++k) for (int j = 0; j < ny; ++j) {
        c.f.push_back({at(0, j, k), at(0, j, k + 1), at(0, j + 1, k + 1), at(0, j + 1, k)});
        c.f.push_back({at(nx, j, k), at(nx, j + 1, k), at(nx, j + 1, k + 1), at(nx, j, k + 1)});
    }
    if (int(c.v.size()) > kMaxCage) refuse("Too many control points");
    return c;
}

inline Cage box(const double b[6], int nx, int ny, int nz) {
    for (int d = 0; d < 3; ++d) if (!(b[3 + d] - b[d] > 1e-9)) refuse("The box needs a size");
    return grid(nx, ny, nz, [&](int i, int j, int k) {
        return V3{b[0] + (b[3] - b[0]) * i / nx, b[1] + (b[4] - b[1]) * j / ny, b[2] + (b[5] - b[2]) * k / nz};
    });
}

struct Surface;
inline void fit_ball(Cage &c, const double b[6]);

// A ball (ellipsoid) from a box of n faces a side: its smooth surface fills the box b.
inline Cage ball(const double b[6], int n) {
    const V3 m{(b[0] + b[3]) / 2, (b[1] + b[4]) / 2, (b[2] + b[5]) / 2}, r{(b[3] - b[0]) / 2, (b[4] - b[1]) / 2, (b[5] - b[2]) / 2};
    for (double x : r) if (!(x > 1e-9)) refuse("The ball needs a size");
    n = std::max(2, n);
    Cage c = grid(n, n, n, [&](int i, int j, int k) {
        const auto t = [&](int q) { return std::tan((2.0 * q / n - 1) * std::atan(1.0)); };
        const V3 u = unit({t(i), t(j), t(k)});
        return V3{m[0] + r[0] * u[0], m[1] + r[1] * u[1], m[2] + r[2] * u[2]};
    });
    fit_ball(c, b);
    return c;
}

// A cylinder: base centre o, axis z (its length = the height), radius vector x; sides round it, rings along it.
inline Cage cylinder(const double o[3], const double z[3], const double x[3], int sides, int rings) {
    if (sides < 3 || sides > 200 || rings < 1 || rings > 200) refuse("Type 3 to 200 sides");
    const V3 O{o[0], o[1], o[2]}, Z{z[0], z[1], z[2]};
    V3 X{x[0], x[1], x[2]};
    X = X - Z * (dot(X, Z) / std::max(1e-300, dot(Z, Z)));
    const double r = norm(X);
    if (!(r > 1e-9) || !(norm(Z) > 1e-9)) refuse("The cylinder needs a size");
    const V3 Y = unit(cross(Z, X)) * r;
    Cage c;
    for (int k = 0; k <= rings; ++k) for (int i = 0; i < sides; ++i) {
        const double t = 8 * std::atan(1.0) * i / sides;
        c.v.push_back(O + Z * (double(k) / rings) + X * std::cos(t) + Y * std::sin(t));
    }
    std::vector<int> lo, hi;
    for (int i = 0; i < sides; ++i) { lo.push_back(sides - 1 - i); hi.push_back(rings * sides + i); }
    for (int k = 0; k < rings; ++k) for (int i = 0; i < sides; ++i) {
        const int a = k * sides + i, b = k * sides + (i + 1) % sides;
        c.f.push_back({a, b, b + sides, a + sides});
    }
    c.f.push_back(lo); c.f.push_back(hi);
    return c;
}

// A triangle mesh as a cage: neighbouring triangles in one plane joined two by two where they make a convex quad.
inline Cage from_triangles(const std::vector<V3> &p, const std::vector<std::array<int, 3>> &t) {
    if (int(p.size()) > kMaxCage) refuse("This body has too many points for a cage · use Box or Ball round it");
    Cage c;
    c.v = p;
    std::map<Edge, std::vector<int>> of;
    for (std::size_t i = 0; i < t.size(); ++i) for (int k = 0; k < 3; ++k) of[edge(t[i][k], t[i][(k + 1) % 3])].push_back(int(i));
    struct Join { double bad; int a, b; std::array<int, 4> q; };
    std::vector<Join> js;
    for (const auto &[e, ts] : of) {
        if (ts.size() != 2) refuse("This body touches itself · use Box or Ball round it");
        const auto &A = t[ts[0]], &B = t[ts[1]];
        int k = 0; while (edge(A[k], A[(k + 1) % 3]) != e) ++k;
        int other = B[0] + B[1] + B[2] - e.first - e.second;
        const std::array<int, 4> q{A[k], other, A[(k + 1) % 3], A[(k + 2) % 3]};
        const V3 na = unit(cross(p[A[1]] - p[A[0]], p[A[2]] - p[A[0]])), nb = unit(cross(p[B[1]] - p[B[0]], p[B[2]] - p[B[0]]));
        if (dot(na, nb) < 0.985) continue;
        double worst = 0;  // how far its corners are from square; convex only
        bool convex = true;
        for (int i = 0; i < 4; ++i) {
            const V3 u = unit(p[q[(i + 3) % 4]] - p[q[i]]), w = unit(p[q[(i + 1) % 4]] - p[q[i]]);
            if (dot(cross(w, u), na) < 0.05) convex = false;
            worst = std::max(worst, std::fabs(dot(u, w)));
        }
        if (convex) js.push_back({worst + 2 * (1 - dot(na, nb)), ts[0], ts[1], q});
    }
    std::stable_sort(js.begin(), js.end(), [](const Join &a, const Join &b) { return a.bad < b.bad; });
    std::vector<char> done(t.size(), 0);
    for (const Join &j : js) if (!done[j.a] && !done[j.b]) { done[j.a] = done[j.b] = 1; c.f.push_back({j.q[0], j.q[1], j.q[2], j.q[3]}); }
    for (std::size_t i = 0; i < t.size(); ++i) if (!done[i]) c.f.push_back({t[i][0], t[i][1], t[i][2]});
    check(c);
    return c;
}

// ---- edits ----

inline V3 face_normal(const Cage &c, const std::vector<int> &f) {  // Newell, length = twice the area
    V3 n{0, 0, 0};
    for (std::size_t i = 0; i < f.size(); ++i) n = n + cross(c.v[f[i]], c.v[f[(i + 1) % f.size()]]);
    return n;
}
inline V3 face_centre(const Cage &c, const std::vector<int> &f) {
    V3 m{0, 0, 0};
    for (int i : f) m = m + c.v[i];
    return m * (1.0 / double(f.size()));
}

inline std::vector<char> pick_faces(const Cage &c, const std::vector<int> &faces) {
    if (faces.empty()) refuse("Pick faces first");
    std::vector<char> in(c.f.size(), 0);
    for (int i : faces) { if (i < 0 || i >= int(c.f.size())) refuse("Bad face"); in[i] = 1; }
    if (std::count(in.begin(), in.end(), 1) == static_cast<std::ptrdiff_t>(c.f.size())) refuse("Leave at least one face unpicked");
    return in;
}

// The picked faces lifted off on their own copy of their border, a ring of quads between: the start of Extrude and Inset.
// Returns, for every new border point, its two border edges' other ends: twin[new] = {old, before, after}.
struct Twin { int now, old, before, after; };
inline std::vector<Twin> lift(Cage &c, const std::vector<char> &in) {
    std::map<int, std::vector<std::pair<int, int>>> next;  // border point -> (next point, face)
    std::map<Edge, int> owner;
    for (std::size_t i = 0; i < c.f.size(); ++i) for (std::size_t k = 0; k < c.f[i].size(); ++k)
        owner[{c.f[i][k], c.f[i][(k + 1) % c.f[i].size()]}] = int(i);
    std::vector<Edge> rim;  // directed, as the picked faces run
    for (const auto &[e, i] : owner) if (in[i] && !in[owner.at({e.second, e.first})]) rim.push_back(e);
    std::map<int, int> after, before;
    for (const Edge &e : rim) {
        if (after.count(e.first) || before.count(e.second)) refuse("The picked faces meet at one point only · pick their neighbours too");
        after[e.first] = e.second; before[e.second] = e.first;
    }
    std::vector<Twin> tw;
    std::map<int, int> twin;
    for (const auto &[a, b] : after) { twin[a] = int(c.v.size()); tw.push_back({int(c.v.size()), a, before.at(a), b}); c.v.push_back(c.v[a]); }
    const std::size_t nf = c.f.size();
    // creases inside the picked faces move with them
    std::map<Edge, double> cr;
    for (const auto &[e, s] : c.crease) {
        const auto it = owner.find(e);
        const bool a = it != owner.end() && in[it->second];
        const auto jt = owner.find({e.second, e.first});
        const bool b = jt != owner.end() && in[jt->second];
        if (a && b) {
            const int p = twin.count(e.first) ? twin[e.first] : e.first, q = twin.count(e.second) ? twin[e.second] : e.second;
            cr[edge(p, q)] = s;
        } else {
            cr[e] = s;
        }
    }
    c.crease = std::move(cr);
    for (std::size_t i = 0; i < nf; ++i) if (in[i]) for (int &p : c.f[i]) if (twin.count(p)) p = twin[p];
    for (const Edge &e : rim) c.f.push_back({e.first, e.second, twin[e.second], twin[e.first]});
    return tw;
}

// The picked faces moved along their own normals by dist (below 0: into the body, a hollow).
inline Cage extrude(Cage c, const std::vector<int> &faces, double dist) {
    const std::vector<char> in = pick_faces(c, faces);
    lift(c, in);
    std::map<int, std::vector<V3>> n;
    for (std::size_t i = 0; i < in.size(); ++i) if (in[i]) { const V3 u = unit(face_normal(c, c.f[i])); for (int p : c.f[i]) n[p].push_back(u); }
    for (const auto &[p, ns] : n) {
        V3 m{0, 0, 0};
        for (const V3 &u : ns) m = m + u;
        m = unit(m);
        double k = 1;  // so that each face moves by dist (a corner goes further), at most twice as far
        for (const V3 &u : ns) k = std::min(k, std::max(0.5, dot(m, u)));
        c.v[p] = c.v[p] + m * (dist / k);
    }
    check(c);
    return c;
}

// The picked faces' border moved inwards by dist within their planes; the faces inside stay where they are.
inline Cage inset(Cage c, const std::vector<int> &faces, double dist) {
    const std::vector<char> in = pick_faces(c, faces);
    std::map<Edge, V3> side;  // directed border edge -> inwards
    for (std::size_t i = 0; i < c.f.size(); ++i) if (in[i]) {
        const V3 n = unit(face_normal(c, c.f[i]));
        for (std::size_t k = 0; k < c.f[i].size(); ++k) {
            const int a = c.f[i][k], b = c.f[i][(k + 1) % c.f[i].size()];
            side[{a, b}] = unit(cross(n, c.v[b] - c.v[a]));
        }
    }
    const std::vector<Twin> tw = lift(c, in);
    for (const Twin &t : tw) {
        const V3 a = side.at({t.before, t.old}), b = side.at({t.old, t.after});
        c.v[t.now] = c.v[t.old] + (a + b) * (dist / std::max(0.3, 1 + dot(a, b)));
    }
    check(c);
    return c;
}
/** The border of the faces moved outwards by dist in their own plane, nothing new made (3ds Max Outline; after an extrude: Bevel). */
inline Cage outline(Cage c, const std::vector<int> &faces, double dist) {
    const std::vector<char> in = pick_faces(c, faces);
    std::map<Edge, V3> side;  // directed edge of a picked face -> inwards
    for (std::size_t i = 0; i < c.f.size(); ++i) if (in[i]) {
        const V3 n = unit(face_normal(c, c.f[i]));
        for (std::size_t k = 0; k < c.f[i].size(); ++k) {
            const int a = c.f[i][k], b = c.f[i][(k + 1) % c.f[i].size()];
            side[{a, b}] = unit(cross(n, c.v[b] - c.v[a]));
        }
    }
    std::map<int, V3> to, from;  // border point -> inwards of the edge that ends there / starts there
    for (const auto &[e, u] : side) if (!side.count({e.second, e.first}))
        if (!from.emplace(e.first, u).second || !to.emplace(e.second, u).second) refuse("The picked faces meet in one point only · pick them one after the other");
    if (to.empty()) refuse("These faces have no border");
    for (const auto &[p, a] : to) { const V3 b = from.at(p); c.v[p] = c.v[p] - (a + b) * (dist / std::max(0.3, 1 + dot(a, b))); }
    check(c);
    return c;
}

// The ring of edges facing edge (a, b) across four-sided faces: directed so that they all run the same way.
inline std::vector<Edge> ring(const Cage &c, int a, int b, std::vector<int> *through = nullptr) {
    std::map<Edge, std::pair<int, int>> at;  // directed edge -> face, place
    for (std::size_t i = 0; i < c.f.size(); ++i) for (std::size_t k = 0; k < c.f[i].size(); ++k)
        at[{c.f[i][k], c.f[i][(k + 1) % c.f[i].size()]}] = {int(i), int(k)};
    if (!at.count({a, b})) refuse("Pick an edge first");
    std::vector<Edge> out{{a, b}};
    std::set<Edge> seen{edge(a, b)};
    for (int way = 0; way < 2; ++way) {
        Edge e = way == 0 ? Edge{a, b} : Edge{b, a};  // the face on its left
        for (;;) {
            const auto [f, k] = at.at(e);
            if (c.f[f].size() != 4) break;
            const Edge far{c.f[f][(k + 3) % 4], c.f[f][(k + 2) % 4]};  // runs as e does
            if (through) through->push_back(f);
            if (!seen.insert(edge(far.first, far.second)).second) return out;
            out.push_back(way == 0 ? far : Edge{far.second, far.first});
            e = far;
        }
    }
    return out;
}

// A new ring of edges across the ring of edge (a, b), at t (0..1) from a to b.
inline Cage cut_ring(Cage c, int a, int b, double t) {
    if (!(t > 0 && t < 1)) refuse("Type a place between 0 and 1");
    const std::vector<Edge> r = ring(c, a, b);
    std::map<Edge, int> mid;
    for (const Edge &e : r) {
        mid[edge(e.first, e.second)] = int(c.v.size());
        c.v.push_back(c.v[e.first] * (1 - t) + c.v[e.second] * t);
        const auto it = c.crease.find(edge(e.first, e.second));
        if (it != c.crease.end()) {
            const double s = it->second; const int m = int(c.v.size()) - 1;
            c.crease.erase(it);
            c.crease[edge(e.first, m)] = s; c.crease[edge(e.second, m)] = s;
        }
    }
    const std::size_t nf = c.f.size();
    for (std::size_t i = 0; i < nf; ++i) {
        std::vector<int> f = c.f[i];
        std::vector<int> hit;
        for (std::size_t k = 0; k < f.size(); ++k) if (mid.count(edge(f[k], f[(k + 1) % f.size()]))) hit.push_back(int(k));
        if (hit.empty()) continue;
        const auto m = [&](int k) { return mid.at(edge(f[k], f[(k + 1) % f.size()])); };
        if (f.size() == 4 && hit.size() == 2 && hit[1] - hit[0] == 2) {
            const int k = hit[0];
            c.f[i] = {f[k], m(k), m(k + 2), f[(k + 3) % 4]};
            c.f.push_back({m(k), f[k + 1], f[k + 2], m(k + 2)});
        } else if (f.size() == 4 && hit.size() == 4) {  // the ring crosses itself here
            const int x = int(c.v.size());
            c.v.push_back(face_centre(c, f));
            for (int k = 0; k < 4; ++k) { std::vector<int> q{f[k], m(k), x, m((k + 3) % 4)}; if (k == 0) c.f[i] = q; else c.f.push_back(q); }
        } else {  // where the ring ends: the face gets the extra point
            std::vector<int> q;
            for (std::size_t k = 0; k < f.size(); ++k) { q.push_back(f[k]); if (std::find(hit.begin(), hit.end(), int(k)) != hit.end()) q.push_back(m(int(k))); }
            c.f[i] = q;
        }
    }
    if (int(c.v.size()) > kMaxCage) refuse("Too many control points");
    check(c);
    return c;
}

// The picked faces (none: all) cut into four each, without changing the shape of the cage.
inline Cage divide(Cage c, const std::vector<int> &faces) {
    std::vector<char> in(c.f.size(), faces.empty() ? 1 : 0);
    for (int i : faces) { if (i < 0 || i >= int(c.f.size())) refuse("Bad face"); in[i] = 1; }
    std::map<Edge, int> mid;
    const auto m = [&](int a, int b) {
        const auto [it, fresh] = mid.insert({edge(a, b), int(c.v.size())});
        if (fresh) c.v.push_back((c.v[a] + c.v[b]) * 0.5);
        return it->second;
    };
    const std::size_t nf = c.f.size();
    for (std::size_t i = 0; i < nf; ++i) if (in[i]) {
        const std::vector<int> f = c.f[i];
        const int x = int(c.v.size()), n = int(f.size());
        c.v.push_back(face_centre(c, f));
        for (int k = 0; k < n; ++k) {
            std::vector<int> q{f[k], m(f[k], f[(k + 1) % n]), x, m(f[(k + n - 1) % n], f[k])};
            if (k == 0) c.f[i] = q; else c.f.push_back(q);
        }
    }
    for (std::size_t i = 0; i < nf; ++i) if (!in[i]) {  // neighbours take the new points on their edges
        std::vector<int> q;
        const std::vector<int> f = c.f[i];
        for (std::size_t k = 0; k < f.size(); ++k) {
            q.push_back(f[k]);
            const auto it = mid.find(edge(f[k], f[(k + 1) % f.size()]));
            if (it != mid.end()) q.push_back(it->second);
        }
        c.f[i] = q;
    }
    std::map<Edge, double> cr;
    for (const auto &[e, s] : c.crease) {
        const auto it = mid.find(e);
        if (it == mid.end()) cr[e] = s; else { cr[edge(e.first, it->second)] = s; cr[edge(e.second, it->second)] = s; }
    }
    c.crease = std::move(cr);
    if (int(c.v.size()) > kMaxCage) refuse("Too many control points");
    check(c);
    return c;
}

// The edges' crease: 0 smooth, up to kSharp = a sharp edge.
/** Two picked places (each one or more faces with one border) taken off and their borders joined: a hole through the body or
 *  a bridge between two parts. More places are joined two by two, in the order they were picked. */
inline Cage bridge(Cage c, const std::vector<int> &faces) {
    const std::vector<char> in = pick_faces(c, faces);
    std::map<Edge, int> owner;  // directed
    for (std::size_t i = 0; i < c.f.size(); ++i) for (std::size_t k = 0; k < c.f[i].size(); ++k)
        owner[{c.f[i][k], c.f[i][(k + 1) % c.f[i].size()]}] = int(i);
    std::vector<int> group(c.f.size(), -1);
    std::vector<std::vector<int>> rims;  // each border's points as the picked faces run
    for (int first : faces) {
        if (group[first] >= 0) continue;
        const int g = int(rims.size());
        std::vector<int> todo{first};
        group[first] = g;
        std::map<int, int> after;
        while (!todo.empty()) {
            const int i = todo.back(); todo.pop_back();
            const auto &f = c.f[i];
            for (std::size_t k = 0; k < f.size(); ++k) {
                const int a = f[k], b = f[(k + 1) % f.size()], j = owner.at({b, a});
                if (in[j]) { if (group[j] < 0) { group[j] = g; todo.push_back(j); } }
                else { if (after.count(a)) refuse("The picked faces meet at one point only · pick their neighbours too"); after[a] = b; }
            }
        }
        std::vector<int> rim;
        if (!after.empty()) for (int p = after.begin()->first; rim.size() < after.size(); p = after.at(p)) { if (!rim.empty() && p == rim[0]) break; rim.push_back(p); }
        if (rim.size() < 3 || rim.size() != after.size()) refuse("Pick places with one border each");
        rims.push_back(std::move(rim));
    }
    if (rims.size() < 2 || rims.size() % 2) refuse("Pick two separate places · a face on each side of the hole");
    for (std::size_t r = 0; r < rims.size(); r += 2) {
        const std::vector<int> &a = rims[r], &b = rims[r + 1];
        const int n = int(a.size());
        if (int(b.size()) != n) refuse("The two places need as many points round them");
        for (int p : a) if (std::find(b.begin(), b.end(), p) != b.end()) refuse("The two places touch · pick faces apart from each other");
        int best = 0; double low = -1;  // a[i] goes to b[(best - i)]: the turn with the shortest sides
        for (int k = 0; k < n; ++k) {
            double d = 0;
            for (int i = 0; i < n; ++i) { const V3 q = c.v[a[i]] - c.v[b[((k - i) % n + n) % n]]; d += dot(q, q); }
            if (low < 0 || d < low * (1 - 1e-9)) { low = d; best = k; }
        }
        const auto to = [&](int i) { return b[((best - i) % n + n) % n]; };
        for (int i = 0; i < n; ++i) c.f.push_back({a[i], a[(i + 1) % n], to(i + 1), to(i)});
    }
    std::vector<std::vector<int>> f;
    for (std::size_t i = 0; i < c.f.size(); ++i) if (i >= in.size() || !in[i]) f.push_back(std::move(c.f[i]));
    c.f = std::move(f);
    std::vector<int> now(c.v.size(), -1);  // the points only the taken faces had go too
    for (const auto &x : c.f) for (int p : x) now[p] = 0;
    std::vector<V3> v;
    for (std::size_t p = 0; p < now.size(); ++p) if (now[p] == 0) { now[p] = int(v.size()); v.push_back(c.v[p]); }
    c.v = std::move(v);
    for (auto &x : c.f) for (int &p : x) p = now[p];
    std::map<Edge, double> cr;
    std::map<Edge, bool> live;
    for (const auto &x : c.f) for (std::size_t k = 0; k < x.size(); ++k) live[edge(x[k], x[(k + 1) % x.size()])] = true;
    for (const auto &[e, s] : c.crease) if (now[e.first] >= 0 && now[e.second] >= 0 && live.count(edge(now[e.first], now[e.second]))) cr[edge(now[e.first], now[e.second])] = s;
    c.crease = std::move(cr);
    check(c);
    return c;
}

inline Cage set_crease(Cage c, const std::vector<int> &pairs, double s) {
    if (pairs.empty() || pairs.size() % 2) refuse("Pick edges first");
    std::set<Edge> all;
    for (const auto &f : c.f) for (std::size_t k = 0; k < f.size(); ++k) all.insert(edge(f[k], f[(k + 1) % f.size()]));
    for (std::size_t i = 0; i + 1 < pairs.size(); i += 2) {
        const Edge e = edge(pairs[i], pairs[i + 1]);
        if (!all.count(e)) refuse("Bad edge");
        if (s > 0) c.crease[e] = std::min(s, kSharp); else c.crease.erase(e);
    }
    return c;
}

// ---- the smooth surface ----

struct Surface { std::vector<V3> v; std::vector<std::vector<int>> f; std::unordered_map<std::uint64_t, double> crease; };
inline std::uint64_t key(int a, int b) { if (a > b) std::swap(a, b); return (std::uint64_t(std::uint32_t(a)) << 32) | std::uint32_t(b); }

// One Catmull-Clark step with semi-sharp creases (DeRose, Kass, Truong 1998): an edge of sharpness s is sharp for s steps.
inline Surface step(const Surface &m) {
    Surface o;
    const int nv = int(m.v.size()), nf = int(m.f.size());
    std::unordered_map<std::uint64_t, int> id;
    struct E { int a, b, f0 = -1, f1 = -1; double s = 0; };
    std::vector<E> es;
    std::size_t corners = 0;
    for (const auto &f : m.f) corners += f.size();
    id.reserve(corners); es.reserve(corners / 2);
    std::vector<V3> fc(nf);
    for (int i = 0; i < nf; ++i) {
        const auto &f = m.f[i];
        V3 c{0, 0, 0};
        for (std::size_t k = 0; k < f.size(); ++k) {
            c = c + m.v[f[k]];
            const auto [it, fresh] = id.insert({key(f[k], f[(k + 1) % f.size()]), int(es.size())});
            if (fresh) { E e; e.a = f[k]; e.b = f[(k + 1) % f.size()]; e.f0 = i; const auto s = m.crease.find(it->first); if (s != m.crease.end()) e.s = s->second; es.push_back(e); }
            else es[it->second].f1 = i;
        }
        fc[i] = c * (1.0 / double(f.size()));
    }
    const int ne = int(es.size());
    o.v.resize(std::size_t(nv) + ne + nf);
    std::vector<V3> fsum(nv, V3{0, 0, 0}), esum(nv, V3{0, 0, 0}), csum(nv, V3{0, 0, 0});
    std::vector<int> val(nv, 0), nc(nv, 0);
    std::vector<double> ssum(nv, 0);
    for (int i = 0; i < nf; ++i) for (int p : m.f[i]) fsum[p] = fsum[p] + fc[i];
    for (int i = 0; i < ne; ++i) {
        const E &e = es[i];
        const V3 mid = (m.v[e.a] + m.v[e.b]) * 0.5;
        const V3 soft = (m.v[e.a] + m.v[e.b] + fc[e.f0] + fc[e.f1]) * 0.25;
        const double k = std::min(1.0, e.s);
        o.v[nv + i] = soft * (1 - k) + mid * k;
        for (int w = 0; w < 2; ++w) {
            const int p = w ? e.b : e.a, q = w ? e.a : e.b;
            esum[p] = esum[p] + mid; ++val[p];
            if (e.s > 0) { csum[p] = csum[p] + m.v[q]; ++nc[p]; ssum[p] += e.s; }
        }
        if (e.s > 1) { o.crease[key(e.a, nv + i)] = e.s - 1; o.crease[key(e.b, nv + i)] = e.s - 1; }
    }
    for (int p = 0; p < nv; ++p) {
        const double n = val[p];
        const V3 soft = (fsum[p] * (1 / n) + esum[p] * (2 / n) + m.v[p] * (n - 3)) * (1 / n);
        if (nc[p] < 2) { o.v[p] = soft; continue; }
        const double k = std::min(1.0, ssum[p] / nc[p]);
        const V3 hard = nc[p] == 2 ? m.v[p] * 0.75 + csum[p] * 0.125 : m.v[p];
        o.v[p] = soft * (1 - k) + hard * k;
    }
    for (int i = 0; i < nf; ++i) {
        const auto &f = m.f[i];
        const int n = int(f.size()), x = nv + ne + i;
        o.v[x] = fc[i];
        for (int k = 0; k < n; ++k)
            o.f.push_back({f[k], nv + id.at(key(f[k], f[(k + 1) % n])), x, nv + id.at(key(f[(k + n - 1) % n], f[k]))});
    }
    return o;
}

inline void fit_ball(Cage &c, const double b[6]) {
    // the cage's points moved until the smooth surface's own copy of each lies on the ball
    for (int pass = 0; pass < 12; ++pass) {
        Surface s;
        s.v = c.v; s.f = c.f;
        for (int i = 0; i < 2; ++i) s = step(s);
        for (std::size_t p = 0; p < c.v.size(); ++p) {
            V3 u;
            for (int d = 0; d < 3; ++d) u[d] = (s.v[p][d] - (b[d] + b[3 + d]) / 2) / ((b[3 + d] - b[d]) / 2);
            const double l = norm(u);
            for (int d = 0; d < 3; ++d) c.v[p][d] += u[d] * (1 / l - 1) * (b[3 + d] - b[d]) / 2;
        }
    }
}

/** Where the smooth body passes for each point of the cage: the cage's own points after [level] steps. */
inline std::vector<V3> on_surface(const Cage &c, int level) {
    Surface s;
    s.v = c.v; s.f = c.f;
    for (const auto &[e, k] : c.crease) s.crease[key(e.first, e.second)] = k;
    for (int i = 0; i < level; ++i) s = step(s);
    s.v.resize(c.v.size());
    return s.v;
}

/** The picked points moved until the smooth body itself passes through their targets (a coordinate that is not finite is
 *  free and stays): what a cage point is pulled to is where the body goes, not where the cage goes. */
inline Cage fit(Cage c, int level, const std::vector<int> &ids, const std::vector<V3> &to) {
    for (int p : ids) if (p < 0 || p >= int(c.v.size())) refuse("Bad point");
    const int quick = std::min(level, 2);
    std::vector<V3> more(c.v.size(), V3{0, 0, 0});  // what the finer levels still move
    for (int round = 0; round < (level > quick ? 4 : 1); ++round) {
        if (level > quick) {
            const std::vector<V3> a = on_surface(c, quick), b = on_surface(c, level);
            for (std::size_t p = 0; p < a.size(); ++p) more[p] = b[p] - a[p];
        }
        for (int pass = 0; pass < 60; ++pass) {
            const std::vector<V3> s = on_surface(c, quick);
            double far = 0;
            for (std::size_t i = 0; i < ids.size(); ++i) for (int d = 0; d < 3; ++d) if (std::isfinite(to[i][d])) {
                const double e = to[i][d] - s[ids[i]][d] - more[ids[i]][d];
                far = std::max(far, std::fabs(e));
                c.v[ids[i]][d] += e;
            }
            if (far < 1e-7) break;
        }
    }
    return c;
}

/** The whole cage cut four ways with every point already smoothed: the smooth body stays exactly as it was, with four
 *  times the points to shape it by. */
inline Cage divide_smooth(const Cage &c) {
    Surface s;
    s.v = c.v; s.f = c.f;
    for (const auto &[e, k] : c.crease) s.crease[key(e.first, e.second)] = k;
    s = step(s);
    if (int(s.v.size()) > kMaxCage) refuse("Too many control points");
    Cage o;
    o.v = std::move(s.v); o.f = std::move(s.f);
    for (const auto &[k, x] : s.crease) o.crease[edge(int(k >> 32), int(k & 0xffffffffu))] = x;
    check(o);
    return o;
}

struct Triangles { std::vector<V3> v; std::vector<std::array<int, 3>> t; };

inline double volume(const Triangles &m) {
    double s = 0;
    for (const auto &t : m.t) s += dot(m.v[t[0]], cross(m.v[t[1]], m.v[t[2]]));
    return s / 6;
}

// The body a cage stands for: level 0 = the cage itself, each level four times as many faces.
inline Triangles surface(const Cage &c, int level) {
    if (level < 0 || level > 5) refuse("Smooth goes from 0 to 5");
    std::size_t corners = 0;
    for (const auto &f : c.f) corners += f.size();
    double tris = level == 0 ? double(corners) - 2.0 * double(c.f.size()) : 2.0 * double(corners) * std::pow(4.0, level - 1);
    if (tris > kMaxTris) refuse("Too many triangles · use a lower Smooth level");
    Surface s;
    s.v = c.v; s.f = c.f;
    for (const auto &[e, k] : c.crease) s.crease[key(e.first, e.second)] = k >= kSharp ? 1e6 : k;
    for (int i = 0; i < level; ++i) s = step(s);
    Triangles o;
    o.v = std::move(s.v);
    for (const auto &f : s.f) {
        const int n = int(f.size());
        if (n == 4) {  // the shorter diagonal, but never one that turns a triangle over
            const V3 nn = [&] { V3 q{0, 0, 0}; for (int i = 0; i < 4; ++i) q = q + cross(o.v[f[i]] - o.v[f[0]], o.v[f[(i + 1) % 4]] - o.v[f[0]]); return q; }();
            const auto ok = [&](int a, int b, int d) { return dot(cross(o.v[f[b]] - o.v[f[a]], o.v[f[d]] - o.v[f[a]]), nn) > 0; };
            const bool a02 = ok(0, 1, 2) && ok(0, 2, 3), a13 = ok(1, 2, 3) && ok(1, 3, 0);
            const bool first = a02 != a13 ? a02 : norm(o.v[f[0]] - o.v[f[2]]) <= norm(o.v[f[1]] - o.v[f[3]]) * (1 + 1e-9);
            if (first) { o.t.push_back({f[0], f[1], f[2]}); o.t.push_back({f[0], f[2], f[3]}); }
            else { o.t.push_back({f[1], f[2], f[3]}); o.t.push_back({f[1], f[3], f[0]}); }
            continue;
        }
        if (n == 3) { o.t.push_back({f[0], f[1], f[2]}); continue; }
        // a face of many points: ears cut off in its plane
        V3 nn{0, 0, 0};
        for (int i = 0; i < n; ++i) nn = nn + cross(o.v[f[i]] - o.v[f[0]], o.v[f[(i + 1) % n]] - o.v[f[0]]);
        nn = unit(nn);
        std::vector<int> r = f;
        while (r.size() > 3) {
            int best = -1; double bq = -1e300;
            for (int i = 0; i < int(r.size()); ++i) {
                const int k = int(r.size());
                const V3 &a = o.v[r[(i + k - 1) % k]], &b = o.v[r[i]], &d = o.v[r[(i + 1) % k]];
                const double area = dot(cross(b - a, d - b), nn);
                if (area <= 0) continue;
                bool clear = true;
                for (int j = 0; j < k && clear; ++j) {
                    const V3 &p = o.v[r[j]];
                    if (r[j] == r[(i + k - 1) % k] || r[j] == r[i] || r[j] == r[(i + 1) % k]) continue;
                    if (dot(cross(b - a, p - a), nn) > 0 && dot(cross(d - b, p - b), nn) > 0 && dot(cross(a - d, p - d), nn) > 0) clear = false;
                }
                const double l = std::max({norm(b - a), norm(d - b), norm(a - d)});
                const double q = clear ? area / (l * l) : -1e200;
                if (q > bq) { bq = q; best = i; }
            }
            if (best < 0) best = 0;
            const int k = int(r.size());
            o.t.push_back({r[(best + k - 1) % k], r[best], r[(best + 1) % k]});
            r.erase(r.begin() + best);
        }
        o.t.push_back({r[0], r[1], r[2]});
    }
    if (!(volume(o) > 1e-12)) refuse("Operation failed because the resulting body wouldn't be valid");
    return o;
}

// ---- the lattice on a part ----

// How much a point follows the lattice of the region box b (min, max): 1 well inside, 0 at its border and outside,
// smoothly between over soft; a side whose bit is set in open (-x, +x, -y, +y, -z, +z) has no border.
inline double part_weight(const double b[6], double soft, int open, const V3 &p) {
    double w = 1;
    for (int d = 0; d < 3; ++d) {
        const double s = std::min(soft, (b[3 + d] - b[d]) / 2);
        for (int side = 0; side < 2; ++side) {
            const double in = side ? b[3 + d] - p[d] : p[d] - b[d];
            if (open >> (2 * d + side) & 1) continue;
            if (in <= 0) return 0;
            if (s > 0 && in < s) { const double t = in / s; w *= t * t * (3 - 2 * t); }
        }
    }
    return w;
}

// Does the triangle touch the box? (separating axes)
inline bool touches(const double b[6], const V3 &p, const V3 &q, const V3 &r) {
    const V3 c{(b[0] + b[3]) / 2, (b[1] + b[4]) / 2, (b[2] + b[5]) / 2}, h{(b[3] - b[0]) / 2, (b[4] - b[1]) / 2, (b[5] - b[2]) / 2};
    const V3 v[3] = {p - c, q - c, r - c};
    const auto apart = [&](const V3 &a) {
        const double x = dot(v[0], a), y = dot(v[1], a), z = dot(v[2], a);
        const double R = h[0] * std::fabs(a[0]) + h[1] * std::fabs(a[1]) + h[2] * std::fabs(a[2]);
        return std::min({x, y, z}) > R || std::max({x, y, z}) < -R;
    };
    for (int d = 0; d < 3; ++d) { V3 a{0, 0, 0}; a[d] = 1; if (apart(a)) return false; }
    const V3 e[3] = {v[1] - v[0], v[2] - v[1], v[0] - v[2]};
    if (apart(cross(e[0], e[1]))) return false;
    for (int d = 0; d < 3; ++d) for (const V3 &x : e) { V3 a{0, 0, 0}; a[d] = 1; if (apart(cross(a, x))) return false; }
    return true;
}

// The triangles that touch the box cut (always at the middle of their longest edge) until no edge there is longer than
// len; the shape does not change and the rest of the mesh keeps its triangles, but for neighbours that share a cut edge.
inline bool refine_part(Triangles &m, const double b[6], double len, std::size_t max_tris) {
    for (int pass = 0; pass < 60; ++pass) {
        std::unordered_map<std::uint64_t, int> mid;
        const auto L = [&](int a, int c) { return norm(m.v[a] - m.v[c]); };
        for (const auto &t : m.t) {
            int k = 0; double best = -1;
            for (int i = 0; i < 3; ++i) {
                const int a = std::min(t[i], t[(i + 1) % 3]), c = std::max(t[i], t[(i + 1) % 3]);
                const double l = L(a, c);  // the same number from both sides
                if (l > best) { best = l; k = i; }
            }
            if (best > len && touches(b, m.v[t[0]], m.v[t[1]], m.v[t[2]])) mid.insert({key(t[k], t[(k + 1) % 3]), -1});
        }
        if (mid.empty()) return true;
        if (m.t.size() + 2 * mid.size() > max_tris) return false;
        std::vector<std::array<int, 3>> out;
        out.reserve(m.t.size() + 2 * mid.size());
        const auto at = [&](int a, int c) {
            const auto it = mid.find(key(a, c));
            if (it == mid.end()) return -1;
            if (it->second < 0) { it->second = int(m.v.size()); m.v.push_back((m.v[std::min(a, c)] + m.v[std::max(a, c)]) * 0.5); }
            return it->second;
        };
        for (const auto &t : m.t) {
            const int e[3] = {at(t[0], t[1]), at(t[1], t[2]), at(t[2], t[0])};
            const int n = (e[0] >= 0) + (e[1] >= 0) + (e[2] >= 0);
            if (n == 0) { out.push_back(t); continue; }
            if (n == 3) { out.push_back({t[0], e[0], e[2]}); out.push_back({e[0], t[1], e[1]}); out.push_back({e[2], e[1], t[2]}); out.push_back({e[0], e[1], e[2]}); continue; }
            if (n == 1) {
                const int k = e[0] >= 0 ? 0 : e[1] >= 0 ? 1 : 2;
                out.push_back({t[k], e[k], t[(k + 2) % 3]}); out.push_back({e[k], t[(k + 1) % 3], t[(k + 2) % 3]});
                continue;
            }
            const int k = e[0] < 0 ? 0 : e[1] < 0 ? 1 : 2;  // the uncut edge is t[k] -> t[k + 1]
            const int A = t[k], B = t[(k + 1) % 3], C = t[(k + 2) % 3], bc = e[(k + 1) % 3], ca = e[(k + 2) % 3];
            out.push_back({ca, bc, C});
            if (L(A, bc) <= L(B, ca)) { out.push_back({A, B, bc}); out.push_back({A, bc, ca}); }
            else { out.push_back({A, B, ca}); out.push_back({B, bc, ca}); }
        }
        m.t = std::move(out);
    }
    return true;
}

} // namespace clay
