// Host-side runner for the milestone 4 engine benchmark (the same cases the phone's Benchmark screen runs).
// Each case runs on CGAL, then on Manifold, each on its own thread with a timeout. Prints a Markdown table.
// Build and run: bash scripts/host_tests.sh --bench [timeout_seconds]
#include "sscore.h"

#include <windows.h>

#include <chrono>
#include <cmath>
#include <cstdio>
#include <cstdlib>
#include <future>
#include <memory>
#include <string>
#include <thread>
#include <vector>

namespace {

// UCRT's malloc lives on the process heap; HeapSummary reports the bytes allocated there.
long long process_heap_bytes() {
    HEAP_SUMMARY s{};
    s.cb = sizeof s;
    return HeapSummary(GetProcessHeap(), 0, &s) ? static_cast<long long>(s.cbAllocated) : -1;
}

struct Run {
    bool timed_out = false;
    double f[SS_BENCH_FIELDS] = {};
    std::string err;
};

Run run(int i, int engine, double timeout_s) {
    auto result = std::make_shared<std::promise<Run>>();
    auto fut = result->get_future();
    std::thread([i, engine, result] {
        Run r;
        char err[512];
        sscore_bench_run(i, engine, r.f, err, sizeof err);
        r.err = err;
        result->set_value(r);
    }).detach();  // a timed-out case keeps running; the process exits with _Exit at the end
    if (fut.wait_for(std::chrono::duration<double>(timeout_s)) == std::future_status::ready) return fut.get();
    Run r;
    r.timed_out = true;
    return r;
}

std::string num(double v, const char *fmt) {
    if (std::isnan(v)) return "-";
    char b[64];
    std::snprintf(b, sizeof b, fmt, v);
    return b;
}

void row(int i, const char *engine, const Run &r, double timeout_s, const std::string &dv, bool busy) {
    const double *f = r.f;
    std::string result;
    if (r.timed_out) result = "TIMEOUT >" + num(timeout_s, "%.0f") + " s";
    else result = (f[0] ? "OK" : "FAIL") + std::string(r.err.empty() ? "" : ": " + r.err);
    if (busy) result += " (*)";
    const bool done = !r.timed_out;
    std::printf("| %d | %s | %s | %s | %s | %s | %s | %s | %s | %s | %s | %s |\n", i, done ? sscore_bench_name(i) : sscore_bench_name(i),
                engine, result.c_str(), done ? (f[1] ? "yes" : "no") : "-", done ? num(f[8], "%.0f").c_str() : "-",
                done ? num(f[6], "%.1f").c_str() : "-", done ? num(f[5], "%.1f").c_str() : "-",
                done && f[7] >= 0 ? num(f[7] / 1048576.0, "%.2f").c_str() : "-",
                done && f[2] >= 0 ? num(f[2], "%.0f").c_str() : "-", done ? num(f[3], "%.10g").c_str() : "-", dv.c_str());
    std::fflush(stdout);
}

} // namespace

int main(int argc, char **argv) {
    const double timeout_s = argc > 1 ? std::atof(argv[1]) : 120.0;
    sscore_bench_set_heap_probe(process_heap_bytes);
    char info[256];
    sscore_build_info(info, sizeof info);
    std::printf("%s | host benchmark, timeout %.0f s per case and engine\n\n", info, timeout_s);
    std::printf("| # | case | engine | result | closed | booleans | engine ms | total ms | peak heap MB | triangles | volume | "
                "volume diff vs CGAL |\n|---|---|---|---|---|---|---|---|---|---|---|---|\n");
    std::fflush(stdout);
    int timeouts = 0;
    for (int i = 0; i < sscore_bench_count(); ++i) {
        const bool busy_c = timeouts > 0;
        const Run c = run(i, SS_ENGINE_CGAL, timeout_s);
        timeouts += c.timed_out;
        row(i, "CGAL", c, timeout_s, "", busy_c);
        const bool busy_m = timeouts > 0;
        const Run m = run(i, SS_ENGINE_MANIFOLD, timeout_s);
        timeouts += m.timed_out;
        std::string dv = "-";
        if (!c.timed_out && !m.timed_out && !std::isnan(c.f[3]) && !std::isnan(m.f[3])) {
            const double d = m.f[3] - c.f[3];
            dv = num(d, "%+.3g") + " (" + num(std::fabs(c.f[3]) > 0 ? d / c.f[3] : 0.0, "%+.2e") + ")";
        }
        row(i, "Manifold", m, timeout_s, dv, busy_m);
    }
    std::printf("\nexpected volumes and pass rules: sscore/src/tests.cpp and bench.cpp. (*) = a timed-out case was still "
                "running in the background, so this time and memory are not clean.\n");
    std::fflush(stdout);
    std::_Exit(0);
}
