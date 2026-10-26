// The sketch's data, shared by sketch.cpp (entities, snapping) and regions.cpp (closed regions). Not part of the C API.
#pragma once

#include <algorithm>
#include <cmath>
#include <vector>

struct ss_sketch {
    struct Line {
        int id, shape;
        double a[2], b[2];
    };
    struct Circle {
        int id, shape;
        double c[2], r;
    };
    std::vector<Line> lines;
    std::vector<Circle> circles;
    // sketching on a body face (step 5.7): the face's outline and holes as reference edges (id 0); snapping and
    // regions use them, nothing draws, edits or removes them
    std::vector<Line> refs;
    bool has_centre = false;  // the face centre, a snap point
    double centre[2] = {0, 0};
    bool has_origin = true;   // where the world origin lies on the plane (a snap point), if it does
    double origin[2] = {0, 0};
    int next_id = 1;  // lines and circles share one id space
    int next_shape = 1;
    unsigned version = 0;  // goes up on every change of lines or circles (ss_sketch_version)

    Line *find(int id) {
        for (Line &l : lines)
            if (l.id == id) return &l;
        return nullptr;
    }
    Circle *find_circle(int id) {
        for (Circle &c : circles)
            if (c.id == id) return &c;
        return nullptr;
    }
};

// 2D helpers shared by snapping and regions
namespace ss {
namespace sk {

struct P2 {
    double x, y;
};

// web: segIntersect (a-b against c-d, ends included with 1e-9 slack); t along a-b, u along c-d
inline bool seg_intersect(P2 a, P2 b, P2 c, P2 d, double &t, double &u, P2 &p) {
    const double rx = b.x - a.x, ry = b.y - a.y, sx = d.x - c.x, sy = d.y - c.y;
    const double den = rx * sy - ry * sx;
    if (std::fabs(den) < 1e-12) return false;
    t = ((c.x - a.x) * sy - (c.y - a.y) * sx) / den;
    u = ((c.x - a.x) * ry - (c.y - a.y) * rx) / den;
    if (t < -1e-9 || t > 1 + 1e-9 || u < -1e-9 || u > 1 + 1e-9) return false;
    p = {a.x + rx * t, a.y + ry * t};
    return true;
}

// web: closestOnSeg
inline P2 closest_on_seg(P2 p, P2 a, P2 b) {
    const double dx = b.x - a.x, dy = b.y - a.y, l = dx * dx + dy * dy;
    const double t = l > 0 ? std::max(0.0, std::min(1.0, ((p.x - a.x) * dx + (p.y - a.y) * dy) / l)) : 0;
    return {a.x + dx * t, a.y + dy * t};
}

// the point of a circle's rim nearest to p (some rim point if p is the centre)
inline P2 closest_on_circle(P2 p, P2 c, double r) {
    const double dx = p.x - c.x, dy = p.y - c.y, d = std::hypot(dx, dy);
    if (!(d > 0)) return {c.x + r, c.y};
    return {c.x + dx / d * r, c.y + dy / d * r};
}

// where the segment a-b meets the circle: 0, 1 (touching) or 2 points, ends included with 1e-9 slack
inline int seg_circle(P2 a, P2 b, P2 c, double r, P2 out[2]) {
    const double dx = b.x - a.x, dy = b.y - a.y, fx = a.x - c.x, fy = a.y - c.y;
    const double qa = dx * dx + dy * dy, qb = 2 * (fx * dx + fy * dy), qc = fx * fx + fy * fy - r * r;
    if (!(qa > 0)) return 0;
    double disc = qb * qb - 4 * qa * qc;
    if (disc < 0) {
        if (disc < -1e-12 * qb * qb) return 0;  // misses
        disc = 0;                               // touches, within rounding
    }
    const double sq = std::sqrt(disc);
    int n = 0;
    for (const double t : {(-qb - sq) / (2 * qa), (-qb + sq) / (2 * qa)}) {
        if (t < -1e-9 || t > 1 + 1e-9) continue;
        const P2 q = {a.x + dx * t, a.y + dy * t};
        if (n == 1 && q.x == out[0].x && q.y == out[0].y) continue;  // touching: one point
        out[n++] = q;
    }
    return n;
}

// where two circles meet: 0, 1 (touching) or 2 points
inline int circle_circle(P2 c1, double r1, P2 c2, double r2, P2 out[2]) {
    const double dx = c2.x - c1.x, dy = c2.y - c1.y, d = std::hypot(dx, dy);
    if (!(d > 0) || d > r1 + r2 || d < std::fabs(r1 - r2)) return 0;
    const double a = (r1 * r1 - r2 * r2 + d * d) / (2 * d);
    const double h = std::sqrt(std::max(0.0, r1 * r1 - a * a));
    const P2 m = {c1.x + dx / d * a, c1.y + dy / d * a};
    out[0] = {m.x - dy / d * h, m.y + dx / d * h};
    if (h == 0) return 1;
    out[1] = {m.x + dy / d * h, m.y - dx / d * h};
    return 2;
}

} // namespace sk
} // namespace ss
