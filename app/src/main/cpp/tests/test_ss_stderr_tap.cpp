// Host test for ss_stderr_tap.h (owner 2026-12-11 14:16 UTC): Genie writes the reason for GenieDialog_create -1 only to
// stderr (std::cerr / QNN_ERROR = fprintf(stderr)), and Android drops stderr. The tap must catch both, line by line, and
// give stderr back when stopped. Build: g++ -std=c++17 -pthread -I.. test_ss_stderr_tap.cpp && ./a.out
#include "ss_stderr_tap.h"
#include <cassert>
#include <cstdio>
#include <iostream>
#include <mutex>
#include <string>
#include <vector>
static int fails = 0;
#define CHECK(c) do { if (!(c)) { std::printf("FAIL line %d: %s\n", __LINE__, #c); ++fails; } } while (0)
int main() {
    std::mutex m; std::vector<std::string> got;
    {
        SsStderrTap tap([&](const std::string& l) { std::lock_guard<std::mutex> g(m); got.push_back(l); });
        CHECK(tap.active());
        std::fprintf(stderr, "[ERROR] \"swa_key_0_h0_in\" Non-identical quantization parameters found\n");
        std::cerr << "Error validating model. Please check your I/O." << std::endl;
        std::fprintf(stderr, "no newline at the end");
        tap.stop();                                      // flushes and joins: every line is in `got` after stop()
        tap.stop();                                      // second stop is harmless
    }
    CHECK(got.size() == 3);
    CHECK(got.size() > 0 && got[0].find("Non-identical quantization") != std::string::npos);
    CHECK(got.size() > 1 && got[1] == "Error validating model. Please check your I/O.");
    CHECK(got.size() > 2 && got[2] == "no newline at the end");
    std::fprintf(stderr, "stderr is back after the tap (this line is expected in the test output)\n");
    CHECK(got.size() == 3);                              // nothing captured once stopped
    std::printf(fails ? "ss_stderr_tap FAILED\n" : "ss_stderr_tap ok\n");
    return fails ? 1 : 0;
}
