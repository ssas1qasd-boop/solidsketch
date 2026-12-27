// Which body to begin the hull from: a box, a ball or a cylinder of the hull's length, width and height, each with about the
// same number of cage points, shaped by the same fitter with the same settings, its middle line a sharp edge.
// start <parts folder>
#include "recipe.hpp"
#include <cstdio>
using namespace rec; using namespace fit;
struct Box { double b[6] = {1e300, 1e300, 1e300, -1e300, -1e300, -1e300}; };
static Box bounds(const std::vector<Tri> &t) { Box q; for (const auto &x : t) for (const auto &p : x) for (int d = 0; d < 3; ++d) { q.b[d] = std::min(q.b[d], p[d]); q.b[3 + d] = std::max(q.b[3 + d], p[d]); } return q; }
int main(int, char **v) {
    const std::vector<Tri> t = read(std::string(v[1]) + "/hull.txt"); const Tree tgt(t); Box q = bounds(t); q.b[4] = std::max(q.b[4], -q.b[1]); q.b[1] = -q.b[4];
    const auto to = [&](Cage c) { for (int d = 0; d < 3; ++d) { double lo = 1e300, hi = -1e300; for (const V3 &p : c.v) { lo = std::min(lo, p[d]); hi = std::max(hi, p[d]); } for (V3 &p : c.v) p[d] = (p[d] - lo) / (hi - lo) * (q.b[3 + d] - q.b[d]) + q.b[d]; } for (V3 &p : c.v) if (std::fabs(p[1]) < 1e-9) p[1] = 0; return c; };
    const double u[6] = {-1, -1, -1, 1, 1, 1}; const double o[3] = {-1, 0, 0}, z[3] = {2, 0, 0}, x[3] = {0, 1, 0};
    const std::vector<std::pair<std::string, Cage>> all{{"box", to(clay::box(u, 10, 8, 4))}, {"ball", to(ball(u, 8))}, {"cylinder", to(clay::cylinder(o, z, x, 24, 15))}};
    for (auto [n, c] : all) {
        std::vector<int> rim; const double m = (q.b[2] + q.b[5]) / 2;
        for (const auto &f : c.f) for (std::size_t k = 0; k < f.size(); ++k) { const int a = f[k], w = f[(k + 1) % f.size()]; if (a < w && std::fabs(c.v[a][2] - m) < 1e-3 && std::fabs(c.v[w][2] - m) < 1e-3) { rim.push_back(a); rim.push_back(w); } }
        std::printf("%s: %zu points, %zu faces, %zu edges on the middle line\n  start:   %s\n", n.c_str(), c.v.size(), c.f.size(), rim.size() / 2, say(c, tgt).c_str());
        c = set_crease(c, rim, 10); Plan p; p.mirror = true; onto(c, tgt, p); std::printf("  shaped:  %s\n", say(c, tgt).c_str());
        c = divide_smooth(c); p.rounds = 25; p.even0 = 1; p.even = 0.003; p.push = 0.02; p.hold = 0.05; p.level = 1; p.gap = 1.5; onto(c, tgt, p); std::printf("  divided: %s\n", say(c, tgt, 2).c_str()); std::fflush(stdout);
    }
}
