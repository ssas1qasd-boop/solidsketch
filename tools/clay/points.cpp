// The film's own lines (film.txt) replayed on the cage, for the steps PDF's pictures of the points (points.py):
//   points replay film.txt <folder>  every state of every cage (sNNNN.cage), events.txt (step, op, state before, state after, picked), <body>.tri
//   points cut jobs.txt              a line: cage level x point out: where the body passes for the point (3 doubles), then its section at x (y z y z, doubles)
//   points draw jobs.txt             a line: cage level W H  right(3) up(3)  u0 v1 px/mm  cut  out: shaded picture and depth, W x H, flat view
#include "recipe.hpp"
#include <cstring>
using namespace rec;
static void write(const Cage &c, int level, const std::string &f) {
    std::ofstream o(f); o.precision(9); o << c.v.size() << " " << c.f.size() << " " << c.crease.size() << " " << level << "\n";
    for (const V3 &p : c.v) o << p[0] << " " << p[1] << " " << p[2] << "\n";
    for (const auto &q : c.f) { o << q.size(); for (int i : q) o << " " << i; o << "\n"; }
    for (const auto &[e, k] : c.crease) o << e.first << " " << e.second << " " << k << "\n";
}
static Cage read_cage(const std::string &f, int &level) {
    std::ifstream i(f); std::size_t n, m, k; Cage c; i >> n >> m >> k >> level; c.v.resize(n); c.f.resize(m);
    for (V3 &p : c.v) i >> p[0] >> p[1] >> p[2];
    for (auto &q : c.f) { std::size_t s; i >> s; q.resize(s); for (int &x : q) i >> x; }
    for (std::size_t j = 0; j < k; ++j) { int a, b; double s; i >> a >> b >> s; c.crease[edge(a, b)] = s; }
    return c;
}
static void bounds(const Cage &c, int d, double &lo, double &hi) { lo = 1e300; hi = -1e300; for (const V3 &p : c.v) { lo = std::min(lo, p[d]); hi = std::max(hi, p[d]); } }
static int replay(const char *film, const std::string &dir) {
    std::ifstream in(film); std::ofstream ev(dir + "/events.txt"); std::string l, box;
    Cage c, last; int level = 0, step = 0, state = -1, lastLevel = 0; bool both = false; std::vector<int> sel;
    const auto save = [&] { char s[40]; std::snprintf(s, sizeof s, "/s%04d.cage", ++state); write(c, level, dir + s); return state; };
    const auto event = [&](const std::string &op, int was, const std::vector<int> &ids) { ev << step << " " << op << " " << was << " " << state << " " << level; for (int i : ids) ev << " " << i; ev << "\n"; };
    while (std::getline(in, l)) {
        std::istringstream s(l); std::string w, op; s >> w;
        if (w == "say") { std::string n; s >> n; step = std::stoi(n); continue; }
        if (w == "box") { box = l; continue; }
        if (w == "name") { std::string a, b; s >> a >> b; if (a == "last" && !last.v.empty()) { std::ofstream o(dir + "/" + b + ".tri"); const Triangles t = surface(last, lastLevel); for (const auto &q : t.t) { for (int k = 0; k < 3; ++k) for (int d = 0; d < 3; ++d) o << float(t.v[q[k]][d]) << " "; o << "\n"; } last = Cage(); } continue; }
        if (w != "clay") continue;
        s >> op; const int was = state;
        if (op == "start") {
            std::string a, kind; int n, k = 0; s >> a >> kind >> n >> k; sel.clear(); both = true;
            if (kind == "ball") { const double b[6] = {-20, -20, 0, 20, 20, 40}; c = ball(b, n); level = 2; }
            else { const bool x = box == "box 60 40 40"; const double o[2][3] = {{0, 220, 20}, {20, 220, 0}}, z[2][3] = {{60, 0, 0}, {0, 0, 60}}, r[2][3] = {{0, 20, 0}, {20, 0, 0}}; c = cylinder(o[!x], z[!x], r[!x], n, k); level = 0; }
            save(); event("start", -1, {});
        } else if (op == "both") { std::string a; s >> a; both = a != "off"; }
        else if (op == "all" || op == "points") { sel.clear(); }
        else if (op == "size" || op == "at" || op == "turn") {
            std::string a; double v; s >> a >> v; const int d = a[0] - 'x'; double lo, hi; bounds(c, d, lo, hi); const double m = (lo + hi) / 2;
            if (op == "size") for (V3 &p : c.v) p[d] = m + (p[d] - m) * v / (hi - lo);
            else if (op == "at") for (V3 &p : c.v) p[d] += v - m;
            else { V3 q; for (int e = 0; e < 3; ++e) { double x, y; bounds(c, e, x, y); q[e] = (x + y) / 2; }
                const double t = v / 180 * std::acos(-1.0), k = std::cos(t), z = std::sin(t); const int e = (d + 1) % 3, f = (d + 2) % 3;
                for (V3 &p : c.v) { const V3 r = p - q; p[e] = q[e] + r[e] * k - r[f] * z; p[f] = q[f] + r[e] * z + r[f] * k; } }
            save(); event(op, was, {});
        } else if (op == "smooth") { s >> level; save(); event("smooth", was, {}); }
        else if (op == "edges" || op == "faces") { sel.clear(); int i; while (s >> i) sel.push_back(i); }
        else if (op == "crease") { double k; s >> k; c = set_crease(c, sel, k); save(); event("crease", was, sel); }
        else if (op == "divide") { if (level > 0) { c = divide_smooth(c); --level; } else c = divide(c, {}); save(); event("divide", was, {}); }
        else if (op == "put") {
            std::vector<int> tw; if (both) tw = twins(c.v); std::vector<int> ids; int i; V3 p;
            while (s >> i >> p[0] >> p[1] >> p[2]) { ids.push_back(i); c.v[i] = p; if (both && tw[i] >= 0 && tw[i] != i) { V3 m = p; m[1] = -m[1]; c.v[tw[i]] = m; ids.push_back(~tw[i]); } }
            save(); event("put", was, ids);
        } else if (op == "bevel") { double h, o; s >> h >> o; c = extrude(c, sel, h); if (o != 0) c = outline(c, sel, o); save(); event("bevel", was, sel); }
        else if (op == "extrude" || op == "inset" || op == "outline") { double v; s >> v; c = op == "extrude" ? extrude(c, sel, v) : op == "inset" ? inset(c, sel, v) : outline(c, sel, v); save(); event(op, was, sel); }
        else if (op == "bridge") { c = bridge(c, sel); save(); event("bridge", was, sel); }
        else if (op == "apply") { last = c; lastLevel = level; }
        else { std::cerr << "unknown: " << l.substr(0, 60) << "\n"; return 1; }
    }
    std::cout << state + 1 << " states\n"; return 0;
}
static int draw(const char *jobs) {
    std::ifstream in(jobs); std::string l;
    while (std::getline(in, l)) {
        std::istringstream s(l); std::string cage, out; int level, W, H; V3 r, u; double u0, v1, k, cut;
        s >> cage >> level >> W >> H >> r[0] >> r[1] >> r[2] >> u[0] >> u[1] >> u[2] >> u0 >> v1 >> k >> cut >> out;
        int own; Cage c = read_cage(cage, own); const Triangles t = surface(c, level); const V3 n = cross(r, u);  // toward the eye
        std::vector<V3> vn(t.v.size(), V3{0, 0, 0});
        for (const auto &q : t.t) { const V3 m = cross(t.v[q[1]] - t.v[q[0]], t.v[q[2]] - t.v[q[0]]); for (int i : q) vn[i] = vn[i] + m; }
        std::vector<float> z(W * H, -1e9f); std::vector<unsigned char> px(3 * W * H); for (int i = 0; i < W * H; ++i) { px[3 * i] = 236; px[3 * i + 1] = 240; px[3 * i + 2] = 245; }
        const V3 light = unit(r * -0.45 + u * 0.55 + n * 0.75);
        for (const auto &q : t.t) {
            double x[3], y[3], d[3]; V3 m = cross(t.v[q[1]] - t.v[q[0]], t.v[q[2]] - t.v[q[0]]); const double ml = norm(m); if (!(ml > 0)) continue; m = m * (1 / ml);
            for (int i = 0; i < 3; ++i) { const V3 &p = t.v[q[i]]; x[i] = (dot(p, r) - u0) * k; y[i] = (v1 - dot(p, u)) * k; d[i] = dot(p, n); }
            const double D = (y[1] - y[2]) * (x[0] - x[2]) + (x[2] - x[1]) * (y[0] - y[2]); if (std::fabs(D) < 1e-9) continue;
            const int x0 = std::max(0, int(std::floor(std::min({x[0], x[1], x[2]})))), x1 = std::min(W - 1, int(std::ceil(std::max({x[0], x[1], x[2]})))), y0 = std::max(0, int(std::floor(std::min({y[0], y[1], y[2]})))), y1 = std::min(H - 1, int(std::ceil(std::max({y[0], y[1], y[2]}))));
            for (int j = y0; j <= y1; ++j) for (int i = x0; i <= x1; ++i) {
                const double a = ((y[1] - y[2]) * (i - x[2]) + (x[2] - x[1]) * (j - y[2])) / D, b = ((y[2] - y[0]) * (i - x[2]) + (x[0] - x[2]) * (j - y[2])) / D, e = 1 - a - b;
                if (a < -1e-6 || b < -1e-6 || e < -1e-6) continue; const float h = float(a * d[0] + b * d[1] + e * d[2]); if (h > cut || h <= z[j * W + i]) continue; z[j * W + i] = h;
                V3 g = unit(vn[q[0]] * a + vn[q[1]] * b + vn[q[2]] * e); if (level == 0 || dot(g, m) < 0.8) g = m; if (dot(g, n) < 0) g = g * -1;
                if (cut < 1e8 && dot(m, n) < 0) { px[3 * (j * W + i)] = 150; px[3 * (j * W + i) + 1] = 158; px[3 * (j * W + i) + 2] = 172; continue; }  // cut material
                const double sh = 0.4 + 0.6 * std::max(0.0, dot(g, light)); px[3 * (j * W + i)] = (unsigned char)(112 * sh); px[3 * (j * W + i) + 1] = px[3 * (j * W + i) + 2] = (unsigned char)(205 * sh);
            }
        }
        std::ofstream o(out, std::ios::binary); o.write(reinterpret_cast<char *>(px.data()), px.size()); o.write(reinterpret_cast<char *>(z.data()), 4 * z.size());
    }
    return 0;
}
static int cuts(const char *jobs) {
    std::ifstream in(jobs); std::string l;
    while (std::getline(in, l)) {
        std::istringstream s(l); std::string cage, out; int level, id; double x; s >> cage >> level >> x >> id >> out;
        int own; const Cage c = read_cage(cage, own); const V3 at = on_surface(c, level)[id]; std::vector<double> o{at[0], at[1], at[2]}; const Triangles t = surface(c, level);
        for (const auto &q : t.t) {
            double h[4]; int n = 0;
            for (int i = 0; i < 3 && n < 4; ++i) { const V3 &p = t.v[q[i]], &r = t.v[q[(i + 1) % 3]]; if ((p[0] < x) != (r[0] < x)) { const double k = (x - p[0]) / (r[0] - p[0]); h[n++] = p[1] + (r[1] - p[1]) * k; h[n++] = p[2] + (r[2] - p[2]) * k; } }
            if (n == 4) o.insert(o.end(), h, h + 4);
        }
        std::ofstream f(out, std::ios::binary); f.write(reinterpret_cast<const char *>(o.data()), 8 * o.size());
    }
    return 0;
}
int main(int n, char **a) {
    if (n == 4 && !std::strcmp(a[1], "replay")) return replay(a[2], a[3]);
    if (n == 3 && !std::strcmp(a[1], "draw")) return draw(a[2]);
    if (n == 3 && !std::strcmp(a[1], "cut")) return cuts(a[2]);
    std::cerr << "points replay film.txt folder | draw jobs.txt\n"; return 2;
}
