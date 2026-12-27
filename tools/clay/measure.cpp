// The clay ship against the drawing set, part by part, in mm: surface to surface both ways, the outlines on plan, front and side,
// the section cuts, and the outline and seams seen by the picture's camera against the points measured on the picture.
// measure <clay bodies> <drawing set's bodies> [more: print the worst places]
#include <algorithm>
#include <array>
#include <cmath>
#include <cstdio>
#include <fstream>
#include <iostream>
#include <map>
#include <set>
#include <sstream>
#include <string>
#include <thread>
#include <unordered_map>
#include <vector>
using V = std::array<double, 3>; using Tri = std::array<V, 3>; using Mesh = std::vector<Tri>; using P2 = std::array<double, 2>;
static V operator-(V a, V b) { return {a[0] - b[0], a[1] - b[1], a[2] - b[2]}; }
static V operator+(V a, V b) { return {a[0] + b[0], a[1] + b[1], a[2] + b[2]}; }
static V operator*(V a, double k) { return {a[0] * k, a[1] * k, a[2] * k}; }
static double dot(V a, V b) { return a[0] * b[0] + a[1] * b[1] + a[2] * b[2]; }
static V cross(V a, V b) { return {a[1] * b[2] - a[2] * b[1], a[2] * b[0] - a[0] * b[2], a[0] * b[1] - a[1] * b[0]}; }
static Mesh load(const std::string &f) { std::ifstream i(f); Mesh m; Tri t; while (i >> t[0][0]) { for (int k = 1; k < 9; ++k) i >> t[k / 3][k % 3]; m.push_back(t); } return m; }
static Mesh mirrored(Mesh m) { for (auto &t : m) { for (auto &p : t) p[1] = -p[1]; std::swap(t[1], t[2]); } return m; }
static V nearest(const V &p, const Tri &t) {
    const V ab = t[1] - t[0], ac = t[2] - t[0], ap = p - t[0]; const double d1 = dot(ab, ap), d2 = dot(ac, ap); if (d1 <= 0 && d2 <= 0) return t[0];
    const V bp = p - t[1]; const double d3 = dot(ab, bp), d4 = dot(ac, bp); if (d3 >= 0 && d4 <= d3) return t[1];
    const double vc = d1 * d4 - d3 * d2; if (vc <= 0 && d1 >= 0 && d3 <= 0) return t[0] + ab * (d1 / (d1 - d3));
    const V cp = p - t[2]; const double d5 = dot(ab, cp), d6 = dot(ac, cp); if (d6 >= 0 && d5 <= d6) return t[2];
    const double vb = d5 * d2 - d1 * d6; if (vb <= 0 && d2 >= 0 && d6 <= 0) return t[0] + ac * (d2 / (d2 - d6));
    const double va = d3 * d6 - d5 * d4; if (va <= 0 && d4 - d3 >= 0 && d5 - d6 >= 0) return t[1] + (t[2] - t[1]) * ((d4 - d3) / ((d4 - d3) + (d5 - d6)));
    const double s = 1 / (va + vb + vc); return t[0] + ab * (vb * s) + ac * (vc * s);
}
struct Tree {  // a box tree over triangles
    struct N { V lo, hi; int a, b, l, r; }; const Mesh &m; std::vector<int> id; std::vector<N> n;
    explicit Tree(const Mesh &m) : m(m) { id.resize(m.size()); for (std::size_t i = 0; i < id.size(); ++i) id[i] = int(i); if (!id.empty()) make(0, int(id.size())); }
    int make(int a, int b) {
        N q{{1e9, 1e9, 1e9}, {-1e9, -1e9, -1e9}, a, b, -1, -1}; for (int i = a; i < b; ++i) for (const V &p : m[id[i]]) for (int k = 0; k < 3; ++k) { q.lo[k] = std::min(q.lo[k], p[k]); q.hi[k] = std::max(q.hi[k], p[k]); }
        const int me = int(n.size()); n.push_back(q); if (b - a <= 4) return me; int k = 0; for (int j = 1; j < 3; ++j) if (q.hi[j] - q.lo[j] > q.hi[k] - q.lo[k]) k = j; const int c = (a + b) / 2;
        std::nth_element(id.begin() + a, id.begin() + c, id.begin() + b, [&](int x, int y) { return m[x][0][k] + m[x][1][k] + m[x][2][k] < m[y][0][k] + m[y][1][k] + m[y][2][k]; });
        const int l = make(a, c), r = make(c, b); n[me].l = l; n[me].r = r; return me;
    }
    double box(const N &q, const V &p) const { double d = 0; for (int k = 0; k < 3; ++k) { const double e = std::max({q.lo[k] - p[k], 0.0, p[k] - q.hi[k]}); d += e * e; } return d; }
    void go(int i, const V &p, double &best) const { const N &q = n[i]; if (box(q, p) >= best) return; if (q.l < 0) { for (int j = q.a; j < q.b; ++j) { const V d = nearest(p, m[id[j]]) - p; best = std::min(best, dot(d, d)); } return; }
        const bool f = box(n[q.l], p) < box(n[q.r], p); go(f ? q.l : q.r, p, best); go(f ? q.r : q.l, p, best); }
    double dist(const V &p) const { double b = 1e18; go(0, p, b); return std::sqrt(b); }
    bool inside(const V &p) const { double w = 0; for (const Tri &t : m) { const V a = t[0] - p, b = t[1] - p, c = t[2] - p; const double A = std::sqrt(dot(a, a)), B = std::sqrt(dot(b, b)), C = std::sqrt(dot(c, c)); w += std::atan2(dot(a, cross(b, c)), A * B * C + dot(a, b) * C + dot(b, c) * A + dot(c, a) * B); } return std::abs(w) > 3.14159; }
};
struct Stat { std::vector<double> e; std::vector<V> at; void add(double d, V p) { e.push_back(d); at.push_back(p); }
    int worst() const { return int(std::max_element(e.begin(), e.end()) - e.begin()); }
    double mean() const { double s = 0; for (double x : e) s += x; return s / std::max<std::size_t>(1, e.size()); }
    double pc(double q) const { auto x = e; std::sort(x.begin(), x.end()); return x[std::size_t(q * (x.size() - 1))]; } };
static std::vector<V> samples(const Mesh &m, double step) {  // corners, and points inside big triangles
    std::vector<V> o; for (const Tri &t : m) { const V a = t[1] - t[0], b = t[2] - t[0], c = t[2] - t[1]; const double l = std::sqrt(std::max({dot(a, a), dot(b, b), dot(c, c)})); const int n = std::max(1, std::min(40, int(l / step)));
        for (int i = 0; i <= n; ++i) for (int j = 0; i + j <= n; ++j) o.push_back(t[0] + a * (double(i) / n) + b * (double(j) / n)); } return o;
}
// the openings and seams (holes.txt, from rims.py): inside one, or within 0.3 of its outline as seen along its plane, there is no plain skin to compare
struct Hole { std::string body; bool front, groove; std::vector<P2> c; };
static std::vector<Hole> holes;
static bool in_hole(const Hole &h, const V &p) {
    if (!h.front && p[2] < 0) return false; const double x = p[0], y = h.front ? p[2] : std::fabs(p[1]), s = h.front || h.c[0][1] > 0 ? 1 : -1; bool in = false; double b = 1e18;
    for (std::size_t i = 0, j = h.c.size() - 1; i < h.c.size(); j = i++) { const double ax = h.c[j][0], ay = h.c[j][1] * s, bx = h.c[i][0], by = h.c[i][1] * s, dx = bx - ax, dy = by - ay; if ((ay > y) != (by > y) && x < ax + dx * (y - ay) / dy) in = !in;
        const double t = std::max(0., std::min(1., ((x - ax) * dx + (y - ay) * dy) / std::max(1e-18, dx * dx + dy * dy))); b = std::min(b, std::hypot(ax + dx * t - x, ay + dy * t - y)); }
    return b < .3 || (in && !h.groove);
}
static std::map<std::string, Mesh> plain; static std::map<std::string, Tree> before;  // the app's own hull and canopy before the openings: a place that is not on it is a wall or floor of an opening
static std::vector<V> skin(const std::string &n, const Mesh &m, double step, bool clay = false) { std::vector<V> p = samples(m, step), o; if (holes.empty()) return p; if (const auto f = before.find(n); clay && f != before.end()) { for (const V &x : p) if (f->second.dist(x) < .01) o.push_back(x); return o; }
    for (const V &x : p) { bool no = false; for (auto &h : holes) if (h.body == n && in_hole(h, x)) { no = true; break; } if (!no) o.push_back(x); } return o; }
static Stat far(const std::vector<V> &p, const std::vector<const Tree *> &t, const Tree *not_in = nullptr, const std::vector<const Tree *> &under = {}) {  // under: bodies that cover a place, so nobody sees it
    std::vector<double> d(p.size()); std::vector<std::thread> th; const int T = int(std::max(1u, std::thread::hardware_concurrency()));
    for (int k = 0; k < T; ++k) th.emplace_back([&, k] { for (std::size_t i = k; i < p.size(); i += T) { double b = 1e9; for (auto *q : t) b = std::min(b, q->dist(p[i])); bool no = b > 0.05 && not_in && not_in->inside(p[i]); if (b > 0.05 && !no) for (auto *q : under) if (q->dist(p[i]) > 0.01 && q->inside(p[i])) { no = true; break; } d[i] = no ? -1 : b; } });
    for (auto &x : th) x.join(); Stat s; for (std::size_t i = 0; i < p.size(); ++i) if (d[i] >= 0) s.add(d[i], p[i]); return s;
}
// ---- flat pictures: which body is seen at every point
struct Raster { int w, h; double x0, y0, k; std::vector<float> z; std::vector<short> id;
    Raster(double x0, double y0, double x1, double y1, double k) : w(int((x1 - x0) * k)), h(int((y1 - y0) * k)), x0(x0), y0(y0), k(k), z(std::size_t(w) * h, -1e30f), id(std::size_t(w) * h, -1) {}
    void tri(const P2 &a, const P2 &b, const P2 &c, double za, double zb, double zc, int body) {
        const double ax = (a[0] - x0) * k - .5, ay = (a[1] - y0) * k - .5, bx = (b[0] - x0) * k - .5, by = (b[1] - y0) * k - .5, cx = (c[0] - x0) * k - .5, cy = (c[1] - y0) * k - .5;
        const double D = (bx - ax) * (cy - ay) - (cx - ax) * (by - ay); if (std::abs(D) < 1e-12) return;
        const int X0 = std::max(0, int(std::ceil(std::min({ax, bx, cx})))), X1 = std::min(w - 1, int(std::max({ax, bx, cx}))), Y0 = std::max(0, int(std::ceil(std::min({ay, by, cy})))), Y1 = std::min(h - 1, int(std::max({ay, by, cy})));
        for (int y = Y0; y <= Y1; ++y) for (int x = X0; x <= X1; ++x) { const double v = ((x - ax) * (cy - ay) - (cx - ax) * (y - ay)) / D, u = ((bx - ax) * (y - ay) - (x - ax) * (by - ay)) / D; if (v < -1e-9 || u < -1e-9 || u + v > 1 + 1e-9) continue;
            const float q = float(za + (zb - za) * v + (zc - za) * u); const std::size_t i = std::size_t(y) * w + x; if (q > z[i]) { z[i] = q; id[i] = short(body); } } }
    std::vector<P2> edge(int body) const {  // the border of one body as seen, or of everything (-1)
        const auto in = [&](int x, int y) { if (x < 0 || y < 0 || x >= w || y >= h) return false; const short b = id[std::size_t(y) * w + x]; return body < 0 ? b >= 0 : b == body; };
        std::vector<P2> o; for (int y = 0; y < h; ++y) for (int x = 0; x < w; ++x) { const bool a = in(x, y); if (a != in(x + 1, y)) o.push_back({(x + 1) / k + x0, (y + .5) / k + y0}); if (a != in(x, y + 1)) o.push_back({(x + .5) / k + x0, (y + 1) / k + y0}); } return o; }
};
struct Near { std::unordered_map<long long, std::vector<P2>> g; double c; static long long key(int x, int y) { return (long long)(x) * 1000003 + y; }
    Near(const std::vector<P2> &p, double c) : c(c) { for (auto &q : p) g[key(int(std::floor(q[0] / c)), int(std::floor(q[1] / c)))].push_back(q); }
    double dist(const P2 &p) const { const int x = int(std::floor(p[0] / c)), y = int(std::floor(p[1] / c)); double b = 1e18; for (int r = 0; r < 200 && (r - 1) * c < std::sqrt(b); ++r) for (int i = -r; i <= r; ++i) for (int j = -r; j <= r; ++j) if (std::max(std::abs(i), std::abs(j)) == r) { const auto f = g.find(key(x + i, y + j)); if (f != g.end()) for (auto &q : f->second) b = std::min(b, (q[0] - p[0]) * (q[0] - p[0]) + (q[1] - p[1]) * (q[1] - p[1])); } return std::sqrt(b); } };
static void row(const std::string &part, const std::string &what, const Stat &s, bool more = false) { if (s.e.empty()) return; const int i = s.worst(); std::printf("%-10s %-34s %7zu  mean %.3f  95%% %.3f  worst %.3f", part.c_str(), what.c_str(), s.e.size(), s.mean(), s.pc(.95), s.e[i]); if (more) std::printf("  at %.1f %.1f %.1f", s.at[i][0], s.at[i][1], s.at[i][2]); std::puts(""); }
static std::vector<std::array<V, 2>> cut(const Mesh &m, int ax, double at) { std::vector<std::array<V, 2>> o; for (const Tri &t : m) { std::vector<V> q; for (int k = 0; k < 3; ++k) { const V &a = t[k], &b = t[(k + 1) % 3]; const double u = a[ax] - at, v = b[ax] - at; if ((u < 0) != (v < 0)) q.push_back(a + (b - a) * (u / (u - v))); } if (q.size() == 2) o.push_back({q[0], q[1]}); } return o; }
static std::vector<P2> along(const std::vector<std::array<V, 2>> &s, int ax, double step) { std::vector<P2> o; const int i = ax == 0 ? 1 : 0, j = ax == 2 ? 1 : 2; for (auto &q : s) { const V d = q[1] - q[0]; const int n = std::max(1, int(std::sqrt(dot(d, d)) / step)); for (int k = 0; k <= n; ++k) { const V p = q[0] + d * (double(k) / n); o.push_back({p[i], p[j]}); } } return o; }

int main(int c, char **v) {
    const std::string A = v[1], B = v[2]; const bool more = c > 3; std::setvbuf(stdout, nullptr, _IOLBF, 0);
    std::vector<std::string> all{"hull", "canopy", "nacelle", "lining", "fin"}; for (auto e : {"0", "1", "2", "0m", "1m"}) { all.push_back(std::string("pod_") + e); all.push_back(std::string("well_") + e); for (int i = 0; i < 6; ++i) all.push_back("ring" + std::to_string(i) + "_" + e); }
    std::map<std::string, Mesh> a, b; for (auto &n : all) { a[n] = load(A + "/" + n + ".txt"); b[n] = load(B + "/" + (n == "lining" ? "intake" : n) + ".txt"); if (a[n].empty() || b[n].empty()) { std::printf("missing %s\n", n.c_str()); a.erase(n); b.erase(n); } }
    std::vector<std::string> had; for (auto &n : all) if (a.count(n)) had.push_back(n); all = had;
    const Mesh duct = load(B + "/duct.txt"); const Mesh lin = load(B + "/intake.txt"); const Tree dt(duct), lt(lin); const Mesh duct2 = mirrored(duct); const Tree dt2(duct2); std::map<std::string, Stat> small;
    { std::ifstream f(A + "/holes.txt"); std::string l; while (std::getline(f, l)) { std::istringstream q(l); Hole h; std::string ax, k; int n; q >> h.body >> ax >> k >> n; h.front = ax == "y"; h.groove = k == "groove"; h.c.resize(n); for (auto &x : h.c) q >> x[0] >> x[1]; holes.push_back(h); }
        if (!holes.empty()) for (auto n : {"hull", "canopy"}) { plain[n] = load(A + "/plain/" + n + ".txt"); if (!plain[n].empty()) before.emplace(n, plain[n]); }
        if (!holes.empty()) std::puts("(hull and canopy: the skin outside their openings and seams; those: rims.py. Outlines and cuts: before they were cut, plain/)"); }
    std::puts("== surface to surface, mm");
    for (auto &n : all) { const Tree ta(a[n]), tb(b[n]); const bool hollow = n == "nacelle" || n == "lining"; Stat s = far(skin(n, a[n], .8, true), hollow ? std::vector<const Tree *>{&tb, &dt, &lt} : std::vector<const Tree *>{&tb}), r = far(skin(n, b[n], .8), {&ta}, hollow ? &dt : nullptr);
        const bool tiny = n.rfind("ring", 0) == 0; if (!tiny) { row(n, "clay to drawing", s, more); row(n, "drawing to clay", r, more); } else { auto &q = small["rings_" + n.substr(6)]; for (auto *x : {&s, &r}) for (std::size_t i = 0; i < x->e.size(); ++i) q.add(x->e[i], x->at[i]); } }
    for (auto &[n, s] : small) row(n, "both ways", s, more);
    std::puts("== the same, only what can be seen: places inside another body left out");
    // the engine's hollow and the lining's outside lie on each other all round, behind the lining's front plane: a joint nobody sees
    V fo{}, fn{}; { std::ifstream f(B + "/lining.rings"); std::string l; std::getline(f, l); std::istringstream q(l); std::vector<V> r; V p; while (q >> p[0] >> p[1] >> p[2]) r.push_back(p);
        fo = r[0]; for (std::size_t i = 1; i + 1 < r.size(); ++i) { const V u{r[i][0] - fo[0], r[i][1] - fo[1], r[i][2] - fo[2]}, w{r[i + 1][0] - fo[0], r[i + 1][1] - fo[1], r[i + 1][2] - fo[2]}; fn[0] += u[1] * w[2] - u[2] * w[1]; fn[1] += u[2] * w[0] - u[0] * w[2]; fn[2] += u[0] * w[1] - u[1] * w[0]; }
        const double k = std::sqrt(fn[0] * fn[0] + fn[1] * fn[1] + fn[2] * fn[2]); for (double &x : fn) x /= k; }
    const auto split = [&](std::vector<V> &p, std::vector<V> &joint) {
        std::vector<V> o; for (const V &x : p) { const double h = std::fabs((x[0] - fo[0]) * fn[0] + (x[1] - fo[1]) * fn[1] + (x[2] - fo[2]) * fn[2]);
            (h > .05 && lt.dist(x) < .3 && dt.dist(x) > .3 ? joint : o).push_back(x); } p.swap(o); };
    std::map<std::string, Mesh> whole{{"hull", b["hull"]}, {"canopy", b["canopy"]}, {"fin", b["fin"]}, {"nacelle", b["nacelle"]}, {"nacelle2", mirrored(b["nacelle"])}}; std::map<std::string, Tree> wt; for (auto &[n, m] : whole) wt.emplace(n, m);
    for (std::string n : {"hull", "canopy", "nacelle", "lining", "fin", "pod_0", "pod_1", "pod_2"}) { if (!a.count(n)) continue; std::vector<const Tree *> u; for (auto &[k, t] : wt) if (k != n && !(n == "lining" && k == "nacelle")) u.push_back(&t);
        const Tree ta(a[n]), tb(b[n]); const bool hollow = n == "nacelle" || n == "lining"; 
        std::vector<V> ps = skin(n, a[n], .8, true), qs = skin(n, b[n], .8), pj, qj;
        if (hollow) { split(ps, pj); split(qs, qj); }
        auto w = u; if (n == "hull" && !holes.empty()) { w.push_back(&dt); w.push_back(&dt2); }  // the set draws the hull whole: what of it lies in the intakes' hollows is cut away
        Stat s = far(ps, hollow ? std::vector<const Tree *>{&tb, &dt, &lt} : std::vector<const Tree *>{&tb}, nullptr, u), r = far(qs, {&ta}, hollow ? &dt : nullptr, w);
        if (hollow) { Stat j = far(pj, {&tb, &dt, &lt}, nullptr, u), h = far(qj, {&ta}, &dt, u); for (std::size_t i = 0; i < h.e.size(); ++i) j.add(h.e[i], h.at[i]); row(n, "hidden joint, engine on lining", j, more); }
        for (std::size_t i = 0; i < r.e.size(); ++i) s.add(r.e[i], r.at[i]); row(n, "seen, both ways", s, more); }
    for (auto n : {"nacelle", "lining"}) if (a.count(n)) { a[std::string(n) + "2"] = mirrored(a[n]); b[std::string(n) + "2"] = mirrored(b[n]); }
    const auto cutaway = a; for (auto n : {"hull", "canopy"}) { Mesh m = load(A + "/plain/" + n + ".txt"); if (!m.empty()) a[n] = m; }
    std::vector<std::string> nm; for (auto &[n, m] : a) nm.push_back(n);
    std::puts("== outlines of the whole ship on the drawing's planes, mm");
    for (int ax : {2, 1, 0}) { const int i = ax == 0 ? 1 : 0, j = ax == 2 ? 1 : 2; std::vector<P2> E[2]; for (int s = 0; s < 2; ++s) { Raster r(-110, -110, 310, 110, 25); int k = 0; for (auto &n : nm) { for (auto &t : (s ? b : a)[n]) r.tri({t[0][i], t[0][j]}, {t[1][i], t[1][j]}, {t[2][i], t[2][j]}, 0, 0, 0, k); ++k; } E[s] = r.edge(-1); }
        Stat s; const Near x(E[1], 1), y(E[0], 1); for (auto &p : E[0]) s.add(x.dist(p), {p[0], p[1], 0}); for (auto &p : E[1]) s.add(y.dist(p), {p[0], p[1], 0}); row(ax == 2 ? "plan" : ax == 1 ? "front" : "side", "outline, both ways (0.04 mm steps)", s, more); }
    std::puts("== section cuts, mm");
    const std::vector<std::pair<int, std::vector<double>>> cuts{{0, {1, 5, 13, 30, 54, 75, 97, 118, 138, 160, 175, 190, 205, 220, 235, 248, 265, 280, 292, 299}}, {1, {0, -20, -41.2, -50, -60, -70, -85}}, {2, {-25, -15, -5, 0, 5, 15, 25, 35, 45, 55, 65}}};
    std::map<std::string, Stat> per; for (auto &[ax, at] : cuts) for (double q : at) for (auto &n : nm) { const auto x = cut(a[n], ax, q), y = cut(b[n], ax, q); if (x.empty() || y.empty()) continue; const bool hollow = n.rfind("nacelle", 0) == 0 || n.rfind("lining", 0) == 0; if (hollow) continue; const auto px = along(x, ax, .1), py = along(y, ax, .1); const Near nx(px, .5), ny(py, .5); auto &s = per[(n.rfind("ring", 0) == 0 ? "rings" : n) + std::string(ax == 0 ? " x" : ax == 1 ? " y" : " z")]; for (auto &p : px) s.add(ny.dist(p), {p[0], p[1], q}); for (auto &p : py) s.add(nx.dist(p), {p[0], p[1], q}); }
    for (auto &[n, s] : per) row(n.substr(0, n.size() - 2), std::string("cuts across ") + n.back() + ", both ways", s, more);
    a = cutaway;
    std::ifstream ci(B + "/cam.num"); if (!ci) return 0; double C[15]; for (double &x : C) ci >> x;
    std::puts("== the picture: points measured on it against the ship seen by its camera, mm at the place's own depth");
    std::vector<std::array<std::string, 2>> key; std::vector<P2> pt; std::vector<double> theirs, mm; { std::ifstream f(B + "/picture.num"); std::string w, k; double x, y, m, e; while (f >> w >> k >> x >> y >> m >> e) { key.push_back({w, k}); pt.push_back({x, y}); mm.push_back(m); theirs.push_back(e); } }
    for (int s = 0; s < 2; ++s) { Raster r(60, 340, 760, 640, 16); int k = 0; std::map<std::string, int> no; for (auto &n : nm) { no[n] = k; if (n.rfind("ring", 0) && n.rfind("well", 0) && n.rfind("lining", 0)) for (auto &t : (s ? b : a)[n]) { P2 q[3]; double z[3]; for (int i = 0; i < 3; ++i) { const V p{t[i][0] - C[0], -t[i][1] - C[1], t[i][2] - C[2]}; const double d = p[0] * C[9] + p[1] * C[10] + p[2] * C[11]; q[i] = {C[13] + C[12] * (p[0] * C[3] + p[1] * C[4] + p[2] * C[5]) / d, C[14] - C[12] * (p[0] * C[6] + p[1] * C[7] + p[2] * C[8]) / d}; z[i] = 1 / d; } r.tri(q[0], q[1], q[2], z[0], z[1], z[2], k); } ++k; }
        std::map<std::string, Near> nr; const auto of = [&](const std::string &w, const std::string &n) -> const Near & { const std::string q = w == "outline" ? "" : n; auto f = nr.find(q); if (f == nr.end()) f = nr.emplace(q, Near(r.edge(q.empty() ? -1 : no[q]), 1)).first; return f->second; };
        std::map<std::string, Stat> o; for (std::size_t i = 0; i < pt.size(); ++i) { double m = mm[i]; if (m == 0) { double best = 1e9; m = .5; for (std::size_t j = 0; j < pt.size(); ++j) if (mm[j] > 0 && key[j][1] == key[i][1]) { const double d = std::hypot(pt[j][0] - pt[i][0], pt[j][1] - pt[i][1]); if (d < best) { best = d; m = mm[j]; } } } o[key[i][1] + " " + key[i][0]].add(of(key[i][0], key[i][1]).dist(pt[i]) * m, {pt[i][0], pt[i][1], 0}); if (key[i][0] == "outline") o["~all outline"].add(o[key[i][1] + " outline"].e.back(), {pt[i][0], pt[i][1], 0}); }
        for (auto &[n, x] : o) row(n.substr(0, n.find(' ')), (s ? "drawing: " : "clay: ") + n.substr(n.find(' ') + 1), x, more); }
}
