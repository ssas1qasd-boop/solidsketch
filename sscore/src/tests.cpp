// On-device geometry test suite, run through the public C API (the same calls the app makes).
// Expected volumes are exact where the geometry is exact (boxes); round shapes are compared with a relative
// tolerance, because their vertices come from cos/sin in double precision.
// The same cases are listed in tests/models/README.md.
#include "suite.hpp"
#include "sscore_sky.h"
#include "ss_clay.h"
#include "geometry.hpp"  // ForceFail test hook
#include "mesh_handle.hpp"  // hand-made meshes (step 6.2: a sliver along an edge)

#ifdef SS_HOST_TESTS  // the PC test runner only: CGAL's self-intersection test is large, the app's library stays without it
#include <CGAL/Polygon_mesh_processing/self_intersections.h>
#endif

#include <algorithm>
#include <cstdlib>
#include <array>
#include <map>
#include <set>
#include <chrono>
#include <cstdio>
#include <string>
#include <thread>
#include <functional>
#include <tuple>
#include <cstring>
#include <cstdint>
#include <cmath>
#if defined(SS_HOST_TESTS) && defined(SS_HAVE_ZLIB)
#include <zlib.h>
#endif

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

// Step 6.6g (owner's phone videos): a prism sketched on a principal plane from closed points, extruded 0..h; its end
// face (the flat face whose normal is the plane's); a column-major rotation by deg about unit axis a through c; and
// the app's face gizmo axes for a face normal (EditorActivity.faceTarget: u = cross(z or x, n), v = cross(n, u)).
P sketched_prism(const std::vector<std::array<double, 2>> &pts, int plane, double h) {
    ss_plane pl;
    ss_plane_principal(plane, &pl);
    ss_sketch *s = ss_sketch_new();
    const int sh = ss_sketch_new_shape(s);
    for (size_t i = 0; i < pts.size(); ++i) {
        const auto &a = pts[i], &b = pts[(i + 1) % pts.size()];
        ss_sketch_add_line(s, a[0], a[1], b[0], b[1], sh);
    }
    ss_regions *r = ss_sketch_regions(s);
    P out = own(ss_extrude_region(r, 0, &pl, 0, h));
    ss_regions_free(r);
    ss_sketch_free(s);
    return out;
}
int end_face(const ss_mesh *m, int plane) {
    ss_plane pl;
    ss_plane_principal(plane, &pl);
    for (int f = 0; m && f < ss_mesh_face_count(m); ++f) {
        double w[8];
        ss_mesh_face_info(m, f, w);
        if (w[7] == 1 && w[4] * pl.n[0] + w[5] * pl.n[1] + w[6] * pl.n[2] > 0.99) return f;
    }
    return -1;
}
std::array<double, 16> rot_about(const double a[3], double deg, const double c[3]) {
    const double th = deg * kPi / 180, C = std::cos(th), S = std::sin(th), t = 1 - C, x = a[0], y = a[1], z = a[2];
    const double R[9] = {t * x * x + C, t * x * y - S * z, t * x * z + S * y, t * x * y + S * z, t * y * y + C,
                         t * y * z - S * x, t * x * z - S * y, t * y * z + S * x, t * z * z + C};
    std::array<double, 16> m{};
    for (int r = 0; r < 3; ++r)
        for (int k = 0; k < 3; ++k) m[k * 4 + r] = R[r * 3 + k];
    for (int r = 0; r < 3; ++r) m[12 + r] = c[r] - (R[r * 3] * c[0] + R[r * 3 + 1] * c[1] + R[r * 3 + 2] * c[2]);
    m[15] = 1;
    return m;
}
std::array<double, 16> shift_by(const double d[3]) { return {1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1, 0, d[0], d[1], d[2], 1}; }
void face_axes(const double n[3], double u[3], double v[3]) {
    const double r[3] = {std::fabs(n[2]) < 0.9 ? 0.0 : 1.0, 0.0, std::fabs(n[2]) < 0.9 ? 1.0 : 0.0};
    u[0] = r[1] * n[2] - r[2] * n[1], u[1] = r[2] * n[0] - r[0] * n[2], u[2] = r[0] * n[1] - r[1] * n[0];
    const double l = std::sqrt(u[0] * u[0] + u[1] * u[1] + u[2] * u[2]);
    for (int k = 0; k < 3; ++k) u[k] /= l;
    v[0] = n[1] * u[2] - n[2] * u[1], v[1] = n[2] * u[0] - n[0] * u[2], v[2] = n[0] * u[1] - n[1] * u[0];
}
// every face flat, and the body free of crossing triangles (host build)
bool all_flat(const ss_mesh *m) {
    for (int f = 0; f < ss_mesh_face_count(m); ++f) {
        double w[8];
        if (!ss_mesh_face_info(m, f, w) || w[7] != 1) return false;
    }
    return true;
}
bool crosses_itself(const ss_mesh *m) {
#ifdef SS_HOST_TESTS
    return CGAL::Polygon_mesh_processing::does_self_intersect(m->mesh);
#else
    (void)m;
    return false;
#endif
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

// View tests (milestone 5): screen 400 x 800 (a phone in dp), the web build's start view.
ss_camera start_view() {
    ss_camera c;
    ss_camera_default(&c, 400, 800);
    return c;
}
bool near(double a, double b, double tol) { return std::fabs(a - b) <= tol; }

// Faces and edges (step 6.2): a mesh made by hand from points and outward triangles.
P raw_mesh(const std::vector<std::array<double, 3>> &pts, const std::vector<std::array<int, 3>> &tris) {
    ss::Mesh m;
    std::vector<ss::Mesh::Vertex_index> v;
    for (const auto &p : pts) v.push_back(m.add_vertex(ss::Point(p[0], p[1], p[2])));
    for (const auto &t : tris) m.add_face(v[t[0]], v[t[1]], v[t[2]]);
    return own(new ss_mesh{std::move(m)});
}
// The face under a ray, or -1.
int face_hit(const P &m, const double o[3], const double d[3]) {
    const int t = ss_mesh_pick(m.get(), o, d, nullptr);
    if (t < 0) return -1;
    std::vector<int> f(ss_mesh_tri_faces(m.get(), nullptr, 0));
    ss_mesh_tri_faces(m.get(), f.data(), static_cast<int>(f.size()));
    return f[t];
}
double face_area(const P &m, int face) {
    double i[8] = {};
    return ss_mesh_face_info(m.get(), face, i) ? i[0] : -1;
}
// A chain's points; info: face a, face b, closed.
std::vector<double> chain_pts(const P &m, int i, int info[3]) {
    std::vector<double> pts(3 * ss_mesh_chain(m.get(), i, info, nullptr, nullptr, 0));
    ss_mesh_chain(m.get(), i, info, nullptr, pts.data(), static_cast<int>(pts.size() / 3));
    return pts;
}
// Round faces: radius and hole flag of every face that is round, sorted by radius.
std::vector<std::pair<double, bool>> round_faces(const P &m) {
    std::vector<std::pair<double, bool>> out;
    for (int f = 0; f < ss_mesh_face_count(m.get()); ++f) {
        double c[8];
        if (ss_mesh_face_cylinder(m.get(), f, c)) out.push_back({c[0], c[7] > 0});
    }
    std::sort(out.begin(), out.end());
    return out;
}

// The sketch's region areas, smallest first. Also checks every region: its triangles are counter-clockwise and add
// up to its area, and its inside point hits it.
std::vector<double> region_areas(const ss_sketch *s, Outcome &o) {
    ss_regions *r = ss_sketch_regions(s);
    std::vector<double> areas;
    for (int i = 0; i < ss_regions_count(r); ++i) {
        const double area = ss_region_area(r, i);
        areas.push_back(area);
        const int n = ss_region_triangles(r, i, nullptr, 0);
        std::vector<double> t(6 * static_cast<size_t>(n));
        ss_region_triangles(r, i, t.data(), n);
        double sum = 0;
        bool ccw = true;
        for (int k = 0; k < n; ++k) {
            const double *q = &t[6 * static_cast<size_t>(k)];
            const double a = ((q[2] - q[0]) * (q[5] - q[1]) - (q[4] - q[0]) * (q[3] - q[1])) / 2;
            sum += a;
            ccw = ccw && a > -1e-12;
        }
        expect(o, n > 0 && ccw && near(sum, area, 1e-6 * std::max(1.0, area)),
               "region " + std::to_string(i) + ": triangles add up to " + std::to_string(sum) + ", area " +
                   std::to_string(area));
        double p[2];
        expect(o, ss_region_point(r, i, p) == 1 && ss_regions_at(r, p[0], p[1]) == i,
               "region " + std::to_string(i) + ": its inside point hits it");
    }
    ss_regions_free(r);
    std::sort(areas.begin(), areas.end());
    return areas;
}
void expect_areas(Outcome &o, const ss_sketch *s, std::vector<double> want, double rel, const std::string &what) {
    const std::vector<double> got = region_areas(s, o);
    std::sort(want.begin(), want.end());
    bool ok = got.size() == want.size();
    for (size_t i = 0; ok && i < got.size(); ++i) ok = near(got[i], want[i], rel * std::max(1.0, want[i]));
    std::string g;
    for (const double v : got) g += " " + std::to_string(v);
    expect(o, ok, what + ": " + std::to_string(got.size()) + " regions, areas" + g);
}
// Region i of the sketch extruded on principal plane `which` from offset a to b.
P extrude(const ss_sketch *s, int i, int which, double a, double b) {
    ss_plane p;
    ss_plane_principal(which, &p);
    ss_regions *r = ss_sketch_regions(s);
    P m = own(ss_extrude_region(r, i, &p, a, b));
    ss_regions_free(r);
    return m;
}
// The volume of m on the side of `which` its normal points to (m intersected with a big box on that side).
double front_volume(const P &m, int which) {
    ss_plane p;
    ss_plane_principal(which, &p);
    double lo[3], size[3];
    for (int k = 0; k < 3; ++k) {
        lo[k] = p.n[k] > 0.5 ? 0 : -1000;
        size[k] = std::fabs(p.n[k]) > 0.5 ? 1000 : 2000;
    }
    const P half = box(lo[0], lo[1], lo[2], size[0], size[1], size[2]);
    const P in = op(m, half, SS_INTERSECT);
    return in ? ss_mesh_volume(in.get()) : -1;
}
void expect_volume(Outcome &o, const P &m, double v, double rel, const std::string &what) {
    const Outcome x = measure(m, v, rel);
    expect(o, x.error.empty() && passed(x), what + ": " + (x.error.empty() ? "V = " + std::to_string(x.v) : x.error) +
                                                ", want " + std::to_string(v));
}
constexpr double kPiTest = 3.14159265358979323846;
// Line id runs exactly from (ax, ay) to (bx, by).
bool line_is(const ss_sketch *s, int id, double ax, double ay, double bx, double by) {
    double l[4];
    return ss_sketch_line(s, id, l) && near(l[0], ax, 1e-12) && near(l[1], ay, 1e-12) && near(l[2], bx, 1e-12) &&
           near(l[3], by, 1e-12);
}
// The area of a circle as ss_sketch_regions draws it (a polygon with ss_circle_segments sides)
double circle_area(double r) {
    const int n = ss_circle_segments(r);
    return n / 2.0 * r * r * std::sin(2 * kPi / n);
}
// Where the world point w appears on screen must be (x, y) within tol screen units.
void expect_on_screen(Outcome &o, const ss_camera &c, const double w[3], double x, double y, double tol,
                      const std::string &what) {
    double xy[2] = {0, 0};
    const bool ok = ss_camera_project(&c, w, xy) && near(xy[0], x, tol) && near(xy[1], y, tol);
    expect(o, ok, what + ": at (" + std::to_string(xy[0]) + ", " + std::to_string(xy[1]) + "), expected (" +
                      std::to_string(x) + ", " + std::to_string(y) + ")");
}

} // namespace

// Milestone 7 golden file 3 (owner): tests/models/crankshaft.ss saved by the web build v27 (gzipped JSON; 1 body). The
// host reads it with zlib where the host has it; elsewhere, or when the file is not there, the check is not run and a
// note says so (host runner only).
std::vector<double> json_numbers(const std::string &s, size_t at) {  // the numbers of the array starting at s[at] == '['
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

void golden_crankshaft(Outcome &o) {
    const char *path = "tests/models/crankshaft.ss";
    std::FILE *f = std::fopen(path, "rb");
    if (!f) {
#ifdef SS_HOST_TESTS
        std::fprintf(stderr, "NOTE: %s is not there: the crankshaft check was not run\n", path);
#endif
        return;
    }
    std::string raw;
    char buf[65536];
    for (size_t n; (n = std::fread(buf, 1, sizeof buf, f)) > 0;) raw.append(buf, n);
    std::fclose(f);
    std::string json;
    if (raw.size() > 2 && static_cast<unsigned char>(raw[0]) == 0x1f && static_cast<unsigned char>(raw[1]) == 0x8b) {
#if defined(SS_HOST_TESTS) && defined(SS_HAVE_ZLIB)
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
        expect(o, rc == Z_STREAM_END, "crankshaft.ss: gzip read to the end");
#else
#ifdef SS_HOST_TESTS
        std::fprintf(stderr, "NOTE: no zlib on this host: the crankshaft check was not run\n");
#endif
        return;
#endif
    } else json = raw;
    expect(o, json.find("\"format\":\"solidsketch\"") != std::string::npos, "crankshaft.ss: a SolidSketch file");
    std::vector<P> bodies;
    for (size_t p = json.find("\"vp\":["); p != std::string::npos; p = json.find("\"vp\":[", p + 1)) {
        const std::vector<double> vp = json_numbers(json, p + 5);
        const size_t q = json.find("\"tv\":[", p);
        if (q == std::string::npos) break;
        const std::vector<double> tvd = json_numbers(json, q + 5);
        std::vector<int> tv(tvd.begin(), tvd.end());
        bodies.push_back(own(ss_mesh_decode(vp.data(), static_cast<int>(vp.size() / 3), tv.data(), static_cast<int>(tv.size() / 3))));
    }
    expect(o, bodies.size() == 1 && bodies[0], "crankshaft.ss: 1 body, read back (" + std::to_string(bodies.size()) + ")");
    if (bodies.size() != 1 || !bodies[0]) return;
    const ss_mesh *m = bodies[0].get();
    const double v = ss_mesh_volume(m);
    expect(o, ss_mesh_is_solid(m) == 1, "crankshaft.ss: a closed solid");
    expect(o, std::fabs(v - 1112.6e3) <= 1e-3 * v, "crankshaft.ss: about 1112.6 cm3 within 0.1 % (" + std::to_string(v / 1000) + " cm3)");
    double *vp = nullptr;
    int *tv = nullptr, nv = 0, nt = 0;
    ss_mesh_encode(m, &vp, &nv, &tv, &nt);
    double lo[3] = {INFINITY, INFINITY, INFINITY}, hi[3] = {-INFINITY, -INFINITY, -INFINITY};
    for (int i = 0; i < nv; ++i)
        for (int k = 0; k < 3; ++k) lo[k] = std::min(lo[k], vp[3 * i + k]), hi[k] = std::max(hi[k], vp[3 * i + k]);
    ss_free(vp);
    ss_free(tv);
    double d[3] = {hi[0] - lo[0], hi[1] - lo[1], hi[2] - lo[2]};
    std::sort(d, d + 3);
    expect(o, std::fabs(d[2] - 350) < 1 && std::fabs(d[1] - 110) < 1 && std::fabs(d[0] - 100) < 1,
           "crankshaft.ss: 350 x 100 x 110 mm (" + std::to_string(d[2]) + " x " + std::to_string(d[0]) + " x " + std::to_string(d[1]) + ")");
    o.v = v, o.expected = 1112.6e3;
}


// ---- step 8.2a: Fillet / Chamfer (the web build's algorithm on Manifold, sscore ss_mesh_fillet_edges) ----
// The chain of a straight edge from (a) to (b) (either way round), or -1.
int chain_between(const P &m, const double a[3], const double b[3]) {
    for (int i = 0; i < ss_mesh_chain_count(m.get()); ++i) {
        int info[3];
        const std::vector<double> pts = chain_pts(m, i, info);
        if (info[2] != 0 || pts.size() < 6) continue;
        const size_t n = pts.size() / 3;
        const double *f = &pts[0], *l = &pts[3 * (n - 1)];
        auto same = [](const double *p, const double *q) { return std::fabs(p[0] - q[0]) + std::fabs(p[1] - q[1]) + std::fabs(p[2] - q[2]) < 1e-6; };
        if ((same(f, a) && same(l, b)) || (same(f, b) && same(l, a))) return i;
    }
    return -1;
}
// The closed chain whose points all lie at height z, about the centre (cx, cy) at radius r, or -1.
int ring_chain(const P &m, double z, double r) {
    for (int i = 0; i < ss_mesh_chain_count(m.get()); ++i) {
        int info[3];
        const std::vector<double> pts = chain_pts(m, i, info);
        if (info[2] == 0 || pts.size() < 9) continue;
        bool ok = true;
        for (size_t k = 0; k < pts.size() / 3 && ok; ++k) ok = std::fabs(pts[3 * k + 2] - z) < 1e-6 && std::fabs(std::hypot(pts[3 * k], pts[3 * k + 1]) - r) < 1e-3;
        if (ok) return i;
    }
    return -1;
}
Outcome fillet_case(const P &body, const std::vector<int> &chains, bool chamfer, double r, double r2, double angle, double rho, double expected, double tol) {
    Outcome o;
    if (chains.empty() || std::find(chains.begin(), chains.end(), -1) != chains.end()) { o.error = "the edge was not found"; return o; }
    char err[256] = "";
    int warn = 0;
    ss_mesh *res = ss_mesh_fillet_edges(body.get(), chains.data(), static_cast<int>(chains.size()), chamfer ? 1 : 0, r, r2, angle, rho, 0, &warn, err, sizeof err);
    if (!res) { o.error = err[0] ? err : "no result"; return o; }
    return measure(own(res), expected, tol);
}
// Area between the corner and a conic profile of weight w = rho / (1 - rho) from (R, 0) to (0, R) with the shoulder at the corner (0, 0): the volume the web removes per mm.
double conic_removed(double R, double rho) {
    const double w = rho / (1 - rho);
    const int n = 20000;
    double area = 0;
    double px = R, py = 0;  // polygon: corner, tA, curve..., tB
    for (int i = 1; i <= n; ++i) {
        const double u = static_cast<double>(i) / n, b0 = (1 - u) * (1 - u), b1 = 2 * u * (1 - u) * w, b2 = u * u, sm = b0 + b1 + b2;
        const double x = (b0 * R) / sm, y = (b2 * R) / sm;
        area += 0.5 * (px * y - x * py);
        px = x; py = y;
    }
    return area;
}

// Stretch body (web draftMatrix): the flat face of m whose normal is n, then the face moved by distance and tilted by deg.
int face_by_normal(const P &m, const double n[3]) {
    for (int f = 0; f < ss_mesh_face_count(m.get()); ++f) {
        double o[8];
        if (ss_mesh_face_info(m.get(), f, o) && o[7] == 1 && o[4] * n[0] + o[5] * n[1] + o[6] * n[2] > 1 - 1e-6) return f;
    }
    return -1;
}
Outcome stretch_case(const P &body, const double n[3], double dist, double deg, double expected, double tol) {
    Outcome o;
    const int f = face_by_normal(body, n);
    double M[16];
    if (f < 0 || !ss_mesh_draft_matrix(body.get(), f, dist, deg, M, nullptr)) { o.error = "no flat face / no matrix"; return o; }
    int nf = -1;
    ss_mesh *res = ss_mesh_move_face_ex(body.get(), f, M, 0, &nf);
    if (!res) { o.error = ss_last_error(); return o; }
    P r = own(res);
    if (!ss_mesh_is_solid(r.get())) { o.error = "not a closed solid"; return o; }
    return measure(r, expected, tol);
}


// ---- owner 2026-11-16 (test.ss): a fillet next to a curved, faceted face must leave both faces tangentially ----
// Creases between 6 and 45 degrees between neighbouring triangles (slivers under 1e-6 x diag^2 skipped): a fillet built in 4 degree
// steps has none; the old push of the tool off the faces (up to 5 % of R) left a ledge at ~19 degrees along both tangent lines.
int creases(const ss_mesh *m, double *maxDeg) {
    double *vp = nullptr; int *tv = nullptr, nv = 0, nt = 0;
    if (!ss_mesh_encode(m, &vp, &nv, &tv, &nt)) return -1;
    double lo[3] = {INFINITY, INFINITY, INFINITY}, hi[3] = {-INFINITY, -INFINITY, -INFINITY};
    for (int i = 0; i < nv; ++i) for (int k = 0; k < 3; ++k) lo[k] = std::min(lo[k], vp[3 * i + k]), hi[k] = std::max(hi[k], vp[3 * i + k]);
    const double diag = std::hypot(std::hypot(hi[0] - lo[0], hi[1] - lo[1]), hi[2] - lo[2]);
    std::vector<std::array<double, 3>> n(nt);
    std::vector<double> area(nt);
    for (int t = 0; t < nt; ++t) {
        const double *a = vp + 3 * tv[3 * t], *b = vp + 3 * tv[3 * t + 1], *c = vp + 3 * tv[3 * t + 2];
        const double u[3] = {b[0] - a[0], b[1] - a[1], b[2] - a[2]}, w[3] = {c[0] - a[0], c[1] - a[1], c[2] - a[2]};
        double x[3] = {u[1] * w[2] - u[2] * w[1], u[2] * w[0] - u[0] * w[2], u[0] * w[1] - u[1] * w[0]};
        const double l = std::sqrt(x[0] * x[0] + x[1] * x[1] + x[2] * x[2]);
        area[t] = l / 2;
        n[t] = {x[0] / (l > 0 ? l : 1), x[1] / (l > 0 ? l : 1), x[2] / (l > 0 ? l : 1)};
    }
    std::map<std::pair<int, int>, std::vector<int>> edges;
    for (int t = 0; t < nt; ++t) for (int e = 0; e < 3; ++e) {
        int a = tv[3 * t + e], b = tv[3 * t + (e + 1) % 3];
        edges[{std::min(a, b), std::max(a, b)}].push_back(t);
    }
    int count = 0;
    double mx = 0;
    for (auto &kv : edges) {
        if (kv.second.size() != 2) continue;
        const int a = kv.second[0], b = kv.second[1];
        if (std::min(area[a], area[b]) < 1e-6 * diag * diag) continue;
        const double d = std::acos(std::max(-1.0, std::min(1.0, n[a][0] * n[b][0] + n[a][1] * n[b][1] + n[a][2] * n[b][2]))) * 180 / kPi;
        if (d < 45) mx = std::max(mx, d);
        if (d > 6 && d < 45) ++count;
    }
    ss_free(vp); ss_free(tv);
    if (maxDeg) *maxDeg = mx;
    return count;
}
// A 4 x 8 x 4 box with every face in a 8 x 8 grid, its +Y wall twisted (y += amp (x/4 - 1/2)(z/4)(y/8)): a curved wall made of
// small flat triangles, one face, like the owner's test.ss (a turned top face bends the side walls).
P warped_box(double amp) {
    const int n = 8;
    const double L[3] = {4, 8, 4};
    std::vector<double> vp; std::vector<int> tv;
    std::map<std::array<long long, 3>, int> ids;
    auto vid = [&](double x, double y, double z) {
        const std::array<long long, 3> k{std::llround(x * 1e6), std::llround(y * 1e6), std::llround(z * 1e6)};
        auto it = ids.find(k);
        if (it != ids.end()) return it->second;
        const int id = static_cast<int>(vp.size() / 3);
        ids[k] = id; vp.insert(vp.end(), {x, y, z});
        return id;
    };
    for (int a = 0; a < 3; ++a) for (int side = 0; side < 2; ++side) {
        const int b = (a + 1) % 3, c = (a + 2) % 3;
        for (int i = 0; i < n; ++i) for (int j = 0; j < n; ++j) {
            auto P3 = [&](int ii, int jj) { double p[3]; p[a] = side * L[a]; p[b] = L[b] * ii / n; p[c] = L[c] * jj / n; return vid(p[0], p[1], p[2]); };
            int q[4] = {P3(i, j), P3(i + 1, j), P3(i + 1, j + 1), P3(i, j + 1)};
            // outward: (b, c, a) is right-handed, so side 1 keeps the order and side 0 turns it round
            if (side == 1) tv.insert(tv.end(), {q[0], q[1], q[2], q[0], q[2], q[3]});
            else tv.insert(tv.end(), {q[0], q[2], q[1], q[0], q[3], q[2]});
        }
    }
    for (size_t i = 0; i < vp.size(); i += 3) vp[i + 1] += amp * (vp[i] / 4 - 0.5) * (vp[i + 2] / 4) * (vp[i + 1] / 8);
    return own(ss_mesh_decode(vp.data(), static_cast<int>(vp.size() / 3), tv.data(), static_cast<int>(tv.size() / 3)));
}
// The chain between the face whose normal is closest to n1 and the one closest to n2 (largest by area when several), or -1.
int chain_faces(const P &m, const double n1[3], const double n2[3]) {
    auto best = [&](const double *nn) {
        int bf = -1; double bd = -2;
        for (int f = 0; f < ss_mesh_face_count(m.get()); ++f) { double o[8]; if (!ss_mesh_face_info(m.get(), f, o)) continue;
            const double d = o[4] * nn[0] + o[5] * nn[1] + o[6] * nn[2]; if (d > bd + 1e-9) { bd = d; bf = f; } }
        return bf;
    };
    const int fa = best(n1), fb = best(n2);
    for (int i = 0; i < ss_mesh_chain_count(m.get()); ++i) {
        int info[3]; double len;
        ss_mesh_chain(m.get(), i, info, &len, nullptr, 0);
        if ((info[0] == fa && info[1] == fb) || (info[0] == fb && info[1] == fa)) return i;
    }
    return -1;
}
Outcome smooth_fillet_case(const P &body, std::vector<int> chains, bool chamfer, double r, double rho, bool checkCreases = true) {
    Outcome o;
    if (!body) { o.error = "the warped box was not made"; return o; }
    for (int c : chains) if (c < 0) { o.error = "the edge was not found"; return o; }
    char err[256] = ""; int warn = 0;
    ss_mesh *res = ss_mesh_fillet_edges(body.get(), chains.data(), static_cast<int>(chains.size()), chamfer ? 1 : 0, r, 0, 0, rho, 0, &warn, err, sizeof err);
    if (!res) { o.error = err[0] ? err : "no result"; return o; }
    P out = own(res);
    o = measure_any(out);
    double mx = 0;
    const int k = creases(out.get(), &mx);
    {   // the shading: no corner normal turned more than 31 degrees from its own triangle (the old blend lit wall triangles by the fillet)
        int cnt = 0; float *d = ss_mesh_render_data(out.get(), 40, &cnt);
        double worst = 0;
        for (int t = 0; d && t < cnt / 18; ++t) {
            const float *q = d + 18 * t;
            const double u[3] = {q[6] - q[0], q[7] - q[1], q[8] - q[2]}, w[3] = {q[12] - q[0], q[13] - q[1], q[14] - q[2]};
            double nn[3] = {u[1] * w[2] - u[2] * w[1], u[2] * w[0] - u[0] * w[2], u[0] * w[1] - u[1] * w[0]};
            const double l = std::sqrt(nn[0] * nn[0] + nn[1] * nn[1] + nn[2] * nn[2]);
            if (!(l > 2e-4)) continue;  // slivers (area under 1e-6 x diag^2 of this 4 x 8 x 4 body) are not seen
            for (int c = 0; c < 3; ++c) worst = std::max(worst, std::acos(std::max(-1.0, std::min(1.0, (nn[0] * q[6 * c + 3] + nn[1] * q[6 * c + 4] + nn[2] * q[6 * c + 5]) / l))) * 180 / kPi);
        }
        ss_free(d);
        if (!chamfer && checkCreases) expect(o, worst < 31, "shading: largest turn of a corner normal from its triangle " + std::to_string(worst) + " deg");
    }
    if (!chamfer && checkCreases) expect(o, k == 0, "no crease of 6 to 45 degrees (a ledge at a tangent line): " + std::to_string(k) + ", largest bend " + std::to_string(mx) + " deg");
    return o;
}


// ---- step 8.4: Shell (the web's shell / shellAny on Manifold) ----
Outcome shell_case(const P &body, double t, const double *n, const double *p, double expected, double tol, bool solidOnly = false) {
    char err[256] = "";
    ss_mesh *r = ss_mesh_shell(body.get(), t, n, p, err, sizeof err);
    if (!r) { Outcome o; o.error = err[0] ? err : "no result"; return o; }
    return solidOnly ? measure_any(own(r)) : measure(own(r), expected, tol);
}

// M8 gap 4: [fn] run once to time it, then again with a token cancelled at a third of that time: no result, "Cancelled",
// stopped well before the full time, the body unchanged.
Outcome cancel_mid(const P &body, const std::function<ss_mesh *(ss_cancel *, char *, int)> &fn, double at = 1.0 / 3) {
    using Clk = std::chrono::steady_clock;
    Outcome o = checks();
    if (!body) { o.error = "the body was not made"; return o; }
    const double v0 = ss_mesh_volume(body.get());
    const int n0 = ss_mesh_triangle_count(body.get());
    char err[256] = "";
    auto t0 = Clk::now();
    ss_mesh *full = fn(nullptr, err, sizeof err);
    const double msFull = std::chrono::duration<double, std::milli>(Clk::now() - t0).count();
    if (!full) { o.error = std::string("the run without Cancel failed: ") + err; return o; }
    ss_mesh_free(full);
    if (msFull < 20) { o.error = "too quick to cancel midway (" + std::to_string(msFull) + " ms)"; return o; }
    const int delay = static_cast<int>(msFull * at);
    ss_mesh *r = nullptr;
    double ms = 0;
    for (int tries = 0; tries < 3; ++tries) {  // a run that ends before the cancel comes proves nothing: try again
        if (r) { ss_mesh_free(r); r = nullptr; }
        ss_cancel *c = ss_cancel_new();
        std::thread th([c, delay] { std::this_thread::sleep_for(std::chrono::milliseconds(delay)); ss_cancel_request(c); });
        err[0] = 0;
        t0 = Clk::now();
        r = fn(c, err, sizeof err);
        ms = std::chrono::duration<double, std::milli>(Clk::now() - t0).count();
        th.join();
        ss_cancel_free(c);
        if (!r || ms >= delay) break;
    }
    expect(o, r == nullptr, "the operation was not stopped (" + std::to_string(static_cast<int>(ms)) + " ms, cancel at " + std::to_string(delay) +
                                " ms, full run " + std::to_string(static_cast<int>(msFull)) + " ms)");
    if (r) ss_mesh_free(r);
    expect(o, std::string(err) == "Cancelled", std::string("the reason is \"Cancelled\" (got \"") + err + "\")");
    expect(o, ms < (at < 0.5 ? 0.8 : 1.3) * msFull, "stopped early: " + std::to_string(static_cast<int>(ms)) + " ms after a cancel at " + std::to_string(delay) +
                                       " ms (full run " + std::to_string(static_cast<int>(msFull)) + " ms)");
    expect(o, ss_mesh_volume(body.get()) == v0 && ss_mesh_triangle_count(body.get()) == n0, "the body is unchanged");
    return o;
}
P plate6() {
    P p = box(0, 0, 0, 80, 80, 6);
    for (int i = 0; i < 6; ++i) { const double a = i * kPi / 3; P h = cyl(40 + 25 * std::cos(a), 40 + 25 * std::sin(a), -1, 3, 8, 32); p = op(p, h, SS_SUBTRACT); }
    return p;
}

// ---- M9 items 9-10: Sweep and Loft ----
std::vector<double> square(double cx, double cy, double z, double a) {  // a x a square in the plane z, centred
    return {cx - a / 2, cy - a / 2, z, cx + a / 2, cy - a / 2, z, cx + a / 2, cy + a / 2, z, cx - a / 2, cy + a / 2, z};
}
Outcome sweep_case(const std::vector<double> &prof, const std::vector<double> &path, double round_r, double expected, double tol) {
    char err[256] = "";
    ss_mesh *r = ss_sweep(prof.data(), static_cast<int>(prof.size() / 3), path.data(), static_cast<int>(path.size() / 3), round_r, err, sizeof err);
    if (!r) { Outcome o; o.error = err[0] ? err : "no result"; return o; }
    return measure(own(r), expected, tol);
}
Outcome loft_case(const std::vector<std::vector<double>> &profs, int smooth, double expected, double tol) {
    std::vector<double> pts; std::vector<int> counts;
    for (const auto &p : profs) { pts.insert(pts.end(), p.begin(), p.end()); counts.push_back(static_cast<int>(p.size() / 3)); }
    char err[256] = "";
    ss_mesh *r = ss_loft(pts.data(), counts.data(), static_cast<int>(counts.size()), smooth, err, sizeof err);
    if (!r) { Outcome o; o.error = err[0] ? err : "no result"; return o; }
    return measure(own(r), expected, tol);
}

// M9 item 11: Offset Face as the app does it: each picked flat face (found by its normal and a point) moved along its normal
ss_mesh *offset_faces(const ss_mesh *m0, const std::vector<std::array<double, 6>> &faces, double d) {
    ss_mesh *m = ss_mesh_retain(const_cast<ss_mesh *>(m0));
    for (const auto &f : faces) {
        int best = -1; double bd = 1e300;
        for (int fi = 0; fi < ss_mesh_face_count(m); ++fi) {
            double info[8];
            if (!ss_mesh_face_info(m, fi, info) || info[7] != 1.0 || info[4] * f[0] + info[5] * f[1] + info[6] * f[2] < 0.999) continue;
            const double dd = std::fabs(f[0] * (info[1] - f[3]) + f[1] * (info[2] - f[4]) + f[2] * (info[3] - f[5]));
            if (dd < bd) { bd = dd; best = fi; }
        }
        if (best < 0) { ss_mesh_free(m); return nullptr; }
        double M[16] = {1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1, 0, f[0] * d, f[1] * d, f[2] * d, 1};
        int nf = -1;
        ss_mesh *r = ss_mesh_move_face(m, best, M, &nf);
        ss_mesh_free(m);
        if (!r) return nullptr;
        m = r;
    }
    return m;
}

#include "crank27.inc"

const std::vector<Case> &test_cases() {
    static const std::vector<Case> all = {
        {"crankshaft in 27 steps (M9-D): one closed body, volume within 0.1 % of the web build's crankshaft.ss (1,112,579 mm3)", [] {
             std::vector<crank::Step> log;
             P part = own(nullptr);
             Outcome o = crank::build(log, part);
             for (const auto &st : log) std::fprintf(stderr, "    step %2d  %-100s %14.3f mm3\n", st.n, st.what.c_str(), st.v);
             if (!o.error.empty()) return o;
             const double v = ss_mesh_volume(part.get()), ref = 1112579.052;
             expect(o, ss_mesh_is_solid(part.get()) == 1, "a closed solid");
             expect(o, std::fabs(v - ref) <= 1e-3 * ref, "volume " + std::to_string(v) + " vs the web's " + std::to_string(ref) +
                                                            " (" + std::to_string((v - ref) / ref * 100) + " %)");
             // the result for the .ss round trip (JVM: SsDoc writes it, the web build and the app open it)
             double *vp = nullptr; int *tv = nullptr, nv = 0, nt = 0;
             if (ss_mesh_encode(part.get(), &vp, &nv, &tv, &nt)) {
                 if (FILE *f = std::fopen("build/host/crank27.json", "wb")) {
                     std::fprintf(f, "{\"vp\":[");
                     for (int i = 0; i < 3 * nv; ++i) std::fprintf(f, "%s%.6f", i ? "," : "", vp[i]);
                     std::fprintf(f, "],\"tv\":[");
                     for (int i = 0; i < 3 * nt; ++i) std::fprintf(f, "%s%d", i ? "," : "", tv[i]);
                     std::fprintf(f, "]}\n"); std::fclose(f);
                 }
                 ss_free(vp); ss_free(tv);
             }
             return o;
         }},
        {"imprint offset: a 10 x 10 square on the top of a 20x30x10 box raised 2 (sweep + union) = 6200, sunk 3 = 5700", [] {
             Outcome o = checks();
             P b = box(0, 0, 0, 20, 30, 10);
             auto tool = [](double d) {
                 const double e = 1e-3 * (1 + std::fabs(d)), z0 = d > 0 ? 10 - e : 10 + d, z1 = d > 0 ? 10 + d : 10 + e;
                 const std::vector<double> pr = square(10, 15, z0, 10), pa = {10, 15, z0, 10, 15, z1};
                 char err[200]; return own(ss_sweep(pr.data(), 4, pa.data(), 2, 0, err, sizeof err));
             };
             P up = own(ss_boolean(b.get(), tool(2).get(), SS_UNION)), down = own(ss_boolean(b.get(), tool(-3).get(), SS_SUBTRACT));
             expect(o, up && std::fabs(ss_mesh_volume(up.get()) - 6200) < 1e-6, "raised: " + std::to_string(up ? ss_mesh_volume(up.get()) : 0));
             expect(o, down && std::fabs(ss_mesh_volume(down.get()) - 5700) < 1e-6, "sunk: " + std::to_string(down ? ss_mesh_volume(down.get()) : 0));
             return o;
         }},
        {"scale face: box 20x30x10, the top 50 % about its centre (walls lean) = frustum 10/3 (600 + 150 + 300)", [] {
             P b = box(0, 0, 0, 20, 30, 10);
             int top = -1;
             for (int fi = 0; fi < ss_mesh_face_count(b.get()); ++fi) { double info[8]; if (ss_mesh_face_info(b.get(), fi, info) && info[6] > 0.99) top = fi; }
             const double M[16] = {0.5, 0, 0, 0, 0, 0.5, 0, 0, 0, 0, 1, 0, 5, 7.5, 0, 1};  // about (10, 15): x' = 0.5 x + 5
             int nf = -1;
             ss_mesh *r = top >= 0 ? ss_mesh_move_face(b.get(), top, M, &nf) : nullptr;
             if (!r) { Outcome o; o.error = "no result"; return o; }
             return measure(own(r), 10.0 / 3 * (600 + 150 + 300), 1e-9);
         }},
        {"scale body: box 20x30x10 at 200 % x, 50 % z about its centre = 40 x 30 x 5", [] {
             P b = box(0, 0, 0, 20, 30, 10);
             const double M[16] = {2, 0, 0, 0, 0, 1, 0, 0, 0, 0, 0.5, 0, -10, 0, 2.5, 1};
             ss_mesh *r = ss_mesh_transform(b.get(), M);
             if (!r) { Outcome o; o.error = "no result"; return o; }
             return measure(own(r), 40 * 30 * 5, 1e-9);
         }},
        {"offset face: box 20x30x10, top and the +X side both +2 = 22 x 30 x 12", [] {
             P b = box(0, 0, 0, 20, 30, 10);
             ss_mesh *r = offset_faces(b.get(), {{0, 0, 1, 10, 15, 10}, {1, 0, 0, 20, 15, 5}}, 2);
             if (!r) { Outcome o; o.error = "no result"; return o; }
             return measure(own(r), 22 * 30 * 12, 1e-9);  // both faces by 2: 22 x 30 x 12
         }},
        {"offset face: the top -3 (inside) = 20 x 30 x 7", [] {
             P b = box(0, 0, 0, 20, 30, 10);
             ss_mesh *r = offset_faces(b.get(), {{0, 0, 1, 10, 15, 10}}, -3);
             if (!r) { Outcome o; o.error = "no result"; return o; }
             return measure(own(r), 20 * 30 * 7, 1e-9);
         }},
        {"sweep: square 10 along a straight path 20 (Sharp) = 2000", [] {
             return sweep_case(square(0, 0, 0, 10), {0, 0, 0, 0, 0, 20}, 0, 2000, 1e-9); }},
        {"sweep: square 10 along an L path 20 + 30 (Sharp, mitred corner) = 100 x 50", [] {
             return sweep_case(square(0, 0, 0, 10), {0, 0, 0, 0, 0, 20, 30, 0, 20}, 0, 5000, 1e-9); }},
        {"sweep: the same L path with Round corners r 8: area x rounded centre-line length (Pappus), within 0.1 %", [] {
             const double r = 8, Lc = (20 - r) + (30 - r) + kPi / 2 * r;  // the arc's polygon is a little shorter
             return sweep_case(square(0, 0, 0, 10), {0, 0, 0, 0, 0, 20, 30, 0, 20}, r, 100 * Lc, 1e-3); }},
        {"sweep: the same square turned clockwise (seen along the path) = 2000 (z2c 2026-12-04: was invalid geometry)", [] {
             std::vector<double> q = square(0, 0, 0, 10), cw;
             for (int i = 3; i >= 0; --i) cw.insert(cw.end(), q.begin() + 3 * i, q.begin() + 3 * i + 3);
             return sweep_case(cw, {0, 0, 0, 0, 0, 20}, 0, 2000, 1e-9); }},
        {"sweep: a quarter bend r 20 whose round takes both legs whole (corner + round, z2c arcs): area x (pi/2) r, within 0.2 %", [] {
             return sweep_case(square(0, 0, 0, 10), {0, 0, 0, 0, 0, 20, 20, 0, 20}, 20, 100 * kPi / 2 * 20, 2e-3); }},
        {"sweep: the Zero-to-CAD bent block: a 12 x 14 outline (clockwise) along 4 points, round 34 (an arc of r 34 in two corners) = area x arc", [] {
             // app fix found by Zero-to-CAD (2026-12-04): this failed with "Operation produced invalid geometry" (a clockwise
             // section), and with the section turned the 0.49-of-a-leg cap made the arc smaller. The arc: (0,0) to (60,0), centre
             // (30,-16), r 34; its end tangents meet the top tangent at (9.6,18) and (50.4,18). Section square to the first leg
             // t = (16,30)/34: u = (-30,16,0)/34, v = (0,0,1); corners (u,v) (6,-7), (-6,-7), (-6,7), (6,7) (clockwise).
             const double r = 34, th = 2 * std::atan2(30.0, 16.0);
             std::vector<double> prof;
             for (const auto &ab : std::vector<std::array<double, 2>>{{6, -7}, {-6, -7}, {-6, 7}, {6, 7}})
                 prof.insert(prof.end(), {-30.0 / 34 * ab[0], 16.0 / 34 * ab[0], ab[1]});
             return sweep_case(prof, {0, 0, 0, 9.6, 18, 0, 50.4, 18, 0, 60, 0, 0}, r, 12 * 14 * r * th, 2e-3); }},
        {"sweep: Round keeps the radius asked when the legs allow it: an L path 40 + 40, r 30 (tangent 30 < 40) = area x centre line", [] {
             const double r = 30, Lc = (40 - r) + (40 - r) + kPi / 2 * r;
             return sweep_case(square(0, 0, 0, 10), {0, 0, 0, 0, 0, 40, 40, 0, 40}, r, 100 * Lc, 1e-3); }},
        {"sweep: a path along the profile's plane is refused", [] {
             Outcome o = checks(); char err[256] = "";
             const std::vector<double> pr = square(0, 0, 0, 10), pa = {0, 0, 0, 10, 0, 0};
             ss_mesh *r = ss_sweep(pr.data(), 4, pa.data(), 2, 0, err, sizeof err);
             expect(o, !r && std::string(err).find("plane") != std::string::npos, std::string("refused: ") + err);
             ss_mesh_free(r); return o; }},
        {"loft: square 10 at z 0 to square 10 at z 10 (Straight) = 1000", [] {
             return loft_case({square(0, 0, 0, 10), square(0, 0, 10, 10)}, 0, 1000, 1e-9); }},
        {"loft: square 10 to square 20, 10 apart (Straight, a frustum) = 10/3 (100 + 400 + 200)", [] {
             return loft_case({square(0, 0, 0, 10), square(0, 0, 10, 20)}, 0, 10.0 / 3 * 700, 1e-9); }},
        {"loft: three equal squares on a line (Smooth) stays a prism = 2000", [] {
             return loft_case({square(0, 0, 0, 10), square(0, 0, 10, 10), square(0, 0, 20, 10)}, 1, 2000, 1e-9); }},
        {"loft: square 20 to a circle r 10 (64 points, resampled), Straight: closed, within 2 % of the ruled estimate", [] {
             std::vector<double> c;
             for (int i = 0; i < 64; ++i) { const double t = 2 * kPi * i / 64; c.insert(c.end(), {10 * std::cos(t), 10 * std::sin(t), 10}); }
             return loft_case({square(0, 0, 0, 20), c}, 0, 10.0 / 3 * (400 + kPi * 100 + std::sqrt(400 * kPi * 100)), 0.02); }},
        {"cancel: Fillet R1 of the six hole rims of an 80x80x6 plate, cancelled midway (M8 gap 4)", [] {
             const P p = plate6();
             std::vector<int> ch;
             for (int i = 0; i < ss_mesh_chain_count(p.get()); ++i) {
                 int info[3];
                 const std::vector<double> pts = chain_pts(p, i, info);
                 if (info[2] != 0 && std::fabs(pts[2] - 6) < 1e-6 && pts.size() / 3 >= 16) ch.push_back(i);
             }
             return cancel_mid(p, [&](ss_cancel *c, char *err, int cap) {
                 int warn = 0;
                 return ss_mesh_fillet_edges_ex(p.get(), ch.data(), static_cast<int>(ch.size()), 0, 1, 0, 0, 0, 0, c, &warn, err, cap);
             });
         }},
        {"cancel: Fillet R1 of the six hole rims, cancelled at 90 % of its time (the last boolean; Manifold is lazy: emulator run 10)", [] {
             const P p = plate6();
             std::vector<int> ch;
             for (int i = 0; i < ss_mesh_chain_count(p.get()); ++i) {
                 int info[3];
                 const std::vector<double> pts = chain_pts(p, i, info);
                 if (info[2] != 0 && std::fabs(pts[2] - 6) < 1e-6 && pts.size() / 3 >= 16) ch.push_back(i);
             }
             return cancel_mid(p, [&](ss_cancel *c, char *err, int cap) {
                 int warn = 0;
                 return ss_mesh_fillet_edges_ex(p.get(), ch.data(), static_cast<int>(ch.size()), 0, 1, 0, 0, 0, 0, c, &warn, err, cap);
             }, 0.9);
         }},
        {"cancel: Shell 1 mm of the plate with six holes (level set), cancelled midway (M8 gap 4)", [] {
             const P p = plate6();
             const double n[3] = {0, 0, 1}, q[3] = {2, 2, 6};
             return cancel_mid(p, [&](ss_cancel *c, char *err, int cap) { return ss_mesh_shell_ex(p.get(), 1, n, q, c, err, cap); });
         }},
        // bolt task (b): Revolve about an axis (web x24Rev), a full turn and 90 degrees, exact against the faceted ring
        {"revolve: rectangle r 4..6, z 0..10, 360 deg (ring of ss_revolve_segments steps)", [] {
             const double loop[8] = {4, 0, 6, 0, 6, 10, 4, 10}, o[3] = {0, 0, 0}, U[3] = {1, 0, 0}, V[3] = {0, 1, 0}, N[3] = {0, 0, 1};
             char err[200];
             const int n = ss_revolve_segments(360, 0, 6);
             return measure(own(ss_revolve(loop, 4, 360, 0, o, U, V, N, err, 200)), 0.5 * n * std::sin(2 * kPi / n) * 20 * 10, 1e-9);
         }},
        {"revolve: rectangle r 4..6 touching nothing, -90 deg (mirrored side)", [] {
             const double loop[8] = {4, 0, 6, 0, 6, 10, 4, 10}, o[3] = {0, 0, 0}, U[3] = {1, 0, 0}, V[3] = {0, 1, 0}, N[3] = {0, 0, 1};
             char err[200];
             const int n = ss_revolve_segments(-90, 0, 6);
             return measure(own(ss_revolve(loop, 4, -90, 0, o, U, V, N, err, 200)), n * 0.5 * std::sin(kPi / 2 / n) * 20 * 10, 1e-9);
         }},
        {"revolve: triangle touching the axis, 360 deg (a cone, axis points shared)", [] {
             const double loop[6] = {0, 0, 5, 0, 0, 10}, o[3] = {0, 0, 0}, U[3] = {1, 0, 0}, V[3] = {0, 1, 0}, N[3] = {0, 0, 1};
             char err[200];
             const int n = ss_revolve_segments(360, 0, 5);
             return measure(own(ss_revolve(loop, 3, 360, 0, o, U, V, N, err, 200)), 0.5 * n * std::sin(2 * kPi / n) * 25 * 10 / 3, 1e-9);
         }},
        // bolt task (b): the M12 thread helix: angle -12348, height -60 (34.3 turns, pitch 1.749), 60 deg V 1.5 wide
        {"helix: M12 thread V, -12348 deg, height -60: closed, Pappus volume, under the 150k triangle budget", [] {
             const double d = 0.75 * std::tan(kPi / 3);
             const double loop[6] = {6.3, 78.25, 6.3 - d, 79.0, 6.3, 79.75}, o[3] = {0, 0, 0}, U[3] = {1, 0, 0}, V[3] = {0, 1, 0}, N[3] = {0, 0, 1};
             char err[200];
             const auto t0 = std::chrono::steady_clock::now();
             P h = own(ss_revolve(loop, 3, -12348, -60, o, U, V, N, err, 200));
             const double ms = std::chrono::duration<double, std::milli>(std::chrono::steady_clock::now() - t0).count();
             const double area = 0.5 * 1.5 * d, rbar = 6.3 - d / 3, turns = 12348.0 / 360;
             // 64 straight steps per turn (web SEGS_TURN) make the facetted helix 0.3 % smaller than the smooth one
             Outcome r = measure(h, area * 2 * kPi * rbar * turns, 5e-3);
             std::fprintf(stderr, "    helix: %d triangles, %.1f ms, %.3f mm3 (Pappus %.3f)\n", r.tris, ms, r.v, r.expected);
             if (r.tris > 150000) r.error = "over the 150,000 triangle budget";
             return r;
         }},
        {"helix: a profile taller than the pitch is refused with the web's message", [] {
             const double loop[6] = {6, 0, 5, 1, 6, 2}, o[3] = {0, 0, 0}, U[3] = {1, 0, 0}, V[3] = {0, 1, 0}, N[3] = {0, 0, 1};
             char err[200];
             P h = own(ss_revolve(loop, 3, 720, 3.5, o, U, V, N, err, 200));
             Outcome r; r.check = false; r.solid = true;
             if (h || std::string(err) != "The profile is 2 tall but the pitch is 1.75: the turns would overlap") r.error = std::string("got: ") + err;
             return r;
         }},
        // bolt task (c): shank r6 h80 minus the thread helix: a closed solid, the volume Pappus gives, timed
        {"bolt: shank r6 h80 (64 sides) minus the M12 thread helix (34.3 turns): closed, volume within 1 %", [] {
             const double d = 0.75 * std::tan(kPi / 3);
             const double loop[6] = {6.3, 78.25, 6.3 - d, 79.0, 6.3, 79.75}, o[3] = {0, 0, 0}, U[3] = {1, 0, 0}, V[3] = {0, 1, 0}, N[3] = {0, 0, 1};
             char err[200];
             P h = own(ss_revolve(loop, 3, -12348, -60, o, U, V, N, err, 200));
             P s = cyl(0, 0, 0, 6, 80, 64);
             const auto t0 = std::chrono::steady_clock::now();
             P b = own(h ? ss_boolean(s.get(), h.get(), SS_SUBTRACT) : nullptr);
             const double ms = std::chrono::duration<double, std::milli>(std::chrono::steady_clock::now() - t0).count();
             // the part of the V inside r 6: depth 6 - (6.3 - d), similar triangle, centroid a third in from r 6
             const double dep = 6 - (6.3 - d), a = 0.5 * dep * dep / d * 1.5, rbar = 6 - dep / 3, turns = 12348.0 / 360;
             Outcome r = measure(b, prism(6, 80, 64) - a * 2 * kPi * rbar * turns, 1e-2);
             std::fprintf(stderr, "    bolt: %d triangles, subtract %.1f ms, %.3f mm3 (expected about %.3f)\n", r.tris, ms, r.v, r.expected);
             if (r.tris > 150000) r.error = "over the 150,000 triangle budget";
             return r;
         }},
        // bolt task (d): Section View keeps the half n points to (web trimByPlane), the cap is closed
        {"section view: box 10x10x10 cut at z = 4 keeping +z: a closed 10x10x6", [] {
             const double n[3] = {0, 0, 1};
             return measure(own(ss_mesh_trim_plane(box(0, 0, 0, 10, 10, 10).get(), n, 4)), 600, 1e-9);
         }},
        // bolt task (3): the owner's M12 bolt + nut scenario (videos bolt.mp4 / bolt_replay.mp4) with the APK's calls:
        // hexagon 19 AF x 8 head, Ø12 x 80 shank, 1.5 chamfer, 30° head chamfer (revolve + subtract), thread helix
        // -12348° / -60 subtracted, nut hexagon 19 AF x 7 with a Ø10.1 hole, both chamfers, tapped by Subtract with
        // Keep Originals. Web result (video): bolt 10,616.134 mm³, nut 1,481.348 mm³, 2 bodies.
        {"bolt + nut M12 scenario: 2 closed bodies, volumes logged against the web's", [] {
             const double o[3] = {0, 0, 0}, U[3] = {1, 0, 0}, V[3] = {0, 1, 0}, N[3] = {0, 0, 1};
             char err[200];
             const double R6 = 19 / std::sqrt(3.0);
             auto rev = [&](std::vector<double> L, double a, double h) { return own(ss_revolve(L.data(), (int)L.size() / 2, a, h, o, U, V, N, err, 200)); };
             const auto t0 = std::chrono::steady_clock::now();
             P head = cyl(0, 0, -8, R6, 8, 6);
             P bolt = own(ss_boolean(head.get(), cyl(0, 0, 0, 6, 80, 64).get(), SS_UNION));
             bolt = own(ss_boolean(bolt.get(), rev({4.5, 80, 6, 78.5, 7, 78.5, 7, 81, 4.5, 81}, 360, 0).get(), SS_SUBTRACT));     // chamfer 1.5
             const double t30 = std::tan(kPi / 6);
             bolt = own(ss_boolean(bolt.get(), rev({9.5, -8, 12, -8, 12, -8 + 2.5 * t30}, 360, 0).get(), SS_SUBTRACT));          // head chamfer
             const double d = 0.75 * std::tan(kPi / 3);
             P thread = rev({6.3, 78.25, 6.3 - d, 79.0, 6.3, 79.75}, -12348, -60);
             bolt = own(ss_boolean(bolt.get(), thread.get(), SS_SUBTRACT));
             P nut = own(ss_boolean(cyl(0, 0, 40, R6, 7, 6).get(), cyl(0, 0, 39, 5.05, 9, 64).get(), SS_SUBTRACT));
             nut = own(ss_boolean(nut.get(), rev({9.5, 40, 12, 40, 12, 40 + 2.5 * t30}, 360, 0).get(), SS_SUBTRACT));
             nut = own(ss_boolean(nut.get(), rev({9.5, 47, 12, 47, 12, 47 - 2.5 * t30}, 360, 0).get(), SS_SUBTRACT));
             P tapped = own(ss_boolean(nut.get(), bolt.get(), SS_SUBTRACT));                                                       // Keep Originals: the bolt stays
             const double ms = std::chrono::duration<double, std::milli>(std::chrono::steady_clock::now() - t0).count();
             Outcome r = measure_any(tapped);
             Outcome b = measure_any(bolt);
             std::fprintf(stderr, "    scenario: bodies 2 · bolt %.3f mm3 (%d tris, %s) · nut %.3f mm3 (%d tris, %s) · %.0f ms · web bolt 10616.134, nut 1481.348\n",
                          b.v, b.tris, b.solid ? "closed" : "OPEN", r.v, r.tris, r.solid ? "closed" : "OPEN", ms);
             if (!b.solid) r.error = "bolt not closed";
             return r;
         }},
        // owner 2026-11-18 Lattice deform (3ds Max FFD): refined cube, a ball, a bottle and a sofa cushion
        {"lattice: box 10, refined, 2x2x2: untouched = same; top 4 points up 5 = exact 10x10x15; one corner out 5 = +125", [] {
             Outcome o = checks();
             int capped = 0;
             P cube = own(ss_mesh_refine_to(box(0, 0, 0, 10, 10, 10).get(), 1.0, 150000, &capped));
             expect(o, cube && !capped && ss_mesh_triangle_count(cube.get()) > 1000, "refined (edges up to 1 mm)");
             const int n[3] = {2, 2, 2};
             const double fr[12] = {0, 0, 0, 10, 0, 0, 0, 10, 0, 0, 0, 10};
             double rest[24], mv[24];
             for (int k = 0; k < 2; ++k) for (int j = 0; j < 2; ++j) for (int i = 0; i < 2; ++i) {
                 const int c = i + 2 * (j + 2 * k); rest[3 * c] = 10 * i; rest[3 * c + 1] = 10 * j; rest[3 * c + 2] = 10 * k; }
             char err[200];
             std::copy(rest, rest + 24, mv);
             P same = own(ss_mesh_lattice(cube.get(), SS_LATTICE_BOX, n, fr, rest, mv, err, 200));
             expect(o, same && ss_mesh_is_solid(same.get()) && near(ss_mesh_volume(same.get()), 1000, 1e-9), "an untouched lattice changes nothing");
             for (int c = 4; c < 8; ++c) mv[3 * c + 2] += 5;
             P up = own(ss_mesh_lattice(cube.get(), SS_LATTICE_BOX, n, fr, rest, mv, err, 200));
             expect(o, up && ss_mesh_is_solid(up.get()) && near(ss_mesh_volume(up.get()), 1500, 1e-6), "the top up 5: 10 x 10 x 15");
             std::copy(rest, rest + 24, mv);
             mv[3 * 7] += 5;  // corner (1, 1, 1) out along X: volume + 5 * 1/10 * 1000/4 = 125 (Jacobian 1 + t u / 2)
             P corner = own(ss_mesh_lattice(cube.get(), SS_LATTICE_BOX, n, fr, rest, mv, err, 200));
             expect(o, corner && ss_mesh_is_solid(corner.get()), "one corner pulled: still a closed solid");
             if (corner) std::fprintf(stderr, "    lattice corner: %.3f mm3 (exact 1125), %d triangles\n", ss_mesh_volume(corner.get()), ss_mesh_triangle_count(corner.get()));
             expect(o, corner && near(ss_mesh_volume(corner.get()), 1125, 1125 * 2e-3), "one corner pulled: +125 within 0.2 %");
             double w[8]; const double mid[3] = {5, 5, 5}; ss_lattice_weights(SS_LATTICE_BOX, n, fr, mid, w);
             double sum = 0; for (double x : w) sum += x;
             expect(o, near(sum, 1, 1e-12) && near(w[0], 0.125, 1e-12), "weights: partition of unity, 1/8 each at the centre");
             return o;
         }, false},
        {"lattice: ball r10 in a 4x4x4 box, the two middle +X points out 6 (a drop / bulge): closed, bigger, reaches further", [] {
             Outcome o = checks();
             int capped = 0;
             P ball = own(ss_mesh_refine_to(sph(0, 0, 0, 10, 48, 24).get(), 1.0, 150000, &capped));
             const int n[3] = {4, 4, 4};
             const double fr[12] = {-10.5, -10.5, -10.5, 21, 0, 0, 0, 21, 0, 0, 0, 21};
             std::vector<double> rest(3 * 64), mv;
             for (int k = 0; k < 4; ++k) for (int j = 0; j < 4; ++j) for (int i = 0; i < 4; ++i) {
                 const int c = i + 4 * (j + 4 * k); rest[3 * c] = -10.5 + 7 * i; rest[3 * c + 1] = -10.5 + 7 * j; rest[3 * c + 2] = -10.5 + 7 * k; }
             mv = rest;
             for (int k = 1; k <= 2; ++k) for (int j = 1; j <= 2; ++j) mv[3 * (3 + 4 * (j + 4 * k))] += 6;
             char err[200];
             const auto t0 = std::chrono::steady_clock::now();
             P out = own(ss_mesh_lattice(ball.get(), SS_LATTICE_BOX, n, fr, rest.data(), mv.data(), err, 200));
             const double ms = std::chrono::duration<double, std::milli>(std::chrono::steady_clock::now() - t0).count();
             expect(o, out && ss_mesh_is_solid(out.get()), "a closed solid");
             const double v0 = ss_mesh_volume(ball.get()), v1 = out ? ss_mesh_volume(out.get()) : 0;
             double *vp = nullptr; int nv = 0; int *tv = nullptr; int nt = 0; double xmax = -1e9;
             if (out && ss_mesh_encode(out.get(), &vp, &nv, &tv, &nt)) { for (int i = 0; i < nv; ++i) xmax = std::max(xmax, vp[3 * i]); ss_free(vp); ss_free(tv); }
             std::fprintf(stderr, "    lattice ball: %d triangles, deform %.1f ms, volume %.1f -> %.1f, reach +X %.2f\n", ss_mesh_triangle_count(ball.get()), ms, v0, v1, xmax);
             expect(o, v1 > v0 * 1.05 && xmax > 11.5, "bigger and reaching further along +X");
             return o;
         }, false},
        {"lattice: bottle (cylinder r5 h20) in a cylinder lattice 2 x 8 x 4, the middle levels' outer ring in to 50 %: a waist", [] {
             Outcome o = checks();
             int capped = 0;
             P bottle = own(ss_mesh_refine_to(cyl(0, 0, 0, 5, 20, 64).get(), 1.0, 150000, &capped));
             const int n[3] = {2, 8, 4};
             const double R = 5.2, fr[12] = {0, 0, -0.1, R, 0, 0, 0, R, 0, 0, 0, 20.2};
             std::vector<double> rest(3 * 64), mv;
             for (int k = 0; k < 4; ++k) for (int j = 0; j < 8; ++j) for (int i = 0; i < 2; ++i) {
                 const int c = i + 2 * (j + 8 * k); const double a = 2 * kPi * j / 8, r = R * i;
                 rest[3 * c] = r * std::cos(a); rest[3 * c + 1] = r * std::sin(a); rest[3 * c + 2] = -0.1 + 20.2 * k / 3; }
             mv = rest;
             for (int k = 1; k <= 2; ++k) for (int j = 0; j < 8; ++j) { const int c = 1 + 2 * (j + 8 * k); mv[3 * c] *= 0.5; mv[3 * c + 1] *= 0.5; }
             char err[200];
             P out = own(ss_mesh_lattice(bottle.get(), SS_LATTICE_CYLINDER, n, fr, rest.data(), mv.data(), err, 200));
             expect(o, out && ss_mesh_is_solid(out.get()), "a closed solid");
             double *vp = nullptr; int nv = 0; int *tv = nullptr; int nt = 0; double rmid = 0, rend = 0;
             if (out && ss_mesh_encode(out.get(), &vp, &nv, &tv, &nt)) {
                 for (int i = 0; i < nv; ++i) { const double r = std::hypot(vp[3 * i], vp[3 * i + 1]);
                     if (std::fabs(vp[3 * i + 2] - 10) < 0.6) rmid = std::max(rmid, r);
                     if (vp[3 * i + 2] < 0.01) rend = std::max(rend, r); }
                 ss_free(vp); ss_free(tv); }
             std::fprintf(stderr, "    lattice bottle: waist radius %.3f, base radius %.3f, volume %.1f -> %.1f\n", rmid, rend,
                          ss_mesh_volume(bottle.get()), out ? ss_mesh_volume(out.get()) : 0.0);
             expect(o, rmid < 4.0 && rend > 4.5 && out && ss_mesh_volume(out.get()) < ss_mesh_volume(bottle.get()), "narrower in the middle, the base as before, less volume");
             return o;
         }, false},
        {"lattice: sofa cushion 40x20x6 in a 4x4x2 box, the 4 inner top points up 3 (puffed): closed, more volume, the edges stay", [] {
             Outcome o = checks();
             int capped = 0;
             P cushion = own(ss_mesh_refine_to(box(0, 0, 0, 40, 20, 6).get(), 1.0, 150000, &capped));
             const int n[3] = {4, 4, 2};
             const double fr[12] = {0, 0, 0, 40, 0, 0, 0, 20, 0, 0, 0, 6};
             std::vector<double> rest(3 * 32), mv;
             for (int k = 0; k < 2; ++k) for (int j = 0; j < 4; ++j) for (int i = 0; i < 4; ++i) {
                 const int c = i + 4 * (j + 4 * k); rest[3 * c] = 40.0 * i / 3; rest[3 * c + 1] = 20.0 * j / 3; rest[3 * c + 2] = 6.0 * k; }
             mv = rest;
             for (int j = 1; j <= 2; ++j) for (int i = 1; i <= 2; ++i) mv[3 * (i + 4 * (j + 4)) + 2] += 3;
             char err[200];
             P out = own(ss_mesh_lattice(cushion.get(), SS_LATTICE_BOX, n, fr, rest.data(), mv.data(), err, 200));
             expect(o, out && ss_mesh_is_solid(out.get()), "a closed solid");
             // dz = 3 (B1(s) + B2(s)) (B1(t) + B2(t)) u: each cubic Bernstein averages 1/4, so the gain is 3 x 800 x (1/2)^2 = 600
             const double gain = 3 * 0.5 * 0.5 * 800;
             std::fprintf(stderr, "    lattice cushion: %d triangles, volume %.2f (exact %.2f)\n", out ? ss_mesh_triangle_count(out.get()) : 0,
                          out ? ss_mesh_volume(out.get()) : 0.0, 4800 + gain);
             expect(o, out && near(ss_mesh_volume(out.get()), 4800 + gain, (4800 + gain) * 2e-3), "volume as the Bernstein means give, within 0.2 %");
             return o;
         }, false},
        {"lattice options: Tension / Continuity weights sum to 1 (box, cylinder); tension 1 follows a point exactly", [] {
             Outcome o = checks();
             const int nb[3] = {4, 4, 4}, nc[3] = {2, 8, 4};
             const double fb[12] = {0, 0, 0, 10, 0, 0, 0, 10, 0, 0, 0, 10}, fc[12] = {0, 0, 0, 5, 0, 0, 0, 5, 0, 0, 0, 10};
             const double pts[3][3] = {{1.3, 7.7, 4.2}, {9.9, 0.1, 5.5}, {2.0, -1.5, 8.0}};
             double w[64];
             for (double T : {0.0, 0.3, 1.0}) for (double C : {0.0, 0.6, 1.0}) for (const auto &p : pts) {
                 const double pb[3] = {std::fabs(p[0]), std::fabs(p[1]), p[2]};
                 ss_lattice_weights_ex(SS_LATTICE_BOX, nb, fb, pb, 0, T, C, w);
                 double sb = 0; for (int i = 0; i < 64; ++i) sb += w[i];
                 ss_lattice_weights_ex(SS_LATTICE_CYLINDER, nc, fc, p, SS_LATTICE_ALL_VERTICES, T, C, w);  // one point is outside the rim
                 double sc = 0; for (int i = 0; i < 64; ++i) sc += w[i];
                 expect(o, near(sb, 1, 1e-12) && near(sc, 1, 1e-12), "the weights sum to 1 for every tension and continuity");
             }
             const double node[3] = {10.0 / 3, 20.0 / 3, 10};  // control point (1, 2, 3)
             ss_lattice_weights_ex(SS_LATTICE_BOX, nb, fb, node, 0, 1, 0, w);
             expect(o, near(w[1 + 4 * (2 + 4 * 3)], 1, 1e-12), "tension 1: a point on a control point moves exactly with it");
             return o;
         }, false},
        {"lattice options: a lattice over half a cube moved 3 along Y: Only In Volume moves that half, All Vertices the whole cube", [] {
             Outcome o = checks();
             int capped = 0;
             P cube = own(ss_mesh_refine_to(box(0, 0, 0, 10, 10, 10).get(), 1.0, 150000, &capped));
             const int n[3] = {2, 2, 2};
             const double fr[12] = {-0.5, -0.5, -0.5, 6, 0, 0, 0, 11, 0, 0, 0, 11};
             double rest[24], mv[24];
             for (int k = 0; k < 2; ++k) for (int j = 0; j < 2; ++j) for (int i = 0; i < 2; ++i) {
                 const int c = i + 2 * (j + 2 * k); rest[3 * c] = -0.5 + 6 * i; rest[3 * c + 1] = -0.5 + 11 * j; rest[3 * c + 2] = -0.5 + 11 * k;
                 mv[3 * c] = rest[3 * c]; mv[3 * c + 1] = rest[3 * c + 1] + 3; mv[3 * c + 2] = rest[3 * c + 2]; }
             char err[200];
             P all = own(ss_mesh_lattice_ex(cube.get(), SS_LATTICE_BOX, n, fr, rest, mv, SS_LATTICE_ALL_VERTICES, 0, 0, err, 200));
             expect(o, all && ss_mesh_is_solid(all.get()) && near(ss_mesh_volume(all.get()), 1000, 1e-6), "All Vertices: the whole cube moves 3 (volume kept)");
             double *vp = nullptr; int nv = 0; int *tv = nullptr; int nt = 0; double ymin_far = 1e9, ymin_near = 1e9;
             if (all && ss_mesh_encode(all.get(), &vp, &nv, &tv, &nt)) { for (int i = 0; i < nv; ++i) ymin_far = std::min(ymin_far, vp[3 * i + 1]); ss_free(vp); ss_free(tv); }
             expect(o, near(ymin_far, 3, 1e-9), "All Vertices: every point moved");
             P vol = own(ss_mesh_lattice_ex(cube.get(), SS_LATTICE_BOX, n, fr, rest, mv, 0, 0, 0, err, 200));
             expect(o, vol && ss_mesh_is_solid(vol.get()), "Only In Volume: still a closed solid");
             if (vol && ss_mesh_encode(vol.get(), &vp, &nv, &tv, &nt)) {
                 double yf = 1e9, yn = 1e9;
                 for (int i = 0; i < nv; ++i) { if (vp[3 * i] > 5.6) yf = std::min(yf, vp[3 * i + 1]); else if (vp[3 * i] < 5.4) yn = std::min(yn, vp[3 * i + 1]); }  // the lattice ends at x 5.5
                 ymin_far = yf; ymin_near = yn; ss_free(vp); ss_free(tv); }
             expect(o, near(ymin_far, 0, 1e-9) && near(ymin_near, 3, 1e-9), "Only In Volume: the half inside moved 3, the half outside stayed");
             return o;
         }, false},
        {"lattice: refine keeps under the 150,000 triangle budget (a longer edge, flagged)", [] {
             Outcome o = checks();
             int capped = 0;
             P big = own(ss_mesh_refine_to(box(0, 0, 0, 100, 100, 100).get(), 0.1, 150000, &capped));
             expect(o, big && capped == 1 && ss_mesh_triangle_count(big.get()) <= 150000 && ss_mesh_is_solid(big.get()), "capped at 150,000, flagged, closed");
             return o;
         }, false},
        // bolt task (a): web multi-body Subtract, Keep Originals off: the red bodies are united first, then cut away
        {"booleans: plate 40x10x10 minus the union of two r3 pins (web Subtract 3 bodies)", [] {
             P pins = own(ss_boolean(cyl(10, 5, -1, 3, 12, 64).get(), cyl(30, 5, -1, 3, 12, 64).get(), SS_UNION));
             const double hole = 0.5 * 64 * 9 * std::sin(2 * kPi / 64) * 10;
             return measure(own(ss_boolean(box(0, 0, 0, 40, 10, 10).get(), pins.get(), SS_SUBTRACT)), 4000 - 2 * hole, 1e-6);
         }},
        // owner 2026-11-16: Stretch body with tilt (web draftMatrix), box 20x30x10, top face: base H = 10, inradius 12
        {"shell: box 20x30x10, top open, wall 1 (convex: hull pulled in plane by plane)", [] {
             const double n[3] = {0, 0, 1}, p[3] = {10, 15, 10};
             return shell_case(box(0, 0, 0, 20, 30, 10), 1, n, p, 6000 - 18 * 28 * 9, 1e-9);
         }},
        {"shell: box 20x30x10, closed hollow, wall 1", [] {
             return shell_case(box(0, 0, 0, 20, 30, 10), 1, nullptr, nullptr, 6000 - 18 * 28 * 8, 1e-9);
         }},
        {"shell: cylinder r5 h10 (64 sides), top open, wall 0.5", [] {
             const double n[3] = {0, 0, 1}, p[3] = {0, 0, 10};
             const double ap = 5 * std::cos(kPi / 64), r2 = (ap - 0.5) / std::cos(kPi / 64);
             return shell_case(cyl(0, 0, 0, 5, 10, 64), 0.5, n, p, prism(5, 10, 64) - prism(r2, 9.5, 64), 1e-6);
         }},
        {"shell: L-shaped body (not convex: level set), top open, wall 1, within 2 %", [] {
             const double n[3] = {0, 0, 1}, p[3] = {5, 5, 10};
             P L = own(ss_boolean(box(0, 0, 0, 20, 10, 10).get(), box(0, 0, 0, 10, 20, 10).get(), SS_UNION));
             // inner L 18 x 8 + 8 x 10, 9 deep; the reflex corner rounds by a quarter circle of r 1 at most
             return shell_case(L, 1, n, p, 3000 - (18 * 8 + 8 * 10) * 9, 0.02);
         }},
        {"shell: a 20x20x10 block with a r3 hole through it, top open, wall 1, within 3 %", [] {
             const double n[3] = {0, 0, 1}, p[3] = {2, 2, 10};
             P b = own(ss_boolean(box(-10, -10, 0, 20, 20, 10).get(), cyl(0, 0, -1, 3, 12, 64).get(), SS_SUBTRACT));
             const double V = ss_mesh_volume(b.get());
             return shell_case(b, 1, n, p, V - (324 - prism(4, 1, 64)) * 9, 0.03);
         }},
        {"shell: the Zero-to-CAD L block 60 x 35 x 80, closed, wall 1 (crashed the app in the level set: z2c a9c4479f, 2026-12-04), within 2 %", [] {
             P L = own(ss_boolean(box(-30, -15, 0, 60, 30, 80).get(), box(-30, 15, 0, 10, 5, 80).get(), SS_UNION));
             // inner: 58 x 28 + 8 x 5 (the step), 78 high; the reflex corner rounds by r 1 at most
             return shell_case(L, 1, nullptr, nullptr, (60 * 30 + 10 * 5) * 80 - (58 * 28 + 8 * 5) * 78, 0.02);
         }},
        {"shell: a wall too thick for the body is refused with the web's message", [] {
             Outcome o;
             char err[256] = "";
             const double n[3] = {0, 0, 1}, p[3] = {10, 15, 10};
             ss_mesh *r = ss_mesh_shell(box(0, 0, 0, 20, 30, 10).get(), 12, n, p, err, sizeof err);
             expect(o, !r && std::string(err) == "The wall is too thick for this body", std::string("refused: ") + err);
             if (r) ss_mesh_free(r);
             o.solid = true; o.check = false;
             return o;
         }},
        {"fillet smoothness: R0.5 between a flat top and a curved faceted wall (owner's test.ss case): tangent, no ledge", [] {
             const double up[3] = {0, 0, 1}, side[3] = {0, 1, 0};
             P b = warped_box(0.3);
             return smooth_fillet_case(b, {chain_faces(b, up, side)}, false, 0.5, 0);
         }},
        {"fillet smoothness: a slanted edge (the same body turned 30 deg about X), R0.5", [] {
             double R[16];
             const double ax[3] = {1, 0, 0}, c[3] = {0, 0, 0};
             ss_mat_rotation(ax, 30, c, R);
             P b = own(ss_mesh_transform(warped_box(0.3).get(), R));
             const double up[3] = {0, -0.5, 0.8660254}, side[3] = {0, 0.8660254, 0.5};
             return smooth_fillet_case(b, {chain_faces(b, up, side)}, false, 0.5, 0);
         }},
        {"fillet smoothness: the same edge, Conic rho 0.5", [] {
             const double up[3] = {0, 0, 1}, side[3] = {0, 1, 0};
             P b = warped_box(0.3);
             return smooth_fillet_case(b, {chain_faces(b, up, side)}, false, 0.5, 0.5);
         }},
        {"fillet smoothness: a short edge (the 4 mm edge between the curved wall and the +X side), R0.3", [] {
             const double side[3] = {0, 1, 0}, px[3] = {1, 0, 0};
             P b = warped_box(0.3);
             return smooth_fillet_case(b, {chain_faces(b, side, px)}, false, 0.3, 0);
         }},
        {"fillet: a corner with two edges on the curved wall (top and +X), R0.4: a closed solid (where the two fillets meet they cross at a crease, as in the web; each edge alone is checked above)", [] {
             const double up[3] = {0, 0, 1}, side[3] = {0, 1, 0}, px[3] = {1, 0, 0};
             P b = warped_box(0.3);
             return smooth_fillet_case(b, {chain_faces(b, up, side), chain_faces(b, side, px)}, false, 0.4, 0, false);
         }},
        {"chamfer next to the curved wall still works (0.5, equal)", [] {
             const double up[3] = {0, 0, 1}, side[3] = {0, 1, 0};
             P b = warped_box(0.3);
             return smooth_fillet_case(b, {chain_faces(b, up, side)}, true, 0.5, 0);
         }},
        {"fillet smoothness: the crease count finds the owner's test.ss (tests/models/fillet-waves-8.2.ss, the old fillet with ledges)", [] {
             Outcome o;
             std::FILE *f = std::fopen("tests/models/fillet-waves-8.2.ss", "rb");
             if (!f) { o.error = "tests/models/fillet-waves-8.2.ss is not there"; return o; }
             std::string raw; char buf[65536];
             for (size_t nr; (nr = std::fread(buf, 1, sizeof buf, f)) > 0;) raw.append(buf, nr);
             std::fclose(f);
             std::string json;
#if defined(SS_HOST_TESTS) && defined(SS_HAVE_ZLIB)
             z_stream z{}; inflateInit2(&z, 16 + MAX_WBITS);
             z.next_in = reinterpret_cast<Bytef *>(raw.data()); z.avail_in = static_cast<uInt>(raw.size());
             for (int rc = Z_OK; rc == Z_OK;) { z.next_out = reinterpret_cast<Bytef *>(buf); z.avail_out = sizeof buf; rc = inflate(&z, Z_NO_FLUSH); json.append(buf, sizeof buf - z.avail_out); }
             inflateEnd(&z);
#else
             o.error = "no zlib on this host"; return o;
#endif
             const size_t p = json.find("\"vp\":["), q = json.find("\"tv\":[", p);
             const std::vector<double> vp = json_numbers(json, p + 5), tvd = json_numbers(json, q + 5);
             std::vector<int> tv(tvd.begin(), tvd.end());
             P m = own(ss_mesh_decode(vp.data(), static_cast<int>(vp.size() / 3), tv.data(), static_cast<int>(tv.size() / 3)));
             o = measure_any(m);
             double mx = 0;
             const int k = m ? creases(m.get(), &mx) : -1;
             expect(o, k > 50, "the old ledges are found: " + std::to_string(k) + " creases of 6 to 45 degrees, largest " + std::to_string(mx) + " deg");
             return o;
         }},
        {"extrude face: top face +5 mm (straight block, joined)", [] {
             const double up[3] = {0, 0, 1};
             P b = box(0, 0, 0, 20, 30, 10);
             return measure(own(ss_mesh_extrude_face(b.get(), face_by_normal(b, up), 5)), 9000, 1e-6);
         }},
        {"stretch: top face +5 mm (distance only)", [] {
             const double up[3] = {0, 0, 1};
             return stretch_case(box(0, 0, 0, 20, 30, 10), up, 5, 0, 9000, 1e-9);
         }},
        {"stretch: top face tilt 10 deg (tilt only, frustum)", [] {
             const double up[3] = {0, 0, 1};
             const double sc = 1 - 10 * std::tan(10 * kPi / 180) / 12;
             return stretch_case(box(0, 0, 0, 20, 30, 10), up, 0, 10, 2000 * (1 + sc + sc * sc), 1e-9);
         }},
        {"stretch: top face +5 mm and tilt 10 deg", [] {
             const double up[3] = {0, 0, 1};
             const double sc = 1 - 15 * std::tan(10 * kPi / 180) / 12;
             return stretch_case(box(0, 0, 0, 20, 30, 10), up, 5, 10, 3000 * (1 + sc + sc * sc), 1e-9);
         }},
        {"stretch: hexagonal prism (r 10, h 10) top face +3 mm and tilt 5 deg", [] {
             const double up[3] = {0, 0, 1};
             const double A = 1.5 * std::sqrt(3.0) * 100, inr = 2 * A / 60;
             const double sc = 1 - 13 * std::tan(5 * kPi / 180) / inr;
             return stretch_case(own(ss_cylinder(0, 0, 0, 10, 10, 6)), up, 3, 5, 13.0 / 3 * A * (1 + sc + sc * sc), 1e-9);
         }},
        {"stretch: inclined face (box turned 30 deg about X) +5 mm and tilt -8 deg", [] {
             double R[16];
             const double ax[3] = {1, 0, 0}, c[3] = {0, 0, 0};
             ss_mat_rotation(ax, 30, c, R);
             P b = own(ss_mesh_transform(box(0, 0, 0, 20, 30, 10).get(), R));
             const double n[3] = {0, -std::sin(30 * kPi / 180), std::cos(30 * kPi / 180)};
             const double sc = 1 + 15 * std::tan(8 * kPi / 180) / 12;
             return stretch_case(b, n, 5, -8, 3000 * (1 + sc + sc * sc), 1e-9);
         }},
        // step 8.2a: Fillet / Chamfer
        {"fillet: box 20x30x10, one edge, circular R2 (web rolling ball)", [] {
             P b = box(0, 0, 0, 20, 30, 10);
             const double a[3] = {0, 0, 0}, c[3] = {0, 0, 10};
             return fillet_case(b, {chain_between(b, a, c)}, false, 2, 0, 0, 0, 6000 - (1 - kPi / 4) * 4 * 10, 3e-4);
         }},
        {"fillet: box 20x30x10, one edge, conic rho 0.45 R2", [] {
             P b = box(0, 0, 0, 20, 30, 10);
             const double a[3] = {0, 0, 0}, c[3] = {0, 0, 10};
             const double removed = conic_removed(2, 0.45);  // the area between the corner and the conic
             return fillet_case(b, {chain_between(b, a, c)}, false, 2, 0, 0, 0.45, 6000 - removed * 10, 4e-4);
         }},
        {"chamfer: box 20x30x10, one edge, equal distance 1.5", [] {
             P b = box(0, 0, 0, 20, 30, 10);
             const double a[3] = {0, 0, 0}, c[3] = {0, 0, 10};
             return fillet_case(b, {chain_between(b, a, c)}, true, 1.5, 0, 0, 0, 6000 - 1.5 * 1.5 / 2 * 10, 2e-4);
         }},
        {"chamfer: box 20x30x10, one edge, two distances 2 and 1", [] {
             P b = box(0, 0, 0, 20, 30, 10);
             const double a[3] = {0, 0, 0}, c[3] = {0, 0, 10};
             return fillet_case(b, {chain_between(b, a, c)}, true, 2, 1, 0, 0, 6000 - 2 * 1 / 2 * 10, 2e-4);
         }},
        {"chamfer: box 20x30x10, one edge, distance 2 and angle 30", [] {
             P b = box(0, 0, 0, 20, 30, 10);
             const double a[3] = {0, 0, 0}, c[3] = {0, 0, 10};
             return fillet_case(b, {chain_between(b, a, c)}, true, 2, 0, 30, 0, 6000 - 0.5 * 2 * 2 * std::tan(30 * kPi / 180) * 10, 2e-4);
         }},
        {"fillet: four vertical edges of a box R2", [] {
             P b = box(0, 0, 0, 20, 30, 10);
             std::vector<int> ch;
             for (double x : {0.0, 20.0}) for (double y : {0.0, 30.0}) { const double a[3] = {x, y, 0}, c[3] = {x, y, 10}; ch.push_back(chain_between(b, a, c)); }
             return fillet_case(b, ch, false, 2, 0, 0, 0, 6000 - 4 * (1 - kPi / 4) * 4 * 10, 4e-4);
         }},
        {"fillet: the concave edge of an L-shaped body, R2 (filled in)", [] {
             P a = box(0, 0, 0, 30, 10, 10), c = box(0, 0, 0, 10, 30, 10);
             P l = op(a, c, SS_UNION);
             const double p0[3] = {10, 10, 0}, p1[3] = {10, 10, 10};
             return fillet_case(l, {chain_between(l, p0, p1)}, false, 2, 0, 0, 0, 5000 + (1 - kPi / 4) * 4 * 10, 3e-4);
         }},
        {"fillet: the top rim of a cylinder r5 h10 n64, R1", [] {
             P c = cyl(0, 0, 0, 5, 10, 64);
             const double r = 5, h = 10, Rf = 1;
             const double A = (1 - kPi / 4) * Rf * Rf, xbar = r - Rf + (Rf / 6) / (1 - kPi / 4);
             return fillet_case(c, {ring_chain(c, 10, 5)}, false, Rf, 0, 0, 0, prism(5, 10, 64) - 2 * kPi * xbar * A, 1.5e-3);
         }},
        {"fillet: the six hole rims of an 80x80x6 plate, R1 (circular chains on a faceted bore)", [] {
             P p = box(0, 0, 0, 80, 80, 6);
             for (int i = 0; i < 6; ++i) { const double a = i * kPi / 3; P h = cyl(40 + 25 * std::cos(a), 40 + 25 * std::sin(a), -1, 3, 8, 32); p = op(p, h, SS_SUBTRACT); }
             const double v0 = ss_mesh_volume(p.get());
             std::vector<int> ch;
             for (int i = 0; i < ss_mesh_chain_count(p.get()); ++i) {
                 int info[3];
                 const std::vector<double> pts = chain_pts(p, i, info);
                 if (info[2] != 0 && std::fabs(pts[2] - 6) < 1e-6 && pts.size() / 3 >= 16) ch.push_back(i);
             }
             const double Rf = 1, rh = 3, A = (1 - kPi / 4) * Rf * Rf, xbar = rh + 0.2234 * Rf;
             return fillet_case(p, ch, false, Rf, 0, 0, 0, v0 - 6 * 2 * kPi * xbar * A, 2e-4);
         }},
        {"chamfer: the four top edges of an 80x80x6 plate, 1 mm", [] {
             P p = box(0, 0, 0, 80, 80, 6);
             std::vector<int> ch;
             const double c[4][2][3] = {{{0, 0, 6}, {80, 0, 6}}, {{80, 0, 6}, {80, 80, 6}}, {{80, 80, 6}, {0, 80, 6}}, {{0, 80, 6}, {0, 0, 6}}};
             for (auto &e : c) ch.push_back(chain_between(p, e[0], e[1]));
             return fillet_case(p, ch, true, 1, 0, 0, 0, 38400 - 4 * 0.5 * 80 + 4 * 1.0 / 3, 6e-5);
         }},
        {"fillet: a size too big for the faces is refused with the web's message", [] {
             P b = box(0, 0, 0, 10, 10, 10);
             const double a[3] = {0, 0, 0}, c[3] = {0, 0, 10};
             Outcome o = fillet_case(b, {chain_between(b, a, c)}, false, 20, 0, 0, 0, 1000, 1e-3);
             if (o.error.empty()) o.error = "should have been refused"; else if (o.error.find("too big") != std::string::npos) { o.error.clear(); o.check = false; o.solid = true; o.tris = 0; }
             return o;
         }},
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
        // sketch planes and the 3D view (milestone 5, step 5.1)
        {"view: principal planes", [] {
             Outcome o = checks();
             for (int k = SS_PLANE_TOP; k <= SS_PLANE_SIDE; ++k) {
                 ss_plane p;
                 expect(o, ss_plane_principal(k, &p) == 1, "plane missing");
                 const double *u = p.u, *v = p.v, *n = p.n;
                 const double c[3] = {u[1] * v[2] - u[2] * v[1], u[2] * v[0] - u[0] * v[2], u[0] * v[1] - u[1] * v[0]};
                 expect(o, c[0] == n[0] && c[1] == n[1] && c[2] == n[2], "n must be u x v");
                 double w[3];
                 ss_plane_to_world(&p, 2, 3, 0, w);
                 const double o3[3] = {w[0] + 5 * n[0], w[1] + 5 * n[1], w[2] + 5 * n[2]}, d[3] = {-n[0], -n[1], -n[2]};
                 double uv[2], t;
                 expect(o, ss_plane_ray_hit(&p, o3, d, uv, &t) && uv[0] == 2 && uv[1] == 3 && t == 5,
                        "a ray straight at (2, 3) must hit it at distance 5");
                 const double along[3] = {u[0], u[1], u[2]};
                 expect(o, !ss_plane_ray_hit(&p, o3, along, uv, &t), "a ray along the plane must miss");
                 const double away[3] = {n[0], n[1], n[2]};
                 expect(o, !ss_plane_ray_hit(&p, o3, away, uv, &t), "a ray away from the plane must miss");
             }
             ss_plane top, front;
             ss_plane_principal(SS_PLANE_TOP, &top);
             ss_plane_principal(SS_PLANE_FRONT, &front);
             expect(o, top.n[2] == 1 && front.n[1] == -1, "Top faces +Z, Front faces -Y (as in the web build)");
             return o;
         }, false},
        {"view: screen ray and projection agree", [] {
             Outcome o = checks();
             const ss_camera c = start_view();
             expect_on_screen(o, c, c.target, 200, 400, 1e-9, "the target is in the middle");
             const double pixels[3][2] = {{0, 0}, {37, 650}, {399, 12}};
             for (const auto &xy : pixels) {
                 double ro[3], rd[3];
                 ss_camera_ray(&c, xy[0], xy[1], ro, rd);
                 const double w[3] = {ro[0] + 30 * rd[0], ro[1] + 30 * rd[1], ro[2] + 30 * rd[2]};
                 expect_on_screen(o, c, w, xy[0], xy[1], 1e-6, "a point on the ray through a pixel");
             }
             float view[16], proj[16];  // the GL matrices put the target in the middle too
             ss_camera_matrices(&c, view, proj);
             double e[4] = {0, 0, 0, 0}, clip[4] = {0, 0, 0, 0};
             const double t4[4] = {c.target[0], c.target[1], c.target[2], 1};
             for (int r = 0; r < 4; ++r)
                 for (int k = 0; k < 4; ++k) e[r] += view[k * 4 + r] * t4[k];
             for (int r = 0; r < 4; ++r)
                 for (int k = 0; k < 4; ++k) clip[r] += proj[k * 4 + r] * e[k];
             expect(o, near(clip[0] / clip[3], 0, 1e-5) && near(clip[1] / clip[3], 0, 1e-5) && clip[3] > 0,
                    "GL matrices: the target must land in the middle");
             expect(o, near(ss_camera_world_per_px(&c, nullptr), 2 * 28 * std::tan(22.5 * kPi / 180) / 800, 1e-12),
                    "world per screen unit at the target");
             return o;
         }, false},
        {"view: orbit keeps the pivot in place", [] {
             Outcome o = checks();
             ss_camera c = start_view();
             double ro[3], rd[3], pivot[3], uv[2], t;
             ss_camera_ray(&c, 120, 520, ro, rd);
             ss_plane top;
             ss_plane_principal(SS_PLANE_TOP, &top);
             expect(o, ss_plane_ray_hit(&top, ro, rd, uv, &t) == 1, "the finger must be over the ground");
             ss_plane_to_world(&top, uv[0], uv[1], 0, pivot);
             ss_camera_orbit(&c, 40, -25, pivot);
             expect_on_screen(o, c, pivot, 120, 520, 1e-6, "the pivot after the orbit");
             // owner 2026-11-17: free orbit: 0.006 rad per screen unit about the screen's axes, no pitch stop
             double a0[3], a1[3];
             ss_camera_position(&c, a0);
             for (int k = 0; k < 3; ++k) a0[k] = (a0[k] - c.target[k]) / c.dist;
             ss_camera_orbit(&c, 40, 0, nullptr);
             ss_camera_position(&c, a1);
             for (int k = 0; k < 3; ++k) a1[k] = (a1[k] - c.target[k]) / c.dist;
             expect(o, near(std::acos(a0[0] * a1[0] + a0[1] * a1[1] + a0[2] * a1[2]), 40 * 0.006, 1e-9), "turns 0.006 per screen unit");
             return o;
         }, false},
        // owner 2026-11-17 viewport: free orbit on the bolt + nut (pivot at the model's centre). 3 full turns sideways
        // and 2 full turns up / down in 5.236-unit steps (200 steps a turn): every step turns the same angle the same way
        // (no stop, no jump, no flip at 90 / 180 degrees), and each full turn comes back to the start view.
        {"view: free orbit, 3 turns sideways and 2 up / down about the bolt's centre: even steps, same way, back to start", [] {
             Outcome o = checks();
             ss_camera c = start_view();
             const double pivot[3] = {0, 0, 36};
             const double step = 2 * kPi / 200 / 0.006;
             auto axes = [](const ss_camera &v, double b[3][3]) {  // right, up, back
                 double e[3]; ss_camera_position(&v, e);
                 for (int k = 0; k < 3; ++k) b[2][k] = (e[k] - v.target[k]) / v.dist;
                 double o2[3], d[3]; ss_camera_ray(&v, v.width, v.height / 2, o2, d);  // ray to the right edge
                 const double db = d[0] * b[2][0] + d[1] * b[2][1] + d[2] * b[2][2];
                 for (int k = 0; k < 3; ++k) b[0][k] = d[k] - db * b[2][k];  // the ray's part across the view
                 double l = std::sqrt(b[0][0] * b[0][0] + b[0][1] * b[0][1] + b[0][2] * b[0][2]);
                 for (int k = 0; k < 3; ++k) b[0][k] /= l;
                 b[1][0] = b[2][1] * b[0][2] - b[2][2] * b[0][1]; b[1][1] = b[2][2] * b[0][0] - b[2][0] * b[0][2]; b[1][2] = b[2][0] * b[0][1] - b[2][1] * b[0][0];
             };
             const ss_camera start = c;
             for (int dir = 0; dir < 2; ++dir) {
                 const int turns = dir == 0 ? 3 : 2;
                 double worst = 0, wrong = 0;
                 for (int i = 0; i < turns * 200; ++i) {
                     double b0[3][3], b1[3][3];
                     axes(c, b0);
                     double sp0[2], sp1[2]; const int vis0 = ss_camera_project(&c, pivot, sp0);
                     if (dir == 0) ss_camera_orbit(&c, step, 0, pivot); else ss_camera_orbit(&c, 0, step, pivot);
                     axes(c, b1);
                     ss_camera_project(&c, pivot, sp1);
                     if (vis0) worst = std::max(worst, std::hypot(sp1[0] - sp0[0], sp1[1] - sp0[1]));  // the pivot stays put
                     // the back axis turns by exactly one step, toward -right (sideways drag right) or +up (drag down)
                     const double cs = b0[2][0] * b1[2][0] + b0[2][1] * b1[2][1] + b0[2][2] * b1[2][2];
                     const int k = dir == 0 ? 0 : 1;
                     const double toward = b1[2][0] * b0[k][0] + b1[2][1] * b0[k][1] + b1[2][2] * b0[k][2];
                     wrong = std::max(wrong, std::fabs(std::acos(std::min(1.0, cs)) - 2 * kPi / 200));
                     // drag right: the camera goes left (the model follows the finger); drag down: the camera goes up
                     if (dir == 0 ? !(toward < 0) : !(toward > 0)) wrong = 1;
                 }
                 expect(o, wrong < 1e-9, dir == 0 ? "every sideways step turns 1/200 turn the same way" : "every up / down step turns 1/200 turn the same way");
                 expect(o, worst < 1e-6, "the pivot keeps its place on screen");
                 double a[3][3], b[3][3]; axes(c, a); axes(start, b);
                 double diff = 0;
                 for (int r = 0; r < 3; ++r) for (int k = 0; k < 3; ++k) diff = std::max(diff, std::fabs(a[r][k] - b[r][k]));
                 for (int k = 0; k < 3; ++k) diff = std::max(diff, std::fabs(c.target[k] - start.target[k]));
                 expect(o, diff < 1e-9, dir == 0 ? "3 full turns sideways come back to the start view" : "2 full turns up / down come back to the start view");
             }
             return o;
         }, false},
        {"view: after turning to look from below, a tap still picks the body and projects back (selection, gizmo)", [] {
             Outcome o = checks();
             ss_camera c = start_view();
             const double pivot[3] = {0, 0, 1.5};
             for (int i = 0; i < 100; ++i) ss_camera_orbit(&c, 0, -2 * kPi / 200 / 0.006 * 0.6, pivot);  // 108 degrees: under the ground
             double e[3]; ss_camera_position(&c, e);
             expect(o, e[2] < c.target[2], "the camera is below the model");
             P b = cyl(0, 0, -8, 9.5, 8, 6);
             double ro[3], rd[3], t = 0;
             ss_camera_ray(&c, 200, 400, ro, rd);
             const int f = ss_mesh_pick(b.get(), ro, rd, &t);
             expect(o, f >= 0, "the tap at the centre picks the head from below");
             double hit[3] = {ro[0] + rd[0] * t, ro[1] + rd[1] * t, ro[2] + rd[2] * t}, sp[2];
             expect(o, ss_camera_project(&c, hit, sp) == 1 && near(sp[0], 200, 1e-6) && near(sp[1], 400, 1e-6), "the hit projects back under the finger");
             return o;
         }, false},
        {"view: the near plane follows the zoom (a pinch onto the thread never cuts the body)", [] {
             Outcome o = checks();
             ss_camera c = start_view();
             for (double d : {28.0, 0.5, 0.004}) {
                 c.dist = d;
                 float v[16], pr[16];
                 ss_camera_matrices(&c, v, pr);
                 const double n = pr[14] / (pr[10] - 1);
                 expect(o, near(n, d * 0.001, d * 1e-5), "near is 1/1000 of the distance");
             }
             return o;
         }, false},
        // owner 2026-11-17 "Change view": each standard view looks straight from its side at the centre, keeps the
        // distance, and stays free (an orbit right after it turns evenly); from any start (after a turn from below too)
        {"view: Change view (Iso, Top, Front, Right, Back, Left, Bottom) looks straight at the centre and stays free", [] {
             Outcome o = checks();
             const double C[3] = {0, 0, 36};
             const double want[7][3] = {{1, -1, 1}, {0, 0, 1}, {0, -1, 0}, {1, 0, 0}, {0, 1, 0}, {-1, 0, 0}, {0, 0, -1}};
             ss_camera from = start_view();
             for (int i = 0; i < 60; ++i) ss_camera_orbit(&from, 7, 13, C);  // some free turn first
             for (int w = SS_VIEW_ISO; w <= SS_VIEW_BOTTOM; ++w) {
                 ss_camera v;
                 expect(o, ss_camera_standard_view(&from, w, C, &v) == 1, "known view");
                 double e[3]; ss_camera_position(&v, e);
                 const double l = std::sqrt(want[w][0] * want[w][0] + want[w][1] * want[w][1] + want[w][2] * want[w][2]);
                 const double el = std::sqrt((e[0] - C[0]) * (e[0] - C[0]) + (e[1] - C[1]) * (e[1] - C[1]) + (e[2] - C[2]) * (e[2] - C[2]));
                 double err = 0;
                 for (int k = 0; k < 3; ++k) err = std::max(err, std::fabs((e[k] - C[k]) / el - want[w][k] / l));
                 expect(o, (v.ortho > 0.5) == (w != SS_VIEW_ISO), "the six sides are orthographic, Isometric perspective");
                 expect(o, err < 1e-12 && v.dist == from.dist, "looks from its side at the centre, same distance");
                 double sp[2];
                 expect(o, ss_camera_project(&v, C, sp) == 1 && near(sp[0], 200, 1e-6) && near(sp[1], 400, 1e-6), "the centre is in the middle of the screen");
                 {   // selection and the gizmo after the view: a tap in the middle picks the shank and projects back
                     P shank = cyl(0, 0, 0, 6, 80, 64);
                     double ro[3], rd[3], t = 0;
                     ss_camera_ray(&v, 200, 400, ro, rd);
                     expect(o, ss_mesh_pick(shank.get(), ro, rd, &t) >= 0, "a tap in the middle picks the bolt's shank");
                     double hit[3] = {ro[0] + rd[0] * t, ro[1] + rd[1] * t, ro[2] + rd[2] * t}, q[2];
                     expect(o, ss_camera_project(&v, hit, q) == 1 && near(q[0], 200, 1e-6) && near(q[1], 400, 1e-6), "the hit projects back under the finger");
                 }
                 double a[3]; ss_camera_position(&v, a);
                 ss_camera_orbit(&v, 30, 0, C);
                 expect(o, v.ortho == 0, "an orbit goes back to perspective");
                 double b[3]; ss_camera_position(&v, b);
                 const double la = std::sqrt((a[0] - C[0]) * (a[0] - C[0]) + (a[1] - C[1]) * (a[1] - C[1]) + (a[2] - C[2]) * (a[2] - C[2]));
                 double cs = 0; for (int k = 0; k < 3; ++k) cs += (a[k] - C[k]) * (b[k] - C[k]) / (la * v.dist);
                 expect(o, near(std::acos(std::min(1.0, cs)), 30 * 0.006, 1e-9), "the view stays free: an orbit after it turns evenly");
             }
             ss_camera v;
             expect(o, ss_camera_standard_view(&from, 99, C, &v) == 0, "unknown view refused");
             return o;
         }, false},
        // owner 2026-11-17: the six Change view sides are orthographic: no side face shows (a body's points one behind the
        // other along the view land on the same screen point), the GL matrices agree with picking, pinch zoom scales the
        // frustum about the fingers, nothing within 999 x dist in front or behind is clipped, and the size at the target
        // matches perspective (no jump when switching)
        {"view: orthographic sides (Top, Front, Right, Bottom): flat, picking = matrices, zoom, no clipping, same size", [] {
             Outcome o = checks();
             const double C[3] = {20, -5, 10};
             ss_camera from = start_view();
             for (int w : {SS_VIEW_TOP, SS_VIEW_FRONT, SS_VIEW_RIGHT, SS_VIEW_BOTTOM}) {
                 ss_camera v;
                 ss_camera_standard_view(&from, w, C, &v);
                 double e[3]; ss_camera_position(&v, e);
                 double dir[3]; for (int k = 0; k < 3; ++k) dir[k] = (e[k] - C[k]) / (v.dist * SS_ORTHO_BACK);
                 // a big box's near and far corners along the view: the same screen point (no side face)
                 const double p0[3] = {C[0] + 17, C[1] + 9, C[2] - 4};
                 double p1[3]; for (int k = 0; k < 3; ++k) p1[k] = p0[k] - dir[k] * 30;
                 double s0[2], s1[2];
                 expect(o, ss_camera_project(&v, p0, s0) && ss_camera_project(&v, p1, s1) && near(s0[0], s1[0], 1e-9) && near(s0[1], s1[1], 1e-9),
                        "points one behind the other along the view project to the same place");
                 // the GL matrices give the same screen point and depth within (-1, 1) for 500 x dist in front and behind
                 float V[16], Pm[16];
                 ss_camera_matrices(&v, V, Pm);
                 for (double off : {-500.0, 0.0, 500.0}) {
                     double w3[3]; for (int k = 0; k < 3; ++k) w3[k] = p0[k] + dir[k] * off * v.dist;
                     double eye[4] = {0, 0, 0, 0}, clip[4] = {0, 0, 0, 0};
                     for (int r = 0; r < 4; ++r) eye[r] = V[r] * w3[0] + V[4 + r] * w3[1] + V[8 + r] * w3[2] + V[12 + r];
                     for (int r = 0; r < 4; ++r) clip[r] = Pm[r] * eye[0] + Pm[4 + r] * eye[1] + Pm[8 + r] * eye[2] + Pm[12 + r] * eye[3];
                     const double sx = (clip[0] / clip[3] + 1) / 2 * v.width, sy = (1 - clip[1] / clip[3]) / 2 * v.height, z = clip[2] / clip[3];
                     expect(o, near(sx, s0[0], 1e-3) && near(sy, s0[1], 1e-3), "the GL matrices put it where picking does");
                     expect(o, z > -1 && z < 1, "not clipped 500 x dist in front of or behind the target");
                 }
                 // a tap picks the box under the finger and the hit projects back
                 P box = ss::suite::box(C[0] - 5, C[1] - 5, C[2] - 5, 10, 10, 10);
                 double ro[3], rd[3], t = 0;
                 ss_camera_ray(&v, 200, 400, ro, rd);
                 expect(o, ss_mesh_pick(box.get(), ro, rd, &t) >= 0, "a tap in the middle picks the box");
                 double hit[3] = {ro[0] + rd[0] * t, ro[1] + rd[1] * t, ro[2] + rd[2] * t}, q[2];
                 expect(o, ss_camera_project(&v, hit, q) && near(q[0], 200, 1e-6) && near(q[1], 400, 1e-6), "the hit projects back under the finger");
                 // the size at the target is the perspective one
                 expect(o, near(ss_camera_world_per_px(&v, p1), ss_camera_world_per_px(&from, nullptr), 1e-12), "same size as perspective at the target, everywhere");
                 // pinch zoom about the fingers scales the frustum and keeps the point under them
                 double held[3];
                 ss_camera z2 = v;
                 ss_camera_zoom_at(&z2, 120, 300, 0.5, nullptr, held);
                 double hs[2];
                 expect(o, z2.ortho > 0.5 && ss_camera_project(&z2, held, hs) && near(hs[0], 120, 1e-6) && near(hs[1], 300, 1e-6), "zoom keeps the point under the fingers");
                 expect(o, near(ss_camera_world_per_px(&z2, nullptr), ss_camera_world_per_px(&v, nullptr) * 0.5, 1e-12), "zoom halves the frustum");
             }
             return o;
         }, false},
        {"view: zoom and pan hold the point under the fingers", [] {
             Outcome o = checks();
             ss_camera c = start_view();
             double q[3];
             expect(o, ss_camera_zoom_at(&c, 300, 250, 0.5, nullptr, q) == 1, "zoom must find a point");
             expect_on_screen(o, c, q, 300, 250, 1e-6, "the zoom point after zooming in");
             expect(o, near(c.dist, 14, 1e-12), "zoom 0.5 halves the distance");
             ss_camera_zoom_at(&c, 300, 250, 3, q, nullptr);
             expect_on_screen(o, c, q, 300, 250, 1e-6, "the same point after zooming out");
             double p[3];
             ss_camera_point_under(&c, 80, 600, p);
             ss_camera_pan(&c, 35, -60, p);
             expect_on_screen(o, c, p, 115, 540, 1e-6, "a panned point follows the fingers");
             ss_camera tiny = start_view();
             for (int i = 0; i < 200; ++i) ss_camera_zoom_at(&tiny, 200, 400, 0.5, nullptr, nullptr);
             expect(o, tiny.dist >= 1e-6 * 0.999, "zoom in stops at a millionth");
             return o;
         }, false},
        {"view: look at plane and grid step", [] {
             Outcome o = checks();
             const ss_camera c = start_view();
             for (int k = SS_PLANE_TOP; k <= SS_PLANE_SIDE; ++k) {
                 ss_plane p;
                 ss_plane_principal(k, &p);
                 ss_camera v;
                 ss_camera_look_at_plane(&c, &p, nullptr, &v);
                 double pos[3];
                 ss_camera_position(&v, pos);
                 const double dir[3] = {(pos[0] - v.target[0]) / v.dist, (pos[1] - v.target[1]) / v.dist,
                                        (pos[2] - v.target[2]) / v.dist};
                 const double cosang = dir[0] * p.n[0] + dir[1] * p.n[1] + dir[2] * p.n[2];
                 // Top: the pitch limit (1.5 rad) leaves the view 0.07 rad off straight down, as in the web build
                 expect(o, cosang > std::cos(0.0709), "the camera must look straight at the plane from its front");
                 expect(o, v.target[0] == 0 && v.target[1] == 0 && v.target[2] == 0 && v.dist == 20,
                        "an empty plane is viewed at its origin from 20");
                 expect(o, std::fabs(v.yaw - c.yaw) <= kPi, "the turn must be the short way round");
             }
             ss_plane top;
             ss_plane_principal(SS_PLANE_TOP, &top);
             const double ext[4] = {10, 20, 50, 30};
             ss_camera v;
             ss_camera_look_at_plane(&c, &top, ext, &v);
             expect(o, v.target[0] == 30 && v.target[1] == 25 && near(v.dist, 40 * 1.9 / 0.5, 1e-9),
                    "a drawing is viewed at its middle from a distance that fits it");
             ss_camera g = start_view();
             expect(o, ss_grid_step(&g) == 1, "grid step 1 at the start view");
             g.dist = 2;
             expect(o, near(ss_grid_step(&g), 0.1, 1e-15), "grid step 0.1 close in");
             g.dist = 300;
             expect(o, ss_grid_step(&g) == 10, "grid step 10 far out");
             return o;
         }, false},
        {"view: look at plane from any view, every time", [] {
             // step 5.1b: picking a plane and "View plane" must face the plane from wherever the camera is
             Outcome o = checks();
             std::vector<ss_camera> starts;
             starts.push_back(start_view());
             ss_camera c = start_view();
             c.yaw = 37.3;  // after many turns one way
             c.pitch = -1.2;
             c.q[0] = c.q[1] = c.q[2] = c.q[3] = 0;  // the turn from yaw / pitch
             starts.push_back(c);
             c = start_view();
             c.yaw = -51.9;  // after many turns the other way
             c.q[0] = c.q[1] = c.q[2] = c.q[3] = 0;
             c.target[0] = 100, c.target[1] = -50, c.target[2] = 20;
             c.dist = 500;
             starts.push_back(c);
             for (int k = SS_PLANE_TOP; k <= SS_PLANE_SIDE; ++k) {
                 ss_plane p;
                 ss_plane_principal(k, &p);
                 ss_camera behind = start_view();  // looking at the back of the plane
                 ss_camera_look_at_plane(&behind, &p, nullptr, &behind);
                 behind.yaw += kPi;
                 behind.pitch = -behind.pitch;
                 behind.q[0] = behind.q[1] = behind.q[2] = behind.q[3] = 0;
                 std::vector<ss_camera> all = starts;
                 all.push_back(behind);
                 for (const ss_camera &from : all) {
                     ss_camera v;
                     ss_camera_look_at_plane(&from, &p, nullptr, &v);
                     double pos[3];
                     ss_camera_position(&v, pos);
                     double cosang = 0;
                     for (int i = 0; i < 3; ++i) cosang += (pos[i] - v.target[i]) / v.dist * p.n[i];
                     expect(o, cosang > std::cos(0.0709), "the camera must face the plane from its front");
                     expect(o, v.target[0] == 0 && v.target[1] == 0 && v.target[2] == 0 && v.dist == 20,
                            "an empty plane is viewed at its origin from 20");
                     expect(o, std::fabs(v.yaw - from.yaw) <= kPi + 1e-12, "the turn must be the short way round");
                     ss_camera again;  // pressing "View plane" again keeps the same view
                     ss_camera_look_at_plane(&v, &p, nullptr, &again);
                     expect(o, near(again.yaw, v.yaw, 1e-12) && again.pitch == v.pitch && again.dist == v.dist,
                            "looking at the plane twice must give the same view");
                 }
             }
             return o;
         }, false},
        // sketch lines, snapping and typed lengths (milestone 5, step 5.2)
        {"sketch: lines keep their ids", [] {
             Outcome o = checks();
             ss_sketch *s = ss_sketch_new();
             const int shape = ss_sketch_new_shape(s);
             const int a = ss_sketch_add_line(s, 0, 0, 10, 0, 0);
             const int b = ss_sketch_add_line(s, 10, 0, 10, 5, shape);
             const int c = ss_sketch_add_line(s, 10, 5, 0, 5, shape);
             expect(o, a > 0 && b > a && c > b && shape > 0, "ids are positive and increase");
             expect(o, ss_sketch_add_line(s, 3, 3, 3, 3, 0) == 0, "a line of zero length is refused");
             double l[4];
             expect(o, ss_sketch_line(s, b, l) == shape + 1 && l[0] == 10 && l[3] == 5, "a line reads back with its shape");
             expect(o, ss_sketch_set_line(s, b, 10, 0, 10, 8) == 1 && ss_sketch_line(s, b, l) && l[3] == 8, "set moves it");
             expect(o, ss_sketch_remove_line(s, a) == 1 && ss_sketch_remove_line(s, a) == 0, "remove once");
             expect(o, ss_sketch_line(s, a, l) == 0 && ss_sketch_line_count(s) == 2, "removed lines are gone");
             double all[12];
             expect(o, ss_sketch_lines(s, all, 2) == 2 && all[0] == b && all[6] == c && all[7] == shape, "lines in order");
             const int d = ss_sketch_add_line(s, 0, 0, 1, 1, 0);
             expect(o, d > c, "ids are never reused");
             ss_sketch_clear(s);
             expect(o, ss_sketch_line_count(s) == 0, "clear empties the sketch");
             ss_sketch_free(s);
             return o;
         }, false},
        {"sketch: grid snap step and rounding", [] {
             Outcome o = checks();
             const ss_camera c = start_view();
             expect(o, ss_snap_grid_step(ss_camera_world_per_px(&c, nullptr)) == 0.5, "0.5 mm at the start view");
             expect(o, ss_snap_grid_step(1) == 0.5 && ss_snap_grid_step(0) == 0.5, "never coarser than 0.5 mm");
             expect(o, near(ss_snap_grid_step(0.01), 0.2, 1e-15), "0.2 mm closer in (12 units = 0.12 mm)");
             expect(o, near(ss_snap_grid_step(0.005), 0.1, 1e-15), "0.1 mm (12 units = 0.06 mm)");
             expect(o, near(ss_snap_grid_step(0.001), 0.02, 1e-15), "0.02 mm (12 units = 0.012 mm)");
             expect(o, ss_snap_grid_round(1.26, 0.5) == 1.5 && ss_snap_grid_round(-0.74, 0.5) == -0.5, "rounds to the grid");
             expect(o, ss_snap_grid_round(0.3, 0.1) == 0.3 && ss_snap_grid_round(2.7, 0.1) == 2.7, "no float dust (0.30000000000000004)");
             return o;
         }, false},
        {"sketch: snap order like the web build", [] {
             Outcome o = checks();
             ss_sketch *s = ss_sketch_new();
             ss_sketch_add_line(s, 10, 0, 10, 10, 0);
             ss_sketch_add_line(s, 10.6, 10, 20, 10, 0);
             double q[2];
             const auto at = [&](double x, double y, int kind, double ex, double ey, const double *anchor,
                                 const double *start, double grid, const char *what) {
                 const int k = ss_sketch_snap(s, x, y, 1, grid, anchor, start, q);
                 expect(o, k == kind && q[0] == ex && q[1] == ey,
                        std::string(what) + ": kind " + std::to_string(k) + " at (" + std::to_string(q[0]) + ", " +
                            std::to_string(q[1]) + ")");
             };
             at(0.3, 0.2, SS_SNAP_ORIGIN, 0, 0, nullptr, nullptr, 0.5, "the origin");
             at(10.1, 9.8, SS_SNAP_ENDPOINT, 10, 10, nullptr, nullptr, 0.5, "the nearer of two endpoints");
             at(10.4, 10.1, SS_SNAP_ENDPOINT, 10.6, 10, nullptr, nullptr, 0.5, "the other one when it is nearer");
             const double start[2] = {5, 5}, at_end[2] = {10, 10};
             at(5.3, 5.2, SS_SNAP_START, 5, 5, nullptr, start, 0.5, "the chain's start point");
             at(9.8, 9.9, SS_SNAP_ENDPOINT, 10, 10, nullptr, at_end, 0.5, "an endpoint stays an endpoint");
             const double anchor[2] = {0, 5};
             at(30.3, 5.8, SS_SNAP_HORIZONTAL, 30.5, 5, anchor, nullptr, 0.5, "nearly horizontal: exactly, x on the grid");
             at(30.3, 5.8, SS_SNAP_HORIZONTAL, 30.3, 5, anchor, nullptr, 0, "horizontal without the grid");
             at(0.9, 25.2, SS_SNAP_VERTICAL, 0, 25, anchor, nullptr, 0.5, "nearly vertical: exactly");
             at(0.9, 5.4, SS_SNAP_GRID, 1, 5.5, anchor, nullptr, 0.5, "too short for horizontal: grid");
             at(30, 8, SS_SNAP_GRID, 30, 8, anchor, nullptr, 0.5, "a slope stays a slope");
             at(3.26, 7.74, SS_SNAP_GRID, 3.5, 7.5, nullptr, nullptr, 0.5, "the grid");
             at(3.26, 7.74, SS_SNAP_NONE, 3.26, 7.74, nullptr, nullptr, 0, "grid snap off: the point itself");
             ss_sketch_free(s);
             return o;
         }, false},
        {"sketch: typed lengths", [] {
             Outcome o = checks();
             const double a[2] = {1, 1}, b[2] = {4, 5};
             double e[2];
             expect(o, ss_line_with_length(a, b, 10, e) == 1 && near(e[0], 7, 1e-12) && near(e[1], 9, 1e-12),
                    "a 3-4-5 line typed to 10 keeps its start and direction");
             expect(o, ss_line_with_length(a, a, 10, e) == 0 && ss_line_with_length(a, b, 0, e) == 0 &&
                           ss_line_with_length(a, b, -2, e) == 0, "no length for a point, or 0 or less");
             const auto ok = [&](const char *t, double v) {
                 double x = -1;
                 expect(o, ss_parse_length(t, &x) == 1 && x == v, std::string("parse \"") + t + "\"");
             };
             const auto bad = [&](const char *t) {
                 double x = -1;
                 expect(o, ss_parse_length(t, &x) == 0, std::string("refuse \"") + t + "\"");
             };
             ok("25", 25);
             ok(" 25.5 mm", 25.5);
             ok("25,5", 25.5);
             ok(".5", 0.5);
             ok("12MM", 12);
             bad("0");
             bad("-3");
             bad("abc");
             bad("1e3");
             bad("1.2.3");
             bad("");
             bad("mm");
             bad(".");
             return o;
         }, false},
        // rectangles, exact circles and the full snap order (milestone 5, step 5.3)
        {"sketch: rectangles and circles keep their ids", [] {
             Outcome o = checks();
             ss_sketch *s = ss_sketch_new();
             int ids[4] = {};
             const int shape = ss_sketch_add_rect(s, 1, 2, 5, -1, ids);
             double l[4];
             expect(o, shape > 0 && ss_sketch_line_count(s) == 4, "a rectangle is 4 lines");
             const double corner[5][2] = {{1, 2}, {5, 2}, {5, -1}, {1, -1}, {1, 2}};  // web: a, (bx, ay), b, (ax, by)
             for (int k = 0; k < 4; ++k)
                 expect(o, ss_sketch_line(s, ids[k], l) == shape + 1 && l[0] == corner[k][0] && l[1] == corner[k][1] &&
                               l[2] == corner[k + 1][0] && l[3] == corner[k + 1][1],
                        "rectangle side " + std::to_string(k) + " in the web build's order, in one shape");
             expect(o, ss_sketch_add_rect(s, 1, 2, 1, 7, nullptr) == 0 && ss_sketch_add_rect(s, 1, 2, 6, 2, nullptr) == 0,
                    "no rectangle without width or height");
             const int c = ss_sketch_add_circle(s, 3, 4, 2.5, ss_sketch_new_shape(s));
             double cc[3];
             expect(o, c > ids[3] && ss_sketch_circle(s, c, cc) > 1 && cc[0] == 3 && cc[1] == 4 && cc[2] == 2.5,
                    "a circle gets the next id and reads back exactly");
             expect(o, ss_sketch_line(s, c, l) == 0 && ss_sketch_circle(s, ids[0], cc) == 0, "ids are not mixed up");
             expect(o, ss_sketch_add_circle(s, 0, 0, 0, 0) == 0 && ss_sketch_add_circle(s, 0, 0, -1, 0) == 0,
                    "no circle with radius 0 or less");
             expect(o, ss_sketch_set_circle(s, c, 3, 4, 6) == 1 && ss_sketch_circle(s, c, cc) && cc[2] == 6, "set radius");
             double all[10];
             expect(o, ss_sketch_circles(s, all, 2) == 1 && all[0] == c && all[4] == 6, "circles listed");
             expect(o, ss_sketch_remove_circle(s, c) == 1 && ss_sketch_remove_circle(s, c) == 0 &&
                           ss_sketch_circle_count(s) == 0, "remove once");
             ss_sketch_add_circle(s, 0, 0, 1, 0);
             ss_sketch_clear(s);
             expect(o, ss_sketch_line_count(s) == 0 && ss_sketch_circle_count(s) == 0, "clear empties lines and circles");
             ss_sketch_free(s);
             return o;
         }, false},
        {"sketch: midpoints, centres, intersections, edges", [] {
             Outcome o = checks();
             ss_sketch *s = ss_sketch_new();
             ss_sketch_add_line(s, 20, 0, 30, 0, 0);                  // midpoint (25, 0)
             ss_sketch_add_line(s, 40, -5, 40, 7, 0);                 // crosses the next one at (40, 0)
             ss_sketch_add_line(s, 35, 0, 47, 0, 0);
             ss_sketch_add_circle(s, 60, 0, 5, 1);                    // centre, quadrants (65, 0) ...
             ss_sketch_add_line(s, 50, 3, 70, 3, 0);                  // meets that circle at (56, 3) and (64, 3)
             ss_sketch_add_circle(s, 100, 0, 5, 2);                   // two circles meeting at (103, +-4)
             ss_sketch_add_circle(s, 106, 0, 5, 3);
             double q[2];
             const auto at = [&](double x, double y, int kind, double ex, double ey, const double *anchor,
                                 const double *start, const char *what) {
                 const int k = ss_sketch_snap(s, x, y, 1, 0.5, anchor, start, q);
                 expect(o, k == kind && near(q[0], ex, 1e-12) && near(q[1], ey, 1e-12),
                        std::string(what) + ": kind " + std::to_string(k) + " at (" + std::to_string(q[0]) + ", " +
                            std::to_string(q[1]) + ")");
             };
             at(25.2, 0.3, SS_SNAP_MIDPOINT, 25, 0, nullptr, nullptr, "a line's midpoint");
             at(40.2, 0.1, SS_SNAP_INTERSECTION, 40, 0, nullptr, nullptr, "two lines crossing");
             at(60.3, 0.2, SS_SNAP_CENTRE, 60, 0, nullptr, nullptr, "a circle's centre");
             at(65.2, -0.3, SS_SNAP_QUADRANT, 65, 0, nullptr, nullptr, "a circle's quadrant point");
             at(64.2, 3.3, SS_SNAP_INTERSECTION, 64, 3, nullptr, nullptr, "a line meeting a circle (exact)");
             at(103.3, 4.2, SS_SNAP_INTERSECTION, 103, 4, nullptr, nullptr, "two circles meeting (exact)");
             at(103.3, -3.6, SS_SNAP_INTERSECTION, 103, -4, nullptr, nullptr, "their other point");
             at(22.3, 0.4, SS_SNAP_EDGE, 22.3, 0, nullptr, nullptr, "on a line (no anchor)");
             const double a30 = -std::acos(-1.0) / 6, rim = 60 + 5.3 * std::cos(a30), rimy = 5.3 * std::sin(a30);
             at(rim, rimy, SS_SNAP_EDGE, 60 + 5 * std::cos(a30), 5 * std::sin(a30), nullptr, nullptr,
                "on a circle's rim");
             const double below[2] = {22, -10};
             at(22.5, 0.6, SS_SNAP_EDGE_X, 22 + 0.5 * 10 / 10.6, 0, below, nullptr, "where the stroke meets a line");
             const double start[2] = {25, 0.5};
             at(25.1, 0.2, SS_SNAP_START, 25, 0.5, nullptr, start, "the chain's start beats a midpoint (web)");
             // where the stroke meets a circle: on the rim and on the ray from the anchor
             const double from[2] = {60, -20};
             const int k = ss_sketch_snap(s, 62, -4.9, 1, 0.5, from, nullptr, q);
             const double cross = (62 - 60) * (q[1] + 20) - (-4.9 + 20) * (q[0] - 60);
             expect(o, k == SS_SNAP_EDGE_X && near(std::hypot(q[0] - 60, q[1]), 5, 1e-12) && near(cross, 0, 1e-9),
                    "where the stroke meets a circle: kind " + std::to_string(k));
             at(80.26, 20.74, SS_SNAP_GRID, 80.5, 20.5, nullptr, nullptr, "nothing near: the grid");
             ss_sketch_free(s);
             return o;
         }, false},
        {"sketch: snapping stays fast (400 lines, 60 circles)", [] {
             Outcome o = checks();
             ss_sketch *s = ss_sketch_new();
             for (int i = 0; i < 100; ++i) ss_sketch_add_rect(s, i * 3, 0, i * 3 + 2, 2 + i % 7, nullptr);  // 400 lines
             for (int i = 0; i < 60; ++i) ss_sketch_add_circle(s, i * 5, 20, 1 + i % 4, ss_sketch_new_shape(s));
             const int n = 2000;
             double q[2], sink = 0;
             const auto t0 = std::chrono::steady_clock::now();
             for (int i = 0; i < n; ++i) {
                 const double anchor[2] = {i * 0.15, -5};
                 ss_sketch_snap(s, i * 0.15, (i % 40) * 0.6, 1, 0.5, anchor, nullptr, q);
                 sink += q[0];
             }
             const double us = std::chrono::duration<double, std::micro>(std::chrono::steady_clock::now() - t0).count() / n;
             expect(o, sink == sink && us < 1000, "average " + std::to_string(us) + " us per snap (limit 1 ms)");
             ss_sketch_free(s);
             return o;
         }, false},
        {"sketch: typed circle sizes", [] {
             Outcome o = checks();
             const auto ok = [&](const char *t, double v) {
                 double x = -1;
                 expect(o, ss_parse_diameter(t, &x) == 1 && x == v, std::string("parse \"") + t + "\"");
             };
             ok("20", 20);
             ok("D 20", 20);
             ok("\xE2\x8C\x80 12.5 mm", 12.5);  // U+2300
             ok("\xC3\x98" "8", 8);              // U+00D8
             ok("R 10", 20);
             ok(" r2,5", 5);
             double x = -1;
             expect(o, ss_parse_diameter("R", &x) == 0 && ss_parse_diameter("R -2", &x) == 0 &&
                           ss_parse_diameter("0", &x) == 0 && ss_parse_diameter("X 5", &x) == 0,
                    "refuse \"R\", \"R -2\", \"0\", \"X 5\"");
             return o;
         }, false},
        {"sketch: typed rectangle sizes", [] {
             Outcome o = checks();
             const auto two = [&](const char *t, double ew, double eh) {
                 double w = -1, h = -1;
                 expect(o, ss_parse_size_pair(t, &w, &h) == 2 && w == ew && h == eh, std::string("parse \"") + t + "\"");
             };
             two("40 x 25", 40, 25);
             two("40x25 mm", 40, 25);
             two("40mm X 25mm", 40, 25);
             two("12,5*7.5", 12.5, 7.5);
             two("40 \xC3\x97 25", 40, 25);  // U+00D7
             double w = -1, h = -1;
             expect(o, ss_parse_size_pair("40", &w, &h) == 1 && w == 40 && h == -1, "one value: the side tapped");
             expect(o, ss_parse_size_pair("40 x", &w, &h) == 0 && ss_parse_size_pair("x 25", &w, &h) == 0 &&
                           ss_parse_size_pair("40 x 0", &w, &h) == 0 && ss_parse_size_pair("40 x -2", &w, &h) == 0 &&
                           ss_parse_size_pair("", &w, &h) == 0, "refuse \"40 x\", \"x 25\", \"40 x 0\", \"40 x -2\", \"\"");
             return o;
         }, false},
        {"regions: circle sides (facet error under 0.01 mm, 32..256)", [] {
             Outcome o = checks();
             for (const double r : {0.5, 2.0, 10.0, 50.0, 200.0}) {
                 const int n = ss_circle_segments(r);
                 expect(o, n >= 32 && n <= 256 && (n == 256 || r * (1 - std::cos(kPi / n)) < 0.01),
                        "r " + std::to_string(r) + ": " + std::to_string(n) + " sides");
             }
             expect(o, ss_circle_segments(0.5) == 32 && ss_circle_segments(1e4) == 256, "clamped to 32..256");
             return o;
         }, false},
        {"regions: rectangle, open polyline", [] {
             Outcome o = checks();
             ss_sketch *s = ss_sketch_new();
             ss_sketch_add_rect(s, 0, 0, 40, 25, nullptr);
             expect_areas(o, s, {1000}, 1e-12, "rectangle 40 x 25");
             ss_regions *r = ss_sketch_regions(s);
             double xy[16];
             expect(o, ss_region_loop_count(r, 0) == 1 && ss_region_loop(r, 0, 0, xy, 8) == 4, "one outline of 4 points");
             expect(o, ss_regions_at(r, 20, 12) == 0 && ss_regions_at(r, 50, 12) == -1, "hit test inside / outside");
             ss_regions_free(r);
             ss_sketch_clear(s);
             const int sh = ss_sketch_new_shape(s);
             ss_sketch_add_line(s, 0, 0, 10, 0, sh);
             ss_sketch_add_line(s, 10, 0, 10, 10, sh);
             ss_sketch_add_line(s, 10, 10, 0, 10, sh);
             expect_areas(o, s, {}, 0, "open polyline");
             ss_sketch_free(s);
             return o;
         }, false},
        {"regions: circle in a rectangle is a hole", [] {
             Outcome o = checks();
             ss_sketch *s = ss_sketch_new();
             ss_sketch_add_rect(s, 0, 0, 40, 30, nullptr);
             ss_sketch_add_circle(s, 20, 15, 10, ss_sketch_new_shape(s));
             expect_areas(o, s, {1200 - circle_area(10)}, 1e-9, "circle r10 in 40 x 30");
             ss_regions *r = ss_sketch_regions(s);
             expect(o, ss_region_loop_count(r, 0) == 2, "outline + 1 hole");
             expect(o, ss_regions_at(r, 20, 15) == -1 && ss_regions_at(r, 2, 2) == 0, "hit test: hole / ring");
             ss_regions_free(r);
             ss_sketch_free(s);
             return o;
         }, false},
        {"regions: overlapping and touching rectangles", [] {
             Outcome o = checks();
             ss_sketch *s = ss_sketch_new();
             ss_sketch_add_rect(s, 0, 0, 4, 4, nullptr);
             ss_sketch_add_rect(s, 2, 2, 6, 6, nullptr);
             expect_areas(o, s, {12, 4, 12}, 1e-9, "two overlapping");
             ss_sketch_clear(s);
             ss_sketch_add_rect(s, 0, 0, 10, 10, nullptr);
             ss_sketch_add_rect(s, 10, 0, 20, 10, nullptr);
             expect_areas(o, s, {100, 100}, 1e-9, "side to side");
             ss_sketch_clear(s);
             ss_sketch_add_rect(s, 0, 0, 10, 10, nullptr);
             ss_sketch_add_rect(s, 10, 10, 20, 20, nullptr);
             expect_areas(o, s, {100, 100}, 1e-9, "corner to corner");
             ss_sketch_clear(s);
             ss_sketch_add_rect(s, 0, 0, 10, 10, nullptr);
             ss_sketch_add_rect(s, 10, 2, 16, 12, nullptr);
             expect_areas(o, s, {100, 60}, 1e-9, "T-junction (part of a side shared)");
             ss_sketch_free(s);
             return o;
         }, false},
        {"regions: nesting, dangling lines", [] {
             Outcome o = checks();
             ss_sketch *s = ss_sketch_new();
             ss_sketch_add_rect(s, 0, 0, 40, 40, nullptr);
             ss_sketch_add_rect(s, 10, 10, 30, 30, nullptr);
             ss_sketch_add_circle(s, 20, 20, 5, ss_sketch_new_shape(s));
             expect_areas(o, s, {1200, circle_area(5)}, 1e-9, "rectangle / rectangle / circle");
             ss_sketch_clear(s);
             ss_sketch_add_rect(s, 0, 0, 40, 25, nullptr);
             ss_sketch_add_line(s, 40, 10, 60, 10, 0);  // outside spur
             ss_sketch_add_line(s, 0, 10, 15, 10, 0);   // inside spur
             ss_sketch_add_line(s, 15, 10, 15, 20, 0);  // ... with a bend
             ss_sketch_add_line(s, 50, 50, 60, 60, 0);  // loose
             expect_areas(o, s, {1000}, 1e-12, "dangling lines change nothing");
             ss_sketch_clear(s);
             ss_sketch_add_rect(s, 0, 0, 20, 20, nullptr);
             ss_sketch_add_rect(s, 2, 2, 7, 7, nullptr);
             ss_sketch_add_rect(s, 5, 5, 10, 10, nullptr);
             expect_areas(o, s, {354}, 1e-12, "overlapping rectangles inside a rectangle (web: their faces are holes)");
             ss_sketch_clear(s);
             ss_sketch_add_rect(s, 0, 0, 20, 20, nullptr);
             ss_sketch_add_rect(s, 5, 5, 15, 15, nullptr);
             ss_sketch_add_line(s, 0, 10, 5, 10, 0);  // bridge between them
             expect_areas(o, s, {300, 100}, 1e-12, "rectangle joined to an inner one by a line");
             ss_sketch_free(s);
             return o;
         }, false},
        {"regions: circles with lines and circles", [] {
             Outcome o = checks();
             const double pi = std::acos(-1.0);
             ss_sketch *s = ss_sketch_new();
             ss_sketch_add_circle(s, 0, 0, 10, ss_sketch_new_shape(s));
             ss_sketch_add_line(s, -20, 0, 20, 0, 0);
             expect_areas(o, s, {50 * pi, 50 * pi}, 3e-3, "chord across a circle");
             ss_sketch_clear(s);
             ss_sketch_add_circle(s, 0, 0, 10, ss_sketch_new_shape(s));
             ss_sketch_add_line(s, 0, 0, 10, 0, 0);
             ss_sketch_add_line(s, 0, 0, 0, 10, 0);
             expect_areas(o, s, {25 * pi, 75 * pi}, 3e-3, "lines from the centre ending on the circle");
             ss_sketch_clear(s);
             ss_sketch_add_circle(s, 0, 0, 10, ss_sketch_new_shape(s));
             ss_sketch_add_circle(s, 10, 0, 10, ss_sketch_new_shape(s));
             const double lens = 200 * std::acos(0.5) - 5 * std::sqrt(300.0);
             expect_areas(o, s, {100 * pi - lens, lens, 100 * pi - lens}, 3e-3, "two overlapping circles");
             ss_sketch_clear(s);
             ss_sketch_add_rect(s, -10, -10, 10, 10, nullptr);
             ss_sketch_add_circle(s, 0, 0, 10, ss_sketch_new_shape(s));
             const double corner = (400 - 100 * pi) / 4;
             expect_areas(o, s, {100 * pi, corner, corner, corner, corner}, 1e-2, "circle touching all 4 sides");
             ss_sketch_free(s);
             return o;
         }, false},
        {"regions: stay fast (400 lines, 60 circles)", [] {
             Outcome o = checks();
             ss_sketch *s = ss_sketch_new();
             for (int i = 0; i < 100; ++i) ss_sketch_add_rect(s, i * 3, 0, i * 3 + 2, 2 + i % 7, nullptr);
             for (int i = 0; i < 60; ++i) ss_sketch_add_circle(s, i * 5, 20, 1 + (i % 4) * 0.5, ss_sketch_new_shape(s));
             ss_sketch_add_line(s, -5, 20.5, 400, 20.5, 0);  // crosses every circle
             const auto t0 = std::chrono::steady_clock::now();
             ss_regions *r = ss_sketch_regions(s);
             const double ms = std::chrono::duration<double, std::milli>(std::chrono::steady_clock::now() - t0).count();
             const int n = ss_regions_count(r);
             ss_regions_free(r);
             expect(o, n == 100 + 120, std::to_string(n) + " regions (want 100 rectangles + 2 per circle)");
             expect(o, ms < 300, std::to_string(ms) + " ms (limit 300)");
             ss_sketch_free(s);
             return o;
         }, false},
        {"extrude: rectangle, rectangle with a hole, circle", [] {
             Outcome o = checks();
             ss_sketch *s = ss_sketch_new();
             ss_sketch_add_rect(s, 0, 0, 40, 25, nullptr);
             expect_volume(o, extrude(s, 0, SS_PLANE_TOP, 0, 10), 10000, 1e-9, "40 x 25 x 10");
             ss_sketch_clear(s);
             ss_sketch_add_rect(s, 0, 0, 40, 30, nullptr);
             ss_sketch_add_circle(s, 20, 15, 10, ss_sketch_new_shape(s));
             expect_volume(o, extrude(s, 0, SS_PLANE_TOP, 0, 5), (1200 - circle_area(10)) * 5, 1e-9, "plate with a hole");
             ss_sketch_clear(s);
             ss_sketch_add_circle(s, 0, 0, 10, ss_sketch_new_shape(s));
             expect_volume(o, extrude(s, 0, SS_PLANE_TOP, 0, 7), circle_area(10) * 7, 1e-9, "cylinder from a circle");
             expect(o, !extrude(s, 0, SS_PLANE_TOP, 3, 3), "no solid without height");
             ss_sketch_free(s);
             return o;
         }, false},
        {"extrude: on every plane, front, back and both ways", [] {
             Outcome o = checks();
             ss_sketch *s = ss_sketch_new();
             ss_sketch_add_rect(s, 1, 1, 11, 11, nullptr);
             for (int which : {SS_PLANE_TOP, SS_PLANE_FRONT, SS_PLANE_SIDE}) {
                 const std::string w = which == SS_PLANE_TOP ? "Top" : which == SS_PLANE_FRONT ? "Front" : "Side";
                 const P f = extrude(s, 0, which, 0, 4), b = extrude(s, 0, which, -4, 0), both = extrude(s, 0, which, -2, 2);
                 expect_volume(o, f, 400, 1e-9, w + " front");
                 expect(o, near(front_volume(f, which), 400, 1e-6), w + ": front extrusion lies in front of the plane");
                 expect(o, near(front_volume(b, which), 0, 1e-6), w + ": back extrusion lies behind the plane");
                 expect(o, near(front_volume(both, which), 200, 1e-6), w + ": both ways: half in front");
             }
             ss_sketch_free(s);
             return o;
         }, false},
        {"extrude: add to and cut through a plate", [] {
             Outcome o = checks();
             ss_sketch *s = ss_sketch_new();
             ss_sketch_add_rect(s, 0, 0, 40, 25, nullptr);
             const P plate = extrude(s, 0, SS_PLANE_TOP, 0, 10);
             ss_sketch_clear(s);
             ss_sketch_add_circle(s, 20, 12.5, 5, ss_sketch_new_shape(s));
             const P through = extrude(s, 0, SS_PLANE_TOP, -1, 11), boss = extrude(s, 0, SS_PLANE_TOP, 0, 20);
             const double c = circle_area(5);
             expect_volume(o, op(plate, through, SS_SUBTRACT), 10000 - c * 10, 1e-9, "hole through the plate");
             expect_volume(o, op(plate, boss, SS_UNION), 10000 + c * 10, 1e-9, "boss added to the plate");
             const P flush = extrude(s, 0, SS_PLANE_TOP, 0, 10);  // same plane, same height: faces on the same planes
             expect_volume(o, op(plate, flush, SS_SUBTRACT), 10000 - c * 10, 1e-9, "hole exactly as deep as the plate");
             expect_volume(o, op(plate, extrude(s, 0, SS_PLANE_TOP, 0, 4), SS_SUBTRACT), 10000 - c * 4, 1e-9,
                           "pocket 4 deep from the bottom");
             const P overlap = op(plate, through, SS_INTERSECT);
             expect(o, overlap && ss_mesh_volume(overlap.get()) > 0, "the cutter overlaps the plate");
             ss_sketch_free(s);
             return o;
         }, false},
        {"extrude: edges and speed", [] {
             Outcome o = checks();
             ss_sketch *s = ss_sketch_new();
             ss_sketch_add_rect(s, 0, 0, 40, 25, nullptr);
             const auto edges = [](const P &m) {
                 int n = 0;
                 float *e = m ? ss_mesh_edge_data(m.get(), 40, &n) : nullptr;
                 ss_free(e);
                 return n / 6;
             };
             const int nb = edges(extrude(s, 0, SS_PLANE_TOP, 0, 10));
             expect(o, nb == 12, "box: " + std::to_string(nb) + " edges, want 12");
             ss_sketch_clear(s);
             ss_sketch_add_circle(s, 0, 0, 10, ss_sketch_new_shape(s));
             const int nc = edges(extrude(s, 0, SS_PLANE_TOP, 0, 10));
             expect(o, nc == 2 * ss_circle_segments(10), "cylinder: " + std::to_string(nc) + " edges, want the two rims");
             ss_sketch_clear(s);
             ss_sketch_add_rect(s, 0, 0, 200, 200, nullptr);
             for (int i = 0; i < 40; ++i) ss_sketch_add_circle(s, 15 + (i % 8) * 24, 15 + (i / 8) * 40, 6, ss_sketch_new_shape(s));
             const auto t0 = std::chrono::steady_clock::now();
             const P m = extrude(s, 0, SS_PLANE_TOP, 0, 5);
             const double ms = std::chrono::duration<double, std::milli>(std::chrono::steady_clock::now() - t0).count();
             expect_volume(o, m, (40000 - 40 * circle_area(6)) * 5, 1e-9, "plate with 40 holes");
             expect(o, ms < 1000, "plate with 40 holes: regions + extrude " + std::to_string(ms) + " ms (limit 1 s, also on a phone)");
             ss_sketch_free(s);
             return o;
         }, false},
        {"edit: rectangle corner, side and typed length keep a rectangle", [] {
             Outcome o = checks();
             ss_sketch *s = ss_sketch_new();
             int ids[4];
             ss_sketch_add_rect(s, 0, 0, 40, 25, ids);
             double xy[8], out[4];
             expect(o, ss_sketch_rect_at(s, 40, 25, xy) == 1 && ss_sketch_rect_at(s, 20, 0, xy) == 0, "rect_at: corner / not a corner");
             ss_sketch_drag *d = ss_sketch_drag_point(s, 40, 25);
             expect(o, d && ss_sketch_drag_kind(d) == SS_DRAG_CORNER, "a corner drag");
             ss_sketch_drag_to(d, 50.04, 30.02, 0.5, 0, out);
             expect(o, line_is(s, ids[1], 50, 0, 50, 30) && line_is(s, ids[0], 0, 0, 50, 0), "corner to (50, 30), whole 0.1 mm");
             expect_areas(o, s, {1500}, 1e-12, "after the corner drag");
             ss_sketch_drag_to(d, -10, 10, 0.5, 0, out);  // across the opposite corner: the rectangle flips over
             expect(o, ss_sketch_rect_at(s, 0, 0, nullptr) == 1, "still a rectangle after flipping");
             expect_areas(o, s, {100}, 1e-12, "flipped to -10..0 x 0..10");
             ss_sketch_drag_free(d);
             ss_sketch_clear(s);
             ss_sketch_add_rect(s, 0, 0, 40, 25, ids);
             d = ss_sketch_drag_line(s, ids[1], 40, 12);
             expect(o, d && ss_sketch_drag_kind(d) == SS_DRAG_SIDE, "a side drag");
             ss_sketch_drag_to(d, 45.03, 99, 0.5, 0, out);
             expect(o, line_is(s, ids[1], 45, 0, 45, 25), "the side slides along its normal only, to x = 45");
             expect_areas(o, s, {1125}, 1e-12, "45 x 25");
             ss_sketch_drag_to(d, -100, 12, 0.5, 0, out);
             double l[4];
             ss_sketch_line(s, ids[1], l);
             expect(o, l[0] > 0 && l[0] < 0.1 && ss_sketch_rect_at(s, 0, 0, nullptr), "the side stops short of the opposite side");
             ss_sketch_drag_cancel(d);
             expect(o, line_is(s, ids[1], 40, 0, 40, 25), "cancel puts the side back");
             ss_sketch_drag_free(d);
             expect(o, ss_sketch_set_length(s, ids[0], 60) == 1 && line_is(s, ids[2], 60, 25, 0, 25), "bottom typed 60: the top follows");
             expect_areas(o, s, {1500}, 1e-12, "60 x 25");
             expect(o, ss_sketch_rect_at(s, 0, 0, nullptr) == 1, "still a rectangle after the typed length");
             ss_sketch_clear(s);
             const int a = ss_sketch_add_line(s, 0, 0, 10, 0, 0), b = ss_sketch_add_line(s, 10, 0, 10, 5, 0);
             expect(o, ss_sketch_set_length(s, a, 20) == 1 && line_is(s, a, 0, 0, 20, 0) && line_is(s, b, 20, 0, 10, 5),
                    "loose line typed 20: its start stays, the joined line follows its end");
             expect(o, ss_sketch_set_length(s, a, 0) == 0 && ss_sketch_set_length(s, 999, 5) == 0, "refuse 0 and a missing line");
             ss_sketch_free(s);
             return o;
         }, false},
        {"edit: points and lines move, joined lines follow, snapping", [] {
             Outcome o = checks();
             ss_sketch *s = ss_sketch_new();
             const int sh = ss_sketch_new_shape(s);
             ss_sketch_add_line(s, 0, 0, 10, 0, sh);
             ss_sketch_add_line(s, 10, 0, 0, 10, sh);
             ss_sketch_add_line(s, 0, 10, 0, 0, sh);
             double out[4];
             ss_sketch_add_line(s, 30, 30, 40, 30, 0);  // another shape's line to snap to
             expect(o, !ss_sketch_drag_point(s, 5, 5), "no point drag away from the line ends");
             ss_sketch_drag *d = ss_sketch_drag_point(s, 10, 0);
             expect(o, d && ss_sketch_drag_kind(d) == SS_DRAG_POINT, "a point drag (a triangle is no rectangle)");
             ss_sketch_drag_to(d, 20.1, 0.1, 0.5, 0.5, out);
             expect(o, out[0] == 20 && out[1] == 0, "the point on the grid at (20, 0)");
             expect_areas(o, s, {100}, 1e-12, "triangle after the point drag");
             const int k = ss_sketch_drag_to(d, 30.2, 29.9, 0.5, 0.5, out);
             expect(o, k == SS_SNAP_ENDPOINT && out[0] == 30 && out[1] == 30, "snaps to another line's end before the grid");
             ss_sketch_drag_cancel(d);
             expect_areas(o, s, {50}, 1e-12, "cancel: the triangle as it was");
             ss_sketch_drag_free(d);
             d = ss_sketch_drag_point(s, 10, 0);
             ss_sketch_drag_to(d, 0.1, 0.1, 0.5, 0, out);  // onto its neighbour: the line between them shrinks to nothing
             expect(o, out[0] == 0 && out[1] == 0, "snaps to the corner at (0, 0)");
             ss_sketch_drag_free(d);
             expect(o, ss_sketch_line_count(s) == 3, "the shrunk line is dropped when the drag ends (2 + the loose line)");
             ss_sketch_clear(s);
             const int a = ss_sketch_add_line(s, 0, 0, 10, 0, 0), b = ss_sketch_add_line(s, 10, 0, 10, 10, 0);
             d = ss_sketch_drag_line(s, a, 5, 0);
             expect(o, d && ss_sketch_drag_kind(d) == SS_DRAG_LINE, "a line drag");
             ss_sketch_drag_to(d, 5.04, 3.02, 0.5, 0.5, out);
             expect(o, line_is(s, a, 0, 3, 10, 3) && line_is(s, b, 10, 3, 10, 10), "moved by (0, 3) in 0.1 mm, the joined line follows");
             ss_sketch_drag_to(d, 15, 0, 0.5, 0.5, out);
             expect(o, line_is(s, a, 10, 0, 20, 0) && line_is(s, b, 20, 0, 10, 10), "moved onto its own end: both ends move together");
             ss_sketch_drag_free(d);
             ss_sketch_free(s);
             return o;
         }, false},
        {"edit: circles, delete point, delete shape", [] {
             Outcome o = checks();
             ss_sketch *s = ss_sketch_new();
             const int c = ss_sketch_add_circle(s, 5, 5, 3, ss_sketch_new_shape(s));
             double out[4], cc[3];
             ss_sketch_drag *d = ss_sketch_drag_circle(s, c, 0);
             expect(o, d && ss_sketch_drag_kind(d) == SS_DRAG_CENTRE, "a centre drag");
             ss_sketch_drag_to(d, 20.2, 0.1, 0.5, 0.5, out);
             ss_sketch_drag_free(d);
             ss_sketch_circle(s, c, cc);
             expect(o, cc[0] == 20 && cc[1] == 0 && cc[2] == 3, "the circle moved to (20, 0), radius kept");
             d = ss_sketch_drag_circle(s, c, 1);
             ss_sketch_drag_to(d, 24.04, 0, 0.5, 0.5, out);
             ss_sketch_drag_free(d);
             ss_sketch_circle(s, c, cc);
             expect(o, cc[0] == 20 && cc[1] == 0 && near(cc[2], 4, 1e-12), "radius 4 in 0.1 mm steps, centre kept");
             ss_sketch_clear(s);
             const int sh = ss_sketch_new_shape(s);
             ss_sketch_add_line(s, 0, 0, 10, 0, sh);
             ss_sketch_add_line(s, 10, 0, 0, 10, sh);
             ss_sketch_add_line(s, 0, 10, 0, 0, sh);
             expect(o, ss_sketch_delete_point(s, 10, 0) == 2 && ss_sketch_line_count(s) == 1, "delete point removes its 2 lines");
             ss_sketch_clear(s);
             ss_sketch_add_rect(s, 0, 0, 40, 30, nullptr);
             ss_sketch_add_circle(s, 20, 15, 10, ss_sketch_new_shape(s));
             ss_regions *r = ss_sketch_regions(s);
             expect(o, ss_sketch_delete_loop(s, r, 0, 1) == 1 && ss_sketch_circle_count(s) == 0, "delete the hole: the circle goes");
             ss_regions_free(r);
             expect_areas(o, s, {1200}, 1e-12, "the plate without its hole");
             r = ss_sketch_regions(s);
             expect(o, ss_sketch_delete_loop(s, r, 0, 0) == 4 && ss_sketch_line_count(s) == 0, "delete the outline: 4 lines");
             ss_regions_free(r);
             ss_sketch_add_rect(s, 0, 0, 40, 30, nullptr);
             ss_sketch_add_circle(s, 20, 15, 10, ss_sketch_new_shape(s));
             r = ss_sketch_regions(s);
             expect(o, ss_sketch_delete_loop(s, r, 0, 0) == 4 && ss_sketch_circle_count(s) == 1, "delete the outline: the hole stays");
             ss_regions_free(r);
             expect_areas(o, s, {circle_area(10)}, 1e-9, "the circle is a region of its own now");
             ss_sketch_clear(s);
             ss_sketch_add_rect(s, 0, 0, 10, 10, nullptr);
             ss_sketch_add_rect(s, 10, 0, 20, 10, nullptr);
             r = ss_sketch_regions(s);
             const int left = ss_regions_at(r, 5, 5);
             expect(o, ss_sketch_delete_loop(s, r, left, 0) == 3, "side by side: the shared side stays (3 removed)");
             ss_regions_free(r);
             expect_areas(o, s, {100}, 1e-12, "the right square stays closed");
             ss_sketch_free(s);
             return o;
         }, false},
        {"face: pick a flat face, its frame and outline", [] {
             Outcome o = checks();
             // the face's loops: count, then per loop n and n x,y pairs; area > 0 counter-clockwise
             const auto face = [](const P &m, const double org[3], const double dir[3], ss_plane *pl) {
                 std::vector<double> out;
                 const int t = m ? ss_mesh_ray_hit(m.get(), org, dir, nullptr) : -1;
                 const int need = t < 0 ? 0 : ss_mesh_flat_face(m.get(), t, pl, nullptr, 0);
                 if (need > 0) {
                     out.resize(need);
                     ss_mesh_flat_face(m.get(), t, pl, out.data(), need);
                 }
                 return out;
             };
             const auto areas = [](const std::vector<double> &l, std::vector<int> &sizes) {
                 std::vector<double> a;
                 for (int k = 0, at = 1; !l.empty() && k < int(l[0]); ++k) {
                     const int n = int(l[at]);
                     double s2 = 0;
                     for (int i = 0; i < n; ++i) {
                         const int j = (i + 1) % n;
                         s2 += l[at + 1 + 2 * i] * l[at + 2 + 2 * j] - l[at + 1 + 2 * j] * l[at + 2 + 2 * i];
                     }
                     a.push_back(s2 / 2);
                     sizes.push_back(n);
                     at += 1 + 2 * n;
                 }
                 return a;
             };
             const double down[3] = {0, 0, -1}, north[3] = {0, 1, 0};
             const P b = box(0, 0, 0, 40, 25, 10);
             double t = 0;
             const double above[3] = {10, 10, 50};
             expect(o, ss_mesh_ray_hit(b.get(), above, down, &t) >= 0 && near(t, 40, 1e-9), "ray hits the box top 40 below");
             ss_plane pl;
             std::vector<int> n;
             std::vector<double> a = areas(face(b, above, down, &pl), n);
             expect(o, a.size() == 1 && near(a[0], 1000, 1e-9) && n[0] == 4, "box top: one outline of 4 corners, 1000 mm2");
             expect(o, near(pl.n[2], 1, 1e-12) && near(pl.origin[2], 10, 1e-12) && near(pl.u[0], 1, 1e-12) && near(pl.v[1], 1, 1e-12),
                    "box top: n = +Z, origin on the top, u = +X, v = +Y (as the Top plane; the web faceFrame has u = -Y)");
             const double front[3] = {20, -50, 5};
             n.clear();
             a = areas(face(b, front, north, &pl), n);
             expect(o, a.size() == 1 && near(a[0], 400, 1e-9) && near(pl.n[1], -1, 1e-12) && near(pl.v[2], 1, 1e-12),
                    "box front: 400 mm2, n = -Y, u = Z x n, v up");
             // a plate with a hole (a boolean result): outline counter-clockwise, hole clockwise, straight-on points dropped
             ss_sketch *s = ss_sketch_new();
             ss_sketch_add_circle(s, 20, 12.5, 5, ss_sketch_new_shape(s));
             const P plate = op(b, extrude(s, 0, SS_PLANE_TOP, -1, 11), SS_SUBTRACT);
             n.clear();
             a = areas(face(plate, above, down, &pl), n);
             expect(o, a.size() == 2 && near(a[0] + a[1], 1000 - circle_area(5), 1e-9) && std::min(a[0], a[1]) < 0 &&
                       (a[0] > 0 ? n[0] : n[1]) == 4, "plate top: outline (4 corners) and a clockwise hole");
             // two boxes joined: one top face, its outline 4 corners
             const P joined = op(box(0, 0, 0, 20, 20, 10), box(10, 0, 0, 20, 20, 10), SS_UNION);
             n.clear();
             a = areas(face(joined, above, down, &pl), n);
             expect(o, a.size() == 1 && near(a[0], 600, 1e-9) && n[0] == 4, "joined boxes: one top face, 600 mm2, 4 corners");
             // round things: the side of a cylinder and a sphere are curved, the cylinder's top is flat
             const P c = cyl(0, 0, 0, 10, 20, 64);
             const double side[3] = {0, -50, 10}, top[3] = {0, 0, 50};
             expect(o, face(c, side, north, nullptr).empty(), "cylinder side: curved, no flat face");
             n.clear();
             a = areas(face(c, top, down, &pl), n);
             expect(o, a.size() == 1 && n[0] == 64 && near(pl.n[2], 1, 1e-12), "cylinder top: flat, 64 corners");
             expect(o, face(sph(0, 0, 0, 10, 32, 16), top, down, nullptr).empty(), "sphere: curved");
             const double miss[3] = {100, 100, 50};
             expect(o, ss_mesh_ray_hit(b.get(), miss, down, nullptr) < 0, "a ray past the box misses");
             ss_sketch_free(s);
             return o;
         }, false},
        {"face: snapping to its edges, corners, centre; the origin", [] {
             Outcome o = checks();
             ss_sketch *s = ss_sketch_new();
             const double loops[] = {1, 4, 0, 0, 40, 0, 40, 25, 0, 25};
             ss_sketch_set_face(s, loops, 10);
             double q[2];
             const auto snap = [&](double x, double y) { return ss_sketch_snap(s, x, y, 1, 0.5, nullptr, nullptr, q); };
             expect(o, snap(39.6, 8) == SS_SNAP_EDGE && near(q[0], 40, 1e-12) && near(q[1], 8, 1e-12), "near an edge: on it");
             expect(o, snap(39.8, 24.7) == SS_SNAP_ENDPOINT && near(q[0], 40, 1e-12) && near(q[1], 25, 1e-12), "a corner");
             expect(o, snap(20.3, 0.4) == SS_SNAP_MIDPOINT && near(q[0], 20, 1e-12) && near(q[1], 0, 1e-12), "an edge's middle");
             expect(o, snap(20.2, 12.2) == SS_SNAP_FACE_CENTRE && near(q[0], 20, 1e-12) && near(q[1], 12.5, 1e-12), "the face centre");
             const double a[2] = {30, 3};
             expect(o, ss_sketch_snap(s, 33, 0.6, 1, 0.5, a, nullptr, q) == SS_SNAP_EDGE_X && near(q[1], 0, 1e-12) &&
                       near(q[0], 33.75, 1e-9), "a stroke from (30, 3) lands where it meets the edge");
             const double org[2] = {5, 5};
             ss_sketch_set_origin(s, org);
             expect(o, snap(5.3, 5.2) == SS_SNAP_ORIGIN && near(q[0], 5, 1e-12), "the world origin where it lies on the plane");
             ss_sketch_set_origin(s, nullptr);
             expect(o, snap(5.3, 5.2) == SS_SNAP_GRID, "origin not on the plane: no origin snap");
             expect(o, ss_sketch_line_count(s) == 0, "face edges are not sketch lines");
             ss_sketch_add_line(s, 10, 30, 10, 20, 0);
             expect(o, ss_sketch_snap(s, 0.2, 0.3, 1, 0.5, nullptr, nullptr, q) == SS_SNAP_ENDPOINT, "face corners still snap");
             ss_sketch_set_face(s, nullptr, 0);
             expect(o, snap(39.6, 8) == SS_SNAP_GRID, "no face: no face snaps");
             ss_sketch_free(s);
             return o;
         }, false},
        {"face: lines across a face split it; extrude adds and cuts", [] {
             Outcome o = checks();
             ss_sketch *s = ss_sketch_new();
             const double loops[] = {1, 4, 0, 0, 40, 0, 40, 25, 0, 25};
             ss_sketch_set_face(s, loops, 10);
             expect_areas(o, s, {}, 1e-12, "the face alone is no region");
             ss_sketch_add_line(s, 15, 5, 15, 20, 0);
             expect_areas(o, s, {}, 1e-12, "a line not reaching the edges splits nothing");
             ss_sketch_clear(s);
             ss_sketch_add_line(s, 15, 0, 15, 25, 0);
             expect_areas(o, s, {375, 625}, 1e-9, "a line from edge to edge: two pieces");
             ss_sketch_add_line(s, 15, 10, 40, 10, 0);
             expect_areas(o, s, {375, 250, 375}, 1e-9, "and a second one: three pieces");
             ss_sketch_clear(s);
             ss_sketch_add_rect(s, 10, 5, 20, 15, nullptr);
             expect_areas(o, s, {100}, 1e-9, "a rectangle on the face: only the rectangle (its own region)");
             ss_sketch_clear(s);
             const double holed[] = {2, 4, 0, 0, 40, 0, 40, 25, 0, 25, 4, 18, 10, 18, 14, 22, 14, 22, 10};
             ss_sketch_set_face(s, holed, 19);
             ss_sketch_add_line(s, 30, 0, 30, 25, 0);
             expect_areas(o, s, {250, 734}, 1e-9, "a face with a hole, split beside the hole");

             // on a real face: the top of a box, split by a line at x = 30, the piece pulled out (add) and pushed in (cut)
             const P b = box(0, 0, 0, 40, 25, 10);
             const double org[3] = {35, 10, 50}, down[3] = {0, 0, -1};
             ss_plane pl;
             const int tri = ss_mesh_ray_hit(b.get(), org, down, nullptr);
             const int need = ss_mesh_flat_face(b.get(), tri, &pl, nullptr, 0);
             std::vector<double> fl(std::max(need, 1));
             ss_mesh_flat_face(b.get(), tri, &pl, fl.data(), need);
             ss_sketch_clear(s);
             ss_sketch_set_face(s, fl.data(), need);
             const auto uv = [&](double x, double y, double z, double out[2]) {
                 const double d[3] = {x - pl.origin[0], y - pl.origin[1], z - pl.origin[2]};
                 out[0] = d[0] * pl.u[0] + d[1] * pl.u[1] + d[2] * pl.u[2];
                 out[1] = d[0] * pl.v[0] + d[1] * pl.v[1] + d[2] * pl.v[2];
             };
             double e0[2], e1[2];
             uv(30, 0, 10, e0);
             uv(30, 25, 10, e1);
             ss_sketch_add_line(s, e0[0], e0[1], e1[0], e1[1], 0);
             ss_regions *r = ss_sketch_regions(s);
             int piece = -1;
             for (int i = 0; i < ss_regions_count(r); ++i)
                 if (near(ss_region_area(r, i), 250, 1e-9)) piece = i;
             expect(o, ss_regions_count(r) == 2 && piece >= 0, "the box top split in two at x = 30");
             const P out = own(ss_extrude_region(r, piece, &pl, 0, 5)), in = own(ss_extrude_region(r, piece, &pl, -4, 0));
             ss_regions_free(r);
             expect_volume(o, op(b, out, SS_UNION), 10000 + 250 * 5, 1e-9, "pulled out 5: added to the box");
             expect_volume(o, op(b, in, SS_SUBTRACT), 10000 - 250 * 4, 1e-9, "pushed in 4: cut into the box");
             const P ix = op(b, out, SS_INTERSECT);
             expect(o, !ix || ss_mesh_volume(ix.get()) < 1e-9, "pulled out: it only touches the box (Auto adds, not cuts)");
             ss_sketch_free(s);
             return o;
         }, false},
        {"edit: Horizontal and Vertical keep the length and the side", [] {
             Outcome o = checks();
             ss_sketch *s = ss_sketch_new();
             const double L = std::sqrt(101.0);
             // a is joined to nothing, b to the next line: it turns about b, so the next line stays (step 5.8b)
             const int a = ss_sketch_add_line(s, 0, 0, 10, 1, 0), b = ss_sketch_add_line(s, 10, 1, 10, 10, 0);
             expect(o, ss_sketch_level(s, a, 0) == SS_LEVEL_DONE && line_is(s, a, 10 - L, 1, 10, 1) && line_is(s, b, 10, 1, 10, 10),
                    "Horizontal about the joined end: same length, the joined line unchanged");
             expect(o, ss_sketch_level(s, a, 0) == SS_LEVEL_ALREADY && line_is(s, a, 10 - L, 1, 10, 1), "Horizontal again: no change");
             expect(o, ss_sketch_level(s, a, 1) == SS_LEVEL_DONE && line_is(s, a, 10, 1 + L, 10, 1), "Vertical: up (side + when y was the same)");
             const int c = ss_sketch_add_line(s, 20, 0, 17, -4, 0);
             expect(o, ss_sketch_level(s, c, 1) == SS_LEVEL_DONE && line_is(s, c, 20, 0, 20, -5), "a loose line turns about a, keeps the side (down)");
             expect(o, ss_sketch_level(s, c, 0) == SS_LEVEL_DONE && line_is(s, c, 20, 0, 25, 0), "then Horizontal: + side when x is the same");
             const int d = ss_sketch_add_line(s, 30, 0, 33, 4, 0), e = ss_sketch_add_line(s, 33, 4, 40, 4, 0);
             ss_sketch_add_line(s, 30, 0, 30, -9, 0);
             expect(o, ss_sketch_level(s, d, 1) == SS_LEVEL_DONE && line_is(s, d, 30, 0, 30, 5) && line_is(s, e, 30, 5, 40, 4),
                    "both ends joined: about a, the line at b follows");
             ss_sketch_clear(s);
             int ids[4];
             ss_sketch_add_rect(s, 0, 0, 40, 25, ids);
             expect(o, ss_sketch_level(s, ids[0], 1) == SS_LEVEL_RECT && ss_sketch_level(s, ids[0], 0) == SS_LEVEL_ALREADY &&
                    ss_sketch_level(s, ids[1], 1) == SS_LEVEL_ALREADY, "a rectangle side: already level, the other way refused");
             expect(o, ss_sketch_rect_at(s, 0, 0, nullptr) == 1 && line_is(s, ids[0], 0, 0, 40, 0), "the rectangle is unchanged");
             expect(o, ss_sketch_level(s, 999, 0) == SS_LEVEL_NONE && ss_sketch_level(nullptr, 1, 0) == SS_LEVEL_NONE, "no such line");
             ss_sketch_clear(s);
             const int f = ss_sketch_add_line(s, 0, 0, 10, 0, 0), g = ss_sketch_add_line(s, 10, 0, 20, 5, 0);
             expect(o, ss_sketch_set_angle(s, f, 90) == SS_LEVEL_DONE && line_is(s, f, 0, 0, 6.123233995736766e-16, 10) &&
                    line_is(s, g, 6.123233995736766e-16, 10, 20, 5), "angle 90: keeps its start and length, the joined line follows");
             double l[4];
             ss_sketch_set_angle(s, f, -30);
             expect(o, ss_sketch_line(s, f, l) && near(l[2], 10 * std::cos(kPiTest / 6), 1e-12) && near(l[3], -5, 1e-12),
                    "angle -30: below the x axis");
             expect(o, ss_sketch_set_angle(s, f, -30) == SS_LEVEL_ALREADY && ss_sketch_set_angle(s, 999, 10) == SS_LEVEL_NONE,
                    "the same angle again; no such line");
             ss_sketch_add_rect(s, 50, 0, 90, 25, ids);
             expect(o, ss_sketch_set_angle(s, ids[0], 45) == SS_LEVEL_RECT, "a rectangle side keeps its direction");
             ss_sketch_free(s);
             return o;
         }, false},
        {"2D view: Horizontal is horizontal on screen on every plane (faces, offset planes)", [] {
             Outcome o = checks();
             // the planes: Top / Front / Side; the faces of a box; a face sloped 20 degrees (n.z = 0.94, where the web
             // faceFrame switches to X); offset planes of the top face, the slope and the Top plane
             std::vector<std::pair<std::string, ss_plane>> planes;
             for (int k = SS_PLANE_TOP; k <= SS_PLANE_SIDE; ++k) {
                 ss_plane p;
                 ss_plane_principal(k, &p);
                 planes.push_back({std::string("plane ") + "TFS"[k], p});
             }
             const P b = box(0, 0, 0, 40, 25, 10);
             const auto face_at = [&](const P &m, double ox, double oy, double oz, double dx, double dy, double dz) {
                 const double org[3] = {ox, oy, oz}, dir[3] = {dx, dy, dz};
                 ss_plane pl{};
                 const int t = ss_mesh_ray_hit(m.get(), org, dir, nullptr);
                 const int ok = t >= 0 ? ss_mesh_flat_face(m.get(), t, &pl, nullptr, 0) : 0;
                 return std::make_pair(ok > 0, pl);
             };
             const double rays[6][6] = {{20, 12, 50, 0, 0, -1}, {20, 12, -50, 0, 0, 1}, {20, -50, 5, 0, 1, 0},
                                        {20, 80, 5, 0, -1, 0}, {-50, 12, 5, 1, 0, 0}, {90, 12, 5, -1, 0, 0}};
             const char *names[6] = {"top face", "bottom face", "front face", "back face", "left face", "right face"};
             for (int i = 0; i < 6; ++i) {
                 const auto f = face_at(b, rays[i][0], rays[i][1], rays[i][2], rays[i][3], rays[i][4], rays[i][5]);
                 expect(o, f.first, std::string(names[i]) + " found");
                 if (f.first) planes.push_back({names[i], f.second});
             }
             ss_sketch *w = ss_sketch_new();  // the slope: a triangle on Front extruded 25 deep
             const double rise = 40 * std::tan(20 * kPiTest / 180);
             ss_sketch_add_line(w, 0, 0, 40, 0, 0);
             ss_sketch_add_line(w, 40, 0, 40, rise, 0);
             ss_sketch_add_line(w, 40, rise, 0, 0, 0);
             const P wedge = extrude(w, 0, SS_PLANE_FRONT, -25, 0);
             ss_sketch_free(w);
             const auto slope = face_at(wedge, 30, 12, 50, 0, 0, -1);
             expect(o, slope.first && near(slope.second.n[2], std::cos(20 * kPiTest / 180), 1e-9), "the slope: n.z = cos 20");
             if (slope.first) planes.push_back({"sloped face", slope.second});
             const auto offset = [](ss_plane p, double d) {
                 for (int k = 0; k < 3; ++k) p.origin[k] += p.n[k] * d;
                 return p;
             };
             const size_t top_face = 3, sloped = planes.size() - 1;
             planes.push_back({"offset 11.2 of the top face", offset(planes[top_face].second, 11.2)});
             planes.push_back({"offset -5 of the slope", offset(planes[sloped].second, -5)});
             planes.push_back({"offset 22 of the Top plane", offset(planes[0].second, 22)});
             const ss_camera c = start_view();
             const double ext[4] = {-20, -20, 20, 20};
             for (const auto &[name, p] : planes) {
                 ss_camera v;
                 ss_camera_look_at_plane(&c, &p, ext, &v);
                 // the screen angle of line id (degrees, 0 = to the right, 90 = up), and its length on the plane
                 const auto screen = [&](ss_sketch *s, int id, double &len) {
                     double l[4], wa[3], wb[3], sa[2], sb[2];
                     ss_sketch_line(s, id, l);
                     len = std::hypot(l[2] - l[0], l[3] - l[1]);
                     ss_plane_to_world(&p, l[0], l[1], 0, wa);
                     ss_plane_to_world(&p, l[2], l[3], 0, wb);
                     ss_camera_project(&v, wa, sa);
                     ss_camera_project(&v, wb, sb);
                     return std::atan2(-(sb[1] - sa[1]), sb[0] - sa[0]) * 180 / kPiTest;
                 };
                 ss_sketch *s = ss_sketch_new();
                 const int h = ss_sketch_add_line(s, -10, -7, 12, 9, 0), vt = ss_sketch_add_line(s, 8, -12, -6, 11, 0);
                 const double L0 = std::hypot(22, 16), L1 = std::hypot(14, 23);
                 ss_sketch_level(s, h, 0);
                 ss_sketch_level(s, vt, 1);
                 double lh = 0, lv = 0;
                 const double ah = screen(s, h, lh), av = screen(s, vt, lv);
                 const double off_h = std::min(std::fabs(ah), 180 - std::fabs(ah)), off_v = std::fabs(90 - std::fabs(av));
                 expect(o, off_h < 1.5 && near(lh, L0, 1e-12), name + ": Horizontal is horizontal on screen (" +
                                                                std::to_string(ah) + " deg), length kept");
                 expect(o, off_v < 1.5 && near(lv, L1, 1e-12), name + ": Vertical is vertical on screen (" +
                                                                std::to_string(av) + " deg), length kept");
                 ss_sketch_set_angle(s, h, 30);
                 double la = 0;
                 const double a30 = screen(s, h, la);
                 expect(o, std::fabs(a30 - 30) < 3 && near(la, L0, 1e-12), name + ": angle 30 shows about 30 deg (" +
                                                                         std::to_string(a30) + "), length kept");
                 ss_sketch_free(s);
             }
             return o;
         }, false},
        {"extrude: how far it goes before it enters a body (cut preview)", [] {
             Outcome o = checks();
             ss_sketch *s = ss_sketch_new();
             ss_sketch_add_rect(s, 5, 5, 15, 15, nullptr);
             const P up = extrude(s, 0, SS_PLANE_TOP, 0, 100), down = extrude(s, 0, SS_PLANE_TOP, -100, 0);
             const double org[3] = {0, 0, 0}, nz[3] = {0, 0, 1}, mz[3] = {0, 0, -1};
             double r = -1;
             const P above = box(0, 0, 10, 40, 25, 10), below = box(0, 0, -30, 40, 25, 10), across = box(0, 0, -5, 40, 25, 10);
             expect(o, ss_overlap_reach(above.get(), up.get(), org, nz, &r) == 1 && near(r, 10, 1e-9), "a body 10 above: reach 10");
             expect(o, ss_overlap_reach(above.get(), down.get(), org, mz, &r) == 0, "going down it never meets the body above");
             expect(o, ss_overlap_reach(below.get(), down.get(), org, mz, &r) == 1 && near(r, 20, 1e-9), "a body 20 below: reach 20");
             expect(o, ss_overlap_reach(across.get(), up.get(), org, nz, &r) == 1 && near(r, 0, 1e-9), "the plane inside a body: reach 0");
             const P beside = box(100, 100, 0, 10, 10, 50);
             expect(o, ss_overlap_reach(beside.get(), up.get(), org, nz, &r) == 0, "a body beside: no reach");
             const P plate = box(0, 0, -100, 40, 25, 100);  // its top is the sketch plane: the prism up only touches it
             expect(o, ss_overlap_reach(plate.get(), up.get(), org, nz, &r) == 0, "only touching (on a face, outward): no reach");
             expect(o, ss_overlap_reach(plate.get(), down.get(), org, mz, &r) == 1 && near(r, 0, 1e-9), "into the face: reach 0");
             expect(o, ss_overlap_reach(nullptr, up.get(), org, nz, &r) == -1 && ss_last_error_code() == SS_ERR_ARGS, "missing body");
             ss_sketch_free(s);
             return o;
         }, false},
        {"test part: plate with holes and a boss (step 5.8)", [] {
             Outcome o = checks();
             // the phone session: an 80 x 50 x 8 plate on Top, five holes cut through it (Auto: the extrusion goes into
             // the plate), a round boss pulled up from its top face (Auto on a face: it touches only, so it adds)
             ss_sketch *s = ss_sketch_new();
             ss_sketch_add_rect(s, 0, 0, 80, 50, nullptr);
             P part = extrude(s, 0, SS_PLANE_TOP, 0, 8);
             ss_sketch_clear(s);
             const double holes[5][3] = {{10, 10, 5}, {70, 10, 5}, {10, 40, 5}, {70, 40, 5}, {40, 25, 8}};
             double cut = 0;
             for (const auto &h : holes) {
                 ss_sketch_add_circle(s, h[0], h[1], h[2], ss_sketch_new_shape(s));
                 cut += circle_area(h[2]) * 8;
             }
             ss_regions *r = ss_sketch_regions(s);
             expect(o, ss_regions_count(r) == 5, "five hole regions");
             ss_plane top;
             ss_plane_principal(SS_PLANE_TOP, &top);
             const double org[3] = {0, 0, 0}, nz[3] = {0, 0, 1}, mz[3] = {0, 0, -1};
             for (int i = 0; i < ss_regions_count(r); ++i) {
                 const P lng = own(ss_extrude_region(r, i, &top, 0, 100));
                 double reach = -1;
                 expect(o, ss_overlap_reach(part.get(), lng.get(), org, nz, &reach) == 1 && near(reach, 0, 1e-9),
                        "hole " + std::to_string(i) + ": starts inside the plate, so the preview is red from the start");
                 part = op(part, own(ss_extrude_region(r, i, &top, 0, 8)), SS_SUBTRACT);
             }
             ss_regions_free(r);
             expect_volume(o, part, 32000 - cut, 1e-9, "plate minus five holes");
             ss_sketch_clear(s);
             ss_sketch_add_circle(s, 25, 25, 6, ss_sketch_new_shape(s));
             ss_plane face = top;
             face.origin[2] = 8;  // the plate's top face
             r = ss_sketch_regions(s);
             const P up = own(ss_extrude_region(r, 0, &face, 0, 100)), down = own(ss_extrude_region(r, 0, &face, -100, 0));
             const double on[3] = {0, 0, 8};
             double reach = -1;
             expect(o, ss_overlap_reach(part.get(), up.get(), on, nz, &reach) == 0, "boss outward: only touches, the preview shows the body colour");
             expect(o, ss_overlap_reach(part.get(), down.get(), on, mz, &reach) == 1 && near(reach, 0, 1e-9), "inward it would cut (red)");
             part = op(part, own(ss_extrude_region(r, 0, &face, 0, 5)), SS_UNION);
             ss_regions_free(r);
             expect(o, part && ss_mesh_is_solid(part.get()) == 1, "the part is one closed solid");
             expect_volume(o, part, 32000 - cut + circle_area(6) * 5, 1e-9, "plus a boss 12 across, 5 high");
             ss_sketch_free(s);
             return o;
         }, false},
        {"undo: sketch copies and shared meshes (step 6.1)", [] {
             Outcome o = checks();
             ss_sketch *s = ss_sketch_new();
             int ids[4];
             ss_sketch_add_rect(s, 0, 0, 40, 25, ids);
             ss_sketch_add_circle(s, 20, 12, 5, ss_sketch_new_shape(s));
             ss_sketch_add_line(s, 50, 0, 60, 5, 0);
             const double loops[] = {1, 4, 0, 0, 80, 0, 80, 50, 0, 50};
             ss_sketch_set_face(s, loops, 10);
             const double uv[2] = {3, 4};
             ss_sketch_set_origin(s, uv);
             ss_sketch *c = ss_sketch_clone(s);
             expect(o, c && ss_sketch_same(s, c) && ss_sketch_line_count(c) == 5 && ss_sketch_circle_count(c) == 1,
                    "the copy is the same: 5 lines, 1 circle, face and origin");
             expect_areas(o, c, {1000 - circle_area(5)}, 1e-9, "the copy has the same region (the circle is its hole)");
             ss_sketch_set_length(s, ids[0], 60);
             expect(o, !ss_sketch_same(s, c) && line_is(c, ids[0], 0, 0, 40, 0), "editing the original leaves the copy as it was");
             const unsigned v0 = ss_sketch_version(s), v1 = ss_sketch_version(c);
             ss_sketch_assign(s, c);
             expect(o, ss_sketch_same(s, c) && line_is(s, ids[0], 0, 0, 40, 0) && ss_sketch_version(s) > std::max(v0, v1),
                    "assign brings it back, with a newer version (cached regions are redone)");
             const int next = ss_sketch_add_line(s, 0, 30, 10, 30, 0), next2 = ss_sketch_add_line(c, 0, 30, 10, 30, 0);
             expect(o, next == next2 && next > ids[3], "new ids go on from the copy's ids (no id is used twice)");
             ss_sketch *e = ss_sketch_new();
             expect(o, !ss_sketch_same(s, e) && ss_sketch_same(nullptr, nullptr) && !ss_sketch_same(s, nullptr) &&
                    !ss_sketch_clone(nullptr), "an empty sketch differs; NULL handling");
             ss_sketch_free(e);
             ss_sketch_free(c);
             ss_sketch_free(s);
             // meshes held by the model and by undo steps: freed only when the last holder lets go
             ss_mesh *m = ss_box(0, 0, 0, 2, 2, 2);
             expect(o, ss_mesh_holders(m) == 1 && ss_mesh_retain(m) == m && ss_mesh_holders(m) == 2, "a new mesh has one holder; retain adds one");
             std::vector<ss_mesh *> steps;
             for (int k = 0; k < 200; ++k) steps.push_back(ss_mesh_retain(m));  // 200 undo steps hold it
             ss_mesh_free(m);  // the model lets go
             ss_mesh_free(m);
             expect(o, ss_mesh_holders(m) == 200 && near(ss_mesh_volume(m), 8, 1e-12), "still alive while undo steps hold it");
             const P b = box(1, 1, 1, 2, 2, 2);
             ss_mesh *u = ss_boolean(m, b.get(), SS_UNION);
             expect(o, u && near(ss_mesh_volume(u), 15, 1e-9), "and still usable in a boolean");
             ss_mesh_free(u);
             for (int k = 0; k < 199; ++k) ss_mesh_free(steps[k]);
             expect(o, ss_mesh_holders(m) == 1, "one holder left after 199 steps are dropped");
             ss_mesh_free(steps[199]);  // the last one: deleted (a leak checker would see it)
             return o;
         }, false},
        {"faces: box 6 faces 12 edges, cylinder 3 faces 2 rim edges (step 6.2)", [] {
             Outcome o = checks();
             const P b = box(0, 0, 0, 40, 25, 10);
             expect(o, ss_mesh_face_count(b.get()) == 6, "box: 6 faces");
             expect(o, ss_mesh_chain_count(b.get()) == 12, "box: 12 edges to pick");
             int n = 0;
             float *lines = ss_mesh_feature_edges(b.get(), &n);
             ss_free(lines);
             expect(o, n == 12 * 6, "box: 12 edges drawn");
             expect(o, near(ss_mesh_area(b.get()), 3300, 1e-9), "box: surface area 3300 mm2");
             const double above[3] = {20, 12.5, 50}, down[3] = {0, 0, -1};
             const int top = face_hit(b, above, down);
             double info[8] = {};
             expect(o, top >= 0 && ss_mesh_face_info(b.get(), top, info) && near(info[0], 1000, 1e-9) && info[7] == 1 &&
                       near(info[3], 10, 1e-9) && near(info[1], 20, 1e-9) && near(info[6], 1, 1e-12),
                    "box top: 1000 mm2, flat, centre (20, 12.5, 10), normal +Z");
             expect(o, !ss_mesh_face_cylinder(b.get(), top, info), "box top: not round");
             const P c = cyl(0, 0, 0, 5, 10, 32);
             expect(o, ss_mesh_face_count(c.get()) == 3, "cylinder: 3 faces (the wall is one face)");
             expect(o, ss_mesh_chain_count(c.get()) == 2, "cylinder: 2 rim edges");
             for (int i = 0; i < ss_mesh_chain_count(c.get()); ++i) {
                 int ci[3];
                 const auto pts = chain_pts(c, i, ci);
                 expect(o, ci[2] == 1 && pts.size() == 32 * 3, "cylinder rim: closed, 32 points");
             }
             const double side[3] = {50, 0, 5}, west[3] = {-1, 0, 0};
             const int wall = face_hit(c, side, west);
             double cy[8] = {};
             expect(o, wall >= 0 && ss_mesh_face_cylinder(c.get(), wall, cy) && near(cy[0], 5, 1e-9) && cy[7] == 0 &&
                       near(std::fabs(cy[6]), 1, 1e-9) && near(cy[3], 5, 1e-9), "cylinder wall: R 5, axis Z, centre half way, not a hole");
             const double chord = 2 * 5 * std::sin(kPiTest / 32), cap = prism(5, 1, 32);
             expect(o, near(face_area(c, wall), 32 * chord * 10, 1e-9), "cylinder wall area: 32 facets");
             expect(o, near(ss_mesh_area(c.get()), 32 * chord * 10 + 2 * cap, 1e-9), "cylinder surface area");
             return o;
         }, false},
        {"faces: box with a hole, extruded plate (step 6.2)", [] {
             Outcome o = checks();
             const P b = op(box(0, 0, 0, 40, 25, 10), cyl(20, 12.5, -1, 5, 12, 32), SS_SUBTRACT);
             expect(o, ss_mesh_face_count(b.get()) == 7, "box with a hole: 7 faces");
             expect(o, ss_mesh_chain_count(b.get()) == 14, "box with a hole: 14 edges (12 + 2 rims)");
             expect(o, round_faces(b).size() == 1 && near(round_faces(b)[0].first, 5, 1e-9) && round_faces(b)[0].second,
                    "the hole: one round face, R 5, a hole");
             const double above[3] = {2, 2, 50}, down[3] = {0, 0, -1};
             const int top = face_hit(b, above, down);
             // the top's area: 1000 less the hole's 32-gon, read from the rim on the top
             double hole = 0;
             for (int i = 0; i < ss_mesh_chain_count(b.get()); ++i) {
                 int ci[3];
                 const auto p = chain_pts(b, i, ci);
                 if (!ci[2] || (ci[0] != top && ci[1] != top)) continue;
                 for (size_t k = 0; k < p.size() / 3; ++k) {
                     const size_t j = (k + 1) % (p.size() / 3);
                     hole += (p[3 * k] * p[3 * j + 1] - p[3 * j] * p[3 * k + 1]) / 2;
                 }
             }
             expect(o, near(std::fabs(hole), prism(5, 1, 32), 1e-9) && near(face_area(b, top), 1000 - std::fabs(hole), 1e-9),
                    "the top: 1000 mm2 less the hole");
             // the test part of step 5.8: plate 80 x 50 x 8, five holes, a boss of R 6, 5 high
             ss_sketch *s = ss_sketch_new();
             ss_sketch_add_rect(s, 0, 0, 80, 50, nullptr);
             P part = extrude(s, 0, SS_PLANE_TOP, 0, 8);
             ss_sketch_clear(s);
             for (const auto &h : {std::array<double, 3>{10, 10, 5}, {70, 10, 5}, {10, 40, 5}, {70, 40, 5}, {40, 25, 8}})
                 ss_sketch_add_circle(s, h[0], h[1], h[2], ss_sketch_new_shape(s));
             ss_plane top_plane;
             ss_plane_principal(SS_PLANE_TOP, &top_plane);
             ss_regions *r = ss_sketch_regions(s);
             for (int i = 0; i < ss_regions_count(r); ++i) part = op(part, own(ss_extrude_region(r, i, &top_plane, 0, 8)), SS_SUBTRACT);
             ss_regions_free(r);
             ss_sketch_clear(s);
             ss_sketch_add_circle(s, 25, 25, 6, ss_sketch_new_shape(s));
             ss_plane face = top_plane;
             face.origin[2] = 8;
             r = ss_sketch_regions(s);
             part = op(part, own(ss_extrude_region(r, 0, &face, 0, 5)), SS_UNION);
             ss_regions_free(r);
             ss_sketch_free(s);
             expect(o, ss_mesh_face_count(part.get()) == 13, "plate: 13 faces (6 + 5 hole walls + boss wall and top), got " +
                    std::to_string(ss_mesh_face_count(part.get())));
             expect(o, ss_mesh_chain_count(part.get()) == 24, "plate: 24 edges (12 + 10 hole rims + 2 boss rims), got " +
                    std::to_string(ss_mesh_chain_count(part.get())));
             const auto round = round_faces(part);
             bool radii = round.size() == 6;
             const double want[6][2] = {{5, 1}, {5, 1}, {5, 1}, {5, 1}, {6, 0}, {8, 1}};
             for (size_t i = 0; radii && i < 6; ++i) radii = near(round[i].first, want[i][0], 1e-6) && round[i].second == (want[i][1] > 0);
             expect(o, radii, "plate: holes R 5 (4) and R 8, boss R 6 (not a hole)");
             double sum = 0;
             for (int f = 0; f < ss_mesh_face_count(part.get()); ++f) sum += face_area(part, f);
             expect(o, near(sum, ss_mesh_area(part.get()), 1e-9 * sum), "plate: the faces' areas add up to the body's");
             return o;
         }, false},
        {"faces: a sliver along an edge is no face and no edge (step 6.2, v27)", [] {
             Outcome o = checks();
             // a 10 mm cube whose top has a needle triangle (1e-6 mm wide) along its front edge, as booleans leave them
             const P m = raw_mesh({{0, 0, 0}, {10, 0, 0}, {10, 10, 0}, {0, 10, 0}, {0, 0, 10}, {10, 0, 10}, {10, 10, 10},
                                   {0, 10, 10}, {5, 1e-6, 10}},
                                  {{0, 2, 1}, {0, 3, 2}, {4, 5, 8}, {4, 8, 7}, {8, 5, 6}, {8, 6, 7}, {0, 1, 5}, {0, 5, 4},
                                   {3, 7, 6}, {3, 6, 2}, {0, 4, 7}, {0, 7, 3}, {1, 2, 6}, {1, 6, 5}});
             expect(o, ss_mesh_is_solid(m.get()) == 1, "the hand-made cube is closed");
             expect(o, ss_mesh_face_count(m.get()) == 6, "6 faces, the needle is none of its own; got " +
                    std::to_string(ss_mesh_face_count(m.get())));
             expect(o, ss_mesh_chain_count(m.get()) == 12, "12 edges, none extra; got " + std::to_string(ss_mesh_chain_count(m.get())));
             const double above[3] = {5, 5, 50}, down[3] = {0, 0, -1};
             expect(o, near(face_area(m, face_hit(m, above, down)), 100, 1e-4), "the top is still one 100 mm2 face");
             // the old rule (flat face by plane) agrees: the needle is part of the top
             const int t = ss_mesh_pick(m.get(), above, down, nullptr);
             expect(o, t >= 0 && ss_mesh_flat_face(m.get(), t, nullptr, nullptr, 0) > 0, "the top is a flat face for sketching");
             return o;
         }, false},
        {"faces: long triangles of a big face, edge pick (step 6.2, v27 box test)", [] {
             Outcome o = checks();
             const P b = box(0, 0, 0, 40, 25, 10);
             const double above[3] = {20, 12.5, 50}, down[3] = {0, 0, -1}, mid[3] = {20, 12.5, 10};
             const int top = face_hit(b, above, down);
             // the top is two long triangles: every corner is over 23 mm from the middle, yet both pass through it
             int near_tris[4];
             const int found = ss_mesh_face_tris_near(b.get(), top, mid, 1, near_tris, 4);
             expect(o, found == 2, "both top triangles are found near the middle by their box (corners all far away)");
             // edge pick: a tap 6 px off the middle of the long top-front edge picks it (15 px, as the web build)
             const ss_camera c = start_view();
             const double edge_mid[3] = {20, 0, 10};
             double s[2];
             expect(o, ss_camera_project(&c, edge_mid, s) == 1, "the edge is in view");
             double d = -1, q[3] = {};
             const int e = ss_mesh_edge_at(b.get(), &c, s[0], s[1] + 6, 15, -1, &d, q);
             int ci[3] = {-1, -1, -1};
             if (e >= 0) chain_pts(b, e, ci);
             const double front_pt[3] = {20, -50, 5}, north[3] = {0, 1, 0};
             const int front = face_hit(b, front_pt, north);
             expect(o, e >= 0 && ((ci[0] == top && ci[1] == front) || (ci[1] == top && ci[0] == front)),
                    "the tap picks the top-front edge");
             expect(o, near(d, ss_mesh_chain_screen_dist(b.get(), &c, e, s[0], s[1] + 6), 1e-9) && d <= 6 + 1e-6 &&
                       near(q[1], 0, 1e-9) && near(q[2], 10, 1e-9), "its screen distance and the point on it");
             expect(o, ss_mesh_edge_at(b.get(), &c, s[0], s[1] + 40, 15, -1, nullptr, nullptr) < 0 ||
                       ss_mesh_edge_at(b.get(), &c, s[0], s[1] + 40, 15, -1, nullptr, nullptr) != e, "40 px off: not that edge");
             // the bottom-back edge is behind the box: hidden by the surface the ray meets first
             const double back[3] = {20, 25, 0};
             expect(o, ss_camera_project(&c, back, s) == 1, "the back edge projects");
             double ro[3], rd[3], hit = -1;
             ss_camera_ray(&c, s[0], s[1], ro, rd);
             expect(o, ss_mesh_pick(b.get(), ro, rd, &hit) >= 0, "the ray meets the box in front of the back edge");
             const int hidden = ss_mesh_edge_at(b.get(), &c, s[0], s[1], 3, hit, nullptr, q);
             expect(o, hidden < 0 || !near(q[1], 25, 1e-6) || !near(q[2], 0, 1e-6), "the hidden back edge is not picked");
             return o;
         }, false},
        {"faces: picking stays fast (over 20,000 triangles)", [] {
             Outcome o = checks();
             // a 120 x 120 x 10 plate with 100 holes of 64 sides
             std::vector<P> holes;
             for (int i = 0; i < 10; ++i)
                 for (int j = 0; j < 10; ++j) holes.push_back(cyl(10 + 11 * i, 10 + 11 * j, -1, 3, 12, 64));
             while (holes.size() > 1) {
                 std::vector<P> next;
                 for (size_t k = 0; k + 1 < holes.size(); k += 2) next.push_back(op(holes[k], holes[k + 1], SS_UNION));
                 if (holes.size() % 2) next.push_back(std::move(holes.back()));
                 holes = std::move(next);
             }
             const P plate = op(box(0, 0, 0, 120, 120, 10), holes[0], SS_SUBTRACT);
             const int tris = plate ? ss_mesh_triangle_count(plate.get()) : 0;
             expect(o, tris > 20000, "over 20,000 triangles, got " + std::to_string(tris));
             const auto t0 = std::chrono::steady_clock::now();
             const int faces = ss_mesh_face_count(plate.get());
             const double build_ms = std::chrono::duration<double, std::milli>(std::chrono::steady_clock::now() - t0).count();
             expect(o, faces == 106 && ss_mesh_chain_count(plate.get()) == 212, "106 faces, 212 edges; got " +
                    std::to_string(faces) + ", " + std::to_string(ss_mesh_chain_count(plate.get())));
             expect(o, build_ms < 2000, "faces and edges worked out in under 2 s, took " + std::to_string(build_ms) + " ms");
             ss_camera c = start_view();
             c.target[0] = 60, c.target[1] = 60, c.target[2] = 5, c.dist = 260;
             const int picks = 40;
             const auto t1 = std::chrono::steady_clock::now();
             int hits = 0, edges = 0;
             for (int k = 0; k < picks; ++k) {  // a tap: the surface under the finger, then an edge within 8 px of it
                 const double x = 40 + 320.0 * (k % 8) / 7, y = 200 + 400.0 * (k / 8) / 4;
                 double ro[3], rd[3], hit = -1;
                 ss_camera_ray(&c, x, y, ro, rd);
                 if (ss_mesh_pick(plate.get(), ro, rd, &hit) >= 0) ++hits;
                 if (ss_mesh_edge_at(plate.get(), &c, x, y, hit >= 0 ? 8 : 15, hit, nullptr, nullptr) >= 0) ++edges;
             }
             const double pick_ms = std::chrono::duration<double, std::milli>(std::chrono::steady_clock::now() - t1).count() / picks;
             expect(o, hits > picks / 2, "most taps land on the plate");
             expect(o, pick_ms < 5, "a pick (face and edge) under 5 ms, took " + std::to_string(pick_ms) + " ms");
             o.v = pick_ms;  // shown in the log
             return o;
         }, false},
        {"move: moved and turned bodies (step 6.3)", [] {
             Outcome o = checks();
             const P b = box(0, 0, 0, 40, 25, 10);
             const double down[3] = {0, 0, -1};
             // a move is exact
             double T[16] = {1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1, 0, 12.5, -3, 7, 1};
             const P moved = own(ss_mesh_transform(b.get(), T));
             expect(o, moved && ss_mesh_volume(moved.get()) == 10000 && ss_mesh_is_solid(moved.get()) == 1, "moved: volume exactly 10000, closed");
             double hit = -1;
             const double above_moved[3] = {12.5 + 39.9, -3 + 0.1, 50};
             expect(o, moved && ss_mesh_pick(moved.get(), above_moved, down, &hit) >= 0 && near(hit, 50 - 17, 1e-12), "moved: the top is at z 17, the corner at (52.5, -3)");
             expect(o, ss_mesh_volume(b.get()) == 10000 && ss_mesh_holders(b.get()) == 1, "the original is unchanged (a copy leaves it)");
             // a quarter turn about Z through the origin is exact: x in [-25, 0], y in [0, 40]
             const double z[3] = {0, 0, 1}, origin[3] = {0, 0, 0};
             double R[16];
             ss_mat_rotation(z, 90, origin, R);
             const P turned = own(ss_mesh_transform(b.get(), R));
             expect(o, turned && ss_mesh_volume(turned.get()) == 10000 && ss_mesh_is_solid(turned.get()) == 1, "turned 90 degrees: volume exactly 10000");
             const double in_turned[3] = {-24.9, 39.9, 50}, out_turned[3] = {0.1, 20, 50};
             expect(o, turned && ss_mesh_pick(turned.get(), in_turned, down, &hit) >= 0 && hit == 40 &&
                       ss_mesh_pick(turned.get(), out_turned, down, nullptr) < 0, "turned: corner (-25, 40), nothing at x > 0");
             // a turn about a moved pivot keeps the pivot and the volume
             const P c = cyl(10, 10, 0, 5, 20, 64);
             const double ax[3] = {1, 0.5, 0.25}, pivot[3] = {10, 10, 20};
             double Rp[16], q[3];
             ss_mat_rotation(ax, 33, pivot, Rp);
             ss_mat_apply(Rp, pivot, q);
             expect(o, near(q[0], 10, 1e-12) && near(q[1], 10, 1e-12) && near(q[2], 20, 1e-12), "the pivot stays where it is");
             const P ct = own(ss_mesh_transform(c.get(), Rp));
             expect(o, ct && near(ss_mesh_volume(ct.get()), ss_mesh_volume(c.get()), 1e-9 * ss_mesh_volume(c.get())) && ss_mesh_is_solid(ct.get()) == 1,
                    "a cylinder turned 33 degrees about a pivot on its top: volume kept, closed");
             // a mirror keeps the volume and faces outward; a flattening matrix is refused
             const double Mx[16] = {-1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1};
             const P mir = own(ss_mesh_transform(b.get(), Mx));
             expect(o, mir && ss_mesh_volume(mir.get()) == 10000 && ss_mesh_is_solid(mir.get()) == 1, "mirrored: volume 10000, outward");
             const double flat[16] = {1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 0, 0, 0, 0, 0, 1};
             expect(o, !ss_mesh_transform(b.get(), flat), "a flattening matrix gives no body");
             // a moved body still booleans: cut a hole where it is now
             const P plate = op(moved, cyl(32.5, 9.5, 0, 4, 30, 64), SS_SUBTRACT);
             expect_volume(o, plate, 10000 - prism(4, 10, 64), 1e-9, "the moved body with a hole cut through it");
             return o;
         }, false},
        {"move: snap points, Translate, Mirror, Duplicate (step 6.4)", [] {
             Outcome o = checks();
             const auto snaps = [](const P &m) {
                 std::vector<double> v(3 * ss_mesh_snap_points(m.get(), nullptr, 0));
                 ss_mesh_snap_points(m.get(), v.data(), static_cast<int>(v.size() / 3));
                 return v;
             };
             const auto has = [](const std::vector<double> &v, double x, double y, double z) {
                 for (size_t i = 0; i < v.size(); i += 3)
                     if (v[i] == x && v[i + 1] == y && v[i + 2] == z) return true;
                 return false;
             };
             // a box: 8 corners, 12 edge middles, 6 face centres and its middle
             const P b = box(0, 0, 0, 40, 25, 10);
             const auto s = snaps(b);
             expect(o, s.size() == 27 * 3, "box: 27 snap points, got " + std::to_string(s.size() / 3));
             expect(o, has(s, 40, 25, 10) && has(s, 20, 0, 0) && has(s, 20, 12.5, 10) && has(s, 0, 12.5, 5) && has(s, 20, 12.5, 5),
                    "box: corner (40, 25, 10), edge middle (20, 0, 0), top centre, side centre, middle");
             // Translate point to point: a 10 mm cube from its corner (0, 0, 0) onto the top corner (30, 20, 10) of another
             const P a = box(0, 0, 0, 10, 10, 10), c = box(20, 10, 0, 10, 10, 10);
             const auto sa = snaps(a), sc = snaps(c);
             expect(o, has(sa, 0, 0, 0) && has(sc, 30, 20, 10), "start and end are snap points");
             const double T[16] = {1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1, 0, 30 - 0, 20 - 0, 10 - 0, 1};
             const P moved = own(ss_mesh_transform(a.get(), T));
             const auto sm = snaps(moved);
             expect(o, moved && has(sm, 30, 20, 10) && has(sm, 40, 30, 20) && ss_mesh_volume(moved.get()) == 1000,
                    "translated: its corner exactly on the other's, volume 1000");
             expect_volume(o, op(moved, c, SS_UNION), 2000, 0, "stacked on the corner: they only touch, union 2000");
             // Mirror (web: across the YZ plane, x -> -x): a plate with an off-centre hole
             const P plate = op(box(5, 0, 0, 40, 25, 10), cyl(15, 8, -1, 4, 12, 64), SS_SUBTRACT);
             const double Mx[16] = {-1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1};
             const P mir = own(ss_mesh_transform(plate.get(), Mx));
             expect(o, mir && near(ss_mesh_volume(mir.get()), ss_mesh_volume(plate.get()), 1e-12 * ss_mesh_volume(plate.get())) &&
                       ss_mesh_is_solid(mir.get()) == 1, "mirrored: volume kept, closed and facing outward");
             const auto smir = snaps(mir);
             expect(o, has(smir, -45, 25, 10) && has(smir, -5, 0, 0) && round_faces(mir).size() == 1 &&
                       near(round_faces(mir)[0].first, 4, 1e-9) && round_faces(mir)[0].second, "mirrored corners exact, the hole still R 4 and a hole");
             const double down[3] = {0, 0, -1}, at_hole[3] = {-15, 8, 50}, at_plate[3] = {-35, 8, 50};
             expect(o, mir && ss_mesh_pick(mir.get(), at_hole, down, nullptr) < 0 && ss_mesh_pick(mir.get(), at_plate, down, nullptr) >= 0,
                    "the hole is now at x = -15");
             // Duplicate (web: moved along X by the box width + 1)
             const double D[16] = {1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1, 0, 40 + 1, 0, 0, 1};
             const P dup = own(ss_mesh_transform(b.get(), D));
             expect(o, dup && has(snaps(dup), 41, 0, 0) && has(snaps(dup), 81, 25, 10) && ss_mesh_volume(dup.get()) == 10000,
                    "duplicate: 41 mm along X, volume 10000");
             return o;
         }, false},
        {"mirror: X, Y, Z, face, sketch line, body edge, next to it, keep original off (step 6.5, owner)", [] {
             Outcome o = checks();
             const auto snaps = [](const P &m) {
                 std::vector<double> v(3 * ss_mesh_snap_points(m.get(), nullptr, 0));
                 ss_mesh_snap_points(m.get(), v.data(), static_cast<int>(v.size() / 3));
                 return v;
             };
             const auto box_of = [&](const P &m) {  // min x, y, z, max x, y, z of its points
                 const auto v = snaps(m);
                 std::array<double, 6> bb{1e300, 1e300, 1e300, -1e300, -1e300, -1e300};
                 for (size_t i = 0; i < v.size(); i += 3)
                     for (int k = 0; k < 3; ++k) bb[k] = std::min(bb[k], v[i + k]), bb[3 + k] = std::max(bb[3 + k], v[i + k]);
                 return bb;
             };
             const P b = box(0, 0, 0, 40, 25, 10);
             const auto mirrored = [&](const double p[3], const double n[3], std::array<double, 6> want, const std::string &what) {
                 double M[16];
                 ss_mat_mirror(p, n, M);
                 const P m = own(ss_mesh_transform(b.get(), M));
                 bool ok = m && ss_mesh_volume(m.get()) == 10000 && ss_mesh_is_solid(m.get()) == 1;
                 if (ok) { const auto bb = box_of(m); for (int k = 0; k < 6; ++k) ok = ok && near(bb[k], want[k], 1e-12); }
                 expect(o, ok, what + ": volume exactly 10000, closed and outward, at the expected place");
             };
             const double origin[3] = {0, 0, 0}, ex[3] = {1, 0, 0}, ey[3] = {0, 1, 0}, ez[3] = {0, 0, 1};
             mirrored(origin, ex, {-40, 0, 0, 0, 25, 10}, "X (the plane of the green and blue axes)");
             mirrored(origin, ey, {0, -25, 0, 40, 0, 10}, "Y");
             mirrored(origin, ez, {0, 0, -10, 40, 25, 0}, "Z");
             // Face: the box's top
             double fi[8];
             const double above[3] = {20, 12.5, 50}, down[3] = {0, 0, -1};
             expect(o, ss_mesh_face_info(b.get(), face_hit(b, above, down), fi) && fi[7] == 1, "the top is a flat face");
             mirrored(fi + 1, fi + 4, {0, 0, 10, 40, 25, 20}, "Face (the top)");
             // Line: a sketch line on Top from (0, 30) to (10, 30): the plane y = 30, standing on Top
             double p[3], n[3];
             const double la[3] = {0, 30, 0}, lb[3] = {10, 30, 0};
             expect(o, ss_mirror_plane_line(la, lb, ez, p, n) == 1 && near(std::fabs(n[1]), 1, 1e-15), "sketch line: a plane through it, upright");
             mirrored(p, n, {0, 35, 0, 40, 60, 10}, "Line (a sketch line)");
             // Line: the box's top-front edge; the face facing the camera more decides
             int edge = -1;
             for (int i = 0; i < ss_mesh_chain_count(b.get()) && edge < 0; ++i) {
                 int ci[3];
                 const auto pts = chain_pts(b, i, ci);
                 if (pts.size() == 6 && pts[1] == 0 && pts[4] == 0 && pts[2] == 10 && pts[5] == 10) edge = i;
             }
             expect(o, edge >= 0, "the top-front edge is found");
             const double from_above[3] = {0, -0.3, 1}, from_front[3] = {0, -1, 0.3};
             expect(o, ss_mirror_plane_edge(b.get(), edge, from_above, p, n) == 1, "edge seen from above");
             mirrored(p, n, {0, -25, 0, 40, 0, 10}, "Line (an edge, the top facing the camera: the plane stands on the top)");
             expect(o, ss_mirror_plane_edge(b.get(), edge, from_front, p, n) == 1, "edge seen from the front");
             mirrored(p, n, {0, 0, 10, 40, 25, 20}, "Line (an edge, the front facing the camera)");
             // Next to it: the side facing the camera most, then the next
             const double toward[3] = {1, 0.2, 0.1};
             expect(o, ss_mirror_plane_side(b.get(), toward, 0, p, n) == 1, "side 0");
             mirrored(p, n, {40, 0, 0, 80, 25, 10}, "Next to it (the +X side, facing the camera most)");
             expect(o, ss_mirror_plane_side(b.get(), toward, 1, p, n) == 1, "side 1");
             mirrored(p, n, {0, 25, 0, 40, 50, 10}, "Next to it, tapped again (the +Y side)");
             // Keep original off: the body is replaced by the same mirror image (the app swaps it in, same name)
             double M[16];
             ss_mat_mirror(origin, ex, M);
             ss_mesh *r = ss_mesh_transform(b.get(), M);
             expect(o, r && ss_mesh_volume(r) == ss_mesh_volume(b.get()), "Keep original off: the replacement has the same volume");
             ss_mesh_free(r);
             return o;
         }, false},
        {"move sketch: slide, lift, turn, tilt (step 6.5)", [] {
             Outcome o = checks();
             // the app moves a sketch by carrying its plane (SketchPlane.moved, web applySketchMove): origin by the
             // matrix, u, v, n turned; the lines stay in plane coordinates
             ss_sketch *s = ss_sketch_new();
             ss_sketch_add_rect(s, 0, 0, 40, 25, nullptr);
             ss_sketch_add_circle(s, 60, 10, 8, ss_sketch_new_shape(s));
             ss_regions *r = ss_sketch_regions(s);
             const int nr = ss_regions_count(r);
             std::vector<double> areas;
             for (int i = 0; i < nr; ++i) areas.push_back(ss_region_area(r, i));
             expect(o, nr == 2, "a rectangle and a circle: two regions");
             const ss_plane top = {{0, 0, 0}, {1, 0, 0}, {0, 1, 0}, {0, 0, 1}};
             const auto moved = [](const ss_plane &f, const double M[16]) {
                 ss_plane g;
                 ss_mat_apply(M, f.origin, g.origin);
                 const auto dir = [&](const double a[3], double out[3]) {
                     const double q0[3] = {f.origin[0] + a[0], f.origin[1] + a[1], f.origin[2] + a[2]};
                     double q[3];
                     ss_mat_apply(M, q0, q);
                     const double d[3] = {q[0] - g.origin[0], q[1] - g.origin[1], q[2] - g.origin[2]};
                     const double l = std::sqrt(d[0] * d[0] + d[1] * d[1] + d[2] * d[2]);
                     for (int k = 0; k < 3; ++k) out[k] = d[k] / l;
                 };
                 dir(f.u, g.u); dir(f.v, g.v); dir(f.n, g.n);
                 return g;
             };
             const auto world = [](const ss_plane &f, double x, double y, double out[3]) {
                 for (int k = 0; k < 3; ++k) out[k] = f.origin[k] + f.u[k] * x + f.v[k] * y;
             };
             std::vector<double> v0;
             for (int i = 0; i < nr; ++i) {
                 const P m = own(ss_extrude_region(r, i, &top, 0, 10));
                 v0.push_back(m ? ss_mesh_volume(m.get()) : -1);
             }
             std::vector<double> ls(6 * ss_sketch_line_count(s));  // id, shape, ax, ay, bx, by
             const int nl = ss_sketch_lines(s, ls.data(), static_cast<int>(ls.size() / 6));
             const double c[3] = {20, 12.5, 0}, ez[3] = {0, 0, 1}, ex[3] = {1, 0, 0};
             const auto check = [&](const double M[16], const std::string &what, double zlo, double zhi) {
                 const ss_plane f = moved(top, M);
                 bool len_ok = nl > 0;
                 for (int i = 0; i < nl; ++i) {
                     const double *l = &ls[6 * i + 2];
                     double a[3], b[3];
                     world(f, l[0], l[1], a);
                     world(f, l[2], l[3], b);
                     len_ok = len_ok && near(std::hypot(std::hypot(b[0] - a[0], b[1] - a[1]), b[2] - a[2]),
                                             std::hypot(l[2] - l[0], l[3] - l[1]), 1e-12);
                 }
                 expect(o, len_ok, what + ": every line keeps its length");
                 bool vol_ok = true, z_ok = true;
                 for (int i = 0; i < nr; ++i) {
                     const P m = own(ss_extrude_region(r, i, &f, 0, 10));
                     vol_ok = vol_ok && m && ss_mesh_is_solid(m.get()) == 1 && near(ss_mesh_volume(m.get()), v0[i], 1e-9 * v0[i]);
                     if (m && zhi > zlo) {
                         std::vector<double> q(3 * ss_mesh_snap_points(m.get(), nullptr, 0));
                         ss_mesh_snap_points(m.get(), q.data(), static_cast<int>(q.size() / 3));
                         double lo = 1e300, hi = -1e300;
                         for (size_t k = 2; k < q.size(); k += 3) lo = std::min(lo, q[k]), hi = std::max(hi, q[k]);
                         z_ok = z_ok && near(lo, zlo, 1e-12) && near(hi, zhi, 1e-12);
                     }
                 }
                 expect(o, vol_ok, what + ": both shapes extrude 10 mm to closed solids of the same volume");
                 expect(o, z_ok, what + ": at the expected height");
             };
             double M[16] = {1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1, 0, 15, -5, 0, 1};
             check(M, "slid along the plane (15, -5)", 0, 10);
             double L[16] = {1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1, 0, 0, 0, 10, 1};
             check(L, "lifted 10 mm", 10, 20);
             ss_mat_rotation(ez, 30, c, M);
             check(M, "turned 30 degrees", 0, 10);
             ss_mat_rotation(ex, 30, c, M);
             check(M, "tilted 30 degrees", 0, 0);
             // turned 30, lifted 10, tilted 30: one after the other, as three gizmo drags
             double T[16], A[16], B[16];
             ss_mat_rotation(ez, 30, c, T);
             const auto mul = [](const double X[16], const double Y[16], double Z[16]) {  // Z = X * Y, column-major
                 for (int i = 0; i < 4; ++i)
                     for (int j = 0; j < 4; ++j) {
                         double acc = 0;
                         for (int k = 0; k < 4; ++k) acc += X[k * 4 + i] * Y[j * 4 + k];
                         Z[j * 4 + i] = acc;
                     }
             };
             mul(L, T, A);
             const double c2[3] = {20, 12.5, 10};
             ss_mat_rotation(ex, 30, c2, M);
             mul(M, A, B);
             check(B, "turned 30, lifted 10, tilted 30", 0, 0);
             // the sketch itself never changed: same regions and areas
             ss_regions_free(r);
             r = ss_sketch_regions(s);
             bool same = ss_regions_count(r) == nr;
             for (int i = 0; same && i < nr; ++i) same = ss_region_area(r, i) == areas[i];
             expect(o, same, "regions and areas unchanged");
             ss_regions_free(r);
             ss_sketch_free(s);
             return o;
         }, false},
        {"mirror: X, Y, Z and a face with the plane moved (step 6.5b, owner)", [] {
             Outcome o = checks();
             const P b = box(0, 0, 0, 40, 25, 10);
             // the app moves the chosen plane along its normal: point + n * offset (Mir.plane)
             const auto mirrored = [&](const double p0[3], const double n[3], double off, std::array<double, 6> want,
                                       const std::string &what) {
                 const double p[3] = {p0[0] + n[0] * off, p0[1] + n[1] * off, p0[2] + n[2] * off};
                 double M[16];
                 ss_mat_mirror(p, n, M);
                 const P m = own(ss_mesh_transform(b.get(), M));
                 bool ok = m && ss_mesh_volume(m.get()) == 10000 && ss_mesh_is_solid(m.get()) == 1;
                 if (ok) {
                     std::vector<double> v(3 * ss_mesh_snap_points(m.get(), nullptr, 0));
                     ss_mesh_snap_points(m.get(), v.data(), static_cast<int>(v.size() / 3));
                     std::array<double, 6> bb{1e300, 1e300, 1e300, -1e300, -1e300, -1e300};
                     for (size_t i = 0; i < v.size(); i += 3)
                         for (int k = 0; k < 3; ++k) bb[k] = std::min(bb[k], v[i + k]), bb[3 + k] = std::max(bb[3 + k], v[i + k]);
                     for (int k = 0; k < 6; ++k) ok = ok && near(bb[k], want[k], 1e-12);
                 }
                 expect(o, ok, what + ": volume exactly 10000, closed and outward, at the expected place");
             };
             const double origin[3] = {0, 0, 0}, ex[3] = {1, 0, 0}, ey[3] = {0, 1, 0}, ez[3] = {0, 0, 1};
             mirrored(origin, ex, 12.5, {-15, 0, 0, 25, 25, 10}, "X plane at +12.5 mm (x = 25 - x)");
             mirrored(origin, ey, -5, {0, -35, 0, 40, -10, 10}, "Y plane at -5 mm (y = -10 - y)");
             mirrored(origin, ez, 7, {0, 0, 4, 40, 25, 14}, "Z plane at +7 mm (z = 14 - z)");
             double fi[8];
             const double above[3] = {20, 12.5, 50}, down[3] = {0, 0, -1};
             expect(o, ss_mesh_face_info(b.get(), face_hit(b, above, down), fi) && fi[7] == 1, "the top is a flat face");
             mirrored(fi + 1, fi + 4, 2, {0, 0, 14, 40, 25, 24}, "the top face at +2 mm (z = 24 - z)");
             mirrored(fi + 1, fi + 4, -5, {0, 0, 0, 40, 25, 10}, "the top face at -5 mm (through the middle: onto itself)");
             return o;
         }, false},
        {"move sketch: a circle lifted, turned and tilted on a plane of its own (step 6.5b, owner)", [] {
             Outcome o = checks();
             // the app takes the circle out of its sketch (the rest stays, kept) and carries the circle's own plane
             ss_sketch *s = ss_sketch_new();
             ss_sketch_add_rect(s, 0, 0, 40, 25, nullptr);
             const int id = ss_sketch_add_circle(s, 60, 10, 8, ss_sketch_new_shape(s));
             ss_sketch *rest = ss_sketch_clone(s);
             expect(o, ss_sketch_remove_circle(rest, id) == 1, "the circle leaves the sketch");
             ss_regions *rr = ss_sketch_regions(rest);
             expect(o, ss_regions_count(rr) == 1 && ss_region_area(rr, 0) == 1000, "the rest keeps the rectangle (1000 mm2)");
             ss_regions_free(rr);
             double c[3];
             expect(o, ss_sketch_circle(s, id, c) > 0 && c[0] == 60 && c[1] == 10 && c[2] == 8, "the circle: centre and radius");
             ss_sketch *own_s = ss_sketch_new();
             ss_sketch_add_circle(own_s, c[0], c[1], c[2], ss_sketch_new_shape(own_s));
             ss_regions *r = ss_sketch_regions(own_s);
             const ss_plane top = {{0, 0, 0}, {1, 0, 0}, {0, 1, 0}, {0, 0, 1}};
             const P m0 = own(ss_extrude_region(r, 0, &top, 0, 10));
             const double v0 = m0 ? ss_mesh_volume(m0.get()) : -1;
             const double centre[3] = {60, 10, 0}, ex[3] = {1, 0, 0}, ez[3] = {0, 0, 1};
             double L[16] = {1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1, 0, 0, 0, 10, 1}, T[16], M[16];
             const auto carried = [](const ss_plane &f, const double X[16]) {
                 ss_plane g;
                 ss_mat_apply(X, f.origin, g.origin);
                 const auto dir = [&](const double a[3], double out[3]) {
                     const double q0[3] = {f.origin[0] + a[0], f.origin[1] + a[1], f.origin[2] + a[2]};
                     double q[3];
                     ss_mat_apply(X, q0, q);
                     const double d[3] = {q[0] - g.origin[0], q[1] - g.origin[1], q[2] - g.origin[2]};
                     const double l = std::sqrt(d[0] * d[0] + d[1] * d[1] + d[2] * d[2]);
                     for (int k = 0; k < 3; ++k) out[k] = d[k] / l;
                 };
                 dir(f.u, g.u); dir(f.v, g.v); dir(f.n, g.n);
                 return g;
             };
             const auto check = [&](const ss_plane &f, const std::string &what, const double want_c[3]) {
                 const P m = own(ss_extrude_region(r, 0, &f, 0, 10));
                 const bool vol = m && ss_mesh_is_solid(m.get()) == 1 && near(ss_mesh_volume(m.get()), v0, 1e-9 * v0);
                 // the circle's centre on the moved plane, and a point of its rim 8 mm from it
                 double w[3], q[3];
                 for (int k = 0; k < 3; ++k) w[k] = f.origin[k] + f.u[k] * c[0] + f.v[k] * c[1];
                 for (int k = 0; k < 3; ++k) q[k] = f.origin[k] + f.u[k] * (c[0] + c[2]) + f.v[k] * c[1];
                 const bool pos = near(w[0], want_c[0], 1e-12) && near(w[1], want_c[1], 1e-12) && near(w[2], want_c[2], 1e-12) &&
                                  near(std::hypot(std::hypot(q[0] - w[0], q[1] - w[1]), q[2] - w[2]), 8, 1e-12);
                 expect(o, vol, what + ": extrudes 10 mm to a closed solid of the same volume");
                 expect(o, pos, what + ": the centre where expected, still R 8");
             };
             const double lifted_c[3] = {60, 10, 10};
             const ss_plane lifted = carried(top, L);
             check(lifted, "lifted 10 mm", lifted_c);
             ss_mat_rotation(ez, 30, lifted_c, T);
             const ss_plane turned = carried(lifted, T);
             check(turned, "then turned 30 degrees about its centre", lifted_c);
             ss_mat_rotation(ex, 30, lifted_c, M);
             const ss_plane tilted = carried(turned, M);
             check(tilted, "then tilted 30 degrees about its centre", lifted_c);
             expect(o, near(tilted.n[2], std::cos(30 * kPi / 180), 1e-12), "the tilted plane leans 30 degrees");
             ss_regions_free(r);
             ss_sketch_free(own_s);
             ss_sketch_free(rest);
             ss_sketch_free(s);
             return o;
         }, false},
        {"move face: push, pull, turn a flat face; move a cylinder wall (step 6.6)", [] {
             Outcome o = checks();
             const P b = box(0, 0, 0, 40, 25, 10);
             const double above[3] = {20, 12.5, 50}, down[3] = {0, 0, -1}, right[3] = {80, 12.5, 5}, left[3] = {-1, 0, 0};
             const int top = face_hit(b, above, down), side = face_hit(b, right, left);
             expect(o, top >= 0 && side >= 0 && top != side, "the top and the +X side are faces");
             const auto moved = [&](const P &m, int f, const double M[16], int *nf) { return own(ss_mesh_move_face(m.get(), f, M, nf)); };
             double M[16] = {1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1, 0, 0, 0, 5, 1};
             int nf = -1;
             P r = moved(b, top, M, &nf);
             double fi[8] = {};
             expect(o, r && ss_mesh_is_solid(r.get()) == 1 && near(ss_mesh_volume(r.get()), 10000 + 5 * 1000, 1e-9),
                    "top pushed 5 mm: volume 10000 + 5 x 1000, closed");
             expect(o, r && nf >= 0 && ss_mesh_face_info(r.get(), nf, fi) && near(fi[3], 15, 1e-12) && near(fi[0], 1000, 1e-9),
                    "the moved face is found again: the top at z 15, area 1000");
             double Mp[16] = {1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1, 0, 0, 0, -4, 1};
             r = moved(b, top, Mp, nullptr);
             expect(o, r && near(ss_mesh_volume(r.get()), 6000, 1e-9), "top pulled 4 mm: 6000");
             double Md[16] = {1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1, 0, 0, 0, -12, 1};
             r = moved(b, top, Md, nullptr);
             expect(o, !r && ss_last_error_code() == SS_ERR_INVALID, "top pulled 12 mm (through the bottom): refused, SS_ERR_INVALID");
             // the +X side turned 10 degrees about its bottom edge (the relocated gizmo on that edge)
             const double ay[3] = {0, 1, 0}, edge[3] = {40, 0, 0};  // about +Y: the top of the side leans out
             double R[16];
             ss_mat_rotation(ay, 10, edge, R);
             r = moved(b, side, R, nullptr);
             const double want = 25 * (400 + 50 * std::tan(10 * kPi / 180));
             expect(o, r && ss_mesh_is_solid(r.get()) == 1 && near(ss_mesh_volume(r.get()), want, 1e-9 * want),
                    "side turned 10 degrees about its bottom edge: 25 x (400 + 50 tan 10) exactly, closed");
             // a cylinder's wall moved sideways: the wall is moved as one surface, the caps cut it again
             const P cy = own(ss_cylinder(0, 0, 0, 5, 10, 64));
             int wall = -1;
             for (int f = 0; f < ss_mesh_face_count(cy.get()); ++f) {
                 double ci[8];
                 if (ss_mesh_face_cylinder(cy.get(), f, ci) && ci[7] == 0) wall = f;
             }
             double S[16] = {1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1, 0, 3, 0, 0, 1};
             r = wall >= 0 ? moved(cy, wall, S, &nf) : own(nullptr);
             const double v0 = ss_mesh_volume(cy.get());
             double cc[8] = {};
             expect(o, r && ss_mesh_is_solid(r.get()) == 1 && near(ss_mesh_volume(r.get()), v0, 1e-6 * v0),
                    "cylinder wall moved 3 mm sideways: volume kept, closed");
             expect(o, r && nf >= 0 && ss_mesh_face_cylinder(r.get(), nf, cc) && near(cc[1], 3, 1e-6) && near(cc[0], 5, 1e-6),
                    "its wall is round again, R 5 at x 3");
             return o;
         }, false},
        {"move face: a hole slid, tilted, into the outside wall, out of the body (step 6.6)", [] {
             Outcome o = checks();
             const P plate = box(0, 0, 0, 40, 40, 10);
             const P tool = own(ss_cylinder(20, 20, -1, 4, 12, 64));
             const P b = own(ss_boolean(plate.get(), tool.get(), SS_SUBTRACT));
             int hole = -1;
             for (int f = 0; b && f < ss_mesh_face_count(b.get()); ++f) {
                 double ci[8];
                 if (ss_mesh_face_cylinder(b.get(), f, ci) && ci[7] == 1) hole = f;
             }
             expect(o, hole >= 0, "the plate has a round hole");
             if (hole < 0) return o;
             const double vb = ss_mesh_volume(b.get());
             int nf = -1;
             double M[16] = {1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1, 0, 10, 0, 0, 1};
             P r = own(ss_mesh_move_face(b.get(), hole, M, &nf));
             double ci[8] = {};
             expect(o, r && ss_mesh_is_solid(r.get()) == 1 && near(ss_mesh_volume(r.get()), vb, 1e-6 * vb),
                    "slid 10 mm: the body's volume kept, closed");
             expect(o, r && nf >= 0 && ss_mesh_face_cylinder(r.get(), nf, ci) && ci[7] == 1 && near(ci[0], 4, 1e-6) &&
                    near(ci[1], 30, 1e-6) && near(ci[2], 20, 1e-6), "the hole: R 4 at (30, 20)");
             const double ax[3] = {1, 0, 0}, mid[3] = {20, 20, 5};
             double R[16];
             ss_mat_rotation(ax, 20, mid, R);
             r = own(ss_mesh_move_face(b.get(), hole, R, &nf));
             const double hv = 40 * 40 * 10 - vb;  // the hole's own volume (its 64-gon prism, 10 mm)
             const double want = 16000 - hv / std::cos(20 * kPi / 180);
             expect(o, r && ss_mesh_is_solid(r.get()) == 1 && near(ss_mesh_volume(r.get()), want, 1e-6 * want),
                    "tilted 20 degrees: still through, 16000 - hole / cos 20");
             expect(o, r && nf >= 0 && ss_mesh_face_cylinder(r.get(), nf, ci) && ci[7] == 1 && near(ci[0], 4, 1e-6),
                    "the tilted hole keeps R 4");
             double W[16] = {1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1, 0, 18, 0, 0, 1};
             r = own(ss_mesh_move_face(b.get(), hole, W, nullptr));
             expect(o, r && ss_mesh_is_solid(r.get()) == 1 && ss_mesh_volume(r.get()) > vb && ss_mesh_volume(r.get()) < 16000,
                    "slid 18 mm, into the outside wall: it opens into a slot (web v27), closed");
             double F[16] = {1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1, 0, 40, 0, 0, 1};
             r = own(ss_mesh_move_face(b.get(), hole, F, nullptr));
             expect(o, !r && ss_last_error_code() == SS_ERR_INVALID, "slid 40 mm, out of the body: refused, SS_ERR_INVALID");
             return o;
         }, false},
        {"move face: the top slid in its own plane, the walls tilt (step 6.6b, owner bug)", [] {
             Outcome o = checks();
             // owner's m6.6 phone test: a box's top slid along X changed nothing (the gizmo slid off the body)
             const P b = box(0, 0, 0, 40, 25, 7.9);
             const double above[3] = {20, 12.5, 50}, down[3] = {0, 0, -1};
             const int top = face_hit(b, above, down);
             double M[16] = {1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1, 0, 3.7, 0, 0, 1};
             int nf = -1;
             const P r = own(ss_mesh_move_face(b.get(), top, M, &nf));
             const double v0 = 40 * 25 * 7.9;
             expect(o, r && ss_mesh_is_solid(r.get()) == 1 && near(ss_mesh_volume(r.get()), v0, 1e-9 * v0),
                    "slid 3.7 mm along X: closed, volume kept (a shear)");
             std::vector<double> v(r ? 3 * ss_mesh_snap_points(r.get(), nullptr, 0) : 0);
             if (r) ss_mesh_snap_points(r.get(), v.data(), static_cast<int>(v.size() / 3));
             bool corner = false, bottom = false;
             for (size_t i = 0; i < v.size(); i += 3) {
                 corner = corner || (near(v[i], 43.7, 1e-12) && near(v[i + 1], 25, 1e-12) && near(v[i + 2], 7.9, 1e-12));
                 bottom = bottom || (near(v[i], 40, 1e-12) && near(v[i + 1], 25, 1e-12) && near(v[i + 2], 0, 1e-12));
             }
             expect(o, corner && bottom, "the top's corner went to (43.7, 25, 7.9), the bottom's stayed at (40, 25, 0): the walls tilt");
             double fi[8] = {};
             expect(o, r && nf >= 0 && ss_mesh_face_info(r.get(), nf, fi) && near(fi[3], 7.9, 1e-12) && near(fi[1], 23.7, 1e-9),
                    "the moved face is found again: the top, its centre at x 23.7");
             // turned 10 degrees about its own normal: a twist (owner 2026-11-10, as 3ds Max): a closed body with the top
             // still at z 7.9
             const double ez[3] = {0, 0, 1}, mid[3] = {20, 12.5, 7.9};
             double T[16];
             ss_mat_rotation(ez, 10, mid, T);
             const P q = own(ss_mesh_move_face(b.get(), top, T, &nf));
             expect(o, q && ss_mesh_is_solid(q.get()) == 1 && nf >= 0 && ss_mesh_face_info(q.get(), nf, fi) && near(fi[3], 7.9, 1e-12),
                    "twisted 10 degrees in its plane: closed, the top still at z 7.9");
             // the twist is cut into rings (at least 8), not two folded triangles per wall
             expect(o, q && ss_mesh_triangle_count(q.get()) > 12 * 4, "the twisted walls are smooth patches (many cells), not folds");
             int T2 = -1;
             const P q2 = q ? own(ss_mesh_move_face_ex(b.get(), top, T, 1, &T2)) : own(nullptr);
             expect(o, q2 && ss_mesh_is_solid(q2.get()) == 1 && ss_mesh_triangle_count(q2.get()) <= ss_mesh_triangle_count(q.get()),
                    "while dragging (live) the same move is coarser or the same");
             return o;
         }, false},
        {"move face: a hole lifted along its axis, its rings become cones (step 6.6b, web liftBore)", [] {
             Outcome o = checks();
             const P plate = box(0, 0, 0, 40, 40, 10);
             const auto hole_of = [](const P &m) {
                 for (int f = 0; m && f < ss_mesh_face_count(m.get()); ++f) {
                     double ci[8];
                     if (ss_mesh_face_cylinder(m.get(), f, ci) && ci[7] == 1) return f;
                 }
                 return -1;
             };
             const auto zmax = [](const P &m) {
                 std::vector<double> v(3 * ss_mesh_snap_points(m.get(), nullptr, 0));
                 ss_mesh_snap_points(m.get(), v.data(), static_cast<int>(v.size() / 3));
                 double z = -1e300;
                 for (size_t i = 2; i < v.size(); i += 3) z = std::max(z, v[i]);
                 return z;
             };
             const P tool = own(ss_cylinder(20, 20, -1, 4, 12, 64));
             const P b = own(ss_boolean(plate.get(), tool.get(), SS_SUBTRACT));
             const int hole = hole_of(b);
             expect(o, hole >= 0, "the plate has a through hole");
             if (hole < 0) return o;
             const double vb = ss_mesh_volume(b.get());
             double M[16] = {1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1, 0, 0, 0, 5, 1};
             int nf = -1;
             const P r = own(ss_mesh_move_face(b.get(), hole, M, &nf));
             double ci[8] = {};
             expect(o, r && ss_mesh_is_solid(r.get()) == 1, "lifted 5 mm: a closed body");
             // the top ring rises from the plate's edge to the hole's rim, the bottom ring the same: what one adds the other takes
             // (to 1e-4: the lifted hole is put on its true circle at 512 points, the 64-sided hole it was is a little smaller)
             expect(o, r && near(ss_mesh_volume(r.get()), vb, 1e-4 * vb), "the volume is kept (the two cones are the same shape)");
             expect(o, r && near(zmax(r), 15, 1e-9), "the hole's top rim is now at z 15 (a cone from the plate's edge)");
             expect(o, r && nf >= 0 && ss_mesh_face_cylinder(r.get(), nf, ci) && ci[7] == 1 && near(ci[0], 4, 1e-3) && near(ci[3], 10, 1e-6),
                    "the moved hole is found again: R 4, its middle at z 10 (it kept its length)");
             // lifted again: rebuilt from the remembered rings (one cone, not two stacked)
             double M2[16] = {1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1, 0, 0, 0, 3, 1};
             const P r2 = r && nf >= 0 ? own(ss_mesh_move_face(r.get(), nf, M2, &nf)) : own(nullptr);
             expect(o, r2 && ss_mesh_is_solid(r2.get()) == 1 && near(zmax(r2), 18, 1e-9) && near(ss_mesh_volume(r2.get()), vb, 1e-4 * vb),
                    "lifted 3 mm more: the rim at z 18, closed, volume kept");
             expect(o, r2 && ss_mesh_triangle_count(r2.get()) <= ss_mesh_triangle_count(r.get()) * 11 / 10,
                    "the cone was rebuilt, not stacked (about the same number of triangles)");
             // the whole body moved: the lifted hole goes with it (web carryRigid), and lifts again from there
             double T[16] = {1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1, 0, 100, 0, 0, 1};
             const P moved = r ? own(ss_mesh_transform(r.get(), T)) : own(nullptr);
             const int mh = hole_of(moved);
             const P r3 = mh >= 0 ? own(ss_mesh_move_face(moved.get(), mh, M2, nullptr)) : own(nullptr);
             expect(o, r3 && ss_mesh_is_solid(r3.get()) == 1 && near(zmax(r3), 18, 1e-9),
                    "after the whole body moved 100 mm, the same lift still rebuilds the cone (rim at z 18)");
             // a blind hole: its floor goes up with it, only the open rim's ring becomes a cone
             const P blind_tool = own(ss_cylinder(20, 20, 5, 4, 6, 64));
             const P bl = own(ss_boolean(plate.get(), blind_tool.get(), SS_SUBTRACT));
             const int bh = hole_of(bl);
             double M3[16] = {1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1, 0, 0, 0, 3, 1};
             const P r4 = bh >= 0 ? own(ss_mesh_move_face(bl.get(), bh, M3, &nf)) : own(nullptr);
             expect(o, r4 && ss_mesh_is_solid(r4.get()) == 1 && near(zmax(r4), 13, 1e-9) && nf >= 0 &&
                    ss_mesh_face_cylinder(r4.get(), nf, ci) && near(ci[0], 4, 1e-3),
                    "a blind hole lifted 3 mm: closed, its rim at z 13, still R 4");
             return o;
         }, false},
        {"move face: a lifted hole's body is clean (step 6.6c, owner: dark teeth along the edges)", [] {
             Outcome o = checks();
             // owner's m6.6b phone test: small dark triangles along the plate's bottom edges after a lift. Cause: the swept
             // ring's first row was zipped to the outer loop's 4 corners, so slivers ran from each corner to the row; a
             // sliver's plane is set by the far corner, its normal is off its neighbours' and it is lit dark on its own
             const P plate = box(0, 0, 0, 40, 40, 10);
             const P tool = own(ss_cylinder(20, 20, -1, 4, 12, 64));
             const P b = own(ss_boolean(plate.get(), tool.get(), SS_SUBTRACT));
             int hole = -1;
             for (int f = 0; f < ss_mesh_face_count(b.get()); ++f) {
                 double ci[8];
                 if (ss_mesh_face_cylinder(b.get(), f, ci) && ci[7] == 1) hole = f;
             }
             double M[16] = {1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1, 0, 0, 0, 5, 1};
             const P r = own(ss_mesh_move_face(b.get(), hole, M, nullptr));
             expect(o, r && ss_mesh_is_solid(r.get()) == 1, "lifted 5 mm: a closed, outward solid");
             if (!r) return o;
             const ss::Mesh &m = r->mesh;
             std::vector<std::array<double, 3>> nrm;
             std::map<std::pair<int, int>, std::vector<int>> et;
             double minq = 1e300;
             int tiny = 0;
             for (auto f : m.faces()) {
                 std::vector<std::array<double, 3>> c;
                 std::vector<int> id;
                 for (auto v : CGAL::vertices_around_face(m.halfedge(f), m)) {
                     const auto &p = m.point(v);
                     c.push_back({CGAL::to_double(p.x()), CGAL::to_double(p.y()), CGAL::to_double(p.z())});
                     id.push_back(static_cast<int>(v.idx()));
                 }
                 const std::array<double, 3> u{c[1][0] - c[0][0], c[1][1] - c[0][1], c[1][2] - c[0][2]},
                     w{c[2][0] - c[0][0], c[2][1] - c[0][1], c[2][2] - c[0][2]};
                 const std::array<double, 3> n{u[1] * w[2] - u[2] * w[1], u[2] * w[0] - u[0] * w[2], u[0] * w[1] - u[1] * w[0]};
                 const double l = std::sqrt(n[0] * n[0] + n[1] * n[1] + n[2] * n[2]);
                 double L = 0;
                 for (int i = 0; i < 3; ++i) {
                     const int j = (i + 1) % 3;
                     L = std::max(L, std::hypot(std::hypot(c[j][0] - c[i][0], c[j][1] - c[i][1]), c[j][2] - c[i][2]));
                 }
                 if (l < 1e-12) ++tiny;
                 minq = std::min(minq, 0.5 * l / (L * L));
                 const int t = static_cast<int>(nrm.size());
                 nrm.push_back({n[0] / l, n[1] / l, n[2] / l});
                 for (int e = 0; e < 3; ++e) et[{std::min(id[e], id[(e + 1) % 3]), std::max(id[e], id[(e + 1) % 3])}].push_back(t);
             }
             int folds = 0, open = 0;
             for (const auto &kv : et) {
                 if (kv.second.size() != 2) { ++open; continue; }
                 const auto &x = nrm[kv.second[0]], &y = nrm[kv.second[1]];
                 if (x[0] * y[0] + x[1] * y[1] + x[2] * y[2] < -0.5) ++folds;
             }
             expect(o, open == 0 && tiny == 0, "every edge has exactly two triangles, none of zero area");
             expect(o, folds == 0, "no two neighbouring triangles fold back onto each other");
             expect(o, minq > 5e-4, "no slivers (the thinnest triangle: area / longest side squared " + std::to_string(minq) + ", was 7.5e-5)");
             return o;
         }, false},
        {"move face: an app-made hole lifted 1.4 mm: one hole face, flat walls, a clean mesh (step 6.6d, owner)", [] {
             Outcome o = checks();
             // the owner's m6.6c phone test: after the lift the hole wall was two faces with a zigzag boundary, the hole
             // read "R 0.447" or "0.001 mm2", and the side walls showed teeth and a smudge. Made as the app makes it: a
             // rectangle on Top extruded 3 mm, a R 0.75 circle sketched on the top face cut 3 mm down (through)
             const double W = 7.9, H = 3, R = 0.75, cx = 3.1, cy = 4.4;
             ss_sketch *s1 = ss_sketch_new();
             ss_sketch_add_rect(s1, 0, 0, W, W, nullptr);
             ss_regions *r1 = ss_sketch_regions(s1);
             const ss_plane top = {{0, 0, 0}, {1, 0, 0}, {0, 1, 0}, {0, 0, 1}};
             const P body = own(ss_extrude_region(r1, 0, &top, 0, H));
             ss_regions_free(r1);
             ss_sketch *s2 = ss_sketch_new();
             ss_sketch_add_circle(s2, cx, cy, R, ss_sketch_new_shape(s2));
             ss_regions *r2 = ss_sketch_regions(s2);
             const ss_plane face = {{0, 0, H}, {1, 0, 0}, {0, 1, 0}, {0, 0, 1}};
             const P prism = own(ss_extrude_region(r2, 0, &face, -H, 0));
             ss_regions_free(r2);
             ss_sketch_free(s1);
             ss_sketch_free(s2);
             const P b = own(ss_boolean(body.get(), prism.get(), SS_SUBTRACT));
             int hole = -1;
             for (int f = 0; b && f < ss_mesh_face_count(b.get()); ++f) {
                 double ci[8];
                 if (ss_mesh_face_cylinder(b.get(), f, ci) && ci[7] == 1) hole = f;
             }
             expect(o, hole >= 0, "the box has a R 0.75 through hole");
             if (hole < 0) return o;
             double M[16] = {1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1, 0, 0, 0, 1.4, 1};
             int nf = -1;
             const P r = own(ss_mesh_move_face(b.get(), hole, M, &nf));
             expect(o, r && ss_mesh_is_solid(r.get()) == 1, "lifted 1.4 mm: a closed, outward-facing solid (no triangle faces inward)");
             if (!r) return o;
             const ss::Mesh &m = r->mesh;
             // every edge two triangles; no zero-area, duplicate, folded or crossing triangles
             std::vector<std::array<double, 3>> nrm;
             std::map<std::pair<int, int>, int> ec;
             std::set<std::array<int, 3>> seen;
             int tiny = 0, dup = 0;
             for (auto f : m.faces()) {
                 std::vector<std::array<double, 3>> c;
                 std::array<int, 3> id{};
                 int k = 0;
                 for (auto v : CGAL::vertices_around_face(m.halfedge(f), m)) {
                     const auto &p = m.point(v);
                     c.push_back({CGAL::to_double(p.x()), CGAL::to_double(p.y()), CGAL::to_double(p.z())});
                     id[k++] = static_cast<int>(v.idx());
                 }
                 const std::array<double, 3> u{c[1][0] - c[0][0], c[1][1] - c[0][1], c[1][2] - c[0][2]},
                     w{c[2][0] - c[0][0], c[2][1] - c[0][1], c[2][2] - c[0][2]};
                 const std::array<double, 3> n{u[1] * w[2] - u[2] * w[1], u[2] * w[0] - u[0] * w[2], u[0] * w[1] - u[1] * w[0]};
                 const double l = std::sqrt(n[0] * n[0] + n[1] * n[1] + n[2] * n[2]);
                 if (l < 1e-12) ++tiny;
                 nrm.push_back({n[0] / l, n[1] / l, n[2] / l});
                 std::array<int, 3> key = id;
                 std::sort(key.begin(), key.end());
                 if (!seen.insert(key).second) ++dup;
                 for (int e = 0; e < 3; ++e) ec[{std::min(id[e], id[(e + 1) % 3]), std::max(id[e], id[(e + 1) % 3])}]++;
             }
             int bad_edges = 0;
             for (const auto &kv : ec) if (kv.second != 2) ++bad_edges;
             expect(o, bad_edges == 0 && tiny == 0 && dup == 0, "every edge has exactly two triangles; none zero-area or duplicated");
#ifdef SS_HOST_TESTS
             expect(o, !CGAL::Polygon_mesh_processing::does_self_intersect(m), "no two triangles cross or overlap");
#endif
             // the faces: the hole one face (exactly the triangles on the cylinder R 0.75: clean rows, no zigzag), R 0.75,
             // its real area; it is found again; the four side walls and the plate's edges flat, as before
             std::vector<int> tf(ss_mesh_tri_faces(r.get(), nullptr, 0));
             ss_mesh_tri_faces(r.get(), tf.data(), static_cast<int>(tf.size()));
             std::vector<double> rd;
             {
                 int cnt = 0;
                 float *d = ss_mesh_render_data(r.get(), 40, &cnt);
                 rd.assign(d, d + cnt);
                 ss_free(d);
             }
             int holes = 0, onCyl = 0, onCylElsewhere = 0, offCylInHole = 0;
             for (size_t t = 0; t < tf.size(); ++t) {
                 bool on = true;
                 for (int k = 0; k < 3; ++k) {
                     const double *q = &rd[18 * t + 6 * k];
                     on = on && std::fabs(std::hypot(q[0] - cx, q[1] - cy) - R) < 1e-6 && q[2] > 1.4 - 1e-6 && q[2] < H + 1.4 + 1e-6;
                 }
                 if (on) { ++onCyl; if (tf[t] != nf) ++onCylElsewhere; }
                 else if (tf[t] == nf) ++offCylInHole;
             }
             double ci[8] = {}, fi[8] = {};
             for (int f = 0; f < ss_mesh_face_count(r.get()); ++f) {
                 double c2[8];
                 if (ss_mesh_face_cylinder(r.get(), f, c2) && c2[7] == 1) ++holes;
             }
             expect(o, nf >= 0 && holes == 1, "one hole face after the lift, found again (new face " + std::to_string(nf) + ")");
             expect(o, onCyl > 0 && onCylElsewhere == 0 && offCylInHole == 0,
                    "the hole face is exactly the triangles on the cylinder (no zigzag): " + std::to_string(onCylElsewhere) + " / " + std::to_string(offCylInHole));
             expect(o, nf >= 0 && ss_mesh_face_cylinder(r.get(), nf, ci) && near(ci[0], R, 1e-6) && ss_mesh_face_info(r.get(), nf, fi) &&
                    near(fi[0], 2 * kPi * R * H, 1e-4 * 2 * kPi * R * H), "the hole reads R 0.75 and its real area 2 pi r h (" + std::to_string(fi[0]) + ")");
             int walls = 0, wallsFlat = 0;
             for (int f = 0; f < ss_mesh_face_count(r.get()); ++f) {
                 double w[8];
                 if (!ss_mesh_face_info(r.get(), f, w) || std::fabs(w[6]) > 1e-9) continue;  // the side walls: normal across Z
                 if (std::fabs(std::fabs(w[4]) + std::fabs(w[5]) - 1) > 1e-9) continue;
                 ++walls;
                 bool flat = w[7] == 1 && near(w[0], W * H, 1e-9);
                 for (size_t t = 0; t < tf.size() && flat; ++t)
                     if (tf[t] == f)
                         for (int k = 0; k < 3; ++k) {
                             const double *q = &rd[18 * t + 6 * k + 3];
                             flat = flat && std::fabs(q[0] - w[4]) < 1e-6 && std::fabs(q[1] - w[5]) < 1e-6 && std::fabs(q[2]) < 1e-6;
                         }
                 wallsFlat += flat;
             }
             expect(o, walls == 4 && wallsFlat == 4, "the four side walls: flat, 7.9 x 3 each, every corner shaded with the wall's own normal");
             return o;
         }, false},
        {"move face: the owner's hole near an edge lifted 1.5 then 0.6 and undone: one hole face R 1.118, the rings one face each, every face shaded by its own normals, the cones cancel (step 6.6e, owner)", [] {
             Outcome o = checks();
             // the owner's m6.6d phone test: a 6 x 5 x 5 box with a R 1.118 through hole 0.38 mm from one wall (made as the
             // app makes it), lifted 1.5 mm and again 0.6 mm, then undone. Before 6.6e: the wall beside the shoulder and the
             // hole's rims were shaded with the next face's normals (the 40 degree blend: streaks, a darker band with a
             // sawtooth edge round the rim), and a triangle at the outline's corner was a face of its own (a tooth)
             const double W = 6, Dp = 5, H = 5, R = 1.118, cx = 1.5, cy = 2.5;
             ss_sketch *s1 = ss_sketch_new();
             ss_sketch_add_rect(s1, 0, 0, W, Dp, nullptr);
             ss_regions *r1 = ss_sketch_regions(s1);
             const ss_plane top = {{0, 0, 0}, {1, 0, 0}, {0, 1, 0}, {0, 0, 1}};
             const P body = own(ss_extrude_region(r1, 0, &top, 0, H));
             ss_regions_free(r1);
             ss_sketch *s2 = ss_sketch_new();
             ss_sketch_add_circle(s2, cx, cy, R, ss_sketch_new_shape(s2));
             ss_regions *r2 = ss_sketch_regions(s2);
             const ss_plane face = {{0, 0, H}, {1, 0, 0}, {0, 1, 0}, {0, 0, 1}};
             const P prism = own(ss_extrude_region(r2, 0, &face, -H, 0));
             ss_regions_free(r2);
             ss_sketch_free(s1);
             ss_sketch_free(s2);
             const P b0 = own(ss_boolean(body.get(), prism.get(), SS_SUBTRACT));
             const auto render = [](const ss_mesh *m) {
                 int cnt = 0;
                 float *d = ss_mesh_render_data(m, 40, &cnt);
                 std::vector<float> v(d, d + cnt);
                 ss_free(d);
                 return v;
             };
             const std::vector<float> rd0 = render(b0.get());
             int hole = -1;
             for (int f = 0; b0 && f < ss_mesh_face_count(b0.get()); ++f) {
                 double ci[8];
                 if (ss_mesh_face_cylinder(b0.get(), f, ci) && ci[7] == 1) hole = f;
             }
             expect(o, hole >= 0, "the box has a R 1.118 through hole");
             if (hole < 0) return o;
             // after each lift: 7 faces (4 flat walls, 2 swept rings, the hole), the hole found again, R 1.118, area
             // 2 pi r h, and every face shaded with its own normals only
             const auto check_lift = [&](const ss_mesh *m, int nf, double z0, const std::string &what) {
                 expect(o, m && ss_mesh_is_solid(m) == 1, what + ": a closed solid");
                 if (!m) return;
                 const int nfc = ss_mesh_face_count(m);
                 int flat = 0, curved = 0, holes = 0;
                 double smallest = 1e300;
                 for (int f = 0; f < nfc; ++f) {
                     double w[8], c[8];
                     ss_mesh_face_info(m, f, w);
                     smallest = std::min(smallest, w[0]);
                     if (w[7] == 1) ++flat; else ++curved;
                     if (ss_mesh_face_cylinder(m, f, c) && c[7] == 1) ++holes;
                 }
                 expect(o, nfc == 7 && flat == 4 && curved == 3 && holes == 1,
                        what + ": 7 faces, 4 flat walls, 2 rings, 1 hole (" + std::to_string(nfc) + " faces, the smallest " +
                        std::to_string(smallest) + " mm2: no tooth of its own)");
                 double ci[8] = {}, fi[8] = {};
                 expect(o, nf >= 0 && ss_mesh_face_cylinder(m, nf, ci) && near(ci[0], R, 1e-6) && near(ci[3], z0 + H / 2, 1e-6) &&
                        ss_mesh_face_info(m, nf, fi) && near(fi[0], 2 * kPi * R * H, 1e-4 * 2 * kPi * R * H),
                        what + ": the moved face is the hole, R 1.118 at its new height, area 2 pi r h (" + std::to_string(fi[0]) + ")");
                 const std::vector<float> rd = render(m);
                 std::vector<int> tf(ss_mesh_tri_faces(m, nullptr, 0));
                 ss_mesh_tri_faces(m, tf.data(), static_cast<int>(tf.size()));
                 int offFlat = 0, offHole = 0;
                 for (size_t t = 0; t < tf.size(); ++t) {
                     double w[8];
                     ss_mesh_face_info(m, tf[t], w);
                     for (int k = 0; k < 3; ++k) {
                         const float *q = &rd[18 * t + 6 * k];
                         if (w[7] == 1) {  // a flat face: every corner shaded with the face's own normal
                             if (std::fabs(q[3] - w[4]) + std::fabs(q[4] - w[5]) + std::fabs(q[5] - w[6]) > 1e-5) ++offFlat;
                         } else if (tf[t] == nf) {  // the hole: every corner's normal points straight at the axis
                             const double dx = cx - q[0], dy = cy - q[1], l = std::hypot(dx, dy);
                             if (std::fabs(q[3] - dx / l) + std::fabs(q[4] - dy / l) + std::fabs(q[5]) > 1e-3) ++offHole;
                         }
                     }
                 }
                 expect(o, offFlat == 0 && offHole == 0, what + ": the walls shade flat and the hole round, never with a " +
                        "neighbour's normals (" + std::to_string(offFlat) + " / " + std::to_string(offHole) + " corners off)");
             };
             double M1[16] = {1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1, 0, 0, 0, 1.5, 1};
             int nf1 = -1;
             const P b1 = own(ss_mesh_move_face(b0.get(), hole, M1, &nf1));
             check_lift(b1.get(), nf1, 1.5, "lifted 1.5 mm");
             if (!b1) return o;
             double M2[16] = {1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1, 0, 0, 0, 0.6, 1};
             int nf2 = -1;
             const P b2 = own(ss_mesh_move_face(b1.get(), nf1, M2, &nf2));
             check_lift(b2.get(), nf2, 2.1, "lifted again 0.6 mm");
             if (!b2) return o;
             // the volume: a through hole's two ends both move, so the top cone adds what the bottom one takes away; the
             // only change is the hole made round (its 32 corners' polygon becomes the true circle R 1.118 at 512 points)
             const double v0 = ss_mesh_volume(b0.get()), v1 = ss_mesh_volume(b1.get()), v2 = ss_mesh_volume(b2.get());
             const double poly = 0.5 * 32 * R * R * std::sin(2 * kPi / 32), circ = 0.5 * 512 * R * R * std::sin(2 * kPi / 512);
             expect(o, near(v1, v2, 1e-9 * v0) && near(v0 - v1, H * (circ - poly), 1e-3 * H * (circ - poly)),
                    "the cones cancel: the same volume after 1.5 and 2.1 mm (" + std::to_string(v1) + ", " + std::to_string(v2) +
                    "); " + std::to_string(v0 - v1) + " mm3 less than before = the hole made round");
             // a blind hole lifted: only its open end's ring becomes a cone, the floor goes with it: the volume goes up
             ss_sketch *s3 = ss_sketch_new();
             ss_sketch_add_circle(s3, cx, cy, R, ss_sketch_new_shape(s3));
             ss_regions *r3 = ss_sketch_regions(s3);
             const P blind_tool = own(ss_extrude_region(r3, 0, &face, -3, 0));
             ss_regions_free(r3);
             ss_sketch_free(s3);
             const P bb = own(ss_boolean(body.get(), blind_tool.get(), SS_SUBTRACT));
             int bh = -1;
             for (int f = 0; bb && f < ss_mesh_face_count(bb.get()); ++f) {
                 double ci[8];
                 if (ss_mesh_face_cylinder(bb.get(), f, ci) && ci[7] == 1) bh = f;
             }
             int nfb = -1;
             const P bl = bh >= 0 ? own(ss_mesh_move_face(bb.get(), bh, M1, &nfb)) : own(nullptr);
             expect(o, bl && ss_mesh_volume(bl.get()) > ss_mesh_volume(bb.get()) + 1,
                    "a blind hole lifted 1.5 mm: the cone adds material, the volume goes up (" +
                    std::to_string(bb ? ss_mesh_volume(bb.get()) : 0) + " -> " + std::to_string(bl ? ss_mesh_volume(bl.get()) : 0) + ")");
             // undo: the bodies before are the same meshes, untouched by the lifts
             expect(o, render(b0.get()) == rd0 && ss_mesh_face_count(b0.get()) == 7 && near(ss_mesh_volume(b0.get()), v0, 0),
                    "undo: the body before the lifts is the very same mesh, unchanged");
             return o;
         }, false},
        {"move face: the owner's R 1.5 hole lifted 1.2 mm: every triangle wound outward (the app draws front faces only), nothing of the shoulder inside the bore, the wall shaded round (step 6.6f, owner)", [] {
             Outcome o = checks();
             // the owner's m6.6e phone test: a dark band with a sawtooth lower edge just below the lifted rim, inside the
             // hole. Host renders with the phone's depth handling (tools/diag/glsim.py) showed the shoulder's back faces
             // just behind the wall winning the 16-bit depth test; the app now uses a 24-bit depth buffer and draws
             // bodies' front faces only (web FrontSide). This checks what that relies on, near a wall and centred.
             for (const double cx : {1.8, 3.0}) {
                 const double W = 6, Dp = 5, H = 5.6, R = 1.5, cy = 2.5;
                 ss_sketch *s1 = ss_sketch_new();
                 ss_sketch_add_rect(s1, 0, 0, W, Dp, nullptr);
                 ss_regions *r1 = ss_sketch_regions(s1);
                 const ss_plane top = {{0, 0, 0}, {1, 0, 0}, {0, 1, 0}, {0, 0, 1}};
                 const P body = own(ss_extrude_region(r1, 0, &top, 0, H));
                 ss_regions_free(r1);
                 ss_sketch_free(s1);
                 ss_sketch *s2 = ss_sketch_new();
                 ss_sketch_add_circle(s2, cx, cy, R, ss_sketch_new_shape(s2));
                 ss_regions *r2 = ss_sketch_regions(s2);
                 const ss_plane face = {{0, 0, H}, {1, 0, 0}, {0, 1, 0}, {0, 0, 1}};
                 const P prism = own(ss_extrude_region(r2, 0, &face, -H, 0));
                 ss_regions_free(r2);
                 ss_sketch_free(s2);
                 const P b0 = own(ss_boolean(body.get(), prism.get(), SS_SUBTRACT));
                 int hole = -1;
                 for (int f = 0; b0 && f < ss_mesh_face_count(b0.get()); ++f) {
                     double ci[8];
                     if (ss_mesh_face_cylinder(b0.get(), f, ci) && ci[7] == 1) hole = f;
                 }
                 const std::string at = "hole at x " + std::to_string(cx).substr(0, 3);
                 expect(o, hole >= 0, at + ": the box has a R 1.5 through hole");
                 if (hole < 0) continue;
                 double fi0[8] = {};
                 ss_mesh_face_info(b0.get(), hole, fi0);
                 double M[16] = {1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1, 0, 0, 0, 1.2, 1};
                 int nf = -1;
                 const P b1 = own(ss_mesh_move_face(b0.get(), hole, M, &nf));
                 expect(o, b1 && ss_mesh_is_solid(b1.get()) == 1, at + ": lifted 1.2 mm, a closed solid");
                 if (!b1) continue;
                 double ci[8] = {}, fi[8] = {};
                 expect(o, nf >= 0 && ss_mesh_face_cylinder(b1.get(), nf, ci) && near(ci[0], R, 1e-6) && ss_mesh_face_info(b1.get(), nf, fi) &&
                        near(fi[0], 2 * kPi * R * H, 1e-4 * 2 * kPi * R * H) && fi[0] > fi0[0],
                        at + ": the hole R 1.5, area 2 pi r h (" + std::to_string(fi0[0]) + " -> " + std::to_string(fi[0]) + " mm2, the owner's 52.694 -> 52.778)");
                 int cnt = 0;
                 float *d = ss_mesh_render_data(b1.get(), 40, &cnt);
                 std::vector<float> rd(d, d + cnt);
                 ss_free(d);
                 std::vector<int> tf(ss_mesh_tri_faces(b1.get(), nullptr, 0));
                 ss_mesh_tri_faces(b1.get(), tf.data(), static_cast<int>(tf.size()));
                 int backward = 0, inside = 0, offRound = 0;
                 for (size_t t = 0; t < tf.size(); ++t) {
                     const float *a = &rd[18 * t], *b = &rd[18 * t + 6], *c = &rd[18 * t + 12];
                     const double u[3] = {b[0] - a[0], b[1] - a[1], b[2] - a[2]}, v[3] = {c[0] - a[0], c[1] - a[1], c[2] - a[2]};
                     const double n[3] = {u[1] * v[2] - u[2] * v[1], u[2] * v[0] - u[0] * v[2], u[0] * v[1] - u[1] * v[0]};
                     if (std::sqrt(n[0] * n[0] + n[1] * n[1] + n[2] * n[2]) < 1e-12) continue;
                     for (int k = 0; k < 3; ++k) {
                         const float *q = &rd[18 * t + 6 * k];
                         if (n[0] * q[3] + n[1] * q[4] + n[2] * q[5] <= 0) ++backward;  // wound against its own shading
                         const double r = std::hypot(q[0] - cx, q[1] - cy);
                         if (tf[t] != nf && r < R - 1e-5) ++inside;  // the shoulder poking into the bore
                         if (tf[t] == nf && std::fabs(q[3] - (cx - q[0]) / r) + std::fabs(q[4] - (cy - q[1]) / r) + std::fabs(q[5]) > 1e-3) ++offRound;
                     }
                 }
                 expect(o, backward == 0, at + ": every triangle wound outward, as its shading faces (front faces only are drawn): " +
                        std::to_string(backward) + " corners against");
                 expect(o, inside == 0 && offRound == 0, at + ": nothing of the shoulder inside the bore (" + std::to_string(inside) +
                        "), the wall shaded round (" + std::to_string(offRound) + " corners off)");
             }
             return o;
         }, false},
        {"move face: a box's end face turned 81, -78 and 65 degrees about an in-plane axis, each on the last result: walls flat, area A / cos, volume kept, found again; and about its normal: area kept, smooth walls, no crossing; folds refused (step 6.6g, owner video 2)", [] {
             Outcome o = checks();
             // the owner's m6.7 video: after 81 degrees the walls came out twisted and the face merged into a wall it met
             // at 9 degrees (R / area wrong), then -78 and 65 made folds that were not refused
             const std::vector<std::array<double, 2>> box = {{0, 0}, {3, 0}, {3, 4.75}, {0, 4.75}};
             for (int axis = 0; axis < 2; ++axis) {
                 P b = sketched_prism(box, 2, 20);
                 int f = end_face(b.get(), 2);
                 double total = 0;
                 for (const double deg : {81.0, -78.0, 65.0}) {
                     double w[8];
                     ss_mesh_face_info(b.get(), f, w);
                     const double c[3] = {w[1], w[2], w[3]}, n[3] = {w[4], w[5], w[6]};
                     double u[3], v[3];
                     face_axes(n, u, v);
                     const auto M = rot_about(axis == 0 ? u : v, deg, c);
                     int nf = -1;
                     P r = own(ss_mesh_move_face(b.get(), f, M.data(), &nf));
                     total += deg;
                     const std::string what = std::string(axis == 0 ? "about u, " : "about v, ") + "turned to " + std::to_string(static_cast<int>(total)) + " degrees";
                     expect(o, r != nullptr, what + ": accepted");
                     if (!r) break;
                     double fi[8] = {}, cy[8];
                     ss_mesh_face_info(r.get(), nf, fi);
                     expect(o, nf >= 0 && fi[7] == 1 && !ss_mesh_face_cylinder(r.get(), nf, cy) && near(fi[0], 14.25 / std::cos(total * kPi / 180), 1e-6 * fi[0]),
                            what + ": the face found again, flat, no radius, area 14.25 / cos (" + std::to_string(fi[0]) + ")");
                     expect(o, ss_mesh_face_count(r.get()) == 6 && all_flat(r.get()) && near(ss_mesh_volume(r.get()), 285, 1e-6),
                            what + ": six flat faces, volume 285 (a turn about the face's centre keeps a prism's volume)");
                     expect(o, ss_mesh_is_solid(r.get()) == 1 && !crosses_itself(r.get()), what + ": a closed solid, no triangle crossing another");
                     b = std::move(r);
                     f = nf;
                 }
             }
             {  // about the normal: a twist (owner 2026-11-10, as 3ds Max); the face keeps its area; volume kept; no crossing
                 P b = sketched_prism(box, 2, 20);
                 int f = end_face(b.get(), 2);
                 double w[8];
                 ss_mesh_face_info(b.get(), f, w);
                 const double c[3] = {w[1], w[2], w[3]}, n[3] = {w[4], w[5], w[6]};
                 int nf = -1;
                 const auto M = rot_about(n, 81, c);
                 P r = own(ss_mesh_move_face(b.get(), f, M.data(), &nf));
                 double fi[8] = {};
                 if (r) ss_mesh_face_info(r.get(), nf, fi);
                 expect(o, r && nf >= 0 && near(fi[0], 14.25, 1e-6) && fi[7] == 1 && ss_mesh_is_solid(r.get()) == 1 && !crosses_itself(r.get()) &&
                        near(ss_mesh_volume(r.get()), 285, 0.002 * 285),
                        "twisted 81 degrees about its normal: the face keeps 14.25 mm2, volume kept (" + std::to_string(r ? ss_mesh_volume(r.get()) : 0) +
                        "), no crossing");
                 for (const double deg : {-78.0, 65.0}) {
                     if (!r) break;
                     ss_mesh_face_info(r.get(), nf, w);
                     const double c2[3] = {w[1], w[2], w[3]}, n2[3] = {w[4], w[5], w[6]};
                     int f2 = -1;
                     const auto M2 = rot_about(n2, deg, c2);
                     P r2 = own(ss_mesh_move_face(r.get(), nf, M2.data(), &f2));
                     if (r2) {
                         double f2i[8] = {};
                         ss_mesh_face_info(r2.get(), f2, f2i);
                         expect(o, f2 >= 0 && near(f2i[0], 14.25, 1e-6) && ss_mesh_is_solid(r2.get()) == 1 && !crosses_itself(r2.get()),
                                "twisted again " + std::to_string(static_cast<int>(deg)) + ": the face keeps its area, no crossing");
                         r = std::move(r2), nf = f2;
                     }
                 }
                 // what must stay refused: turned past edge-on (114 degrees, the video), nearly edge-on (85); a twist is never
                 // refused unless it really crosses itself (owner 2026-11-10)
                 double u[3], v[3];
                 face_axes(n, u, v);
                 for (const auto &bad : {rot_about(u, 114, c), rot_about(u, 85, c)}) {
                     int g = -1;
                     P x = own(ss_mesh_move_face(b.get(), f, bad.data(), &g));
                     expect(o, !x && ss_last_error_code() == SS_ERR_INVALID, "a fold or an edge-on turn is refused as invalid");
                 }
             }
             return o;
         }, false},
        {"move face: the owner's stepped body (notches): pull 17.1 mm, then slide 0.1 / 7.89 / 3.8 mm accepted, tilt 30 degrees gives area / cos 30 with every wall flat and the notches kept, a flat face with no radius (step 6.6g, owner video 1)", [] {
             Outcome o = checks();
             // the owner's m6.7 video: a 0.1 mm slide was refused, 7.89 and 3.8 mm "invalid"; a 30 degree tilt dropped the
             // notches, merged faces and read "R 754.984 mm". Profile area 101.825 mm2 as in the video; on Front and Side
             const std::vector<std::array<double, 2>> st = {{0, 0}, {10, 0}, {10, 4}, {8, 4}, {8, 7.0875}, {10, 7.0875}, {10, 12},
                                                            {0, 12}, {0, 9}, {3, 9}, {3, 5}, {0, 5}};
             for (int plane = 1; plane <= 2; ++plane) {
                 P b = sketched_prism(st, plane, 8);
                 int f = end_face(b.get(), plane);
                 double w[8] = {};
                 ss_mesh_face_info(b.get(), f, w);
                 const std::string on = plane == 1 ? "Front: " : "Side: ";
                 expect(o, f >= 0 && near(w[0], 101.825, 1e-9) && ss_mesh_face_count(b.get()) == 14, on + "the end face is 101.825 mm2, 14 faces");
                 if (f < 0) continue;
                 double n[3] = {w[4], w[5], w[6]}, u[3], v[3];
                 face_axes(n, u, v);
                 double d[3];
                 for (int k = 0; k < 3; ++k) d[k] = 17.1 * n[k];
                 int nf = -1;
                 P pulled = own(ss_mesh_move_face(b.get(), f, shift_by(d).data(), &nf));
                 expect(o, pulled && near(ss_mesh_volume(pulled.get()), 101.825 * 25.1, 1e-6), on + "pulled out 17.1 mm: accepted, volume 101.825 x 25.1");
                 if (!pulled) continue;
                 f = nf;
                 for (const auto &sl : std::vector<std::pair<int, double>>{{1, 0.1}, {1, 7.89}, {0, 3.8}, {1, -0.1}}) {
                     for (int k = 0; k < 3; ++k) d[k] = sl.second * (sl.first == 1 ? v[k] : u[k]);
                     int g = -1;
                     P r = own(ss_mesh_move_face(pulled.get(), f, shift_by(d).data(), &g));
                     double fi[8] = {};
                     if (r) ss_mesh_face_info(r.get(), g, fi);
                     expect(o, r && g >= 0 && near(fi[0], 101.825, 1e-6) && near(ss_mesh_volume(r.get()), 101.825 * 25.1, 1e-6) && ss_mesh_is_solid(r.get()) == 1 &&
                            !crosses_itself(r.get()), on + "slid " + std::to_string(sl.second) + " mm in its plane: accepted, area and volume kept");
                 }
                 ss_mesh_face_info(pulled.get(), f, w);
                 const double c[3] = {w[1], w[2], w[3]};
                 for (const auto &ax : {u, v}) {
                     const auto M = rot_about(ax, 30, c);
                     int g = -1;
                     P r = own(ss_mesh_move_face(pulled.get(), f, M.data(), &g));
                     double fi[8] = {}, cy[8];
                     if (r) ss_mesh_face_info(r.get(), g, fi);
                     expect(o, r && g >= 0 && fi[7] == 1 && !ss_mesh_face_cylinder(r.get(), g, cy) && near(fi[0], 101.825 / std::cos(30 * kPi / 180), 1e-6),
                            on + "tilted 30 degrees: a flat face, no radius, area 101.825 / cos 30 = 117.58 (" + std::to_string(fi[0]) + ")");
                     expect(o, r && ss_mesh_face_count(r.get()) == 14 && all_flat(r.get()) && near(ss_mesh_volume(r.get()), 101.825 * 25.1, 1e-6) &&
                            !crosses_itself(r.get()), on + "tilted 30 degrees: still 14 faces (the notches kept), every wall flat, volume kept");
                 }
             }
             return o;
         }, false},
        {"twist: a face turned about its own normal twists the body as 3ds Max Twist (owner 2026-11-10): box 21.293 x 19.683 x 47.511 at 134, 785; box 190.639 x 175.779 x 1766.132 at 785; 360 + 360 = 720; a pull spreads the same angle; at most 5 degrees per ring; owner's box 3 x 3.6 at -146, -2077 and its end pushed in 9.2, 14.9; the owner's -2077 body 5.86 x 5.23 x 32.83 pushed in 9.2 and 14.9", [] {
             Outcome o = checks();
             struct Box { double w, d, h; };
             // checks one twisted box: every point turned back by Angle x h / L lands on the untwisted box's surface (so it
             // turned by exactly that and kept its distance from the axis: every section the same rectangle); volume
             // kept; the corner edge a helix of slope atan(r x angle / L); rings at most 5 degrees, at least 8; no crossing
             const auto check = [&](const ss_mesh *r, int nf, const Box &b, double L, double deg, const std::string &what) {
                 expect(o, r != nullptr, what + ": not refused");
                 if (!r) return;
                 const double cx = b.w / 2, cy = b.d / 2, rad = deg * kPi / 180, tol = 1e-6 * L;
                 int cnt = 0;
                 float *d = ss_mesh_render_data(r, 0, &cnt);
                 double worst = 0;
                 std::set<long long> levels;
                 std::vector<std::array<double, 2>> corner;  // (h, angle) of points on the corner edge x = w, y = d
                 const double rc = std::hypot(cx, cy);
                 for (int i = 0; i + 6 <= cnt; i += 6) {
                     const double x = d[i] - cx, y = d[i + 1] - cy, h = d[i + 2];
                     const double back = -rad * h / L, xb = x * std::cos(back) - y * std::sin(back), yb = x * std::sin(back) + y * std::cos(back);
                     const double ex = std::fabs(xb) - cx, ey = std::fabs(yb) - cy;  // on the box surface: one side reached, none passed
                     const bool cap = std::fabs(h) < tol || std::fabs(h - L) < tol;
                     const double dev = cap ? std::max({ex, ey, 0.0}) : std::max(std::max(ex, ey), 0.0) + std::min(std::fabs(ex), std::fabs(ey));
                     worst = std::max(worst, dev);
                     if (std::fabs(std::hypot(x, y) - rc) < 1e-5 * rc && xb > 0 && yb > 0) corner.push_back({h, std::atan2(y, x)});  // one corner
                     levels.insert(std::llround(h / L * 1e7));
                 }
                 ss_free(d);
                 expect(o, worst < 1e-4 * std::max(b.w, b.d), what + ": every point turned by angle x h / L about the axis, its distance kept: each section the same rectangle (worst " + std::to_string(worst) + " mm)");
                 const double vol = b.w * b.d * L;
                 expect(o, near(ss_mesh_volume(r), vol, 0.002 * vol), what + ": volume kept (" + std::to_string(ss_mesh_volume(r)) + " of " + std::to_string(vol) + ")");
                 const int rings = static_cast<int>(levels.size()) - 1;
                 const int need = std::max(8, static_cast<int>(std::ceil(std::fabs(deg) / 5 - 1e-9)));
                 expect(o, rings >= need && std::fabs(deg) / std::max(rings, 1) <= 5 + 1e-9, what + ": " + std::to_string(rings) + " rings (at most 5 degrees each, at least 8)");
                 std::sort(corner.begin(), corner.end());
                 double slope = 0;
                 int ns = 0;
                 for (size_t k = 1; k < corner.size(); ++k) {
                     const double dh = corner[k][0] - corner[k - 1][0];
                     if (dh < 1e-6 * L) continue;
                     double da = corner[k][1] - corner[k - 1][1];
                     while (da > kPi) da -= 2 * kPi;
                     while (da < -kPi) da += 2 * kPi;
                     slope += std::atan2(2 * rc * std::sin(std::fabs(da) / 2), dh), ++ns;
                 }
                 const double want = std::atan(rc * std::fabs(rad) / L) * 180 / kPi;
                 if (ns) slope = slope / ns * 180 / kPi;
                 expect(o, ns > 0 && std::fabs(slope - want) < 1.0, what + ": the corner edge a helix sloping " + std::to_string(slope) + " degrees from the axis (expected " + std::to_string(want) + ")");
                 double info[2] = {};
                 expect(o, nf >= 0 && ss_mesh_face_twist(r, nf, info) && near(info[0], deg, 1e-9) && near(info[1], L, 1e-6 * L),
                        what + ": the turned face found again, carrying the angle and the length (" + std::to_string(info[0]) + " degrees, " + std::to_string(info[1]) + " mm)");
                 expect(o, ss_mesh_is_solid(r) == 1 && !crosses_itself(r), what + ": a closed solid, no crossing");
             };
             const auto make = [&](const Box &b) { return sketched_prism({{0, 0}, {b.w, 0}, {b.w, b.d}, {0, b.d}}, 0, b.h); };
             const Box b1{21.293, 19.683, 47.511}, b2{190.639, 175.779, 1766.132};
             {   // 1. box 1, top face 134 degrees (slope about 36)
                 P b = make(b1);
                 int f = end_face(b.get(), 0), nf = -1;
                 P r = own(ss_mesh_twist_face(b.get(), f, 134, 0, &nf));
                 check(r.get(), nf, b1, b1.h, 134, "box 1 at 134 degrees");
             }
             {   // 2. box 2, 785 degrees: 2.18 turns, pitch about 810 mm, slope about 45
                 P b = make(b2);
                 int f = end_face(b.get(), 0), nf = -1;
                 P r = own(ss_mesh_twist_face(b.get(), f, 785, 0, &nf));
                 check(r.get(), nf, b2, b2.h, 785, "box 2 at 785 degrees");
                 expect(o, near(785.0 / 360, 2.18, 0.005) && near(360 * b2.h / 785, 810, 1), "box 2: 2.18 turns, 1 turn / 810 mm");
             }
             {   // 3. box 1 at 785: pitch about 22 mm, slope about 77, still smooth
                 P b = make(b1);
                 int f = end_face(b.get(), 0), nf = -1;
                 P r = own(ss_mesh_twist_face(b.get(), f, 785, 0, &nf));
                 check(r.get(), nf, b1, b1.h, 785, "box 1 at 785 degrees");
                 expect(o, near(360 * b1.h / 785, 21.79, 0.01), "box 1 at 785: 1 turn / 21.8 mm");
             }
             {   // 4. 360 then 360 on the same face = 720
                 P b = make(b1);
                 int f = end_face(b.get(), 0), n1 = -1, n2 = -1, n3 = -1;
                 P a = own(ss_mesh_twist_face(b.get(), f, 360, 0, &n1));
                 P a2 = a ? own(ss_mesh_twist_face(a.get(), n1, 360, 0, &n2)) : own(nullptr);
                 P c = own(ss_mesh_twist_face(b.get(), f, 720, 0, &n3));
                 check(a2.get(), n2, b1, b1.h, 720, "360 then 360");
                 const auto rd = [](const ss_mesh *m) { int cnt = 0; float *d = ss_mesh_render_data(m, 0, &cnt); std::vector<float> v(d, d + cnt); ss_free(d); return v; };
                 expect(o, a2 && c && rd(a2.get()) == rd(c.get()), "360 then 360 gives the very same body as 720");
             }
             {   // 5. box 1 twisted 134, then its top face pulled to twice the length: still 134, over the new length
                 P b = make(b1);
                 int f = end_face(b.get(), 0), nf = -1, f2 = -1;
                 P r = own(ss_mesh_twist_face(b.get(), f, 134, 0, &nf));
                 const double up[16] = {1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1, 0, 0, 0, b1.h, 1};
                 P p2 = r ? own(ss_mesh_move_face(r.get(), nf, up, &f2)) : own(nullptr);
                 check(p2.get(), f2, Box{b1.w, b1.d, 2 * b1.h}, 2 * b1.h, 134, "twisted 134 then pulled to twice the length");
             }
             {   // 6. owner's m6.6g check 1: negative turns lost about 0.34 % (each wall cell split on its inner diagonal
                 // when turned this way): the phone test's box 3 x 3.6 (face 10.8 mm2), within the tolerance either way now
                 const Box b3{3, 3.6, 1006.304 / 10.8};
                 for (double deg : {-146.0, -2077.0}) {
                     P b = make(b3);
                     int f = end_face(b.get(), 0), nf = -1;
                     P r = own(ss_mesh_twist_face(b.get(), f, deg, 0, &nf));
                     check(r.get(), nf, b3, b3.h, deg, "owner's box at " + std::to_string(static_cast<int>(deg)) + " degrees");
                 }
             }
             {   // 7. the twisted end face pushed in along the axis by d (the gizmo's arrow: the face normal from
                 // ss_mesh_face_info): volume = section area x (L - d), the same total angle, the face at L - d
                 const Box b3{3, 3.6, 1006.304 / 10.8};
                 P b = make(b3);
                 int f = end_face(b.get(), 0), nf = -1;
                 P t = own(ss_mesh_twist_face(b.get(), f, -2077, 0, &nf));
                 const auto push = [&](const ss_mesh *m, int face, double d, int *out) {
                     double w[8] = {};
                     ss_mesh_face_info(m, face, w);
                     const double M[16] = {1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1, 0, -d * w[4], -d * w[5], -d * w[6], 1};
                     return own(ss_mesh_move_face(m, face, M, out));
                 };
                 int f1 = -1, f2 = -1, f3 = -1;
                 P a = t ? push(t.get(), nf, 9.2, &f1) : own(nullptr);
                 check(a.get(), f1, Box{b3.w, b3.d, b3.h - 9.2}, b3.h - 9.2, -2077, "twisted -2077, end face pushed in 9.2");
                 P a2 = a ? push(a.get(), f1, 14.9, &f2) : own(nullptr);
                 check(a2.get(), f2, Box{b3.w, b3.d, b3.h - 24.1}, b3.h - 24.1, -2077, "then 14.9 more");
                 P c = t ? push(t.get(), nf, 14.9, &f3) : own(nullptr);
                 check(c.get(), f3, Box{b3.w, b3.d, b3.h - 14.9}, b3.h - 14.9, -2077, "twisted -2077, end face pushed in 14.9");
                 for (const auto &[m, face, d] : {std::make_tuple(a.get(), f1, 9.2), std::make_tuple(a2.get(), f2, 24.1), std::make_tuple(c.get(), f3, 14.9)}) {
                     double w[8] = {};
                     const bool got = m && face >= 0 && ss_mesh_face_info(m, face, w);
                     expect(o, got && std::fabs(w[3] - (b3.h - d)) < 1e-9 * b3.h,
                            "pushed in " + std::to_string(d) + ": the face moved by exactly that (now at " + std::to_string(w[3]) + " of " + std::to_string(b3.h - d) + ")");
                 }
             }
             {   // 8. owner's m6.6g check 2, corrected 2026-11-10: the -2077 video's body was about 5.86 x 5.23 x 32.83
                 // (1,006.304 mm3, area 789.52 mm2, 5.69 mm x 5.77 turns); its end face pushed in 9.2 and 14.9 mm read
                 // 796.5 and 569.4 mm3 on the phone (the label ahead of the result on screen); section x (L - d) is
                 // 724.2 and 549.5
                 const Box b4{5.86, 5.23, 32.83};
                 P b = make(b4);
                 int f = end_face(b.get(), 0), nf = -1;
                 P t = own(ss_mesh_twist_face(b.get(), f, -2077, 0, &nf));
                 check(t.get(), nf, b4, b4.h, -2077, "the owner's -2077 body 5.86 x 5.23 x 32.83");
                 for (double d : {9.2, 14.9}) {
                     double w[8] = {};
                     if (t) ss_mesh_face_info(t.get(), nf, w);
                     const double M[16] = {1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1, 0, -d * w[4], -d * w[5], -d * w[6], 1};
                     int f2 = -1;
                     P r = t ? own(ss_mesh_move_face(t.get(), nf, M, &f2)) : own(nullptr);
                     const std::string what = "the owner's -2077 body pushed in " + std::to_string(d);
                     check(r.get(), f2, Box{b4.w, b4.d, b4.h - d}, b4.h - d, -2077, what);
                     const double want = b4.w * b4.d * (b4.h - d), v = r ? ss_mesh_volume(r.get()) : 0;
                     double q[8] = {};
                     const bool got = r && f2 >= 0 && ss_mesh_face_info(r.get(), f2, q);
                     expect(o, near(v, want, 0.002 * want) && got && std::fabs(q[3] - (b4.h - d)) < 1e-9 * b4.h,
                            what + ": " + std::to_string(v) + " mm3 (section x (L - d) " + std::to_string(want) + "), the face moved by exactly " + std::to_string(d));
                 }
             }
             return o;
         }, false},
        {"files: bodies to the .ss vp / tv and back, a seam scrap cleaned, an open mesh refused, binary STL and OBJ (step 7.1; web C.serialize, C.deserialize + clean, stlBinary, objText)", [] {
             Outcome o = checks();
             // a body through the file: encoded (welded points, full doubles), read back (Manifold, web clean): a closed
             // solid, the same volume and the same faces
             const auto through = [&](const ss_mesh *m, const std::string &what, bool same_faces) -> P {
                 double *vp = nullptr;
                 int *tv = nullptr, nv = 0, nt = 0;
                 const bool enc = m && ss_mesh_encode(m, &vp, &nv, &tv, &nt) == 1 && nv > 0 && nt == ss_mesh_triangle_count(m);
                 expect(o, enc, what + ": written as " + std::to_string(nv) + " points, " + std::to_string(nt) + " triangles");
                 // the triangles as the mesh draws them (render order, corners exact)
                 int cnt = 0;
                 float *rd = enc ? ss_mesh_render_data(m, 0, &cnt) : nullptr;
                 bool same = rd && cnt == 18 * nt;
                 for (int t = 0; same && t < nt; ++t)
                     for (int k = 0; k < 3 && same; ++k)
                         for (int c = 0; c < 3 && same; ++c) same = rd[18 * t + 6 * k + c] == static_cast<float>(vp[3 * tv[3 * t + k] + c]);
                 ss_free(rd);
                 expect(o, same, what + ": the written triangles are the body's own, corner by corner");
                 P r = own(enc ? ss_mesh_decode(vp, nv, tv, nt) : nullptr);
                 ss_free(vp);
                 ss_free(tv);
                 const double v0 = m ? ss_mesh_volume(m) : 0, v1 = r ? ss_mesh_volume(r.get()) : 0;
                 // the volume exact to 1e-9; where the web clean took slivers away, to 1e-7 (the lifted hole: 578 of
                 // 38,920 triangles, 7e-9)
                 const int gone = r ? nt - ss_mesh_triangle_count(r.get()) : 0;
                 char rel[32];
                 std::snprintf(rel, sizeof rel, "%.2g", v0 > 0 ? std::fabs(v1 - v0) / v0 : 0.0);
                 expect(o, r && ss_mesh_is_solid(r.get()) == 1 && near(v1, v0, (gone ? 1e-7 : 1e-9) * v0),
                        what + ": read back a closed solid, the same volume (" + std::to_string(v1) + " of " + std::to_string(v0) +
                            ", " + rel + " apart, " + std::to_string(gone) + " sliver triangles cleaned)");
                 const int f0 = m ? ss_mesh_face_count(m) : -1, f1 = r ? ss_mesh_face_count(r.get()) : -2;
                 if (same_faces) expect(o, f0 == f1, what + ": the same faces (" + std::to_string(f1) + " of " + std::to_string(f0) + ")");
                 return r;
             };
             // 1. a box; 2. the owner's box with a R 1.118 hole (6.6e, made as the app makes it); 3. that hole lifted 1.5
             // mm; 4. the holed box mirrored
             const P bx = own(ss_box(0, 0, 0, 10, 20, 30));
             through(bx.get(), "box 10 x 20 x 30", true);
             const double W = 6, Dp = 5, H = 5, R = 1.118, cx = 1.5, cy = 2.5;
             ss_sketch *s1 = ss_sketch_new();
             ss_sketch_add_rect(s1, 0, 0, W, Dp, nullptr);
             ss_regions *r1 = ss_sketch_regions(s1);
             const ss_plane top = {{0, 0, 0}, {1, 0, 0}, {0, 1, 0}, {0, 0, 1}};
             const P body = own(ss_extrude_region(r1, 0, &top, 0, H));
             ss_regions_free(r1);
             ss_sketch *s2 = ss_sketch_new();
             ss_sketch_add_circle(s2, cx, cy, R, ss_sketch_new_shape(s2));
             ss_regions *r2 = ss_sketch_regions(s2);
             const ss_plane face = {{0, 0, H}, {1, 0, 0}, {0, 1, 0}, {0, 0, 1}};
             const P prism = own(ss_extrude_region(r2, 0, &face, -H, 0));
             ss_regions_free(r2);
             ss_sketch_free(s1);
             ss_sketch_free(s2);
             const P holed = own(ss_boolean(body.get(), prism.get(), SS_SUBTRACT));
             const P back = through(holed.get(), "box with a R 1.118 hole", true);
             int hole = -1;
             for (int f = 0; back && f < ss_mesh_face_count(back.get()); ++f) {
                 double ci[8];
                 if (ss_mesh_face_cylinder(back.get(), f, ci) && ci[7] == 1 && near(ci[0], R, 1e-3)) hole = f;
             }
             expect(o, hole >= 0, "box with a hole, read back: the hole is still one round face, R 1.118");
             int h0 = -1;
             for (int f = 0; holed && f < ss_mesh_face_count(holed.get()); ++f) {
                 double ci[8];
                 if (ss_mesh_face_cylinder(holed.get(), f, ci) && ci[7] == 1) h0 = f;
             }
             const double up[16] = {1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1, 0, 0, 0, 1.5, 1};
             int nf = -1;
             const P lifted = h0 >= 0 ? own(ss_mesh_move_face(holed.get(), h0, up, &nf)) : own(nullptr);
             // the file keeps no face runs (as the web build): the lifted hole's faces are found again from the mesh
             const P lb = through(lifted.get(), "the hole lifted 1.5 mm", false);
             int lh = -1;
             for (int f = 0; lb && f < ss_mesh_face_count(lb.get()); ++f) {
                 double ci[8];
                 if (ss_mesh_face_cylinder(lb.get(), f, ci) && ci[7] == 1 && near(ci[0], R, 1e-3)) lh = f;
             }
             expect(o, lh >= 0, "the lifted hole, read back: still one round face, R 1.118 (faces " +
                                    std::to_string(lb ? ss_mesh_face_count(lb.get()) : 0) + " of " + std::to_string(lifted ? ss_mesh_face_count(lifted.get()) : 0) + ")");
             double Mm[16];
             const double mp[3] = {0, 0, 0}, mn[3] = {1, 0, 0};
             ss_mat_mirror(mp, mn, Mm);
             const P mir = own(ss_mesh_transform(holed.get(), Mm));
             through(mir.get(), "box with a hole, mirrored", true);
             // a web file's points are float32: read back the holed box with its points rounded so
             {
                 double *vp = nullptr;
                 int *tv = nullptr, nv = 0, nt = 0;
                 ss_mesh_encode(holed.get(), &vp, &nv, &tv, &nt);
                 for (int i = 0; vp && i < 3 * nv; ++i) vp[i] = static_cast<float>(vp[i]);
                 const P f32 = own(vp ? ss_mesh_decode(vp, nv, tv, nt) : nullptr);
                 const double v0 = ss_mesh_volume(holed.get());
                 expect(o, f32 && ss_mesh_is_solid(f32.get()) == 1 && near(ss_mesh_volume(f32.get()), v0, 1e-6 * v0),
                        "points rounded to float32 as the web build writes them: a closed solid, the volume within 1e-6");
                 ss_free(vp);
                 ss_free(tv);
             }
             // 5. a seam scrap (a point a hair off a box edge, two slivers): removed on load (web clean)
             std::vector<double> sv = {0, 0, 0, 10, 0, 0, 10, 10, 0, 0, 10, 0, 0, 0, 10, 10, 0, 10, 10, 10, 10, 0, 10, 10, 5, -1e-9, 10};
             std::vector<int> st = {0, 2, 1, 0, 3, 2, 4, 8, 6, 8, 5, 6, 4, 6, 7, 0, 1, 5, 0, 5, 8, 0, 8, 4, 3, 7, 6, 3, 6, 2, 0, 4, 7, 0, 7, 3, 1, 2, 6, 1, 6, 5};
             const P scrap = own(ss_mesh_decode(sv.data(), 9, st.data(), 14));
             expect(o, scrap && ss_mesh_triangle_count(scrap.get()) == 12 && near(ss_mesh_volume(scrap.get()), 1000, 1e-6),
                    "a box with a seam scrap: read back as 12 triangles, volume 1000 (" + std::to_string(scrap ? ss_mesh_triangle_count(scrap.get()) : 0) + ")");
             // 6. not a closed solid: refused (the web build skips such a body and counts it)
             const P open = own(ss_mesh_decode(sv.data(), 9, st.data(), 13));
             expect(o, !open && ss_last_error_code() == SS_ERR_INVALID, "a box with a triangle missing: refused, not a closed solid");
             st[5] = 9;
             const P bad = own(ss_mesh_decode(sv.data(), 9, st.data(), 14));
             expect(o, !bad && ss_last_error_code() == SS_ERR_INVALID, "a triangle with a corner that does not exist: refused");
             // 7. binary STL of two bodies (web stlBinary): header, count, 50 bytes a triangle, unit outward normals,
             // corners as the bodies (float32, little-endian)
             const ss_mesh *two[2] = {bx.get(), holed.get()};
             int sz = 0;
             unsigned char *stl = ss_stl_binary(two, 2, nullptr, &sz);
             const int n1 = ss_mesh_triangle_count(bx.get()), n2 = ss_mesh_triangle_count(holed.get());
             const auto u32 = [&](int off) { return static_cast<std::uint32_t>(stl[off]) | stl[off + 1] << 8 | stl[off + 2] << 16 | static_cast<std::uint32_t>(stl[off + 3]) << 24; };
             const auto f32 = [&](int off) { const std::uint32_t u = u32(off); float f; std::memcpy(&f, &u, 4); return f; };
             expect(o, stl && sz == 84 + 50 * (n1 + n2) && std::string(reinterpret_cast<char *>(stl)) == "SolidSketch Android binary STL" &&
                           u32(80) == static_cast<std::uint32_t>(n1 + n2),
                    "STL: header \"SolidSketch Android binary STL\", " + std::to_string(n1 + n2) + " triangles, 84 + 50 bytes each");
             bool stl_ok = stl != nullptr;
             int off = 84;
             for (int b = 0; b < 2 && stl_ok; ++b) {
                 int cnt = 0;
                 float *rd = ss_mesh_render_data(two[b], 0, &cnt);
                 for (int t = 0; t < cnt / 18 && stl_ok; ++t, off += 50) {
                     const float nx = f32(off), ny = f32(off + 4), nz = f32(off + 8);
                     stl_ok = std::fabs(std::sqrt(nx * nx + ny * ny + nz * nz) - 1) < 1e-6 &&
                              std::fabs(nx - rd[18 * t + 3]) + std::fabs(ny - rd[18 * t + 4]) + std::fabs(nz - rd[18 * t + 5]) < 1e-5 &&
                              stl[off + 48] == 0 && stl[off + 49] == 0;
                     for (int k = 0; k < 3 && stl_ok; ++k)
                         for (int c = 0; c < 3 && stl_ok; ++c) stl_ok = f32(off + 12 + 12 * k + 4 * c) == rd[18 * t + 6 * k + c];
                 }
                 ss_free(rd);
             }
             expect(o, stl_ok && off == sz, "STL: every normal unit and outward (the body's own), every corner the body's, attribute 0");
             ss_free(stl);
             // 8. OBJ (web objText): "# SolidSketch Android", per body "o body_k", its points and 1-based triangles
             char *obj = ss_obj_text(two, 2, nullptr, &sz);
             std::vector<double> pts;
             std::vector<int> fs;
             int objs = 0;
             const std::string txt = obj ? obj : "";
             ss_free(obj);
             for (size_t p = 0; p < txt.size();) {
                 size_t e = txt.find('\n', p);
                 if (e == std::string::npos) e = txt.size();
                 const std::string line = txt.substr(p, e - p);
                 p = e + 1;
                 if (line.rfind("o body_", 0) == 0) ++objs;
                 else if (line.rfind("v ", 0) == 0) {
                     const char *c = line.c_str() + 2;
                     char *end = nullptr;
                     for (int k = 0; k < 3; ++k) pts.push_back(std::strtod(c, &end)), c = end;
                 } else if (line.rfind("f ", 0) == 0) {
                     const char *c = line.c_str() + 2;
                     char *end = nullptr;
                     for (int k = 0; k < 3; ++k) fs.push_back(static_cast<int>(std::strtol(c, &end, 10))), c = end;
                 }
             }
             double *v1 = nullptr, *v2 = nullptr;
             int *t1 = nullptr, *t2 = nullptr, nv1 = 0, nv2 = 0, nt1 = 0, nt2 = 0;
             ss_mesh_encode(bx.get(), &v1, &nv1, &t1, &nt1);
             ss_mesh_encode(holed.get(), &v2, &nv2, &t2, &nt2);
             bool obj_ok = txt.rfind("# SolidSketch Android\no body_1\n", 0) == 0 && objs == 2 &&
                           pts.size() == 3u * (nv1 + nv2) && fs.size() == 3u * (nt1 + nt2);
             for (int i = 0; obj_ok && i < 3 * nv1; ++i) obj_ok = pts[i] == v1[i];
             for (int i = 0; obj_ok && i < 3 * nv2; ++i) obj_ok = pts[3 * nv1 + i] == v2[i];
             for (int i = 0; obj_ok && i < 3 * nt1; ++i) obj_ok = fs[i] == t1[i] + 1;
             for (int i = 0; obj_ok && i < 3 * nt2; ++i) obj_ok = fs[3 * nt1 + i] == t2[i] + 1 + nv1;
             expect(o, obj_ok, "OBJ: \"# SolidSketch Android\", o body_1 and body_2, every point exact, triangles numbered across the bodies");
             ss_free(v1), ss_free(v2), ss_free(t1), ss_free(t2);
             return o;
         }, false},
        {"files: golden file 3, the web build v27's crankshaft.ss (owner, M7 answer 12): 1 body read back a closed solid, about 1112.6 cm3 within 0.1 %, 350 x 100 x 110 mm (not run when tests/models/crankshaft.ss is not there)", [] {
             Outcome o = checks();
             golden_crankshaft(o);
             return o;
         }, false},
        {"files: the exported STL of a box and of a two-body model holds the bodies' volume (step 7.4, web exportModel)", [] {
             Outcome o = checks();
             // the volume worked out from the STL itself (float32 corners) against the bodies' exact volume
             const auto stl_volume = [](const unsigned char *p, int size, int *count) {
                 const auto f32 = [&](int off) { std::uint32_t u = 0; for (int k = 0; k < 4; ++k) u |= static_cast<std::uint32_t>(p[off + k]) << (8 * k); float f; std::memcpy(&f, &u, 4); return static_cast<double>(f); };
                 std::uint32_t n = 0;
                 for (int k = 0; k < 4; ++k) n |= static_cast<std::uint32_t>(p[80 + k]) << (8 * k);
                 *count = static_cast<int>(n);
                 double v = 0;
                 for (std::uint32_t t = 0; t < n && 84 + 50 * (t + 1) <= static_cast<std::uint32_t>(size); ++t) {
                     const int o = 84 + 50 * static_cast<int>(t) + 12;
                     const double ax = f32(o), ay = f32(o + 4), az = f32(o + 8), bx = f32(o + 12), by = f32(o + 16), bz = f32(o + 20),
                                  cx = f32(o + 24), cy = f32(o + 28), cz = f32(o + 32);
                     v += ax * (by * cz - bz * cy) - ay * (bx * cz - bz * cx) + az * (bx * cy - by * cx);
                 }
                 return v / 6;
             };
             const P bx = own(ss_box(0, 0, 0, 12.5, 20, 7.25));
             const P cyl = own(ss_cylinder(30, 0, 0, 4, 10, 64));
             const P holed = own(ss_boolean(bx.get(), own(ss_cylinder(6, 10, -1, 2, 10, 48)).get(), SS_SUBTRACT));
             struct Case { std::string what; std::vector<const ss_mesh *> bodies; };
             for (const Case &c : {Case{"a box", {bx.get()}}, Case{"a holed box and a cylinder", {holed.get(), cyl.get()}}}) {
                 int size = 0, count = 0, tris = 0;
                 double want = 0;
                 for (const ss_mesh *m : c.bodies) want += ss_mesh_volume(m), tris += ss_mesh_triangle_count(m);
                 unsigned char *stl = ss_stl_binary(c.bodies.data(), static_cast<int>(c.bodies.size()), nullptr, &size);
                 const double v = stl ? stl_volume(stl, size, &count) : 0;
                 expect(o, stl && count == tris && size == 84 + 50 * tris && near(v, want, 1e-5 * want),
                        c.what + ": " + std::to_string(count) + " triangles, volume from the STL " + std::to_string(v) + " of " + std::to_string(want));
                 ss_free(stl);
             }
             return o;
         }, false},
        {"bend: a bar 2 x 2 x 16 bent at 7 mm round R 3 by 90 degrees as a tube bender (owner 6.6h, 2026-11-12): arc 4.71, free leg 4.29, the free end turned exactly 90, volume kept, the section in the arc still 2 x 2; R 0.6 refused; the angle stops at (16 - 7) / R; down mirrors up; a tube keeps its hole round", [] {
             Outcome o = checks();
             const P bar = own(ss_box(0, 0, 0, 16, 2, 2));
             double fr[14] = {};
             expect(o, ss_mesh_bend_frame(bar.get(), fr) == 1 && near(fr[10], 1, 1e-12) && near(fr[12], 1, 1e-12) && near(fr[3], 1, 1e-12) && near(fr[6], 16, 1e-12) &&
                           near(fr[1], 1, 1e-12) && near(fr[2], 1, 1e-12) && near(fr[9], 1, 1e-12),
                    "the bend frame: along the 16 mm length, the neutral axis through the section's middle, up = +Z");
             const double R = 3, start = 7, phi = kPi / 2;
             const double up[3] = {fr[7], fr[8], fr[9]}, down[3] = {-fr[7], -fr[8], -fr[9]};
             double app = 0;
             const P b = own(ss_mesh_bend(bar.get(), fr, fr + 3, up, start, R, 90, 0, &app));
             expect(o, b && ss_mesh_is_solid(b.get()) == 1 && near(app, 90, 1e-9), "bent 90 degrees up: a closed solid");
             if (!b) return o;
             const double arc = R * phi, leg = 16 - start - arc;
             expect(o, near(arc, 4.712, 5e-4) && near(leg, 4.288, 5e-4), "arc 4.71 mm, free leg 4.29 mm");
             // the free end: its face turned exactly 90 degrees (now facing up), at the end of the straight free leg
             int endf = -1;
             double q[8] = {};
             for (int f = 0; f < ss_mesh_face_count(b.get()); ++f) {
                 double w[8];
                 ss_mesh_face_info(b.get(), f, w);
                 if (w[7] == 1 && w[6] > 1 - 1e-12) endf = f, std::copy(w, w + 8, q);
             }
             expect(o, endf >= 0 && near(q[0], 4, 1e-9) && near(q[1], start + R, 1e-9) && near(q[2], 1, 1e-9) && near(q[3], 1 + R + leg, 1e-9) &&
                           std::fabs(q[4]) < 1e-12 && std::fabs(q[5]) < 1e-12,
                    "the free end face 2 x 2 turned exactly 90 degrees, at the end of the 4.29 mm free leg (" + std::to_string(q[1]) + ", " + std::to_string(q[3]) + ")");
             const double v = ss_mesh_volume(b.get());
             expect(o, near(v, 64, 0.001 * 64), "volume kept: " + std::to_string(v) + " of 64 mm3 (the chord of 3 degree rings)");
             expect(o, ss_mesh_face_count(b.get()) == 6 && !crosses_itself(b.get()), "6 faces (a bent wall stays one face), no crossing");
             // the section at the arc's middle (45 degrees round the centre): radially from R - 1 to R + 1, across 0 to 2
             const double cx = start, cz = 1 + R;
             int cnt = 0;
             float *d = ss_mesh_render_data(b.get(), 0, &cnt);
             double rlo = INFINITY, rhi = -INFINITY, ylo = INFINITY, yhi = -INFINITY;
             int mid = 0;
             for (int i = 0; i + 6 <= cnt; i += 6) {
                 const double x = d[i] - cx, y = d[i + 1], z = d[i + 2] - cz;
                 if (std::fabs(std::atan2(x, -z) - phi / 2) > 1e-4 || x <= 0) continue;
                 const double r = std::hypot(x, z);
                 rlo = std::min(rlo, r), rhi = std::max(rhi, r), ylo = std::min(ylo, y), yhi = std::max(yhi, y), ++mid;
             }
             ss_free(d);
             expect(o, mid > 0 && near(rlo, R - 1, 1e-4) && near(rhi, R + 1, 1e-4) && near(ylo, 0, 1e-4) && near(yhi, 2, 1e-4),
                    "the section at the arc's middle is still 2 x 2 (radius " + std::to_string(rlo) + " to " + std::to_string(rhi) + ", across " +
                        std::to_string(ylo) + " to " + std::to_string(yhi) + ")");
             // R not larger than half the thickness (1 mm): refused
             const P bad = own(ss_mesh_bend(bar.get(), fr, fr + 3, up, start, 0.6, 90, 0, &app));
             expect(o, !bad && ss_last_error_code() == SS_ERR_INVALID && std::string(ss_last_error()) == "invalid · R < half thickness",
                    "R 0.6 refused: invalid · R < half thickness");
             // the angle stops where the free part is used up: (16 - 7) / R rad
             const P most = own(ss_mesh_bend(bar.get(), fr, fr + 3, up, start, R, 400, 0, &app));
             expect(o, most && near(app, (16 - start) / R * 180 / kPi, 1e-9) && near(ss_mesh_volume(most.get()), 64, 0.001 * 64),
                    "asked 400 degrees: stops at " + std::to_string(app) + " = (16 - 7) / 3 rad, volume kept");
             // down mirrors up across the middle plane z = 1: the same volume, the box mirrored, the free end mirrored
             // (the points on the flat side walls come from the box's own triangulation, which is not mirrored)
             const P dn = own(ss_mesh_bend(bar.get(), fr, fr + 3, down, start, R, 90, 0, &app));
             const auto box_of = [](const ss_mesh *m) {
                 int c = 0;
                 float *x = ss_mesh_render_data(m, 0, &c);
                 std::array<double, 6> bb{INFINITY, INFINITY, INFINITY, -INFINITY, -INFINITY, -INFINITY};
                 for (int i = 0; i + 6 <= c; i += 6)
                     for (int k = 0; k < 3; ++k) bb[k] = std::min<double>(bb[k], x[i + k]), bb[3 + k] = std::max<double>(bb[3 + k], x[i + k]);
                 ss_free(x);
                 return bb;
             };
             double qd[8] = {};
             for (int f = 0; dn && f < ss_mesh_face_count(dn.get()); ++f) {
                 double w[8];
                 ss_mesh_face_info(dn.get(), f, w);
                 if (w[7] == 1 && w[6] < -1 + 1e-12) std::copy(w, w + 8, qd);
             }
             const auto bu = box_of(b.get());
             const auto bd = dn ? box_of(dn.get()) : bu;
             expect(o, dn && ss_mesh_is_solid(dn.get()) == 1 && near(ss_mesh_volume(dn.get()), v, 1e-12 * v) &&
                           near(bd[0], bu[0], 1e-6) && near(bd[3], bu[3], 1e-6) && near(bd[2], 2 - bu[5], 1e-6) && near(bd[5], 2 - bu[2], 1e-6) &&
                           near(qd[1], q[1], 1e-9) && near(qd[3], 2 - q[3], 1e-9) && near(qd[0], 4, 1e-9),
                    "bending down mirrors bending up (volume, box, the free end at z " + std::to_string(qd[3]) + " facing down)");
             // a tube (a bar 4 x 4 x 20 with a R 1 hole along it), bent at 7 round R 5 by 90: the hole stays round in the
             // section at the arc's middle
             const P tube = own(ss_boolean(own(ss_box(0, 0, 0, 20, 4, 4)).get(), own(ss_mesh_transform(own(ss_cylinder(0, 0, -1, 1, 22, 64)).get(),
                 std::array<double, 16>{0, 0, -1, 0, 0, 1, 0, 0, 1, 0, 0, 0, -1, 2, 2, 1}.data())).get(), SS_SUBTRACT));
             double tf[14] = {};
             ss_mesh_bend_frame(tube.get(), tf);
             const double tup[3] = {tf[7], tf[8], tf[9]};
             const P bt = tube ? own(ss_mesh_bend(tube.get(), tf, tf + 3, tup, 7, 5, 90, 0, &app)) : own(nullptr);
             const double tv0 = tube ? ss_mesh_volume(tube.get()) : 0;
             expect(o, bt && ss_mesh_is_solid(bt.get()) == 1 && near(ss_mesh_volume(bt.get()), tv0, 0.001 * tv0) && near(tf[3], 1, 1e-12),
                    "the tube bent: a closed solid, volume kept (" + std::to_string(bt ? ss_mesh_volume(bt.get()) : 0) + " of " + std::to_string(tv0) + ")");
             int hole = 0;
             double worst = 0;
             if (bt) {
                 float *x = ss_mesh_render_data(bt.get(), 0, &cnt);
                 for (int i = 0; i + 6 <= cnt; i += 6) {
                     const double px = x[i] - 7, py = x[i + 1] - 2, pz = x[i + 2] - (2 + 5);
                     if (std::fabs(std::atan2(px, -pz) - kPi / 4) > 1e-4 || px <= 0) continue;
                     const double ys = 5 - std::hypot(px, pz);  // across the section, towards the centre
                     const double rr = std::hypot(ys, py);
                     // on the hole's 64-sided polygon: from its sides' middles (cos(pi / 64)) to its corners (1)
                     if (rr < 1.5) worst = std::max(worst, rr > 1 ? rr - 1 : std::max(0.0, std::cos(kPi / 64) - rr)), ++hole;
                 }
                 ss_free(x);
             }
             expect(o, hole >= 8 && worst < 1e-6, "the hole stays round in the section at the arc's middle: " + std::to_string(hole) +
                                                     " points, all on its 64-sided polygon of R 1 (worst " + std::to_string(worst) + ")");
             return o;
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

// M10 Sky: each K has its own case file and a fixed number range (docs/sky/RANGES.md): index = block start + position.
// Numbers between the blocks are empty (no name); the runners skip them.
#define SKY_BLOCK(fn, file) const std::vector<Case> &fn() { static const std::vector<Case> all = {
SKY_BLOCK(sky_k2, "sky_tests.inc")
#include "sky_tests.inc"
}; return all; }
SKY_BLOCK(sky_k3, "sky_tests_k3.inc")
#include "sky_tests_k3.inc"
}; return all; }
SKY_BLOCK(sky_k4, "sky_tests_k4.inc")
#include "sky_tests_k4.inc"
}; return all; }
SKY_BLOCK(sky_k5, "sky_tests_k5.inc")
#include "sky_tests_k5.inc"
}; return all; }
SKY_BLOCK(sky_k6, "sky_tests_k6.inc")
#include "sky_tests_k6.inc"
}; return all; }
SKY_BLOCK(sky_k7, "sky_tests_k7.inc")
#include "sky_tests_k7.inc"
}; return all; }
SKY_BLOCK(sky_k8, "sky_tests_k8.inc")
#include "sky_tests_k8.inc"
}; return all; }
SKY_BLOCK(sky_lf, "sky_tests_lf.inc")
#include "sky_tests_lf.inc"
}; return all; }
SKY_BLOCK(scene, "scene_tests.inc")
#include "scene_tests.inc"
}; return all; }
SKY_BLOCK(clay_cases, "clay_tests.inc")
#include "clay_tests.inc"
}; return all; }
#undef SKY_BLOCK

} // namespace suite
} // namespace ss

using namespace ss::suite;
namespace {
const std::vector<Case> &cases() { return test_cases(); }
struct SkyBlock { int start; const std::vector<Case> &(*list)(); };
const SkyBlock kSkyBlocks[] = {{1000, sky_k2}, {1100, sky_k3}, {1200, sky_k4}, {1300, sky_k5},
                               {1400, sky_k6}, {1500, sky_k7}, {1600, sky_k8}, {1700, sky_lf}, {1800, scene}, {1900, clay_cases}};
const Case *case_at(int i) {
    if (i >= 0 && i < static_cast<int>(cases().size())) return &cases()[i];
    for (const SkyBlock &b : kSkyBlocks) {
        const std::vector<Case> &l = b.list();
        if (l.size() > 100) std::abort();  // a block overflowed its range: give the K a new range in RANGES.md
        if (i >= b.start && i < b.start + static_cast<int>(l.size())) return &l[static_cast<size_t>(i - b.start)];
    }
    return nullptr;
}
} // namespace

extern "C" int sscore_test_count(void) {
    int n = static_cast<int>(cases().size());
    for (const SkyBlock &b : kSkyBlocks)
        if (!b.list().empty()) n = std::max(n, b.start + static_cast<int>(b.list().size()));
    return n;
}

extern "C" const char *sscore_test_name(int index) {
    const Case *c = case_at(index);
    return c ? c->name : "";
}

extern "C" int sscore_run_test(int index, char *buf, int size) {
    const Case *cp = case_at(index);
    if (!cp) {
        if (buf && size > 0) std::snprintf(buf, static_cast<size_t>(size), "FAIL no test %d", index);
        return 0;
    }
    const Case &c = *cp;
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
