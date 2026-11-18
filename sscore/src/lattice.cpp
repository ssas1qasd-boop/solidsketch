// Lattice deform (owner 2026-11-18, after the 3ds Max FFD tutorial): free-form deformation of a body by a lattice of
// control points around it. Box: Bernstein polynomials on all three axes (n points = degree n - 1: 2x2x2 linear,
// 3x3x3 quadratic, 4x4x4 cubic). Cylinder: Bernstein across the radius and along the axis, a periodic cubic B-spline
// round the axis. Displacement form x' = x + sum w (P - P0), so an untouched lattice changes nothing. The body is
// refined first (Manifold RefineToLength) so long triangles bend smoothly, within a triangle budget.
#include "sscore.h"
#include "manifold_bridge.hpp"
#include "mesh_handle.hpp"

#include <algorithm>
#include <cmath>
#include <cstdio>
#include <vector>

namespace {
constexpr double kPi = 3.14159265358979323846;

void say(char *err, int cap, const char *s) { if (err && cap > 0) std::snprintf(err, static_cast<std::size_t>(cap), "%s", s); }

// Bernstein basis of degree n - 1 at t (n values)
void bernstein(int n, double t, double *out) {
    t = std::max(0.0, std::min(1.0, t));
    const int d = n - 1;
    for (int i = 0; i < n; ++i) {
        double c = 1;
        for (int k = 1; k <= i; ++k) c = c * (d - k + 1) / k;
        out[i] = c * std::pow(t, i) * std::pow(1 - t, d - i);
    }
}

// periodic uniform cubic B-spline round n points at u (in point steps): weights w[0..n)
void periodic_bspline(int n, double u, double *w) {
    std::fill(w, w + n, 0.0);
    const double f = std::floor(u);
    const double t = u - f;
    const double b[4] = {(1 - t) * (1 - t) * (1 - t) / 6, (3 * t * t * t - 6 * t * t + 4) / 6,
                         (-3 * t * t * t + 3 * t * t + 3 * t + 1) / 6, t * t * t / 6};
    const int i0 = static_cast<int>(f) - 1;
    for (int k = 0; k < 4; ++k) w[((i0 + k) % n + n) % n] += b[k];
}

double dot3(const double *a, const double *b) { return a[0] * b[0] + a[1] * b[1] + a[2] * b[2]; }
} // namespace

extern "C" ss_mesh *ss_mesh_refine_to(const ss_mesh *m, double max_edge, int max_tris, int *capped) {
    if (capped) *capped = 0;
    if (!m) return nullptr;
    try {
        const manifold::Manifold body = ss::to_manifold(m->mesh);
        if (static_cast<int>(body.NumTri()) >= max_tris) { if (capped) *capped = 1; return ss_mesh_retain(const_cast<ss_mesh *>(m)); }
        // start from the edge length that fills the budget (an equilateral triangle of side L has 0.433 L^2), so a big body
        // is not refined into millions of triangles first
        double len = std::max(max_edge, std::sqrt(body.SurfaceArea() / (0.433 * max_tris)));
        for (int pass = 0; pass < 12; ++pass) {
            const manifold::Manifold r = body.RefineToLength(len);
            if (static_cast<int>(r.NumTri()) <= max_tris) {
                if (len > max_edge * (1 + 1e-12) && capped) *capped = 1;
                return new ss_mesh{ss::from_manifold(r)};
            }
            len *= std::sqrt(static_cast<double>(r.NumTri()) / max_tris) * 1.1;
        }
        if (capped) *capped = 1;
        return ss_mesh_retain(const_cast<ss_mesh *>(m));
    } catch (...) {
        return nullptr;
    }
}

extern "C" int ss_lattice_weights(int kind, const int n[3], const double frame[12], const double p[3], double *w) {
    const double *o = frame, *X = frame + 3, *Y = frame + 6, *Z = frame + 9;
    const double d[3] = {p[0] - o[0], p[1] - o[1], p[2] - o[2]};
    if (kind == SS_LATTICE_BOX) {
        double bs[3][64];
        const double *ax[3] = {X, Y, Z};
        for (int a = 0; a < 3; ++a) { if (n[a] < 2 || n[a] > 64) return 0; bernstein(n[a], dot3(d, ax[a]) / dot3(ax[a], ax[a]), bs[a]); }
        for (int k = 0; k < n[2]; ++k)
            for (int j = 0; j < n[1]; ++j)
                for (int i = 0; i < n[0]; ++i) w[i + n[0] * (j + n[1] * k)] = bs[0][i] * bs[1][j] * bs[2][k];
        return n[0] * n[1] * n[2];
    }
    // cylinder: n = radial rings (centre first), points round, levels along Z; X and Y are the radius vectors
    if (n[0] < 2 || n[1] < 3 || n[2] < 2 || n[0] > 64 || n[1] > 64 || n[2] > 64) return 0;
    const double zz = dot3(d, Z) / dot3(Z, Z);
    const double R = std::sqrt(dot3(X, X));
    const double x = dot3(d, X) / R, y = dot3(d, Y) / std::sqrt(dot3(Y, Y));
    double br[64], bz[64], wa[64];
    bernstein(n[0], std::hypot(x, y) / R, br);
    bernstein(n[2], zz, bz);
    double phi = std::atan2(y, x);
    if (phi < 0) phi += 2 * kPi;
    periodic_bspline(n[1], phi / (2 * kPi) * n[1], wa);
    for (int k = 0; k < n[2]; ++k)
        for (int j = 0; j < n[1]; ++j)
            for (int i = 0; i < n[0]; ++i) w[i + n[0] * (j + n[1] * k)] = br[i] * wa[j] * bz[k];
    return n[0] * n[1] * n[2];
}

extern "C" ss_mesh *ss_mesh_lattice(const ss_mesh *m, int kind, const int n[3], const double frame[12], const double *rest,
                                    const double *moved, char *err, int err_cap) {
    say(err, err_cap, "");
    if (!m || !n || !frame || !rest || !moved) { say(err, err_cap, "No body"); return nullptr; }
    const int cnt = n[0] * n[1] * n[2];
    if (n[0] < 2 || n[1] < 2 || n[2] < 2 || n[0] > 64 || n[1] > 64 || n[2] > 64 || (kind == SS_LATTICE_CYLINDER && n[1] < 3)) {
        say(err, err_cap, "The lattice needs 2 to 64 points a side");
        return nullptr;
    }
    try {
        const manifold::Manifold body = ss::to_manifold(m->mesh);
        manifold::MeshGL64 g = body.GetMeshGL64();
        std::vector<double> disp(3 * static_cast<std::size_t>(cnt));
        bool any = false;
        for (int i = 0; i < 3 * cnt; ++i) { disp[i] = moved[i] - rest[i]; if (std::fabs(disp[i]) > 0) any = true; }
        if (any) {
            std::vector<double> w(cnt);
            const std::size_t np = g.numProp;
            for (std::size_t v = 0; v < g.vertProperties.size() / np; ++v) {
                double *q = &g.vertProperties[v * np];
                if (!ss_lattice_weights(kind, n, frame, q, w.data())) { say(err, err_cap, "The lattice needs 2 to 64 points a side"); return nullptr; }
                double dx = 0, dy = 0, dz = 0;
                for (int c = 0; c < cnt; ++c) { if (w[c] == 0) continue; dx += w[c] * disp[3 * c]; dy += w[c] * disp[3 * c + 1]; dz += w[c] * disp[3 * c + 2]; }
                q[0] += dx; q[1] += dy; q[2] += dz;
            }
        }
        // the merge lists stay: split copies of one corner move alike, so the body stays closed
        const manifold::Manifold out(g);
        if (out.Status() != manifold::Manifold::Error::NoError || !(out.Volume() > 1e-12)) {
            say(err, err_cap, "Operation failed because the resulting body wouldn't be valid");
            return nullptr;
        }
        return new ss_mesh{ss::from_manifold(out)};
    } catch (...) {
        say(err, err_cap, "Operation failed because the resulting body wouldn't be valid");
        return nullptr;
    }
}
