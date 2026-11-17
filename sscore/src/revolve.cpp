// Revolve and helical revolve (web v27 x24Rev / x24Helix / revolveSolids): a closed profile loop given as [r, z] pairs
// (r: distance from the axis, z: along the axis) turned about the axis by `angle_deg`, rising `height` along it while
// it turns (a helix: a thread). Placed with the frame origin + r cos t U + r sin t V + z N.
#include "sscore.h"

#include <algorithm>
#include <array>
#include <cmath>
#include <cstdio>
#include <string>
#include <vector>

#include <manifold/polygon.h>

namespace {
constexpr double kPi = 3.14159265358979323846;
constexpr int SEGS_TURN = 64;  // web SEGS_TURN

void put(char *err, int cap, const std::string &s) {
    if (err && cap > 0) std::snprintf(err, static_cast<std::size_t>(cap), "%s", s.c_str());
}

// web xtNum(v, d): rounded to d decimals, no trailing zeros
std::string num(double v, int d) {
    const double k = std::pow(10.0, d);
    double r = std::round(v * k) / k;
    if (r == 0) r = 0;
    char b[64];
    std::snprintf(b, sizeof b, "%.*f", d, r);
    std::string s = b;
    if (s.find('.') != std::string::npos) {
        while (!s.empty() && s.back() == '0') s.pop_back();
        if (!s.empty() && s.back() == '.') s.pop_back();
    }
    return s;
}
}  // namespace

extern "C" int ss_revolve_segments(double angle_deg, double height, double r_max) {
    if (height != 0) return std::max(8, static_cast<int>(std::ceil(std::fabs(angle_deg) / 360.0 * SEGS_TURN - 1e-9)));
    const double a = std::min(360.0, std::fabs(angle_deg));
    return std::max(3, static_cast<int>(std::ceil(ss_circle_segments(r_max) * a / 360.0 - 1e-9)));
}

extern "C" ss_mesh *ss_revolve(const double *loop, int n, double angle_deg, double height, const double origin[3],
                               const double U[3], const double V[3], const double N[3], char *err, int err_cap) {
    put(err, err_cap, "");
    if (!loop || n < 3 || !origin || !U || !V || !N) { put(err, err_cap, "Profile needs at least 3 points"); return nullptr; }
    std::vector<std::array<double, 2>> P;
    double scale = 1;
    for (int i = 0; i < n; ++i) scale = std::max(scale, std::fabs(loop[2 * i]) + std::fabs(loop[2 * i + 1]));
    const double tol = 1e-6 * scale;
    for (int i = 0; i < n; ++i) {
        if (loop[2 * i] < -tol) { put(err, err_cap, "The shape crosses the line — keep it on one side of the axis"); return nullptr; }
        std::array<double, 2> q{std::max(0.0, loop[2 * i]), loop[2 * i + 1]};
        if (!P.empty() && std::hypot(q[0] - P.back()[0], q[1] - P.back()[1]) < tol) continue;
        P.push_back(q);
    }
    if (P.size() > 2 && std::hypot(P[0][0] - P.back()[0], P[0][1] - P.back()[1]) < tol) P.pop_back();
    if (P.size() < 3) { put(err, err_cap, "Profile needs at least 3 points"); return nullptr; }
    double area = 0;
    for (std::size_t i = 0; i < P.size(); ++i) { const auto &a = P[i], &b = P[(i + 1) % P.size()]; area += a[0] * b[1] - b[0] * a[1]; }
    if (area < 0) std::reverse(P.begin(), P.end());
    if (std::fabs(angle_deg) < 1e-9) { put(err, err_cap, "Set an angle first"); return nullptr; }

    const bool helix = height != 0;
    const double ang = helix ? angle_deg : std::max(-360.0, std::min(360.0, angle_deg));
    const bool full = !helix && std::fabs(ang) >= 360 - 1e-9;
    if (helix) {
        const double turns = std::fabs(ang) / 360, pitch = std::fabs(height) / std::max(turns, 1e-9);
        double z0 = 1e300, z1 = -1e300;
        for (const auto &q : P) { z0 = std::min(z0, q[1]); z1 = std::max(z1, q[1]); }
        if (turns > 1 + 1e-9 && z1 - z0 >= pitch - 1e-9) {
            put(err, err_cap, "The profile is " + num(z1 - z0, 3) + " tall but the pitch is " + num(pitch, 3) + ": the turns would overlap");
            return nullptr;
        }
    }
    double rmax = 0;
    for (const auto &q : P) rmax = std::max(rmax, q[0]);
    const int m = static_cast<int>(P.size());
    const int segs = ss_revolve_segments(ang, height, rmax);
    const int rings = full ? segs : segs + 1;
    std::vector<double> pos;
    pos.reserve(static_cast<std::size_t>(rings) * m * 3);
    // a full turn shares the points on the axis between the rings (one vertex each)
    std::vector<int> axisVert(m, -1);
    std::vector<int> idx(static_cast<std::size_t>(rings) * m);
    for (int k = 0; k < rings; ++k) {
        const double t = ang * kPi / 180 * k / segs, dz = helix ? height * k / segs : 0, c = std::cos(t), s = std::sin(t);
        for (int j = 0; j < m; ++j) {
            if (full && P[j][0] <= tol && axisVert[j] >= 0) { idx[k * m + j] = axisVert[j]; continue; }
            const double x = P[j][0] * c, y = P[j][0] * s, z = P[j][1] + dz;
            const int v = static_cast<int>(pos.size() / 3);
            for (int a = 0; a < 3; ++a) pos.push_back(origin[a] + x * U[a] + y * V[a] + z * N[a]);
            idx[k * m + j] = v;
            if (full && P[j][0] <= tol) axisVert[j] = v;
        }
    }
    std::vector<int> tri;
    auto add = [&](int a, int b, int c) { if (a != b && b != c && a != c) { tri.push_back(a); tri.push_back(b); tri.push_back(c); } };
    for (int k = 0; k < segs; ++k) {
        const int k2 = full ? (k + 1) % segs : k + 1;
        for (int j = 0; j < m; ++j) {
            const int a = idx[k * m + j], b = idx[k * m + (j + 1) % m], a2 = idx[k2 * m + j], b2 = idx[k2 * m + (j + 1) % m];
            add(a, a2, b2);
            add(a, b2, b);
        }
    }
    if (!full) {
        manifold::Polygons polys(1);
        for (const auto &q : P) polys[0].push_back(manifold::vec2(q[0], q[1]));
        for (const manifold::ivec3 &t : manifold::Triangulate(polys)) {
            add(idx[t[0]], idx[t[1]], idx[t[2]]);
            add(idx[segs * m + t[0]], idx[segs * m + t[2]], idx[segs * m + t[1]]);
        }
    }
    // outward normals: flip when the signed volume is negative
    double vol = 0;
    for (std::size_t t = 0; t < tri.size(); t += 3) {
        const double *A = &pos[3 * tri[t]], *B = &pos[3 * tri[t + 1]], *C = &pos[3 * tri[t + 2]];
        vol += A[0] * (B[1] * C[2] - B[2] * C[1]) - A[1] * (B[0] * C[2] - B[2] * C[0]) + A[2] * (B[0] * C[1] - B[1] * C[0]);
    }
    if (vol < 0) for (std::size_t t = 0; t < tri.size(); t += 3) std::swap(tri[t + 1], tri[t + 2]);
    ss_mesh *out = ss_mesh_decode(pos.data(), static_cast<int>(pos.size() / 3), tri.data(), static_cast<int>(tri.size() / 3));
    if (!out) put(err, err_cap, "Operation produced invalid geometry");
    return out;
}

// ---- Section View (web secSync: b.man.trimByPlane(n, d)): the part of the body on the side n points to ----
#include "manifold_bridge.hpp"
#include "mesh_handle.hpp"

extern "C" ss_mesh *ss_mesh_trim_plane(const ss_mesh *m, const double n[3], double d) {
    if (!m || !n) return nullptr;
    try {
        const manifold::Manifold r = ss::to_manifold(m->mesh).TrimByPlane({n[0], n[1], n[2]}, d);
        return new ss_mesh{ss::from_manifold(r)};
    } catch (...) {
        return nullptr;
    }
}
