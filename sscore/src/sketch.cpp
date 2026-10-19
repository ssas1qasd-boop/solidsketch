// Sketch lines, snapping and typed lengths (milestone 5, step 5.2). The behaviour follows the web build
// (reference/solidsketch_v25.html): snapPointWith, gridStep, gRound, setLastLineLength.
#include "sscore.h"

#include <algorithm>
#include <cctype>
#include <cmath>
#include <cstdlib>
#include <string>
#include <vector>

struct ss_sketch {
    struct Line {
        int id, shape;
        double a[2], b[2];
    };
    std::vector<Line> lines;
    int next_id = 1;
    int next_shape = 1;

    Line *find(int id) {
        for (Line &l : lines)
            if (l.id == id) return &l;
        return nullptr;
    }
};

namespace {

constexpr double kStraight = 0.06;  // a stroke this close to horizontal or vertical becomes exactly so (web: 0.06)
constexpr double kGridPx = 12;      // the snap grid is at least this many screen units (web: gridStep)
constexpr double kGridMax = 0.5;    // mm (web: gridStep)

bool finite2(double x, double y) { return std::isfinite(x) && std::isfinite(y); }

} // namespace

extern "C" {

ss_sketch *ss_sketch_new(void) { return new ss_sketch(); }
void ss_sketch_free(ss_sketch *s) { delete s; }
void ss_sketch_clear(ss_sketch *s) {
    if (s) s->lines.clear();
}
int ss_sketch_new_shape(ss_sketch *s) { return s ? s->next_shape++ : 0; }

int ss_sketch_add_line(ss_sketch *s, double ax, double ay, double bx, double by, int shape) {
    if (!s || !finite2(ax, ay) || !finite2(bx, by) || (ax == bx && ay == by)) return 0;
    s->lines.push_back({s->next_id, std::max(0, shape), {ax, ay}, {bx, by}});
    return s->next_id++;
}

int ss_sketch_set_line(ss_sketch *s, int id, double ax, double ay, double bx, double by) {
    ss_sketch::Line *l = s ? s->find(id) : nullptr;
    if (!l || !finite2(ax, ay) || !finite2(bx, by) || (ax == bx && ay == by)) return 0;
    l->a[0] = ax, l->a[1] = ay, l->b[0] = bx, l->b[1] = by;
    return 1;
}

int ss_sketch_remove_line(ss_sketch *s, int id) {
    if (!s) return 0;
    const auto it = std::find_if(s->lines.begin(), s->lines.end(), [id](const ss_sketch::Line &l) { return l.id == id; });
    if (it == s->lines.end()) return 0;
    s->lines.erase(it);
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
    // 1. notable points: the origin and the line endpoints, the nearest within tol
    int kind = SS_SNAP_NONE;
    double best = 0, bx = x, by = y;
    const auto consider = [&](double px, double py, int k) {
        const double d = std::hypot(px - x, py - y);
        if (d < tol && (kind == SS_SNAP_NONE || d < best)) best = d, bx = px, by = py, kind = k;
    };
    consider(0, 0, SS_SNAP_ORIGIN);
    if (s)
        for (const ss_sketch::Line &l : s->lines) {
            consider(l.a[0], l.a[1], SS_SNAP_ENDPOINT);
            consider(l.b[0], l.b[1], SS_SNAP_ENDPOINT);
        }
    // 2. the chain's start point (it is not a line endpoint yet while the first line is being placed)
    if (start && std::hypot(start[0] - x, start[1] - y) < tol && kind != SS_SNAP_ENDPOINT)
        bx = start[0], by = start[1], kind = SS_SNAP_START;
    if (kind != SS_SNAP_NONE) {
        out[0] = bx, out[1] = by;
        return kind;
    }
    // 3. nearly horizontal or vertical from where the stroke continues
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
    // 4. the grid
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

} // extern "C"
