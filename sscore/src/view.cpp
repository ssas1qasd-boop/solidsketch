// Sketch planes and the 3D view camera (milestone 5). The behaviour follows the web build (reference/solidsketch_v25.html):
// Z up; the camera circles cam.target at cam.dist with yaw/pitch (updateCamera); orbit turns about a pivot that stays
// put on screen (orbit); zoom scales about the point under the fingers (zoomAt); pan moves the target so the point
// under the fingers follows them (pan); lookAtPlane; the adaptive grid step. Screen units are the caller's (the app
// passes dp, which match the web build's CSS pixels, so the web build's constants apply unchanged).
#include "sscore.h"

#include <algorithm>
#include <cmath>

namespace {

constexpr double kPi = 3.14159265358979323846;
constexpr double kOrbitPerPx = 0.006;  // radians per screen unit (web: orbit)
constexpr double kMaxPitch = 1.5;      // radians, about 86 degrees (web: orbit, lookAtPlane)

struct V {
    double x, y, z;
};
V operator+(V a, V b) { return {a.x + b.x, a.y + b.y, a.z + b.z}; }
V operator-(V a, V b) { return {a.x - b.x, a.y - b.y, a.z - b.z}; }
V operator*(V a, double k) { return {a.x * k, a.y * k, a.z * k}; }
double dot(V a, V b) { return a.x * b.x + a.y * b.y + a.z * b.z; }
V cross(V a, V b) { return {a.y * b.z - a.z * b.y, a.z * b.x - a.x * b.z, a.x * b.y - a.y * b.x}; }
V norm(V a) {
    const double l = std::sqrt(dot(a, a));
    return l > 0 ? a * (1 / l) : a;
}
V load(const double *p) { return {p[0], p[1], p[2]}; }
void store(V a, double *p) {
    p[0] = a.x;
    p[1] = a.y;
    p[2] = a.z;
}

// camBasis: x right, y up, z from the target toward the camera
void basis(double yaw, double pitch, V b[3]) {
    const double cp = std::cos(pitch);
    b[2] = {cp * std::cos(yaw), cp * std::sin(yaw), std::sin(pitch)};
    b[0] = norm(cross({0, 0, 1}, b[2]));
    b[1] = cross(b[2], b[0]);
}

V position(const ss_camera *c) {
    const double cp = std::cos(c->pitch);
    return load(c->target) + V{cp * std::cos(c->yaw), cp * std::sin(c->yaw), std::sin(c->pitch)} * c->dist;
}

// three.js camera.lookAt(target) with up = +Z: forward, right, up
void look(const ss_camera *c, V &fwd, V &right, V &up) {
    fwd = norm(load(c->target) - position(c));
    right = norm(cross(fwd, {0, 0, 1}));
    up = cross(right, fwd);
}

double tan_half_fov(const ss_camera *c) { return std::tan(c->fov_deg * kPi / 360); }
double aspect(const ss_camera *c) { return c->width / std::max(1.0, c->height); }

} // namespace

extern "C" {

int ss_plane_principal(int which, ss_plane *out) {
    static const ss_plane planes[3] = {
        {{0, 0, 0}, {1, 0, 0}, {0, 1, 0}, {0, 0, 1}},   // Top (horizontal)
        {{0, 0, 0}, {1, 0, 0}, {0, 0, 1}, {0, -1, 0}},  // Front (elevation)
        {{0, 0, 0}, {0, 1, 0}, {0, 0, 1}, {1, 0, 0}},   // Side (elevation)
    };
    if (!out || which < SS_PLANE_TOP || which > SS_PLANE_SIDE) return 0;
    *out = planes[which];
    return 1;
}

void ss_plane_to_world(const ss_plane *p, double u, double v, double offset, double out[3]) {
    store(load(p->origin) + load(p->u) * u + load(p->v) * v + load(p->n) * offset, out);
}

int ss_plane_ray_hit(const ss_plane *p, const double o[3], const double d[3], double uv[2], double *t) {
    const V n = load(p->n), dir = load(d);
    const double den = dot(dir, n);
    if (std::fabs(den) < 1e-12) return 0;
    const double tt = dot(load(p->origin) - load(o), n) / den;
    if (!(tt > 0)) return 0;
    const V hit = load(o) + dir * tt - load(p->origin);
    if (uv) {
        uv[0] = dot(hit, load(p->u));
        uv[1] = dot(hit, load(p->v));
    }
    if (t) *t = tt;
    return 1;
}

void ss_camera_default(ss_camera *c, double width, double height) {
    *c = ss_camera{{0, 0, 1.5}, 28, -0.9, 0.5, 45, width, height};
}

void ss_camera_position(const ss_camera *c, double out[3]) { store(position(c), out); }

void ss_camera_matrices(const ss_camera *c, float view[16], float proj[16]) {
    V f, r, u;
    look(c, f, r, u);
    const V e = position(c);
    const float m[16] = {float(r.x), float(u.x), float(-f.x), 0, float(r.y), float(u.y), float(-f.y), 0,
                         float(r.z), float(u.z), float(-f.z), 0, float(-dot(r, e)), float(-dot(u, e)), float(dot(f, e)), 1};
    std::copy(m, m + 16, view);
    // near follows the zoom, far reaches far beyond (web: updateCamera, without a scene)
    const double n = std::max(1e-12, c->dist * 0.002), fa = std::max(c->dist * 3000, 1e-6);
    const double ty = 1 / tan_half_fov(c), tx = ty / aspect(c);
    const float p[16] = {float(tx), 0, 0, 0, 0, float(ty), 0, 0, 0, 0, float(-(fa + n) / (fa - n)), -1,
                         0, 0, float(-2 * fa * n / (fa - n)), 0};
    std::copy(p, p + 16, proj);
}

void ss_camera_ray(const ss_camera *c, double x, double y, double o[3], double d[3]) {
    V f, r, u;
    look(c, f, r, u);
    const double nx = x / std::max(1.0, c->width) * 2 - 1, ny = 1 - y / std::max(1.0, c->height) * 2;
    const double th = tan_half_fov(c);
    store(position(c), o);
    store(norm(f + r * (nx * th * aspect(c)) + u * (ny * th)), d);
}

int ss_camera_project(const ss_camera *c, const double w[3], double xy[2]) {
    V f, r, u;
    look(c, f, r, u);
    const V q = load(w) - position(c);
    const double z = dot(q, f);
    if (!(z > 0)) return 0;
    const double th = tan_half_fov(c);
    const double nx = dot(q, r) / (z * th * aspect(c)), ny = dot(q, u) / (z * th);
    xy[0] = (nx + 1) / 2 * c->width;
    xy[1] = (1 - ny) / 2 * c->height;
    return 1;
}

double ss_camera_world_per_px(const ss_camera *c, const double *at) {
    double d = c->dist;
    if (at) {
        V f, r, u;
        look(c, f, r, u);
        const double dd = dot(load(at) - position(c), f);
        if (dd > 1e-6) d = dd;
    }
    return 2 * d * tan_half_fov(c) / std::max(1.0, c->height);
}

void ss_camera_orbit(ss_camera *c, double dx, double dy, const double *pivot) {
    const double y0 = c->yaw, p0 = c->pitch;
    const double y1 = y0 - dx * kOrbitPerPx, p1 = std::min(kMaxPitch, std::max(-kMaxPitch, p0 + dy * kOrbitPerPx));
    if (pivot) {  // the target turns with the camera about the pivot, so the pivot keeps its place on screen
        V b1[3], b2[3];
        basis(y0, p0, b1);
        basis(y1, p1, b2);
        const V t = load(c->target) - load(pivot);
        const double loc[3] = {dot(b1[0], t), dot(b1[1], t), dot(b1[2], t)};
        store(load(pivot) + b2[0] * loc[0] + b2[1] * loc[1] + b2[2] * loc[2], c->target);
    }
    c->yaw = y1;
    c->pitch = p1;
}

int ss_camera_point_under(const ss_camera *c, double x, double y, double out[3]) {
    // empty scene: the plane through the orbit centre facing the camera (web: pointUnder, last case)
    double o[3], d[3];
    ss_camera_ray(c, x, y, o, d);
    V b[3];
    basis(c->yaw, c->pitch, b);
    const double den = dot(load(d), b[2]);
    if (std::fabs(den) < 1e-9) return 0;
    const double t = dot(load(c->target) - load(o), b[2]) / den;
    if (!(t > 0)) return 0;
    store(load(o) + load(d) * t, out);
    return 1;
}

int ss_camera_zoom_at(ss_camera *c, double x, double y, double k, const double *about, double out[3]) {
    double q[3];
    const bool have = about ? (std::copy(about, about + 3, q), true) : ss_camera_point_under(c, x, y, q) != 0;
    const double lo = 1e-6;  // a millionth of the model; without a model its size counts as 1
    double nd = c->dist * k;
    if (k < 1) nd = std::max(nd, std::min(lo, c->dist));
    nd = std::min(nd, 1e15);
    k = nd / c->dist;
    if (!std::isfinite(k) || k <= 0) return 0;
    if (have) store(load(q) + (load(c->target) - load(q)) * k, c->target);
    c->dist = nd;
    if (have && out) std::copy(q, q + 3, out);
    return have ? 1 : 0;
}

void ss_camera_pan(ss_camera *c, double dx, double dy, const double *at) {
    V f, r, u;
    look(c, f, r, u);
    const double k = ss_camera_world_per_px(c, at);
    store(load(c->target) + r * (-dx * k) + u * (dy * k), c->target);
}

void ss_camera_look_at_plane(const ss_camera *c, const ss_plane *p, const double *extent, ss_camera *out) {
    const V n = load(p->n);
    *out = *c;
    out->pitch = std::max(-kMaxPitch, std::min(kMaxPitch, std::asin(std::max(-1.0, std::min(1.0, n.z)))));
    out->yaw = std::fabs(n.z) < 0.999 ? std::atan2(n.y, n.x) : (n.z > 0 ? -kPi / 2 : kPi / 2);
    if (extent) {  // u0, v0, u1, v1 of what is drawn on the plane: look at its middle from a distance that fits it
        ss_plane_to_world(p, (extent[0] + extent[2]) / 2, (extent[1] + extent[3]) / 2, 0, out->target);
        const double ext = std::max({extent[2] - extent[0], extent[3] - extent[1], 1.0});
        const double asp = std::max(0.4, std::min(1.0, aspect(c)));
        out->dist = std::max(8.0, ext * 1.9 / asp);
    } else {
        std::copy(p->origin, p->origin + 3, out->target);
        out->dist = 20;
    }
    // turn the short way round (web: animateCamera)
    while (out->yaw - c->yaw > kPi) out->yaw -= 2 * kPi;
    while (out->yaw - c->yaw < -kPi) out->yaw += 2 * kPi;
}

double ss_grid_step(const ss_camera *c) { return std::pow(10.0, std::floor(std::log10(std::max(1e-6, c->dist / 20)))); }

} // extern "C"
