// On-device geometry test suite, run through the public C API (the same calls the app makes).
// Expected volumes are exact where the geometry is exact (boxes); round shapes are compared with a relative
// tolerance, because their vertices come from cos/sin in double precision.
// The same cases are listed in tests/models/README.md.
#include "suite.hpp"
#include "geometry.hpp"  // ForceFail test hook

#include <chrono>
#include <cstdio>
#include <thread>

namespace ss {
namespace suite {

thread_local int engine = SS_ENGINE_AUTO;
thread_local double check_ms = 0;

namespace {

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
    o.tris = d.tris;
    o.solid = true;
    const double vb = b ? ss_mesh_volume(b.get()) : 0;
    if (std::fabs(u.v + i.v - (8 + vb)) > 1e-9 * (8 + vb)) o.error = "V(A|B) + V(A&B) != V(A) + V(B)";
    return o;
}

// Makes Manifold (and optionally CGAL) fail on purpose while it is in scope.
struct Forced {
    explicit Forced(ForceFail::Manifold m, bool cgal = false) { g_force_fail = ForceFail{m, cgal}; }
    explicit Forced(const ForceFail &f) { g_force_fail = f; }
    ~Forced() { g_force_fail = ForceFail(); }
};

// A test that checks conditions instead of a volume: passes if every check holds.
Outcome checks() {
    Outcome o;
    o.check = false;
    o.solid = true;
    return o;
}
void expect(Outcome &o, bool ok, const std::string &what) {
    if (!ok && o.error.empty()) o.error = what;
}

// The fallback is used (CGAL produced the result) and its volume is right.
Outcome fallback_case(ForceFail::Manifold how, const P &a, const P &b, int o, double expected, double rel_tol = 0) {
    P r = own(nullptr);
    std::string reason;
    int eng;
    {
        const Forced f(how);
        r = op(a, b, o);
        eng = ss_last_engine();
        reason = ss_last_fallback_reason();
    }
    Outcome out = measure(r, expected, rel_tol);
    if (out.error.empty() && eng != SS_ENGINE_CGAL) out.error = "result did not come from the CGAL fallback";
    if (out.error.empty() && reason.empty()) out.error = "no fallback reason";
    return out;
}

// m is unchanged after a failed boolean: same triangles, still closed, same volume.
void expect_unchanged(Outcome &o, const P &m, int tris, double v) {
    expect(o, m && ss_mesh_triangle_count(m.get()) == tris && ss_mesh_is_solid(m.get()) && ss_mesh_volume(m.get()) == v,
           "an input changed after the failed boolean");
}

// A CGAL fallback on sphere - sphere 128x64 (long enough to stop), with a time limit or a cancel from another thread.
Outcome stop_case(bool timeout) {
    const P a = sph(0, 0, 0, 1, 128, 64), b = sph(0.4, 0.3, 0.2, 1, 128, 64);
    Outcome o = checks();
    if (!a || !b) {
        o.error = ss_last_error();
        return o;
    }
    const int ta = ss_mesh_triangle_count(a.get());
    const double va = ss_mesh_volume(a.get());
    ss_cancel *c = ss_cancel_new();
    std::thread canceller;
    if (!timeout)
        canceller = std::thread([c] {
            std::this_thread::sleep_for(std::chrono::milliseconds(30));
            ss_cancel_request(c);
        });
    const auto t0 = std::chrono::steady_clock::now();
    ss_mesh *r;
    {
        const Forced f(ForceFail::Throw);
        r = ss_boolean_ex(a.get(), b.get(), SS_SUBTRACT, timeout ? 50 : 0, c, 0);
    }
    const int code = ss_last_error_code();
    const std::string err = ss_last_error();
    const double ms = std::chrono::duration<double, std::milli>(std::chrono::steady_clock::now() - t0).count();
    if (canceller.joinable()) canceller.join();
    ss_cancel_free(c);
    expect(o, r == nullptr, "the boolean was not stopped");
    ss_mesh_free(r);
    expect(o, code == (timeout ? SS_ERR_TIMEOUT : SS_ERR_CANCELLED),
           "wrong error code " + std::to_string(code) + " (" + err + ")");
    expect(o, ms < 5000, "stopping took " + std::to_string(static_cast<int>(ms)) + " ms");
    expect_unchanged(o, a, ta, va);
    o.v = ms;  // shown as V= in the result line: milliseconds until the boolean returned
    return o;
}

// Benchmark cases 30/31: removing six octants of a 2-cube one at a time leaves two unit cubes, octant 0 and octant
// `second` (3 = (1,1,0): they touch along an edge; 7 = (1,1,1): at a corner). Checks that the result really is these
// two cubes: closed, volume 2, every triangle lies on a face of one of them, and each cube's triangles enclose 1.
Outcome two_cubes(int second) {
    P body = box(0, 0, 0, 2, 2, 2);
    for (int k = 1; k < 8 && body; ++k)
        if (k != second) body = op(body, box(k & 1, (k >> 1) & 1, (k >> 2) & 1, 1, 1, 1), SS_SUBTRACT);
    Outcome o = measure(body, 2);
    if (!o.error.empty()) return o;
    int n = 0;
    float *d = ss_mesh_render_data(body.get(), 0, &n);
    if (!d) {
        o.error = ss_last_error();
        return o;
    }
    const double lo[2][3] = {{0, 0, 0}, {double(second & 1), double((second >> 1) & 1), double((second >> 2) & 1)}};
    double vol6[2] = {0, 0};  // 6 x volume: exact here, the corners are small integers
    for (int t = 0; t + 18 <= n && o.error.empty(); t += 18) {
        double p[3][3];
        for (int c = 0; c < 3; ++c)
            for (int i = 0; i < 3; ++i) p[c][i] = d[t + 6 * c + i];
        int cube = -1;
        for (int q = 0; q < 2 && cube < 0; ++q) {
            bool in = true, on_face = false;
            for (int i = 0; i < 3; ++i) {
                bool all_lo = true, all_hi = true;
                for (int c = 0; c < 3; ++c) {
                    in = in && p[c][i] >= lo[q][i] && p[c][i] <= lo[q][i] + 1;
                    all_lo = all_lo && p[c][i] == lo[q][i];
                    all_hi = all_hi && p[c][i] == lo[q][i] + 1;
                }
                on_face = on_face || all_lo || all_hi;
            }
            if (in && on_face) cube = q;
        }
        if (cube < 0) {
            o.error = "a triangle is not on a face of either cube";
            break;
        }
        vol6[cube] += p[0][0] * (p[1][1] * p[2][2] - p[1][2] * p[2][1]) -
                      p[0][1] * (p[1][0] * p[2][2] - p[1][2] * p[2][0]) + p[0][2] * (p[1][0] * p[2][1] - p[1][1] * p[2][0]);
    }
    ss_free(d);
    if (o.error.empty() && (vol6[0] != 6 || vol6[1] != 6))
        o.error = "volumes per cube " + std::to_string(vol6[0] / 6) + " and " + std::to_string(vol6[1] / 6) +
                  ", expected 1 and 1";
    return o;
}

// Memory guard: a op b with mem_available bytes free must be refused with SS_ERR_MEMORY, quickly (no engine runs
// that the guard stopped), inputs unchanged, and a message that starts with `lead`.
Outcome memory_case(const P &a, const P &b, long long mem_available, const ForceFail &force, const std::string &lead) {
    Outcome o = checks();
    if (!a || !b) {
        o.error = ss_last_error();
        return o;
    }
    const int ta = ss_mesh_triangle_count(a.get());
    const double va = ss_mesh_volume(a.get());
    const auto t0 = std::chrono::steady_clock::now();
    ss_mesh *r;
    {
        const Forced f(force);
        r = ss_boolean_ex(a.get(), b.get(), SS_SUBTRACT, 0, nullptr, mem_available);
    }
    const double ms = std::chrono::duration<double, std::milli>(std::chrono::steady_clock::now() - t0).count();
    const int code = ss_last_error_code(), engine = ss_last_engine();
    const std::string err = ss_last_error();
    ss_mesh_free(r);
    expect(o, !r && code == SS_ERR_MEMORY, "expected SS_ERR_MEMORY, got code " + std::to_string(code) + " (" + err + ")");
    expect(o, err.compare(0, lead.size(), lead) == 0, "unexpected message: " + err);
    expect(o, engine == -1, "no engine may produce a result");
    expect(o, ms < 2000, "the guard took " + std::to_string(static_cast<int>(ms)) + " ms");
    expect_unchanged(o, a, ta, va);
    o.v = ms;
    return o;
}

} // namespace

const std::vector<Case> &test_cases() {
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
        // benchmark cases 30/31 on the app's path: the result must be exactly the two unit cubes left over
        {"two cubes left, touching along an edge", [] { return two_cubes(3); }, false},
        {"two cubes left, touching at a corner", [] { return two_cubes(7); }, false},
        // Manifold first, CGAL fallback (owner's decision 2026-10-19); Manifold is made to fail on purpose
        {"fallback: Manifold throws -> CGAL", [] {
             return fallback_case(ForceFail::Throw, box(0, 0, 0, 2, 2, 2), box(1, 1, 1, 2, 2, 2), SS_SUBTRACT, 7);
         }, false},
        {"fallback: Manifold empty union -> CGAL", [] {
             return fallback_case(ForceFail::Empty, box(0, 0, 0, 2, 2, 2), box(1, 1, 1, 2, 2, 2), SS_UNION, 15);
         }, false},
        {"fallback: Manifold open result -> CGAL", [] {
             return fallback_case(ForceFail::Open, box(-1, -1, -1, 2, 2, 2), cyl(0, 0, -2, 0.5, 4, 64), SS_SUBTRACT,
                                  8 - 2 * prism(0.5, 1, 64), 1e-9);
         }, false},
        {"fallback: empty results Manifold may give", [] {
             Outcome o = checks();
             const P a = box(0, 0, 0, 2, 2, 2);
             const P d = op(a, box(-1, -1, -1, 4, 4, 4), SS_SUBTRACT);  // a inside b: empty, no fallback
             expect(o, d && ss_mesh_triangle_count(d.get()) == 0 && ss_last_engine() == SS_ENGINE_MANIFOLD,
                    "a - (box around a) must be empty, from Manifold");
             const P i = op(a, box(5, 5, 5, 1, 1, 1), SS_INTERSECT);  // far apart: empty, no fallback
             expect(o, i && ss_mesh_triangle_count(i.get()) == 0 && ss_last_engine() == SS_ENGINE_MANIFOLD,
                    "intersection of far boxes must be empty, from Manifold");
             return o;
         }, false},
        {"fallback: both fail, inputs unchanged", [] {
             Outcome o = checks();
             const P a = box(0, 0, 0, 2, 2, 2), b = box(1, 1, 1, 2, 2, 2);
             P r = own(nullptr);
             {
                 const Forced f(ForceFail::Throw, true);
                 r = op(a, b, SS_UNION);
             }
             const int code = ss_last_error_code();
             const std::string err = ss_last_error();
             expect(o, !r && code == SS_ERR_FAILED, "a failed boolean must return NULL with SS_ERR_FAILED");
             expect(o, err.find("Manifold") != std::string::npos && err.find("CGAL") != std::string::npos,
                    "the error must name both engines: " + err);
             expect_unchanged(o, a, 12, 8);
             expect_unchanged(o, b, 12, 8);
             return o;
         }, false},
        {"fallback: CGAL fails too (edge-touching), unchanged", [] {
             // benchmark case 30: after removing octant (1,0,0), removing (0,1,0) leaves a body that touches itself
             // along the edge x=y=1, which our CGAL path cannot output (known problem); Manifold is forced off
             Outcome o = checks();
             const P a = op(box(0, 0, 0, 2, 2, 2), box(1, 0, 0, 1, 1, 1), SS_SUBTRACT);
             if (!a) {
                 o.error = ss_last_error();
                 return o;
             }
             const int ta = ss_mesh_triangle_count(a.get());
             const double va = ss_mesh_volume(a.get());
             const P cut = box(0, 1, 0, 1, 1, 1);
             P r = own(nullptr);
             {
                 const Forced f(ForceFail::Throw);
                 r = op(a, cut, SS_SUBTRACT);
             }
             const int code = ss_last_error_code();
             expect(o, !r && code == SS_ERR_FAILED, "expected both engines to fail");
             expect_unchanged(o, a, ta, va);
             expect(o, va == 7, "the first subtraction must leave volume 7");
             const P ok = op(a, cut, SS_SUBTRACT);  // Manifold handles it
             expect(o, ok && ss_last_engine() == SS_ENGINE_MANIFOLD && ss_mesh_volume(ok.get()) == 6,
                    "Manifold must give volume 6");
             return o;
         }, false},
        {"fallback: time limit (50 ms)", [] { return stop_case(true); }, false},
        {"fallback: cancel from another thread", [] { return stop_case(false); }, false},
        // memory guard (owner, 2026-10-19): Manifold 0.7 KB, CGAL 4 KB per input triangle; a quarter of the free
        // memory; 500,000 / 80,000 triangles
        {"memory: too little free memory", [] {  // 7,936 triangles = 5.3 MB > 8 MB / 4
             return memory_case(sph(0, 0, 0, 1, 64, 32), sph(0.4, 0.3, 0.2, 1, 64, 32), 8LL << 20, ForceFail(),
                                "This operation needs about 5 MB of memory, but only 2 MB can be used safely");
         }, false},
        {"memory: CGAL fallback skipped (free memory)", [] {  // Manifold 5.3 MB fits 64 MB / 4, CGAL 30 MB does not
             ForceFail f;
             f.manifold = ForceFail::Throw;
             return memory_case(sph(0, 0, 0, 1, 64, 32), sph(0.4, 0.3, 0.2, 1, 64, 32), 64LL << 20, f,
                                "Manifold could not do this operation, and the exact fallback engine (CGAL) would need "
                                "about 30 MB");
         }, false},
        {"memory: CGAL fallback skipped (80,000 triangles)", [] {  // 2 x 65,024 triangles, free memory unknown
             ForceFail f;
             f.manifold = ForceFail::Throw;
             return memory_case(sph(0, 0, 0, 1, 256, 128), sph(0.4, 0.3, 0.2, 0.8, 256, 128), 0, f,
                                "Manifold could not do this operation, and the exact fallback engine (CGAL) would need "
                                "too much memory: 130048 triangles (limit 80000)");
         }, false},
        {"memory: out of memory gives the same message", [] {
             ForceFail f;
             f.oom = true;
             return memory_case(box(0, 0, 0, 2, 2, 2), box(1, 1, 1, 2, 2, 2), 0, f, "Not enough memory for this operation.");
         }, false},
        {"fallback: cancelled before start", [] {
             Outcome o = checks();
             const P a = box(0, 0, 0, 2, 2, 2), b = box(1, 1, 1, 2, 2, 2);
             ss_cancel *c = ss_cancel_new();
             ss_cancel_request(c);
             ss_mesh *r = ss_boolean_ex(a.get(), b.get(), SS_UNION, 0, c, 0);
             expect(o, !r && ss_last_error_code() == SS_ERR_CANCELLED, "expected SS_ERR_CANCELLED");
             ss_mesh_free(r);
             ss_cancel_free(c);
             return o;
         }, false},
    };
    return all;
}

} // namespace suite
} // namespace ss

using namespace ss::suite;
namespace {
const std::vector<Case> &cases() { return test_cases(); }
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
