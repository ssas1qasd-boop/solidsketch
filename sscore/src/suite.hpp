// Shared helpers of the geometry test suite (tests.cpp) and the engine benchmark (bench.cpp). They work through the
// public C API, like the app. Booleans go to the engine in suite::engine (AUTO, the app's path, unless the benchmark
// sets one).
#pragma once

#include "sscore.h"

#include <algorithm>
#include <chrono>
#include <cmath>
#include <functional>
#include <memory>
#include <string>
#include <vector>

namespace ss {
namespace suite {

constexpr double kPi = 3.14159265358979323846;

// engine used by op() on this thread: SS_ENGINE_AUTO for the self-tests, CGAL or Manifold in the benchmark
extern thread_local int engine;
// milliseconds this thread spent checking results (closed solid + exact volume), for the benchmark
extern thread_local double check_ms;

using P = std::unique_ptr<ss_mesh, decltype(&ss_mesh_free)>;
inline P own(ss_mesh *m) { return P(m, ss_mesh_free); }
inline P box(double x, double y, double z, double dx, double dy, double dz) { return own(ss_box(x, y, z, dx, dy, dz)); }
inline P cyl(double x, double y, double z, double r, double h, int n) { return own(ss_cylinder(x, y, z, r, h, n)); }
inline P sph(double x, double y, double z, double r, int n, int k) { return own(ss_sphere(x, y, z, r, n, k)); }
inline P op(const P &a, const P &b, int o) { return own(a && b ? ss_boolean_engine(engine, a.get(), b.get(), o) : nullptr); }

// Volume of an n-sided prism inscribed in a circle of radius r, height h (what ss_cylinder builds).
inline double prism(double r, double h, int n) { return 0.5 * n * r * r * std::sin(2 * kPi / n) * h; }

struct Outcome {
    double v = 0, expected = 0;
    double rel_tol = 0;  // 0 = must be exactly equal
    bool check = true;   // false: no expected volume, only "closed solid" is checked
    std::string error;   // set if a step failed
    int tris = -1;       // triangles of the (first) measured result
    bool solid = false;  // that result is closed and bounds a volume
};

// Volume of a result mesh, with the checks every result must pass.
inline Outcome measure(const P &m, double expected, double rel_tol = 0) {
    Outcome o;
    o.expected = expected;
    o.rel_tol = rel_tol;
    if (!m) {
        o.error = ss_last_error();
        return o;
    }
    o.tris = ss_mesh_triangle_count(m.get());
    const auto t0 = std::chrono::steady_clock::now();
    o.solid = ss_mesh_is_solid(m.get()) != 0;
    if (!o.solid) o.error = "result is not a closed solid";
    else o.v = ss_mesh_volume(m.get());
    check_ms += std::chrono::duration<double, std::milli>(std::chrono::steady_clock::now() - t0).count();
    return o;
}

// A result without a known volume: only checked to be a closed solid (the engines are compared on its volume).
inline Outcome measure_any(const P &m) {
    Outcome o = measure(m, 0);
    o.check = false;
    return o;
}

inline bool passed(const Outcome &o) {
    if (!o.error.empty()) return false;
    if (!o.check) return o.solid;
    if (o.rel_tol == 0) return o.v == o.expected;
    return std::fabs(o.v - o.expected) <= o.rel_tol * std::max(1.0, std::fabs(o.expected));
}

struct Case {
    const char *name;
    std::function<Outcome()> run;
    bool in_bench = true;  // false: self-test only (keeps the benchmark's case numbers as in M4)
};

const std::vector<Case> &test_cases();  // the self-test suite (tests.cpp)

} // namespace suite
} // namespace ss
