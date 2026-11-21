// Step 8.5: STEP export. Each case writes a file with ss_step_write, checks the header (ISO-10303-21, AP242), reads it back
// with STEPControl_Reader (ss_step_read_info) and compares solid count, volume and bounding box. Prints a Markdown table.
// Build and run: bash scripts/host_tests_step.sh     Log: logs/host_step.log
#include "ss_brep.h"
#include "ss_step.h"
#include "sscore.h"

#include <algorithm>
#include <cmath>
#include <cstdio>
#include <cstring>
#include <functional>
#include <memory>
#include <string>
#include <vector>
#ifdef SS_HAVE_ZLIB
#include <zlib.h>
#endif

using M = std::unique_ptr<ss_mesh, decltype(&ss_mesh_free)>;
static M own(ss_mesh *m) { return M(m, ss_mesh_free); }
static M op(const M &a, const M &b, int o) { return own(ss_boolean(a.get(), b.get(), o)); }

static std::vector<double> json_numbers(const std::string &s, size_t at) {
    std::vector<double> out;
    const char *c = s.c_str() + at + 1;
    while (*c && *c != ']') {
        char *end = nullptr;
        const double x = std::strtod(c, &end);
        if (end == c) { ++c; continue; }
        out.push_back(x);
        c = end;
    }
    return out;
}

static M load_ss(const char *path) {  // first body of a .ss file (same reader as run_occt_tests.cpp)
#ifdef SS_HAVE_ZLIB
    std::FILE *f = std::fopen(path, "rb");
    if (!f) return own(nullptr);
    std::string raw;
    char buf[65536];
    for (size_t n; (n = std::fread(buf, 1, sizeof buf, f)) > 0;) raw.append(buf, n);
    std::fclose(f);
    std::string json;
    z_stream z{};
    inflateInit2(&z, 16 + MAX_WBITS);
    z.next_in = reinterpret_cast<Bytef *>(raw.data());
    z.avail_in = static_cast<uInt>(raw.size());
    int rc = Z_OK;
    while (rc == Z_OK) {
        z.next_out = reinterpret_cast<Bytef *>(buf);
        z.avail_out = sizeof buf;
        rc = inflate(&z, Z_NO_FLUSH);
        json.append(buf, sizeof buf - z.avail_out);
    }
    inflateEnd(&z);
    const size_t p = json.find("\"vp\":[");
    if (p == std::string::npos) return own(nullptr);
    const std::vector<double> vp = json_numbers(json, p + 5);
    const size_t q = json.find("\"tv\":[", p);
    if (q == std::string::npos) return own(nullptr);
    const std::vector<double> tvd = json_numbers(json, q + 5);
    std::vector<int> tv(tvd.begin(), tvd.end());
    return own(ss_mesh_decode(vp.data(), static_cast<int>(vp.size() / 3), tv.data(), static_cast<int>(tv.size() / 3)));
#else
    (void)path;
    return own(nullptr);
#endif
}

static std::string head_of(const char *path, size_t n) {
    std::FILE *f = std::fopen(path, "rb");
    if (!f) return "";
    std::string s(n, '\0');
    s.resize(std::fread(&s[0], 1, n, f));
    std::fclose(f);
    return s;
}

static void bounds(const ss_mesh *m, double b[6]) {  // from the welded points
    double *vp = nullptr;
    int *tv = nullptr, nv = 0, nt = 0;
    for (int k = 0; k < 3; ++k) { b[k] = 1e300; b[k + 3] = -1e300; }
    if (ss_mesh_encode(m, &vp, &nv, &tv, &nt))
        for (int i = 0; i < nv; ++i)
            for (int k = 0; k < 3; ++k) { b[k] = std::min(b[k], vp[3 * i + k]); b[k + 3] = std::max(b[k + 3], vp[3 * i + k]); }
    ss_free(vp);
    ss_free(tv);
}

struct Case {
    std::string name;
    std::function<std::vector<M>()> make;
    double volTol;  // read-back volume against the bodies' mesh volume (true cylinders sit a little above their n-gons)
    int wantFaceted;  // -1: any
};

int main() {
    char info[256];
    sscore_build_info(info, sizeof info);
    std::printf("%s | STEP export (step 8.5)\n\n", info);
    std::vector<Case> cases;
    auto one = [](ss_mesh *m) { std::vector<M> v; v.push_back(own(m)); return v; };
    cases.push_back({"box 20x30x10", [&] { return one(ss_box(0, 0, 0, 20, 30, 10)); }, 1e-9, 0});
    cases.push_back({"cylinder r5 h10 n64", [&] { return one(ss_cylinder(0, 0, 0, 5, 10, 64)); }, 2.5e-3, 0});
    cases.push_back({"plate 80x80x6, 6 holes r3 n32", [&] {
        M p = own(ss_box(0, 0, 0, 80, 80, 6));
        for (int i = 0; i < 6; ++i) {
            const double a = i * M_PI / 3;
            M h = own(ss_cylinder(40 + 25 * std::cos(a), 40 + 25 * std::sin(a), -1, 3, 8, 32));
            p = op(p, h, SS_SUBTRACT);
        }
        std::vector<M> v;
        v.push_back(std::move(p));
        return v;
    }, 4e-3, 0});
    cases.push_back({"box 20x30x10, 4 vertical edges filleted R2 (8.2a)", [&] {
        M b = own(ss_box(0, 0, 0, 20, 30, 10));
        std::vector<int> ids;
        const int nc = ss_mesh_chain_count(b.get());
        for (int i = 0; i < nc; ++i) {
            int inf[3];
            double length = 0, pts[6 * 64];
            const int np = ss_mesh_chain(b.get(), i, inf, &length, pts, 64);
            if (np >= 2 && std::fabs(pts[2] - pts[3 * (np - 1) + 2]) > 9.9) ids.push_back(i);  // runs along z
        }
        int warn = 0;
        char err[200] = "";
        std::vector<M> v;
        v.push_back(own(ss_mesh_fillet_edges(b.get(), ids.data(), static_cast<int>(ids.size()), 0, 2, 0, 0, 0, 0, &warn, err, sizeof err)));
        return v;
    }, 4e-3, -1});
    cases.push_back({"box 20x30x10 shelled, top open, wall 1 (8.4)", [&] {
        M b = own(ss_box(0, 0, 0, 20, 30, 10));
        const double n[3] = {0, 0, 1}, p[3] = {10, 15, 10};
        char err[200] = "";
        std::vector<M> v;
        v.push_back(own(ss_mesh_shell(b.get(), 1, n, p, err, sizeof err)));
        return v;
    }, 1e-6, -1});
    cases.push_back({"two bodies: box + cylinder apart", [&] {
        std::vector<M> v;
        v.push_back(own(ss_box(0, 0, 0, 10, 10, 10)));
        v.push_back(own(ss_cylinder(30, 0, 0, 4, 12, 48)));
        return v;
    }, 3e-3, 0});
    cases.push_back({"lattice body (box 4x4x4, a corner pulled) - may be faceted", [&] {
        M b = own(ss_box(0, 0, 0, 10, 10, 10));
        int capped = 0;
        M r = own(ss_mesh_refine_to(b.get(), 1.0, 150000, &capped));
        const int n[3] = {2, 2, 2};
        const double frame[12] = {0, 0, 0, 10, 0, 0, 0, 10, 0, 0, 0, 10};
        double rest[24], moved[24];
        for (int k = 0; k < 2; ++k) for (int j = 0; j < 2; ++j) for (int i = 0; i < 2; ++i) {
            const int q = i + 2 * (j + 2 * k);
            rest[3 * q] = moved[3 * q] = 10.0 * i;
            rest[3 * q + 1] = moved[3 * q + 1] = 10.0 * j;
            rest[3 * q + 2] = moved[3 * q + 2] = 10.0 * k;
        }
        moved[3 * 7 + 2] += 5;  // the (1,1,1) corner up 5
        char err[200] = "";
        std::vector<M> v;
        v.push_back(own(ss_mesh_lattice(r.get(), SS_LATTICE_BOX, n, frame, rest, moved, err, sizeof err)));
        return v;
    }, 1e-6, -1});
    cases.push_back({"crankshaft.ss (web v27, 1 body)", [&] { std::vector<M> v; v.push_back(load_ss("tests/models/crankshaft.ss")); return v; }, 4e-3, -1});
    cases.push_back({"bolt-m12.ss (thread, 1st body)", [&] { std::vector<M> v; v.push_back(load_ss("tests/models/bolt-m12.ss")); return v; }, 4e-3, -1});

    int pass = 0, fail = 0, i = 0;
    std::printf("| # | case | bodies | exact / faceted | solids read | V mesh | V STEP | dV | bbox off (mm) | unit | header | ms | result |\n"
                "|---|---|---|---|---|---|---|---|---|---|---|---|---|\n");
    for (auto &c : cases) {
        ++i;
        std::vector<M> ms = c.make();
        std::vector<const ss_mesh *> ptr;
        double vMesh = 0, bb[6] = {1e300, 1e300, 1e300, -1e300, -1e300, -1e300};
        bool made = !ms.empty();
        for (auto &m : ms) {
            if (!m) { made = false; continue; }
            ptr.push_back(m.get());
            vMesh += ss_mesh_volume(m.get());
            double b[6];
            bounds(m.get(), b);
            for (int k = 0; k < 3; ++k) { bb[k] = std::min(bb[k], b[k]); bb[k + 3] = std::max(bb[k + 3], b[k + 3]); }
        }
        if (!made) { std::printf("| %d | %s | - | - | - | - | - | - | - | - | - | - | FAIL (body not made) |\n", i, c.name.c_str()); ++fail; continue; }
        const std::string path = "build/host/step_case_" + std::to_string(i) + ".step";
        ss_step_report rep{};
        char err[256] = "";
        const int rc = ss_step_write(ptr.data(), nullptr, static_cast<int>(ptr.size()), path.c_str(), 0, nullptr, &rep, err, sizeof err);
        int solids = 0;
        double vol = 0, rb[6] = {0}, off = 0;
        char unit[32] = "", rerr[200] = "";
        const int rr = rc == 0 ? ss_step_read_info(path.c_str(), &solids, &vol, rb, unit, sizeof unit, rerr, sizeof rerr) : -1;
        for (int k = 0; k < 6; ++k) off = std::max(off, std::fabs(rb[k] - bb[k]));
        const std::string head = head_of(path.c_str(), 4096);
        const bool headerOk = head.rfind("ISO-10303-21;", 0) == 0 && head.find("AP242") != std::string::npos;
        const double dV = vMesh > 0 ? std::fabs(vol - vMesh) / vMesh : 1;
        const bool ok = rc == 0 && rr == 0 && solids == static_cast<int>(ptr.size()) && dV <= c.volTol && off < 0.05 &&
                        std::string(unit) == "MM" && headerOk && (c.wantFaceted < 0 || rep.faceted == c.wantFaceted);
        std::printf("| %d | %s | %d | %d / %d | %d | %.3f | %.3f | %.2e | %.4f | %s | %s | %.0f | %s%s%s |\n", i, c.name.c_str(), rep.bodies,
                    rep.exact, rep.faceted, solids, vMesh, vol, dV, off, unit, headerOk ? "ISO-10303-21, AP242" : "BAD", rep.ms,
                    ok ? "PASS" : "FAIL", rc ? " · " : "", rc ? err : (rr ? rerr : ""));
        ok ? ++pass : ++fail;
    }
    // refusals: nothing to export; cancelled before the first body leaves no file
    {
        ++i;
        char err[256] = "";
        const int rc = ss_step_write(nullptr, nullptr, 0, "build/host/step_empty.step", 0, nullptr, nullptr, err, sizeof err);
        const bool ok = rc != 0 && std::string(err) == "Nothing to export yet" && !std::fopen("build/host/step_empty.step", "rb");
        std::printf("| %d | no bodies: refused | 0 | - | - | - | - | - | - | - | - | - | %s · %s |\n", i, ok ? "PASS" : "FAIL", err);
        ok ? ++pass : ++fail;
    }
    {
        ++i;
        M b = own(ss_box(0, 0, 0, 1, 1, 1));
        const ss_mesh *p = b.get();
        ss_cancel *cc = ss_cancel_new();
        ss_cancel_request(cc);
        std::remove("build/host/step_cancel.step");
        char err[256] = "";
        const int rc = ss_step_write(&p, nullptr, 1, "build/host/step_cancel.step", 0, cc, nullptr, err, sizeof err);
        ss_cancel_free(cc);
        std::FILE *f = std::fopen("build/host/step_cancel.step", "rb");
        const bool ok = rc != 0 && !f;
        if (f) std::fclose(f);
        std::printf("| %d | cancelled: no file left | 1 | - | - | - | - | - | - | - | - | - | %s · %s |\n", i, ok ? "PASS" : "FAIL", err);
        ok ? ++pass : ++fail;
    }
    {   // product names: each body's name is in the file
        ++i;
        M a = own(ss_box(0, 0, 0, 1, 1, 1)), b = own(ss_box(3, 0, 0, 1, 1, 1));
        const ss_mesh *p[2] = {a.get(), b.get()};
        const char *names[2] = {"Extrusion 1", "Box 2"};
        char err[256] = "";
        const int rc = ss_step_write(p, names, 2, "build/host/step_names.step", 0, nullptr, nullptr, err, sizeof err);
        const std::string all = head_of("build/host/step_names.step", 1 << 20);
        const bool ok = rc == 0 && all.find("'Extrusion 1'") != std::string::npos && all.find("'Box 2'") != std::string::npos;
        std::printf("| %d | body names as product names | 2 | - | - | - | - | - | - | - | - | - | %s%s%s |\n", i, ok ? "PASS" : "FAIL", rc ? " · " : "", err);
        ok ? ++pass : ++fail;
    }
    std::printf("\nSTEP tests: %d passed, %d failed\n", pass, fail);
    return fail ? 1 : 0;
}
