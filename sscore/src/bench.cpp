// Milestone 4 engine benchmark: the self-test cases plus heavier ones, each run on CGAL or on Manifold through the
// same C API calls. Built only with SSCORE_BENCH (debug builds and the host runner), never in release.
// Time: total (whole case) and engine (inside the boolean kernels only, see geometry.hpp). Memory: peak native heap
// above the level at the start of the case.
#include "geometry.hpp"
#include "suite.hpp"

#include <atomic>
#include <chrono>
#include <cmath>
#include <cstdio>
#include <limits>
#include <thread>
#include <vector>

#ifdef __ANDROID__
#include <malloc.h>
#endif

namespace ss {
namespace suite {
namespace {

// Two cubes meeting along an edge (or at a corner) after subtracting octants of a 2-cube; volume 2.
Outcome octants_left(std::initializer_list<int> keep) {
    P body = box(0, 0, 0, 2, 2, 2);
    for (int k = 0; k < 8 && body; ++k) {
        if (std::find(keep.begin(), keep.end(), k) != keep.end()) continue;
        body = op(body, box(k & 1, (k >> 1) & 1, (k >> 2) & 1, 1, 1, 1), SS_SUBTRACT);
    }
    return measure(body, 2);
}

// Plate 110 x 70 x 5 with a 10 x 6 grid of through holes (r 2, 32 sides).
constexpr int kHolesX = 10, kHolesY = 6;
P hole(int i, int j) { return cyl(10 + 10 * i, 10 + 10 * j, -1, 2, 7, 32); }
double plate_volume() { return 110.0 * 70 * 5 - kHolesX * kHolesY * prism(2, 5, 32); }

const std::vector<Case> &heavy_cases() {
    static const std::vector<Case> all = {
        {"sphere - sphere 128x64", [] {
             return measure_any(op(sph(0, 0, 0, 1, 128, 64), sph(0.4, 0.3, 0.2, 0.8, 128, 64), SS_SUBTRACT));
         }},
        {"sphere - sphere 256x128", [] {
             return measure_any(op(sph(0, 0, 0, 1, 256, 128), sph(0.4, 0.3, 0.2, 0.8, 256, 128), SS_SUBTRACT));
         }},
        {"plate - 60 holes, one at a time", [] {
             P plate = box(0, 0, 0, 110, 70, 5);
             for (int i = 0; i < kHolesX && plate; ++i)
                 for (int j = 0; j < kHolesY && plate; ++j) plate = op(plate, hole(i, j), SS_SUBTRACT);
             return measure(plate, plate_volume(), 1e-9);
         }},
        {"plate - 60 holes as one tool", [] {
             P tool = hole(0, 0);
             for (int i = 0; i < kHolesX && tool; ++i)
                 for (int j = 0; j < kHolesY && tool; ++j)
                     if (i || j) tool = op(tool, hole(i, j), SS_UNION);
             return measure(op(box(0, 0, 0, 110, 70, 5), tool, SS_SUBTRACT), plate_volume(), 1e-9);
         }},
        {"10 chained booleans", [] {
             P b = box(0, 0, 0, 4, 4, 4);
             b = op(b, sph(2, 2, 4, 1.5, 48, 24), SS_UNION);
             b = op(b, cyl(2, 2, -1, 0.8, 7, 48), SS_SUBTRACT);
             b = op(b, box(-1, 1.5, 1, 6, 1, 1), SS_UNION);
             b = op(b, cyl(0.5, 0.5, -1, 0.4, 7, 32), SS_SUBTRACT);
             b = op(b, sph(4, 4, 0, 1.2, 48, 24), SS_SUBTRACT);
             b = op(b, box(-0.5, -0.5, 0.5, 5, 5, 4.5), SS_INTERSECT);
             b = op(b, cyl(3.5, 0.5, -1, 0.4, 7, 32), SS_SUBTRACT);
             b = op(b, box(1, -1, 2.5, 2, 6, 0.5), SS_SUBTRACT);
             b = op(b, sph(0, 4, 4, 1, 32, 16), SS_UNION);
             b = op(b, cyl(2, 2, 0, 2.2, 5, 64), SS_INTERSECT);
             return measure_any(b);
         }},
        {"coplanar: hole as tall as plate", [] {
             return measure(op(box(0, 0, 0, 10, 10, 2), cyl(5, 5, 0, 2, 2, 64), SS_SUBTRACT), 200 - prism(2, 2, 64), 1e-9);
         }},
        {"coplanar: 10 boxes in a row", [] {
             P row = box(0, 0, 0, 1, 1, 1);
             for (int i = 1; i < 10 && row; ++i) row = op(row, box(i, 0, 0, 1, 1, 1), SS_UNION);
             return measure(row, 10);
         }},
        {"coplanar: overlapping slabs", [] {
             return measure(op(box(0, 0, 0, 4, 4, 1), box(2, 2, 0, 4, 4, 1), SS_UNION), 28);
         }},
        {"subtract leaves edge-touching", [] { return octants_left({0, 3}); }},    // octants (0,0,0) and (1,1,0)
        {"subtract leaves corner-touching", [] { return octants_left({0, 7}); }},  // octants (0,0,0) and (1,1,1)
    };
    return all;
}

struct BenchCase {
    const Case *c;
    bool from_tests;
};

const std::vector<BenchCase> &bench_cases() {
    static const std::vector<BenchCase> all = [] {
        std::vector<BenchCase> v;
        for (const Case &c : test_cases())
            if (c.in_bench) v.push_back({&c, true});
        for (const Case &c : heavy_cases()) v.push_back({&c, false});
        return v;
    }();
    return all;
}

long long (*g_heap_probe)(void) = nullptr;

// bytes of native heap in use now, or -1 if this build cannot tell
long long heap_now() {
    if (g_heap_probe) return g_heap_probe();
#ifdef __ANDROID__
    return static_cast<long long>(mallinfo().uordblks);
#else
    return -1;
#endif
}

// Peak heap during a case: sampled every millisecond on its own thread (short spikes between samples are missed).
class HeapMeter {
public:
    HeapMeter() : base_(heap_now()) {
        if (base_ < 0) return;
        peak_ = base_;
        sampler_ = std::thread([this] {
            while (!stop_.load()) {
                sample();
                std::this_thread::sleep_for(std::chrono::milliseconds(1));
            }
        });
    }
    // peak bytes above the start, or -1 if there is no meter
    long long finish() {
        if (base_ < 0) return -1;
        stop_ = true;
        sampler_.join();
        sample();
        return peak_.load() - base_;
    }

private:
    void sample() {
        const long long now = heap_now();
        long long p = peak_.load();
        while (now > p && !peak_.compare_exchange_weak(p, now)) {}
    }
    long long base_;
    std::atomic<long long> peak_{0};
    std::atomic<bool> stop_{false};
    std::thread sampler_;
};

} // namespace
} // namespace suite
} // namespace ss

using namespace ss::suite;

extern "C" int sscore_bench_count(void) { return static_cast<int>(bench_cases().size()); }

extern "C" const char *sscore_bench_name(int index) {
    return index >= 0 && index < sscore_bench_count() ? bench_cases()[index].c->name : "";
}

extern "C" void sscore_bench_set_heap_probe(long long (*probe)(void)) { g_heap_probe = probe; }

extern "C" int sscore_bench_run(int index, int engine, double *out, char *err, int err_size) {
    const double nan = std::numeric_limits<double>::quiet_NaN();
    double f[SS_BENCH_FIELDS] = {0, 0, -1, nan, nan, 0, 0, -1, 0, 0};
    Outcome o;
    if (index < 0 || index >= sscore_bench_count()) o.error = "no such case";
    else if (engine != SS_ENGINE_CGAL && engine != SS_ENGINE_MANIFOLD) o.error = "no such engine";
    else {
        ss::suite::engine = engine;
        ss::g_kernel_ms = 0;
        ss::g_boolean_count = 0;
        check_ms = 0;
        HeapMeter heap;
        const auto t0 = std::chrono::steady_clock::now();
        try {
            o = bench_cases()[index].c->run();
        } catch (const std::exception &e) {
            o.error = e.what();
        } catch (...) {
            o.error = "unknown exception";
        }
        f[5] = std::chrono::duration<double, std::milli>(std::chrono::steady_clock::now() - t0).count();
        f[7] = static_cast<double>(heap.finish());
        f[6] = ss::g_kernel_ms;
        f[8] = ss::g_boolean_count;
        f[9] = check_ms;
        ss::suite::engine = SS_ENGINE_AUTO;
    }
    f[0] = passed(o) ? 1 : 0;
    f[1] = o.solid ? 1 : 0;
    f[2] = o.tris;
    f[3] = o.error.empty() ? o.v : nan;
    f[4] = o.check ? o.expected : nan;
    if (out)
        for (int i = 0; i < SS_BENCH_FIELDS; ++i) out[i] = f[i];
    if (err && err_size > 0) std::snprintf(err, static_cast<size_t>(err_size), "%s", o.error.c_str());
    return static_cast<int>(f[0]);
}
