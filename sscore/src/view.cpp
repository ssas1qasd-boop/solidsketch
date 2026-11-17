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

// quaternion (w, x, y, z) helpers
struct Q {
    double w, x, y, z;
};
Q qmul(Q a, Q b) {
    return {a.w * b.w - a.x * b.x - a.y * b.y - a.z * b.z, a.w * b.x + a.x * b.w + a.y * b.z - a.z * b.y,
            a.w * b.y - a.x * b.z + a.y * b.w + a.z * b.x, a.w * b.z + a.x * b.y - a.y * b.x + a.z * b.w};
}
Q qnorm(Q a) {
    const double l = std::sqrt(a.w * a.w + a.x * a.x + a.y * a.y + a.z * a.z);
    return l > 0 ? Q{a.w / l, a.x / l, a.y / l, a.z / l} : Q{1, 0, 0, 0};
}
Q qaxis(V axis, double ang) {
    const V a = norm(axis);
    const double s = std::sin(ang / 2);
    return {std::cos(ang / 2), a.x * s, a.y * s, a.z * s};
}
V qrot(Q q, V v) {  // q v q*
    const V u{q.x, q.y, q.z};
    const V t = cross(u, v) * 2;
    return v + t * q.w + cross(u, t);
}
// the turn whose columns are the orthonormal axes r, u, b
Q qfrom(V r, V u, V b) {
    const double m00 = r.x, m11 = u.y, m22 = b.z, tr = m00 + m11 + m22;
    Q q;
    if (tr > 0) {
        const double s = std::sqrt(tr + 1) * 2;
        q = {s / 4, (u.z - b.y) / s, (b.x - r.z) / s, (r.y - u.x) / s};
    } else if (m00 > m11 && m00 > m22) {
        const double s = std::sqrt(1 + m00 - m11 - m22) * 2;
        q = {(u.z - b.y) / s, s / 4, (u.x + r.y) / s, (b.x + r.z) / s};
    } else if (m11 > m22) {
        const double s = std::sqrt(1 + m11 - m00 - m22) * 2;
        q = {(b.x - r.z) / s, (u.x + r.y) / s, s / 4, (b.y + u.z) / s};
    } else {
        const double s = std::sqrt(1 + m22 - m00 - m11) * 2;
        q = {(r.y - u.x) / s, (b.x + r.z) / s, (b.y + u.z) / s, s / 4};
    }
    return qnorm(q);
}
bool has_q(const ss_camera *c) { return c->q[0] * c->q[0] + c->q[1] * c->q[1] + c->q[2] * c->q[2] + c->q[3] * c->q[3] > 1e-12; }
Q getq(const ss_camera *c) { return qnorm({c->q[0], c->q[1], c->q[2], c->q[3]}); }
void setq(ss_camera *c, Q q) { q = qnorm(q); c->q[0] = q.w; c->q[1] = q.x; c->q[2] = q.y; c->q[3] = q.z; }

// the camera's right, up and back (target toward the camera) axes: from q, or from yaw / pitch with Z up
void frame(const ss_camera *c, V b[3]) {
    if (!has_q(c)) { basis(c->yaw, c->pitch, b); return; }
    const Q q = getq(c);
    b[0] = norm(qrot(q, {1, 0, 0}));
    b[1] = norm(qrot(q, {0, 1, 0}));
    b[2] = norm(qrot(q, {0, 0, 1}));
}

// yaw / pitch that follow the view direction (for callers that read them)
void sync_angles(ss_camera *c) {
    V b[3];
    frame(c, b);
    c->pitch = std::asin(std::max(-1.0, std::min(1.0, b[2].z)));
    if (std::hypot(b[2].x, b[2].y) > 1e-9) c->yaw = std::atan2(b[2].y, b[2].x);
}

V position(const ss_camera *c) {
    V b[3];
    frame(c, b);
    return load(c->target) + b[2] * (c->ortho > 0.5 ? c->dist * SS_ORTHO_BACK : c->dist);
}

// forward, right, up of the view
void look(const ss_camera *c, V &fwd, V &right, V &up) {
    V b[3];
    frame(c, b);
    fwd = b[2] * -1;
    right = b[0];
    up = b[1];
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
    *c = ss_camera{{0, 0, 1.5}, 28, -0.9, 0.5, 45, width, height, {0, 0, 0, 0}, 0};
    V b[3];
    basis(c->yaw, c->pitch, b);
    setq(c, qfrom(b[0], b[1], b[2]));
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
    // owner 2026-11-17: near is 1/1000 of the distance, so a pinch close up (the thread's teeth) never cuts the body
    if (c->ortho > 0.5) {  // parallel: covers 999 x dist in front of the target and 1000 x dist behind it
        const double h = c->dist * tan_half_fov(c), w = h * aspect(c);
        const double n = c->dist, fa = c->dist * (2 * SS_ORTHO_BACK);
        const float p[16] = {float(1 / w), 0, 0, 0, 0, float(1 / h), 0, 0, 0, 0, float(-2 / (fa - n)), 0,
                             0, 0, float(-(fa + n) / (fa - n)), 1};
        std::copy(p, p + 16, proj);
        return;
    }
    const double n = std::max(1e-12, c->dist * 0.001), fa = std::max(c->dist * 1500, 1e-6);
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
    if (c->ortho > 0.5) {  // parallel rays from the eye plane far behind the target
        store(position(c) + r * (nx * th * aspect(c) * c->dist) + u * (ny * th * c->dist), o);
        store(f, d);
        return;
    }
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
    if (c->ortho > 0.5) {
        xy[0] = (dot(q, r) / (c->dist * th * aspect(c)) + 1) / 2 * c->width;
        xy[1] = (1 - dot(q, u) / (c->dist * th)) / 2 * c->height;
        return 1;
    }
    const double nx = dot(q, r) / (z * th * aspect(c)), ny = dot(q, u) / (z * th);
    xy[0] = (nx + 1) / 2 * c->width;
    xy[1] = (1 - ny) / 2 * c->height;
    return 1;
}

double ss_camera_world_per_px(const ss_camera *c, const double *at) {
    double d = c->dist;
    if (at && !(c->ortho > 0.5)) {  // orthographic: the same everywhere
        V f, r, u;
        look(c, f, r, u);
        const double dd = dot(load(at) - position(c), f);
        if (dd > 1e-6) d = dd;
    }
    return 2 * d * tan_half_fov(c) / std::max(1.0, c->height);
}

// owner 2026-11-17: a free turn (trackball on the screen axes): a sideways drag turns about the screen's up axis, an
// up / down drag about its right axis; no pitch limit, any number of turns, no jump at 90 or 180 degrees. The same
// signs as the old yaw / pitch orbit, so a drag to the right always turns the model to the right.
void ss_camera_orbit(ss_camera *c, double dx, double dy, const double *pivot) {
    c->ortho = 0;  // owner 2026-11-17: an orbit goes back to perspective
    V b[3];
    frame(c, b);
    if (!has_q(c)) setq(c, qfrom(b[0], b[1], b[2]));
    const Q d = qmul(qaxis(b[1], -dx * kOrbitPerPx), qaxis(b[0], -dy * kOrbitPerPx));
    if (pivot) {  // the target turns with the camera about the pivot, so the pivot keeps its place on screen
        const V t = load(c->target) - load(pivot);
        store(load(pivot) + qrot(d, t), c->target);
    }
    setq(c, qmul(d, getq(c)));
    sync_angles(c);
}

int ss_camera_point_under(const ss_camera *c, double x, double y, double out[3]) {
    // empty scene: the plane through the orbit centre facing the camera (web: pointUnder, last case)
    double o[3], d[3];
    ss_camera_ray(c, x, y, o, d);
    V b[3];
    frame(c, b);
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
    out->ortho = 0;  // the 2D button keeps perspective
    V b[3];
    basis(out->yaw, out->pitch, b);  // Z up, as the plane's 2D view shows it
    setq(out, qfrom(b[0], b[1], b[2]));
}

int ss_camera_standard_view(const ss_camera *c, int which, const double center[3], ss_camera *out) {
    // right, up, back of each view; Front / Right / Top as the Front / Side / Top sketch planes show them
    const double r3 = 1 / std::sqrt(3.0);
    V r, u, b;
    switch (which) {
    case SS_VIEW_ISO: b = {r3, -r3, r3}; r = norm(cross({0, 0, 1}, b)); u = cross(b, r); break;
    case SS_VIEW_TOP: r = {1, 0, 0}; u = {0, 1, 0}; b = {0, 0, 1}; break;
    case SS_VIEW_FRONT: r = {1, 0, 0}; u = {0, 0, 1}; b = {0, -1, 0}; break;
    case SS_VIEW_RIGHT: r = {0, 1, 0}; u = {0, 0, 1}; b = {1, 0, 0}; break;
    case SS_VIEW_BACK: r = {-1, 0, 0}; u = {0, 0, 1}; b = {0, 1, 0}; break;
    case SS_VIEW_LEFT: r = {0, -1, 0}; u = {0, 0, 1}; b = {-1, 0, 0}; break;
    case SS_VIEW_BOTTOM: r = {1, 0, 0}; u = {0, -1, 0}; b = {0, 0, -1}; break;
    default: return 0;
    }
    *out = *c;
    if (center) std::copy(center, center + 3, out->target);
    setq(out, qfrom(r, u, b));
    sync_angles(out);
    out->ortho = which == SS_VIEW_ISO ? 0 : 1;  // owner 2026-11-17: the six sides are flat (orthographic) projections
    return 1;
}

double ss_grid_step(const ss_camera *c) { return std::pow(10.0, std::floor(std::log10(std::max(1e-6, c->dist / 20)))); }

} // extern "C"
