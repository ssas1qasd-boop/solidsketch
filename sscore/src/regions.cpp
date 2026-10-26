// Closed regions of a sketch (milestone 5.4): the bounded faces between lines and circles, with holes, areas,
// triangles for shading and a hit test. Follows the web build's planarRegions + loopsToRegions (split at crossings,
// merge close points, trace faces by angle, nest by containment) with three changes: T-junctions and overlapping
// lines are split too, dangling ends are dropped before tracing, and nesting is counted between separate pieces of
// the drawing only, so a face is never a hole of a face it shares edges with.
#include "sscore.h"
#include "sketch.hpp"

#include <manifold/polygon.h>

#include <cstdint>
#include <map>
#include <memory>
#include <unordered_map>
#include <utility>

using namespace ss::sk;

namespace {

const double kEps = 1e-6;       // web: points closer than this are one point (mm)
const double kMinArea = 1e-9;   // faces smaller than this are rounding noise (mm^2)
const double kPi = 3.14159265358979323846;

using Loop = std::vector<P2>;

double signed_area(const Loop &l) {
    double a = 0;
    for (size_t i = 0, n = l.size(); i < n; i++) {
        const P2 &p = l[i], &q = l[(i + 1) % n];
        a += p.x * q.y - q.x * p.y;
    }
    return a / 2;
}

// even-odd: inside an odd number of the loops
bool inside(const std::vector<Loop> &loops, P2 p) {
    bool in = false;
    for (const Loop &l : loops)
        for (size_t i = 0, n = l.size(), j = n - 1; i < n; j = i++) {
            const P2 &a = l[i], &b = l[j];
            if ((a.y > p.y) != (b.y > p.y) && p.x < (b.x - a.x) * (p.y - a.y) / (b.y - a.y) + a.x) in = !in;
        }
    return in;
}

// A point inside the loops (even-odd): the middle of the widest inside span of a horizontal line through the
// widest gap between the loops' corner heights.
P2 interior_point(const std::vector<Loop> &loops) {
    std::vector<double> ys;
    for (const Loop &l : loops)
        for (const P2 &p : l) ys.push_back(p.y);
    std::sort(ys.begin(), ys.end());
    double y0 = ys.empty() ? 0 : ys[0], gap = -1;
    for (size_t i = 1; i < ys.size(); i++)
        if (ys[i] - ys[i - 1] > gap) {
            gap = ys[i] - ys[i - 1];
            y0 = (ys[i] + ys[i - 1]) / 2;
        }
    std::vector<double> xs;
    for (const Loop &l : loops)
        for (size_t i = 0, n = l.size(); i < n; i++) {
            const P2 &a = l[i], &b = l[(i + 1) % n];
            if ((a.y > y0) != (b.y > y0)) xs.push_back(a.x + (y0 - a.y) * (b.x - a.x) / (b.y - a.y));
        }
    std::sort(xs.begin(), xs.end());
    P2 best = loops.empty() || loops[0].empty() ? P2{0, 0} : loops[0][0];
    double w = -1;
    for (size_t i = 0; i + 1 < xs.size(); i += 2)
        if (xs[i + 1] - xs[i] > w) {
            w = xs[i + 1] - xs[i];
            best = {(xs[i] + xs[i + 1]) / 2, y0};
        }
    return best;
}

struct Box {
    double x0 = 1e300, y0 = 1e300, x1 = -1e300, y1 = -1e300;
    void add(P2 p) {
        x0 = std::min(x0, p.x), y0 = std::min(y0, p.y), x1 = std::max(x1, p.x), y1 = std::max(y1, p.y);
    }
    bool has(P2 p) const { return p.x >= x0 && p.x <= x1 && p.y >= y0 && p.y <= y1; }
};

// The circle as a polygon: ss_circle_segments sides, plus a corner exactly at every special point (where a line
// ends on it or meets it, where another circle meets it). Even corners too close to a special point are left out.
std::vector<P2> circle_polygon(P2 c, double r, std::vector<P2> special) {
    const int n = ss_circle_segments(r);
    const double step = 2 * kPi / n;
    std::vector<std::pair<double, P2>> pts;
    std::vector<double> sa;
    for (const P2 &p : special) {
        bool dup = false;
        for (const auto &q : pts) dup = dup || std::hypot(q.second.x - p.x, q.second.y - p.y) < kEps;
        if (dup) continue;
        double a = std::atan2(p.y - c.y, p.x - c.x);
        if (a < 0) a += 2 * kPi;
        pts.push_back({a, p});
        sa.push_back(a);
    }
    for (int k = 0; k < n; k++) {
        const double a = step * k;
        bool near = false;
        for (const double s : sa) {
            double d = std::fabs(a - s);
            d = std::min(d, 2 * kPi - d);
            near = near || d < 0.3 * step;
        }
        if (!near) pts.push_back({a, P2{c.x + r * std::cos(a), c.y + r * std::sin(a)}});
    }
    std::sort(pts.begin(), pts.end(), [](const auto &u, const auto &v) { return u.first < v.first; });
    std::vector<P2> out;
    for (const auto &p : pts) out.push_back(p.second);
    return out;
}

struct Seg {
    P2 a, b;
    Box box;
    std::vector<std::pair<double, P2>> cuts;  // (t along a-b, point)
};

// distance from p to segment a-b and the parameter of the nearest point
double dist_on_seg(P2 p, P2 a, P2 b, double &t) {
    const double dx = b.x - a.x, dy = b.y - a.y, l = dx * dx + dy * dy;
    t = l > 0 ? ((p.x - a.x) * dx + (p.y - a.y) * dy) / l : 0;
    const double tc = std::max(0.0, std::min(1.0, t));
    return std::hypot(a.x + dx * tc - p.x, a.y + dy * tc - p.y);
}

// Points closer than kEps become one vertex (grid hash, neighbouring cells checked).
struct Points {
    std::vector<P2> p;
    std::unordered_map<std::uint64_t, std::vector<int>> cells;
    static std::uint64_t key(std::int64_t i, std::int64_t j) {
        return (static_cast<std::uint64_t>(i) * 0x9E3779B97F4A7C15ull) ^ static_cast<std::uint64_t>(j);
    }
    int id(P2 q) {
        const std::int64_t ci = static_cast<std::int64_t>(std::floor(q.x / kEps));
        const std::int64_t cj = static_cast<std::int64_t>(std::floor(q.y / kEps));
        for (std::int64_t i = ci - 1; i <= ci + 1; i++)
            for (std::int64_t j = cj - 1; j <= cj + 1; j++) {
                auto it = cells.find(key(i, j));
                if (it == cells.end()) continue;
                for (const int v : it->second)
                    if (std::hypot(p[v].x - q.x, p[v].y - q.y) < kEps) return v;
            }
        p.push_back(q);
        cells[key(ci, cj)].push_back(static_cast<int>(p.size()) - 1);
        return static_cast<int>(p.size()) - 1;
    }
};

// A traced face walk without its bridges (edges walked once in each direction), as closed cycles.
std::vector<std::vector<int>> without_bridges(const std::vector<int> &walk) {
    const size_t n = walk.size();
    std::vector<bool> gone(n, false);
    std::map<std::pair<int, int>, std::vector<size_t>> open;
    for (size_t i = 0; i < n; i++) {
        const int a = walk[i], b = walk[(i + 1) % n];
        auto it = open.find({b, a});
        if (it != open.end() && !it->second.empty()) {
            gone[i] = gone[it->second.back()] = true;
            it->second.pop_back();
        } else {
            open[{a, b}].push_back(i);
        }
    }
    std::vector<std::vector<int>> cycles;
    std::vector<bool> used(n, false);
    for (size_t s = 0; s < n; s++) {
        if (gone[s] || used[s]) continue;
        std::vector<int> cyc;
        size_t cur = s;
        for (size_t guard = 0; guard <= n; guard++) {
            used[cur] = true;
            cyc.push_back(walk[cur]);
            const int end = walk[(cur + 1) % n];
            if (end == walk[s]) break;
            size_t next = n;
            for (size_t k = 1; k < n && next == n; k++) {
                const size_t j = (cur + k) % n;
                if (!gone[j] && !used[j] && walk[j] == end) next = j;
            }
            if (next == n) break;
            cur = next;
        }
        if (cyc.size() >= 3) cycles.push_back(cyc);
    }
    return cycles;
}

struct Face {
    std::vector<Loop> cycles;  // the walk without bridges: its outline (+) and holes reached by bridges (-)
    double area = 0;
    int comp = 0;
    Box box;
};

} // namespace

struct ss_regions {
    struct Region {
        std::vector<Loop> loops;  // [0] outline CCW, then holes CW
        double area = 0;
        P2 point{0, 0};
        Box box;
        std::vector<double> tris;
    };
    std::vector<Region> list;
};

extern "C" int ss_circle_segments(double r) {
    if (!(r > 0.01)) return 32;
    const int n = static_cast<int>(std::ceil(kPi / std::acos(1 - 0.01 / r)));
    return std::max(32, std::min(256, n));
}

// The regions of the sketch's own lines and circles (step 5.4).
static ss_regions *own_regions(const ss_sketch *s) {
    auto *out = new ss_regions();
    if (!s) return out;

    // 1. segments: lines, and circles as polygons with corners at their special points
    std::vector<Seg> segs;
    for (const auto &l : s->lines) segs.push_back({{l.a[0], l.a[1]}, {l.b[0], l.b[1]}, {}, {}});
    for (size_t i = 0; i < s->circles.size(); i++) {
        const auto &ci = s->circles[i];
        const P2 c = {ci.c[0], ci.c[1]};
        std::vector<P2> sp;
        P2 two[2];
        for (const auto &l : s->lines) {
            const P2 a = {l.a[0], l.a[1]}, b = {l.b[0], l.b[1]};
            for (const P2 &e : {a, b})
                if (std::fabs(std::hypot(e.x - c.x, e.y - c.y) - ci.r) < kEps) sp.push_back(e);
            const int k = seg_circle(a, b, c, ci.r, two);
            for (int j = 0; j < k; j++) sp.push_back(two[j]);
        }
        for (size_t j = 0; j < s->circles.size(); j++) {
            if (j == i) continue;
            const auto &cj = s->circles[j];
            const int k = circle_circle(c, ci.r, {cj.c[0], cj.c[1]}, cj.r, two);
            for (int m = 0; m < k; m++) sp.push_back(two[m]);
        }
        const std::vector<P2> poly = circle_polygon(c, ci.r, sp);
        for (size_t k = 0; k < poly.size(); k++) segs.push_back({poly[k], poly[(k + 1) % poly.size()], {}, {}});
    }
    for (Seg &g : segs) {
        g.box.add(g.a);
        g.box.add(g.b);
    }

    // 2. cut every segment where another crosses it, or where another one's end lies on it
    std::vector<size_t> order(segs.size());
    for (size_t i = 0; i < order.size(); i++) order[i] = i;
    std::sort(order.begin(), order.end(), [&](size_t u, size_t v) { return segs[u].box.x0 < segs[v].box.x0; });
    for (size_t oi = 0; oi < order.size(); oi++) {
        Seg &g = segs[order[oi]];
        for (size_t oj = oi + 1; oj < order.size(); oj++) {
            Seg &h = segs[order[oj]];
            if (h.box.x0 > g.box.x1 + kEps) break;
            if (h.box.y0 > g.box.y1 + kEps || h.box.y1 < g.box.y0 - kEps) continue;
            double t, u;
            P2 p;
            if (seg_intersect(g.a, g.b, h.a, h.b, t, u, p)) {
                g.cuts.push_back({t, p});
                h.cuts.push_back({u, p});
            }
            for (const P2 &e : {h.a, h.b})
                if (dist_on_seg(e, g.a, g.b, t) < kEps && t > 0 && t < 1) g.cuts.push_back({t, e});
            for (const P2 &e : {g.a, g.b})
                if (dist_on_seg(e, h.a, h.b, t) < kEps && t > 0 && t < 1) h.cuts.push_back({t, e});
        }
    }

    // 3. merge close points, collect each edge once
    Points pts;
    std::map<std::pair<int, int>, bool> edge_set;
    for (Seg &g : segs) {
        std::sort(g.cuts.begin(), g.cuts.end(), [](const auto &u, const auto &v) { return u.first < v.first; });
        int prev = pts.id(g.a);
        auto add = [&](int v) {
            if (v != prev) edge_set[{std::min(prev, v), std::max(prev, v)}] = true;
            prev = v;
        };
        for (const auto &c : g.cuts) add(pts.id(c.second));
        add(pts.id(g.b));
    }
    const int nv = static_cast<int>(pts.p.size());
    std::vector<std::vector<int>> ring(nv);
    for (const auto &e : edge_set) {
        ring[e.first.first].push_back(e.first.second);
        ring[e.first.second].push_back(e.first.first);
    }

    // 4. drop dangling ends (again and again: a dangling chain goes away whole)
    std::vector<int> stack;
    for (int v = 0; v < nv; v++)
        if (ring[v].size() == 1) stack.push_back(v);
    while (!stack.empty()) {
        const int v = stack.back();
        stack.pop_back();
        if (ring[v].size() != 1) continue;
        const int w = ring[v][0];
        ring[v].clear();
        ring[w].erase(std::find(ring[w].begin(), ring[w].end(), v));
        if (ring[w].size() == 1) stack.push_back(w);
    }

    // pieces of the drawing (connected parts)
    std::vector<int> comp(nv, -1);
    int ncomp = 0;
    for (int v = 0; v < nv; v++) {
        if (comp[v] >= 0 || ring[v].empty()) continue;
        std::vector<int> todo{v};
        comp[v] = ncomp;
        while (!todo.empty()) {
            const int u = todo.back();
            todo.pop_back();
            for (const int w : ring[u])
                if (comp[w] < 0) comp[w] = ncomp, todo.push_back(w);
        }
        ncomp++;
    }

    // 5. web: sort neighbours by angle, walk faces taking the next edge clockwise from the way back
    for (int v = 0; v < nv; v++) {
        const P2 o = pts.p[v];
        std::sort(ring[v].begin(), ring[v].end(), [&](int a, int b) {
            return std::atan2(pts.p[a].y - o.y, pts.p[a].x - o.x) < std::atan2(pts.p[b].y - o.y, pts.p[b].x - o.x);
        });
    }
    std::vector<std::vector<bool>> seen(nv);
    size_t nedges = 0;
    for (int v = 0; v < nv; v++) seen[v].assign(ring[v].size(), false), nedges += ring[v].size();
    std::vector<Face> faces;
    std::vector<std::vector<Loop>> outer(ncomp);  // each piece's outside walk without bridges (clockwise cycles)
    std::vector<int> outer_vertex(ncomp, -1);
    for (int v0 = 0; v0 < nv; v0++)
        for (size_t k0 = 0; k0 < ring[v0].size(); k0++) {
            if (seen[v0][k0]) continue;
            std::vector<int> walk;
            int v = v0;
            size_t k = k0;
            for (size_t guard = 0; guard <= nedges && !seen[v][k]; guard++) {
                seen[v][k] = true;
                walk.push_back(v);
                const int w = ring[v][k];
                const auto &rw = ring[w];
                const size_t i = static_cast<size_t>(std::find(rw.begin(), rw.end(), v) - rw.begin());
                k = (i + rw.size() - 1) % rw.size();
                v = w;
            }
            Loop l;
            for (const int p : walk) l.push_back(pts.p[p]);
            const double a = signed_area(l);
            const int c = comp[v0];
            std::vector<Loop> cycles;
            for (const auto &cyc : without_bridges(walk)) {
                Loop cl;
                for (const int p : cyc) cl.push_back(pts.p[p]);
                cycles.push_back(cl);
            }
            if (a > kMinArea) {
                Face f;
                f.cycles = cycles;
                f.area = a;
                f.comp = c;
                for (const P2 &p : l) f.box.add(p);
                faces.push_back(f);
            } else if (a < -kMinArea) {
                for (const Loop &cl : cycles)
                    if (signed_area(cl) < -kMinArea) outer[c].push_back(cl);
                outer_vertex[c] = walk[0];
            }
        }

    // 6. web: loopsToRegions. Depth = how many faces of other pieces contain the face; even depth = a region.
    // Each piece inside a region (its smallest containing face) cuts a hole of its outside outline.
    auto containing = [&](P2 p, int not_comp, int &smallest) {
        int n = 0;
        smallest = -1;
        for (size_t j = 0; j < faces.size(); j++) {
            const Face &g = faces[j];
            if (g.comp == not_comp || !g.box.has(p) || !inside(g.cycles, p)) continue;
            n++;
            if (smallest < 0 || g.area < faces[smallest].area) smallest = static_cast<int>(j);
        }
        return n;
    };
    // Pieces do not cross, so one vertex of a piece tells which faces of other pieces hold all of it.
    std::vector<int> comp_depth(ncomp, 0), parent(ncomp, -1);
    for (int c = 0; c < ncomp; c++)
        if (outer_vertex[c] >= 0) comp_depth[c] = containing(pts.p[outer_vertex[c]], c, parent[c]);
    std::vector<int> depth(faces.size());
    for (size_t i = 0; i < faces.size(); i++) depth[i] = comp_depth[faces[i].comp];
    std::vector<std::vector<Loop>> extra(faces.size());
    for (int c = 0; c < ncomp; c++)
        if (parent[c] >= 0 && depth[parent[c]] % 2 == 0)
            for (const Loop &l : outer[c]) extra[parent[c]].push_back(l);

    for (size_t i = 0; i < faces.size(); i++) {
        if (depth[i] % 2) continue;
        ss_regions::Region r;
        int best = -1;
        for (size_t k = 0; k < faces[i].cycles.size(); k++)
            if (best < 0 || signed_area(faces[i].cycles[k]) > signed_area(faces[i].cycles[best])) best = static_cast<int>(k);
        if (best < 0) continue;
        r.loops.push_back(faces[i].cycles[best]);
        for (size_t k = 0; k < faces[i].cycles.size(); k++)
            if (static_cast<int>(k) != best && signed_area(faces[i].cycles[k]) < 0) r.loops.push_back(faces[i].cycles[k]);
        for (const Loop &l : extra[i]) r.loops.push_back(l);
        for (const Loop &l : r.loops) r.area += signed_area(l);
        for (const P2 &p : r.loops[0]) r.box.add(p);
        r.point = interior_point(r.loops);
        // 7. triangles for shading (Manifold's polygon triangulator: outline CCW, holes CW)
        try {
            manifold::Polygons polys;
            std::vector<P2> flat;
            for (const Loop &l : r.loops) {
                manifold::SimplePolygon sp;
                for (const P2 &p : l) sp.push_back({p.x, p.y}), flat.push_back(p);
                polys.push_back(sp);
            }
            for (const manifold::ivec3 &t : manifold::Triangulate(polys))
                for (int j = 0; j < 3; j++) r.tris.push_back(flat[t[j]].x), r.tris.push_back(flat[t[j]].y);
        } catch (...) {
            r.tris.clear();
        }
        out->list.push_back(r);
    }
    std::sort(out->list.begin(), out->list.end(), [](const ss_regions::Region &a, const ss_regions::Region &b) {
        if (a.box.x0 != b.box.x0) return a.box.x0 < b.box.x0;
        if (a.box.y0 != b.box.y0) return a.box.y0 < b.box.y0;
        return a.area < b.area;
    });
    return out;
}

// Step 5.7, on a body face (web: lineRegions): lines that close on their own give the regions; otherwise lines
// running edge to edge split the face, and the regions are the pieces of the face split by them that are not a
// region of the face alone (web: sameLoop, same area and outline centroid).
extern "C" ss_regions *ss_sketch_regions(const ss_sketch *s) {
    ss_regions *own = own_regions(s);
    if (!s || s->refs.empty() || !own->list.empty() || (s->lines.empty() && s->circles.empty())) return own;
    delete own;
    ss_sketch face, both = *s;
    face.lines = s->refs;
    both.lines.insert(both.lines.end(), s->refs.begin(), s->refs.end());
    std::unique_ptr<ss_regions> alone(own_regions(&face));
    ss_regions *out = own_regions(&both);
    const auto centroid = [](const Loop &l) {
        double a = 0, x = 0, y = 0;
        for (size_t i = 0, n = l.size(); i < n; i++) {
            const P2 &p = l[i], &q = l[(i + 1) % n];
            const double c = p.x * q.y - q.x * p.y;
            a += c, x += (p.x + q.x) * c, y += (p.y + q.y) * c;
        }
        return std::fabs(a) > 0 ? P2{x / (3 * a), y / (3 * a)} : l[0];
    };
    const auto same = [&](const Loop &a, const Loop &b) {
        const double aa = std::fabs(signed_area(a)), ab = std::fabs(signed_area(b));
        const P2 ca = centroid(a), cb = centroid(b);
        return std::fabs(aa - ab) < 1e-6 * std::max(1.0, aa) && std::hypot(ca.x - cb.x, ca.y - cb.y) < 1e-4;
    };
    auto &list = out->list;
    list.erase(std::remove_if(list.begin(), list.end(), [&](const ss_regions::Region &r) {
        for (const auto &f : alone->list)
            if (same(f.loops[0], r.loops[0])) return true;
        return false;
    }), list.end());
    return out;
}

extern "C" void ss_regions_free(ss_regions *r) { delete r; }

extern "C" int ss_regions_count(const ss_regions *r) { return r ? static_cast<int>(r->list.size()) : 0; }

static const ss_regions::Region *region(const ss_regions *r, int i) {
    return r && i >= 0 && i < static_cast<int>(r->list.size()) ? &r->list[i] : nullptr;
}

extern "C" double ss_region_area(const ss_regions *r, int i) {
    const auto *g = region(r, i);
    return g ? g->area : 0;
}

extern "C" int ss_region_loop_count(const ss_regions *r, int i) {
    const auto *g = region(r, i);
    return g ? static_cast<int>(g->loops.size()) : 0;
}

extern "C" int ss_region_loop(const ss_regions *r, int i, int k, double *out, int max_points) {
    const auto *g = region(r, i);
    if (!g || k < 0 || k >= static_cast<int>(g->loops.size())) return 0;
    const Loop &l = g->loops[k];
    for (int j = 0; out && j < max_points && j < static_cast<int>(l.size()); j++) out[2 * j] = l[j].x, out[2 * j + 1] = l[j].y;
    return static_cast<int>(l.size());
}

extern "C" int ss_region_triangles(const ss_regions *r, int i, double *out, int max_triangles) {
    const auto *g = region(r, i);
    if (!g) return 0;
    const int n = static_cast<int>(g->tris.size() / 6);
    for (int j = 0; out && j < 6 * std::min(n, max_triangles); j++) out[j] = g->tris[j];
    return n;
}

extern "C" int ss_region_point(const ss_regions *r, int i, double out[2]) {
    const auto *g = region(r, i);
    if (!g) return 0;
    out[0] = g->point.x, out[1] = g->point.y;
    return 1;
}

extern "C" int ss_regions_at(const ss_regions *r, double x, double y) {
    if (!r) return -1;
    for (size_t i = 0; i < r->list.size(); i++) {
        const auto &g = r->list[i];
        if (!g.box.has({x, y}) || !inside({g.loops[0]}, {x, y})) continue;
        bool in_hole = false;
        for (size_t k = 1; k < g.loops.size() && !in_hole; k++) in_hole = inside({g.loops[k]}, {x, y});
        if (!in_hole) return static_cast<int>(i);
    }
    return -1;
}
