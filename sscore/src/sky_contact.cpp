// Sky mode (M10 K7, agent D): the contact engine on real geometry (plan: "distance and collision on the meshes with a
// BVH, not the bounding box the prototype uses"). The gesture runs on bounding boxes while the finger moves (the HTML's
// settle / freeMove, sky/SkyContact.kt); on release these exact tests close the gap and check the result.
#include "sscore_sky.h"

#include "mesh_handle.hpp"
#include "surfaces.hpp"

#include <algorithm>
#include <cmath>
#include <exception>
#include <utility>
#include <vector>

namespace {

struct Box {
    double lo[3] = {1e300, 1e300, 1e300}, hi[3] = {-1e300, -1e300, -1e300};
    void add(const double *p) { for (int k = 0; k < 3; ++k) lo[k] = std::min(lo[k], p[k]), hi[k] = std::max(hi[k], p[k]); }
    void add(const Box &b) { for (int k = 0; k < 3; ++k) lo[k] = std::min(lo[k], b.lo[k]), hi[k] = std::max(hi[k], b.hi[k]); }
    bool hits(const Box &b, double m = 0) const {
        for (int k = 0; k < 3; ++k) if (b.lo[k] > hi[k] + m || b.hi[k] < lo[k] - m) return false;
        return true;
    }
};

// An AABB tree over items (triangles or segments), median split on the longest side; leaves hold up to 4 items.
struct Bvh {
    struct Node { Box b; int left = -1, right = -1, first = 0, count = 0; };
    std::vector<Node> nodes;
    std::vector<int> items;
    void build(const std::vector<Box> &boxes) {
        items.resize(boxes.size());
        for (std::size_t i = 0; i < items.size(); ++i) items[i] = static_cast<int>(i);
        nodes.clear();
        nodes.reserve(2 * boxes.size() + 1);
        if (!boxes.empty()) split(boxes, 0, static_cast<int>(items.size()));
    }
    int split(const std::vector<Box> &bx, int a, int b) {
        const int id = static_cast<int>(nodes.size());
        nodes.emplace_back();
        Box box;
        for (int i = a; i < b; ++i) box.add(bx[items[i]]);
        nodes[id].b = box;
        if (b - a <= 4) { nodes[id].first = a, nodes[id].count = b - a; return id; }
        int k = 0;
        for (int j = 1; j < 3; ++j) if (box.hi[j] - box.lo[j] > box.hi[k] - box.lo[k]) k = j;
        const int m = (a + b) / 2;
        std::nth_element(items.begin() + a, items.begin() + m, items.begin() + b,
                         [&](int x, int y) { return bx[x].lo[k] + bx[x].hi[k] < bx[y].lo[k] + bx[y].hi[k]; });
        const int l = split(bx, a, m), r = split(bx, m, b);
        nodes[id].left = l, nodes[id].right = r;
        return id;
    }
    template <class F> void query(const Box &q, F &&f) const {
        if (nodes.empty()) return;
        int stack[128], n = 0;
        stack[n++] = 0;
        while (n) {
            const Node &nd = nodes[stack[--n]];
            if (!nd.b.hits(q)) continue;
            if (nd.left < 0) { for (int i = 0; i < nd.count; ++i) f(items[nd.first + i]); continue; }
            if (n + 2 <= 128) stack[n++] = nd.left, stack[n++] = nd.right;
        }
    }
};

struct Body {
    std::vector<double> P;  // moved by off
    std::vector<int> I;
    std::vector<int> E;     // unique edges, two vertex numbers each
    Box all;
    Bvh tris, edges;
    std::vector<Box> tb, eb;
    bool ok = false;
    Body(const ss_mesh *m, const double *off) {
        const ss::Topo *T = m ? ss::topo_of(m) : nullptr;
        if (!T || T->I.empty()) return;
        P = T->P;
        I = T->I;
        if (off) for (std::size_t k = 0; k < P.size(); k += 3) P[k] += off[0], P[k + 1] += off[1], P[k + 2] += off[2];
        for (std::size_t k = 0; k < P.size(); k += 3) all.add(&P[k]);
        tb.resize(I.size() / 3);
        for (std::size_t t = 0; t < tb.size(); ++t) for (int e = 0; e < 3; ++e) tb[t].add(&P[3 * I[3 * t + e]]);
        tris.build(tb);
        std::vector<std::pair<int, int>> ed;
        ed.reserve(I.size());
        for (std::size_t t = 0; t < I.size(); t += 3)
            for (int e = 0; e < 3; ++e) { int a = I[t + e], b = I[t + (e + 1) % 3]; if (a > b) std::swap(a, b); ed.emplace_back(a, b); }
        std::sort(ed.begin(), ed.end());
        ed.erase(std::unique(ed.begin(), ed.end()), ed.end());
        for (const auto &e : ed) E.push_back(e.first), E.push_back(e.second);
        eb.resize(ed.size());
        for (std::size_t i = 0; i < ed.size(); ++i) eb[i].add(&P[3 * ed[i].first]), eb[i].add(&P[3 * ed[i].second]);
        edges.build(eb);
        ok = true;
    }
    const double *v(int i) const { return &P[3 * i]; }
};

inline void sub(const double *a, const double *b, double *o) { o[0] = a[0] - b[0], o[1] = a[1] - b[1], o[2] = a[2] - b[2]; }
inline double dot(const double *a, const double *b) { return a[0] * b[0] + a[1] * b[1] + a[2] * b[2]; }
inline void cross(const double *a, const double *b, double *o) {
    o[0] = a[1] * b[2] - a[2] * b[1], o[1] = a[2] * b[0] - a[0] * b[2], o[2] = a[0] * b[1] - a[1] * b[0];
}

// Two triangles cross (Moller's interval test with a tolerance): each one's corners lie on both sides of the other's
// plane by more than tol, and their pieces on the line where the planes meet overlap by more than tol. Touching (flush
// faces, an edge lying on a face, a corner on a face) is not a crossing.
bool side_span(const double *const T[3], const double *const U[3], double tol, double d[3]) {
    double e1[3], e2[3], n[3];
    sub(U[1], U[0], e1), sub(U[2], U[0], e2), cross(e1, e2, n);
    const double l = std::sqrt(dot(n, n));
    if (l < 1e-300) return false;
    double lo = 1e300, hi = -1e300;
    for (int i = 0; i < 3; ++i) {
        double w[3];
        sub(T[i], U[0], w);
        d[i] = dot(n, w) / l;
        lo = std::min(lo, d[i]), hi = std::max(hi, d[i]);
    }
    return lo < -tol && hi > tol;
}
void piece(const double *const T[3], const double d[3], const double *D, double &a, double &b) {
    a = 1e300, b = -1e300;
    for (int i = 0; i < 3; ++i) {
        const int j = (i + 1) % 3;
        if (d[i] == 0) { const double p = dot(D, T[i]); a = std::min(a, p), b = std::max(b, p); }
        if ((d[i] < 0 && d[j] > 0) || (d[i] > 0 && d[j] < 0)) {
            const double t = d[i] / (d[i] - d[j]);
            double q[3];
            for (int k = 0; k < 3; ++k) q[k] = T[i][k] + (T[j][k] - T[i][k]) * t;
            const double p = dot(D, q);
            a = std::min(a, p), b = std::max(b, p);
        }
    }
}
bool tri_overlap(const double *A[3], const double *B[3], double tol) {
    double dA[3], dB[3];
    if (!side_span(B, A, tol, dB) || !side_span(A, B, tol, dA)) return false;
    double e1[3], e2[3], na[3], nb[3], D[3];
    sub(A[1], A[0], e1), sub(A[2], A[0], e2), cross(e1, e2, na);
    sub(B[1], B[0], e1), sub(B[2], B[0], e2), cross(e1, e2, nb);
    cross(na, nb, D);
    const double l = std::sqrt(dot(D, D));
    if (l < 1e-300) return false;
    for (double &x : D) x /= l;
    double a0, a1, b0, b1;
    piece(A, dA, D, a0, a1);
    piece(B, dB, D, b0, b1);
    return std::min(a1, b1) - std::max(a0, b0) > tol;
}

// Ray o + t d (t >= 0) against triangle (a, b, c): t, or -1. front: only where the ray goes into the face (d . n < 0).
// behind: a start up to this far past the face still hits it, at 0 (already touching).
double ray_tri(const double *o, const double *d, const double *a, const double *b, const double *c, bool front, double behind = 1e-9) {
    double e1[3], e2[3], p[3], q[3], s[3];
    sub(b, a, e1), sub(c, a, e2);
    if (front) { double n[3]; cross(e1, e2, n); if (dot(n, d) >= 0) return -1; }
    cross(d, e2, p);
    const double det = dot(e1, p);
    if (std::fabs(det) < 1e-18) return -1;
    const double inv = 1 / det;
    sub(o, a, s);
    const double u = dot(s, p) * inv;
    if (u < -1e-12 || u > 1 + 1e-12) return -1;
    cross(s, e1, q);
    const double v = dot(d, q) * inv;
    if (v < -1e-12 || u + v > 1 + 1e-12) return -1;
    const double t = dot(e2, q) * inv;
    return t >= -behind ? std::max(0.0, t) : -1;
}

// Inside by ray parity (a slightly tilted ray so it does not run along edges).
bool inside(const Body &B, const double *p) {
    static const double d[3] = {0.5773502691896258, 0.5773502691896257, 0.5773502691896259 + 1.3e-7};
    Box q;
    q.add(p);
    double far[3] = {p[0] + d[0] * 1e7, p[1] + d[1] * 1e7, p[2] + d[2] * 1e7};
    q.add(far);
    int n = 0;
    B.tris.query(q, [&](int t) {
        if (ray_tri(p, d, B.v(B.I[3 * t]), B.v(B.I[3 * t + 1]), B.v(B.I[3 * t + 2]), false) > 1e-12) ++n;
    });
    return n % 2 == 1;
}

bool collide(const Body &A, const Body &B, double tol) {
    if (!A.all.hits(B.all, -tol)) return false;
    bool hit = false;
    for (std::size_t t = 0; t < B.tb.size() && !hit; ++t) {
        if (!A.all.hits(B.tb[t], -tol)) continue;
        const double *bt[3] = {B.v(B.I[3 * t]), B.v(B.I[3 * t + 1]), B.v(B.I[3 * t + 2])};
        A.tris.query(B.tb[t], [&](int s) {
            if (hit) return;
            const double *at[3] = {A.v(A.I[3 * s]), A.v(A.I[3 * s + 1]), A.v(A.I[3 * s + 2])};
            if (tri_overlap(at, bt, tol)) hit = true;
        });
    }
    if (hit) return true;
    // no crossing surfaces: one inside the other (a triangle centre, so a flush vertex does not decide it)
    auto centre_in = [&](const Body &X, const Body &Y) {
        double c[3];
        for (int k = 0; k < 3; ++k) c[k] = (X.v(X.I[0])[k] + X.v(X.I[1])[k] + X.v(X.I[2])[k]) / 3;
        for (int k = 0; k < 3; ++k) if (c[k] < Y.all.lo[k] + tol || c[k] > Y.all.hi[k] - tol) return false;
        return inside(Y, c);
    };
    return centre_in(B, A) || centre_in(A, B);
}

// How far B can travel along unit d (up to mx) before it touches A.
constexpr double TOUCH = 1e-4;  // mm

double gap(const Body &A, const Body &B, const double *d, double mx) {
    double best = mx;
    auto swept = [&](const Box &b, double s) {
        Box q = b;
        for (int k = 0; k < 3; ++k) q.lo[k] = std::min(b.lo[k], b.lo[k] + s * d[k]) - 1e-9, q.hi[k] = std::max(b.hi[k], b.hi[k] + s * d[k]) + 1e-9;
        return q;
    };
    // B's vertices forward into A's faces, A's vertices backward into B's faces
    for (int pass = 0; pass < 2; ++pass) {
        const Body &M = pass ? A : B, &S = pass ? B : A;
        const double dd[3] = {pass ? -d[0] : d[0], pass ? -d[1] : d[1], pass ? -d[2] : d[2]};
        const std::size_t nv = M.P.size() / 3;
        for (std::size_t i = 0; i < nv; ++i) {
            const double *o = M.v(static_cast<int>(i));
            Box p;
            p.add(o);
            if (!S.all.hits(swept(p, best), 1e-9)) continue;
            S.tris.query(swept(p, best), [&](int t) {
                // TOUCH: a body resting on a face is often a hair inside it (box bounds from float render data, moves
                // by sums): that is touching (gap 0), else an edge further on wins (emulator run 46390934374: a box on
                // the top read a 2 mm gap at its side's diagonal and sank 2 mm in on release)
                const double r = ray_tri(o, dd, S.v(S.I[3 * t]), S.v(S.I[3 * t + 1]), S.v(S.I[3 * t + 2]), true, TOUCH);
                if (r >= 0 && r < best) best = r;
            });
        }
    }
    // edge against edge: p0 + s e + t d = q0 + u f, 0 <= s, u <= 1, 0 < t < best
    for (std::size_t i = 0; i < B.E.size(); i += 2) {
        const double *p0 = B.v(B.E[i]), *p1 = B.v(B.E[i + 1]);
        const Box q = swept(B.eb[i / 2], best);
        if (!A.all.hits(q)) continue;
        double e[3];
        sub(p1, p0, e);
        A.edges.query(q, [&](int j) {
            const double *q0 = A.v(A.E[2 * j]), *q1 = A.v(A.E[2 * j + 1]);
            double f[3], w[3], n[3];
            sub(q1, q0, f), sub(q0, p0, w);
            cross(e, f, n);  // solve [e -f d] [s u t] = w by Cramer
            const double det = dot(n, d);
            if (std::fabs(det) < 1e-12 * std::sqrt(dot(e, e) * dot(f, f))) return;
            double c1[3], c2[3];
            cross(w, f, c1), cross(e, w, c2);
            const double t = dot(n, w) / det, s = dot(c1, d) / det, u = -dot(c2, d) / det;
            if (t > 1e-9 && t < best && s >= -1e-12 && s <= 1 + 1e-12 && u >= -1e-12 && u <= 1 + 1e-12) best = t;
        });
    }
    return best;
}

} // namespace

extern "C" int skycore_collide(const ss_mesh *a, const ss_mesh *b, const double off[3], double tol) {
    try {
        const Body A(a, nullptr), B(b, off);
        if (!A.ok || !B.ok) return -1;
        return collide(A, B, tol > 0 ? tol : 1e-6) ? 1 : 0;
    } catch (const std::exception &) {
        return -1;
    }
}

extern "C" double skycore_gap(const ss_mesh *a, const ss_mesh *b, const double off[3], const double dir[3], double max) {
    try {
        const double l = std::sqrt(dir[0] * dir[0] + dir[1] * dir[1] + dir[2] * dir[2]);
        if (!(l > 0)) return -1;
        const double d[3] = {dir[0] / l, dir[1] / l, dir[2] / l};
        const Body A(a, nullptr), B(b, off);
        if (!A.ok || !B.ok) return -1;
        return gap(A, B, d, max);
    } catch (const std::exception &) {
        return -1;
    }
}
