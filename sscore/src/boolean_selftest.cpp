// On-device self-test of CGAL exact booleans (Epeck + corefinement, Boost.Multiprecision numbers).
#include "sscore.h"

#include <CGAL/Exact_predicates_exact_constructions_kernel.h>
#include <CGAL/Polygon_mesh_processing/corefinement.h>
#include <CGAL/Polygon_mesh_processing/measure.h>
#include <CGAL/Polygon_mesh_processing/orientation.h>
#include <CGAL/Surface_mesh.h>

#include <chrono>
#include <cstdio>
#include <string>

namespace PMP = CGAL::Polygon_mesh_processing;
using K = CGAL::Exact_predicates_exact_constructions_kernel;
using Mesh = CGAL::Surface_mesh<K::Point_3>;

namespace {

// Axis-aligned box [x0,x0+s]^3 as a closed triangle mesh, faces wound outward.
Mesh cube(double x0, double y0, double z0, double s) {
    Mesh m;
    Mesh::Vertex_index v[8];
    for (int i = 0; i < 8; ++i) {
        const int bx = (i == 1 || i == 2 || i == 5 || i == 6), by = (i == 2 || i == 3 || i == 6 || i == 7), bz = i >= 4;
        v[i] = m.add_vertex(K::Point_3(x0 + bx * s, y0 + by * s, z0 + bz * s));
    }
    const int quads[6][4] = {{0, 3, 2, 1}, {4, 5, 6, 7}, {0, 1, 5, 4}, {2, 3, 7, 6}, {0, 4, 7, 3}, {1, 2, 6, 5}};
    for (const auto &q : quads) {
        m.add_face(v[q[0]], v[q[1]], v[q[2]]);
        m.add_face(v[q[0]], v[q[2]], v[q[3]]);
    }
    return m;
}

// Union of two cubes; checks the result is closed and its volume is exactly `expected`. Returns 0 or an error code.
int union_case(Mesh a, Mesh b, int expected, int code_base) {
    if (!CGAL::is_closed(a) || !PMP::does_bound_a_volume(a)) return code_base + 1;
    Mesh out;
    if (!PMP::corefine_and_compute_union(a, b, out)) return code_base + 2;
    if (!CGAL::is_closed(out) || !PMP::does_bound_a_volume(out)) return code_base + 3;
    if (PMP::volume(out) != K::FT(expected)) return code_base + 4;   // exact comparison, no tolerance
    return 0;
}

} // namespace

extern "C" int sscore_boolean_selftest(char *buf, int size) {
    const auto t0 = std::chrono::steady_clock::now();
    int rc = union_case(cube(0, 0, 0, 2), cube(1, 1, 1, 2), 15, 10);  // overlapping corner: 8 + 8 - 1
    if (rc == 0) rc = union_case(cube(0, 0, 0, 2), cube(1, 0, 0, 2), 12, 20);  // coplanar faces: 2x2x3
    const double ms = std::chrono::duration<double, std::milli>(std::chrono::steady_clock::now() - t0).count();
    std::string text = rc == 0 ? "CGAL exact union OK (2 cases)" : "CGAL exact union FAILED code " + std::to_string(rc);
    char tail[64];
    std::snprintf(tail, sizeof tail, ", %.0f ms", ms);
    text += tail;
    if (buf && size > 0) std::snprintf(buf, static_cast<size_t>(size), "%s", text.c_str());
    return rc;
}
