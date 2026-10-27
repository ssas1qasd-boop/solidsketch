// Editing a sketch (milestone 5, step 5.6), as the web build's Edit sketch (reference/solidsketch_v25.html:
// rectAtCorner, skMovePoint, rectCornerTo, beginLineDrag/moveLineDrag, beginVertexDrag/moveVertexDrag, setSkLength,
// deleteSelectedVertex, deleteSelectedShape, beginCircleDrag/moveCircleDrag). Differences: circles are exact, so a
// circle moves or resizes as one piece and Delete shape removes a circle only when the whole circle is on the loop;
// the ends of a dragged line move together (the web build moves one end, then the other, so a line dragged exactly
// onto its own end could fold up).
#include "sscore.h"
#include "sketch.hpp"

#include <algorithm>
#include <cmath>
#include <vector>

namespace {

using Line = ss_sketch::Line;
using Circle = ss_sketch::Circle;

constexpr double kSame = 1e-9;     // web: skEq
constexpr double kOnLoop = 1e-5;   // a line end on a region loop (the regions merge points within 1e-6)
constexpr double kOnPolygon = 0.02;  // a circle's rim on a loop (its polygon is within 0.01 mm of the circle)
constexpr int kRimSamples = 16;
constexpr double kPi = 3.14159265358979323846;

bool same(const double p[2], const double q[2]) { return std::hypot(p[0] - q[0], p[1] - q[1]) < kSame; }

double snap_dist(double v) { return std::round(v * 10) / 10; }  // web: snapDist

void set2(double d[2], double x, double y) { d[0] = x, d[1] = y; }

// Moves every line end at from[k] to to[k], all at once (web: skMovePoint, once per point).
void move_points(std::vector<Line> &lines, const double (*from)[2], const double (*to)[2], int n) {
    for (Line &l : lines)
        for (double *e : {l.a, l.b})
            for (int k = 0; k < n; k++)
                if (same(e, from[k])) {
                    set2(e, to[k][0], to[k][1]);
                    break;
                }
}

// web: rectAtCorner. P gets the corners in loop order, P[0] = pt.
bool rect_at(const std::vector<Line> &lines, const double pt[2], double P[4][2]) {
    auto incident = [&](const double q[2]) {
        std::vector<const Line *> out;
        for (const Line &l : lines)
            if (same(l.a, q) || same(l.b, q)) out.push_back(&l);
        return out;
    };
    auto other = [](const Line *l, const double q[2]) { return same(l->a, q) ? l->b : l->a; };
    set2(P[0], pt[0], pt[1]);
    int np = 1;
    double prev[2], cur[2] = {pt[0], pt[1]};
    bool has_prev = false;
    for (int k = 0; k < 4; k++) {
        const auto es = incident(cur);
        if (es.size() != 2) return false;
        const Line *e = es[0];
        for (const Line *c : es)
            if (!has_prev || !same(other(c, cur), prev)) {
                e = c;
                break;
            }
        const double *nx = other(e, cur);
        set2(prev, cur[0], cur[1]);
        has_prev = true;
        set2(cur, nx[0], nx[1]);
        if (k < 3) {
            for (int j = 0; j < np; j++)
                if (same(P[j], cur)) return false;
            set2(P[np++], cur[0], cur[1]);
        }
    }
    if (!same(cur, pt) || np != 4) return false;
    for (int i = 0; i < 4; i++) {
        const double *a = P[(i + 3) % 4], *b = P[i], *c = P[(i + 1) % 4];
        const double ux = a[0] - b[0], uy = a[1] - b[1], vx = c[0] - b[0], vy = c[1] - b[1];
        const double lu = std::hypot(ux, uy), lv = std::hypot(vx, vy);
        if (lu < kSame || lv < kSame || std::fabs(ux * vx + uy * vy) > 1e-6 * lu * lv) return false;
    }
    return true;
}

int corner_index(const double P[4][2], const double q[2]) {
    for (int i = 0; i < 4; i++)
        if (same(P[i], q)) return i;
    return -1;
}

double dist_to_loop(double x, double y, const std::vector<double> &loop) {
    const size_t n = loop.size() / 2;
    double best = INFINITY;
    for (size_t i = 0; i < n; i++) {
        const size_t j = (i + 1) % n;
        const ss::sk::P2 q = ss::sk::closest_on_seg({x, y}, {loop[2 * i], loop[2 * i + 1]}, {loop[2 * j], loop[2 * j + 1]});
        best = std::min(best, std::hypot(q.x - x, q.y - y));
    }
    return best;
}

bool line_on(const Line &l, const std::vector<double> &loop) {
    return dist_to_loop(l.a[0], l.a[1], loop) < kOnLoop && dist_to_loop(l.b[0], l.b[1], loop) < kOnLoop &&
           dist_to_loop((l.a[0] + l.b[0]) / 2, (l.a[1] + l.b[1]) / 2, loop) < kOnLoop;
}

bool circle_on(const Circle &c, const std::vector<double> &loop) {
    for (int k = 0; k < kRimSamples; k++) {
        const double t = 2 * kPi * (k + 0.5) / kRimSamples;
        if (dist_to_loop(c.c[0] + c.r * std::cos(t), c.c[1] + c.r * std::sin(t), loop) > kOnPolygon) return false;
    }
    return true;
}

std::vector<double> region_loop(const ss_regions *r, int i, int k) {
    std::vector<double> v(2 * static_cast<size_t>(std::max(0, ss_region_loop(r, i, k, nullptr, 0))));
    ss_region_loop(r, i, k, v.data(), static_cast<int>(v.size() / 2));
    return v;
}

} // namespace

struct ss_sketch_drag {
    ss_sketch *s = nullptr;
    int kind = 0;
    std::vector<Line> lines0;      // the sketch when the drag started
    std::vector<Circle> circles0;
    ss_sketch others;              // the same without what moves: what a dragged point or centre snaps to
    double p0[2] = {}, a0[2] = {}, b0[2] = {};
    double P[4][2] = {};           // a corner's or a side's rectangle (corner: P[0] is the dragged corner)
    int circle = 0;
    double c0[2] = {}, r0 = 0;

    void restore() {
        s->lines = lines0;
        s->circles = circles0;
        ++s->version;
    }
};

namespace {

ss_sketch_drag *begin(ss_sketch *s, int kind) {
    auto *d = new ss_sketch_drag();
    d->s = s;
    d->kind = kind;
    d->lines0 = s->lines;
    d->circles0 = s->circles;
    d->others = *s;
    return d;
}

void drop_lines_at(ss_sketch &s, const double p[2]) {
    s.lines.erase(std::remove_if(s.lines.begin(), s.lines.end(),
                                 [&](const Line &l) { return same(l.a, p) || same(l.b, p); }),
                  s.lines.end());
}

} // namespace

extern "C" {

int ss_sketch_rect_at(const ss_sketch *s, double x, double y, double out[8]) {
    if (!s) return 0;
    const double p[2] = {x, y};
    double P[4][2];
    if (!rect_at(s->lines, p, P)) return 0;
    if (out)
        for (int i = 0; i < 4; i++) out[2 * i] = P[i][0], out[2 * i + 1] = P[i][1];
    return 1;
}

int ss_sketch_set_length(ss_sketch *s, int id, double length) {
    const Line *l = s ? s->find(id) : nullptr;
    if (!l || !(length > 0) || !std::isfinite(length)) return 0;
    const double a[2] = {l->a[0], l->a[1]}, b[2] = {l->b[0], l->b[1]};
    const double len = std::hypot(b[0] - a[0], b[1] - a[1]);
    if (!(len > 0)) return 0;
    const double u[2] = {(b[0] - a[0]) / len, (b[1] - a[1]) / len}, dl = length - len;
    double P[4][2];
    const int bi = rect_at(s->lines, a, P) ? corner_index(P, b) : -1;
    if (bi >= 0) {
        // the corner next to b that is not a: it moves with b, so the far side slides and the rectangle stays one
        const double *nb = same(P[(bi + 1) % 4], a) ? P[(bi + 3) % 4] : P[(bi + 1) % 4];
        const double from[2][2] = {{b[0], b[1]}, {nb[0], nb[1]}};
        const double to[2][2] = {{b[0] + u[0] * dl, b[1] + u[1] * dl}, {nb[0] + u[0] * dl, nb[1] + u[1] * dl}};
        move_points(s->lines, from, to, 2);
    } else {
        const double from[1][2] = {{b[0], b[1]}};
        const double to[1][2] = {{a[0] + u[0] * length, a[1] + u[1] * length}};
        move_points(s->lines, from, to, 1);
    }
    ++s->version;
    return 1;
}

namespace {
// How many lines other than `id` have an end at p.
int joined(const std::vector<Line> &lines, int id, const double p[2]) {
    int n = 0;
    for (const Line &l : lines)
        if (l.id != id && (same(l.a, p) || same(l.b, p))) ++n;
    return n;
}

// Turns a line about `pivot` so that its other end `end` lies along the unit direction d at the same distance; every
// line end at `end` follows. A rectangle side is refused (the rectangle stays one).
int turn_line(ss_sketch *s, const double pivot[2], const double end[2], const double d[2]) {
    const double len = std::hypot(end[0] - pivot[0], end[1] - pivot[1]);
    const double to[1][2] = {{pivot[0] + d[0] * len, pivot[1] + d[1] * len}};
    if (same(to[0], end)) return SS_LEVEL_ALREADY;
    double P[4][2];
    if (rect_at(s->lines, pivot, P) && corner_index(P, end) >= 0) return SS_LEVEL_RECT;
    const double from[1][2] = {{end[0], end[1]}};
    move_points(s->lines, from, to, 1);
    ++s->version;
    return SS_LEVEL_DONE;
}
} // namespace

int ss_sketch_level(ss_sketch *s, int id, int vertical) {
    const Line *l = s ? s->find(id) : nullptr;
    if (!l) return SS_LEVEL_NONE;
    const int k = vertical ? 1 : 0;  // the axis it goes along
    if (std::fabs(l->b[1 - k] - l->a[1 - k]) < kSame) return SS_LEVEL_ALREADY;
    // turn about the end joined to other lines, so they stay as they are (both or neither joined: about a)
    const bool swap = joined(s->lines, id, l->b) > 0 && joined(s->lines, id, l->a) == 0;
    const double pivot[2] = {swap ? l->b[0] : l->a[0], swap ? l->b[1] : l->a[1]};
    const double end[2] = {swap ? l->a[0] : l->b[0], swap ? l->a[1] : l->b[1]};
    double d[2] = {0, 0};
    d[k] = end[k] - pivot[k] < 0 ? -1 : 1;  // keep the side the end was on (web: sign(b - a), + if 0)
    return turn_line(s, pivot, end, d);
}

int ss_sketch_set_angle(ss_sketch *s, int id, double degrees) {
    const Line *l = s ? s->find(id) : nullptr;
    if (!l || !std::isfinite(degrees)) return SS_LEVEL_NONE;
    const double a[2] = {l->a[0], l->a[1]}, b[2] = {l->b[0], l->b[1]};
    const double t = degrees * kPi / 180, d[2] = {std::cos(t), std::sin(t)};
    return turn_line(s, a, b, d);
}

int ss_sketch_delete_point(ss_sketch *s, double x, double y) {
    if (!s) return 0;
    const double p[2] = {x, y};
    const size_t n0 = s->lines.size();
    drop_lines_at(*s, p);
    const int n = static_cast<int>(n0 - s->lines.size());
    if (n) ++s->version;
    return n;
}

int ss_sketch_delete_loop(ss_sketch *s, const ss_regions *r, int i, int k) {
    if (!s || !r || i < 0 || i >= ss_regions_count(r) || k < 0 || k >= ss_region_loop_count(r, i)) return 0;
    const std::vector<double> mine = region_loop(r, i, k);
    std::vector<std::vector<double>> outers;  // every other region's outline
    for (int j = 0; j < ss_regions_count(r); j++)
        if (j != i) outers.push_back(region_loop(r, j, 0));
    const auto shared = [&](auto on) { return std::any_of(outers.begin(), outers.end(), on); };
    const size_t n0 = s->lines.size() + s->circles.size();
    s->lines.erase(std::remove_if(s->lines.begin(), s->lines.end(), [&](const Line &l) {
        return line_on(l, mine) && !shared([&](const std::vector<double> &o) { return line_on(l, o); });
    }), s->lines.end());
    s->circles.erase(std::remove_if(s->circles.begin(), s->circles.end(), [&](const Circle &c) {
        return circle_on(c, mine) && !shared([&](const std::vector<double> &o) { return circle_on(c, o); });
    }), s->circles.end());
    const int n = static_cast<int>(n0 - s->lines.size() - s->circles.size());
    if (n) ++s->version;
    return n;
}

ss_sketch_drag *ss_sketch_drag_point(ss_sketch *s, double x, double y) {
    if (!s) return nullptr;
    const double p[2] = {x, y};
    if (std::none_of(s->lines.begin(), s->lines.end(), [&](const Line &l) { return same(l.a, p) || same(l.b, p); }))
        return nullptr;
    double P[4][2];
    const bool rect = rect_at(s->lines, p, P);
    ss_sketch_drag *d = begin(s, rect ? SS_DRAG_CORNER : SS_DRAG_POINT);
    if (rect) std::copy(&P[0][0], &P[0][0] + 8, &d->P[0][0]);
    set2(d->p0, x, y);
    set2(d->a0, x, y);
    drop_lines_at(d->others, p);  // (web: the lines at the dragged point are left out of its snapping)
    return d;
}

ss_sketch_drag *ss_sketch_drag_line(ss_sketch *s, int id, double px, double py) {
    const Line *l = s ? s->find(id) : nullptr;
    if (!l || !std::isfinite(px) || !std::isfinite(py)) return nullptr;
    double P[4][2];
    const bool side = rect_at(s->lines, l->a, P) && corner_index(P, l->b) >= 0;
    ss_sketch_drag *d = begin(s, side ? SS_DRAG_SIDE : SS_DRAG_LINE);
    if (side) std::copy(&P[0][0], &P[0][0] + 8, &d->P[0][0]);
    set2(d->p0, px, py);
    set2(d->a0, l->a[0], l->a[1]);
    set2(d->b0, l->b[0], l->b[1]);
    return d;
}

ss_sketch_drag *ss_sketch_drag_circle(ss_sketch *s, int id, int radius) {
    const Circle *c = s ? s->find_circle(id) : nullptr;
    if (!c) return nullptr;
    ss_sketch_drag *d = begin(s, radius ? SS_DRAG_RADIUS : SS_DRAG_CENTRE);
    d->circle = id;
    set2(d->c0, c->c[0], c->c[1]);
    d->r0 = c->r;
    auto &oc = d->others.circles;
    oc.erase(std::remove_if(oc.begin(), oc.end(), [id](const Circle &q) { return q.id == id; }), oc.end());
    return d;
}

int ss_sketch_drag_kind(const ss_sketch_drag *d) { return d ? d->kind : 0; }

int ss_sketch_drag_to(ss_sketch_drag *d, double x, double y, double tol, double grid, double out[4]) {
    if (!d || !std::isfinite(x) || !std::isfinite(y)) return SS_SNAP_NONE;
    int kind = SS_SNAP_NONE;
    double q[2] = {x, y};
    switch (d->kind) {
    case SS_DRAG_POINT: {
        kind = ss_sketch_snap(&d->others, x, y, tol, grid, nullptr, nullptr, q);
        d->restore();
        const double from[1][2] = {{d->a0[0], d->a0[1]}};
        const double to[1][2] = {{q[0], q[1]}};
        move_points(d->s->lines, from, to, 1);
        set2(out, q[0], q[1]);
        break;
    }
    case SS_DRAG_CORNER: {  // web: rectCornerTo
        kind = ss_sketch_snap(&d->others, x, y, tol, grid, nullptr, nullptr, q);
        const double *A = d->P[2], *B0 = d->P[1], *D0 = d->P[3];
        const double lb = std::hypot(B0[0] - A[0], B0[1] - A[1]), ld = std::hypot(D0[0] - A[0], D0[1] - A[1]);
        const double e1[2] = {(B0[0] - A[0]) / lb, (B0[1] - A[1]) / lb}, e2[2] = {(D0[0] - A[0]) / ld, (D0[1] - A[1]) / ld};
        const double min_w = 1e-3 * std::max({1.0, lb, ld});
        // a side never shrinks to nothing: dragging across flips it over
        const auto keep = [&](double t, double t0) { return std::fabs(t) >= min_w ? t : (t0 >= 0 ? min_w : -min_w); };
        const double w = keep(snap_dist((q[0] - A[0]) * e1[0] + (q[1] - A[1]) * e1[1]), lb);
        const double h = keep(snap_dist((q[0] - A[0]) * e2[0] + (q[1] - A[1]) * e2[1]), ld);
        d->restore();
        const double from[3][2] = {{d->P[0][0], d->P[0][1]}, {B0[0], B0[1]}, {D0[0], D0[1]}};
        const double to[3][2] = {{A[0] + e1[0] * w + e2[0] * h, A[1] + e1[1] * w + e2[1] * h},
                                 {A[0] + e1[0] * w, A[1] + e1[1] * w}, {A[0] + e2[0] * h, A[1] + e2[1] * h}};
        move_points(d->s->lines, from, to, 3);
        set2(out, to[0][0], to[0][1]);
        break;
    }
    case SS_DRAG_LINE:
    case SS_DRAG_SIDE: {  // web: moveLineDrag
        double dx = x - d->p0[0], dy = y - d->p0[1];
        if (d->kind == SS_DRAG_SIDE) {  // slides along its own normal only; the sides next to it stretch
            const double ex = d->b0[0] - d->a0[0], ey = d->b0[1] - d->a0[1], len = std::hypot(ex, ey);
            const double n[2] = {-ey / len, ex / len};
            const double *opp = d->P[0];
            for (const auto &c : d->P)
                if (!same(c, d->a0) && !same(c, d->b0)) {
                    opp = c;
                    break;
                }
            const double w = (opp[0] - d->a0[0]) * n[0] + (opp[1] - d->a0[1]) * n[1];
            const double min_w = 1e-3 * std::max(1.0, len);  // it may not pass the opposite side
            double t = snap_dist(dx * n[0] + dy * n[1]);
            t = w > 0 ? std::min(t, w - min_w) : std::max(t, w + min_w);
            dx = n[0] * t, dy = n[1] * t;
        } else
            dx = snap_dist(dx), dy = snap_dist(dy);
        d->restore();
        const double from[2][2] = {{d->a0[0], d->a0[1]}, {d->b0[0], d->b0[1]}};
        const double to[2][2] = {{d->a0[0] + dx, d->a0[1] + dy}, {d->b0[0] + dx, d->b0[1] + dy}};
        move_points(d->s->lines, from, to, 2);
        set2(out, to[0][0], to[0][1]);
        set2(out + 2, to[1][0], to[1][1]);
        break;
    }
    case SS_DRAG_CENTRE: {  // web: moveCircleDrag 'ccentre' (centreSnap)
        kind = ss_sketch_snap(&d->others, x, y, tol, grid, nullptr, nullptr, q);
        d->restore();
        Circle *c = d->s->find_circle(d->circle);
        if (c) set2(c->c, q[0], q[1]);
        set2(out, q[0], q[1]);
        break;
    }
    case SS_DRAG_RADIUS: {  // web: moveCircleDrag 'cradius'
        double r = std::hypot(x - d->c0[0], y - d->c0[1]);
        if (grid > 0) r = std::max(0.1, std::round(r * 10) / 10);
        r = std::max(1e-3, r);
        d->restore();
        Circle *c = d->s->find_circle(d->circle);
        if (c) c->r = r;
        set2(out, r, 0);
        break;
    }
    }
    return kind;
}

void ss_sketch_drag_cancel(ss_sketch_drag *d) {
    if (d) d->restore();
}

void ss_sketch_drag_free(ss_sketch_drag *d) {
    if (!d) return;
    auto &L = d->s->lines;
    const size_t n0 = L.size();
    L.erase(std::remove_if(L.begin(), L.end(), [](const Line &l) { return same(l.a, l.b); }), L.end());
    if (L.size() != n0) ++d->s->version;
    delete d;
}

} // extern "C"
