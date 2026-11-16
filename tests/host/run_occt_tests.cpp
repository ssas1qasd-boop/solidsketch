// Step 8.1 gate: mesh -> B-rep -> mesh on the golden corpus (tests/models + generated bodies). Prints a Markdown table.
// Build and run: bash scripts/host_tests_occt.sh     Log: logs/host_occt.log
#include "ss_brep.h"
#include "sscore.h"

#include <chrono>
#include <cmath>
#include <cstdio>
#include <algorithm>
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

static M load_ss(const char *path) {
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

struct Case {
    std::string name;
    std::function<M()> make;
    double volTol;  // B-rep volume against the mesh (true cylinders are a little above their n-gons)
};

static M op(const M &a, const M &b, int o) { return own(ss_boolean(a.get(), b.get(), o)); }

// which faces of a body are flat, fit a cylinder, or are neither (the faces that stay faceted)
static void diagnose(const char *name, const ss_mesh *m) {
    const int F = ss_mesh_face_count(m), nt = ss_mesh_triangle_count(m);
    std::vector<int> tf(nt);
    ss_mesh_tri_faces(m, tf.data(), nt);
    std::vector<int> cnt(F, 0);
    for (int t : tf) ++cnt[t];
    int flat = 0, cylFit = 0, other = 0;
    long flatT = 0, cylT = 0, otherT = 0;
    std::vector<std::pair<int, int>> big;
    for (int f = 0; f < F; ++f) {
        double i8[8], c8[8];
        ss_mesh_face_info(m, f, i8);
        if (i8[7] > 0.5) { ++flat; flatT += cnt[f]; }
        else if (ss_mesh_face_cylinder(m, f, c8)) { ++cylFit; cylT += cnt[f]; }
        else { ++other; otherT += cnt[f]; big.push_back({cnt[f], f}); }
    }
    std::sort(big.rbegin(), big.rend());
    std::printf("diagnose %s: %d faces, %d tris: flat %d (%ld tris), cylinder-fit %d (%ld tris), neither %d (%ld tris)\n", name, F, nt, flat, flatT, cylFit, cylT, other, otherT);
    std::printf("  biggest 'neither' faces (tris, face):");
    for (size_t i = 0; i < big.size() && i < 12; ++i) std::printf(" %d@%d", big[i].first, big[i].second);
    std::printf("\n");
    // what the neither faces are: area / normal spread hints
    for (size_t i = 0; i < big.size() && i < 6; ++i) {
        double i8[8];
        ss_mesh_face_info(m, big[i].second, i8);
        std::printf("  face %d: tris %d area %.1f centre %.1f %.1f %.1f\n", big[i].second, big[i].first, i8[0], i8[1], i8[2], i8[3]);
    }
}


// ---- step 8.2: Fillet ----
struct Chain { std::vector<double> pts; };
static Chain line(double x0, double y0, double z0, double x1, double y1, double z1, int n = 11) {
    Chain c;
    for (int i = 0; i < n; ++i) {
        const double t = static_cast<double>(i) / (n - 1);
        c.pts.push_back(x0 + (x1 - x0) * t); c.pts.push_back(y0 + (y1 - y0) * t); c.pts.push_back(z0 + (z1 - z0) * t);
    }
    return c;
}
static Chain circle(double cx, double cy, double z, double r, int n = 64) {
    Chain c;
    for (int i = 0; i < n; ++i) {
        const double a = 2 * M_PI * i / n;
        c.pts.push_back(cx + r * std::cos(a)); c.pts.push_back(cy + r * std::sin(a)); c.pts.push_back(z);
    }
    return c;
}
struct FilletCase {
    std::string name;
    std::function<M()> make;
    std::vector<Chain> chains;
    double radius;
    double expected;   // exact volume after, or a negative number to expect a refusal
    double tol;        // relative to the volume
};
static int run_fillet_cases() {
    char info[256];
    sscore_build_info(info, sizeof info);
    std::printf("%s | OCCT fillet (step 8.2)\n\n", info);
    const double R = 2, L = 10;
    const double quarter = (1 - M_PI / 4) * R * R;
    auto rounded = [](double a, double b, double c, double r) {
        const double A = a - 2 * r, B = b - 2 * r, C = c - 2 * r;
        return A * B * C + 2 * r * (A * B + B * C + A * C) + M_PI * r * r * (A + B + C) + 4.0 / 3 * M_PI * r * r * r;
    };
    std::vector<FilletCase> cases;
    cases.push_back({"box 20x30x10, one vertical edge R2", [] { return own(ss_box(0, 0, 0, 20, 30, 10)); }, {line(0, 0, 0, 0, 0, 10)}, R, 6000 - quarter * L, 2e-4});
    cases.push_back({"box 20x30x10, four vertical edges R2", [] { return own(ss_box(0, 0, 0, 20, 30, 10)); },
                     {line(0, 0, 0, 0, 0, 10), line(20, 0, 0, 20, 0, 10), line(20, 30, 0, 20, 30, 10), line(0, 30, 0, 0, 30, 10)}, R, 6000 - 4 * quarter * L, 2e-4});
    cases.push_back({"box 20x30x10, a top edge R1.5", [] { return own(ss_box(0, 0, 0, 20, 30, 10)); }, {line(0, 0, 10, 20, 0, 10)}, 1.5, 6000 - (1 - M_PI / 4) * 1.5 * 1.5 * 20, 2e-4});
    {
        // every edge of a box (12 chains), R1: a rounded box
        std::vector<Chain> ch;
        const double a = 20, b = 30, c = 10;
        for (double y : {0.0, b}) for (double z : {0.0, c}) ch.push_back(line(0, y, z, a, y, z));
        for (double x : {0.0, a}) for (double z : {0.0, c}) ch.push_back(line(x, 0, z, x, b, z));
        for (double x : {0.0, a}) for (double y : {0.0, b}) ch.push_back(line(x, y, 0, x, y, c));
        cases.push_back({"box 20x30x10, all 12 edges R1 (a rounded box)", [] { return own(ss_box(0, 0, 0, 20, 30, 10)); }, ch, 1.0, rounded(20, 30, 10, 1.0), 5e-4});
    }
    {
        // the top rim of a cylinder r5 h10: a torus; Pappus' volume of the removed ring
        const double r = 5, h = 10, Rf = 1;
        const double A = (1 - M_PI / 4) * Rf * Rf, xbar = r - Rf + (Rf / 6) / (1 - M_PI / 4);
        cases.push_back({"cylinder r5 h10 n64, top rim R1", [] { return own(ss_cylinder(0, 0, 0, 5, 10, 64)); }, {circle(0, 0, 10, 5)}, Rf, M_PI * r * r * h - 2 * M_PI * xbar * A, 2e-3});
    }
    cases.push_back({"box 10x10x10, one edge R20 (does not fit: refused)", [] { return own(ss_box(0, 0, 0, 10, 10, 10)); }, {line(0, 0, 0, 0, 0, 10)}, 20.0, -1, 0});
    int pass = 0, fail = 0, i = 0;
    std::printf("| # | case | V before | V after | V expected | dV | edges rounded | tris | ms | result |\n|---|---|---|---|---|---|---|---|---|---|\n");
    for (auto &c : cases) {
        ++i;
        M m = c.make();
        std::vector<double> pts;
        std::vector<int> counts;
        for (auto &ch : c.chains) { pts.insert(pts.end(), ch.pts.begin(), ch.pts.end()); counts.push_back(static_cast<int>(ch.pts.size() / 3)); }
        char err[200] = "";
        int n = 0;
        const auto t0 = std::chrono::steady_clock::now();
        ss_mesh *out = ss_mesh_fillet(m.get(), pts.data(), counts.data(), static_cast<int>(counts.size()), c.radius, 0, nullptr, &n, err, sizeof err);
        const double ms = std::chrono::duration<double, std::milli>(std::chrono::steady_clock::now() - t0).count();
        std::string res;
        double v1 = 0;
        if (c.expected < 0) {
            res = out ? "FAIL: should have been refused" : (std::strlen(err) ? "PASS (refused: " + std::string(err) + ")" : "FAIL: refused without a message");
        } else if (!out) {
            res = std::string("FAIL: ") + err;
        } else {
            v1 = ss_mesh_volume(out);
            const double dv = (v1 - c.expected) / c.expected;
            res = !ss_mesh_is_solid(out) ? "FAIL: not closed" : (std::fabs(dv) > c.tol ? "FAIL: volume" : "PASS");
        }
        const int tris = out ? ss_mesh_triangle_count(out) : 0;
        std::printf("| %d | %s | %.6g | %.6g | %.6g | %+.2e | %d | %d | %.0f | %s |\n", i, c.name.c_str(), ss_mesh_volume(m.get()), v1, c.expected,
                    c.expected > 0 && out ? (v1 - c.expected) / c.expected : 0.0, n, tris, ms, res.c_str());
        if (out) ss_mesh_free(out);
        (res.rfind("PASS", 0) == 0 ? pass : fail)++;
        std::fflush(stdout);
    }
    std::printf("\n%d passed, %d failed\n", pass, fail);
    return fail ? 1 : 0;
}

int main(int argc, char **argv) {
    if (argc > 1 && std::strcmp(argv[1], "fillet") == 0) return run_fillet_cases();
    if (argc > 1 && std::strcmp(argv[1], "diag") == 0) {
        M c = load_ss("tests/models/crankshaft.ss");
        if (c) diagnose("crankshaft.ss", c.get());
        return 0;
    }
    char info[256];
    sscore_build_info(info, sizeof info);
    std::printf("%s | OCCT mesh <-> B-rep gate (step 8.1)\n\n", info);
    std::vector<Case> cases;
    cases.push_back({"box 10x20x30", [] { return own(ss_box(0, 0, 0, 10, 20, 30)); }, 1e-9});
    cases.push_back({"cylinder r5 h10 n64", [] { return own(ss_cylinder(0, 0, 0, 5, 10, 64)); }, 2.5e-3});
    cases.push_back({"sphere r5 48x24", [] { return own(ss_sphere(0, 0, 0, 5, 48, 24)); }, 2.5e-2});
    cases.push_back({"plate 40x30x5, 2 holes r3 n32", [] {
        M p = own(ss_box(0, 0, 0, 40, 30, 5));
        M h1 = own(ss_cylinder(10, 15, -1, 3, 7, 32)), h2 = own(ss_cylinder(30, 15, -1, 3, 7, 32));
        M a = op(p, h1, SS_SUBTRACT);
        return op(a, h2, SS_SUBTRACT);
    }, 4e-3});
    cases.push_back({"plate + boss r4 h6 n32", [] {
        M p = own(ss_box(0, 0, 0, 40, 30, 5));
        M b = own(ss_cylinder(20, 15, 5, 4, 6, 32));
        return op(p, b, SS_UNION);
    }, 4e-3});
    cases.push_back({"L shape (box + box)", [] {
        M a = own(ss_box(0, 0, 0, 30, 10, 8)), b = own(ss_box(0, 0, 0, 10, 30, 8));
        return op(a, b, SS_UNION);
    }, 1e-9});
    cases.push_back({"plate 80x80x6, 6 holes r3 n32 on a bolt circle", [] {
        M p = own(ss_box(0, 0, 0, 80, 80, 6));
        for (int i = 0; i < 6; ++i) {
            const double a = i * M_PI / 3;
            M h = own(ss_cylinder(40 + 25 * std::cos(a), 40 + 25 * std::sin(a), -1, 3, 8, 32));
            p = op(p, h, SS_SUBTRACT);
        }
        return p;
    }, 4e-3});
    cases.push_back({"quarter disc (box & cylinder n64, partial wall)", [] {
        M a = own(ss_box(0, 0, 0, 10, 10, 5)), c = own(ss_cylinder(0, 0, -1, 8, 7, 64));
        return op(a, c, SS_INTERSECT);
    }, 2.5e-3});
    cases.push_back({"bent bar 2x2x16 at 7, R3, 90 (faceted rings)", [] {
        M bar = own(ss_box(0, 0, 0, 2, 2, 16));
        double fr[14];
        if (!ss_mesh_bend_frame(bar.get(), fr)) return own(nullptr);
        double applied = 0;
        return own(ss_mesh_bend(bar.get(), fr, fr + 3, fr + 7, 7, 3, 90, 0, &applied));
    }, 1e-6});
    cases.push_back({"crankshaft.ss (web v27, 1 body)", [] { return load_ss("tests/models/crankshaft.ss"); }, 4e-3});

    if (argc > 1 && std::strcmp(argv[1], "crank") == 0) cases.erase(cases.begin(), cases.end() - 1);
    std::printf("| # | case | tris | faces | planar | cyl | tori / sph / cones / filled | faceted faces / tris | free edges | valid | V mesh | V brep | dV | round trip tris | V round trip | dV rt | ms build / sew / mesh | result |\n");
    std::printf("|---|---|---|---|---|---|---|---|---|---|---|---|---|---|---|---|---|---|\n");
    int pass = 0, fail = 0, i = 0;
    for (auto &c : cases) {
        ++i;
        M m = c.make();
        if (!m) { std::printf("| %d | %s | - | - | - | - | - | - | - | - | - | - | - | - | - | - | - | SKIPPED (no body) |\n", i, c.name.c_str()); continue; }
        ss_brep_report rep;
        ss_brep *b = ss_brep_from_mesh(m.get(), &rep);
        const int tris = ss_mesh_triangle_count(m.get());
        std::string res = "PASS";
        char tail[160] = "";
        int rtTris = 0;
        double ms = 0, vrt = 0;
        if (!b) {
            res = std::string("FAIL: ") + rep.err;
        } else {
            const double dv = (rep.volume_brep - rep.volume_mesh) / rep.volume_mesh;
            if (rep.free_edges != 0) res = "FAIL: free edges";
            else if (!rep.valid) res = "FAIL: BRepCheck invalid";
            else if (std::fabs(dv) > c.volTol) res = "FAIL: volume";
            else if (rep.faceted_faces == 0 && rep.brep_faces != rep.mesh_faces) res = "FAIL: face count";
            char err[160] = "";
            M rt = own(ss_brep_to_mesh(b, 150000, &rtTris, &ms, err, sizeof err));
            if (!rt) res = std::string("FAIL: round trip: ") + err;
            else {
                vrt = ss_mesh_volume(rt.get());
                if (!ss_mesh_is_solid(rt.get())) res = "FAIL: round trip not closed";
                else if (std::fabs(vrt - rep.volume_brep) / rep.volume_brep > 5e-4) res = "FAIL: round trip volume";
            }
            ss_brep_free(b);
        }
        (res == "PASS" ? pass : fail)++;
        std::printf("| %d | %s | %d | %d | %d | %d | %d / %d / %d / %d | %d / %d | %d | %d | %.6g | %.6g | %+.2e | %d | %.6g | %+.2e | %.0f / %.0f / %.0f | %s |\n",
                    i, c.name.c_str(), tris, rep.mesh_faces, rep.planar, rep.cylinders, rep.tori, rep.spheres, rep.cones, rep.filled, rep.faceted_faces, rep.faceted_tris,
                    rep.free_edges, rep.valid, rep.volume_mesh, rep.volume_brep,
                    rep.volume_mesh > 0 ? (rep.volume_brep - rep.volume_mesh) / rep.volume_mesh : 0.0, rtTris, vrt,
                    rep.volume_brep > 0 ? (vrt - rep.volume_brep) / rep.volume_brep : 0.0, rep.ms_build, rep.ms_sew, ms, res.c_str());
        (void)tail;
        std::fflush(stdout);
    }
    std::printf("\n%d passed, %d failed\n", pass, fail);
    return fail ? 1 : 0;
}
