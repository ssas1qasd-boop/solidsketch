// The bodies for the results page: joined corners, thin enough to look at on a phone, and at each corner how far the drawing is.
// tint <clay bodies> <drawing set's bodies> <out.bin>: per body name length, name, points, triangles, then x y z (1/100 mm,
// int16) and distance (micrometres, uint16) per point, then three uint32 per triangle.
#include "fit.hpp"
#include <cstdint>
#include <cstdio>
#include <filesystem>
#include <set>
using namespace fit;
int main(int, char **v) {
    const std::string A = v[1], B = v[2]; std::ofstream o(v[3], std::ios::binary); const auto w = [&](auto x) { o.write(reinterpret_cast<const char *>(&x), sizeof x); };
    std::vector<Tri> extra = read(B + "/duct.txt"); { auto l = read(B + "/intake.txt"); extra.insert(extra.end(), l.begin(), l.end()); }
    const auto flip = [](std::vector<Tri> t) { for (auto &x : t) { for (auto &p : x) p[1] = -p[1]; std::swap(x[1], x[2]); } return t; };
    std::set<std::string> names; for (const auto &e : std::filesystem::directory_iterator(A)) if (const auto k = e.path().stem().string(); e.path().extension() == ".txt" && k != "holes" && k != "measure") names.insert(e.path().stem().string());
    std::size_t all = 0;
    for (const auto &n : names) {
        const std::vector<Tri> t = read(A + "/" + n + ".txt"); if (t.empty()) continue;
        const bool two = n == "nacelle2" || n == "lining2"; const std::string b = n.rfind("lining", 0) == 0 ? "intake" : two ? "nacelle" : n;
        std::vector<Tri> d = read(B + "/" + b + ".txt"); if (two) d = flip(d);
        if (n.rfind("nacelle", 0) == 0 || n.rfind("lining", 0) == 0 || n == "hull") { auto e = two ? flip(extra) : extra; d.insert(d.end(), e.begin(), e.end()); if (n == "hull") { e = flip(extra); d.insert(d.end(), e.begin(), e.end()); } }
        const std::string pf = A + "/plain/" + n + ".txt"; const std::vector<Tri> was = std::filesystem::exists(pf) ? read(pf) : std::vector<Tri>{}; const Tree u(was.empty() ? t : was);  // the body before its openings: a point off it is a wall or floor of one, 65535 = nothing to compare
        const Tree g(d); const double cell = n.rfind("pod", 0) == 0 ? 0.9 : n.rfind("ring", 0) == 0 ? 0.35 : n.rfind("well", 0) == 0 ? 0.6 : 0.02;
        std::map<std::array<long, 3>, std::uint32_t> id; std::vector<V3> p; std::vector<std::array<std::uint32_t, 3>> f;
        for (const Tri &x : t) { std::array<std::uint32_t, 3> q; for (int k = 0; k < 3; ++k) { std::array<long, 3> c; for (int e = 0; e < 3; ++e) c[e] = std::lround(x[k][e] / cell); const auto [it, fresh] = id.insert({c, std::uint32_t(p.size())}); if (fresh) p.push_back(x[k]); q[k] = it->second; } if (q[0] != q[1] && q[1] != q[2] && q[0] != q[2]) f.push_back(q); }
        w(std::uint32_t(n.size())); o.write(n.data(), n.size()); w(std::uint32_t(p.size())); w(std::uint32_t(f.size()));
        for (const V3 &q : p) { for (int e = 0; e < 3; ++e) w(std::int16_t(std::lround(q[e] * 100))); w(std::uint16_t(!was.empty() && u.near(q).d > .01 ? 65535 : std::min(65534.0, 1000 * g.near(q).d))); }
        for (const auto &q : f) for (auto i : q) w(i);
        all += f.size();
    }
    std::printf("%zu bodies, %zu triangles\n", names.size(), all);
}
