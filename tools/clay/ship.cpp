// The ship of the PDF set shaped from simple solids: solves every part's cage and writes the steps the app replays.
// Usage: ship <folder with one <part>.txt per part, nine numbers a triangle> <out folder> [<folder for the finished bodies>]
#include "recipe.hpp"
#include <functional>
#include <set>
using namespace rec;

struct Box { double b[6] = {1e300, 1e300, 1e300, -1e300, -1e300, -1e300}; };
static Box bounds(const std::vector<Tri> &t) { Box q; for (const auto &x : t) for (const auto &p : x) for (int d = 0; d < 3; ++d) { q.b[d] = std::min(q.b[d], p[d]); q.b[3 + d] = std::max(q.b[3 + d], p[d]); } return q; }

/** A ball, stretched to the part's length, width and height, then shaped station by station, then divided and refined. */
static double env(const char *k, double d) { const char *v = std::getenv(k); return v ? std::stod(v) : d; }
static void tight(Plan &p, int i) { if (!i && env("FIRST", 0) == 0) return; p.rounds = int(env("ROUNDS", 25)); p.even = env("EVEN", 0.003); p.push = env("PUSH", 0.02); p.hold = env("HOLD", 0.05); p.gap = env("GAP", p.gap); }
static Cage from_ball(Recipe &r, const std::string &name, const std::string &ar, const std::vector<Tri> &t, int parts, int divides, bool both, std::ofstream &log) {
    const Tree tgt(t);
    Box q = bounds(t);
    if (both) { q.b[4] = std::max(q.b[4], -q.b[1]); q.b[1] = -q.b[4]; }
    r.say(ar + ": كرة بمقاس الجزء", name + ": a ball stretched to its length, width and height");
    r.line("box 40 40 40");
    r.line("clay start last ball " + std::to_string(parts));
    r.line("clay both off");
    r.line("clay all");
    const double start[6] = {0, 200, 0, 40, 240, 40};
    Cage c = ball(start, parts);  // what the app has now; then the same typed sizes and places
    for (int d = 0; d < 3; ++d) {
        double lo = 1e300, hi = -1e300; for (const V3 &p : c.v) { lo = std::min(lo, p[d]); hi = std::max(hi, p[d]); }
        const double k = (q.b[3 + d] - q.b[d]) / 40;
        const double size = std::stod(num((hi - lo) * k)), mid = std::stod(num((q.b[d] + q.b[3 + d]) / 2));
        const std::string a(1, "xyz"[d]);
        r.line("clay size " + a + " " + num(size)); r.line("clay at " + a + " " + num(mid));
        for (V3 &p : c.v) p[d] = (p[d] - (lo + hi) / 2) * size / (hi - lo) + mid;
    }
    if (both) { r.line("clay both y"); for (V3 &p : c.v) if (std::fabs(p[1]) < 1e-9) p[1] = 0; }
    r.line("clay smooth 3");
    log << name << "\n  ball: " << say(c, tgt) << "\n";
    std::vector<int> rim;  // the ball's middle line becomes the part's sharp edge
    for (const auto &f : c.f) for (std::size_t k = 0; k < f.size(); ++k) { const int u = f[k], w = f[(k + 1) % f.size()]; const double m = (q.b[2] + q.b[5]) / 2; if (u < w && std::fabs(c.v[u][2] - m) < 1e-3 && std::fabs(c.v[w][2] - m) < 1e-3) { rim.push_back(u); rim.push_back(w); } }
    std::string l = "clay edges"; for (int i : rim) l += " " + std::to_string(i);
    r.say(ar + ": خط النص بقى حافة حادة", name + ": the middle line made a sharp edge");
    r.line(l); r.line("clay crease 10");
    c = set_crease(c, rim, 10);
    Cage x = c;
    Plan p; p.mirror = both;
    if (const double a = env("NOSE", 0); a > 0) p.size = [=, x0 = q.b[0], L = env("NOSEL", 40)](const V3 &v) { return 1 - a * std::exp(-(v[0] - x0) / L); };  // closer together at the nose, where it bends most
    p.deg = env("DEG", 27); p.least = env("LEAST", 30);
    onto(x, tgt, p);
    r.say(ar + ": نشكل محطة ورا محطة من المقدمة للديل", name + ": shaped station by station, nose to tail");
    put(r, c, x, 10, both);
    log << "  shaped: " << say(c, tgt) << "\n";
    for (int i = 0; i < divides; ++i) {
        r.say(ar + ": نقسم الشبكة ونظبط أدق", name + ": divided, then finer");
        r.line("clay divide");
        c = divide_smooth(c); x = c;
        p.rounds = 12; p.even0 = 1; p.even = 0.005; p.level = 1; p.gap = i ? 1.5 : 3; tight(p, i);
        onto(x, tgt, p);
        put(r, c, x, 16, both);
        log << "  divided: " << say(c, tgt, 2) << "\n";
    }
    r.line("clay smooth " + std::to_string(3 - divides));  // the same fineness, however often it was divided
    r.line("clay apply");
    r.line("name last " + name);
    return c;
}

/** The rings of a part as drawn: one line per ring, x y z after x y z. */
static std::vector<std::vector<V3>> rings(const std::string &file) {
    std::ifstream f(file); std::string l; std::vector<std::vector<V3>> o;
    while (std::getline(f, l)) { std::istringstream s(l); std::vector<V3> q; V3 p; while (s >> p[0] >> p[1] >> p[2]) q.push_back(p); if (!q.empty()) o.push_back(q); }
    return o;
}
static V3 along(const std::vector<V3> &l, double t) {  // at t (0..1) of the line's length
    double all = 0; for (std::size_t i = 1; i < l.size(); ++i) all += norm(l[i] - l[i - 1]);
    double d = t * all;
    for (std::size_t i = 1; i < l.size(); ++i) { const double k = norm(l[i] - l[i - 1]); if (d <= k || i + 1 == l.size()) return l[i - 1] + (l[i] - l[i - 1]) * (k > 0 ? std::min(1.0, d / k) : 0); d -= k; }
    return l.back();
}

using Grid = std::vector<std::vector<V3>>;  // ring by ring, as many points as the cylinder has sides
/** A section made of an arch and a floor: B is where the arch starts (side n - low / 2), A where the floor does. */
static std::vector<V3> section(const std::vector<V3> &arch, const std::vector<V3> &floor, int n, int low) {
    std::vector<V3> o(n);
    const int A = n / 2 + low / 2, B = n - low / 2;
    for (int j = 0; j <= n - low; ++j) o[(B + j) % n] = along(arch, double(j) / (n - low));
    for (int j = 1; j < low; ++j) o[A + j] = along(floor, double(j) / low);
    return o;
}
/** The drawn sections at [k] + 1 places from the first to the last; first and second point = the ends of the floor. */
static Grid arched(const Grid &R, int n, int k, int low) {
    Grid g;
    for (int q = 0; q <= k; ++q) {
        const double w = double(q) / k * double(R.size() - 1); const int i = std::min(int(w), int(R.size()) - 2);
        std::vector<V3> s; for (std::size_t j = 0; j < R[i].size(); ++j) s.push_back(R[i][j] * (1 - (w - i)) + R[i + 1][j] * (w - i));
        std::vector<V3> arch(s.begin() + 1, s.end()); arch.push_back(s[0]);
        g.push_back(section(arch, {s[0], s[1]}, n, low));
    }
    return g;
}
/** A section of the intake: from its low outer corner (first) over the top to the inboard corner, back along the bed. */
/** Where to put [parts] sides between two corners of a section, as places in its list of points: the same for every section, so
 *  that the sides run as the drawing's own Loft pairs them; closer together where the line bends. */
static std::vector<double> places(const Grid &R, int from, int to, int parts, double bend = 6) {
    const int m = int(R[0].size()); std::vector<double> at{0};
    for (int i = from; i < to; ++i) {
        double w = 0;
        for (const auto &q : R) {
            const V3 a = q[(i + 1) % m] - q[i % m]; double t = 0;
            for (int e : {i, i + 1}) if (e > from && e < to) { const V3 u = q[e % m] - q[(e + m - 1) % m], v = q[(e + 1) % m] - q[e % m]; t += 0.5 * std::acos(std::clamp(dot(u, v) / std::max(1e-12, norm(u) * norm(v)), -1.0, 1.0)); }
            w += (norm(a) + bend * t) / double(R.size());
        }
        at.push_back(at.back() + w);
    }
    std::vector<double> o; int i = 0;
    for (int k = 0; k <= parts; ++k) { const double d = at.back() * k / parts; while (i + 2 < int(at.size()) && at[i + 1] < d) ++i; o.push_back(from + i + std::clamp((d - at[i]) / std::max(1e-12, at[i + 1] - at[i]), 0.0, 1.0)); }
    return o;
}
static V3 spot(const std::vector<V3> &q, double at) { const int m = int(q.size()), i = int(at); const double t = at - i; return q[i % m] * (1 - t) + q[(i + 1) % m] * t; }
/** Sections of a drawing whose Loft has long twisted strips: twice the points, and [cuts] - 1 sections between each two, taken on the
 *  drawing's own triangles (each strip folds along one of its two diagonals; [t] tells which). */
static Grid between(const Grid &R, const Tree &t, int cuts) {
    const int m = int(R[0].size()); Grid g;
    const auto mid = [](const V3 &a, const V3 &b) { return (a + b) * 0.5; };
    for (std::size_t k = 0; k < R.size(); ++k) {
        std::vector<V3> q; for (int i = 0; i < m; ++i) { q.push_back(R[k][i]); q.push_back(mid(R[k][i], R[k][(i + 1) % m])); } g.push_back(q);
        if (k + 1 == R.size()) break;
        for (int c = 1; c < cuts; ++c) {
            const double w = double(c) / cuts; const auto on = [&](const V3 &a, const V3 &b) { return a * (1 - w) + b * w; };
            std::vector<V3> h; for (int i = 0; i < m; ++i) { const int j = (i + 1) % m; const V3 &a = R[k][i], &b = R[k + 1][j], &d = R[k][j], &e = R[k + 1][i]; h.push_back(on(a, e)); h.push_back(t.near(mid(a, b)).d < t.near(mid(d, e)).d ? on(a, b) : on(d, e)); } g.push_back(h);
        }
    }
    return g;
}
/** Hollow sections (an arch and a floor that meet in two corners) with n sides; the corners at sides [tip] and [foot]. */
static Grid crescents(const Grid &R, int n, int tip, int foot) {
    const int m = int(R[0].size()), c = m * 4 / 7, up = (foot - tip + n) % n, back = n - up;  // 8 of its 14 taps
    const auto a = places(R, 0, c, up, env("BEND", 6)), b = places(R, c, m, back, env("BEND", 6));
    Grid g(R.size(), std::vector<V3>(n));
    for (std::size_t k = 0; k < R.size(); ++k) { for (int j = 0; j <= up; ++j) g[k][(tip + j) % n] = spot(R[k], a[up - j]); for (int j = 1; j < back; ++j) g[k][(foot + j) % n] = spot(R[k], b[back - j]); }
    return g;
}
/** A lofted part followed exactly: every cage point knows which section and which place along it it stands for, also after a
 *  divide, and is put where the smooth body goes through that very spot. No nearest places: a thin wall's two sides never mix. */
struct Loft {
    Grid R; int n, k; std::vector<double> at, ring; bool both = false;  // the sections, sides, rings; side -> place in a section; ring -> which section; mirrored
    std::vector<std::array<double, 2>> p;          // point -> ring (0..k), side (0..n); ring < 0: on an end, free
    Loft(const Grid &R_, int n_, int k_, const std::vector<double> &a) : R(R_), n(n_), k(k_), at(a), p(std::size_t(n_) * (k_ + 1)) {
        Grid t(R[0].size(), std::vector<V3>(R.size())); for (std::size_t i = 0; i < R.size(); ++i) for (std::size_t j = 0; j < t.size(); ++j) t[j][i] = R[i][j];
        ring = places(t, 0, int(R.size()) - 1, k, 12);  // closer together where the part turns
        for (int i = 0; i <= k; ++i) for (int j = 0; j < n; ++j) p[i * n + j] = {double(i), double(j)}; }
    double axis = 0;  // mirrored: the side on the middle plane
    V3 on(const std::array<double, 2> &q, bool twin = false) const {
        const int r = std::min(int(q[0]), k - 1); const double w = ring[r] + (ring[r + 1] - ring[r]) * (q[0] - r), s = std::fmod(q[1] + n, n); const int i = std::min(int(w), int(R.size()) - 2), j = int(s);
        const double a = at[j], m = double(R[0].size()); double b = at[(j + 1) % n]; if (b < a - 1e-9) b += m;
        const double x = std::fmod(a + (b - a) * (s - j), m);
        if (both && !twin) { std::array<double, 2> o{q[0], std::fmod(2 * axis - s + 2 * n, n)}; V3 t = on(o, true), u = on(q, true); t[1] = -t[1]; V3 z = (t + u) * 0.5; if (std::fabs(s - std::fmod(axis, n)) < 1e-9 || std::fabs(s - std::fmod(axis + n / 2.0, n)) < 1e-9) z[1] = 0; return z; }
        return spot(R[i], x) * (1 - (w - i)) + spot(R[i + 1], x) * (w - i);
    }
    Grid grid() const { Grid g(k + 1, std::vector<V3>(n)); for (int i = 0; i <= k; ++i) for (int j = 0; j < n; ++j) g[i][j] = on(p[i * n + j]); return g; }
    void divided(const Cage &c) {  // the same order as step(): points, edges, faces
        const auto mean = [&](const std::vector<int> &f) -> std::array<double, 2> {
            if (f.size() != 4) return {-1, 0};
            double r = 0, s = 0; const double s0 = p[f[0]][1];
            for (int v : f) { if (p[v][0] < 0) return {-1, 0}; double d = p[v][1] - s0; if (d > n / 2.0) d -= n; if (d < -n / 2.0) d += n; r += p[v][0]; s += s0 + d; }
            return {r / 4, std::fmod(s / 4 + n, n)};
        };
        std::vector<std::array<double, 2>> e, f; std::set<Edge> have;
        for (const auto &g : c.f) { for (std::size_t i = 0; i < g.size(); ++i) { const int a = g[i], b = g[(i + 1) % g.size()]; if (have.insert(clay::edge(a, b)).second) e.push_back(mean({a, b, a, b})); } f.push_back(mean(g)); }
        p.insert(p.end(), e.begin(), e.end()); p.insert(p.end(), f.begin(), f.end());
    }
    Cage put(const Cage &c) const {
        std::vector<int> ids; std::vector<V3> to;
        for (std::size_t i = 0; i < p.size(); ++i) if (p[i][0] >= 0) { ids.push_back(int(i)); to.push_back(on(p[i])); }
        return clay::fit(c, 2, ids, to);
    }
};
/** Sides between corners: {point it starts at, point it ends at, how many}, the first on side [at]. */
static Loft sided(const Grid &R, int n, int k, int at, const std::vector<std::array<int, 3>> &parts, double bend = 3) {
    std::vector<double> p, o(n);
    for (const auto &[f, t, c] : parts) { auto q = places(R, f, t, c, bend); q.pop_back(); p.insert(p.end(), q.begin(), q.end()); }
    for (int j = 0; j < n; ++j) o[(at + j) % n] = std::fmod(p[j], double(R[0].size()));
    return Loft(R, n, k, o);
}
struct Tube { int low = 4; bool both = false; int divides = 1; double even = 0.02; int axis = 0; std::vector<int> lines; double deg = 35; Loft *loft = nullptr; };
/** A cylinder whose rings go on the drawing's sections, all of them sharp: straight from one section to the next, as its Loft. */
static Shaping straight(Recipe &r, const std::string &name, const std::string &ar, const std::vector<Tri> &t, const Grid &R, int n, std::ofstream &log) {
    const Tree tgt(t); const Box q = bounds(t); const int k = int(R.size()) - 1, tip = n - n / 8, foot = n / 2 + n / 8;
    r.say(ar + ": أسطوانة بمقاس الجزء", name + ": a cylinder stretched to its length, width and height");
    V3 size, mid; for (int d = 0; d < 3; ++d) { size[d] = q.b[3 + d] - q.b[d]; mid[d] = (q.b[d] + q.b[3 + d]) / 2; }
    Shaping s(r, 0, n, k, size, mid);
    log << name << "\n  cylinder: " << say(s.c, tgt) << "\n";
    const Grid g = crescents(R, n, tip, foot); Cage x = s.c; std::vector<int> ids, sharp; std::vector<V3> to;
    for (int i = 0; i <= k; ++i) { for (int j = 0; j < n; ++j) { x.v[i * n + j] = g[i][j]; ids.push_back(i * n + j); to.push_back(g[i][j]); sharp.push_back(i * n + j); sharp.push_back(i * n + (j + 1) % n); } }
    for (int i = 0; i < k; ++i) for (int j : {tip, foot}) { sharp.push_back(i * n + j); sharp.push_back(i * n + n + j); }
    x = clay::fit(set_crease(x, sharp, 10), 2, ids, to);
    r.say(ar + ": كل قطاع على مكانه في الرسمة", name + ": every ring on its section");
    put(r, s.c, x, k + 1, false);
    r.say(ar + ": الحواف الحادة", name + ": its sharp edges");
    s.crease(sharp);
    r.line("clay smooth 3");
    log << "  shaped: " << say(s.c, tgt) << "\n";
    return s;
}
/** A cylinder stretched to the part, every ring put on the drawing's section, its sharp lines and its ends creased, then
 *  divided and refined: the canopy, the upper engines, the fin, the intake. */
static Shaping tube(Recipe &r, const std::string &name, const std::string &ar, const std::vector<Tri> &t, const Grid &g, const Tube &o, std::ofstream &log) {
    const Tree tgt(t);
    const Box q = bounds(t);
    const int n = int(g[0].size()), k = int(g.size()) - 1;
    r.say(ar + ": أسطوانة بمقاس الجزء", name + ": a cylinder stretched to its length, width and height");
    V3 size, mid; for (int d = 0; d < 3; ++d) { size[d] = q.b[3 + d] - q.b[d]; mid[d] = (q.b[d] + q.b[3 + d]) / 2; }
    Shaping s(r, o.axis, n, k, size, mid);
    log << name << "\n  cylinder: " << say(s.c, tgt) << "\n";
    Cage x = s.c;
    for (int i = 0; i <= k; ++i) for (int j = 0; j < n; ++j) x.v[i * n + j] = g[i][j];
    std::vector<int> sharp;
    const auto e = [&](int a, int b) { sharp.push_back(a); sharp.push_back(b); };
    for (int i = 0; i < k; ++i) for (int l : o.lines) e(i * n + l, i * n + n + l);
    for (int j = 0; j < n; ++j) { e(j, (j + 1) % n); e(k * n + j, k * n + (j + 1) % n); }
    x = set_crease(x, sharp, 10);
    if (o.both) { r.line("clay both y"); for (V3 &p : s.c.v) if (std::fabs(p[1]) < 1e-9) p[1] = 0; }
    log << "  drawn sections: " << say(x, tgt) << "\n";
    Plan p; for (int e : {0, k}) { V3 m{0, 0, 0}, w{0, 0, 0}; for (const V3 &a : g[e]) m = m + a * (1.0 / n); for (int j = 0; j < n; ++j) w = w + cross(g[e][j] - m, g[e][(j + 1) % n] - m); w = unit(w); double off = 0; for (const V3 &a : g[e]) off = std::max(off, std::fabs(dot(a - m, w))); if (off < 1e-3) p.flat.push_back({m, w}); else log << "  end " << e << " is not flat: " << off << "\n"; }
    p.mirror = o.both; p.even0 = 2; p.even = o.even; p.rounds = 30; p.gap = 3; p.cos = 0.5; p.deg = o.deg;
    if (o.loft) x = o.loft->put(x); else onto(x, tgt, p);
    r.say(ar + ": كل قطاع على مكانه في الرسمة", name + ": every ring on its section");
    put(r, s.c, x, k + 1, o.both);
    r.say(ar + ": الحواف الحادة", name + ": its sharp edges");
    s.crease(sharp);
    r.line("clay smooth 3");
    log << "  shaped: " << say(s.c, tgt) << "\n";
    for (int i = 0; i < o.divides; ++i) {
        r.say(ar + ": نقسم الشبكة ونظبط أدق", name + ": divided, then finer");
        r.line("clay divide");
        if (o.loft) o.loft->divided(s.c);
        s.c = divide_smooth(s.c); x = s.c;
        p.rounds = 12; p.even0 = 1; p.even = 0.005; p.level = 1; p.gap = i ? 0.8 : 1.5; tight(p, i);
        if (o.loft) x = o.loft->put(x); else onto(x, tgt, p);
        put(r, s.c, x, 12, o.both);
        log << "  divided: " << say(s.c, tgt, 2) << "\n";
    }
    return s;
}

/** A hollow into the flat end where the cylinder began: Inset leaves the rim, then Extrude goes in, ring after ring. The
 *  rings are the drawing's sections (as the outside's sides run); [sharp]: which of them are edges. */
static void hollow(Shaping &s, const std::string &name, const std::string &ar, const V3 &mouth, const Grid &rings) {
    std::vector<std::vector<int>> at(s.c.v.size());
    for (int i = 0; i < int(s.c.f.size()); ++i) for (int p : s.c.f[i]) at[p].push_back(i);
    int mid = -1; double b = 1e300;  // the end's middle point: many faces meet there
    for (int i = 0; i < int(at.size()); ++i) if (at[i].size() > 8 && norm(s.c.v[i] - mouth) < b) { b = norm(s.c.v[i] - mouth); mid = i; }
    std::vector<int> cap; if (mid >= 0) cap = at[mid];
    else for (int i = 0; i < int(s.c.f.size()); ++i) if (s.c.f[i].size() > 8 && std::find(s.c.f[i].begin(), s.c.f[i].end(), 0) != s.c.f[i].end()) cap = {i};  // not divided: the end is one face
    const auto border = [&](const Cage &c, int start) {  // the picked faces' border, the way the cylinder's sides run
        std::map<int, int> next; std::set<Edge> have;
        for (int f : cap) for (std::size_t k = 0; k < c.f[f].size(); ++k) have.insert({c.f[f][k], c.f[f][(k + 1) % c.f[f].size()]});
        for (const Edge &e : have) if (!have.count({e.second, e.first})) next[e.second] = e.first;  // this end looks back along the axis
        std::vector<int> o{start}; for (int p = next.at(start); p != start; p = next.at(p)) o.push_back(p);
        return o;
    };
    const std::vector<int> outer = border(s.c, 0);  // point 0 is side 0 of the first ring
    const int n = int(outer.size());
    // the sides that lie nearest to the hollow's two corners run to them, so that the rim's faces don't cross
    const auto nearest = [&](const V3 &p) { int o = 0; for (int j = 1; j < n; ++j) if (norm(s.c.v[outer[j]] - p) < norm(s.c.v[outer[o]] - p)) o = j; return o; };
    const int foot = nearest(rings[0][0]), tip = nearest(rings[0][rings[0].size() * 4 / 7]);
    const Grid g = crescents(rings, n, tip, foot);
    const auto centre = [](const std::vector<V3> &q) { V3 m{0, 0, 0}; for (const V3 &p : q) m = m + p * (1.0 / double(q.size())); return m; };
    // once without the recipe, to solve the cage so that the smooth body passes through the sections
    Cage c = s.c; std::vector<std::vector<int>> id; std::vector<int> mids, crease;
    for (std::size_t k = 0; k < g.size(); ++k) {
        const std::vector<int> was = border(c, k ? id.back()[0] : outer[0]);
        const std::size_t nv = c.v.size();
        c = k ? clay::extrude(c, cap, -1) : clay::inset(c, cap, 0.5);
        std::map<int, int> now;  // the lifted points, by the place they came from
        std::vector<int> next;
        { std::set<int> in; for (int f : cap) for (int p : c.f[f]) if (p >= int(nv)) in.insert(p);
          // a side face joins each old border point with its new one
          std::map<int, int> up; for (std::size_t f = 0; f < c.f.size(); ++f) { const auto &q = c.f[f]; if (q.size() != 4 || std::find(cap.begin(), cap.end(), int(f)) != cap.end()) continue; for (int i = 0; i < 4; ++i) { const int a = q[i], z = q[(i + 1) % 4]; if (in.count(a) && !in.count(z)) up[z] = a; if (in.count(z) && !in.count(a)) up[a] = z; } }
          for (int p : was) next.push_back(up.at(p)); }
        for (int j = 0; j < n; ++j) c.v[next[j]] = g[k][j];
        if (mid >= 0) c.v[mid] = centre(g[k]);
        id.push_back(next);
        for (int j = 0; j < n; ++j) { crease.push_back(next[j]); crease.push_back(next[(j + 1) % n]); }
        if (k) for (int j : {tip, foot}) { crease.push_back(was[j]); crease.push_back(next[j]); }
    }
    c = set_crease(c, crease, 10);
    std::vector<int> ids; std::vector<V3> to;
    for (std::size_t k = 0; k < g.size(); ++k) for (int j = 0; j < n; ++j) { ids.push_back(id[k][j]); to.push_back(g[k][j]); }
    c = clay::fit(c, 2, ids, to);
    // now step by step
    s.r.say(ar + ": Inset بيسيب حافة، وExtrude لجوه بيفرّغ", name + ": Inset leaves the rim, Extrude inwards hollows it");
    for (std::size_t k = 0; k < g.size(); ++k) {
        s.faces(cap);
        if (k) s.extrude(cap, -1); else s.inset(cap, 0.5);
        std::map<int, V3> m; std::vector<V3> q;
        for (int j = 0; j < n; ++j) { m[id[k][j]] = c.v[id[k][j]]; q.push_back(c.v[id[k][j]]); }
        if (mid >= 0) m[mid] = centre(q);
        s.points(m);
    }
    s.crease(crease);
}

struct Prof { V3 c, n; std::vector<std::array<double, 2>> p; };  // radius, height along n
static Prof prof(const std::string &file) {
    std::ifstream f(file); Prof q; std::array<double, 2> x;
    if (!(f >> q.c[0] >> q.c[1] >> q.c[2] >> q.n[0] >> q.n[1] >> q.n[2])) { std::cerr << "no " << file << "\n"; std::exit(1); }
    while (f >> x[0] >> x[1]) q.p.push_back(x);
    return q;
}
/** Turned from upright to its axis and put in its place; what stands upright has its height h = 0 at z = 0. */
static void place(Shaping &s, const Prof &q) {
    // a point (0, 0, h) of the upright body has to come to c + n h
    const double a = std::asin(std::clamp(-q.n[1], -1.0, 1.0)) * 57.29577951308232, b = std::atan2(q.n[0], q.n[2]) * 57.29577951308232;
    Cage want = s.c;
    const double A = std::stod(num(a)) / 57.29577951308232, B = std::stod(num(b)) / 57.29577951308232;
    for (V3 &p : want.v) { const double y = p[1] * std::cos(A) - p[2] * std::sin(A), z = p[1] * std::sin(A) + p[2] * std::cos(A); p = V3{p[0] * std::cos(B) + z * std::sin(B), y, -p[0] * std::sin(B) + z * std::cos(B)} + q.c; }
    s.r.line("clay points"); s.r.line("clay all");
    s.turn(0, a); s.turn(1, b);
    for (int d = 0; d < 3; ++d) { double lo = 1e300, hi = -1e300; for (const V3 &p : want.v) { lo = std::min(lo, p[d]); hi = std::max(hi, p[d]); } s.at(d, (lo + hi) / 2); }
}
static double corner(const std::array<double, 2> &a, const std::array<double, 2> &b, const std::array<double, 2> &c) {
    const double x = b[0] - a[0], y = b[1] - a[1], u = c[0] - b[0], v = c[1] - b[1];
    return std::fabs(std::atan2(x * v - y * u, x * u + y * v)) * 57.29578;
}

/** An engine: a disc, then out and up ring by ring with Bevel, then in and down for the hollow of its mouth. */
static void engine(Recipe &r, const std::string &name, const std::string &ar, const std::string &in, std::ofstream &log) {
    const Prof q = prof(in + "/" + name + ".prof");
    const int n = 24; const double w = std::cos(std::acos(-1.0) / n);
    std::vector<std::array<double, 2>> p(q.p.rbegin(), q.p.rend());  // from the back's middle to the mouth's
    if (p.front()[0] > 0.01 || p.back()[0] > 0.01) { std::cerr << name << ": the profile does not start on the axis\n"; std::exit(1); }
    const double h0 = p.front()[1], h9 = p.back()[1];
    p.erase(p.begin()); p.pop_back();
    // the cage of the finished engine: rings of n points, and which rings are corners
    const int k = int(p.size());
    std::vector<double> kink(k);
    for (int i = 0; i < k; ++i) kink[i] = corner(i ? p[i - 1] : std::array<double, 2>{0, h0}, p[i], i + 1 < k ? p[i + 1] : std::array<double, 2>{0, h9});
    const double base[3] = {0, 0, 0}, ax[3] = {0, 0, 1}, rad[3] = {1, 0, 0};
    Cage c = cylinder(base, ax, rad, n, k - 1);
    std::vector<int> all, sharp; std::vector<V3> to;
    for (int i = 0; i < k; ++i) for (int j = 0; j < n; ++j) { V3 &v = c.v[i * n + j]; v = {v[0] * p[i][0], v[1] * p[i][0], p[i][1]}; all.push_back(i * n + j); to.push_back(v); if (kink[i] > 20) { sharp.push_back(i * n + j); sharp.push_back(i * n + (j + 1) % n); } }
    c = set_crease(c, sharp, 10);
    c = clay::fit(c, 3, all, to);
    std::vector<std::array<double, 2>> g(k);  // the control rings: the smooth body passes through the profile's points
    for (int i = 0; i < k; ++i) g[i] = {std::hypot(c.v[i * n][0], c.v[i * n][1]), c.v[i * n][2]};
    r.say(ar + ": قرص، وبعدين كل حلقة لبره أو لجوه بأداة Bevel", name + ": a disc, then every ring out or in with Bevel");
    Shaping s(r, 2, n, 1, {2 * g[0][0], 2 * g[0][0], g[1][1] - g[0][1]}, {0, 0, (g[0][1] + g[1][1]) / 2});
    // the first two rings: the disc's own; its top ring widened to the second
    const std::vector<int> top{n + 1}, foot{n};
    double R = g[0][0], z = g[1][1];
    s.faces(top);
    { const double o = (g[1][0] - R) * w; r.line("clay outline " + num(o)); s.c = clay::outline(s.c, top, std::stod(num(o))); }
    for (int i = 2; i < k; ++i) s.bevel(top, g[i][1] - g[i - 1][1], (g[i][0] - g[i - 1][0]) * w);
    (void)R; (void)z;
    std::vector<int> e;  // the corners of its profile, found by height and radius
    for (int i = 0; i < k; ++i) if (kink[i] > 20) {
        std::vector<int> at;
        for (int v = 0; v < int(s.c.v.size()); ++v) if (std::fabs(std::hypot(s.c.v[v][0], s.c.v[v][1]) - g[i][0]) < 2e-3 && std::fabs(s.c.v[v][2] - g[i][1]) < 2e-3) at.push_back(v);
        std::sort(at.begin(), at.end(), [&](int a, int b) { return std::atan2(s.c.v[a][1], s.c.v[a][0]) < std::atan2(s.c.v[b][1], s.c.v[b][0]); });
        if (int(at.size()) != n) { std::cerr << name << ": ring " << i << " has " << at.size() << " points\n"; std::exit(1); }
        for (int j = 0; j < n; ++j) { e.push_back(at[j]); e.push_back(at[(j + 1) % n]); }
    }
    s.crease(e);
    place(s, q);
    s.done(int(env("PODS", 2)), name);
    log << name << "\n  " << say(s.c, Tree(read(in + "/" + name + ".txt"))) << "\n";
}
/** A ring of an engine: a disc, both flats inset, then Bridge opens it. */
static void ring(Recipe &r, const std::string &name, const std::string &ar, const std::string &in, std::ofstream &log) {
    const Prof q = prof(in + "/" + name + ".prof");
    if (q.p.size() != 4) { std::cerr << name << ": not four corners\n"; std::exit(1); }
    const int n = 24;
    // outer pair first (lower, upper), then inner (lower, upper)
    auto p = q.p; std::sort(p.begin(), p.end(), [](const auto &a, const auto &b) { return a[0] > b[0]; });
    if (p[0][1] > p[1][1]) std::swap(p[0], p[1]);
    if (p[2][1] > p[3][1]) std::swap(p[2], p[3]);
    const double f = 6 / (4 + 2 * std::cos(2 * std::acos(-1.0) / n));  // so that the smooth circle has the radius asked for
    const double R = std::max(p[0][0], p[1][0]) * f, w = std::max(0.05, R - std::max(p[2][0], p[3][0]) * f);
    r.say(ar, name + ": a disc, Inset on both flats, Bridge opens it");
    Shaping s(r, 2, n, 1, {2 * R, 2 * R, p[1][1] - p[0][1]}, {0, 0, (p[0][1] + p[1][1]) / 2});
    const std::vector<int> two{n, n + 1};
    s.faces(two); s.inset(two, w * std::cos(std::acos(-1.0) / n)); s.bridge(two);
    std::map<int, V3> to;
    const double mid = (p[0][1] + p[1][1]) / 2, mr = R - w / 2;
    std::map<int, std::vector<int>> loop;
    for (int v = 0; v < int(s.c.v.size()); ++v) {
        const V3 x = s.c.v[v]; const double l = std::hypot(x[0], x[1]);
        const int i = (l > mr ? 0 : 2) + (x[2] > mid ? 1 : 0);
        to[v] = {x[0] / l * p[i][0] * f, x[1] / l * p[i][0] * f, p[i][1]}; loop[i].push_back(v);
    }
    s.points(to);
    std::vector<int> e;
    for (auto &[i, at] : loop) {
        std::sort(at.begin(), at.end(), [&](int a, int b) { return std::atan2(s.c.v[a][1], s.c.v[a][0]) < std::atan2(s.c.v[b][1], s.c.v[b][0]); });
        for (std::size_t j = 0; j < at.size(); ++j) { e.push_back(at[j]); e.push_back(at[(j + 1) % at.size()]); }
    }
    s.crease(e);
    place(s, q);
    s.done(int(env("RINGS", 1)), name);
    log << name << "\n  " << say(s.c, Tree(read(in + "/" + name + ".txt"))) << "\n";
}

int main(int ac, char **av) {
    if (ac < 3) return 1;
    const std::string in = av[1], out = av[2];
    Recipe r(out + "/recipe.txt");
    Shaping::keep() = ac > 3 ? av[3] : "";
    std::ofstream log(out + "/fit.txt");
    r.line("clear-all");
    const std::string only = ac > 4 ? av[4] : "";
    if (only.empty() || only == "hull" || only == "body") { const Cage c = from_ball(r, "hull", "البدن", read(in + "/hull.txt"), 8, 2, true, log); Shaping::save(c, 1, "hull"); }
    if (only == "hull") return 0;
    if (only != "intake") {
        const Grid C = rings(in + "/canopy.rings"); const int m = int(C[0].size());
        const int n = int(env("CN", 32)), a = n * 3 / 4; Loft loft = sided(C, n, int(env("CK", 20)), a - 3, {{0, 1, 6}, {1, m, n - 6}}, env("CB", 3)); loft.both = true; loft.axis = a;  // its corners: points 0 and 1
        Shaping s = tube(r, "canopy", "الكابينة", read(in + "/canopy.txt"), loft.grid(), {4, true, 1, 0.02, 0, {a - 3, a + 3}, 35, &loft}, log);
        s.done(2, "canopy");
    }
    if (only == "canopy" || only == "body") return 0;
    const Grid duct0 = rings(in + "/duct.rings"), lining0 = rings(in + "/lining.rings");
    const int cuts = int(env("CUTS", 4)); const Grid duct = between(duct0, Tree(read(in + "/duct.txt")), cuts), lining = between(lining0, Tree(read(in + "/intake.txt")), cuts);
    const auto &r1 = duct[cuts]; std::vector<V3> first; const double at = 0.2;  // where the lining's front plane cuts the hollow, between its second and third sections: up to there it is the engine's own skin
    { const auto &q = duct[cuts + 1]; for (std::size_t i = 0; i < r1.size(); ++i) first.push_back(r1[i] * (1 - at * cuts) + q[i] * (at * cuts)); }
    {
        const Grid N = rings(in + "/nacelle.rings"); const int m = int(N[0].size());
        const int n = int(env("NN", 32)), f = int(env("NF", 8)), g = int(env("NG", 5)); Loft loft = sided(N, n, int(env("NK", 16)), n - 12, {{0, 1, f}, {1, 2, g}, {2, m, n - f - g}}, env("NB", 3));  // its corners: points 0, 1 and 2
        Shaping s = tube(r, "nacelle", "المحرك العلوي", read(in + "/nacelle.txt"), loft.grid(), {4, false, 1, 0.02, 0, {n - 12, n - 12 + f, (n - 12 + f + g) % n}, 35, &loft}, log);
        hollow(s, "nacelle", "المحرك العلوي", N[0][18], [&] { Grid g{duct[cuts], first}; g.insert(g.end(), lining.begin(), lining.end()); return g; }());
        s.done(2, "nacelle");
        const Tree out(read(in + "/nacelle.txt"));
        log << "  hollow: volume " << volume(surface(s.c, 2)) << ", closed\n";
    }
    { Shaping s = straight(r, "duct", "تجويف المدخل", read(in + "/duct.txt"), duct, int(env("SIDES", 96)), log); s.done(int(env("IN", 1)), "duct"); }
    { std::ofstream no; Shaping s = straight(r, "bed", "مكان البطانة", read(in + "/intake.txt"), lining, int(env("SIDES", 96)), no); s.done(int(env("IN", 1)), "bed"); }  // the lining before it is hollow: what it needs taken out of the hull
    {
        Shaping s = straight(r, "lining", "بطانة المدخل", read(in + "/intake.txt"), lining, int(env("SIDES", 96)), log);
        hollow(s, "lining", "بطانة المدخل", lining[0][32], [&] { Grid g{first}; g.insert(g.end(), duct.begin() + cuts + 1 + (cuts > 3), duct.end()); return g; }());
        s.done(int(env("IN", 1)), "lining");
        log << "  hollow: volume " << volume(surface(s.c, 2)) << "\n";
    }
    {
        const Grid R = rings(in + "/fin.rings"); Grid g;
        for (int k = 0; k <= 3; ++k) { std::vector<V3> q(R[k].begin() + 20, R[k].end()); q.insert(q.end(), R[k].begin(), R[k].begin() + 21); std::vector<V3> o; for (int j = 0; j < 12; ++j) o.push_back(along(q, j / 12.0)); g.push_back(o); }
        Shaping s = tube(r, "fin", "زعنفة الديل", read(in + "/fin.txt"), g, {0, true, 1, 0.02, 2, {0, 6}, 15}, log); s.done(2, "fin");
    }
    const char *who[] = {"0", "1", "2", "0m", "1m"};
    const char *nm[] = {"المحرك الأمامي القريب", "المحرك الخلفي القريب", "محرك الديل", "المحرك الأمامي البعيد", "المحرك الخلفي البعيد"};
    for (int i = 0; i < 5; ++i) {
        engine(r, std::string("pod_") + who[i], nm[i], in, log);
        ring(r, std::string("well_") + who[i], std::string("قاع ") + nm[i], in, log);
        for (int k = 0; k < 6; ++k) ring(r, "ring" + std::to_string(k) + "_" + who[i], std::string("حلقة ") + std::to_string(k + 1) + " في " + nm[i], in, log);
    }
    return 0;
}
