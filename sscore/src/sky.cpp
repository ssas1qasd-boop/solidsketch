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
#include <cmath>
#include <cstdint>
#include <cstdlib>
#include <exception>
#include <numeric>
#include <string>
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
// a sky_op as the deformer stack's numbers ([code, args...] of deform()); false for a type this build does not know
bool legacy(const sky_op &o, std::vector<double> &out) {
    out.clear();
    if (o.type == SKY_OP_TWIST) { out = {SKY_OP_TWIST, o.region[0], o.p[0]}; return true; }
    return false;
}

bool closed_ok(const std::vector<double> &P, const std::vector<int> &I) {
    manifold::MeshGL64 g;
    g.numProp = 3;
    g.vertProperties = P;
    g.triVerts.assign(I.begin(), I.end());
    const manifold::Manifold r(g);
    return r.Status() == manifold::Manifold::Error::NoError && r.Volume() > 1e-12;
}
} // namespace

// ---- K4 (agent B): stacks with slicer ops (Round, Shell, Hole, Emboss; sky_slicer.cpp) ----
// The ops run in order on the current mesh: a run of deformers is refined and moved as in K2 (legacy / frac / kinks /
// deform, so every deformer type works here too); a slicer op rebuilds the body (consecutive Emboss ops together).
// Frames always come from the base. Parent: -1 = a face that exists only in a slicer result (MAPPING section 4).
namespace {
bool k4_has_slicer(const sky_op *ops, int n) {
    for (int i = 0; i < n; ++i) if (sky::is_slicer(ops[i].type)) return true;
    return false;
}

bool k4_deform_run(const ss_mesh *base, const sky_op *ops, int n, double tol, std::vector<double> &P, std::vector<int> &I,
                   std::vector<int> &par) {
    std::vector<std::vector<double>> code(n), frame(n, std::vector<double>(SKY_FRAME));
    for (int i = 0; i < n; ++i) {
        if (!legacy(ops[i], code[i])) { ss::set_error(SS_ERR_ARGS, "skycore_eval: an op type this build does not know"); return false; }
        if (!sscore_sky_frame_dir(base, ops[i].axis + 3, frame[i].data())) { ss::set_error(SS_ERR_ARGS, "skycore_eval: no axis"); return false; }
    }
    std::vector<bool> done(n, false);
    for (int i = 0; i < n; ++i) {
        if (done[i]) continue;
        double frac = 1.0 / 64;
        std::vector<double> kinks;
        for (int j = i; j < n; ++j) {
            const double *a = frame[i].data() + 3, *b = frame[j].data() + 3;
            if (a[0] * b[0] + a[1] * b[1] + a[2] * b[2] < 1 - 1e-9) continue;
            done[j] = true;
            frac = std::min(frac, sscore_sky_frac(base, frame[j].data(), code[j].data(), static_cast<int>(code[j].size()), tol > 0 ? tol : 0.01));
            double k[8];
            const int nk = sscore_sky_kinks(code[j].data(), static_cast<int>(code[j].size()), k, 8);
            kinks.insert(kinks.end(), k, k + nk);
        }
        std::vector<int> J, p2;
        refine_core(P, I, Frame(frame[i].data()), frac, kinks.data(), static_cast<int>(kinks.size()), J, &p2);
        std::vector<int> par2(p2.size());
        for (std::size_t k = 0; k < p2.size(); ++k) par2[k] = par[p2[k]];
        I.swap(J), par.swap(par2);
    }
    for (std::size_t k = 0; k < P.size(); k += 3)
        for (int i = 0; i < n; ++i) {
            double q[3];
            if (!deform(Frame(frame[i].data()), code[i].data(), static_cast<int>(code[i].size()), &P[k], q)) {
                ss::set_error(SS_ERR_ARGS, "skycore_eval: bad op");
                return false;
            }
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
        if (k4_has_slicer(ops, n)) return k4_eval(base, ops, n, live, tol, parent);  // K4 (agent B)
        std::vector<double> P = T->P;
        std::vector<int> I = T->I, par(I.size() / 3);
        for (std::size_t k = 0; k < par.size(); ++k) par[k] = static_cast<int>(k);
        std::vector<std::vector<double>> code(n);
        std::vector<std::vector<double>> frame(n, std::vector<double>(SKY_FRAME));
        for (int i = 0; i < n; ++i) {
            if (!legacy(ops[i], code[i])) { ss::set_error(SS_ERR_ARGS, "skycore_eval: an op type this build does not know"); return nullptr; }
            if (!sscore_sky_frame_dir(base, ops[i].axis + 3, frame[i].data())) { ss::set_error(SS_ERR_ARGS, "skycore_eval: no axis"); return nullptr; }
        }
        // refinement: one slicing per axis direction, at the finest spacing and with the kinks of the ops along it
        std::vector<bool> done(n, false);
        for (int i = 0; i < n; ++i) {
            if (done[i]) continue;
            double frac = 1.0 / 64;
            std::vector<double> kinks;
            for (int j = i; j < n; ++j) {
                const double *a = frame[i].data() + 3, *b = frame[j].data() + 3;
                if (a[0] * b[0] + a[1] * b[1] + a[2] * b[2] < 1 - 1e-9) continue;
                done[j] = true;
                frac = std::min(frac, sscore_sky_frac(base, frame[j].data(), code[j].data(), static_cast<int>(code[j].size()), tol > 0 ? tol : 0.01));
                double k[8];
                const int nk = sscore_sky_kinks(code[j].data(), static_cast<int>(code[j].size()), k, 8);
                kinks.insert(kinks.end(), k, k + nk);
            }
            std::vector<int> J, p2;
            refine_core(P, I, Frame(frame[i].data()), frac, kinks.data(), static_cast<int>(kinks.size()), J, &p2);
            std::vector<int> par2(p2.size());
            for (std::size_t k = 0; k < p2.size(); ++k) par2[k] = par[p2[k]];
            I.swap(J), par.swap(par2);
        }
        // the ops in order, per vertex
        for (std::size_t k = 0; k < P.size(); k += 3)
            for (int i = 0; i < n; ++i) {
                double q[3];
                if (!deform(Frame(frame[i].data()), code[i].data(), static_cast<int>(code[i].size()), &P[k], q)) {
                    ss::set_error(SS_ERR_ARGS, "skycore_eval: bad op");
                    return nullptr;
                }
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
    if (out != pts) std::copy(pts, pts + 3 * static_cast<std::size_t>(count), out);
    int exact = 1;
    for (int i = n - 1; i >= 0; --i) {  // the ops backwards, each undone
        double f[SKY_FRAME];
        if (!sscore_sky_frame_dir(base, ops[i].axis + 3, f)) return 0;
        if (ops[i].type == SKY_OP_TWIST) {
            const double inv[3] = {SKY_OP_TWIST, ops[i].region[0], -ops[i].p[0]};  // a twist keeps s: the opposite angle undoes it
            for (int k = 0; k < count; ++k) {
                double q[3];
                deform(Frame(f), inv, 3, out + 3 * k, q);
                out[3 * k] = q[0], out[3 * k + 1] = q[1], out[3 * k + 2] = q[2];
            }
        } else exact = 0;
    }
    return exact;
}

extern "C" int skycore_forward_points(const ss_mesh *base, const sky_op *ops, int n, const double *pts, int count, double *out) {
    if (out != pts) std::copy(pts, pts + 3 * static_cast<std::size_t>(count), out);
    for (int i = 0; i < n; ++i) {
        double f[SKY_FRAME];
        if (sky::is_slicer(ops[i].type)) continue;  // K4: slicer ops do not move points (no inverse either)
        std::vector<double> code;
        if (!legacy(ops[i], code) || !sscore_sky_frame_dir(base, ops[i].axis + 3, f)) return 0;
        for (int k = 0; k < count; ++k) {
            double q[3];
            deform(Frame(f), code.data(), static_cast<int>(code.size()), out + 3 * k, q);
            out[3 * k] = q[0], out[3 * k + 1] = q[1], out[3 * k + 2] = q[2];
        }
    }
    return 1;
}
