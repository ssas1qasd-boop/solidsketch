// Internal C++ side of sscore (CGAL). The app only sees the C API in include/sscore.h.
#pragma once

#include <CGAL/Exact_predicates_exact_constructions_kernel.h>
#include <CGAL/Surface_mesh.h>

#include <string>
#include <vector>

namespace ss {

using K = CGAL::Exact_predicates_exact_constructions_kernel;  // exact (Boost.Multiprecision numbers, see CMakeLists)
using Point = K::Point_3;
using Mesh = CGAL::Surface_mesh<Point>;

// Closed, outward-oriented triangle meshes. They throw std::runtime_error on bad arguments.
Mesh make_box(double x, double y, double z, double dx, double dy, double dz);         // min corner + size
Mesh make_cylinder(double cx, double cy, double cz, double r, double h, int segments);  // axis +Z from base centre
Mesh make_sphere(double cx, double cy, double cz, double r, int segments, int rings); // UV sphere

enum class Op { Union = 0, Subtract = 1, Intersect = 2 };

// Exact boolean by corefinement. a and b are not modified. Throws std::runtime_error on failure.
Mesh boolean_op(const Mesh &a, const Mesh &b, Op op);

// The same operation by Manifold (double precision; milestone 4 benchmark). Inputs are converted to Manifold, the
// result back to an exact mesh of its double coordinates. Throws std::runtime_error on failure.
Mesh manifold_boolean(const Mesh &a, const Mesh &b, Op op);

// Benchmark counters of this thread: milliseconds spent inside the boolean kernels (CGAL: boolean_op; Manifold: the
// boolean itself, without converting meshes in and out), and the number of booleans run.
extern thread_local double g_kernel_ms;
extern thread_local int g_boolean_count;

// Triangle soup for rendering: per corner x,y,z,nx,ny,nz (18 floats per triangle). Normals are smoothed across
// edges whose dihedral angle is below crease_deg (round surfaces look round, box edges stay sharp).
std::vector<float> render_data(const Mesh &m, double crease_deg);

} // namespace ss
