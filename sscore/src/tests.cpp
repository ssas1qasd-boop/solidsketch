// On-device geometry test suite, run through the public C API (the same calls the app makes).
// Expected volumes are exact where the geometry is exact (boxes); round shapes are compared with a relative
// tolerance, because their vertices come from cos/sin in double precision.
// The same cases are listed in tests/models/README.md.
#include "sscore.h"

#include <algorithm>
#include <chrono>
#include <cmath>
#include <cstdio>
#include <functional>
#include <memory>
#include <string>
#include <vector>

namespace {

constexpr double kPi = 3.14159265358979323846;

using P = std::unique_ptr<ss_mesh, decltype(&ss_mesh_free)>;
P own(ss_mesh *m) { return P(m, ss_mesh_free); }
P box(double x, double y, double z, double dx, double dy, double dz) { return own(ss_box(x, y, z, dx, dy, dz)); }
P cyl(double x, double y, double z, double r, double h, int n) { return own(ss_cylinder(x, y, z, r, h, n)); }
P sph(double x, double y, double z, double r, int n, int k) { return own(ss_sphere(x, y, z, r, n, k)); }
P op(const P &a, const P &b, int o) { return own(a && b ? ss_boolean(a.get(), b.get(), o) : nullptr); }

// Volume of an n-sided prism inscribed in a circle of radius r, height h (what ss_cylinder builds).
double prism(double r, double h, int n) { return 0.5 * n * r * r * std::sin(2 * kPi / n) * h; }

struct Outcome {
    double v = 0, expected = 0;
    double rel_tol = 0;  // 0 = must be exactly equal
    std::string error;   // set if a step failed
};

// Volume of a result mesh, with the checks every result must pass.
Outcome measure(const P &m, double expected, double rel_tol = 0) {
    Outcome o;
    o.expected = expected;
    o.rel_tol = rel_tol;
    if (!m) o.error = ss_last_error();
    else if (!ss_mesh_is_solid(m.get())) o.error = "result is not a closed solid";
    else o.v = ss_mesh_volume(m.get());
    return o;
}

// A = box(-1,-1,-1, 2,2,2), B given. Runs union, subtract and intersect; checks
// V(A-B) + V(A&B) = V(A) = 8 and V(A|B) + V(A&B) = V(A) + V(B). Reports V(A-B) + V(A&B) against 8.
Outcome viewer_case(const P &b) {
    const P a = box(-1, -1, -1, 2, 2, 2);
    const Outcome u = measure(op(a, b, SS_UNION), 0), d = measure(op(a, b, SS_SUBTRACT), 0),
                  i = measure(op(a, b, SS_INTERSECT), 0);
    Outcome o;
    o.expected = 8;
    o.rel_tol = 1e-9;
    for (const Outcome *x : {&u, &d, &i})
        if (o.error.empty() && !x->error.empty()) o.error = x->error;
    if (!o.error.empty()) return o;
    o.v = d.v + i.v;
    const double vb = b ? ss_mesh_volume(b.get()) : 0;
    if (std::fabs(u.v + i.v - (8 + vb)) > 1e-9 * (8 + vb)) o.error = "V(A|B) + V(A&B) != V(A) + V(B)";
    return o;
}

struct Case {
    const char *name;
    std::function<Outcome()> run;
};

const std::vector<Case> &cases() {
    static const std::vector<Case> all = {
        // primitives
        {"box 2x2x2", [] { return measure(box(0, 0, 0, 2, 2, 2), 8); }},
        {"cylinder r1 h2 n64", [] { return measure(cyl(0, 0, 0, 1, 2, 64), prism(1, 2, 64), 1e-9); }},
        {"sphere r1 48x24", [] {
             Outcome o = measure(sph(0, 0, 0, 1, 48, 24), 4.0 / 3.0 * kPi, 0.02);
             if (o.error.empty() && o.v >= o.expected) o.error = "polyhedral sphere must be smaller than the true one";
             return o;
         }},
        // box/box, exact
        {"union overlap", [] { return measure(op(box(0, 0, 0, 2, 2, 2), box(1, 1, 1, 2, 2, 2), SS_UNION), 15); }},
        {"union coplanar", [] { return measure(op(box(0, 0, 0, 2, 2, 2), box(1, 0, 0, 2, 2, 2), SS_UNION), 12); }},
        {"subtract corner", [] { return measure(op(box(0, 0, 0, 2, 2, 2), box(1, 1, 1, 2, 2, 2), SS_SUBTRACT), 7); }},
        {"intersect corner", [] { return measure(op(box(0, 0, 0, 2, 2, 2), box(1, 1, 1, 2, 2, 2), SS_INTERSECT), 1); }},
        {"subtract through", [] { return measure(op(box(0, 0, 0, 2, 2, 2), box(0.5, 0.5, -1, 1, 1, 4), SS_SUBTRACT), 6); }},
        {"subtract coplanar half", [] { return measure(op(box(0, 0, 0, 2, 2, 2), box(0, 0, 0, 1, 2, 2), SS_SUBTRACT), 4); }},
        {"union identical", [] { return measure(op(box(0, 0, 0, 2, 2, 2), box(0, 0, 0, 2, 2, 2), SS_UNION), 8); }},
        {"subtract identical", [] { return measure(op(box(0, 0, 0, 2, 2, 2), box(0, 0, 0, 2, 2, 2), SS_SUBTRACT), 0); }},
        {"union touching faces", [] { return measure(op(box(0, 0, 0, 1, 1, 1), box(1, 0, 0, 1, 1, 1), SS_UNION), 2); }},
        // non-manifold results (corefinement refuses them; the Nef fallback must handle them)
        {"union edge-touching (Nef)", [] { return measure(op(box(0, 0, 0, 1, 1, 1), box(1, 1, 0, 1, 1, 1), SS_UNION), 2); }},
        {"union corner-touching (Nef)", [] { return measure(op(box(0, 0, 0, 1, 1, 1), box(1, 1, 1, 1, 1, 1), SS_UNION), 2); }},
        // round shapes
        {"box - cylinder", [] {
             return measure(op(box(-1, -1, -1, 2, 2, 2), cyl(0, 0, -2, 0.5, 4, 64), SS_SUBTRACT), 8 - 2 * prism(0.5, 1, 64), 1e-9);
         }},
        {"box & sphere (inside)", [] {
             return measure(op(box(-1, -1, -1, 2, 2, 2), sph(0, 0, 0, 2, 48, 24), SS_INTERSECT), 8);
         }},
        {"sphere - box", [] {
             const P s = sph(0, 0, 0, 2, 48, 24);
             return measure(op(s, box(-1, -1, -1, 2, 2, 2), SS_SUBTRACT), (s ? ss_mesh_volume(s.get()) : 0) - 8, 1e-9);
         }},
        // identities on a compound body: V(A-C)+V(A&C) = V(A) and V(A|C)+V(A&C) = V(A)+V(C)
        {"identity A-C + A&C", [] {
             const P a = op(box(0, 0, 0, 2, 2, 2), box(1, 1, 1, 2, 2, 2), SS_UNION), c = cyl(1.5, 1.0, -1, 0.8, 5, 48);
             const P d = op(a, c, SS_SUBTRACT), i = op(a, c, SS_INTERSECT);
             Outcome o = measure(d, 15, 1e-9);
             const Outcome oi = measure(i, 0);
             if (o.error.empty()) o.error = oi.error;
             o.v += oi.v;
             return o;
         }},
        {"identity A|C + A&C", [] {
             const P a = op(box(0, 0, 0, 2, 2, 2), box(1, 1, 1, 2, 2, 2), SS_UNION), c = cyl(1.5, 1.0, -1, 0.8, 5, 48);
             const P u = op(a, c, SS_UNION), i = op(a, c, SS_INTERSECT);
             Outcome o = measure(u, 15 + (c ? ss_mesh_volume(c.get()) : 0), 1e-9);
             const Outcome oi = measure(i, 0);
             if (o.error.empty()) o.error = oi.error;
             o.v += oi.v;
             return o;
         }},
        // the 3D viewer's scenes (ViewerActivity), all three operations, checked by the same two identities
        {"viewer box/cylinder 3 ops", [] { return viewer_case(cyl(0.3, 0.3, -1.6, 0.7, 3.2, 64)); }},
        {"viewer box/sphere 3 ops", [] { return viewer_case(sph(0.7, 0.7, 0.7, 0.95, 64, 32)); }},
        // a plate with 9 holes, one subtract at a time (chained booleans)
        {"plate minus 9 holes", [] {
             P plate = box(0, 0, 0, 10, 10, 2);
             for (int i = 0; i < 3 && plate; ++i)
                 for (int j = 0; j < 3 && plate; ++j) plate = op(plate, cyl(2 + 3 * i, 2 + 3 * j, -1, 1, 4, 32), SS_SUBTRACT);
             return measure(plate, 200 - 9 * prism(1, 2, 32), 1e-9);
         }},
    };
    return all;
}

bool passed(const Outcome &o) {
    if (!o.error.empty()) return false;
    if (o.rel_tol == 0) return o.v == o.expected;
    return std::fabs(o.v - o.expected) <= o.rel_tol * std::max(1.0, std::fabs(o.expected));
}

} // namespace

extern "C" int sscore_test_count(void) { return static_cast<int>(cases().size()); }

extern "C" const char *sscore_test_name(int index) {
    return index >= 0 && index < sscore_test_count() ? cases()[index].name : "";
}

extern "C" int sscore_run_test(int index, char *buf, int size) {
    if (index < 0 || index >= sscore_test_count()) {
        if (buf && size > 0) std::snprintf(buf, static_cast<size_t>(size), "FAIL no test %d", index);
        return 0;
    }
    const Case &c = cases()[index];
    const auto t0 = std::chrono::steady_clock::now();
    Outcome o;
    try {
        o = c.run();
    } catch (const std::exception &e) {
        o.error = e.what();
    } catch (...) {
        o.error = "unknown exception";
    }
    const double ms = std::chrono::duration<double, std::milli>(std::chrono::steady_clock::now() - t0).count();
    const bool ok = passed(o);
    char line[320];
    if (o.error.empty())
        std::snprintf(line, sizeof line, "%s %s  V=%.10g exp %.10g  %.0f ms", ok ? "OK  " : "FAIL", c.name, o.v, o.expected, ms);
    else
        std::snprintf(line, sizeof line, "FAIL %s  %s  %.0f ms", c.name, o.error.c_str(), ms);
    if (buf && size > 0) std::snprintf(buf, static_cast<size_t>(size), "%s", line);
    return ok ? 1 : 0;
}
