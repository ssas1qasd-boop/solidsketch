// Sky mode (M10): the Sky engines inside sscore (docs/sky/MAPPING.md, sscore_sky.h). K2: axis and frame, refinement,
// the per-vertex deformer stack (Twist). Ported from reference/sky/solidsketch-sky.html (rings(), applyTwist).
#include "sscore_sky.h"

#include "geometry.hpp"
#include "manifold_bridge.hpp"
#include "mesh_handle.hpp"
#include "surfaces.hpp"
#include "sky_slicer.hpp"  // K4 (agent B)

#include <manifold/manifold.h>

#include <algorithm>
#include <array>
#include <cmath>
#include <cstdint>
#include <cstdlib>
#include <exception>
#include <numeric>
#include <string>
#include <unordered_map>
#include <vector>

extern "C" const char *sscore_sky_version(void) { return "skycore 0.3"; }

namespace {

constexpr double kPiSky = 3.14159265358979323846;

struct Frame {
    double o[3], t[3], u[3], v[3], len;
    explicit Frame(const double f[SKY_FRAME]) {
        for (int k = 0; k < 3; ++k) o[k] = f[k], t[k] = f[3 + k], u[k] = f[6 + k], v[k] = f[9 + k];
        len = f[12];
    }
    // place of p: s along the axis (0 bottom .. 1 top), a and b across
    void local(const double *p, double &s, double &a, double &b) const {
        const double d[3] = {p[0] - o[0], p[1] - o[1], p[2] - o[2]};
        s = (d[0] * t[0] + d[1] * t[1] + d[2] * t[2]) / len;
        a = d[0] * u[0] + d[1] * u[1] + d[2] * u[2];
        b = d[0] * v[0] + d[1] * v[1] + d[2] * v[2];
    }
    void world(double s, double a, double b, double *p) const {
        for (int k = 0; k < 3; ++k) p[k] = o[k] + s * len * t[k] + a * u[k] + b * v[k];
    }
};

// The deformer stack (HTML rings(), K2 Twist + K3): per vertex at s along the axis and (a, b) across, in the prototype's
// order: the section scale (Taper, Neck: products, at least 0.08; Wave: times 1 + a sin(2 pi n s)), the twist, then the
// section placed on the centerline (Push = Bulge / Bend, Bend from a point, Stretch: a table of rings with the HTML's own
// tangents and its parallel-transported u), then Spin (a rigid turn about its axis through its centre).
// Codes: TWIST [1, t0, th]; TAPER [2, t, k]; NECK [3, tc, k]; WAVE [4, n, a]; PUSH [5, t, pins, du, dv];
// BEND [6, t, th, du, dv]; STRETCH [7, k]; SPIN [8, angle, cx, cy, cz] (centre in world mm, axis = the frame's t).
int code_size(int c) {
    switch (c) {
        case SKY_OP_TWIST: case SKY_OP_TAPER: case SKY_OP_NECK: case SKY_OP_WAVE: return 3;
        case SKY_OP_PUSH: case SKY_OP_BEND: case SKY_OP_SPIN: return 5;
        case SKY_OP_STRETCH: return 2;
        default: return 0;
    }
}
double clamp01(double x, double lo, double hi) { return std::max(lo, std::min(hi, x)); }
// the push profile (HTML prof): both ends pinned = a beam with a point load at t; one end = a turn about it; none = a move
double push_prof(double s, double t, int pins) {
    if (pins == 3) { auto g = [](double x) { return 1 - (1 - x) * (1 - x); }; return s <= t ? g(s / t) : g((1 - s) / (1 - t)); }
    if (pins == 1) return s / t;
    if (pins == 2) return (1 - s) / (1 - t);
    return 1;
}
struct V3 { double x, y, z; };
V3 operator+(V3 a, V3 b) { return {a.x + b.x, a.y + b.y, a.z + b.z}; }
V3 operator-(V3 a, V3 b) { return {a.x - b.x, a.y - b.y, a.z - b.z}; }
V3 operator*(V3 a, double k) { return {a.x * k, a.y * k, a.z * k}; }
double dot(V3 a, V3 b) { return a.x * b.x + a.y * b.y + a.z * b.z; }
V3 crs(V3 a, V3 b) { return {a.y * b.z - a.z * b.y, a.z * b.x - a.x * b.z, a.x * b.y - a.y * b.x}; }
V3 nrm(V3 a) { const double l = std::sqrt(dot(a, a)); return l > 0 ? a * (1 / l) : a; }
// a rotated about the unit axis k by angle (Rodrigues, HTML rotAbout / bendPts)
V3 rot(V3 a, V3 k, double ang) { const double c = std::cos(ang), s = std::sin(ang); return a * c + crs(k, a) * s + k * (dot(k, a) * (1 - c)); }

struct Stack {
    static constexpr int M = 960;  // centerline rings (the HTML has 240)
    Frame F;
    bool ok = true, line = false, scaled = false;
    std::vector<std::array<double, 3>> sc;  // code, x, k (taper / neck / wave)
    std::vector<std::array<double, 2>> tw;  // t0, th
    struct Sp { double ang; V3 c; };
    std::vector<Sp> sp;
    std::vector<V3> C, U, Vv;  // the centerline rings in frame coordinates (x on u, y on v, z on t; mm), the section axes
    std::vector<double> kinks;

    Stack(const Frame &f, const double *op, int np) : F(f) {
        std::vector<const double *> lineOps;
        for (int i = 0; i < np;) {
            const int c = static_cast<int>(op[i]), n = code_size(c);
            if (!n || i + n > np) { ok = false; return; }
            const double *q = op + i;
            if (c == SKY_OP_TWIST) { tw.push_back({clamp01(q[1], 0, 0.95), q[2]}); kinks.push_back(clamp01(q[1], 0, 0.95)); }
            else if (c == SKY_OP_TAPER || c == SKY_OP_NECK || c == SKY_OP_WAVE) {
                sc.push_back({static_cast<double>(c), q[1], q[2]}); scaled = true;
                if (c == SKY_OP_TAPER) kinks.push_back(clamp01(q[1], 0, 0.95));
            } else if (c == SKY_OP_SPIN) sp.push_back({q[1], {q[2], q[3], q[4]}});
            else { lineOps.push_back(q); line = true; }
            i += n;
        }
        if (!line) return;
        C.resize(M + 1);
        for (int i = 0; i <= M; ++i) C[i] = {0, 0, F.len * i / M};
        double Lc = F.len;
        for (const double *q : lineOps) {
            const int c = static_cast<int>(q[0]);
            if (c == SKY_OP_PUSH) {
                const double t = clamp01(q[1], 0.08, 0.92);
                const int pins = static_cast<int>(q[2]) & 3;
                for (int i = 0; i <= M; ++i) { const double f = push_prof(static_cast<double>(i) / M, t, pins); C[i].x += q[3] * f; C[i].y += q[4] * f; }
                if (pins == 3) kinks.push_back(t);
            } else if (c == SKY_OP_STRETCH) {
                const double k = clamp01(q[1], 0.35, 3);
                for (V3 &p : C) p = p * k;
                Lc *= k;
            } else if (c == SKY_OP_BEND) {  // HTML applyBend / bendPts: the part above k0 re-bent from the tangent there, arc length kept
                const int k0 = static_cast<int>(std::lround(clamp01(q[1], 0, 0.9) * M));
                const V3 t0 = nrm(C[std::min(M, k0 + 1)] - C[std::max(0, k0 - 1)]);
                V3 nn = crs(t0, V3{q[3], q[4], 0});
                if (std::sqrt(dot(nn, nn)) < 1e-3) nn = crs(t0, V3{0, 0, 1});
                nn = nrm(nn);
                const int n = M - k0;
                const double ds = Lc / M, th = q[2];
                V3 p = C[k0];
                for (int j = 1; j <= n; ++j) {
                    const double xi = (j - 0.5) / n;
                    p = p + rot(t0, nn, th * (2 * xi - xi * xi)) * ds;
                    C[k0 + j] = p;
                }
                kinks.push_back(static_cast<double>(k0) / M);
            }
        }
        // HTML rings(): t from the neighbours, u carried along from the previous ring (up = u of the frame at the bottom)
        U.resize(M + 1), Vv.resize(M + 1);
        V3 up{1, 0, 0};
        for (int i = 0; i <= M; ++i) {
            const V3 t = nrm(C[std::min(M, i + 1)] - C[std::max(0, i - 1)]);
            const V3 u0 = nrm(up - t * dot(up, t));
            up = u0;
            U[i] = u0, Vv[i] = crs(t, u0);
        }
    }

    double scale(double s) const {
        double k = 1, w = 1;
        for (const auto &q : sc) {
            const int c = static_cast<int>(q[0]);
            if (c == SKY_OP_WAVE) w *= 1 + q[2] * std::sin(2 * kPiSky * q[1] * s);
            else {
                const double f = c == SKY_OP_TAPER ? clamp01((s - clamp01(q[1], 0, 0.95)) / (1 - clamp01(q[1], 0, 0.95)), 0, 1)
                                                   : std::exp(-std::pow((s - q[1]) / 0.1, 2));
                k = std::max(0.08, k * (1 + (q[2] - 1) * f));
            }
        }
        return k * w;
    }
    // the section frame at s: centre, u, v (orthonormal), between the rings
    void ring(double s, V3 &c, V3 &u, V3 &v) const {
        const double x = s * M;
        const int i = std::max(0, std::min(M - 1, static_cast<int>(std::floor(x))));
        const double f = x - i;
        c = C[i] + (C[i + 1] - C[i]) * f;
        u = nrm(U[i] + (U[i + 1] - U[i]) * f);
        v = Vv[i] + (Vv[i + 1] - Vv[i]) * f;
        v = nrm(v - u * dot(v, u));
    }
    // (s, a, b) of the base -> the point before Spin (world)
    void place(double s, double a, double b, double *out) const {
        if (scaled) { const double k = scale(s); a *= k, b *= k; }
        for (const auto &q : tw) {
            const double r = std::max(0.0, std::min(1.0, (s - q[0]) / (1 - q[0])));
            const double c = std::cos(q[1] * r), sn = std::sin(q[1] * r);
            const double a2 = a * c - b * sn, b2 = a * sn + b * c;
            a = a2, b = b2;
        }
        if (!line) { F.world(s, a, b, out); return; }
        V3 c, u, v;
        ring(s, c, u, v);
        const V3 p = c + u * a + v * b;
        for (int k = 0; k < 3; ++k) out[k] = F.o[k] + p.x * F.u[k] + p.y * F.v[k] + p.z * F.t[k];
    }
    void spin(double *p, int dir) const {
        const V3 k{F.t[0], F.t[1], F.t[2]};
        for (std::size_t i = 0; i < sp.size(); ++i) {
            const Sp &q = dir > 0 ? sp[i] : sp[sp.size() - 1 - i];
            const V3 r = rot(V3{p[0], p[1], p[2]} - q.c, k, dir * q.ang) + q.c;
            p[0] = r.x, p[1] = r.y, p[2] = r.z;
        }
    }
    void map(const double *in, double *out) const {
        double s, a, b;
        F.local(in, s, a, b);
        place(s, a, b, out);
        if (!sp.empty()) spin(out, 1);
    }
    // the inverse (MAPPING section 4): Spin undone, the section plane through the point found along the centerline
    // (1-D root of (q - c(s)) . t(s)), then the twist and the scale undone. Returns false if it does not converge.
    bool unmap(const double *in, double *out) const {
        double q[3] = {in[0], in[1], in[2]};
        if (!sp.empty()) spin(q, -1);
        double s, a, b;
        F.local(q, s, a, b);
        if (line) {
            const V3 Q{(q[0] - F.o[0]) * F.u[0] + (q[1] - F.o[1]) * F.u[1] + (q[2] - F.o[2]) * F.u[2],
                       (q[0] - F.o[0]) * F.v[0] + (q[1] - F.o[1]) * F.v[1] + (q[2] - F.o[2]) * F.v[2],
                       (q[0] - F.o[0]) * F.t[0] + (q[1] - F.o[1]) * F.t[1] + (q[2] - F.o[2]) * F.t[2]};
            int best = 0;
            double bd = 1e300;
            for (int i = 0; i <= M; i += 8) { const V3 d = Q - C[i]; if (dot(d, d) < bd) bd = dot(d, d), best = i; }
            for (int i = std::max(0, best - 8); i <= std::min(M, best + 8); ++i) { const V3 d = Q - C[i]; if (dot(d, d) < bd) bd = dot(d, d), best = i; }
            auto g = [&](double x) { V3 c, u, v; ring(x, c, u, v); return dot(Q - c, crs(u, v)); };
            double lo = static_cast<double>(best) / M - 1.0 / M, hi = lo + 2.0 / M, glo = g(lo), ghi = g(hi);
            for (int k = 0; k < 40 && glo * ghi > 0; ++k) { lo -= 1.0 / M, hi += 1.0 / M; glo = g(lo), ghi = g(hi); }
            if (glo * ghi > 0) return false;
            for (int k = 0; k < 80; ++k) { const double m = (lo + hi) / 2, gm = g(m); if ((gm > 0) == (glo > 0)) lo = m, glo = gm; else hi = m; }
            s = (lo + hi) / 2;
            V3 c, u, v;
            ring(s, c, u, v);
            a = dot(Q - c, u), b = dot(Q - c, v);
        }
        for (std::size_t i = tw.size(); i-- > 0;) {
            const auto &t = tw[i];
            const double r = std::max(0.0, std::min(1.0, (s - t[0]) / (1 - t[0])));
            const double c = std::cos(-t[1] * r), sn = std::sin(-t[1] * r);
            const double a2 = a * c - b * sn, b2 = a * sn + b * c;
            a = a2, b = b2;
        }
        if (scaled) { const double k = scale(s); if (!(k > 0)) return false; a /= k, b /= k; }
        F.world(s, a, b, out);
        return true;
    }
};

// one vertex through the stack
[[maybe_unused]] bool deform(const Frame &F, const double *op, int np, const double *in, double *out) {
    const Stack S(F, op, np);
    if (!S.ok) return false;
    S.map(in, out);
    return true;
}

ss_mesh *raw_mesh(const std::vector<double> &P, const std::vector<int> &I) {
    auto *out = new ss_mesh{};
    std::vector<ss::Mesh::Vertex_index> vi(P.size() / 3);
    for (std::size_t k = 0; k < vi.size(); ++k) vi[k] = out->mesh.add_vertex(ss::Point(P[3 * k], P[3 * k + 1], P[3 * k + 2]));
    for (std::size_t k = 0; k + 2 < I.size(); k += 3) out->mesh.add_face(vi[I[k]], vi[I[k + 1]], vi[I[k + 2]]);
    return out;
}

ss_mesh *checked_mesh(const std::vector<double> &P, const std::vector<int> &I) {
    manifold::MeshGL64 g;
    g.numProp = 3;
    g.vertProperties = P;
    g.triVerts.assign(I.begin(), I.end());
    const manifold::Manifold r(g);
    if (r.Status() != manifold::Manifold::Error::NoError || !(r.Volume() > 1e-12)) {
        ss::set_error(SS_ERR_INVALID, "The result is not a closed solid");
        return nullptr;
    }
    return new ss_mesh{ss::from_manifold(r)};
}

} // namespace

extern "C" int sscore_sky_frame(const ss_mesh *m, int axis, double out[SKY_FRAME]) {
    const ss::Topo *T = m ? ss::topo_of(m) : nullptr;
    if (!T || T->P.empty()) return 0;
    double lo[3] = {1e300, 1e300, 1e300}, hi[3] = {-1e300, -1e300, -1e300};
    for (std::size_t k = 0; k < T->P.size(); k += 3)
        for (int j = 0; j < 3; ++j) lo[j] = std::min(lo[j], T->P[k + j]), hi[j] = std::max(hi[j], T->P[k + j]);
    int ax = axis;
    if (ax < 0 || ax > 2) {  // longest extent, Z first on a tie, then Y
        ax = 2;
        for (int j : {1, 0}) if (hi[j] - lo[j] > hi[ax] - lo[ax] + 1e-9) ax = j;
    }
    const int ua = (ax + 1) % 3, va = (ax + 2) % 3;  // X -> u Y, v Z; Y -> u Z, v X; Z -> u X, v Y (v = t x u)
    for (int k = 0; k < SKY_FRAME; ++k) out[k] = 0;
    for (int j = 0; j < 3; ++j) out[j] = (lo[j] + hi[j]) / 2;
    out[ax] = lo[ax];
    out[3 + ax] = 1, out[6 + ua] = 1, out[9 + va] = 1;
    out[12] = std::max(1e-9, hi[ax] - lo[ax]);
    return 1;
}

namespace {
// Slicing (refinement) on vertex / triangle arrays: P and I in, P grown and J out; parent[j] = the input triangle of
// output triangle j (composed with parent_in when given).
void refine_core(std::vector<double> &P, const std::vector<int> &I, const Frame &F, double frac, const double *extra, int n_extra,
                 std::vector<int> &J, std::vector<int> *parent) {
    // Slicing (the prototype's rings): planes across the axis every frac x length cut each triangle into the convex pieces
    // between them, fanned into triangles. Cut points belong to the original edges (computed once per edge, from its two
    // ends), so the neighbours share them and the body stays closed; no piece crosses a plane, so every triangle sits
    // in one slice (no slivers that a deformer could fold, no cascade of splits).
    {
        const double h = std::max(1e-6, (frac > 0 ? frac : 1.0 / 64) * F.len), eps = 1e-9 * std::max(1.0, F.len);
        // the cut levels (mm along the axis): every h, plus the deformers' own places (a twist's start) not already close to one
        std::vector<double> lev;
        for (long k = 1; k * h < F.len - eps; ++k) lev.push_back(k * h);
        for (int i = 0; i < n_extra && extra; ++i) {
            const double x = extra[i] * F.len;
            if (x > eps && x < F.len - eps) lev.push_back(x);
        }
        std::sort(lev.begin(), lev.end());
        { std::vector<double> u; for (double x : lev) if (u.empty() || x - u.back() > 1e-6 * F.len) u.push_back(x); lev.swap(u); }
        auto inside = [&](double a, double b) {  // the levels strictly between a and b, as index range [i0, i1)
            const auto i0 = std::upper_bound(lev.begin(), lev.end(), a + eps) - lev.begin();
            const auto i1 = std::lower_bound(lev.begin(), lev.end(), b - eps) - lev.begin();
            return std::make_pair(static_cast<long>(i0), static_cast<long>(std::max(i0, i1)));
        };
        std::vector<double> S;
        J.clear();
        if (parent) parent->clear();
        for (std::size_t k = 0; k < P.size() / 3; ++k) { double s, a, b; F.local(&P[3 * k], s, a, b); S.push_back(s * F.len); }
        auto key = [](int a, int b) { return (static_cast<std::uint64_t>(std::min(a, b)) << 32) | static_cast<std::uint32_t>(std::max(a, b)); };
        std::unordered_map<std::uint64_t, std::vector<int>> cuts;  // edge (lo, hi) -> its cut points from lo to hi
        auto edgeCuts = [&](int a, int b) -> const std::vector<int> & {
            auto it = cuts.find(key(a, b));
            if (it != cuts.end()) return it->second;
            const int lo = std::min(a, b), hi = std::max(a, b);
            std::vector<int> c;
            const double s0 = S[lo], s1 = S[hi];
            const double smin = std::min(s0, s1), smax = std::max(s0, s1);
            const auto [i0, i1] = inside(smin, smax);
            std::vector<double> ks(lev.begin() + i0, lev.begin() + i1);
            if (s0 > s1) std::reverse(ks.begin(), ks.end());  // from lo to hi
            for (double x : ks) {
                const double t = (x - s0) / (s1 - s0);
                c.push_back(static_cast<int>(P.size() / 3));
                for (int j = 0; j < 3; ++j) P.push_back(P[3 * lo + j] + t * (P[3 * hi + j] - P[3 * lo + j]));
                S.push_back(x);
            }
            return cuts.emplace(key(a, b), std::move(c)).first->second;
        };
        std::vector<int> loop, piece;
        for (std::size_t k = 0; k < I.size(); k += 3) {
            const int v[3] = {I[k], I[k + 1], I[k + 2]};
            const std::size_t before = J.size();
            loop.clear();
            for (int e = 0; e < 3; ++e) {
                const int a = v[e], b = v[(e + 1) % 3];
                loop.push_back(a);
                const std::vector<int> &c = edgeCuts(a, b);
                if (a < b) loop.insert(loop.end(), c.begin(), c.end());
                else loop.insert(loop.end(), c.rbegin(), c.rend());
            }
            if (loop.size() == 3) { J.insert(J.end(), v, v + 3); if (parent) parent->push_back(static_cast<int>(k / 3)); continue; }
            double smin = 1e300, smax = -1e300;
            for (int q : loop) smin = std::min(smin, S[q]), smax = std::max(smax, S[q]);
            const auto [i0, i1] = inside(smin, smax);
            for (long kk = i0; kk <= i1; ++kk) {  // the slabs between the levels inside the triangle (and its ends)
                const double lo = (kk == i0 ? smin : lev[kk - 1]) - eps, hi = (kk == i1 ? smax : lev[kk]) + eps;
                piece.clear();
                for (int q : loop) if (S[q] >= lo && S[q] <= hi) piece.push_back(q);
                for (std::size_t j = 1; j + 1 < piece.size(); ++j) J.push_back(piece[0]), J.push_back(piece[j]), J.push_back(piece[j + 1]);
            }
            if (parent) parent->resize(J.size() / 3, static_cast<int>(k / 3)), (void)before;
        }
    }
}
} // namespace

extern "C" ss_mesh *sscore_sky_refine(const ss_mesh *m, const double frame[SKY_FRAME], double frac, const double *extra, int n_extra) {
    try {
        const ss::Topo *T = m ? ss::topo_of(m) : nullptr;
        if (!T || T->I.empty()) { ss::set_error(SS_ERR_ARGS, "sscore_sky_refine: no body"); return nullptr; }
        std::vector<double> P = T->P;
        std::vector<int> J;
        refine_core(P, T->I, Frame(frame), frac, extra, n_extra, J, nullptr);
        auto *out = raw_mesh(P, J);
        ss::set_error(SS_OK, "");
        return out;
    } catch (const std::exception &e) {
        ss::set_error(SS_ERR_FAILED, e.what());
        return nullptr;
    }
}

extern "C" double sscore_sky_frac(const ss_mesh *m, const double frame[SKY_FRAME], const double *p, int np, double tol) {
    const ss::Topo *T = m ? ss::topo_of(m) : nullptr;
    const Frame F(frame);
    double rmax = 0;
    if (T)
        for (std::size_t k = 0; k < T->P.size(); k += 3) { double s, a, b; F.local(&T->P[k], s, a, b); rmax = std::max(rmax, std::hypot(a, b)); }
    double frac = 1.0 / 64;
    bool twistOnly = true;
    for (int i = 0; i < np;) {
        const int c = static_cast<int>(p[i]), n = code_size(c);
        if (!n || i + n > np) break;
        if (c != SKY_OP_TWIST && c != SKY_OP_SPIN) twistOnly = false;
        if (c == SKY_OP_TWIST) {
            const double t0 = std::min(0.95, std::max(0.0, p[i + 1])), rate = std::fabs(p[i + 2]) / (1 - t0);  // rad per unit s
            if (rate > 0 && rmax > tol) frac = std::min(frac, 2 * std::acos(1 - tol / rmax) / rate);
        }
        i += n;
    }
    if (!twistOnly) {  // K3: the second difference of the moved surface at the body's largest radius (a chord's sagitta D h^2 / 8)
        const Stack S(F, p, np);
        if (S.ok) {
            const int Mp = 1024;
            const double ds = 1.0 / Mp;
            double D = 0;
            std::vector<std::array<double, 3>> prev2(8), prev1(8), cur(8);
            for (int j = 0; j <= Mp; ++j) {
                const double s = j * ds;
                for (int q = 0; q < 8; ++q) S.place(s, rmax * std::cos(q * kPiSky / 4), rmax * std::sin(q * kPiSky / 4), cur[q].data());
                bool nearKink = false;
                for (double k : S.kinks) nearKink = nearKink || std::fabs(s - ds - k) < 1.5 * ds;
                if (j >= 2 && !nearKink)
                    for (int q = 0; q < 8; ++q) {
                        double d2 = 0;
                        for (int c = 0; c < 3; ++c) { const double x = cur[q][c] - 2 * prev1[q][c] + prev2[q][c]; d2 += x * x; }
                        D = std::max(D, std::sqrt(d2) / (ds * ds));
                    }
                prev2.swap(prev1), prev1.swap(cur);
            }
            if (D > 0) frac = std::min(frac, std::sqrt(8 * tol / D));
        }
    }
    return std::max(1.0 / 4096, frac);
}

extern "C" int sscore_sky_kinks(const double *p, int np, double *out, int max) {
    int n = 0;
    for (int i = 0; i < np;) {
        const int c = static_cast<int>(p[i]), sz = code_size(c);
        if (!sz || i + sz > np) break;
        double k = -1;
        if (c == SKY_OP_TWIST || c == SKY_OP_TAPER) k = std::min(0.95, std::max(0.0, p[i + 1]));
        else if (c == SKY_OP_PUSH && (static_cast<int>(p[i + 2]) & 3) == 3) k = std::min(0.92, std::max(0.08, p[i + 1]));
        else if (c == SKY_OP_BEND) k = static_cast<double>(std::lround(std::min(0.9, std::max(0.0, p[i + 1])) * Stack::M)) / Stack::M;
        if (k >= 0 && n < max) out[n++] = k;
        i += sz;
    }
    return n;
}

extern "C" int sscore_sky_points(const double frame[SKY_FRAME], const double *p, int np, const double *pts, int n, double *out) {
    const Stack S(Frame(frame), p, np);
    if (!S.ok) return 0;
    for (int k = 0; k < n; ++k) {
        double q[3];
        S.map(pts + 3 * k, q);
        out[3 * k] = q[0], out[3 * k + 1] = q[1], out[3 * k + 2] = q[2];
    }
    return 1;
}

extern "C" ss_mesh *sscore_sky_apply(const ss_mesh *m, const double frame[SKY_FRAME], const double *p, int np, int live) {
    try {
        const ss::Topo *T = m ? ss::topo_of(m) : nullptr;
        if (!T || T->I.empty()) { ss::set_error(SS_ERR_ARGS, "sscore_sky_apply: no body"); return nullptr; }
        std::vector<double> P(T->P.size());
        if (!sscore_sky_points(frame, p, np, T->P.data(), static_cast<int>(T->P.size() / 3), P.data())) {
            ss::set_error(SS_ERR_ARGS, "sscore_sky_apply: bad deformer stack");
            return nullptr;
        }
        ss_mesh *out = live ? raw_mesh(P, T->I) : checked_mesh(P, T->I);
        if (out) ss::set_error(SS_OK, "");
        return out;
    } catch (const std::exception &e) {
        ss::set_error(SS_ERR_FAILED, e.what());
        return nullptr;
    }
}

// ---- the Sky layer (K2): frame along a direction, eval with the parent map, inverse ----

extern "C" int sscore_sky_frame_dir(const ss_mesh *m, const double dir[3], double out[SKY_FRAME]) {
    const ss::Topo *T = m ? ss::topo_of(m) : nullptr;
    const double l = dir ? std::sqrt(dir[0] * dir[0] + dir[1] * dir[1] + dir[2] * dir[2]) : 0;
    if (!T || T->P.empty() || !(l > 0)) return 0;
    const double t[3] = {dir[0] / l, dir[1] / l, dir[2] / l};
    double e[3] = {0, 0, 0};
    e[std::fabs(t[0]) < 0.9 ? 0 : 1] = 1;  // the world axis least parallel: X, else Y
    const double et = e[0] * t[0] + e[1] * t[1] + e[2] * t[2];
    double u[3] = {e[0] - et * t[0], e[1] - et * t[1], e[2] - et * t[2]};
    const double ul = std::sqrt(u[0] * u[0] + u[1] * u[1] + u[2] * u[2]);
    for (double &x : u) x /= ul;
    const double v[3] = {t[1] * u[2] - t[2] * u[1], t[2] * u[0] - t[0] * u[2], t[0] * u[1] - t[1] * u[0]};
    double lo[3] = {1e300, 1e300, 1e300}, hi[3] = {-1e300, -1e300, -1e300};
    for (std::size_t k = 0; k < T->P.size(); k += 3) {
        const double *p = &T->P[k];
        const double c[3] = {p[0] * t[0] + p[1] * t[1] + p[2] * t[2], p[0] * u[0] + p[1] * u[1] + p[2] * u[2], p[0] * v[0] + p[1] * v[1] + p[2] * v[2]};
        for (int j = 0; j < 3; ++j) lo[j] = std::min(lo[j], c[j]), hi[j] = std::max(hi[j], c[j]);
    }
    const double cu = (lo[1] + hi[1]) / 2, cv = (lo[2] + hi[2]) / 2;
    for (int j = 0; j < 3; ++j) {
        out[j] = lo[0] * t[j] + cu * u[j] + cv * v[j];
        out[3 + j] = t[j], out[6 + j] = u[j], out[9 + j] = v[j];
    }
    out[12] = std::max(1e-9, hi[0] - lo[0]);
    return 1;
}

namespace {
// a sky_op as the deformer stack's numbers ([code, args...] of deform()); false for a type this build does not know.
// SPIN needs the base (its centre: the middle of the body along its body axis, region[0..2], with the stretches on it).
bool legacy(const ss_mesh *base, const sky_op *ops, int n, int i, std::vector<double> &out) {
    const sky_op &o = ops[i];
    out.clear();
    switch (o.type) {
        case SKY_OP_TWIST: out = {SKY_OP_TWIST, o.region[0], o.p[0]}; return true;
        case SKY_OP_TAPER: out = {SKY_OP_TAPER, o.region[0], o.p[0]}; return true;
        case SKY_OP_NECK: out = {SKY_OP_NECK, o.region[0], o.p[0]}; return true;
        case SKY_OP_WAVE: out = {SKY_OP_WAVE, o.p[0], o.p[1]}; return true;
        case SKY_OP_PUSH: out = {SKY_OP_PUSH, o.region[0], o.region[1], o.p[0], o.p[1]}; return true;
        case SKY_OP_BEND: out = {SKY_OP_BEND, o.region[0], o.p[0], o.p[1], o.p[2]}; return true;
        case SKY_OP_STRETCH: out = {SKY_OP_STRETCH, o.p[0]}; return true;
        case SKY_OP_SPIN: {
            double bf[SKY_FRAME];
            const double *bd = o.region;
            const bool has = bd[0] * bd[0] + bd[1] * bd[1] + bd[2] * bd[2] > 1e-18;
            if (!(has ? sscore_sky_frame_dir(base, bd, bf) : sscore_sky_frame(base, -1, bf))) return false;
            double k = 1;
            for (int j = 0; j < n; ++j)
                if (ops[j].type == SKY_OP_STRETCH) {
                    double fj[SKY_FRAME];
                    if (sscore_sky_frame_dir(base, ops[j].axis + 3, fj) && fj[3] * bf[3] + fj[4] * bf[4] + fj[5] * bf[5] > 1 - 1e-9)
                        k *= std::min(3.0, std::max(0.35, ops[j].p[0]));
                }
            out = {SKY_OP_SPIN, o.p[0]};
            for (int c = 0; c < 3; ++c) out.push_back(bf[c] + 0.5 * bf[12] * k * bf[3 + c]);
            return true;
        }
        default: return false;
    }
}

bool closed_ok(const std::vector<double> &P, const std::vector<int> &I) {
    manifold::MeshGL64 g;
    g.numProp = 3;
    g.vertProperties = P;
    g.triVerts.assign(I.begin(), I.end());
    const manifold::Manifold r(g);
    return r.Status() == manifold::Manifold::Error::NoError && r.Volume() > 1e-12;
}

// The ops as stages (HTML order): consecutive non-Spin ops on the same axis are one stack (one ring model, as the HTML's
// arrays), the Spins come last, each about its own axis. Each stage: its frame (from the base) and its code.
struct Stage { std::vector<double> frame, code; bool refine; };
bool stages(const ss_mesh *base, const sky_op *ops, int n, std::vector<Stage> &out) {
    out.clear();
    std::vector<Stage> spins;
    for (int i = 0; i < n; ++i) {
        if (sky::is_slicer(ops[i].type)) continue;  // K4: slicer ops do not move points (no inverse; skycore_eval runs them)
        std::vector<double> code, f(SKY_FRAME);
        if (!legacy(base, ops, n, i, code)) { ss::set_error(SS_ERR_ARGS, "skycore_eval: an op type this build does not know"); return false; }
        if (!sscore_sky_frame_dir(base, ops[i].axis + 3, f.data())) { ss::set_error(SS_ERR_ARGS, "skycore_eval: no axis"); return false; }
        if (ops[i].type == SKY_OP_SPIN) { spins.push_back({f, code, false}); continue; }
        if (!out.empty()) {
            const double *a = out.back().frame.data() + 3, *b = f.data() + 3;
            if (a[0] * b[0] + a[1] * b[1] + a[2] * b[2] > 1 - 1e-9) { out.back().code.insert(out.back().code.end(), code.begin(), code.end()); continue; }
        }
        out.push_back({f, code, true});
    }
    out.insert(out.end(), spins.begin(), spins.end());
    return true;
}
} // namespace

namespace {
// K7 (agent D): flag ops (lock, group) carry no geometry; eval and the point maps run on the others only
bool sky_flag(int type) { return type == SKY_OP_LOCK || type == SKY_OP_GROUP || type == SKY_OP_MIRROR; }
std::vector<sky_op> geometric(const sky_op *ops, int n) {
    std::vector<sky_op> g;
    for (int i = 0; i < n; ++i) if (!sky_flag(ops[i].type)) g.push_back(ops[i]);
    return g;
}
} // namespace
// ---- K4 (agent B): stacks with slicer ops (Round, Shell, Hole, Emboss; sky_slicer.cpp) ----
// The ops run in order on the current mesh: a run of deformers is refined and moved as in K2 (legacy / frac / kinks /
// stages, so every deformer type works here too); a slicer op rebuilds the body (consecutive Emboss ops together).
// Frames always come from the base. Parent: -1 = a face that exists only in a slicer result (MAPPING section 4).
namespace {
bool k4_has_slicer(const sky_op *ops, int n) {
    for (int i = 0; i < n; ++i) if (sky::is_slicer(ops[i].type)) return true;
    return false;
}

bool k4_deform_run(const ss_mesh *base, const sky_op *ops, int n, double tol, std::vector<double> &P, std::vector<int> &I,
                   std::vector<int> &par) {
    // the run of deformers as skycore_eval runs them (stages: one stack per axis, Spins last)
    std::vector<Stage> st;
    if (!stages(base, ops, n, st)) return false;
    for (const Stage &g : st) {
        if (!g.refine) continue;
        const int nc = static_cast<int>(g.code.size());
        const double frac = sscore_sky_frac(base, g.frame.data(), g.code.data(), nc, tol > 0 ? tol : 0.01);
        double k[32];
        const int nk = sscore_sky_kinks(g.code.data(), nc, k, 32);
        std::vector<int> J, p2;
        refine_core(P, I, Frame(g.frame.data()), frac, k, nk, J, &p2);
        std::vector<int> par2(p2.size());
        for (std::size_t q = 0; q < p2.size(); ++q) par2[q] = par[p2[q]];
        I.swap(J), par.swap(par2);
    }
    std::vector<Stack> S;
    for (const Stage &g : st) {
        S.emplace_back(Frame(g.frame.data()), g.code.data(), static_cast<int>(g.code.size()));
        if (!S.back().ok) { ss::set_error(SS_ERR_ARGS, "skycore_eval: bad op"); return false; }
    }
    for (std::size_t k = 0; k < P.size(); k += 3)
        for (const Stack &x : S) {
            double q[3];
            x.map(&P[k], q);
            P[k] = q[0], P[k + 1] = q[1], P[k + 2] = q[2];
        }
    return true;
}

ss_mesh *k4_eval(const ss_mesh *base, const sky_op *ops, int n, int live, double tol, int **parent) {
    const ss::Topo *T = ss::topo_of(base);
    std::vector<double> P = T->P;
    std::vector<int> I = T->I, par(I.size() / 3);
    std::iota(par.begin(), par.end(), 0);
    for (int i = 0; i < n;) {
        int j = i + 1;
        if (sky::is_slicer(ops[i].type)) {
            if (ops[i].type == SKY_OP_EMBOSS) while (j < n && ops[j].type == SKY_OP_EMBOSS) ++j;
            double f[SKY_FRAME];
            if (!sscore_sky_frame_dir(base, ops[i].axis + 3, f)) { ss::set_error(SS_ERR_ARGS, "skycore_eval: no axis"); return nullptr; }
            std::string err;
            if (!sky::slicer_apply(f, ops + i, j - i, P, I, par, !live, err)) { ss::set_error(SS_ERR_INVALID, err.c_str()); return nullptr; }
        } else {
            while (j < n && !sky::is_slicer(ops[j].type)) ++j;
            if (!k4_deform_run(base, ops + i, j - i, tol, P, I, par)) return nullptr;
        }
        i = j;
    }
    if (!live && !closed_ok(P, I)) { ss::set_error(SS_ERR_INVALID, "The result is not a closed solid"); return nullptr; }
    ss_mesh *out = raw_mesh(P, I);
    if (parent) {
        *parent = static_cast<int *>(std::malloc(std::max<std::size_t>(1, par.size()) * sizeof(int)));
        if (*parent) std::copy(par.begin(), par.end(), *parent);
    }
    ss::set_error(SS_OK, "");
    return out;
}
}  // namespace
// ---- end K4 ----

extern "C" ss_mesh *skycore_eval(const ss_mesh *base, const sky_op *ops, int n, int live, double tol, int **parent) {
    if (parent) *parent = nullptr;
    try {
        const ss::Topo *T = base ? ss::topo_of(base) : nullptr;
        if (!T || T->I.empty() || n < 0 || (n > 0 && !ops)) { ss::set_error(SS_ERR_ARGS, "skycore_eval: no body"); return nullptr; }
        // owner 2026-12-01 (HTML mirror): a Mirror is a live twin: the body as its other ops show it, plus its reflection
        for (int i = 0; i < n; ++i) if (ops[i].type == SKY_OP_MIRROR) {
            std::vector<sky_op> rest;
            for (int j = 0; j < n; ++j) if (j != i) rest.push_back(ops[j]);
            int *p1 = nullptr;
            ss_mesh *m = skycore_eval(base, rest.data(), static_cast<int>(rest.size()), live, tol, &p1);
            if (!m) return nullptr;
            const ss::Topo *M = ss::topo_of(m);
            std::vector<double> P = M->P;
            std::vector<int> I = M->I;
            const std::size_t nv = P.size() / 3, nt = I.size() / 3;
            const double *a = ops[i].axis, *nn = ops[i].axis + 3;
            const double l = std::sqrt(nn[0] * nn[0] + nn[1] * nn[1] + nn[2] * nn[2]);
            if (l < 1e-12) { ss_mesh_free(m); std::free(p1); ss::set_error(SS_ERR_ARGS, "skycore_eval: a mirror without a plane"); return nullptr; }
            for (std::size_t v = 0; v < nv; ++v) {
                const double *q = &M->P[3 * v];
                const double d = ((q[0] - a[0]) * nn[0] + (q[1] - a[1]) * nn[1] + (q[2] - a[2]) * nn[2]) / (l * l);
                P.push_back(q[0] - 2 * d * nn[0]); P.push_back(q[1] - 2 * d * nn[1]); P.push_back(q[2] - 2 * d * nn[2]);
            }
            for (std::size_t t = 0; t < nt; ++t) {  // reflected: the winding reverses
                I.push_back(static_cast<int>(nv) + M->I[3 * t]); I.push_back(static_cast<int>(nv) + M->I[3 * t + 2]); I.push_back(static_cast<int>(nv) + M->I[3 * t + 1]);
            }
            ss_mesh *out = raw_mesh(P, I);
            if (parent) {
                *parent = static_cast<int *>(std::malloc(std::max<std::size_t>(1, 2 * nt) * sizeof(int)));
                if (*parent) for (std::size_t t = 0; t < 2 * nt; ++t) (*parent)[t] = p1 ? p1[t % nt] : static_cast<int>(t % nt);
            }
            std::free(p1); ss_mesh_free(m);
            ss::set_error(SS_OK, "");
            return out;
        }
        if (n > 0) { const auto g = geometric(ops, n); if (static_cast<int>(g.size()) != n) return skycore_eval(base, g.data(), static_cast<int>(g.size()), live, tol, parent); }  // K7
        if (k4_has_slicer(ops, n)) return k4_eval(base, ops, n, live, tol, parent);  // K4 (agent B)
        std::vector<double> P = T->P;
        std::vector<int> I = T->I, par(I.size() / 3);
        for (std::size_t k = 0; k < par.size(); ++k) par[k] = static_cast<int>(k);
        std::vector<Stage> st;
        if (!stages(base, ops, n, st)) return nullptr;
        // refinement: one slicing per stage along its axis, at the spacing for tol and with its kinks (Spin needs none)
        for (const Stage &g : st) {
            if (!g.refine) continue;
            const int nc = static_cast<int>(g.code.size());
            const double frac = sscore_sky_frac(base, g.frame.data(), g.code.data(), nc, tol > 0 ? tol : 0.01);
            double k[32];
            const int nk = sscore_sky_kinks(g.code.data(), nc, k, 32);
            std::vector<int> J, p2;
            refine_core(P, I, Frame(g.frame.data()), frac, k, nk, J, &p2);
            std::vector<int> par2(p2.size());
            for (std::size_t q = 0; q < p2.size(); ++q) par2[q] = par[p2[q]];
            I.swap(J), par.swap(par2);
        }
        // the stages in order, per vertex
        std::vector<Stack> S;
        for (const Stage &g : st) {
            S.emplace_back(Frame(g.frame.data()), g.code.data(), static_cast<int>(g.code.size()));
            if (!S.back().ok) { ss::set_error(SS_ERR_ARGS, "skycore_eval: bad op"); return nullptr; }
        }
        for (std::size_t k = 0; k < P.size(); k += 3)
            for (const Stack &s : S) {
                double q[3];
                s.map(&P[k], q);
                P[k] = q[0], P[k + 1] = q[1], P[k + 2] = q[2];
            }
        if (!live && !closed_ok(P, I)) { ss::set_error(SS_ERR_INVALID, "The result is not a closed solid"); return nullptr; }
        ss_mesh *out = raw_mesh(P, I);
        if (parent) {
            *parent = static_cast<int *>(std::malloc(std::max<std::size_t>(1, par.size()) * sizeof(int)));
            if (*parent) std::copy(par.begin(), par.end(), *parent);
        }
        ss::set_error(SS_OK, "");
        return out;
    } catch (const std::exception &e) {
        ss::set_error(SS_ERR_FAILED, e.what());
        return nullptr;
    }
}

extern "C" int skycore_inverse_points(const ss_mesh *base, const sky_op *ops, int n, const double *pts, int count, double *out) {
    if (n > 0) { const auto g = geometric(ops, n); if (static_cast<int>(g.size()) != n) return skycore_inverse_points(base, g.data(), static_cast<int>(g.size()), pts, count, out); }  // K7
    if (out != pts) std::copy(pts, pts + 3 * static_cast<std::size_t>(count), out);
    std::vector<Stage> st;
    if (!stages(base, ops, n, st)) return 0;
    int exact = 1;
    for (int i = 0; i < n; ++i) if (sky::is_slicer(ops[i].type)) exact = 0;  // K4: no inverse (the points are kept)
    for (std::size_t i = st.size(); i-- > 0;) {  // the stages backwards, each undone
        const Stack S(Frame(st[i].frame.data()), st[i].code.data(), static_cast<int>(st[i].code.size()));
        if (!S.ok) return 0;
        for (int k = 0; k < count; ++k) {
            double q[3];
            if (S.unmap(out + 3 * k, q)) out[3 * k] = q[0], out[3 * k + 1] = q[1], out[3 * k + 2] = q[2];
            else exact = 0;
        }
    }
    return exact;
}

extern "C" int skycore_forward_points(const ss_mesh *base, const sky_op *ops, int n, const double *pts, int count, double *out) {
    if (n > 0) { const auto g = geometric(ops, n); if (static_cast<int>(g.size()) != n) return skycore_forward_points(base, g.data(), static_cast<int>(g.size()), pts, count, out); }  // K7
    if (out != pts) std::copy(pts, pts + 3 * static_cast<std::size_t>(count), out);
    std::vector<Stage> st;
    if (!stages(base, ops, n, st)) return 0;
    for (const Stage &g : st) {
        const Stack S(Frame(g.frame.data()), g.code.data(), static_cast<int>(g.code.size()));
        if (!S.ok) return 0;
        for (int k = 0; k < count; ++k) {
            double q[3];
            S.map(out + 3 * k, q);
            out[3 * k] = q[0], out[3 * k + 1] = q[1], out[3 * k + 2] = q[2];
        }
    }
    return 1;
}

// ---- K8 (agent D): a tool into a Sky target (owner decision 3) ----
extern "C" ss_mesh *skycore_tool_to_base(const ss_mesh *base, const sky_op *ops, int n, const ss_mesh *tool) {
    try {
        const ss::Topo *T = tool ? ss::topo_of(tool) : nullptr;
        if (!T || T->I.empty() || !base) { ss::set_error(SS_ERR_ARGS, "skycore_tool_to_base: no body"); return nullptr; }
        const auto g = n > 0 ? geometric(ops, n) : std::vector<sky_op>();
        std::vector<double> P = T->P;
        std::vector<int> I = T->I;
        // sliced across every op's axis (the target's frame, 1/64 of its length) so straight edges can follow the inverse
        for (const sky_op &o : g) {
            double f[SKY_FRAME];
            if (!sscore_sky_frame_dir(base, o.axis + 3, f)) continue;
            std::vector<int> J;
            refine_core(P, I, Frame(f), 1.0 / 64, nullptr, 0, J, nullptr);
            I.swap(J);
        }
        if (!g.empty()) skycore_inverse_points(base, g.data(), static_cast<int>(g.size()), P.data(), static_cast<int>(P.size() / 3), P.data());
        ss_mesh *out = checked_mesh(P, I);
        if (!out) ss::set_error(SS_ERR_INVALID, "The tool is not a closed solid in the body's base");
        return out;
    } catch (const std::exception &e) {
        ss::set_error(SS_ERR_FAILED, e.what());
        return nullptr;
    }
}
