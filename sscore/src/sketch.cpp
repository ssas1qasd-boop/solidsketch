// Sketch lines and circles, snapping and typed sizes (milestone 5, steps 5.2 and 5.3). The behaviour follows the web
// build (reference/solidsketch_v25.html): snapPointWith, notablePoints, segIntersect, closestOnSeg, gridStep, gRound,
// setLastLineLength, setCircleRadius. Difference (owner, 2026-10-19): circles stay exact; the web build snaps to the
// corners of a 96-sided polygon and has no centre snap for sketch circles.
#include "sscore.h"
#include "sketch.hpp"

#include <algorithm>
#include <cctype>
#include <cmath>
#include <cstdlib>
#include <cstring>
#include <string>
#include <vector>

namespace {

using namespace ss::sk;

constexpr double kStraight = 0.06;  // a stroke this close to horizontal or vertical becomes exactly so (web: 0.06)
constexpr double kGridPx = 12;      // the snap grid is at least this many screen units (web: gridStep)
constexpr double kGridMax = 0.5;    // mm (web: gridStep)

bool finite2(double x, double y) { return std::isfinite(x) && std::isfinite(y); }

} // namespace

extern "C" {

ss_sketch *ss_sketch_new(void) { return new ss_sketch(); }
void ss_sketch_free(ss_sketch *s) { delete s; }
void ss_sketch_clear(ss_sketch *s) {
    if (!s) return;
    s->lines.clear();
    ++s->version;
    s->circles.clear();
}
int ss_sketch_new_shape(ss_sketch *s) { return s ? s->next_shape++ : 0; }
ss_sketch *ss_sketch_clone(const ss_sketch *s) { return s ? new ss_sketch(*s) : nullptr; }
void ss_sketch_assign(ss_sketch *dst, const ss_sketch *src) {
    if (!dst || !src || dst == src) return;
    const unsigned v = std::max(dst->version, src->version) + 1;  // anything cached for either is out of date
    *dst = *src;
    dst->version = v;
}
int ss_sketch_same(const ss_sketch *a, const ss_sketch *b) {
    if (!a || !b) return a == b;
    const auto line = [](const ss_sketch::Line &x, const ss_sketch::Line &y) {
        return x.id == y.id && x.shape == y.shape && x.a[0] == y.a[0] && x.a[1] == y.a[1] && x.b[0] == y.b[0] && x.b[1] == y.b[1];
    };
    const auto circle = [](const ss_sketch::Circle &x, const ss_sketch::Circle &y) {
        return x.id == y.id && x.shape == y.shape && x.c[0] == y.c[0] && x.c[1] == y.c[1] && x.r == y.r;
    };
    return std::equal(a->lines.begin(), a->lines.end(), b->lines.begin(), b->lines.end(), line) &&
           std::equal(a->circles.begin(), a->circles.end(), b->circles.begin(), b->circles.end(), circle) &&
           std::equal(a->refs.begin(), a->refs.end(), b->refs.begin(), b->refs.end(), line) &&
           a->has_origin == b->has_origin && (!a->has_origin || (a->origin[0] == b->origin[0] && a->origin[1] == b->origin[1]));
}
unsigned ss_sketch_version(const ss_sketch *s) { return s ? s->version : 0; }

void ss_sketch_set_face(ss_sketch *s, const double *loops, int size) {
    if (!s) return;
    s->refs.clear();
    s->has_centre = false;
    ++s->version;
    if (!loops || size < 1) return;
    const int count = static_cast<int>(loops[0]);
    double best = 0;  // the outline is the loop with the largest area; its area centroid is the face centre (web)
    for (int k = 0, at = 1; k < count && at < size; ++k) {
        const int n = static_cast<int>(loops[at]);
        const double *q = loops + at + 1;
        at += 1 + 2 * n;
        if (n < 3 || at > size) break;
        double a = 0, cx = 0, cy = 0;
        for (int i = 0; i < n; ++i) {
            const int j = (i + 1) % n;
            s->refs.push_back({0, 0, {q[2 * i], q[2 * i + 1]}, {q[2 * j], q[2 * j + 1]}});
            const double c = q[2 * i] * q[2 * j + 1] - q[2 * j] * q[2 * i + 1];
            a += c;
            cx += (q[2 * i] + q[2 * j]) * c;
            cy += (q[2 * i + 1] + q[2 * j + 1]) * c;
        }
        if (std::fabs(a) > 1e-12 && std::fabs(a) > best) {
            best = std::fabs(a);
            s->has_centre = true;
            s->centre[0] = cx / (3 * a);
            s->centre[1] = cy / (3 * a);
        }
    }
}

void ss_sketch_set_origin(ss_sketch *s, const double *uv) {
    if (!s) return;
    s->has_origin = uv != nullptr;
    s->origin[0] = uv ? uv[0] : 0;
    s->origin[1] = uv ? uv[1] : 0;
}

int ss_sketch_add_line(ss_sketch *s, double ax, double ay, double bx, double by, int shape) {
    if (!s || !finite2(ax, ay) || !finite2(bx, by) || (ax == bx && ay == by)) return 0;
    s->lines.push_back({s->next_id, std::max(0, shape), {ax, ay}, {bx, by}});
    ++s->version;
    return s->next_id++;
}

int ss_sketch_set_line(ss_sketch *s, int id, double ax, double ay, double bx, double by) {
    ss_sketch::Line *l = s ? s->find(id) : nullptr;
    if (!l || !finite2(ax, ay) || !finite2(bx, by) || (ax == bx && ay == by)) return 0;
    l->a[0] = ax, l->a[1] = ay, l->b[0] = bx, l->b[1] = by;
    ++s->version;
    return 1;
}

int ss_sketch_remove_line(ss_sketch *s, int id) {
    if (!s) return 0;
    const auto it = std::find_if(s->lines.begin(), s->lines.end(), [id](const ss_sketch::Line &l) { return l.id == id; });
    if (it == s->lines.end()) return 0;
    s->lines.erase(it);
    ++s->version;
    return 1;
}

int ss_sketch_line(const ss_sketch *s, int id, double out[4]) {
    if (!s) return 0;
    for (const ss_sketch::Line &l : s->lines)
        if (l.id == id) {
            out[0] = l.a[0], out[1] = l.a[1], out[2] = l.b[0], out[3] = l.b[1];
            return l.shape + 1;
        }
    return 0;
}

int ss_sketch_line_count(const ss_sketch *s) { return s ? static_cast<int>(s->lines.size()) : 0; }

int ss_sketch_lines(const ss_sketch *s, double *out, int max_lines) {
    if (!s || !out) return 0;
    int n = 0;
    for (const ss_sketch::Line &l : s->lines) {
        if (n >= max_lines) break;
        double *o = out + 6 * n++;
        o[0] = l.id, o[1] = l.shape, o[2] = l.a[0], o[3] = l.a[1], o[4] = l.b[0], o[5] = l.b[1];
    }
    return n;
}

int ss_sketch_add_rect(ss_sketch *s, double ax, double ay, double bx, double by, int ids[4]) {
    if (!s || !finite2(ax, ay) || !finite2(bx, by) || ax == bx || ay == by) return 0;
    const int shape = ss_sketch_new_shape(s);
    const double p[5][2] = {{ax, ay}, {bx, ay}, {bx, by}, {ax, by}, {ax, ay}};
    for (int k = 0; k < 4; ++k) {
        const int id = ss_sketch_add_line(s, p[k][0], p[k][1], p[k + 1][0], p[k + 1][1], shape);
        if (ids) ids[k] = id;
    }
    return shape;
}

int ss_sketch_add_circle(ss_sketch *s, double cx, double cy, double r, int shape) {
    if (!s || !finite2(cx, cy) || !(r > 0) || !std::isfinite(r)) return 0;
    s->circles.push_back({s->next_id, std::max(0, shape), {cx, cy}, r});
    ++s->version;
    return s->next_id++;
}

int ss_sketch_set_circle(ss_sketch *s, int id, double cx, double cy, double r) {
    ss_sketch::Circle *c = s ? s->find_circle(id) : nullptr;
    if (!c || !finite2(cx, cy) || !(r > 0) || !std::isfinite(r)) return 0;
    c->c[0] = cx, c->c[1] = cy, c->r = r;
    ++s->version;
    return 1;
}

int ss_sketch_remove_circle(ss_sketch *s, int id) {
    if (!s) return 0;
    const auto it = std::find_if(s->circles.begin(), s->circles.end(),
                                 [id](const ss_sketch::Circle &c) { return c.id == id; });
    if (it == s->circles.end()) return 0;
    s->circles.erase(it);
    ++s->version;
    return 1;
}

int ss_sketch_circle(const ss_sketch *s, int id, double out[3]) {
    if (!s) return 0;
    for (const ss_sketch::Circle &c : s->circles)
        if (c.id == id) {
            out[0] = c.c[0], out[1] = c.c[1], out[2] = c.r;
            return c.shape + 1;
        }
    return 0;
}

int ss_sketch_circle_count(const ss_sketch *s) { return s ? static_cast<int>(s->circles.size()) : 0; }

int ss_sketch_circles(const ss_sketch *s, double *out, int max_circles) {
    if (!s || !out) return 0;
    int n = 0;
    for (const ss_sketch::Circle &c : s->circles) {
        if (n >= max_circles) break;
        double *o = out + 5 * n++;
        o[0] = c.id, o[1] = c.shape, o[2] = c.c[0], o[3] = c.c[1], o[4] = c.r;
    }
    return n;
}

double ss_snap_grid_step(double world_per_px) {
    const double x = kGridPx * world_per_px;
    if (!(x > 0) || !(x < kGridMax)) return kGridMax;
    const double e = std::pow(10.0, std::floor(std::log10(x)));
    for (const double k : {1.0, 2.0, 5.0, 10.0})
        if (k * e >= x) return std::min(kGridMax, k * e);
    return kGridMax;
}

double ss_snap_grid_round(double v, double step) {
    if (!(step > 0)) return v;
    const double r = std::round(v / step) * step;
    return std::round(r * 1e6) / 1e6;  // web: +(...).toFixed(6)
}

int ss_sketch_snap(const ss_sketch *s, double x, double y, double tol, double grid, const double *anchor,
                   const double *start, double out[2]) {
    const P2 p = {x, y};
    // only lines and circle rims passing within tol of p can give an endpoint, midpoint, quadrant, intersection or
    // edge within tol, so the pairs below stay few however big the sketch is
    std::vector<const ss_sketch::Line *> lines;
    std::vector<const ss_sketch::Circle *> rims;
    if (s) {
        for (const auto *list : {&s->lines, &s->refs})
            for (const ss_sketch::Line &l : *list) {
                const P2 q = closest_on_seg(p, {l.a[0], l.a[1]}, {l.b[0], l.b[1]});
                if (std::hypot(q.x - x, q.y - y) < tol) lines.push_back(&l);
            }
        for (const ss_sketch::Circle &c : s->circles)
            if (std::fabs(std::hypot(x - c.c[0], y - c.c[1]) - c.r) < tol) rims.push_back(&c);
    }

    // 1. notable points, the nearest within tol (on a tie the earlier kind wins, as in the web build's list)
    int kind = SS_SNAP_NONE;
    double best = 0, bx = x, by = y;
    const auto consider = [&](double px, double py, int k) {
        const double d = std::hypot(px - x, py - y);
        if (d < tol && (kind == SS_SNAP_NONE || d < best)) best = d, bx = px, by = py, kind = k;
    };
    if (!s) consider(0, 0, SS_SNAP_ORIGIN);
    else if (s->has_origin) consider(s->origin[0], s->origin[1], SS_SNAP_ORIGIN);
    if (s && s->has_centre) consider(s->centre[0], s->centre[1], SS_SNAP_FACE_CENTRE);
    for (const ss_sketch::Line *l : lines) {
        consider(l->a[0], l->a[1], SS_SNAP_ENDPOINT);
        consider(l->b[0], l->b[1], SS_SNAP_ENDPOINT);
    }
    for (const ss_sketch::Line *l : lines) consider((l->a[0] + l->b[0]) / 2, (l->a[1] + l->b[1]) / 2, SS_SNAP_MIDPOINT);
    if (s)
        for (const ss_sketch::Circle &c : s->circles) consider(c.c[0], c.c[1], SS_SNAP_CENTRE);
    for (const ss_sketch::Circle *c : rims) {
        consider(c->c[0] + c->r, c->c[1], SS_SNAP_QUADRANT);
        consider(c->c[0], c->c[1] + c->r, SS_SNAP_QUADRANT);
        consider(c->c[0] - c->r, c->c[1], SS_SNAP_QUADRANT);
        consider(c->c[0], c->c[1] - c->r, SS_SNAP_QUADRANT);
    }
    P2 q[2];
    double t, u;
    for (size_t i = 0; i < lines.size(); ++i)
        for (size_t j = i + 1; j < lines.size(); ++j) {
            const ss_sketch::Line &m = *lines[i], &n = *lines[j];
            // web: notablePoints keeps only crossings inside both lines, not lines meeting at an end
            if (seg_intersect({m.a[0], m.a[1]}, {m.b[0], m.b[1]}, {n.a[0], n.a[1]}, {n.b[0], n.b[1]}, t, u, q[0]) &&
                t > 1e-6 && t < 1 - 1e-6 && u > 1e-6 && u < 1 - 1e-6)
                consider(q[0].x, q[0].y, SS_SNAP_INTERSECTION);
        }
    for (const ss_sketch::Line *l : lines)
        for (const ss_sketch::Circle *c : rims) {
            const int k = seg_circle({l->a[0], l->a[1]}, {l->b[0], l->b[1]}, {c->c[0], c->c[1]}, c->r, q);
            for (int i = 0; i < k; ++i) consider(q[i].x, q[i].y, SS_SNAP_INTERSECTION);
        }
    for (size_t i = 0; i < rims.size(); ++i)
        for (size_t j = i + 1; j < rims.size(); ++j) {
            const int k = circle_circle({rims[i]->c[0], rims[i]->c[1]}, rims[i]->r, {rims[j]->c[0], rims[j]->c[1]},
                                        rims[j]->r, q);
            for (int m = 0; m < k; ++m) consider(q[m].x, q[m].y, SS_SNAP_INTERSECTION);
        }

    // 2. the chain's start point (it is not a line endpoint yet while the first line is being placed)
    if (start && std::hypot(start[0] - x, start[1] - y) < tol && kind != SS_SNAP_ENDPOINT)
        bx = start[0], by = start[1], kind = SS_SNAP_START;
    if (kind != SS_SNAP_NONE) {
        out[0] = bx, out[1] = by;
        return kind;
    }

    // 3. the nearest edge: where the stroke from the anchor meets it (within 2 tol), else the nearest point on it
    const ss_sketch::Line *el = nullptr;
    const ss_sketch::Circle *ec = nullptr;
    P2 eq = p;
    double ed = 0;
    for (const ss_sketch::Line *l : lines) {
        const P2 e = closest_on_seg(p, {l->a[0], l->a[1]}, {l->b[0], l->b[1]});
        const double d = std::hypot(e.x - x, e.y - y);
        if (!el || d < ed) el = l, eq = e, ed = d;
    }
    for (const ss_sketch::Circle *c : rims) {
        const P2 e = closest_on_circle(p, {c->c[0], c->c[1]}, c->r);
        const double d = std::hypot(e.x - x, e.y - y);
        if ((!el && !ec) || d < ed) el = nullptr, ec = c, eq = e, ed = d;
    }
    if (el || ec) {
        if (anchor && std::hypot(x - anchor[0], y - anchor[1]) > 1e-9) {
            const P2 a0 = {anchor[0], anchor[1]}, far = {a0.x + (x - a0.x) * 1e4, a0.y + (y - a0.y) * 1e4};
            int k = 0;
            if (el) k = seg_intersect(a0, far, {el->a[0], el->a[1]}, {el->b[0], el->b[1]}, t, u, q[0]) ? 1 : 0;
            else k = seg_circle(a0, far, {ec->c[0], ec->c[1]}, ec->r, q);
            int pick = -1;
            double pd = 0;
            for (int i = 0; i < k; ++i) {
                const double d = std::hypot(q[i].x - x, q[i].y - y);
                if (d < 2 * tol && (pick < 0 || d < pd)) pick = i, pd = d;
            }
            if (pick >= 0) {
                out[0] = q[pick].x, out[1] = q[pick].y;
                return SS_SNAP_EDGE_X;
            }
        }
        out[0] = eq.x, out[1] = eq.y;
        return SS_SNAP_EDGE;
    }

    // 4. nearly horizontal or vertical from where the stroke continues
    if (anchor) {
        const double dx = x - anchor[0], dy = y - anchor[1], len = std::hypot(dx, dy);
        if (len > tol && std::fabs(dy) < len * kStraight) {
            out[0] = grid > 0 ? ss_snap_grid_round(x, grid) : x, out[1] = anchor[1];
            return SS_SNAP_HORIZONTAL;
        }
        if (len > tol && std::fabs(dx) < len * kStraight) {
            out[0] = anchor[0], out[1] = grid > 0 ? ss_snap_grid_round(y, grid) : y;
            return SS_SNAP_VERTICAL;
        }
    }
    // 5. the grid
    if (grid > 0) {
        out[0] = ss_snap_grid_round(x, grid), out[1] = ss_snap_grid_round(y, grid);
        return SS_SNAP_GRID;
    }
    out[0] = x, out[1] = y;
    return SS_SNAP_NONE;
}

int ss_line_with_length(const double a[2], const double b[2], double length, double out[2]) {
    const double dx = b[0] - a[0], dy = b[1] - a[1], l0 = std::hypot(dx, dy);
    if (!(l0 > 0) || !(length > 0) || !std::isfinite(length)) return 0;
    out[0] = a[0] + dx / l0 * length;
    out[1] = a[1] + dy / l0 * length;
    return 1;
}

int ss_parse_length(const char *text, double *out) {
    if (!text) return 0;
    std::string t;
    for (const char *p = text; *p; ++p)
        if (!std::isspace(static_cast<unsigned char>(*p))) t += *p == ',' ? '.' : *p;
    if (t.size() >= 2 && (t.compare(t.size() - 2, 2, "mm") == 0 || t.compare(t.size() - 2, 2, "MM") == 0))
        t.resize(t.size() - 2);
    if (t.empty()) return 0;
    for (const char c : t)  // digits and one decimal point only: no signs, exponents, "inf" or "nan"
        if (!std::isdigit(static_cast<unsigned char>(c)) && c != '.') return 0;
    if (std::count(t.begin(), t.end(), '.') > 1 || t == ".") return 0;
    const double v = std::strtod(t.c_str(), nullptr);
    if (!(v > 0) || !std::isfinite(v)) return 0;
    *out = v;
    return 1;
}

int ss_parse_diameter(const char *text, double *diameter) {
    if (!text) return 0;
    const char *p = text;
    while (*p && std::isspace(static_cast<unsigned char>(*p))) ++p;
    double k = 1;
    if (*p == 'R' || *p == 'r') k = 2, ++p;
    else if (*p == 'D' || *p == 'd') ++p;
    else
        for (const char *sign : {"\xE2\x8C\x80", "\xC3\x98", "\xC3\xB8"})  // U+2300 diameter, U+00D8, U+00F8 O-slash
            if (std::strncmp(p, sign, std::strlen(sign)) == 0) {
                p += std::strlen(sign);
                break;
            }
    double v;
    if (!ss_parse_length(p, &v)) return 0;
    *diameter = v * k;
    return 1;
}

int ss_parse_size_pair(const char *text, double *w, double *h) {
    if (!text) return 0;
    std::string t(text);
    for (const char *times : {"\xC3\x97", "x", "X", "*"}) {  // U+00D7 multiplication sign first (two bytes)
        const size_t k = t.find(times);
        if (k == std::string::npos) continue;
        double a, b;
        if (!ss_parse_length(t.substr(0, k).c_str(), &a) || !ss_parse_length(t.substr(k + std::strlen(times)).c_str(), &b))
            return 0;
        *w = a, *h = b;
        return 2;
    }
    return ss_parse_length(text, w) ? 1 : 0;
}

} // extern "C"
