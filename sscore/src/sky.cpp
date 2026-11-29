// Sky mode (M10): the Sky engines inside sscore (docs/sky/MAPPING.md, sscore_sky.h). K2: axis and frame, refinement,
// the per-vertex deformer stack (Twist). Ported from reference/sky/solidsketch-sky.html (rings(), applyTwist).
#include "sscore_sky.h"

#include "geometry.hpp"
#include "manifold_bridge.hpp"
#include "mesh_handle.hpp"
#include "surfaces.hpp"

#include <manifold/manifold.h>

#include <algorithm>
#include <cmath>
#include <cstdint>
#include <exception>
#include <unordered_map>
#include <vector>

extern "C" const char *sscore_sky_version(void) { return "skycore 0.2 (K2)"; }

namespace {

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

// one vertex through the stack (HTML rings(): scale, twist, wave, bend and offsets, spin; K2 has twist)
bool deform(const Frame &F, const double *op, int np, const double *in, double *out) {
    double s, a, b;
    F.local(in, s, a, b);
    for (int i = 0; i < np;) {
        const int code = static_cast<int>(op[i]);
        if (code == SKY_OP_TWIST) {
            if (i + 3 > np) return false;
            const double t0 = std::min(0.95, std::max(0.0, op[i + 1])), th = op[i + 2];
            const double r = std::max(0.0, std::min(1.0, (s - t0) / (1 - t0)));
            const double c = std::cos(th * r), sn = std::sin(th * r);
            const double a2 = a * c - b * sn, b2 = a * sn + b * c;
            a = a2, b = b2;
            i += 3;
        } else
            return false;
    }
    F.world(s, a, b, out);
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

extern "C" ss_mesh *sscore_sky_refine(const ss_mesh *m, const double frame[SKY_FRAME], double frac, const double *extra, int n_extra) {
    // Slicing (the prototype's rings): planes across the axis every frac x length cut each triangle into the convex pieces
    // between them, fanned into triangles. Cut points belong to the original edges (computed once per edge, from its two
    // ends), so the neighbours share them and the body stays closed; no piece crosses a plane, so every triangle sits
    // in one slice (no slivers that a deformer could fold, no cascade of splits).
    try {
        const ss::Topo *T = m ? ss::topo_of(m) : nullptr;
        if (!T || T->I.empty()) { ss::set_error(SS_ERR_ARGS, "sscore_sky_refine: no body"); return nullptr; }
        const Frame F(frame);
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
        std::vector<double> P = T->P, S;
        std::vector<int> J;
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
        for (std::size_t k = 0; k < T->I.size(); k += 3) {
            const int v[3] = {T->I[k], T->I[k + 1], T->I[k + 2]};
            loop.clear();
            for (int e = 0; e < 3; ++e) {
                const int a = v[e], b = v[(e + 1) % 3];
                loop.push_back(a);
                const std::vector<int> &c = edgeCuts(a, b);
                if (a < b) loop.insert(loop.end(), c.begin(), c.end());
                else loop.insert(loop.end(), c.rbegin(), c.rend());
            }
            if (loop.size() == 3) { J.insert(J.end(), v, v + 3); continue; }
            double smin = 1e300, smax = -1e300;
            for (int q : loop) smin = std::min(smin, S[q]), smax = std::max(smax, S[q]);
            const auto [i0, i1] = inside(smin, smax);
            for (long kk = i0; kk <= i1; ++kk) {  // the slabs between the levels inside the triangle (and its ends)
                const double lo = (kk == i0 ? smin : lev[kk - 1]) - eps, hi = (kk == i1 ? smax : lev[kk]) + eps;
                piece.clear();
                for (int q : loop) if (S[q] >= lo && S[q] <= hi) piece.push_back(q);
                for (std::size_t j = 1; j + 1 < piece.size(); ++j) J.push_back(piece[0]), J.push_back(piece[j]), J.push_back(piece[j + 1]);
            }
        }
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
    for (int i = 0; i + 2 < np;) {
        if (static_cast<int>(p[i]) == SKY_OP_TWIST) {
            const double t0 = std::min(0.95, std::max(0.0, p[i + 1])), rate = std::fabs(p[i + 2]) / (1 - t0);  // rad per unit s
            if (rate > 0 && rmax > tol) frac = std::min(frac, 2 * std::acos(1 - tol / rmax) / rate);
            i += 3;
        } else break;
    }
    return std::max(1.0 / 4096, frac);
}

extern "C" int sscore_sky_kinks(const double *p, int np, double *out, int max) {
    int n = 0;
    for (int i = 0; i + 2 < np;) {
        if (static_cast<int>(p[i]) == SKY_OP_TWIST) {
            if (n < max) out[n++] = std::min(0.95, std::max(0.0, p[i + 1]));
            i += 3;
        } else break;
    }
    return n;
}

extern "C" int sscore_sky_points(const double frame[SKY_FRAME], const double *p, int np, const double *pts, int n, double *out) {
    const Frame F(frame);
    for (int k = 0; k < n; ++k) {
        double q[3];
        if (!deform(F, p, np, pts + 3 * k, q)) return 0;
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
