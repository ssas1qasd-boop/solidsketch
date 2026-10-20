#include "geometry.hpp"

#include <CGAL/boost/graph/iterator.h>

#include <array>
#include <cmath>

namespace ss {
namespace {

using V3 = std::array<double, 3>;
V3 sub(const V3 &a, const V3 &b) { return {a[0] - b[0], a[1] - b[1], a[2] - b[2]}; }
V3 cross(const V3 &a, const V3 &b) { return {a[1] * b[2] - a[2] * b[1], a[2] * b[0] - a[0] * b[2], a[0] * b[1] - a[1] * b[0]}; }
double dot(const V3 &a, const V3 &b) { return a[0] * b[0] + a[1] * b[1] + a[2] * b[2]; }
V3 unit(const V3 &a) {
    const double l = std::sqrt(dot(a, a));
    return l > 0 ? V3{a[0] / l, a[1] / l, a[2] / l} : V3{0, 0, 0};
}

} // namespace

std::vector<float> render_data(const Mesh &m, double crease_deg) {
    const double cos_crease = std::cos(crease_deg * 3.14159265358979323846 / 180.0);
    std::vector<V3> pos(m.num_vertices());
    for (auto v : m.vertices()) {
        const auto &p = m.point(v);
        pos[v] = {CGAL::to_double(p.x()), CGAL::to_double(p.y()), CGAL::to_double(p.z())};
    }
    std::vector<V3> area_n(m.num_faces()), unit_n(m.num_faces());  // area-weighted and unit face normals
    for (auto f : m.faces()) {
        auto h = m.halfedge(f);
        const V3 &a = pos[m.target(h)], &b = pos[m.target(m.next(h))], &c = pos[m.target(m.next(m.next(h)))];
        area_n[f] = cross(sub(b, a), sub(c, a));
        unit_n[f] = unit(area_n[f]);
    }
    std::vector<float> out;
    out.reserve(m.number_of_faces() * 18);
    for (auto f : m.faces()) {
        for (auto h : CGAL::halfedges_around_face(m.halfedge(f), m)) {
            const auto v = m.target(h);
            V3 n{0, 0, 0};
            for (auto g : CGAL::faces_around_target(h, m)) {
                if (g == Mesh::null_face() || dot(unit_n[f], unit_n[g]) < cos_crease) continue;
                for (int i = 0; i < 3; ++i) n[i] += area_n[g][i];
            }
            n = unit(n);
            if (dot(n, n) == 0) n = unit_n[f];
            for (double x : pos[v]) out.push_back(static_cast<float>(x));
            for (double x : n) out.push_back(static_cast<float>(x));
        }
    }
    return out;
}

std::vector<float> edge_data(const Mesh &m, double crease_deg) {
    const double cos_crease = std::cos(crease_deg * 3.14159265358979323846 / 180.0);
    std::vector<V3> pos(m.num_vertices());
    for (auto v : m.vertices()) {
        const auto &p = m.point(v);
        pos[v] = {CGAL::to_double(p.x()), CGAL::to_double(p.y()), CGAL::to_double(p.z())};
    }
    std::vector<V3> unit_n(m.num_faces());
    for (auto f : m.faces()) {
        auto h = m.halfedge(f);
        const V3 &a = pos[m.target(h)], &b = pos[m.target(m.next(h))], &c = pos[m.target(m.next(m.next(h)))];
        unit_n[f] = unit(cross(sub(b, a), sub(c, a)));
    }
    std::vector<float> out;
    for (auto e : m.edges()) {
        const auto h = m.halfedge(e);
        const auto f = m.face(h), g = m.face(m.opposite(h));
        if (f != Mesh::null_face() && g != Mesh::null_face() && dot(unit_n[f], unit_n[g]) >= cos_crease) continue;
        for (double x : pos[m.source(h)]) out.push_back(static_cast<float>(x));
        for (double x : pos[m.target(h)]) out.push_back(static_cast<float>(x));
    }
    return out;
}

} // namespace ss
