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
static void tight(Plan &p, int i) { if (!i) return; p.rounds = int(env("ROUNDS", 12)); p.even = env("EVEN", 0.005); p.push = env("PUSH", 0); p.hold = env("HOLD", 0.03); p.gap = env("GAP", p.gap); }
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
    r.line("clay smooth " + std::string(divides ? "2" : "3"));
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
static std::vector<V3> crescent(const std::vector<V3> &s, int n, int tip, int foot) {
    const int m = int(s.size()) * 4 / 7;  // 8 of its 14 taps
    std::vector<V3> arch(s.begin(), s.begin() + m + 1), bed(s.begin() + m, s.end()); bed.push_back(s[0]);
    std::reverse(arch.begin(), arch.end()); std::reverse(bed.begin(), bed.end());
    const int up = (foot - tip + n) % n, back = n - up;
    std::vector<V3> o(n);
    for (int j = 0; j <= up; ++j) o[(tip + j) % n] = along(arch, double(j) / up);
    for (int j = 1; j < back; ++j) o[(foot + j) % n] = along(bed, double(j) / back);
    return o;
}

struct Tube { int low = 4; bool both = false; int divides = 1; double even = 0.02; int axis = 0; std::vector<int> lines; double deg = 35; };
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
    Plan p; p.mirror = o.both; p.even0 = 2; p.even = o.even; p.rounds = 30; p.gap = 3; p.cos = 0.5; p.deg = o.deg;
    onto(x, tgt, p);
    r.say(ar + ": كل قطاع على مكانه في الرسمة", name + ": every ring on its section");
    put(r, s.c, x, k + 1, o.both);
    r.say(ar + ": الحواف الحادة", name + ": its sharp edges");
    s.crease(sharp);
    r.line("clay smooth 3");
    log << "  shaped: " << say(s.c, tgt) << "\n";
    for (int i = 0; i < o.divides; ++i) {
        r.say(ar + ": نقسم الشبكة ونظبط أدق", name + ": divided, then finer");
        r.line("clay divide");
        s.c = divide_smooth(s.c); x = s.c;
        p.rounds = 12; p.even0 = 1; p.even = 0.005; p.level = 1; p.gap = i ? 0.8 : 1.5; tight(p, i);
        onto(x, tgt, p);
        put(r, s.c, x, 12, o.both);
        log << "  divided: " << say(s.c, tgt, 2) << "\n";
    }
    return s;
}

/** A hollow into the flat end where the cylinder began: Inset leaves the rim, then Extrude goes in, ring after ring. The
 *  rings are the drawing's sections (as the outside's sides run); [sharp]: which of them are edges. */
static void hollow(Shaping &s, const std::string &name, const std::string &ar, const V3 &mouth, const Grid &rings, const std::vector<char> &sharp) {
    std::vector<std::vector<int>> at(s.c.v.size());
    for (int i = 0; i < int(s.c.f.size()); ++i) for (int p : s.c.f[i]) at[p].push_back(i);
    int mid = -1; double b = 1e300;  // the end's middle point: many faces meet there
    for (int i = 0; i < int(at.size()); ++i) if (at[i].size() > 8 && norm(s.c.v[i] - mouth) < b) { b = norm(s.c.v[i] - mouth); mid = i; }
    const std::vector<int> cap = at[mid];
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
    Grid g; for (const auto &q : rings) g.push_back(crescent(q, n, tip, foot));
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
        c.v[mid] = centre(g[k]);
        id.push_back(next);
        if (sharp[k]) for (int j = 0; j < n; ++j) { crease.push_back(next[j]); crease.push_back(next[(j + 1) % n]); }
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
        m[mid] = centre(q);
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
    s.done(3, name);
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
    s.done(3, name);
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
    if (only.empty() || only == "hull") { const Cage c = from_ball(r, "hull", "البدن", read(in + "/hull.txt"), 8, 2, true, log); Shaping::save(c, 2, "hull"); }
    if (only == "hull") return 0;
    { Shaping s = tube(r, "canopy", "الكابينة", read(in + "/canopy.txt"), arched(rings(in + "/canopy.rings"), 16, 10, 4), {4, true, 2, 0.02, 0, {10, 14}, 35}, log); s.done(2, "canopy"); }
    if (only == "canopy") return 0;
    const Grid duct = rings(in + "/duct.rings"), lining = rings(in + "/lining.rings");
    const auto cr = [](const std::vector<V3> &q, int n) { return crescent(q, n, n - n / 8, n / 2 + n / 8); };
    {
        Shaping s = tube(r, "nacelle", "المحرك العلوي", read(in + "/nacelle.txt"), arched(rings(in + "/nacelle.rings"), 16, 8, 4), {4, false, 1, 0.02, 0, {10, 14}, 35}, log);
        const V3 m = rings(in + "/nacelle.rings")[0][18];
        hollow(s, "nacelle", "المحرك العلوي", m, [&] { Grid g{duct[1]}; g.insert(g.end(), lining.begin(), lining.end()); return g; }(), {1, 1, 1, 0, 0, 0, 1});
        s.done(2, "nacelle");
        const Tree out(read(in + "/nacelle.txt"));
        log << "  hollow: volume " << volume(surface(s.c, 2)) << ", closed\n";
    }
    { Shaping s = tube(r, "duct", "تجويف المدخل", read(in + "/duct.txt"), [&] { Grid g; for (const auto &q : duct) g.push_back(cr(q, 16)); return g; }(), {4, false, 1, 0.02, 0, {10, 14}, 35}, log); s.done(2, "duct"); }
    {
        Shaping s = tube(r, "lining", "بطانة المدخل", read(in + "/intake.txt"), [&] { Grid g; for (const auto &q : lining) g.push_back(cr(q, 16)); return g; }(), {4, false, 1, 0.02, 0, {10, 14}, 35}, log);
        std::vector<V3> first; double h = 0.4 / 2.0;  // where the lining's front plane cuts the hollow, between its second and third sections
        for (std::size_t i = 0; i < duct[1].size(); ++i) first.push_back(duct[1][i] * (1 - h) + duct[2][i] * h);
        hollow(s, "lining", "بطانة المدخل", lining[0][16], [&] { Grid g{first}; g.insert(g.end(), duct.begin() + 2, duct.end()); return g; }(), {1, 1, 0, 0, 0, 1});
        s.done(2, "lining");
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
