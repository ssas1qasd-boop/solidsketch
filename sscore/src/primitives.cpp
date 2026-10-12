#include "geometry.hpp"

#include <CGAL/Polygon_mesh_processing/orientation.h>
#include <CGAL/boost/graph/helpers.h>

#include <cmath>
#include <stdexcept>

namespace PMP = CGAL::Polygon_mesh_processing;

namespace ss {
namespace {

constexpr double kPi = 3.14159265358979323846;

// Every primitive goes through this: it must be closed, and faces must point outward.
Mesh finish(Mesh m, const char *what) {
    if (!CGAL::is_closed(m)) throw std::runtime_error(std::string(what) + ": mesh is not closed");
    if (!PMP::is_outward_oriented(m)) PMP::reverse_face_orientations(m);
    return m;
}

void need(bool ok, const char *msg) {
    if (!ok) throw std::runtime_error(msg);
}

} // namespace

Mesh make_box(double x, double y, double z, double dx, double dy, double dz) {
    need(dx > 0 && dy > 0 && dz > 0, "box: sizes must be > 0");
    Mesh m;
    Mesh::Vertex_index v[8];
    for (int i = 0; i < 8; ++i) {
        const int bx = (i == 1 || i == 2 || i == 5 || i == 6), by = (i == 2 || i == 3 || i == 6 || i == 7), bz = i >= 4;
        v[i] = m.add_vertex(Point(x + bx * dx, y + by * dy, z + bz * dz));
    }
    const int quads[6][4] = {{0, 3, 2, 1}, {4, 5, 6, 7}, {0, 1, 5, 4}, {2, 3, 7, 6}, {0, 4, 7, 3}, {1, 2, 6, 5}};
    for (const auto &q : quads) {
        m.add_face(v[q[0]], v[q[1]], v[q[2]]);
        m.add_face(v[q[0]], v[q[2]], v[q[3]]);
    }
    return finish(std::move(m), "box");
}

Mesh make_cylinder(double cx, double cy, double cz, double r, double h, int n) {
    need(r > 0 && h > 0, "cylinder: radius and height must be > 0");
    need(n >= 3 && n <= 4096, "cylinder: segments must be 3..4096");
    Mesh m;
    std::vector<Mesh::Vertex_index> bot(n), top(n);
    for (int i = 0; i < n; ++i) {
        const double a = 2 * kPi * i / n, x = cx + r * std::cos(a), y = cy + r * std::sin(a);
        bot[i] = m.add_vertex(Point(x, y, cz));
        top[i] = m.add_vertex(Point(x, y, cz + h));
    }
    const auto cb = m.add_vertex(Point(cx, cy, cz)), ct = m.add_vertex(Point(cx, cy, cz + h));
    for (int i = 0; i < n; ++i) {
        const int j = (i + 1) % n;
        m.add_face(bot[i], bot[j], top[j]);
        m.add_face(bot[i], top[j], top[i]);
        m.add_face(cb, bot[j], bot[i]);
        m.add_face(ct, top[i], top[j]);
    }
    return finish(std::move(m), "cylinder");
}

Mesh make_sphere(double cx, double cy, double cz, double r, int n, int rings) {
    need(r > 0, "sphere: radius must be > 0");
    need(n >= 3 && n <= 4096 && rings >= 2 && rings <= 4096, "sphere: segments must be 3..4096, rings 2..4096");
    Mesh m;
    const auto north = m.add_vertex(Point(cx, cy, cz + r)), south = m.add_vertex(Point(cx, cy, cz - r));
    std::vector<std::vector<Mesh::Vertex_index>> ring(rings - 1, std::vector<Mesh::Vertex_index>(n));
    for (int k = 1; k < rings; ++k) {
        const double phi = kPi * k / rings, z = cz + r * std::cos(phi), rho = r * std::sin(phi);
        for (int i = 0; i < n; ++i) {
            const double a = 2 * kPi * i / n;
            ring[k - 1][i] = m.add_vertex(Point(cx + rho * std::cos(a), cy + rho * std::sin(a), z));
        }
    }
    for (int i = 0; i < n; ++i) {
        const int j = (i + 1) % n;
        m.add_face(north, ring[0][i], ring[0][j]);
        for (int k = 0; k + 1 < rings - 1; ++k) {
            m.add_face(ring[k][i], ring[k + 1][i], ring[k + 1][j]);
            m.add_face(ring[k][i], ring[k + 1][j], ring[k][j]);
        }
        m.add_face(south, ring[rings - 2][j], ring[rings - 2][i]);
    }
    return finish(std::move(m), "sphere");
}

} // namespace ss
