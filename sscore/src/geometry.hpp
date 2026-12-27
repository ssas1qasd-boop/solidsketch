// Internal C++ side of sscore (CGAL). The app only sees the C API in include/sscore.h.
#pragma once

#include <CGAL/Exact_predicates_exact_constructions_kernel.h>
#include <CGAL/Surface_mesh.h>

#include <atomic>
#include <chrono>
#include <stdexcept>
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

// Stops a long CGAL boolean: a cancel flag (set from any thread) and a deadline. check() throws Interrupted.
struct Interrupt {
    const std::atomic<bool> *cancel = nullptr;
    std::chrono::steady_clock::time_point deadline = std::chrono::steady_clock::time_point::max();
    void check() const;
};
struct Interrupted : std::runtime_error {
    bool timeout;  // false: cancelled
    explicit Interrupted(bool timeout_)
        : std::runtime_error(timeout_ ? "boolean: time limit reached" : "boolean: cancelled"), timeout(timeout_) {}
};

// Exact boolean by corefinement. a and b are not modified. Throws std::runtime_error on failure.
// With stop, it also throws Interrupted when stop->check() does: checked often inside corefinement and between the
// steps of the Nef fallback (a single Nef step cannot be interrupted).
Mesh boolean_op(const Mesh &a, const Mesh &b, Op op, const Interrupt *stop = nullptr);

// The same operation by Manifold (double precision; the primary engine since 2026-10-19). Inputs are converted to
// Manifold, the result back to an exact mesh of its double coordinates. Throws std::runtime_error on failure.
Mesh manifold_boolean(const Mesh &a, const Mesh &b, Op op);

// Where an extrusion first enters a body (step 5.8, the cut preview): if body and prism overlap with a volume above
// 1e-6 of the prism's, writes the smallest distance along n (unit) from o of their overlap and returns true; false if
// they are apart or only touch. Manifold, double precision. Throws std::runtime_error on failure.
bool manifold_overlap_reach(const Mesh &body, const Mesh &prism, const double o[3], const double n[3], double *reach);

// Benchmark counters of this thread: milliseconds spent inside the boolean kernels (CGAL: boolean_op; Manifold: the
// boolean itself, without converting meshes in and out), and the number of booleans run.
extern thread_local double g_kernel_ms;
extern thread_local int g_boolean_count;

// Sets what ss_last_error_code() and ss_last_error() report on this thread (for code outside api.cpp).
void set_error(int code, const char *text);

// Not enough memory for a boolean (memory guard, or a real std::bad_alloc). The text is meant for the user.
struct MemoryError : std::runtime_error {
    using std::runtime_error::runtime_error;
};

// The production boolean (ss_boolean): Manifold first; CGAL only if Manifold throws or its result fails the check
// (not closed, no positive volume, or empty where it should not be). The CGAL fallback gets fallback_ms (<= 0: no
// limit) and the cancel flag; its result is rounded to double coordinates like Manifold's, so using it later is cheap.
// Memory guard: before each engine runs, its memory is estimated from the input triangles (Manifold 0.7 KB, CGAL
// 4 KB per triangle); it is refused (MemoryError, inputs unchanged) above a quarter of mem_available bytes
// (<= 0: unknown) or above a fixed triangle limit (Manifold 500,000, CGAL 80,000). If only CGAL is too big, the
// fallback is skipped.
// Throws std::runtime_error (both engines failed), MemoryError or Interrupted; info is filled in either case.
struct AutoInfo {
    int engine = -1;              // engine of the result: SS_ENGINE_MANIFOLD or SS_ENGINE_CGAL; -1 if none
    std::string fallback_reason;  // why Manifold's result was not used; empty if it was
};
Mesh auto_boolean(const Mesh &a, const Mesh &b, Op op, int fallback_ms, const std::atomic<bool> *cancel,
                  long long mem_available, AutoInfo &info);

// Test hook (host and self-tests only): makes the next booleans on this thread fail on purpose.
struct ForceFail {
    enum Manifold { None, Throw, Empty, Open } manifold = None;
    bool cgal = false;  // CGAL throws as well
    bool oom = false;   // Manifold throws std::bad_alloc (instead of the above)
};
extern thread_local ForceFail g_force_fail;

// Triangle soup for rendering: per corner x,y,z,nx,ny,nz (18 floats per triangle). Normals are smoothed across
// edges whose dihedral angle is below crease_deg (round surfaces look round, box edges stay sharp).
std::vector<float> render_data(const Mesh &m, double crease_deg);

// Edges for drawing: x,y,z of both ends (6 floats per edge) where two faces meet at more than crease_deg, and open
// edges (web: the body's edge lines).
std::vector<float> edge_data(const Mesh &m, double crease_deg);
// Studio view's wires (6 floats per edge): the mesh as a modeller draws it, four-sided cells without their diagonals and
// flat faces without the lines a cut leaves inside them.
std::vector<float> wire_data(const Mesh &m);
// The cell of each face (in face order) that lies on a curved face; -1: a flat face or a lone triangle.
std::vector<int> curved_cells(const Mesh &m);
// The face map in which a boolean's result remembers those cells.
constexpr const char *kCellMap = "f:cell";
constexpr std::uint64_t kCellId = 1u << 30;  // a Manifold faceID from here up is a cell

// A prism (milestone 5.5): the loops (x, y pairs; outlines counter-clockwise, holes clockwise, as ss_region_loop gives
// them) on the plane with origin o and axes u, v, n, swept along n from offset `from` to offset `to` (from < to).
// Built by Manifold's Extrude, as in the web build. Throws std::runtime_error on failure.
Mesh extrude_loops(const std::vector<std::vector<double>> &loops, const double o[3], const double u[3],
                   const double v[3], const double n[3], double from, double to);

} // namespace ss
