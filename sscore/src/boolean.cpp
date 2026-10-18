#include "geometry.hpp"

#include <CGAL/Nef_polyhedron_3.h>
#include <CGAL/Polygon_mesh_processing/corefinement.h>
#include <CGAL/Polygon_mesh_processing/orient_polygon_soup.h>
#include <CGAL/Polygon_mesh_processing/orientation.h>
#include <CGAL/Polygon_mesh_processing/polygon_soup_to_polygon_mesh.h>
#include <CGAL/boost/graph/convert_nef_polyhedron_to_polygon_mesh.h>
#include <CGAL/boost/graph/helpers.h>

#include <stdexcept>
#include <vector>

namespace PMP = CGAL::Polygon_mesh_processing;

namespace ss {

void Interrupt::check() const {
    if (cancel && cancel->load(std::memory_order_relaxed)) throw Interrupted(false);
    if (std::chrono::steady_clock::now() >= deadline) throw Interrupted(true);
}

namespace {

// Corefinement calls these hooks at every step of its main loops; throwing from them stops it (its inputs are our
// copies, so nothing outside is left half-changed).
struct Stop_visitor : PMP::Corefinement::Default_visitor<Mesh> {
    const Interrupt *stop;
    explicit Stop_visitor(const Interrupt *s) : stop(s) {}
    void progress_filtering_intersections(double) const { stop->check(); }
    void triangulating_faces_step() const { stop->check(); }
    void intersection_of_coplanar_faces_step() const { stop->check(); }
    void edge_face_intersections_step() const { stop->check(); }
    void start_building_output() const { stop->check(); }
};

void check(const Interrupt *stop) {
    if (stop) stop->check();
}

// Fallback for results corefinement cannot output: solids that touch themselves along an edge or at a point
// (e.g. a cylinder whose side lies exactly on a box face). Nef polyhedra handle these; the result is turned back
// into a closed mesh by duplicating the vertices where the walls touch.
Mesh nef_boolean(const Mesh &a, const Mesh &b, Op op, const Interrupt *stop) {
    using Nef = CGAL::Nef_polyhedron_3<K>;
    check(stop);
    Nef na(a);
    check(stop);
    Nef nb(b), r;
    check(stop);
    switch (op) {
    case Op::Union: r = na + nb; break;
    case Op::Subtract: r = na - nb; break;
    case Op::Intersect: r = na * nb; break;
    }
    check(stop);
    r = r.regularization();  // drop lower-dimensional leftovers (zero-thickness walls, loose edges)
    check(stop);
    std::vector<Point> points;
    std::vector<std::vector<std::size_t>> polygons;
    CGAL::convert_nef_polyhedron_to_polygon_soup(r, points, polygons, true);
    Mesh out;
    if (polygons.empty()) return out;  // empty result
    PMP::orient_polygon_soup(points, polygons);  // splits non-manifold vertices and edges
    PMP::polygon_soup_to_polygon_mesh(points, polygons, out);
    if (!CGAL::is_closed(out) || !PMP::does_bound_a_volume(out))
        throw std::runtime_error("boolean: result is not a closed solid (Nef fallback)");
    if (!PMP::is_outward_oriented(out)) PMP::reverse_face_orientations(out);
    return out;
}

} // namespace

Mesh boolean_op(const Mesh &a0, const Mesh &b0, Op op, const Interrupt *stop) {
    for (const Mesh *in : {&a0, &b0}) {
        check(stop);
        if (!CGAL::is_closed(*in) || !PMP::does_bound_a_volume(*in))
            throw std::runtime_error("boolean: an input is not a closed solid");
    }
    check(stop);
    Mesh a = a0, b = b0, out;  // corefinement changes its inputs, so work on copies
    bool ok = false;
    if (stop) {
        const auto np = CGAL::parameters::visitor(Stop_visitor(stop));
        const auto none = CGAL::parameters::default_values();
        switch (op) {
        case Op::Union: ok = PMP::corefine_and_compute_union(a, b, out, np, none, none); break;
        case Op::Subtract: ok = PMP::corefine_and_compute_difference(a, b, out, np, none, none); break;
        case Op::Intersect: ok = PMP::corefine_and_compute_intersection(a, b, out, np, none, none); break;
        }
    } else {
        switch (op) {
        case Op::Union: ok = PMP::corefine_and_compute_union(a, b, out); break;
        case Op::Subtract: ok = PMP::corefine_and_compute_difference(a, b, out); break;
        case Op::Intersect: ok = PMP::corefine_and_compute_intersection(a, b, out); break;
        }
    }
    if (!ok) return nef_boolean(a0, b0, op, stop);  // corefinement refuses non-manifold results; Nef does not
    check(stop);
    out.collect_garbage();
    return out;
}

} // namespace ss
