// Faces and edges of a body (milestone 6, step 6.2), ported from the web build v27 (reference/solidsketch_v27.html):
// meshTopology (welded vertices, triangle normals, sliver triangles), smoothSurfaces (a face is a whole smooth surface:
// a cylinder wall is one face; a sliver along an edge is no face of its own and makes no edge), featureEdges with
// finishMesh's tangent boundaries (the lines drawn), surfaceInfo, surfCylinder (radius of a round face) and edgeChains
// (the edges a tap picks). The web build works on float32 display meshes; here the exact mesh rounded to double.
// Also the picking that goes with them: rayMesh, edgeAt and chainScreenDist, and sliceSurface's search for the
// triangles of a face near a point, which tests each triangle's box (v27), so the long triangles of a big flat face
// are found.
#include "sscore.h"

#include "mesh_handle.hpp"
#include "surfaces.hpp"

#include <CGAL/boost/graph/iterator.h>

#include <algorithm>
#include <array>
#include <cmath>
#include <cstdint>
#include <cstdlib>
#include <cstring>
#include <functional>
#include <limits>
#include <map>
#include <memory>
#include <mutex>
#include <set>
#include <unordered_map>
#include <unordered_set>
#include <vector>

namespace ss {
namespace {

const double kPi = 3.14159265358979323846;
const double kEdgeAngle = 12;  // web: EDGE_ANGLE, below this two triangles are one smooth surface

using Vec = std::array<double, 3>;
Vec sub(const Vec &a, const Vec &b) { return {a[0] - b[0], a[1] - b[1], a[2] - b[2]}; }
Vec cross(const Vec &a, const Vec &b) { return {a[1] * b[2] - a[2] * b[1], a[2] * b[0] - a[0] * b[2], a[0] * b[1] - a[1] * b[0]}; }
double dot(const Vec &a, const Vec &b) { return a[0] * b[0] + a[1] * b[1] + a[2] * b[2]; }
double len(const Vec &a) { return std::sqrt(dot(a, a)); }
Vec norm(const Vec &a) {
    const double l = len(a);
    return l > 0 ? Vec{a[0] / l, a[1] / l, a[2] / l} : Vec{0, 0, 0};
}

uint64_t edge_key(int a, int b) {
    const auto lo = static_cast<uint64_t>(std::min(a, b)), hi = static_cast<uint64_t>(std::max(a, b));
    return lo << 32 | hi;
}

struct EdgeRec {
    int a, b;               // welded vertices, in the order the first triangle has them
    std::vector<int> tris;  // the triangles that share it
};

// web: meshTopology
struct Topology {
    int nt = 0;
    const std::vector<double> &P;
    const std::vector<int> &I;
    std::vector<double> N, area;
    std::vector<char> D;  // degenerate: a sliver whose normal is noise
    std::vector<EdgeRec> edges;
    std::unordered_map<uint64_t, int> edge_of;
    double diag = 1;

    Topology(const std::vector<double> &p, const std::vector<int> &i) : P(p), I(i) {
        nt = static_cast<int>(I.size() / 3);
        double lo[3] = {std::numeric_limits<double>::infinity(), std::numeric_limits<double>::infinity(),
                        std::numeric_limits<double>::infinity()};
        double hi[3] = {-lo[0], -lo[1], -lo[2]};
        for (size_t k = 0; k < P.size(); k += 3)
            for (int j = 0; j < 3; ++j) lo[j] = std::min(lo[j], P[k + j]), hi[j] = std::max(hi[j], P[k + j]);
        diag = P.empty() ? 1 : std::hypot(hi[0] - lo[0], hi[1] - lo[1], hi[2] - lo[2]);
        if (!(diag > 0)) diag = 1;
        N.assign(3 * nt, 0);
        area.assign(nt, 0);
        D.assign(nt, 0);
        const double min_alt = 2e-6 * diag, min_area = 1e-12 * diag * diag;
        for (int t = 0; t < nt; ++t) {
            const Vec a = at(I[3 * t]), b = at(I[3 * t + 1]), c = at(I[3 * t + 2]);
            const Vec u = sub(b, a), v = sub(c, a), n = cross(u, v);
            const double l = len(n);
            double longest = std::max({len(u), len(v), len(sub(c, b))});
            if (!(longest > 0)) longest = 1;
            area[t] = l / 2;
            if (l < 1e-30 || l / 2 < min_area || l / longest < min_alt) D[t] = 1;
            else for (int j = 0; j < 3; ++j) N[3 * t + j] = n[j] / l;
        }
        for (int t = 0; t < nt; ++t)
            for (int e = 0; e < 3; ++e) {
                const int a = I[3 * t + e], b = I[3 * t + (e + 1) % 3];
                if (a == b) continue;
                const auto k = edge_key(a, b);
                auto it = edge_of.find(k);
                if (it == edge_of.end()) {
                    it = edge_of.emplace(k, static_cast<int>(edges.size())).first;
                    edges.push_back({a, b, {}});
                }
                edges[it->second].tris.push_back(t);
            }
    }
    Vec at(int v) const { return {P[3 * v], P[3 * v + 1], P[3 * v + 2]}; }
    double tdot(int s, int t) const { return N[3 * s] * N[3 * t] + N[3 * s + 1] * N[3 * t + 1] + N[3 * s + 2] * N[3 * t + 2]; }
    const EdgeRec *edge(int a, int b) const {
        const auto it = edge_of.find(edge_key(a, b));
        return it == edge_of.end() ? nullptr : &edges[it->second];
    }
};

// web: smoothSurfaces(topo, EDGE_ANGLE, P, I) (no Manifold run ids here, so no `origin` and no WHOLE_RUNS)
// run: per triangle, the piece of construction it came from (step 6.6d, web: Manifold's original ids, md.origin), or
// null. Triangles of different runs never join one face (web canJoin), and the triangles of a "whole" run (a lifted
// hole's wall) are one face per connected piece whatever the angles (web WHOLE_RUNS).
std::vector<int> smooth_surfaces(const Topology &tp, int *count, const std::vector<int> *run = nullptr) {
    const int nt = tp.nt;
    const auto &D = tp.D;
    const auto &P = tp.P;
    const auto &I = tp.I;
    const double cos_limit = std::cos(kEdgeAngle * kPi / 180);
    std::vector<int> parent(nt);
    std::vector<char> real(nt);
    for (int i = 0; i < nt; ++i) parent[i] = i, real[i] = D[i] ? 0 : 1;  // does the group hold a real triangle?
    const auto find = [&](int i) {
        while (parent[i] != i) parent[i] = parent[parent[i]], i = parent[i];
        return i;
    };
    const auto unite = [&](int a, int b) {
        a = find(a), b = find(b);
        if (a != b) parent[a] = b, real[b] |= real[a];
    };

    // Flat patches (exactly coplanar neighbours); across a smooth edge two patches only join when they are strips of
    // similar width (the facets of one cylinder), so a large flat face never swallows a thin strip that is tangent to it
    std::vector<int> pp(nt);
    for (int i = 0; i < nt; ++i) pp[i] = i;
    const auto pf = [&](int i) {
        while (pp[i] != i) pp[i] = pp[pp[i]], i = pp[i];
        return i;
    };
    const double tol = 1e-6 * tp.diag;
    for (const auto &e : tp.edges) {
        const auto &tris = e.tris;
        if (tris.size() != 2 || D[tris[0]] || D[tris[1]] || tp.tdot(tris[0], tris[1]) < 0.999) continue;
        if (run && (*run)[tris[0]] != (*run)[tris[1]]) continue;  // step 6.6d: a patch stays in its run
        // coplanar: the smaller triangle's corners lie on the larger one's plane (the better-shaped one decides)
        const int big = tp.area[tris[0]] >= tp.area[tris[1]] ? tris[0] : tris[1], small = big == tris[0] ? tris[1] : tris[0];
        const Vec o = tp.at(I[3 * big]);
        bool ok = true;
        for (int k = 0; k < 3; ++k) {
            const Vec c = sub(tp.at(I[3 * small + k]), o);
            if (std::fabs(tp.N[3 * big] * c[0] + tp.N[3 * big + 1] * c[1] + tp.N[3 * big + 2] * c[2]) > tol) ok = false;
        }
        if (ok) {
            const int a = pf(tris[0]), b = pf(tris[1]);
            if (a != b) pp[a] = b;
        }
    }
    std::vector<int> patch_of(nt);
    std::unordered_map<int, std::vector<int>> patch_verts;
    for (int t = 0; t < nt; ++t) {
        const int r = pf(t);
        patch_of[t] = r;
        auto &s = patch_verts[r];
        for (int k = 0; k < 3; ++k) s.push_back(I[3 * t + k]);
    }
    for (auto &kv : patch_verts) {
        std::sort(kv.second.begin(), kv.second.end());
        kv.second.erase(std::unique(kv.second.begin(), kv.second.end()), kv.second.end());
    }

    struct Key {
        int p, a, b;
        bool operator==(const Key &o) const { return p == o.p && a == o.a && b == o.b; }
    };
    struct KeyHash {
        size_t operator()(const Key &k) const {
            uint64_t h = static_cast<uint32_t>(k.p) * 0x9E3779B97F4A7C15ull;
            h ^= static_cast<uint32_t>(k.a) + 0x9E3779B97F4A7C15ull + (h << 6) + (h >> 2);
            h ^= static_cast<uint32_t>(k.b) + 0x9E3779B97F4A7C15ull + (h << 6) + (h >> 2);
            return static_cast<size_t>(h);
        }
    };
    std::unordered_map<Key, double, KeyHash> width_cache, along_cache;
    // how far a patch reaches away from the line a-b, and how far it spreads along it
    const auto width_across = [&](int patch, int a, int b) {
        const Key key{patch, a, b};
        const auto it = width_cache.find(key);
        if (it != width_cache.end()) return it->second;
        const Vec A = tp.at(a), d = norm(sub(tp.at(b), A));
        double w = 0;
        for (int c : patch_verts[patch]) {
            const Vec x = sub(tp.at(c), A);
            const double f = dot(x, d), d2 = dot(x, x) - f * f;
            if (d2 > w) w = d2;
        }
        w = std::sqrt(w);
        width_cache.emplace(key, w);
        return w;
    };
    const auto extent_along = [&](int patch, int a, int b) {
        const Key key{patch, a, b};
        const auto it = along_cache.find(key);
        if (it != along_cache.end()) return it->second;
        const Vec A = tp.at(a), d = norm(sub(tp.at(b), A));
        double lo = std::numeric_limits<double>::infinity(), hi = -lo;
        for (int c : patch_verts[patch]) {
            const double f = dot(sub(tp.at(c), A), d);
            lo = std::min(lo, f), hi = std::max(hi, f);
        }
        const double w = hi - lo;
        along_cache.emplace(key, w);
        return w;
    };
    // two flat patches at a smooth edge: a large flat face never swallows a thin strip beside it
    const auto can_join = [&](int t, int u, int a, int b) {
        if (run && (*run)[t] != (*run)[u]) return false;  // web: never across runs
        const double wa = width_across(patch_of[t], a, b), wb = width_across(patch_of[u], a, b);
        if (!(std::max(wa, wb) > 0.15 * tp.diag && std::min(wa, wb) < 0.3 * std::max(wa, wb))) return true;
        // the wide one is only a sliver along the edge: a long facet running away from it is part of one curved surface
        const int big = wa >= wb ? patch_of[t] : patch_of[u];
        return extent_along(big, a, b) < 0.2 * std::max(wa, wb);
    };
    // a sliver along an edge: no width across it for the body's size AND very thin for its own length along the edge
    const auto slim = [&](int pt, int a, int b) {
        const double w = width_across(pt, a, b);
        return w < 1e-3 * tp.diag && w < 0.08 * extent_along(pt, a, b);
    };
    const double crease_cos = std::cos(1.5 * kPi / 180), bend_cos = std::cos(3 * kPi / 180);
    const auto long_strips = [&](int t, int u, int a, int b) {
        return width_across(patch_of[t], a, b) > 0.02 * tp.diag && width_across(patch_of[u], a, b) > 0.02 * tp.diag;
    };
    const auto dir_of = [&](int p, int q) { return norm(sub(tp.at(q), tp.at(p))); };
    // the bend across a triangle's other edges (to real neighbours): along a cone or cylinder the small step between
    // strips; a seam bends far more than that
    const auto other_bend = [&](int t, int a, int b) {
        double m = 0;
        const Vec ab = dir_of(a, b);
        for (int e = 0; e < 3; ++e) {
            const int p = I[3 * t + e], q = I[3 * t + (e + 1) % 3];
            if ((p == a && q == b) || (p == b && q == a) || p == q) continue;
            if (std::fabs(dot(dir_of(p, q), ab)) > 0.7) continue;  // the rest of a zig-zag seam
            const EdgeRec *rec = tp.edge(p, q);
            if (!rec) continue;
            for (int w : rec->tris)
                if (w != t && !D[w]) {
                    const double d = tp.tdot(t, w);
                    if (d > -0.5) m = std::max(m, std::acos(std::min(1.0, d)));
                }
        }
        return m;
    };
    const auto bend_seam = [&](int t, int u, int a, int b) {
        const double ang = std::acos(std::min(1.0, tp.tdot(t, u)));
        if (ang < 1.5 * kPi / 180) return false;
        const double o = std::max(other_bend(t, a, b), other_bend(u, a, b));
        return ang > 1.8 * std::max(o, 0.2 * kPi / 180);  // an oval wall bends more round its tight side
    };
    // a ruled crease: two flat strips that each run a long way straight away from their shared edge, at a real angle
    const auto ruled_crease = [&](int t, int u, int a, int b) {
        if (bend_seam(t, u, a, b) && long_strips(t, u, a, b)) return true;
        if (tp.tdot(t, u) >= crease_cos) return false;
        for (int pt : {patch_of[t], patch_of[u]}) {
            const double w = width_across(pt, a, b);
            if (!(w > 0.02 * tp.diag) || extent_along(pt, a, b) > 0.25 * w) return false;
        }
        return true;
    };
    for (const auto &e : tp.edges) {
        const int a = e.a, b = e.b;
        std::vector<int> good;
        for (int t : e.tris) if (!D[t]) good.push_back(t);
        // an edge four triangles share (two strips touching at an X): join each pair that runs on smoothly
        if (good.size() > 2) {
            for (size_t i = 0; i < good.size(); ++i)
                for (size_t j = i + 1; j < good.size(); ++j) {
                    const int t = good[i], u = good[j];
                    if (tp.tdot(t, u) < cos_limit) continue;
                    if (patch_of[t] != patch_of[u] && (!can_join(t, u, a, b) || ruled_crease(t, u, a, b) ||
                        (tp.tdot(t, u) < bend_cos && (slim(patch_of[t], a, b) || slim(patch_of[u], a, b))))) continue;
                    unite(t, u);
                }
            continue;
        }
        if (good.size() != 2 || tp.tdot(good[0], good[1]) < cos_limit) continue;
        if (run && (*run)[good[0]] != (*run)[good[1]]) continue;  // step 6.6d: never across runs
        const int t = good[0], u = good[1];
        if (patch_of[t] != patch_of[u] && !can_join(t, u, a, b)) continue;
        if (patch_of[t] != patch_of[u] && ruled_crease(t, u, a, b)) continue;
        // a patch with no width across this edge is a sliver lying along it: it bridges nothing
        if (patch_of[t] != patch_of[u] && tp.tdot(t, u) < bend_cos && (slim(patch_of[t], a, b) || slim(patch_of[u], a, b)))
            continue;
        unite(t, u);
    }

    // Flat faces split by a run of slivers (a slit of no width): the real triangles round one run of slivers that lie
    // in one plane are one flat face
    {
        std::vector<int> dp(nt, -1);
        const auto df = [&](int t) {
            int r = dp[t];
            if (r < 0) { dp[t] = t; return t; }
            while (r != t) t = r, r = dp[t];
            return t;
        };
        std::vector<int> nb_slot(nt, -1);
        std::vector<std::pair<int, std::vector<int>>> real_nb;  // sliver -> its real neighbours, in first-seen order
        for (const auto &e : tp.edges) {
            std::vector<int> ds;
            for (int t : e.tris) if (D[t]) ds.push_back(t);
            if (ds.empty()) continue;
            for (size_t i = 1; i < ds.size(); ++i) {
                const int a = df(ds[0]), b = df(ds[i]);
                if (a != b) dp[a] = b;
            }
            for (int t : ds)
                for (int u : e.tris)
                    if (!D[u]) {
                        if (nb_slot[t] < 0) nb_slot[t] = static_cast<int>(real_nb.size()), real_nb.push_back({t, {}});
                        auto &L = real_nb[nb_slot[t]].second;
                        if (std::find(L.begin(), L.end(), u) == L.end()) L.push_back(u);
                    }
        }
        std::unordered_map<int, int> run_slot;
        std::vector<std::vector<int>> by_run;
        for (const auto &kv : real_nb) {
            const int r = df(kv.first);
            auto it = run_slot.find(r);
            if (it == run_slot.end()) it = run_slot.emplace(r, static_cast<int>(by_run.size())).first, by_run.emplace_back();
            auto &S = by_run[it->second];
            for (int u : kv.second) if (std::find(S.begin(), S.end(), u) == S.end()) S.push_back(u);
        }
        const auto on_plane = [&](int x, int y) {
            const Vec o = tp.at(I[3 * x]);
            for (int k = 0; k < 3; ++k) {
                const Vec c = sub(tp.at(I[3 * y + k]), o);
                if (std::fabs(tp.N[3 * x] * c[0] + tp.N[3 * x + 1] * c[1] + tp.N[3 * x + 2] * c[2]) > tol) return false;
            }
            return true;
        };
        for (const auto &L : by_run) {
            if (L.size() < 2 || L.size() > 24) continue;
            for (size_t i = 0; i < L.size(); ++i)
                for (size_t j = i + 1; j < L.size(); ++j) {
                    const int x = L[i], y = L[j];
                    if (tp.tdot(x, y) >= 0.999 && on_plane(x, y) && on_plane(y, x) && (!run || (*run)[x] == (*run)[y])) unite(x, y);
                }
        }
    }

    // Slivers: the real triangles around a sliver are joined when their normals agree (a thin scrap at a seam must not
    // cut a cylinder wall in two), and the sliver itself joins one of them
    {
        std::vector<int> slot(nt, -1);
        std::vector<std::pair<int, std::vector<int>>> around;
        for (const auto &e : tp.edges) {
            bool deg = false;
            for (int t : e.tris) if (D[t]) { deg = true; break; }
            if (!deg) continue;
            for (int t : e.tris) {
                if (!D[t]) continue;
                if (slot[t] < 0) slot[t] = static_cast<int>(around.size()), around.push_back({t, {}});
                auto &A = around[slot[t]].second;
                for (int u : e.tris) if (u != t && std::find(A.begin(), A.end(), u) == A.end()) A.push_back(u);
            }
        }
        // the sliver's longest edge stands in for the shared edge when two real neighbours are compared by width
        const auto sliver_line = [&](int t) {
            double best = -1;
            std::array<int, 2> ab{-1, -1};
            for (int e = 0; e < 3; ++e) {
                const int a = I[3 * t + e], b = I[3 * t + (e + 1) % 3];
                const double l = len(sub(tp.at(a), tp.at(b)));
                if (l > best) best = l, ab = {a, b};
            }
            return ab;
        };
        const auto similar = [&](int t, int u, const std::array<int, 2> &line) {
            if (patch_of[t] == patch_of[u] || line[0] == line[1]) return true;
            return can_join(t, u, line[0], line[1]) && !ruled_crease(t, u, line[0], line[1]);  // never across a seam
        };
        for (int pass = 0; pass < 3; ++pass)
            for (const auto &kv : around) {
                const int t = kv.first;
                std::vector<int> good;
                for (int u : kv.second) if (!D[u] || find(u) != u) good.push_back(u);
                const auto line = sliver_line(t);
                for (size_t i = 0; i < good.size(); ++i)
                    for (size_t j = i + 1; j < good.size(); ++j)
                        if (!D[good[i]] && !D[good[j]] && tp.tdot(good[i], good[j]) >= cos_limit &&
                            similar(good[i], good[j], line)) unite(good[i], good[j]);
                // a sliver attaches to one surface only: once in a group with real triangles it bridges nothing more
                if (!good.empty() && !real[find(t)]) {
                    int target = -1;
                    for (int u : good) if (!run || (*run)[u] == (*run)[t]) { target = u; break; }
                    for (int u : good) if (!D[u] && (!run || (*run)[u] == (*run)[t])) { target = u; break; }
                    if (target >= 0) unite(t, target);
                }
            }
    }

    // Crumbs: a group too small to see or tap joins the biggest group it touches
    {
        const double crumb = 1e-5 * tp.diag * tp.diag;
        std::vector<double> ga(nt);
        std::vector<int> best(nt, -1), order;
        for (int pass = 0; pass < 3; ++pass) {
            std::fill(ga.begin(), ga.end(), 0.0);
            for (int t = 0; t < nt; ++t) ga[find(t)] += tp.area[t];
            for (int r : order) best[r] = -1;
            order.clear();
            for (const auto &e : tp.edges)
                for (int t : e.tris) {
                    const int rt = find(t);
                    if (ga[rt] >= crumb) continue;
                    for (int u : e.tris) {
                        const int ru = find(u);
                        if (ru == rt) continue;
                        if (run && (*run)[t] != (*run)[u]) continue;  // step 6.6d: a crumb stays in its own run
                        const int cur = best[rt];
                        if (cur < 0) order.push_back(rt);
                        if (cur < 0 || ga[ru] > ga[cur]) best[rt] = ru;
                    }
                }
            bool any = false;
            for (int rt : order)
                if (find(rt) != find(best[rt])) unite(rt, best[rt]), any = true;
            if (!any) break;
        }
    }

    // Scraps: a small face (under 1 % of the body's area, at most 40 triangles) meeting a bigger one at under 20
    // degrees is part of it; it joins the neighbour it shares the most edge with
    {
        double total = 0;
        for (int t = 0; t < nt; ++t) total += tp.area[t];
        const double scrap_cos = std::cos(20 * kPi / 180);
        std::vector<double> ga(nt);
        std::vector<int> gn(nt);
        for (int pass = 0; pass < 4; ++pass) {
            std::fill(ga.begin(), ga.end(), 0.0);
            std::fill(gn.begin(), gn.end(), 0);
            for (int t = 0; t < nt; ++t) ga[find(t)] += tp.area[t], gn[find(t)]++;
            std::unordered_map<int, int> slot;
            std::vector<std::pair<int, std::vector<std::pair<int, double>>>> shared;  // scrap -> (neighbour, edge length)
            for (const auto &e : tp.edges) {
                if (e.tris.size() != 2) continue;
                const int t = e.tris[0], u = e.tris[1];
                if (D[t] || D[u]) continue;
                const int rt = find(t), ru = find(u);
                if (rt == ru || tp.tdot(t, u) < scrap_cos) continue;
                if (run && (*run)[t] != (*run)[u]) continue;  // step 6.6d: never across runs
                const double l = len(sub(tp.at(e.a), tp.at(e.b)));
                for (const auto &xy : {std::pair<int, int>{rt, ru}, std::pair<int, int>{ru, rt}}) {
                    const int x = xy.first, y = xy.second;
                    if (!(ga[x] < 0.01 * total && gn[x] <= 40 && ga[y] > ga[x])) continue;
                    auto it = slot.find(x);
                    if (it == slot.end()) it = slot.emplace(x, static_cast<int>(shared.size())).first, shared.push_back({x, {}});
                    auto &m = shared[it->second].second;
                    auto f = std::find_if(m.begin(), m.end(), [&](const std::pair<int, double> &p) { return p.first == y; });
                    if (f == m.end()) m.push_back({y, l});
                    else f->second += l;
                }
            }
            bool any = false;
            for (const auto &kv : shared) {
                int best = -1;
                double bl = 0;
                for (const auto &yl : kv.second) if (yl.second > bl) bl = yl.second, best = yl.first;
                if (best >= 0 && find(kv.first) != find(best)) unite(kv.first, best), any = true;
            }
            if (!any) break;
        }
    }

    // whole runs (run > 0): one face per connected piece of the run (web WHOLE_RUNS)
    std::vector<int> whole;
    if (run) {
        std::vector<int> wp(nt);
        for (int t = 0; t < nt; ++t) wp[t] = t;
        const std::function<int(int)> wf = [&](int t) {
            while (wp[t] != t) wp[t] = wp[wp[t]], t = wp[t];
            return t;
        };
        for (const auto &e : tp.edges)
            for (size_t i = 1; i < e.tris.size(); ++i) {
                const int x = e.tris[0], y = e.tris[i];
                if ((*run)[x] > 0 && (*run)[x] == (*run)[y]) {
                    const int a = wf(x), b = wf(y);
                    if (a != b) wp[a] = b;
                }
            }
        for (int t = 0; t < nt; ++t)
            if ((*run)[t] > 0) wp[t] = wf(t);
        whole = std::move(wp);
    }
    std::vector<int> ids(2 * nt, -1), surf(nt);
    int n = 0;
    for (int t = 0; t < nt; ++t) {
        const int r = (run && (*run)[t] > 0) ? nt + whole[t] : find(t);  // a whole run's piece is its own face
        if (ids[r] < 0) ids[r] = n++;
        surf[t] = ids[r];
    }
    *count = n;
    return surf;
}

// web: featureEdges(topo, P, EDGE_ANGLE, surfID) and finishMesh's tangent boundaries between faces
std::vector<float> draw_lines(const Topology &tp, const std::vector<int> &surf) {
    const double cos_limit = std::cos(kEdgeAngle * kPi / 180);
    std::vector<float> out;
    const auto push = [&](const EdgeRec &e) {
        for (int v : {e.a, e.b})
            for (int k = 0; k < 3; ++k) out.push_back(static_cast<float>(tp.P[3 * v + k]));
    };
    for (const auto &e : tp.edges) {
        const auto &tris = e.tris;
        // a crease inside one smooth surface is not a CAD edge
        if (tris.size() == 2 && surf[tris[0]] == surf[tris[1]]) continue;
        bool sharp = false;
        for (size_t i = 0; i < tris.size() && !sharp; ++i) {
            if (tp.D[tris[i]]) continue;
            for (size_t j = i + 1; j < tris.size(); ++j) {
                if (tp.D[tris[j]]) continue;
                if (tp.tdot(tris[i], tris[j]) < cos_limit) { sharp = true; break; }
            }
        }
        if (sharp) push(e);
    }
    // tangent boundaries between faces are drawn too; edges beside a sliver are left out
    const double tiny = 1e-9 * tp.diag;
    for (const auto &e : tp.edges) {
        const auto &tris = e.tris;
        if (tris.size() != 2 || surf[tris[0]] == surf[tris[1]] || tp.D[tris[0]] || tp.D[tris[1]]) continue;
        if (tp.tdot(tris[0], tris[1]) < cos_limit) continue;  // already drawn as a sharp edge
        if (len(sub(tp.at(e.a), tp.at(e.b))) <= tiny) continue;
        push(e);
    }
    return out;
}

// web: surfaceInfo (plus xtFaceArea's area of all of a face's triangles)
std::vector<Surface> surface_info(const Topology &tp, const std::vector<int> &surf, int count) {
    std::vector<Surface> S(count);
    for (int t = 0; t < tp.nt; ++t) {
        Surface &s = S[surf[t]];
        s.full_area += tp.area[t];
        if (tp.D[t]) continue;
        const double a = tp.area[t];
        s.area += a;
        for (int k = 0; k < 3; ++k) {
            s.n[k] += tp.N[3 * t + k] * a;
            s.c[k] += a * (tp.P[3 * tp.I[3 * t] + k] + tp.P[3 * tp.I[3 * t + 1] + k] + tp.P[3 * tp.I[3 * t + 2] + k]) / 3;
        }
    }
    for (auto &s : S) {
        if (s.area > 0) for (double &c : s.c) c /= s.area;
        const double l = std::hypot(s.n[0], s.n[1], s.n[2]);
        if (l > 1e-12) for (double &n : s.n) n /= l;
    }
    const double cos2 = std::cos(2 * kPi / 180);
    for (int t = 0; t < tp.nt; ++t) {
        if (tp.D[t]) continue;
        Surface &s = S[surf[t]];
        if (s.planar && tp.N[3 * t] * s.n[0] + tp.N[3 * t + 1] * s.n[1] + tp.N[3 * t + 2] * s.n[2] < cos2) s.planar = false;
    }
    return S;
}

// web: edgeChains: per pair of faces, their shared edges walked into chains, broken where they branch or turn more
// than 45 degrees
std::vector<Chain> edge_chains(const Topology &tp, const std::vector<int> &surf) {
    struct Group {
        int sa, sb;
        std::unordered_map<int, int> slot;
        std::vector<std::pair<int, std::vector<int>>> adj;  // vertex -> neighbours, in first-seen order
        std::vector<int> &nb(int v) {
            auto it = slot.find(v);
            if (it == slot.end()) it = slot.emplace(v, static_cast<int>(adj.size())).first, adj.push_back({v, {}});
            return adj[it->second].second;
        }
    };
    std::map<std::pair<int, int>, int> group_of;
    std::vector<Group> groups;
    for (const auto &e : tp.edges) {
        if (e.tris.size() != 2) continue;
        const int sa = surf[e.tris[0]], sb = surf[e.tris[1]];
        if (sa == sb) continue;
        const auto gk = std::make_pair(std::min(sa, sb), std::max(sa, sb));
        auto it = group_of.find(gk);
        if (it == group_of.end()) {
            it = group_of.emplace(gk, static_cast<int>(groups.size())).first;
            groups.push_back(Group{gk.first, gk.second, {}, {}});
        }
        Group &g = groups[it->second];
        const int a = std::min(e.a, e.b), b = std::max(e.a, e.b);  // web: the key "a_b" split back
        g.nb(a).push_back(b);
        g.nb(b).push_back(a);
    }
    std::vector<Chain> out;
    const auto dir = [&](int a, int b) { return norm(sub(tp.at(b), tp.at(a))); };
    const double cos45 = std::cos(kPi / 4);
    for (Group &g : groups) {
        std::unordered_set<uint64_t> used;
        const auto is_break = [&](int v) {
            const auto &n = g.nb(v);
            if (n.size() != 2) return true;
            return dot(dir(n[0], v), dir(v, n[1])) < cos45;
        };
        const auto walk = [&](int start, int next) {
            std::vector<int> ids{start};
            int prev = start, cur = next;
            used.insert(edge_key(start, next));
            while (true) {
                ids.push_back(cur);
                if (cur == start || is_break(cur)) break;
                const auto &nb = g.nb(cur);
                const int nx = nb[0] == prev ? nb[1] : nb[0];
                if (used.count(edge_key(cur, nx))) break;
                used.insert(edge_key(cur, nx));
                prev = cur, cur = nx;
            }
            Chain ch;
            ch.sa = g.sa, ch.sb = g.sb;
            ch.closed = ids.size() > 2 && ids.front() == ids.back();
            for (size_t i = 1; i < ids.size(); ++i) ch.length += len(sub(tp.at(ids[i]), tp.at(ids[i - 1])));
            if (ch.closed) ids.pop_back();
            for (int v : ids) for (int k = 0; k < 3; ++k) ch.pts.push_back(tp.P[3 * v + k]);
            out.push_back(std::move(ch));
        };
        std::vector<int> keys;
        for (const auto &kv : g.adj) keys.push_back(kv.first);
        for (int s : keys)
            if (is_break(s)) {
                const auto nbs = g.nb(s);
                for (int n : nbs) if (!used.count(edge_key(s, n))) walk(s, n);
            }
        for (int s : keys) {
            const auto nbs = g.nb(s);
            for (int n : nbs) if (!used.count(edge_key(s, n))) walk(s, n);
        }
    }
    return out;
}

// web rebuildShading: per corner, the mean of the same face's triangles round that vertex, each weighted by its corner angle; slivers
// have no say. Owner 2026-11-16 (test.ss): only triangles within 30 degrees of the corner's own triangle count, so a large flat
// triangle next to a fillet that leaves it tangentially (one face) does not take the fillet's turned normals (bright triangles on the
// wall). A smooth surface (steps of a few degrees) shades exactly as before.
std::vector<float> face_shading(const Topology &tp, const std::vector<int> &surf, const std::vector<Surface> &surfs) {
    const int nt = tp.nt;
    const double cosLimit = std::cos(30.0 * 3.14159265358979323846 / 180);
    const auto angle_at = [&](int o, int p, int q) {
        const Vec u = sub(tp.at(p), tp.at(o)), v = sub(tp.at(q), tp.at(o));
        const double l = len(u) * len(v);
        return l > 0 ? std::acos(std::max(-1.0, std::min(1.0, dot(u, v) / l))) : 0.0;
    };
    std::unordered_map<int, std::vector<int>> around;  // welded vertex -> its triangles
    for (int t = 0; t < nt; ++t) for (int e = 0; e < 3; ++e) around[tp.I[3 * t + e]].push_back(t);
    std::vector<float> out(9 * static_cast<size_t>(nt));
    for (int t = 0; t < nt; ++t) {
        const int s = surf.empty() ? 0 : surf[t];
        const Vec nt0{tp.N[3 * t], tp.N[3 * t + 1], tp.N[3 * t + 2]};
        for (int e = 0; e < 3; ++e) {
            const int v = tp.I[3 * t + e];
            Vec n{0, 0, 0};
            for (int g : around[v]) {
                if (tp.D[g] || (surf.empty() ? 0 : surf[g]) != s) continue;
                const Vec ng{tp.N[3 * g], tp.N[3 * g + 1], tp.N[3 * g + 2]};
                if (!tp.D[t] && dot(ng, nt0) < cosLimit) continue;
                int k = 0;
                while (k < 3 && tp.I[3 * g + k] != v) ++k;
                const double w = angle_at(tp.I[3 * g + k], tp.I[3 * g + (k + 1) % 3], tp.I[3 * g + (k + 2) % 3]);
                for (int j = 0; j < 3; ++j) n[j] += w * ng[j];
            }
            double l = len(n);
            if (!(l > 1e-12)) {
                n = s >= 0 && s < static_cast<int>(surfs.size()) ? Vec{surfs[s].n[0], surfs[s].n[1], surfs[s].n[2]} : Vec{0, 0, 1};
                l = len(n);
                if (!(l > 1e-9)) n = {0, 0, 1}, l = 1;
            }
            for (int j = 0; j < 3; ++j) out[9 * t + 3 * e + j] = static_cast<float>(n[j] / l);
        }
    }
    return out;
}

} // namespace

Topo build_topo(const Mesh &m, const std::vector<int> *run) {
    Topo t;
    // welded vertices (web: meshTopology's canon, by exact position) and the triangles in render order
    std::vector<int> vid(m.num_vertices(), -1);
    std::map<std::array<double, 3>, int> by_pos;
    for (auto v : m.vertices()) {
        const auto &p = m.point(v);
        const std::array<double, 3> q{CGAL::to_double(p.x()), CGAL::to_double(p.y()), CGAL::to_double(p.z())};
        const auto it = by_pos.emplace(q, static_cast<int>(t.P.size() / 3));
        if (it.second) t.P.insert(t.P.end(), q.begin(), q.end());
        vid[v.idx()] = it.first->second;
    }
    for (auto f : m.faces())
        for (auto h : CGAL::halfedges_around_face(m.halfedge(f), m)) t.I.push_back(vid[m.target(h).idx()]);
    if (t.I.size() % 3) t.I.resize(t.I.size() / 3 * 3);

    const Topology tp(t.P, t.I);
    int count = 0;
    t.surf = smooth_surfaces(tp, &count, run && run->size() == t.I.size() / 3 ? run : nullptr);
    t.surfs = surface_info(tp, t.surf, count);
    t.lines = draw_lines(tp, t.surf);
    t.chains = edge_chains(tp, t.surf);
    t.diag = tp.diag;
    for (int k = 0; k < 3; ++k) t.lo[k] = t.P.empty() ? 0 : t.P[k], t.hi[k] = t.lo[k];
    for (size_t i = 0; i < t.P.size(); i += 3)
        for (int k = 0; k < 3; ++k) t.lo[k] = std::min(t.lo[k], t.P[i + k]), t.hi[k] = std::max(t.hi[k], t.P[i + k]);
    for (double a : tp.area) t.area += a;
    t.shade = face_shading(tp, t.surf, t.surfs);
    return t;
}

bool surface_cylinder(const Topo &tt, int surf, Cylinder *out) {
    if (surf < 0 || surf >= static_cast<int>(tt.surfs.size()) || tt.surfs[surf].planar) return false;
    const auto &P = tt.P;
    const auto &I = tt.I;
    const auto at = [&](int v) { return Vec{P[3 * v], P[3 * v + 1], P[3 * v + 2]}; };
    struct Facet {
        Vec n;
        double w;
        int t;
    };
    std::vector<int> tris;
    std::vector<Facet> nrm;
    int big = -1;
    double big_a = 0;
    const int nt = static_cast<int>(I.size() / 3);
    for (int t = 0; t < nt; ++t) {
        if (tt.surf[t] != surf) continue;
        const Vec a = at(I[3 * t]), n = cross(sub(at(I[3 * t + 1]), a), sub(at(I[3 * t + 2]), a));
        const double l = len(n);
        if (l < 1e-14) continue;
        tris.push_back(t);
        nrm.push_back({{n[0] / l, n[1] / l, n[2] / l}, l / 2, t});
        if (l > big_a) big_a = l, big = static_cast<int>(nrm.size()) - 1;
    }
    if (nrm.size() < 4) return false;
    {
        double tot = 0;
        for (const auto &n : nrm) tot += n.w;
        const int bt = nrm[big].t;
        std::vector<Facet> keep;
        for (const auto &n : nrm) if (n.w > 1e-5 * tot / nrm.size()) keep.push_back(n);
        if (keep.size() < 4) return false;
        nrm = keep;
        big = 0;
        for (size_t i = 0; i < nrm.size(); ++i) if (nrm[i].t == bt) { big = static_cast<int>(i); break; }
    }
    const Vec n0 = nrm[big].n;
    double best = 0;
    Vec ax{0, 0, 0};
    bool have = false;
    for (const auto &n : nrm) {
        const Vec x = cross(n0, n.n);
        const double l = len(x);
        if (l > best) best = l, ax = x, have = true;
    }
    if (!have || best < 0.05) return false;
    Vec a = norm(ax);
    // refine the axis: the direction most nearly perpendicular to every facet normal (largest eigenvector of tr I - C)
    {
        double C[9] = {0, 0, 0, 0, 0, 0, 0, 0, 0};
        for (const auto &n : nrm)
            for (int i = 0; i < 3; ++i)
                for (int j = 0; j < 3; ++j) C[3 * i + j] += n.w * n.n[i] * n.n[j];
        const double tr = C[0] + C[4] + C[8];
        double B[9];
        for (int k = 0; k < 9; ++k) B[k] = (k % 4 == 0 ? tr : 0) - C[k];
        for (int it = 0; it < 30; ++it) {
            const Vec q{B[0] * a[0] + B[1] * a[1] + B[2] * a[2], B[3] * a[0] + B[4] * a[1] + B[5] * a[2],
                        B[6] * a[0] + B[7] * a[1] + B[8] * a[2]};
            const double l = len(q);
            if (l < 1e-14) break;
            a = {q[0] / l, q[1] / l, q[2] / l};
        }
    }
    {
        double tot = 0, off = 0;
        for (const auto &n : nrm) {
            tot += n.w;
            if (std::fabs(dot(n.n, a)) > 0.02) off += n.w;
        }
        if (off > 1e-3 * tot) return false;  // boolean slivers have no say
    }
    const Vec ref = std::fabs(a[2]) < 0.9 ? Vec{0, 0, 1} : Vec{1, 0, 0};
    const Vec u = norm(cross(ref, a)), v = cross(a, u);
    std::vector<char> seen(P.size() / 3, 0);
    std::vector<Vec> pts;
    for (int t : tris)
        for (int e = 0; e < 3; ++e) {
            const int k = I[3 * t + e];
            if (seen[k]) continue;
            seen[k] = 1;
            const Vec p = at(k);
            pts.push_back({dot(p, u), dot(p, v), dot(p, a)});
        }
    if (pts.size() < 6) return false;
    // algebraic circle fit in the (u, v) plane, centred on the mean
    double mx = 0, my = 0;
    for (const auto &p : pts) mx += p[0], my += p[1];
    mx /= pts.size(), my /= pts.size();
    double sxx = 0, sxy = 0, syy = 0, sx = 0, sy = 0, sxz = 0, syz = 0, sz = 0;
    const double m = static_cast<double>(pts.size());
    for (const auto &p : pts) {
        const double x = p[0] - mx, y = p[1] - my, z = x * x + y * y;
        sxx += x * x, sxy += x * y, syy += y * y, sx += x, sy += y, sxz += x * z, syz += y * z, sz += z;
    }
    using M3 = std::array<std::array<double, 3>, 3>;
    const M3 A{{{sxx, sxy, sx}, {sxy, syy, sy}, {sx, sy, m}}};
    const double rhs[3] = {-sxz, -syz, -sz};
    const auto det3 = [](const M3 &M) {
        return M[0][0] * (M[1][1] * M[2][2] - M[1][2] * M[2][1]) - M[0][1] * (M[1][0] * M[2][2] - M[1][2] * M[2][0]) +
               M[0][2] * (M[1][0] * M[2][1] - M[1][1] * M[2][0]);
    };
    const double Dt = det3(A);
    if (std::fabs(Dt) < 1e-30) return false;
    double sol[3];
    for (int k = 0; k < 3; ++k) {
        M3 Mk = A;
        for (int i = 0; i < 3; ++i) Mk[i][k] = rhs[i];
        sol[k] = det3(Mk) / Dt;
    }
    const double cx = -sol[0] / 2, cy = -sol[1] / 2, r2 = cx * cx + cy * cy - sol[2];
    if (!(r2 > 0)) return false;
    const double r = std::sqrt(r2);
    double h0 = std::numeric_limits<double>::infinity(), h1 = -h0, dev = 0;
    for (const auto &p : pts) {
        dev = std::max(dev, std::fabs(std::hypot(p[0] - mx - cx, p[1] - my - cy) - r));
        h0 = std::min(h0, p[2]), h1 = std::max(h1, p[2]);
    }
    if (dev > 2e-3 * r + 1e-6) return false;
    const double ox = mx + cx, oy = my + cy, hm = (h0 + h1) / 2;
    Cylinder cyl;
    for (int k = 0; k < 3; ++k) cyl.c[k] = ox * u[k] + oy * v[k] + hm * a[k], cyl.a[k] = a[k];
    // a bore's facets face the axis
    double side = 0;
    for (const auto &n : nrm) {
        const Vec w = sub(at(I[3 * n.t]), Vec{cyl.c[0], cyl.c[1], cyl.c[2]});
        const double ax2 = dot(w, a);
        const Vec rad{w[0] - a[0] * ax2, w[1] - a[1] * ax2, w[2] - a[2] * ax2};
        side += n.w * dot(rad, n.n);
    }
    // the whole wall goes round: no angular gap of 30 degrees or more in its vertices
    std::vector<double> all;
    for (const auto &p : pts) all.push_back(std::atan2(p[1] - oy, p[0] - ox));
    std::sort(all.begin(), all.end());
    double gap = 0;
    for (size_t i = 0; i < all.size(); ++i)
        gap = std::max(gap, std::fmod(all[(i + 1) % all.size()] - all[i] + 2 * kPi, 2 * kPi));
    cyl.r = r;
    cyl.h0 = h0 - hm, cyl.h1 = h1 - hm;
    cyl.hole = side < 0;
    cyl.full = gap < kPi / 6;
    if (out) *out = cyl;
    return true;
}

} // namespace ss

// the mesh's faces and edges, worked out on first use and kept with it (ss_mesh never changes)
const ss::Topo *ss::topo_of(const ss_mesh *m) {
    if (!m) return nullptr;
    std::call_once(m->topo_once, [m] {
        try {
            m->topo = std::make_unique<ss::Topo>(ss::build_topo(m->mesh, m->run.empty() ? nullptr : &m->run));
        } catch (...) {
            m->topo = std::make_unique<ss::Topo>();
        }
    });
    return m->topo.get();
}

namespace {
using ss::topo_of;

using V3 = std::array<double, 3>;
V3 load(const double *p) { return {p[0], p[1], p[2]}; }

// Moller-Trumbore, both sides; the nearest triangle hit at t > 0, or -1 (web: C.rayMesh)
int ray_hit(const ss::Topo &t, const double o[3], const double d[3], double *dist) {
    const int nt = static_cast<int>(t.I.size() / 3);
    const auto at = [&](int v) { return V3{t.P[3 * v], t.P[3 * v + 1], t.P[3 * v + 2]}; };
    const auto sub = [](const V3 &a, const V3 &b) { return V3{a[0] - b[0], a[1] - b[1], a[2] - b[2]}; };
    const auto cross = [](const V3 &a, const V3 &b) {
        return V3{a[1] * b[2] - a[2] * b[1], a[2] * b[0] - a[0] * b[2], a[0] * b[1] - a[1] * b[0]};
    };
    const auto dot = [](const V3 &a, const V3 &b) { return a[0] * b[0] + a[1] * b[1] + a[2] * b[2]; };
    const V3 O = load(o), D = load(d);
    int best = -1;
    double bt = 0;
    for (int k = 0; k < nt; ++k) {
        const V3 c0 = at(t.I[3 * k]), e1 = sub(at(t.I[3 * k + 1]), c0), e2 = sub(at(t.I[3 * k + 2]), c0);
        const V3 pv = cross(D, e2);
        const double det = dot(e1, pv);
        if (std::fabs(det) < 1e-300) continue;
        const double inv = 1 / det;
        const V3 tv = sub(O, c0);
        const double u = dot(tv, pv) * inv;
        if (u < -1e-12 || u > 1 + 1e-12) continue;
        const V3 qv = cross(tv, e1);
        const double v = dot(D, qv) * inv;
        if (v < -1e-12 || u + v > 1 + 1e-12) continue;
        const double tt = dot(e2, qv) * inv;
        if (tt > 0 && (best < 0 || tt < bt)) best = k, bt = tt;
    }
    if (best >= 0 && dist) *dist = bt;
    return best;
}

// screen distance from (x, y) to a chain (web: chainScreenDist); q (may be NULL) gets the nearest point on it
double chain_dist(const ss::Chain &ch, const ss_camera *c, double x, double y, double *q) {
    const size_t n = ch.pts.size() / 3;
    double best = std::numeric_limits<double>::infinity();
    for (size_t i = 1; i < n + (ch.closed ? 1 : 0); ++i) {
        const double *pa = &ch.pts[3 * (i - 1)], *pb = &ch.pts[3 * (i % n)];
        double A[2], B[2];
        if (!ss_camera_project(c, pa, A) || !ss_camera_project(c, pb, B)) continue;
        const double dx = B[0] - A[0], dy = B[1] - A[1];
        double L2 = dx * dx + dy * dy;
        if (!(L2 > 0)) L2 = 1;
        const double u = std::max(0.0, std::min(1.0, ((x - A[0]) * dx + (y - A[1]) * dy) / L2));
        const double d = std::hypot(A[0] + dx * u - x, A[1] + dy * u - y);
        if (d < best) {
            best = d;
            if (q) for (int k = 0; k < 3; ++k) q[k] = pa[k] + (pb[k] - pa[k]) * u;
        }
    }
    return best;
}

} // namespace

extern "C" {

int ss_mesh_face_count(const ss_mesh *m) {
    const ss::Topo *t = topo_of(m);
    return t ? static_cast<int>(t->surfs.size()) : 0;
}

int ss_mesh_tri_faces(const ss_mesh *m, int *out, int max) {
    const ss::Topo *t = topo_of(m);
    if (!t) return 0;
    const int n = static_cast<int>(t->surf.size());
    if (out && max >= n) std::copy(t->surf.begin(), t->surf.end(), out);
    return n;
}

int ss_mesh_face_info(const ss_mesh *m, int face, double out[8]) {
    const ss::Topo *t = topo_of(m);
    if (!t || face < 0 || face >= static_cast<int>(t->surfs.size())) return 0;
    const ss::Surface &s = t->surfs[face];
    out[0] = s.full_area;
    for (int k = 0; k < 3; ++k) out[1 + k] = s.c[k], out[4 + k] = s.n[k];
    out[7] = s.planar ? 1 : 0;
    return 1;
}

int ss_mesh_face_cylinder(const ss_mesh *m, int face, double out[8]) {
    const ss::Topo *t = topo_of(m);
    ss::Cylinder c;
    if (!t || !ss::surface_cylinder(*t, face, &c)) return 0;
    out[0] = c.r;
    for (int k = 0; k < 3; ++k) out[1 + k] = c.c[k], out[4 + k] = c.a[k];
    out[7] = c.hole ? 1 : 0;
    return 1;
}

double ss_mesh_area(const ss_mesh *m) {
    const ss::Topo *t = topo_of(m);
    return t ? t->area : 0;
}

float *ss_mesh_feature_edges(const ss_mesh *m, int *count) {
    const ss::Topo *t = topo_of(m);
    if (count) *count = 0;
    if (!t) return nullptr;
    float *out = static_cast<float *>(std::malloc(std::max<size_t>(1, t->lines.size()) * sizeof(float)));
    if (!out) return nullptr;
    std::copy(t->lines.begin(), t->lines.end(), out);
    if (count) *count = static_cast<int>(t->lines.size());
    return out;
}

int ss_mesh_chain_count(const ss_mesh *m) {
    const ss::Topo *t = topo_of(m);
    return t ? static_cast<int>(t->chains.size()) : 0;
}

int ss_mesh_chain(const ss_mesh *m, int i, int info[3], double *length, double *pts, int max) {
    const ss::Topo *t = topo_of(m);
    if (!t || i < 0 || i >= static_cast<int>(t->chains.size())) return 0;
    const ss::Chain &ch = t->chains[i];
    if (info) info[0] = ch.sa, info[1] = ch.sb, info[2] = ch.closed ? 1 : 0;
    if (length) *length = ch.length;
    const int n = static_cast<int>(ch.pts.size() / 3);
    if (pts && max >= n) std::copy(ch.pts.begin(), ch.pts.end(), pts);
    return n;
}

int ss_mesh_pick(const ss_mesh *m, const double o[3], const double d[3], double *dist) {
    const ss::Topo *t = topo_of(m);
    return t ? ray_hit(*t, o, d, dist) : -1;
}

int ss_mesh_edge_at(const ss_mesh *m, const ss_camera *c, double x, double y, double tol_px, double hit_dist,
                    double *d_px, double q[3]) {
    const ss::Topo *t = topo_of(m);
    if (!t || !c || t->P.empty()) return -1;
    // skip a body whose box on screen is not near the point (cheap; most bodies are far from a finger)
    {
        double x0 = std::numeric_limits<double>::infinity(), y0 = x0, x1 = -x0, y1 = -x0;
        bool ok = true;
        for (int k = 0; k < 8 && ok; ++k) {
            const double w[3] = {(k & 1) ? t->hi[0] : t->lo[0], (k & 2) ? t->hi[1] : t->lo[1], (k & 4) ? t->hi[2] : t->lo[2]};
            double s[2];
            if (!ss_camera_project(c, w, s)) { ok = false; break; }
            x0 = std::min(x0, s[0]), y0 = std::min(y0, s[1]), x1 = std::max(x1, s[0]), y1 = std::max(y1, s[1]);
        }
        if (ok && (x < x0 - tol_px || x > x1 + tol_px || y < y0 - tol_px || y > y1 + tol_px)) return -1;
    }
    double cp[3];
    ss_camera_position(c, cp);
    const double wpp = ss_camera_world_per_px(c, nullptr);
    int best = -1;
    double bd = 0;
    for (size_t i = 0; i < t->chains.size(); ++i) {
        const ss::Chain &ch = t->chains[i];
        const size_t n = ch.pts.size() / 3;
        for (size_t j = 1; j < n + (ch.closed ? 1 : 0); ++j) {
            const double *pa = &ch.pts[3 * (j - 1)], *pb = &ch.pts[3 * (j % n)];
            double A[2], B[2];
            if (!ss_camera_project(c, pa, A) || !ss_camera_project(c, pb, B)) continue;
            const double dx = B[0] - A[0], dy = B[1] - A[1];
            double L2 = dx * dx + dy * dy;
            if (!(L2 > 0)) L2 = 1;
            const double u = std::max(0.0, std::min(1.0, ((x - A[0]) * dx + (y - A[1]) * dy) / L2));
            const double d = std::hypot(A[0] + dx * u - x, A[1] + dy * u - y);
            if (d > tol_px || (best >= 0 && d >= bd)) continue;
            double p[3];
            for (int k = 0; k < 3; ++k) p[k] = pa[k] + (pb[k] - pa[k]) * u;
            const double dq = std::hypot(p[0] - cp[0], p[1] - cp[1], p[2] - cp[2]);
            if (hit_dist >= 0 && hit_dist < dq - std::max(0.02 * dq, 6 * wpp)) continue;  // a surface is in front of it
            best = static_cast<int>(i), bd = d;
            if (q) std::copy(p, p + 3, q);
        }
    }
    if (best >= 0 && d_px) *d_px = bd;
    return best;
}

double ss_mesh_chain_screen_dist(const ss_mesh *m, const ss_camera *c, int i, double x, double y) {
    const ss::Topo *t = topo_of(m);
    if (!t || !c || i < 0 || i >= static_cast<int>(t->chains.size())) return std::numeric_limits<double>::infinity();
    return chain_dist(t->chains[i], c, x, y, nullptr);
}

int ss_mesh_snap_points(const ss_mesh *m, double *out, int max) {
    const ss::Topo *t = topo_of(m);
    if (!t) return 0;
    // web scaleSnapPoints: every point of every edge and the middle of each of its pieces, the centre of every flat face,
    // the middle of the box round the body; each point once
    std::vector<double> pts;
    std::set<std::array<double, 3>> seen;
    const auto add = [&](double x, double y, double z) {
        if (seen.insert({x, y, z}).second) pts.insert(pts.end(), {x, y, z});
    };
    for (const auto &ch : t->chains) {
        const size_t n = ch.pts.size() / 3;
        const size_t m2 = ch.closed ? n + 1 : n;  // a closed chain comes back to its first point
        for (size_t i = 0; i < m2; ++i) {
            const double *p = &ch.pts[3 * (i % n)];
            if (!ch.closed || i < m2 - 1) add(p[0], p[1], p[2]);
            if (i + 1 < m2) {
                const double *q = &ch.pts[3 * ((i + 1) % n)];
                add((p[0] + q[0]) / 2, (p[1] + q[1]) / 2, (p[2] + q[2]) / 2);
            }
        }
    }
    for (const auto &sf : t->surfs)
        if (sf.planar) add(sf.c[0], sf.c[1], sf.c[2]);
    if (!t->P.empty()) add((t->lo[0] + t->hi[0]) / 2, (t->lo[1] + t->hi[1]) / 2, (t->lo[2] + t->hi[2]) / 2);
    const int n = static_cast<int>(pts.size() / 3);
    if (out && max >= n) std::copy(pts.begin(), pts.end(), out);
    return n;
}

int ss_mirror_plane_edge(const ss_mesh *m, int chain, const double toward[3], double p[3], double n[3]) {
    const ss::Topo *t = topo_of(m);
    if (!t || chain < 0 || chain >= static_cast<int>(t->chains.size())) return 0;
    const ss::Chain &ch = t->chains[chain];
    const size_t np = ch.pts.size() / 3;
    if (np < 2) return 0;
    // the edge's direction: from its first point to its last (a closed edge: to the point half way round)
    const double *a = &ch.pts[0], *b = &ch.pts[3 * (ch.closed ? np / 2 : np - 1)];
    const ss::Surface &fa = t->surfs[ch.sa], &fb = t->surfs[ch.sb];
    const double da = fa.n[0] * toward[0] + fa.n[1] * toward[1] + fa.n[2] * toward[2];
    const double db = fb.n[0] * toward[0] + fb.n[1] * toward[1] + fb.n[2] * toward[2];
    return ss_mirror_plane_line(a, b, da >= db ? fa.n : fb.n, p, n);
}

int ss_mirror_plane_side(const ss_mesh *m, const double toward[3], int index, double p[3], double n[3]) {
    const ss::Topo *t = topo_of(m);
    if (!t || t->P.empty()) return 0;
    struct Side {
        int k, s;
        double score;
    };
    std::vector<Side> sides;
    for (int k = 0; k < 3; ++k)
        for (int s : {1, -1}) sides.push_back({k, s, s * toward[k]});
    std::stable_sort(sides.begin(), sides.end(), [](const Side &x, const Side &y) { return x.score > y.score; });
    const Side &sd = sides[static_cast<size_t>(((index % 6) + 6) % 6)];
    for (int k = 0; k < 3; ++k) p[k] = (t->lo[k] + t->hi[k]) / 2, n[k] = 0;
    p[sd.k] = sd.s > 0 ? t->hi[sd.k] : t->lo[sd.k];
    n[sd.k] = sd.s;
    return 1;
}

int ss_mesh_face_tris_near(const ss_mesh *m, int face, const double p[3], double reach, int *out, int max) {
    const ss::Topo *t = topo_of(m);
    if (!t) return 0;
    const double R2 = reach * reach * 4;
    int n = 0;
    const int nt = static_cast<int>(t->I.size() / 3);
    for (int k = 0; k < nt; ++k) {
        if (t->surf[k] != face) continue;
        const int v[3] = {t->I[3 * k], t->I[3 * k + 1], t->I[3 * k + 2]};
        if (v[0] == v[1] || v[1] == v[2] || v[0] == v[2]) continue;
        // near enough when the triangle's box comes within the reach: a corner test alone misses the long triangles of a
        // big flat face whose corners all lie far away while the triangle passes right by the point (web v27)
        double g2 = 0;
        for (int i = 0; i < 3; ++i) {
            const double a = t->P[3 * v[0] + i], b = t->P[3 * v[1] + i], c = t->P[3 * v[2] + i];
            const double lo = std::min({a, b, c}), hi = std::max({a, b, c});
            const double g = p[i] < lo ? lo - p[i] : p[i] > hi ? p[i] - hi : 0;
            g2 += g * g;
        }
        if (g2 >= R2) continue;
        if (out && n < max) out[n] = k;
        ++n;
    }
    return n;
}

} // extern "C"
