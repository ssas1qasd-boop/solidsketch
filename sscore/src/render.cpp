#include "geometry.hpp"

#include <CGAL/boost/graph/iterator.h>

#include <array>
#include <cmath>
#include <numeric>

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

namespace {

struct Cells {
    std::vector<int> of;       // the cell of each face
    std::vector<char> curved;  // the face lies on a cell of a curved face (no flat neighbour outside the cell)
    std::vector<V3> n;
};

// The cells a modeller draws: a four-sided cell is two triangles sharing their longest side on nearly one plane; a flat
// face is one cell, but the lines through its own inner points stay. A boolean's result remembers them (kCellMap).
Cells cells(const Mesh &m) {
    Cells r;
    const std::size_t nf = m.num_faces();
    std::vector<V3> pos(m.num_vertices());
    for (auto v : m.vertices()) {
        const auto &p = m.point(v);
        pos[v] = {CGAL::to_double(p.x()), CGAL::to_double(p.y()), CGAL::to_double(p.z())};
    }
    r.n.resize(nf);
    std::vector<double> longest(nf, 0);
    auto l2 = [&](Mesh::Halfedge_index h) { const V3 d = sub(pos[m.target(h)], pos[m.source(h)]); return dot(d, d); };
    for (auto f : m.faces()) {
        const auto h = m.halfedge(f);
        const V3 &a = pos[m.target(h)], &b = pos[m.target(m.next(h))], &c = pos[m.target(m.next(m.next(h)))];
        r.n[f] = unit(cross(sub(b, a), sub(c, a)));
        for (auto e : CGAL::halfedges_around_face(h, m)) longest[f] = std::max(longest[f], l2(e));
    }
    constexpr double kFlat = 1 - 1e-10;
    r.of.resize(nf);
    r.curved.assign(nf, 1);
    if (const auto known = m.property_map<Mesh::Face_index, int>(kCellMap); known.has_value()) {
        for (auto f : m.faces()) r.of[f] = (*known)[f];
    } else {
        std::vector<char> rim(m.num_vertices(), 0);  // on the border of a flat patch
        for (auto e : m.edges()) {
            const auto h = m.halfedge(e);
            const auto f = m.face(h), g = m.face(m.opposite(h));
            if (f == Mesh::null_face() || g == Mesh::null_face() || dot(r.n[f], r.n[g]) < kFlat) rim[m.source(h)] = rim[m.target(h)] = 1;
        }
        std::iota(r.of.begin(), r.of.end(), 0);
        auto root = [&](int i) { while (r.of[i] != i) i = r.of[i] = r.of[r.of[i]]; return i; };
        for (auto e : m.edges()) {
            const auto h = m.halfedge(e);
            const auto f = m.face(h), g = m.face(m.opposite(h));
            if (f == Mesh::null_face() || g == Mesh::null_face()) continue;
            const double d = dot(r.n[f], r.n[g]), l = l2(h) * 1.0001;
            if ((d > 0.94 && l >= longest[f] && l >= longest[g]) || (d >= kFlat && rim[m.source(h)] && rim[m.target(h)])) r.of[root(f)] = root(g);
        }
        for (auto f : m.faces()) r.of[f] = root(f);
    }
    int top = 0;
    for (auto f : m.faces()) top = std::max(top, r.of[f]);
    std::vector<char> cellFlat(static_cast<std::size_t>(top) + 1, 0);
    for (auto e : m.edges()) {
        const auto h = m.halfedge(e);
        const auto f = m.face(h), g = m.face(m.opposite(h));
        if (f == Mesh::null_face() || g == Mesh::null_face() || r.of[f] == r.of[g] || dot(r.n[f], r.n[g]) < kFlat) continue;
        cellFlat[r.of[f]] = cellFlat[r.of[g]] = 1;
    }
    for (auto f : m.faces()) r.curved[f] = !cellFlat[r.of[f]];
    return r;
}

} // namespace

std::vector<int> curved_cells(const Mesh &m) {
    const Cells c = cells(m);
    std::vector<int> out, size(m.num_faces() + c.of.size(), 0);
    out.reserve(m.number_of_faces());
    for (auto f : m.faces()) { if (c.of[f] >= static_cast<int>(size.size())) size.resize(c.of[f] + 1, 0); ++size[c.of[f]]; }
    for (auto f : m.faces()) out.push_back(c.curved[f] && size[c.of[f]] > 1 ? c.of[f] : -1);
    return out;
}

std::vector<float> wire_data(const Mesh &m) {
    const Cells c = cells(m);
    std::vector<float> out;
    for (auto e : m.edges()) {
        const auto h = m.halfedge(e);
        const auto f = m.face(h), g = m.face(m.opposite(h));
        if (f != Mesh::null_face() && g != Mesh::null_face() && c.of[f] == c.of[g] && dot(c.n[f], c.n[g]) > 0.5) continue;
        for (const auto v : {m.source(h), m.target(h)}) {
            const auto &p = m.point(v);
            for (double x : {CGAL::to_double(p.x()), CGAL::to_double(p.y()), CGAL::to_double(p.z())}) out.push_back(static_cast<float>(x));
        }
    }
    return out;
}

} // namespace ss
