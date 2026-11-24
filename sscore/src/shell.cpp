// Step 8.4: Shell, a port of the web build v27's shell / shellAny (reference/solidsketch_v27.html line 6919) on Manifold, no OpenCASCADE.
// The body is hollowed to walls of thickness t, with one flat outer face left open (or none: a closed hollow). A convex body: the cavity is
// the convex hull pulled in by t on every side, plane by plane (exact). Any other body: the cavity is the level set of the distance to
// the surface (a voxel grid for inside / outside and a coarse distance, the exact distance to the nearest triangle near the wall depth).
#include "sscore.h"
#include "manifold_bridge.hpp"
#include "mesh_handle.hpp"

#include <algorithm>
#include <array>
#include <cmath>
#include <cstdio>
#include <functional>
#include <stdexcept>
#include <unordered_map>
#include <vector>

namespace {
using V = std::array<double, 3>;
struct ShellFail : std::runtime_error { using std::runtime_error::runtime_error; };
// M8 gap 4: Cancel polls this token (set by ss_mesh_shell_ex) between the stages and in the level-set's distance function.
struct ShellCancel : ShellFail { ShellCancel() : ShellFail("Cancelled") {} };
bool cancelled(const ss_cancel *c) { return ss_cancel_requested(c) != 0; }

double ptTri(const V &p, const V &a, const V &b, const V &c) {  // distance from p to triangle abc (Ericson), web ptTri
    auto sub = [](const V &x, const V &y) { return V{x[0] - y[0], x[1] - y[1], x[2] - y[2]}; };
    auto dot = [](const V &u, const V &w) { return u[0] * w[0] + u[1] * w[1] + u[2] * w[2]; };
    auto nrm = [](const V &u) { return std::sqrt(u[0] * u[0] + u[1] * u[1] + u[2] * u[2]); };
    const V ab = sub(b, a), ac = sub(c, a), ap = sub(p, a);
    const double d1 = dot(ab, ap), d2 = dot(ac, ap);
    if (d1 <= 0 && d2 <= 0) return nrm(ap);
    const V bp = sub(p, b);
    const double d3 = dot(ab, bp), d4 = dot(ac, bp);
    if (d3 >= 0 && d4 <= d3) return nrm(bp);
    const double vc = d1 * d4 - d3 * d2;
    if (vc <= 0 && d1 >= 0 && d3 <= 0) { const double v = d1 / (d1 - d3); return nrm(V{ap[0] - v * ab[0], ap[1] - v * ab[1], ap[2] - v * ab[2]}); }
    const V cp = sub(p, c);
    const double d5 = dot(ab, cp), d6 = dot(ac, cp);
    if (d6 >= 0 && d5 <= d6) return nrm(cp);
    const double vb = d5 * d2 - d1 * d6;
    if (vb <= 0 && d2 >= 0 && d6 <= 0) { const double w = d2 / (d2 - d6); return nrm(V{ap[0] - w * ac[0], ap[1] - w * ac[1], ap[2] - w * ac[2]}); }
    const double va = d3 * d6 - d5 * d4;
    if (va <= 0 && (d4 - d3) >= 0 && (d5 - d6) >= 0) {
        const double w = (d4 - d3) / ((d4 - d3) + (d5 - d6));
        const V q{b[0] + w * (c[0] - b[0]), b[1] + w * (c[1] - b[1]), b[2] + w * (c[2] - b[2])};
        return nrm(sub(p, q));
    }
    const double den = 1 / (va + vb + vc), v = vb * den, w = vc * den;
    return nrm(V{ap[0] - ab[0] * v - ac[0] * w, ap[1] - ab[1] * v - ac[1] * w, ap[2] - ab[2] * v - ac[2] * w});
}

// web edt1: 1D squared Euclidean distance transform (Felzenszwalb)
void edt1(const std::vector<double> &f, std::vector<double> &d, std::vector<int> &v, std::vector<double> &z) {
    const int n = static_cast<int>(f.size());
    const double INF = 1e20;
    int k = 0;
    v[0] = 0; z[0] = -INF; z[1] = INF;
    for (int q = 1; q < n; ++q) {
        double s;
        do {
            const int r = v[k];
            s = ((f[q] + double(q) * q) - (f[r] + double(r) * r)) / (2.0 * q - 2.0 * r);
            if (s <= z[k]) --k; else break;
        } while (k >= 0);
        ++k; v[k] = q; z[k] = s; z[k + 1] = INF;
    }
    k = 0;
    for (int q = 0; q < n; ++q) { while (z[k + 1] < q) ++k; const int r = v[k]; d[q] = double(q - r) * (q - r) + f[r]; }
}

manifold::Manifold shellAny(const manifold::Manifold &body, double t, const double *on, const double *op, const ss_cancel *cancel) {
    const manifold::MeshGL64 g = body.GetMeshGL64();
    const int np = static_cast<int>(g.numProp), nt = static_cast<int>(g.triVerts.size() / 3);
    const manifold::Box bb = body.BoundingBox();
    const double size = std::max({bb.max.x - bb.min.x, bb.max.y - bb.min.y, bb.max.z - bb.min.z, 1e-9});
    const double e = std::max(size / 110, std::min(t / 2.2, size / 45));
    const int pad = 3;
    const double bmin[3] = {bb.min.x, bb.min.y, bb.min.z}, bmax[3] = {bb.max.x, bb.max.y, bb.max.z};
    const double o[3] = {bmin[0] - pad * e, bmin[1] - pad * e, bmin[2] - pad * e};
    int N[3];
    for (int i = 0; i < 3; ++i) N[i] = static_cast<int>(std::ceil((bmax[i] - bmin[i]) / e)) + 2 * pad + 1;
    const int nx = N[0], ny = N[1], nz = N[2];
    auto idx = [&](int i, int j, int k) { return (static_cast<size_t>(k) * ny + j) * nx + i; };
    std::vector<std::array<V, 3>> tri(nt);
    for (int f = 0; f < nt; ++f)
        for (int c = 0; c < 3; ++c) { const size_t vi = g.triVerts[3 * f + c] * np; tri[f][c] = {g.vertProperties[vi], g.vertProperties[vi + 1], g.vertProperties[vi + 2]}; }
    std::vector<char> skip(nt, 0);
    const double d0 = on ? on[0] * op[0] + on[1] * op[1] + on[2] * op[2] : 0;
    if (on)
        for (int f = 0; f < nt; ++f) {
            const V &a = tri[f][0], &b = tri[f][1], &c = tri[f][2];
            const double ux = b[0] - a[0], uy = b[1] - a[1], uz = b[2] - a[2], vx = c[0] - a[0], vy = c[1] - a[1], vz = c[2] - a[2];
            double qx = uy * vz - uz * vy, qy = uz * vx - ux * vz, qz = ux * vy - uy * vx;
            const double l = std::sqrt(qx * qx + qy * qy + qz * qz);
            if (!(l > 0)) continue;
            qx /= l; qy /= l; qz /= l;
            if (qx * on[0] + qy * on[1] + qz * on[2] > 0.999 && std::fabs(on[0] * a[0] + on[1] * a[1] + on[2] * a[2] - d0) < 1e-4 * size) skip[f] = 1;
        }
    // inside voxels: parity of z-ray crossings per (x, y) column
    std::vector<char> inside(static_cast<size_t>(nx) * ny * nz, 0);
    std::unordered_map<long long, std::vector<int>> cols;
    for (int f = 0; f < nt; ++f) {
        if ((f & 1023) == 0 && cancelled(cancel)) throw ShellCancel();
        const V &a = tri[f][0], &b = tri[f][1], &c = tri[f][2];
        const int i0 = std::max(0, int(std::floor((std::min({a[0], b[0], c[0]}) - o[0]) / e))), i1 = std::min(nx - 1, int(std::ceil((std::max({a[0], b[0], c[0]}) - o[0]) / e)));
        const int j0 = std::max(0, int(std::floor((std::min({a[1], b[1], c[1]}) - o[1]) / e))), j1 = std::min(ny - 1, int(std::ceil((std::max({a[1], b[1], c[1]}) - o[1]) / e)));
        for (int j = j0; j <= j1; ++j) for (int i = i0; i <= i1; ++i) cols[static_cast<long long>(j) * nx + i].push_back(f);
    }
    for (auto &kv : cols) {
        const int i = static_cast<int>(kv.first % nx), j = static_cast<int>(kv.first / nx);
        const double x = o[0] + i * e + 1e-7 * e, y = o[1] + j * e + 1.3e-7 * e;
        std::vector<double> zs;
        for (int f : kv.second) {
            const V &a = tri[f][0], &b = tri[f][1], &c = tri[f][2];
            const double d = (b[1] - c[1]) * (a[0] - c[0]) + (c[0] - b[0]) * (a[1] - c[1]);
            if (std::fabs(d) < 1e-18) continue;
            const double w1 = ((b[1] - c[1]) * (x - c[0]) + (c[0] - b[0]) * (y - c[1])) / d, w2 = ((c[1] - a[1]) * (x - c[0]) + (a[0] - c[0]) * (y - c[1])) / d, w3 = 1 - w1 - w2;
            if (w1 >= 0 && w2 >= 0 && w3 >= 0) zs.push_back(w1 * a[2] + w2 * b[2] + w3 * c[2]);
        }
        std::sort(zs.begin(), zs.end());
        for (size_t m = 0; m + 1 < zs.size(); m += 2) {
            const int k0 = std::max(0, int(std::ceil((zs[m] - o[2]) / e))), k1 = std::min(nz - 1, int(std::floor((zs[m + 1] - o[2]) / e)));
            for (int kk = k0; kk <= k1; ++kk) inside[idx(i, j, kk)] = 1;
        }
    }
    // coarse distance to the outside (exact Euclidean transform, separable, voxel units squared)
    const double INF = 1e20;
    std::vector<double> D(inside.size());
    for (size_t q = 0; q < D.size(); ++q) D[q] = inside[q] ? INF : 0;
    {
        const int mx = std::max({nx, ny, nz});
        std::vector<double> f(mx), d(mx), z(mx + 1);
        std::vector<int> v(mx);
        auto pass = [&](int n, int count, const std::function<size_t(int, int)> &at) {
            f.resize(n); d.resize(n);
            for (int c = 0; c < count; ++c) {
                if ((c & 1023) == 0 && cancelled(cancel)) throw ShellCancel();
                for (int q = 0; q < n; ++q) f[q] = D[at(c, q)];
                edt1(f, d, v, z);
                for (int q = 0; q < n; ++q) D[at(c, q)] = d[q];
            }
        };
        pass(nx, ny * nz, [&](int c, int q) { return static_cast<size_t>(c) * nx + q; });
        pass(ny, nx * nz, [&](int c, int q) { return (static_cast<size_t>(c / nx) * ny + q) * nx + c % nx; });
        pass(nz, nx * ny, [&](int c, int q) { return static_cast<size_t>(q) * nx * ny + c; });
    }
    // triangle bins for exact distances near the wall depth
    const double B = t + 3 * e;
    auto bk = [](long long a, long long b, long long c) { return (a * 73856093LL) ^ (b * 19349663LL) ^ (c * 83492791LL); };
    std::unordered_map<long long, std::vector<std::pair<std::array<int, 3>, int>>> bin;
    for (int f = 0; f < nt; ++f) {
        if (skip[f]) continue;
        const V &a = tri[f][0], &b = tri[f][1], &c = tri[f][2];
        int lo[3], hi[3];
        for (int i = 0; i < 3; ++i) { lo[i] = int(std::floor(std::min({a[i], b[i], c[i]}) / B)); hi[i] = int(std::floor(std::max({a[i], b[i], c[i]}) / B)); }
        for (int x = lo[0]; x <= hi[0]; ++x) for (int y = lo[1]; y <= hi[1]; ++y) for (int z = lo[2]; z <= hi[2]; ++z) bin[bk(x, y, z)].push_back({{x, y, z}, f});
    }
    auto exact = [&](const V &p) {
        const int cx = int(std::floor(p[0] / B)), cy = int(std::floor(p[1] / B)), cz = int(std::floor(p[2] / B));
        double best = B;
        for (int x = cx - 1; x <= cx + 1; ++x) for (int y = cy - 1; y <= cy + 1; ++y) for (int z = cz - 1; z <= cz + 1; ++z) {
            auto it = bin.find(bk(x, y, z));
            if (it == bin.end()) continue;
            for (auto &cell : it->second) {
                if (cell.first[0] != x || cell.first[1] != y || cell.first[2] != z) continue;
                const int f = cell.second;
                best = std::min(best, ptTri(p, tri[f][0], tri[f][1], tri[f][2]));
            }
        }
        return best;
    };
    auto clampi = [](int v, int lo, int hi) { return std::max(lo, std::min(hi, v)); };
    auto voxIn = [&](const V &p) {
        const int i = int(std::lround((p[0] - o[0]) / e)), j = int(std::lround((p[1] - o[1]) / e)), k = int(std::lround((p[2] - o[2]) / e));
        return i >= 0 && j >= 0 && k >= 0 && i < nx && j < ny && k < nz ? inside[idx(i, j, k)] != 0 : false;
    };
    auto coarse = [&](const V &p) {
        const int i = clampi(int(std::lround((p[0] - o[0]) / e)), 0, nx - 1), j = clampi(int(std::lround((p[1] - o[1]) / e)), 0, ny - 1), k = clampi(int(std::lround((p[2] - o[2]) / e)), 0, nz - 1);
        return std::sqrt(D[idx(i, j, k)]) * e;
    };
    auto sdf = [&](manifold::vec3 pp) -> double {   // positive inside: the distance to the nearest wall (the open face does not count)
        if (cancelled(cancel)) return -e;  // outside everywhere: the level set ends quickly, then the cancel is thrown
        V p{pp.x, pp.y, pp.z}, q = p;
        bool above = false;
        if (on) {
            const double sd = on[0] * p[0] + on[1] * p[1] + on[2] * p[2] - d0;
            if (sd > -2 * e) { above = true; const double back = sd + 2 * e; q = {p[0] - on[0] * back, p[1] - on[1] * back, p[2] - on[2] * back}; }
        }
        if (!voxIn(q)) return -e;
        const double c = above ? t + 2 * e : coarse(p);
        if (!above && c > t + 3 * e) return c;
        return exact(p);
    };
    manifold::Box box{{bmin[0] - e, bmin[1] - e, bmin[2] - e}, {bmax[0] + e, bmax[1] + e, bmax[2] + e}};
    if (on) {
        if (on[0] > 0.5) box.max.x += 3 * e + t; if (on[0] < -0.5) box.min.x -= 3 * e + t;
        if (on[1] > 0.5) box.max.y += 3 * e + t; if (on[1] < -0.5) box.min.y -= 3 * e + t;
        if (on[2] > 0.5) box.max.z += 3 * e + t; if (on[2] < -0.5) box.min.z -= 3 * e + t;
    }
    const manifold::Manifold cav = manifold::Manifold::LevelSet(sdf, box, e, t, -1, false);
    if (cancelled(cancel)) throw ShellCancel();
    if (!(cav.Volume() > 1e-9)) throw ShellFail("The wall is too thick for this body");
    return cav;
}

manifold::Manifold shellCavity(const manifold::Manifold &body, double t, const double *on, const double *op, bool *convex, const ss_cancel *cancel) {
    const manifold::Manifold hull = body.Hull();
    *convex = !(hull.Volume() - body.Volume() > 1e-4 * std::max(1.0, body.Volume()));
    if (!*convex) return shellAny(body, t, on, op, cancel);
    const manifold::MeshGL64 g = hull.GetMeshGL64();
    const int np = static_cast<int>(g.numProp);
    const manifold::Box bb = body.BoundingBox();
    const double size = std::max({bb.max.x - bb.min.x, bb.max.y - bb.min.y, bb.max.z - bb.min.z, 1e-9});
    const double tol = 1e-5 * size;
    struct Pl { manifold::vec3 n; double d; };
    std::vector<Pl> planes;
    for (size_t i = 0; i + 2 < g.triVerts.size(); i += 3) {
        const double *a = &g.vertProperties[g.triVerts[i] * np], *b = &g.vertProperties[g.triVerts[i + 1] * np], *c = &g.vertProperties[g.triVerts[i + 2] * np];
        const double ux = b[0] - a[0], uy = b[1] - a[1], uz = b[2] - a[2], vx = c[0] - a[0], vy = c[1] - a[1], vz = c[2] - a[2];
        double nx = uy * vz - uz * vy, ny = uz * vx - ux * vz, nz = ux * vy - uy * vx;
        const double l = std::sqrt(nx * nx + ny * ny + nz * nz);
        if (l < 1e-12 * size * size) continue;
        nx /= l; ny /= l; nz /= l;
        const double d = nx * a[0] + ny * a[1] + nz * a[2];
        bool dup = false;
        for (auto &q : planes) if (q.n.x * nx + q.n.y * ny + q.n.z * nz > 1 - 1e-5 && std::fabs(q.d - d) < 50 * tol) { dup = true; break; }
        if (!dup) planes.push_back({{nx, ny, nz}, d});
    }
    const manifold::vec3 c{(bb.min.x + bb.max.x) / 2, (bb.min.y + bb.max.y) / 2, (bb.min.z + bb.max.z) / 2};
    manifold::Manifold cav = manifold::Manifold::Cube({size * 3, size * 3, size * 3}, true).Translate(c);
    int opened = 0;
    for (auto &q : planes) {
        if (on && std::fabs(q.n.x * on[0] + q.n.y * on[1] + q.n.z * on[2]) > 0.999 && std::fabs(q.n.x * op[0] + q.n.y * op[1] + q.n.z * op[2] - q.d) < 1e-3 * size) { ++opened; continue; }
        cav = cav.TrimByPlane({-q.n.x, -q.n.y, -q.n.z}, -(q.d - t));
        if (!(cav.Volume() > 0)) throw ShellFail("The wall is too thick for this body");
    }
    if (on && !opened) throw ShellFail("Pick a flat outer face to open");
    return cav.AsOriginal();  // one smooth inner surface, not a face per trim
}
} // namespace

extern "C" ss_mesh *ss_mesh_shell(const ss_mesh *m, double t, const double open_n[3], const double open_p[3], char *err, int err_cap) {
    return ss_mesh_shell_ex(m, t, open_n, open_p, nullptr, err, err_cap);
}

extern "C" ss_mesh *ss_mesh_shell_ex(const ss_mesh *m, double t, const double open_n[3], const double open_p[3], ss_cancel *cancel,
                                     char *err, int err_cap) {
    auto say = [&](const char *s) { if (err && err_cap > 0) std::snprintf(err, err_cap, "%s", s); };
    if (err && err_cap > 0) err[0] = 0;
    if (!m) { say("No body"); return nullptr; }
    if (!(t > 0)) { say("Set a wall thickness first"); return nullptr; }
    try {
        const manifold::Manifold body = ss::to_manifold(m->mesh);
        bool convex = true;
        const manifold::Manifold cav = shellCavity(body, t, open_n, open_n ? open_p : nullptr, &convex, cancel);
        if (cancelled(cancel)) throw ShellCancel();
        const manifold::Manifold out = body - cav;
        out.NumTri();  // evaluate the difference here, then look at the token once more
        if (cancelled(cancel)) throw ShellCancel();
        if (out.Status() != manifold::Manifold::Error::NoError || !(out.Volume() > 1e-9) || out.Volume() > body.Volume() * (1 - 1e-6))
            throw ShellFail("The wall is too thick for this body");
        return new ss_mesh{ss::from_manifold(out)};
    } catch (const ShellFail &e) {
        say(e.what());
        return nullptr;
    } catch (const std::exception &e) {
        say("Operation failed because the resulting body wouldn't be valid");
        return nullptr;
    }
}
