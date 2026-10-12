#include "geometry.hpp"

#include <CGAL/Polygon_mesh_processing/corefinement.h>
#include <CGAL/Polygon_mesh_processing/orientation.h>
#include <CGAL/boost/graph/helpers.h>

#include <stdexcept>

namespace PMP = CGAL::Polygon_mesh_processing;

namespace ss {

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
    if (!ok) throw std::runtime_error("boolean: CGAL could not compute the result (non-manifold output)");
    out.collect_garbage();
    return out;
}

} // namespace ss
