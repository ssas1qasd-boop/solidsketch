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
namespace {

// Fallback for results corefinement cannot output: solids that touch themselves along an edge or at a point
// (e.g. a cylinder whose side lies exactly on a box face). Nef polyhedra handle these; the result is turned back
// into a closed mesh by duplicating the vertices where the walls touch.
Mesh nef_boolean(const Mesh &a, const Mesh &b, Op op) {
    using Nef = CGAL::Nef_polyhedron_3<K>;
    Nef na(a), nb(b), r;
    switch (op) {
    case Op::Union: r = na + nb; break;
    case Op::Subtract: r = na - nb; break;
    case Op::Intersect: r = na * nb; break;
    }
    r = r.regularization();  // drop lower-dimensional leftovers (zero-thickness walls, loose edges)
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

Mesh boolean_op(const Mesh &a0, const Mesh &b0, Op op) {
    for (const Mesh *in : {&a0, &b0})
        if (!CGAL::is_closed(*in) || !PMP::does_bound_a_volume(*in))
            throw std::runtime_error("boolean: an input is not a closed solid");
    Mesh a = a0, b = b0, out;  // corefinement changes its inputs, so work on copies
    bool ok = false;
    switch (op) {
    case Op::Union: ok = PMP::corefine_and_compute_union(a, b, out); break;
    case Op::Subtract: ok = PMP::corefine_and_compute_difference(a, b, out); break;
    case Op::Intersect: ok = PMP::corefine_and_compute_intersection(a, b, out); break;
    }
    if (!ok) return nef_boolean(a0, b0, op);  // corefinement refuses non-manifold results; Nef does not
    out.collect_garbage();
    return out;
}

} // namespace ss
