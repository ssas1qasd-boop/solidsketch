// Step 8.5 gate: STEP export (AP214, mm) of test bodies, read back with STEPControl_Reader. Prints a Markdown table.
// Build and run: bash scripts/host_tests_step.sh     Log: logs/host_step.log
#include "ss_step.h"
#include "sscore.h"

#include <algorithm>
#include <chrono>
#include <cmath>
#include <cstdio>
#include <cstring>
#include <functional>
#include <memory>
#include <string>
#include <vector>
#include <thread>
#ifdef SS_HAVE_ZLIB
#include <zlib.h>
#endif

using M = std::unique_ptr<ss_mesh, decltype(&ss_mesh_free)>;
static M own(ss_mesh *m) { return M(m, ss_mesh_free); }
static const double kPi = 3.14159265358979323846;

static std::vector<double> json_numbers(const std::string &s, size_t at) {
    std::vector<double> out;
    const char *c = s.c_str() + at + 1;
    while (*c && *c != ']') { char *end = nullptr; const double x = std::strtod(c, &end); if (end == c) { ++c; continue; } out.push_back(x); c = end; }
    return out;
}

// every body of a .ss file (gzipped JSON; each body's shape { vp, tv })
static std::vector<M> load_ss(const char *path) {
    std::vector<M> out;
#ifdef SS_HAVE_ZLIB
    std::FILE *f = std::fopen(path, "rb");
    if (!f) return out;
    std::string raw; char buf[65536];
    for (size_t n; (n = std::fread(buf, 1, sizeof buf, f)) > 0;) raw.append(buf, n);
    std::fclose(f);
    std::string json; z_stream z{}; inflateInit2(&z, 16 + MAX_WBITS);
    z.next_in = reinterpret_cast<Bytef *>(raw.data()); z.avail_in = static_cast<uInt>(raw.size());
    for (int rc = Z_OK; rc == Z_OK;) { z.next_out = reinterpret_cast<Bytef *>(buf); z.avail_out = sizeof buf; rc = inflate(&z, Z_NO_FLUSH); json.append(buf, sizeof buf - z.avail_out); }
    inflateEnd(&z);
    for (size_t p = json.find("\"vp\":["); p != std::string::npos; p = json.find("\"vp\":[", p + 1)) {
        const std::vector<double> vp = json_numbers(json, p + 5);
        const size_t q = json.find("\"tv\":[", p);
        if (q == std::string::npos) break;
        const std::vector<double> tvd = json_numbers(json, q + 5);
        std::vector<int> tv(tvd.begin(), tvd.end());
        out.push_back(own(ss_mesh_decode(vp.data(), static_cast<int>(vp.size() / 3), tv.data(), static_cast<int>(tv.size() / 3))));
    }
#else
    (void)path;
#endif
    return out;
}

static std::vector<double> chain_pts(const ss_mesh *m, int i, int info[3]) {
    double len = 0;
    const int n = ss_mesh_chain(m, i, info, &len, nullptr, 0);
    std::vector<double> pts(3 * static_cast<size_t>(std::max(n, 0)));
    if (n > 0) ss_mesh_chain(m, i, info, &len, pts.data(), n);
    return pts;
}
// the chains whose points all lie at height z (the top edges of a box)
static std::vector<int> chains_at_z(const ss_mesh *m, double z) {
    std::vector<int> out;
    for (int i = 0; i < ss_mesh_chain_count(m); ++i) {
        int info[3];
        const std::vector<double> p = chain_pts(m, i, info);
        bool ok = !p.empty();
        for (size_t k = 0; k < p.size() / 3 && ok; ++k) ok = std::fabs(p[3 * k + 2] - z) < 1e-6;
        if (ok) out.push_back(i);
    }
    return out;
}

struct Case {
    const char *name;
    std::function<std::vector<M>()> make;
    double true_volume;  // the intended solid's volume (NaN: none known); exact surfaces must match it within 0.1 %
    double bbox[6];      // expected bounding box (NaN: not checked)
};

int main(int argc, char **argv) {
    const double N = std::nan("");
    std::vector<Case> cases;
    cases.push_back({"box 20x30x10", [] { std::vector<M> v; v.push_back(own(ss_box(0, 0, 0, 20, 30, 10))); return v; }, 6000, {0, 0, 0, 20, 30, 10}});
    cases.push_back({"cylinder r10 h20 (64-gon mesh)", [] { std::vector<M> v; v.push_back(own(ss_cylinder(0, 0, 0, 10, 20, 64))); return v; },
                     kPi * 100 * 20, {-10, -10, 0, 10, 10, 20}});
    cases.push_back({"plate 60x40x5 with 4 holes r3", [] {
        M p = own(ss_box(0, 0, 0, 60, 40, 5));
        for (double x : {10.0, 50.0}) for (double y : {10.0, 30.0}) { M h = own(ss_cylinder(x, y, -1, 3, 7, 64)); p = own(ss_boolean(p.get(), h.get(), SS_SUBTRACT)); }
        std::vector<M> v; v.push_back(std::move(p)); return v; }, 60 * 40 * 5 - 4 * kPi * 9 * 5, {0, 0, 0, 60, 40, 5}});
    cases.push_back({"box 20x20x10, top 4 edges filleted R3 (mesh fillet, 8.2)", [] {
        M b = own(ss_box(0, 0, 0, 20, 20, 10));
        const std::vector<int> ch = chains_at_z(b.get(), 10);
        int warn = 0; char err[256] = "";
        std::vector<M> v; v.push_back(own(ss_mesh_fillet_edges(b.get(), ch.data(), static_cast<int>(ch.size()), 0, 3, 0, 0, 0, 0, &warn, err, sizeof err)));
        return v; }, N, {0, 0, 0, 20, 20, 10}});
    cases.push_back({"box 20x30x10 shelled 1 mm, top open (8.4)", [] {
        M b = own(ss_box(0, 0, 0, 20, 30, 10));
        const double n[3] = {0, 0, 1}, p[3] = {10, 15, 10}; char err[200];
        std::vector<M> v; v.push_back(own(ss_mesh_shell(b.get(), 1, n, p, err, 200))); return v; }, 6000 - 18 * 28 * 9, {0, 0, 0, 20, 30, 10}});
    cases.push_back({"bolt + nut M12 (tests/models/bolt-m12.ss, 2 bodies)", [] { return load_ss("tests/models/bolt-m12.ss"); }, N, {N, N, N, N, N, N}});
    cases.push_back({"crankshaft (tests/models/crankshaft.ss)", [] { return load_ss("tests/models/crankshaft.ss"); }, N, {N, N, N, N, N, N}});
    const bool only_crank = argc > 1 && std::strcmp(argv[1], "crank") == 0;

    std::printf("| Body | Solids written / read | Faces true (of them filling) / faceted (triangles) | Volume mesh → STEP (Δ vs written) | Δ vs true solid | Bounding box | File | ms | Result |\n");
    std::printf("|---|---|---|---|---|---|---|---|---|\n");
    int failed = 0;
    for (const Case &c : cases) {
        if (only_crank && std::strstr(c.name, "crankshaft") == nullptr) continue;
        const auto t0 = std::chrono::steady_clock::now();
        std::vector<M> bodies = c.make();
        std::string why;
        if (bodies.empty() || std::any_of(bodies.begin(), bodies.end(), [](const M &m) { return !m; })) why = "body not made";
        ss_step *s = ss_step_new();
        double vmesh = 0, vwritten = 0; int truef = 0, filled = 0, facf = 0, factri = 0, exact = 1, fallback = 0, tris = 0;
        for (const M &m : bodies) {
            if (!m) continue;
            ss_step_body b;
            tris += ss_mesh_triangle_count(m.get());
            if (!ss_step_add(s, m.get(), &b)) { why = std::string("add: ") + b.err; continue; }
            vmesh += b.volume_mesh; vwritten += b.volume; truef += b.true_faces; filled += b.filled_faces; facf += b.faceted_faces; factri += b.faceted_tris;
            exact &= b.exact; fallback |= b.fallback;
        }
        const std::string path = std::string("build/host/step_") + std::to_string(&c - cases.data()) + ".step";
        char err[200] = "";
        if (why.empty() && !ss_step_write(s, path.c_str(), err, sizeof err)) why = std::string("write: ") + err;
        ss_step_free(s);
        const double ms = std::chrono::duration<double, std::milli>(std::chrono::steady_clock::now() - t0).count();
        int solids = 0; double vread = 0, bb[6] = {0, 0, 0, 0, 0, 0}; long bytes = 0; char head[16] = "";
        if (why.empty()) {
            std::FILE *f = std::fopen(path.c_str(), "rb");
            if (f) { const size_t got = std::fread(head, 1, 12, f); head[got] = 0; std::fseek(f, 0, SEEK_END); bytes = std::ftell(f); std::fclose(f); }
            if (std::strncmp(head, "ISO-10303-21", 12) != 0) why = "file does not start with ISO-10303-21";
            else if (!ss_step_read_info(path.c_str(), &solids, &vread, bb)) why = "read back failed";
            else if (solids != static_cast<int>(bodies.size())) why = "solid count " + std::to_string(solids);
            else if (std::fabs(vread - vwritten) > 1e-3 * std::fabs(vwritten)) why = "read-back volume off by over 0.1 %";
            else if (!std::isnan(c.true_volume) && exact && std::fabs(vread - c.true_volume) > 1e-3 * c.true_volume) why = "true solid volume off by over 0.1 %";
            else if (!std::isnan(c.true_volume) && !exact && std::fabs(vread - c.true_volume) > 5e-3 * c.true_volume) why = "volume off by over 0.5 % (faceted)";
            else for (int k = 0; k < 6; ++k)
                if (!std::isnan(c.bbox[k]) && std::fabs(bb[k] - c.bbox[k]) > 1e-3 * std::max(1.0, std::fabs(c.bbox[k])) + 1e-6) { why = "bounding box off"; break; }
        }
        const double dw = vwritten != 0 ? (vread - vwritten) / vwritten * 100 : 0;
        char dtrue[32] = "—";
        if (!std::isnan(c.true_volume)) std::snprintf(dtrue, sizeof dtrue, "%+.4f %%", (vread - c.true_volume) / c.true_volume * 100);
        std::printf("| %s | %zu / %d | %d (%d) / %d (%d) | %.3f → %.3f (%+.5f %%) | %s | %.2f %.2f %.2f – %.2f %.2f %.2f | %.1f KB | %.0f | %s%s |\n",
                    c.name, bodies.size(), solids, truef, filled, facf, factri, vmesh, vread, dw, dtrue, bb[0], bb[1], bb[2], bb[3], bb[4], bb[5],
                    bytes / 1024.0, ms, why.empty() ? (exact ? "OK · true surfaces" : fallback ? "OK · faceted (triangles)" : factri == 0 ? "OK · true + filling surfaces, no triangles" : "OK · partly faceted (triangles)") : "FAIL: ",
                    why.c_str());
        std::fprintf(stderr, "    %s: %d mesh triangles\n", c.name, tris);
        if (!why.empty()) ++failed;
    }
    // M8 gap 4: Cancel midway. The fillet-box body added once to time it, then again with a token cancelled at a third of that time.
    if (!only_crank) {
        using Clk = std::chrono::steady_clock;
        M b = own(ss_box(0, 0, 0, 20, 20, 10));
        const std::vector<int> ch = chains_at_z(b.get(), 10);
        int warn = 0; char e2[256] = "";
        M f = own(ss_mesh_fillet_edges(b.get(), ch.data(), static_cast<int>(ch.size()), 0, 3, 0, 0, 0, 0, &warn, e2, sizeof e2));
        std::string why;
        double msFull = 0, ms = 0; int delay = 0;
        if (!f) why = "body not made";
        else {
            ss_step *s1 = ss_step_new(); ss_step_body sb;
            auto t0 = Clk::now();
            const int ok1 = ss_step_add(s1, f.get(), &sb);
            msFull = std::chrono::duration<double, std::milli>(Clk::now() - t0).count();
            ss_step_free(s1);
            if (!ok1) why = std::string("uncancelled add failed: ") + sb.err;
            else if (msFull < 20) why = "too quick to cancel midway";
            else {
                ss_cancel *c = ss_cancel_new();
                ss_step *s2 = ss_step_new();
                ss_step_set_cancel(s2, c);
                delay = static_cast<int>(msFull / 3);
                std::thread th([c, delay] { std::this_thread::sleep_for(std::chrono::milliseconds(delay)); ss_cancel_request(c); });
                t0 = Clk::now();
                const int ok2 = ss_step_add(s2, f.get(), &sb);
                ms = std::chrono::duration<double, std::milli>(Clk::now() - t0).count();
                th.join();
                ss_step_free(s2);
                ss_cancel_free(c);
                if (ok2) why = "not stopped";
                else if (std::strcmp(sb.err, "Cancelled") != 0) why = std::string("reason: ") + sb.err;
                else if (ms > 0.8 * msFull) why = "stopped too late";
            }
        }
        std::printf("\n| Cancel midway (M8 gap 4) | full add %.0f ms | cancel at %d ms | stopped after %.0f ms | %s%s |\n", msFull, delay, ms,
                    why.empty() ? "OK" : "FAIL: ", why.c_str());
        if (!why.empty()) ++failed;
    }
    std::printf("\n%d failed\n", failed);
    return failed ? 1 : 0;
}
