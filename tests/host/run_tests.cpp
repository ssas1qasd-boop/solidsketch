// Host-side runner for the sscore geometry tests (the same cases the phone runs, through the same C API).
// Each case runs on its own thread with a timeout, so a hang shows up as TIMEOUT instead of blocking the run.
// Build and run: bash scripts/host_tests.sh [timeout_seconds] [case_index...]
#include "sscore.h"

#include <algorithm>
#include <chrono>
#include <cstdio>
#include <cstdlib>
#include <future>
#include <memory>
#include <string>
#include <thread>
#include <vector>

int main(int argc, char **argv) {
    const double timeout_s = argc > 1 ? std::atof(argv[1]) : 30.0;
    std::vector<int> only;
    for (int i = 2; i < argc; ++i) only.push_back(std::atoi(argv[i]));

    char info[256];
    sscore_build_info(info, sizeof info);
    std::printf("%s | host test runner, timeout %.0f s per case\n", info, timeout_s);
    std::fflush(stdout);

    int passed = 0, failed = 0, timed_out = 0;
    const int n = sscore_test_count();
    for (int i = 0; i < n; ++i) {
        if (!only.empty() && std::find(only.begin(), only.end(), i) == only.end()) continue;
        if (!*sscore_test_name(i)) continue;  // a gap between the Sky number ranges
        auto result = std::make_shared<std::promise<std::pair<int, std::string>>>();
        auto fut = result->get_future();
        std::thread([i, result] {
            char buf[512];
            const int ok = sscore_run_test(i, buf, sizeof buf);
            result->set_value({ok, buf});
        }).detach();  // a timed-out case keeps running; the process exits with _Exit at the end
        const auto t0 = std::chrono::steady_clock::now();
        if (fut.wait_for(std::chrono::duration<double>(timeout_s)) == std::future_status::ready) {
            auto r = fut.get();
            (r.first ? passed : failed)++;
            std::printf("%2d %s\n", i, r.second.c_str());
        } else {
            ++timed_out;
            const double s = std::chrono::duration<double>(std::chrono::steady_clock::now() - t0).count();
            std::printf("%2d TIMEOUT %s  still running after %.0f s\n", i, sscore_test_name(i), s);
        }
        std::fflush(stdout);
    }
    std::printf("%d passed, %d failed, %d timed out\n", passed, failed, timed_out);
    std::fflush(stdout);
    std::_Exit(failed + timed_out == 0 ? 0 : 1);
}
