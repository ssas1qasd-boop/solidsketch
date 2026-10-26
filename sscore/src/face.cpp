// Body faces for sketching on them (milestone 5, step 5.7). Follows the web build (reference/solidsketch_v27.html:
// pick / C.rayMesh, faceFrame): a tap's ray picks the nearest triangle; its flat face is every triangle joined to it
// across edges that lies in its plane (so thin slivers along an edge belong to the face, as in v27), and the face's
// outline and holes are its boundary edges, in the face's own frame. The web build knows faces from Manifold's face
// ids; the meshes here carry none, so a face that continues smoothly into its neighbours (a facet of a cylinder or a
// sphere) counts as part of a curved surface and is refused.
#include "sscore.h"

#include "geometry.hpp"

#include <cmath>
#include <vector>

struct ss_mesh {
    ss::Mesh mesh;
};

namespace {

struct V {
    double x, y, z;
};
V operator-(V a, V b) { return {a.x - b.x, a.y - b.y, a.z - b.z}; }
double dot(V a, V b) { return a.x * b.x + a.y * b.y + a.z * b.z; }
V cross(V a, V b) { return {a.y * b.z - a.z * b.y, a.z * b.x - a.x * b.z, a.x * b.y - a.y * b.x}; }
double len(V a) { return std::sqrt(dot(a, a)); }
V unit(V a) {
    const double l = len(a);
    return l > 0 ? V{a.x / l, a.y / l, a.z / l} : V{0, 0, 0};
}

const double kSmoothDeg = 12;  // a neighbour meeting the face at under this is the same curved surface (circles: >= 32 sides)

using Mesh = ss::Mesh;

std::vector<V> positions(const Mesh &m) {
    std::vector<V> p(m.num_vertices());
    for (auto v : m.vertices()) {
        const auto &q = m.point(v);
        p[v] = {CGAL::to_double(q.x()), CGAL::to_double(q.y()), CGAL::to_double(q.z())};
    }
    return p;
}

void corners(const Mesh &m, Mesh::Face_index f, const std::vector<V> &p, V c[3]) {
    int i = 0;
    for (auto h : CGAL::halfedges_around_face(m.halfedge(f), m))
        if (i < 3) c[i++] = p[m.target(h)];
}

} // namespace

extern "C" {

int ss_mesh_ray_hit(const ss_mesh *mm, const double o[3], const double d[3], double *t) {
    if (!mm) return -1;
    const Mesh &m = mm->mesh;
    const std::vector<V> p = positions(m);
    const V O{o[0], o[1], o[2]}, D{d[0], d[1], d[2]};
    int best = -1;
    double bt = 0;
    for (auto f : m.faces()) {  // Moller-Trumbore, both sides
        V c[3];
        corners(m, f, p, c);
        const V e1 = c[1] - c[0], e2 = c[2] - c[0], pv = cross(D, e2);
        const double det = dot(e1, pv);
        if (std::fabs(det) < 1e-300) continue;
        const double inv = 1 / det;
        const V tv = O - c[0];
        const double u = dot(tv, pv) * inv;
        if (u < -1e-12 || u > 1 + 1e-12) continue;
        const V qv = cross(tv, e1);
        const double v = dot(D, qv) * inv;
        if (v < -1e-12 || u + v > 1 + 1e-12) continue;
        const double tt = dot(e2, qv) * inv;
        if (tt > 0 && (best < 0 || tt < bt)) best = static_cast<int>(f.idx()), bt = tt;
    }
    if (best >= 0 && t) *t = bt;
    return best;
}

int ss_mesh_flat_face(const ss_mesh *mm, int tri, ss_plane *plane, double *out, int max) {
    if (!mm || tri < 0 || tri >= static_cast<int>(mm->mesh.num_faces())) return 0;
    const Mesh &m = mm->mesh;
    const std::vector<V> p = positions(m);
    const auto normal = [&](Mesh::Face_index f) {
        V c[3];
        corners(m, f, p, c);
        return cross(c[1] - c[0], c[2] - c[0]);  // area-weighted
    };
    const Mesh::Face_index f0(static_cast<Mesh::size_type>(tri));
    const V n = unit(normal(f0));
    if (len(n) == 0) return 0;
    V c0[3];
    corners(m, f0, p, c0);
    const V o = c0[0];
    V lo = p.empty() ? V{0, 0, 0} : p[0], hi = lo;
    for (const V &q : p) {
        lo = {std::min(lo.x, q.x), std::min(lo.y, q.y), std::min(lo.z, q.z)};
        hi = {std::max(hi.x, q.x), std::max(hi.y, q.y), std::max(hi.z, q.z)};
    }
    const double tol = 1e-6 * std::max(1.0, len(hi - lo));
    const double d0 = dot(n, o);

    // the face: triangles joined across edges whose three corners lie on the plane (facing the same way)
    std::vector<char> in(m.num_faces(), 0);
    std::vector<Mesh::Face_index> stack{f0};
    in[f0] = 1;
    while (!stack.empty()) {
        const auto f = stack.back();
        stack.pop_back();
        for (auto h : CGAL::halfedges_around_face(m.halfedge(f), m)) {
            const auto g = m.face(m.opposite(h));
            if (g == Mesh::null_face() || in[g]) continue;
            V c[3];
            corners(m, g, p, c);
            if (dot(normal(g), n) <= 0) continue;
            bool on = true;
            for (const V &q : c) on = on && std::fabs(dot(n, q) - d0) < tol;
            if (on) in[g] = 1, stack.push_back(g);
        }
    }

    // boundary edges; a well-shaped neighbour meeting the face at a small angle means a curved surface
    const double cos_smooth = std::cos(kSmoothDeg * 3.14159265358979323846 / 180);
    std::vector<Mesh::Halfedge_index> boundary;
    for (auto f : m.faces()) {
        if (!in[f]) continue;
        for (auto h : CGAL::halfedges_around_face(m.halfedge(f), m)) {
            const auto g = m.face(m.opposite(h));
            if (g != Mesh::null_face() && in[g]) continue;
            boundary.push_back(h);
            if (g == Mesh::null_face()) continue;
            V c[3];
            corners(m, g, p, c);
            const V ng = normal(g);
            const double longest = std::max({dot(c[1] - c[0], c[1] - c[0]), dot(c[2] - c[1], c[2] - c[1]),
                                             dot(c[0] - c[2], c[0] - c[2])});
            if (len(ng) > 1e-3 * longest && dot(unit(ng), n) > cos_smooth) return 0;
        }
    }

    // the frame: origin at the triangle's first corner; u is what the 2D view shows to the right and v = n x u is up
    // (ss_camera_look_at_plane keeps Z up, so u = Z x n; a face looking straight up or down gets u = +X or -X, as the
    // camera does). Owner, step 5.8b: Horizontal and Vertical then agree with the screen. The web build's faceFrame
    // (u = ref x n, ref = X within 26 degrees of Z) gives u = -Y on a top face, which its own 2D view shows vertical.
    const V u = std::fabs(n.z) < 0.999 ? unit(cross(V{0, 0, 1}, n)) : V{n.z > 0 ? 1.0 : -1.0, 0, 0};
    const V v = cross(n, u);

    // loops: walk the boundary, turning about each corner inside the face (outline counter-clockwise, holes clockwise)
    std::vector<char> used(m.num_halfedges(), 0);
    std::vector<std::vector<double>> loops;
    for (auto h0 : boundary) {
        if (used[h0]) continue;
        std::vector<V> pts;
        auto h = h0;
        for (size_t guard = 0; guard <= boundary.size() && !used[h]; ++guard) {
            used[h] = 1;
            pts.push_back(p[m.source(h)]);
            auto g = m.next(h);
            for (size_t turn = 0; turn < m.num_faces(); ++turn) {
                const auto f = m.face(m.opposite(g));
                if (f == Mesh::null_face() || !in[f]) break;
                g = m.next(m.opposite(g));
            }
            h = g;
        }
        std::vector<double> xy;
        for (const V &q : pts) xy.push_back(dot(q - o, u)), xy.push_back(dot(q - o, v));
        // corners where the outline goes straight on are dropped (booleans split edges into many pieces)
        for (bool again = true; again && xy.size() > 6;) {
            again = false;
            const size_t k = xy.size() / 2;
            for (size_t i = 0; i < k && xy.size() > 6; ++i) {
                const size_t a = (i + k - 1) % k, b = (i + 1) % k;
                const double ax = xy[2 * a], ay = xy[2 * a + 1], bx = xy[2 * b], by = xy[2 * b + 1];
                const double px = xy[2 * i], py = xy[2 * i + 1];
                const double l = std::hypot(bx - ax, by - ay);
                const double dist = l > 0 ? std::fabs((bx - ax) * (py - ay) - (by - ay) * (px - ax)) / l
                                          : std::hypot(px - ax, py - ay);
                const double along = (px - ax) * (bx - ax) + (py - ay) * (by - ay);
                if (dist < tol && along > 0 && along < l * l) {
                    xy.erase(xy.begin() + 2 * i, xy.begin() + 2 * i + 2);
                    again = true;
                    break;
                }
            }
        }
        double area = 0;
        const size_t k = xy.size() / 2;
        for (size_t i = 0; i < k; ++i) area += xy[2 * i] * xy[2 * ((i + 1) % k) + 1] - xy[2 * ((i + 1) % k)] * xy[2 * i + 1];
        if (k >= 3 && std::fabs(area) > 1e-12) loops.push_back(xy);
    }
    if (loops.empty()) return 0;

    if (plane) {
        const V parts[4] = {o, u, v, n};
        double *dst[4] = {plane->origin, plane->u, plane->v, plane->n};
        for (int i = 0; i < 4; ++i) dst[i][0] = parts[i].x, dst[i][1] = parts[i].y, dst[i][2] = parts[i].z;
    }
    int need = 1;
    for (const auto &l : loops) need += 1 + static_cast<int>(l.size());
    if (out && max >= need) {
        int at = 0;
        out[at++] = static_cast<double>(loops.size());
        for (const auto &l : loops) {
            out[at++] = static_cast<double>(l.size() / 2);
            for (double x : l) out[at++] = x;
        }
    }
    return need;
}

} // extern "C"
