// Host-side runner for the milestone 4 engine benchmark (the same cases the phone's Benchmark screen runs).
// Every case runs on CGAL, then on Manifold, each in its own child process: a case that times out is killed, so it
// cannot slow down the cases after it, and each heap measurement starts from a fresh process. Prints a Markdown table.
// Build and run: bash scripts/host_tests.sh --bench [timeout_seconds=120] [case_index...]
#include "sscore.h"

#include <windows.h>

#include <algorithm>
#include <cmath>
#include <cstdio>
#include <cstdlib>
#include <string>
#include <vector>

namespace {

// UCRT's malloc lives on the process heap; HeapSummary reports the bytes allocated there.
long long process_heap_bytes() {
    HEAP_SUMMARY s{};
    s.cb = sizeof s;
    return HeapSummary(GetProcessHeap(), 0, &s) ? static_cast<long long>(s.cbAllocated) : -1;
}

// child: run one case on one engine, print "R f0 .. f9|error"
int run_one(int i, int engine) {
    sscore_bench_set_heap_probe(process_heap_bytes);
    double f[SS_BENCH_FIELDS];
    char err[512];
    sscore_bench_run(i, engine, f, err, sizeof err);
    std::printf("R");
    for (double x : f) std::printf(" %.17g", x);
    std::printf("|%s\n", err);
    std::fflush(stdout);
    return 0;
}

struct Run {
    enum { Done, Timeout, Crash } state = Crash;
    double f[SS_BENCH_FIELDS] = {};
    std::string err;
};

// parent: start "<self> --one i engine", wait up to timeout_s, kill it if it is still running
Run run_child(const std::string &self, int i, int engine, double timeout_s) {
    Run r;
    SECURITY_ATTRIBUTES sa{sizeof sa, nullptr, TRUE};
    HANDLE rd = nullptr, wr = nullptr;
    if (!CreatePipe(&rd, &wr, &sa, 1 << 16)) return r;
    SetHandleInformation(rd, HANDLE_FLAG_INHERIT, 0);
    STARTUPINFOA si{};
    si.cb = sizeof si;
    si.dwFlags = STARTF_USESTDHANDLES;
    si.hStdOutput = wr;
    si.hStdError = wr;
    si.hStdInput = GetStdHandle(STD_INPUT_HANDLE);
    PROCESS_INFORMATION pi{};
    std::string cmd = "\"" + self + "\" --one " + std::to_string(i) + " " + std::to_string(engine);
    if (!CreateProcessA(nullptr, &cmd[0], nullptr, nullptr, TRUE, 0, nullptr, nullptr, &si, &pi)) {
        CloseHandle(rd);
        CloseHandle(wr);
        r.err = "cannot start child";
        return r;
    }
    CloseHandle(wr);
    std::string out;  // read while waiting, so a full pipe cannot block the child
    const ULONGLONG deadline = GetTickCount64() + static_cast<ULONGLONG>(timeout_s * 1000);
    for (;;) {
        DWORD avail = 0;
        while (PeekNamedPipe(rd, nullptr, 0, nullptr, &avail, nullptr) && avail > 0) {
            char buf[4096];
            DWORD n = 0;
            if (!ReadFile(rd, buf, std::min<DWORD>(avail, sizeof buf), &n, nullptr) || n == 0) break;
            out.append(buf, n);
        }
        if (WaitForSingleObject(pi.hProcess, 20) == WAIT_OBJECT_0) break;
        if (GetTickCount64() > deadline) {
            TerminateProcess(pi.hProcess, 99);
            WaitForSingleObject(pi.hProcess, INFINITE);
            r.state = Run::Timeout;
            break;
        }
    }
    char buf[4096];
    DWORD n = 0;
    while (ReadFile(rd, buf, sizeof buf, &n, nullptr) && n > 0) out.append(buf, n);
    CloseHandle(rd);
    CloseHandle(pi.hProcess);
    CloseHandle(pi.hThread);
    if (r.state == Run::Timeout) return r;
    size_t at = out.rfind("\nR ");  // the result line
    if (at != std::string::npos) ++at;
    else if (out.compare(0, 2, "R ") == 0) at = 0;
    if (at == std::string::npos) {
        r.err = "child crashed";
        return r;
    }
    const char *p = out.c_str() + at + 1;
    for (double &x : r.f) x = std::strtod(p, const_cast<char **>(&p));
    const size_t bar = out.find('|', at), eol = out.find_first_of("\r\n", bar);
    if (bar != std::string::npos) r.err = out.substr(bar + 1, eol == std::string::npos ? std::string::npos : eol - bar - 1);
    r.state = Run::Done;
    return r;
}

std::string num(double v, const char *fmt) {
    if (std::isnan(v)) return "-";
    char b[64];
    std::snprintf(b, sizeof b, fmt, v);
    return b;
}

void row(int i, const char *engine, const Run &r, double timeout_s, const std::string &dv) {
    const double *f = r.f;
    std::string result;
    if (r.state == Run::Timeout) result = "TIMEOUT >" + num(timeout_s, "%.0f") + " s";
    else if (r.state == Run::Crash) result = "CRASH: " + r.err;
    else result = (f[0] ? "OK" : "FAIL") + std::string(r.err.empty() ? "" : ": " + r.err);
    const bool done = r.state == Run::Done;
    auto cell = [&](double v, const char *fmt) { return done ? num(v, fmt) : std::string("-"); };
    std::string name;  // a '|' in a case name would split the Markdown cell
    for (const char *c = sscore_bench_name(i); *c; ++c) name += *c == '|' ? std::string("\\|") : std::string(1, *c);
    std::printf("| %d | %s | %s | %s | %s | %s | %s | %s | %s | %s | %s | %s | %s |\n", i, name.c_str(), engine,
                result.c_str(), done ? (f[1] ? "yes" : "no") : "-", cell(f[8], "%.0f").c_str(), cell(f[6], "%.1f").c_str(),
                cell(f[9], "%.1f").c_str(), cell(f[5], "%.1f").c_str(),
                done && f[7] >= 0 ? num(f[7] / 1048576.0, "%.2f").c_str() : "-",
                done && f[2] >= 0 ? num(f[2], "%.0f").c_str() : "-", cell(f[3], "%.10g").c_str(), dv.c_str());
    std::fflush(stdout);
}

} // namespace

int main(int argc, char **argv) {
    if (argc == 4 && std::string(argv[1]) == "--one") return run_one(std::atoi(argv[2]), std::atoi(argv[3]));

    const double timeout_s = argc > 1 ? std::atof(argv[1]) : 120.0;
    std::vector<int> only;
    for (int i = 2; i < argc; ++i) only.push_back(std::atoi(argv[i]));
    char self[MAX_PATH];
    GetModuleFileNameA(nullptr, self, MAX_PATH);

    char info[256];
    sscore_build_info(info, sizeof info);
    std::printf("%s | host benchmark, one process per case and engine, timeout %.0f s\n\n", info, timeout_s);
    std::printf("| # | case | engine | result | closed | booleans | engine ms | check ms | total ms | peak heap MB | "
                "triangles | volume | volume diff vs CGAL |\n|---|---|---|---|---|---|---|---|---|---|---|---|---|\n");
    std::fflush(stdout);
    for (int i = 0; i < sscore_bench_count(); ++i) {
        if (!only.empty() && std::find(only.begin(), only.end(), i) == only.end()) continue;
        const Run c = run_child(self, i, SS_ENGINE_CGAL, timeout_s);
        row(i, "CGAL", c, timeout_s, "");
        const Run m = run_child(self, i, SS_ENGINE_MANIFOLD, timeout_s);
        std::string dv = "-";
        if (c.state == Run::Done && m.state == Run::Done && !std::isnan(c.f[3]) && !std::isnan(m.f[3])) {
            const double d = m.f[3] - c.f[3];
            dv = num(d, "%+.3g") + " (" + num(std::fabs(c.f[3]) > 0 ? d / c.f[3] : 0.0, "%+.2e") + ")";
        }
        row(i, "Manifold", m, timeout_s, dv);
    }
    return 0;
}
