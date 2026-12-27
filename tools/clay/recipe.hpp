// The steps of a part as the app's own replay lines (docs/CLAY.md), solved with the app's own cage code: what is written
// here is exactly what the app then builds.
#pragma once
#include "fit.hpp"

namespace rec {
using namespace clay; using namespace fit;

struct Recipe {
    std::ofstream o; std::string part;
    explicit Recipe(const std::string &file) : o(file) {}
    void line(const std::string &s) { o << s << "\n"; }
    void say(const std::string &ar, const std::string &en) { line("say " + ar + "|" + en); }
};

inline std::string num(double x) { char s[32]; std::snprintf(s, sizeof s, "%.4f", x); std::string r = s; while (r.back() == '0') r.pop_back(); if (r.back() == '.') r.pop_back(); return r == "-0" ? "0" : r; }

/** The cage's points typed to their places, station by station along x, [n] steps in all; with both sides on only y <= 0
 *  is typed and the other side follows. The cage itself takes the typed (rounded) numbers. */
inline void put(Recipe &r, Cage &c, const Cage &to, int n, bool both) {
    std::vector<int> id;
    for (int i = 0; i < int(to.v.size()); ++i) if (!both || to.v[i][1] <= 1e-9) id.push_back(i);
    std::stable_sort(id.begin(), id.end(), [&](int a, int b) { return to.v[a][0] < to.v[b][0]; });
    const std::vector<int> tw = twins(to.v);
    for (int s = 0; s < n; ++s) {
        std::string l = "clay put";
        for (std::size_t q = id.size() * s / n; q < id.size() * (s + 1) / n; ++q) {
            const int i = id[q]; V3 p;
            for (int d = 0; d < 3; ++d) p[d] = std::stod(num(to.v[i][d]));
            l += " " + std::to_string(i) + " " + num(p[0]) + " " + num(p[1]) + " " + num(p[2]);
            c.v[i] = p;
            if (both && p[1] < 0) { if (tw[i] < 0) { std::cerr << "no twin\n"; std::exit(1); } V3 m = p; m[1] = -m[1]; c.v[tw[i]] = m; }
        }
        if (l != "clay put") r.line(l);
    }
}

/** One body in the Clay tool, step by step: each call writes the line and does to the cage what the app's own code does
 *  (both sides off). */
struct Shaping {
    Recipe &r; Cage c; int nf = 0;
    /** A cylinder of [n] sides and [k] rings along x or z in a new box, stretched to [size] round [mid]. */
    Shaping(Recipe &r_, int axis, int n, int k, const V3 &size, const V3 &mid) : r(r_) {
        const double base[2][3] = {{0, 220, 20}, {20, 220, 0}}, ax[2][3] = {{60, 0, 0}, {0, 0, 60}}, rad[2][3] = {{0, 20, 0}, {20, 0, 0}};
        const int a = axis == 0 ? 0 : 1;
        r.line(a ? "box 40 40 60" : "box 60 40 40");
        r.line("clay start last round " + std::to_string(n) + " " + std::to_string(k));
        r.line("clay both off"); r.line("clay all");
        c = cylinder(base[a], ax[a], rad[a], n, k);
        for (int d = 0; d < 3; ++d) { sized(d, size[d]); at(d, mid[d]); }
    }
    std::pair<double, double> span(int d) const { double lo = 1e300, hi = -1e300; for (const V3 &p : c.v) { lo = std::min(lo, p[d]); hi = std::max(hi, p[d]); } return {lo, hi}; }
    void sized(int d, double v) { v = std::stod(num(v)); const auto [lo, hi] = span(d); const double m = (lo + hi) / 2, k = v / (hi - lo); r.line("clay size " + std::string(1, "xyz"[d]) + " " + num(v)); for (V3 &p : c.v) p[d] = m + (p[d] - m) * k; }
    void at(int d, double v) { v = std::stod(num(v)); const auto [lo, hi] = span(d); const double m = v - (lo + hi) / 2; r.line("clay at " + std::string(1, "xyz"[d]) + " " + num(v)); for (V3 &p : c.v) p[d] += m; }
    void turn(int d, double deg) {
        deg = std::stod(num(deg)); r.line("clay turn " + std::string(1, "xyz"[d]) + " " + num(deg));
        V3 m; for (int e = 0; e < 3; ++e) { const auto [lo, hi] = span(e); m[e] = (lo + hi) / 2; }
        const double k = std::cos(deg / 180 * std::acos(-1.0)), s = std::sin(deg / 180 * std::acos(-1.0)); const int e = (d + 1) % 3, f = (d + 2) % 3;
        for (V3 &p : c.v) { const V3 q = p - m; p[e] = m[e] + q[e] * k - q[f] * s; p[f] = m[f] + q[e] * s + q[f] * k; }
    }
    static void save(const Cage &c, int smooth, const std::string &name) {
        if (keep().empty()) return;
        std::ofstream o(keep() + "/" + name + ".txt"); const clay::Triangles t = clay::surface(c, smooth); char l[300];
        for (const auto &q : t.t) { const V3 &a = t.v[q[0]], &b = t.v[q[1]], &d = t.v[q[2]]; std::snprintf(l, sizeof l, "%.5f %.5f %.5f %.5f %.5f %.5f %.5f %.5f %.5f\n", a[0], a[1], a[2], b[0], b[1], b[2], d[0], d[1], d[2]); o << l; }
    }
    static std::string list(const std::vector<int> &v) { std::string s; for (int i : v) s += " " + std::to_string(i); return s; }
    void faces(const std::vector<int> &f) { r.line("clay faces" + list(f)); }
    void bevel(const std::vector<int> &f, double h, double o) { h = std::stod(num(h)); o = std::stod(num(o)); r.line("clay bevel " + num(h) + " " + num(o)); c = clay::extrude(c, f, h); if (o != 0) c = clay::outline(c, f, o); }
    void extrude(const std::vector<int> &f, double v) { v = std::stod(num(v)); r.line("clay extrude " + num(v)); c = clay::extrude(c, f, v); }
    void inset(const std::vector<int> &f, double v) { v = std::stod(num(v)); r.line("clay inset " + num(v)); c = clay::inset(c, f, v); }
    void bridge(const std::vector<int> &f) { r.line("clay bridge"); c = clay::bridge(c, f); }
    void crease(const std::vector<int> &e, double k = 10) { r.line("clay edges" + list(e)); r.line("clay crease " + num(k)); c = set_crease(c, e, k); }
    void points(const std::map<int, V3> &to) {
        std::string l = "clay put";
        for (const auto &[i, q] : to) { V3 p; for (int d = 0; d < 3; ++d) p[d] = std::stod(num(q[d])); l += " " + std::to_string(i) + " " + num(p[0]) + " " + num(p[1]) + " " + num(p[2]); c.v[i] = p; }
        r.line(l);
    }
    /** Where the finished bodies are kept too, nine numbers a triangle, to be measured and looked at. */
    static std::string &keep() { static std::string s; return s; }
    void done(int smooth, const std::string &name) { save(c, smooth, name); r.line("clay smooth " + std::to_string(smooth)); r.line("clay apply"); r.line("name last " + name); }
};
} // namespace rec
