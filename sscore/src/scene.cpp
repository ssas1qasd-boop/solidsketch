// Scene tools (owner 2026-12-26, the hovering spacecraft): smooth body, tubes, field line strokes, mountains pulled from
// drawn ridge lines, and panel grooves
// on a curved surface.
#include "manifold_bridge.hpp"
#include "mesh_handle.hpp"
#include "sscore.h"

#include <algorithm>
#include <cmath>
#include <cstdint>
#include <cstdio>
#include <exception>
#include <vector>

#include <manifold/polygon.h>

namespace {
using manifold::Manifold;
using manifold::MeshGL64;
using V = manifold::vec3;
constexpr double kPi = 3.14159265358979323846;

void put(char *err, int cap, const char *s) { if (err && cap > 0) std::snprintf(err, static_cast<std::size_t>(cap), "%s", s); }
double dot(const V &a, const V &b) { return a.x * b.x + a.y * b.y + a.z * b.z; }
V cross(const V &a, const V &b) { return {a.y * b.z - a.z * b.y, a.z * b.x - a.x * b.z, a.x * b.y - a.y * b.x}; }
double len(const V &a) { return std::sqrt(dot(a, a)); }
V unit(const V &a) { const double l = len(a); return l > 0 ? a / l : V{0, 0, 0}; }
V across(const V &n) { return unit(cross(n, std::fabs(n.z) < 0.9 ? V{0, 0, 1} : V{1, 0, 0})); }

std::vector<V> points(const double *p, int n, bool closed = false) {
    std::vector<V> out;
    for (int i = 0; i < n; ++i) {
        const V q{p[3 * i], p[3 * i + 1], p[3 * i + 2]};
        if (out.empty() || len(q - out.back()) > 1e-7) out.push_back(q);
    }
    while (closed && out.size() > 1 && len(out.front() - out.back()) < 1e-7) out.pop_back();
    return out;
}

// the polyline with points at most `step` apart
std::vector<V> dense(const std::vector<V> &p, double step, bool closed) {
    std::vector<V> out;
    const std::size_t n = p.size(), segs = closed ? n : n - 1;
    for (std::size_t i = 0; i < segs; ++i) {
        const V &a = p[i], &b = p[(i + 1) % n];
        const int k = std::max(1, static_cast<int>(std::ceil(len(b - a) / step)));
        for (int j = 0; j < k; ++j) out.push_back(a + (b - a) * (static_cast<double>(j) / k));
    }
    if (!closed) out.push_back(p.back());
    return out;
}

// the stroke resampled to n points evenly by length and smoothed (its ends stay)
std::vector<V> even(const std::vector<V> &p, int n, int smooth) {
    std::vector<double> at{0};
    for (std::size_t i = 1; i < p.size(); ++i) at.push_back(at.back() + len(p[i] - p[i - 1]));
    std::vector<V> out;
    std::size_t s = 0;
    for (int k = 0; k < n; ++k) {
        const double d = at.back() * k / (n - 1);
        while (s + 2 < at.size() && at[s + 1] < d) ++s;
        const double f = at[s + 1] > at[s] ? std::min(1.0, (d - at[s]) / (at[s + 1] - at[s])) : 0;
        out.push_back(p[s] + (p[s + 1] - p[s]) * f);
    }
    for (int r = 0; r < smooth; ++r) {
        std::vector<V> q = out;
        for (int k = 1; k + 1 < n; ++k) q[k] = out[k] * 0.5 + (out[k - 1] + out[k + 1]) * 0.25;
        out = q;
    }
    return out;
}

Manifold made(const std::vector<double> &pos, const std::vector<std::uint64_t> &tri) {
    MeshGL64 g;
    g.numProp = 3;
    g.vertProperties = pos;
    g.triVerts = tri;
    return Manifold(g);
}

// a round tube along P (radius R[i] at P[i]); closed: a ring. The section keeps its turn along the path.
Manifold tube(const std::vector<V> &P, const std::vector<double> &R, int sides, bool closed) {
    const int n = static_cast<int>(P.size());
    auto at = [&](int i) { return closed ? P[(i + n) % n] : P[std::max(0, std::min(n - 1, i))]; };
    std::vector<V> T(n), U(n);
    for (int i = 0; i < n; ++i) {
        T[i] = unit(unit(at(i + 1) - at(i)) + unit(at(i) - at(i - 1)));
        if (len(T[i]) < 0.5) T[i] = unit(at(i + 1) - at(i - 1));
    }
    U[0] = across(T[0]);
    for (int i = 1; i < n; ++i) { const V u = U[i - 1] - T[i] * dot(U[i - 1], T[i]); U[i] = len(u) > 1e-6 ? unit(u) : across(T[i]); }
    double turn = 0;  // a closed path: the turn left at the end is spread over the ring
    if (closed) {
        const V u = unit(U[n - 1] - T[0] * dot(U[n - 1], T[0]));
        turn = std::atan2(dot(cross(u, U[0]), T[0]), dot(u, U[0]));
    }
    std::vector<double> pos;
    std::vector<std::uint64_t> tri;
    auto add = [&](const V &q) { pos.push_back(q.x); pos.push_back(q.y); pos.push_back(q.z); };
    for (int i = 0; i < n; ++i) {
        const V w = cross(T[i], U[i]);
        for (int j = 0; j < sides; ++j) {
            const double a = 2 * kPi * j / sides + turn * i / n;
            add(P[i] + (U[i] * std::cos(a) + w * std::sin(a)) * R[i]);
        }
    }
    auto t3 = [&](int a, int b, int c) { tri.push_back(a); tri.push_back(b); tri.push_back(c); };
    for (int i = 0; i < (closed ? n : n - 1); ++i)
        for (int j = 0; j < sides; ++j) {
            const int k = (i + 1) % n, l = (j + 1) % sides;
            t3(i * sides + j, i * sides + l, k * sides + l);
            t3(i * sides + j, k * sides + l, k * sides + j);
        }
    if (!closed) {
        add(P[0]); add(P[n - 1]);
        for (int j = 0; j < sides; ++j) {
            const int l = (j + 1) % sides;
            t3(n * sides, l, j);
            t3(n * sides + 1, (n - 1) * sides + j, (n - 1) * sides + l);
        }
    }
    return made(pos, tri);
}

Manifold cone(const V &tip, const V &dir, double r, double h) {
    const V d = unit(dir);
    return tube({tip - d * h, tip}, {r, r * 0.02}, 10, false);
}

bool good(const Manifold &m) { return m.Status() == Manifold::Error::NoError && m.Volume() > 1e-12; }

ss_mesh *result(const Manifold &m, char *err, int cap) {
    if (!good(m)) { put(err, cap, "Operation produced invalid geometry"); return nullptr; }
    return new ss_mesh{ss::from_manifold(m)};
}

// the nearest point of triangle abc to p (Ericson)
V nearest(const V &p, const V &a, const V &b, const V &c) {
    const V ab = b - a, ac = c - a, ap = p - a;
    const double d1 = dot(ab, ap), d2 = dot(ac, ap);
    if (d1 <= 0 && d2 <= 0) return a;
    const V bp = p - b;
    const double d3 = dot(ab, bp), d4 = dot(ac, bp);
    if (d3 >= 0 && d4 <= d3) return b;
    const double vc = d1 * d4 - d3 * d2;
    if (vc <= 0 && d1 >= 0 && d3 <= 0) return a + ab * (d1 / (d1 - d3));
    const V cp = p - c;
    const double d5 = dot(ab, cp), d6 = dot(ac, cp);
    if (d6 >= 0 && d5 <= d6) return c;
    const double vb = d5 * d2 - d1 * d6;
    if (vb <= 0 && d2 >= 0 && d6 <= 0) return a + ac * (d2 / (d2 - d6));
    const double va = d3 * d6 - d5 * d4;
    if (va <= 0 && d4 - d3 >= 0 && d5 - d6 >= 0) return b + (c - b) * ((d4 - d3) / ((d4 - d3) + (d5 - d6)));
    const double k = 1 / (va + vb + vc);
    return a + ab * (vb * k) + ac * (vc * k);
}

V vert(const MeshGL64 &g, std::uint64_t i) { const double *p = &g.vertProperties[i * g.numProp]; return {p[0], p[1], p[2]}; }

V onto(const MeshGL64 &g, const V &p) {
    V best = p;
    double bd = 1e300;
    for (std::size_t t = 0; t < g.triVerts.size(); t += 3) {
        const V q = nearest(p, vert(g, g.triVerts[t]), vert(g, g.triVerts[t + 1]), vert(g, g.triVerts[t + 2]));
        const double d = dot(q - p, q - p);
        if (d < bd) { bd = d; best = q; }
    }
    return best;
}

// The same for many points close to each other: far triangles are left out by their own ball, starting from the last hit.
struct Surface {
    const MeshGL64 &g;
    std::vector<V> c;
    std::vector<double> r;
    std::size_t last = 0;
    explicit Surface(const MeshGL64 &m) : g(m), c(m.triVerts.size() / 3), r(c.size()) {
        for (std::size_t t = 0; t < c.size(); ++t) {
            const V a = vert(g, g.triVerts[3 * t]), b = vert(g, g.triVerts[3 * t + 1]), d = vert(g, g.triVerts[3 * t + 2]);
            c[t] = (a + b + d) * (1.0 / 3);
            r[t] = std::max({len(a - c[t]), len(b - c[t]), len(d - c[t])});
        }
    }
    V hit(const V &p, std::size_t t) const { return nearest(p, vert(g, g.triVerts[3 * t]), vert(g, g.triVerts[3 * t + 1]), vert(g, g.triVerts[3 * t + 2])); }
    V onto(const V &p, V &normal) {
        V best = hit(p, last);
        double bd = len(best - p);
        for (std::size_t t = 0; t < c.size(); ++t) {
            const V u = c[t] - p;
            const double reach = bd + r[t];
            if (dot(u, u) >= reach * reach) continue;
            const V q = hit(p, t);
            const double d = len(q - p);
            if (d < bd) { bd = d; best = q; last = t; }
        }
        normal = unit(cross(vert(g, g.triVerts[3 * last + 1]) - vert(g, g.triVerts[3 * last]), vert(g, g.triVerts[3 * last + 2]) - vert(g, g.triVerts[3 * last])));
        return best;
    }
};

// smooth value noise, 0..1, the same on every device
double hash2(int x, int y, unsigned seed) {
    std::uint32_t h = static_cast<std::uint32_t>(x) * 374761393u + static_cast<std::uint32_t>(y) * 668265263u + seed * 2246822519u;
    h = (h ^ (h >> 13)) * 1274126177u;
    return ((h ^ (h >> 16)) & 0xffffffu) / 16777215.0;
}
double noise(double x, double y, unsigned seed) {
    const double fx = std::floor(x), fy = std::floor(y);
    const int ix = static_cast<int>(fx), iy = static_cast<int>(fy);
    double u = x - fx, v = y - fy;
    u = u * u * (3 - 2 * u); v = v * v * (3 - 2 * v);
    const double a = hash2(ix, iy, seed), b = hash2(ix + 1, iy, seed), c = hash2(ix, iy + 1, seed), d = hash2(ix + 1, iy + 1, seed);
    return (a + (b - a) * u) * (1 - v) + (c + (d - c) * u) * v;
}
double ridged(double x, double y, unsigned seed, int octaves = 4) {  // -1..1, creased
    double s = 0, amp = 1, sum = 0;
    for (int o = 0; o < octaves; ++o) {
        s += amp * (1 - 2 * std::fabs(2 * noise(x, y, seed + static_cast<unsigned>(o)) - 1));
        sum += amp; amp *= 0.5; x *= 2.03; y *= 2.03;
    }
    return s / sum;
}
}  // namespace

extern "C" ss_mesh *ss_mesh_smooth(const ss_mesh *m, double amount, int level, char *err, int err_cap) {
    if (!m) { put(err, err_cap, "Tap a body first"); return nullptr; }
    try {
        const double a = std::max(0.0, std::min(1.0, amount));
        const int k = 1 << std::max(1, std::min(4, level));
        const Manifold body = ss::to_manifold(m->mesh);
        if (static_cast<double>(body.NumTri()) * k * k > 400000) { put(err, err_cap, "Too many triangles - use a lower level"); return nullptr; }
        MeshGL64 g = body.Refine(k).GetMeshGL64();
        // the refined body's points averaged over their neighbours, then mixed by `amount`
        const std::size_t n = g.NumVert(), np = g.numProp;
        std::vector<std::uint64_t> id(n);
        for (std::size_t i = 0; i < n; ++i) id[i] = i;
        for (std::size_t i = 0; i < g.mergeFromVert.size(); ++i) id[g.mergeFromVert[i]] = g.mergeToVert[i];
        std::vector<V> p(n), start;
        for (std::size_t i = 0; i < n; ++i) p[i] = vert(g, i);
        start = p;
        std::vector<V> sum(n);
        std::vector<int> deg(n);
        for (int it = 0; it < k * k / 6 + 1; ++it) {
            std::fill(sum.begin(), sum.end(), V{0, 0, 0});
            std::fill(deg.begin(), deg.end(), 0);
            for (std::size_t t = 0; t < g.triVerts.size(); t += 3)
                for (int e = 0; e < 3; ++e) {
                    const std::uint64_t u = id[g.triVerts[t + e]], v = id[g.triVerts[t + (e + 1) % 3]];
                    sum[u] += p[v]; ++deg[u];
                }
            for (std::size_t i = 0; i < n; ++i) if (id[i] == i && deg[i]) p[i] = p[i] + (sum[i] / static_cast<double>(deg[i]) - p[i]) * 0.5;
        }
        for (std::size_t i = 0; i < n; ++i) {
            const V q = start[i] + (p[id[i]] - start[i]) * a;
            for (int d = 0; d < 3; ++d) g.vertProperties[i * np + d] = q[d];
        }
        return result(Manifold(g), err, err_cap);
    } catch (const std::exception &e) { put(err, err_cap, e.what()); return nullptr; }
}

extern "C" ss_mesh *ss_field_line(const double *pts, int n, double r, int companions, double spread, const double side[3],
                                  const double *arrows, int arrow_count, char *err, int err_cap) {
    if (!pts || n < 2 || !(r > 0)) { put(err, err_cap, "Draw a line first"); return nullptr; }
    try {
        const std::vector<V> in = points(pts, n);
        if (in.size() < 2) { put(err, err_cap, "Draw a line first"); return nullptr; }
        const int N = 40;
        const std::vector<V> c = even(in, N, 4);
        double L = 0;
        for (int i = 1; i < N; ++i) L += len(c[i] - c[i - 1]);
        V s = side ? unit(V{side[0], side[1], side[2]}) : V{0, 0, 0};
        std::vector<Manifold> parts;
        std::vector<double> R(N);
        // it comes up over its first twelfth (the light starts softly on the body it is drawn from) and runs out over its last third
        const auto thin = [](double x) { return (1 - 0.35 * x) * std::min(1.0, 0.05 + 0.95 * (1 - x) / 0.3) * std::min(1.0, 0.15 + 0.85 * x / 0.08); };
        for (int i = 0; i < N; ++i) R[i] = r * thin(double(i) / (N - 1));
        parts.push_back(tube(c, R, 10, false));
        for (int k = 0; k < companions; ++k) {
            // threads either side of the main line, close at the start and fanning out along it
            const double off = spread * (k / 2 + 1) / std::max(1, (companions + 1) / 2) * (k % 2 ? -1 : 1);
            const double clear = (1.6 + 0.8 * (k / 2)) * r * (k % 2 ? -1 : 1);  // the threads start beside each other, not inside the main line
            std::vector<V> q(N);
            for (int i = 0; i < N; ++i) {
                const V t = unit(c[std::min(N - 1, i + 1)] - c[std::max(0, i - 1)]);
                V w = cross(t, s);
                w = len(w) > 1e-6 ? unit(w) : across(t);
                q[i] = c[i] + w * (clear + off * (0.12 + 0.88 * std::pow(double(i) / (N - 1), 1.4)));
            }
            for (int i = 0; i < N; ++i) R[i] = (k % 3 ? 0.2 : 0.32) * r * thin(double(i) / (N - 1));
            parts.push_back(tube(q, R, 6, false));
        }
        for (int k = 0; k < arrow_count; ++k) {
            const double f = std::max(0.0, std::min(1.0, arrows[k])) * (N - 1);
            const int i = std::min(N - 2, static_cast<int>(f));
            const V d = unit(c[i + 1] - c[i]);
            const double h = std::min(0.12 * L, 13 * r);
            parts.push_back(cone(c[i] + (c[i + 1] - c[i]) * (f - i) + d * (h / 2), d, 0.36 * h, h));
        }
        return result(Manifold::BatchBoolean(parts, manifold::OpType::Add), err, err_cap);
    } catch (const std::exception &e) { put(err, err_cap, e.what()); return nullptr; }
}

extern "C" ss_mesh *ss_terrain(const double corner[3], const double u[3], const double v[3], int nu, int nv, double thick,
                               const double *pts, const int *counts, const double *slope, int k, double rough, unsigned seed,
                               char *err, int err_cap) {
    if (!corner || !u || !v || nu < 2 || nv < 2 || nu > 400 || nv > 400 || !(thick > 0) || (k > 0 && (!pts || !counts || !slope))) {
        put(err, err_cap, "Draw a ridge on the ground first");
        return nullptr;
    }
    try {
        const V O{corner[0], corner[1], corner[2]}, Uv{u[0], u[1], u[2]}, Vv{v[0], v[1], v[2]};
        const double lu = len(Uv), lv = len(Vv);
        const V eu = unit(Uv), ev = unit(Vv), up = unit(cross(eu, ev));
        if (len(up) < 0.5) { put(err, err_cap, "The ground needs two directions"); return nullptr; }
        struct Pt { double x, y, h; };
        std::vector<std::vector<Pt>> ridge;
        double big = 0;
        for (int i = 0, a = 0; i < k; a += counts[i++]) {
            ridge.emplace_back();
            for (int j = 0; j < counts[i]; ++j) {
                const V q = V{pts[3 * (a + j)], pts[3 * (a + j) + 1], pts[3 * (a + j) + 2]} - O;
                ridge.back().push_back({dot(q, eu), dot(q, ev), std::max(0.0, dot(q, up))});
                big = std::max(big, ridge.back().back().h);
            }
        }
        const double cell = 0.16 * std::min(lu, lv);
        std::vector<std::vector<double>> at(static_cast<std::size_t>(k));  // the length along each crest
        for (int i = 0; i < k; ++i)
            for (std::size_t j = 0; j < ridge[i].size(); ++j)
                at[i].push_back(j ? at[i][j - 1] + std::hypot(ridge[i][j].x - ridge[i][j - 1].x, ridge[i][j].y - ridge[i][j - 1].y) : 0);
        auto height = [&](double x, double y) {
            double h = 0, near = 1;  // near: 0 on a crest line, 1 away from all of them
            for (int i = 0; i < k; ++i) {
                const std::vector<Pt> &r = ridge[i];
                for (std::size_t j = 0; j < r.size(); ++j) {
                    if (j + 1 == r.size() && r.size() > 1) break;
                    const Pt &a = r[j], &b = r[std::min(j + 1, r.size() - 1)];
                    const double dx = b.x - a.x, dy = b.y - a.y, q = dx * dx + dy * dy;
                    const double t = q > 0 ? std::max(0.0, std::min(1.0, ((x - a.x) * dx + (y - a.y) * dy) / q)) : 0;
                    const double d = std::hypot(x - a.x - t * dx, y - a.y - t * dy) / std::max(1e-6, slope[i]);
                    if (d >= 1) continue;
                    const double dr = std::sqrt(d * d + 0.0064) - 0.08;  // the crest is rounded, not a knife's edge
                    // water cuts gullies straight down a slope: they follow the place along the crest, or the angle round its ends
                    double s = at[i][j] + t * std::sqrt(q);
                    if (t <= 0 || t >= 1 || q <= 0) s += (t >= 1 ? 1 : -1) * 0.5 * slope[i] * std::atan2(y - (t >= 1 ? b.y : a.y), x - (t >= 1 ? b.x : a.x));
                    const double g = ridged(s / (0.5 * slope[i]) + 11.7 * i, 0.5 * d + 5.1 * ((x - a.x) * dy > (y - a.y) * dx), seed + 17u, 2) - 0.3;
                    h = std::max(h, (a.h + (b.h - a.h) * t) * std::pow(1 - dr, 1.35) * (1 + 0.45 * rough * g * std::min(1.0, 2.5 * d)));
                    near = std::min(near, d);
                }
            }
            const double nz = rough * ridged(x / cell + 7.3, y / cell + 3.1, seed, 3) * std::min(1.0, 3 * near);
            return std::max(0.0, h * (1 + 0.25 * nz) + 0.012 * big * std::max(0.0, nz));
        };
        const int a = nu + 1, b = nv + 1;
        std::vector<double> pos;
        std::vector<std::uint64_t> tri;
        auto put_at = [&](double x, double y, double z) { const V q = O + eu * x + ev * y + up * z; pos.push_back(q.x); pos.push_back(q.y); pos.push_back(q.z); };
        for (int j = 0; j < b; ++j)
            for (int i = 0; i < a; ++i) { const double x = lu * i / nu, y = lv * j / nv; put_at(x, y, height(x, y)); }
        // below: only the rim and one middle point, the flat underside needs no grid
        std::vector<int> rim;
        for (int i = 0; i < nu; ++i) rim.push_back(i);
        for (int j = 0; j < nv; ++j) rim.push_back(j * a + nu);
        for (int i = nu; i > 0; --i) rim.push_back(nv * a + i);
        for (int j = nv; j > 0; --j) rim.push_back(j * a);
        const int low = a * b, m = static_cast<int>(rim.size());
        for (int p : rim) put_at(lu * (p % a) / nu, lv * (p / a) / nv, -thick);
        put_at(lu / 2, lv / 2, -thick);
        auto quad = [&](int p, int q, int r, int s) { for (int z : {p, q, r, p, r, s}) tri.push_back(static_cast<std::uint64_t>(z)); };
        for (int j = 0; j < nv; ++j)
            for (int i = 0; i < nu; ++i) {
                const int p = j * a + i;
                quad(p, p + 1, p + a + 1, p + a);
            }
        for (int i = 0; i < m; ++i) {
            const int n = (i + 1) % m;
            quad(rim[i], low + i, low + n, rim[n]);
            for (int z : {low + n, low + i, low + m}) tri.push_back(static_cast<std::uint64_t>(z));
        }
        return result(made(pos, tri), err, err_cap);
    } catch (const std::exception &e) { put(err, err_cap, e.what()); return nullptr; }
}

extern "C" ss_mesh *ss_mesh_groove(const ss_mesh *m, const double *path, int n, int closed, double width, char *err, int err_cap) {
    if (!m || !path || n < 2 || !(width > 0)) { put(err, err_cap, "Draw a line on the body first"); return nullptr; }
    try {
        const Manifold body = ss::to_manifold(m->mesh);
        const MeshGL64 g = body.GetMeshGL64();
        std::vector<V> p = points(path, n, closed != 0);
        if (p.size() < (closed ? 3u : 2u)) { put(err, err_cap, "Draw a line on the body first"); return nullptr; }
        double L = 0;
        for (std::size_t i = 1; i < p.size(); ++i) L += len(p[i] - p[i - 1]);
        p = dense(p, std::max(L / 300, 1.5 * width), closed != 0);
        for (V &q : p) q = onto(g, q);
        std::vector<double> flat;
        for (const V &q : p) { flat.push_back(q.x); flat.push_back(q.y); flat.push_back(q.z); }
        p = points(flat.data(), static_cast<int>(p.size()), closed != 0);
        if (p.size() < (closed ? 3u : 2u)) { put(err, err_cap, "Draw a line on the body first"); return nullptr; }
        const Manifold cut = tube(p, std::vector<double>(p.size(), width / 2), 8, closed != 0);
        if (!good(cut)) { put(err, err_cap, "The line turns too sharply for this width"); return nullptr; }
        const Manifold out = body - cut;
        if (!(out.Volume() < body.Volume())) { put(err, err_cap, "The line does not touch the body"); return nullptr; }
        return result(out, err, err_cap);
    } catch (const std::exception &e) { put(err, err_cap, e.what()); return nullptr; }
}

// Surface lines (3ds Max "Draw On: Surface"): strokes laid on a body's surface as one body of thin lines, resting on it.
extern "C" ss_mesh *ss_surface_lines(const ss_mesh *m, const double *path, const int *counts, const double *width, int lines, char *err, int err_cap) {
    if (!m || !path || !counts || !width || lines < 1) { put(err, err_cap, "Draw a line on the body first"); return nullptr; }
    try {
        const MeshGL64 g = ss::to_manifold(m->mesh).GetMeshGL64();
        Surface on(g);
        std::vector<Manifold> all;
        for (int k = 0; k < lines; path += 3 * std::abs(counts[k]), ++k) {
            const bool closed = counts[k] < 0;  // a negative count: a closed line
            std::vector<V> p = points(path, std::abs(counts[k]), closed);
            if (!(width[k] > 0)) { put(err, err_cap, "The line needs a width"); return nullptr; }
            if (p.size() < (closed ? 3u : 2u)) continue;
            for (V &q : p) { V n; q = on.onto(q, n); q = q + n * (.3 * width[k]); }
            // corners closer than the width would fold the tube
            std::vector<V> q{p[0]};
            for (std::size_t i = 1; i < p.size(); ++i) if (len(p[i] - q.back()) > width[k]) q.push_back(p[i]);
            while (closed && q.size() > 3 && len(q.back() - q[0]) < width[k]) q.pop_back();
            if (q.size() < (closed ? 3u : 2u)) continue;
            const Manifold t = tube(q, std::vector<double>(q.size(), width[k] / 2), 6, closed);
            if (good(t)) all.push_back(t);
        }
        if (all.empty()) { put(err, err_cap, "Draw a longer line on the body"); return nullptr; }
        return result(Manifold::BatchBoolean(all, manifold::OpType::Add), err, err_cap);
    } catch (const std::exception &e) { put(err, err_cap, e.what()); return nullptr; }
}

// Clean lines: every patch of the surface with no bend sharper than `angle` degrees becomes one face, so the mesh lines
// inside it go and its edges stay. The shape itself does not change.
extern "C" ss_mesh *ss_mesh_clean(const ss_mesh *m, double angle, char *err, int err_cap) {
    if (!m || !(angle > 0) || angle > 60) { put(err, err_cap, "Pick an angle up to 60"); return nullptr; }
    try {
        const MeshGL64 g = ss::to_manifold(m->mesh).GetMeshGL64();
        const std::size_t nt = g.NumTri(), nv = g.NumVert();
        std::vector<double> P;
        std::vector<int> T(g.triVerts.begin(), g.triVerts.end());
        for (std::size_t i = 0; i < nv; ++i) for (int k = 0; k < 3; ++k) P.push_back(g.vertProperties[i * g.numProp + k]);
        std::vector<int> same(nv);
        for (std::size_t i = 0; i < nv; ++i) same[i] = static_cast<int>(i);
        for (std::size_t i = 0; i < g.mergeFromVert.size(); ++i) same[g.mergeFromVert[i]] = static_cast<int>(g.mergeToVert[i]);
        for (int &t : T) t = same[t];
        auto at = [&](int i) { return V{P[3 * i], P[3 * i + 1], P[3 * i + 2]}; };
        std::vector<V> N(nt);
        std::vector<int> root(nt);
        for (std::size_t t = 0; t < nt; ++t) { N[t] = unit(cross(at(T[3 * t + 1]) - at(T[3 * t]), at(T[3 * t + 2]) - at(T[3 * t]))); root[t] = static_cast<int>(t); }
        auto find = [&](int a) { while (root[a] != a) a = root[a] = root[root[a]]; return a; };
        std::vector<std::pair<std::uint64_t, int>> E;
        for (std::size_t i = 0; i < T.size(); ++i) {
            const std::size_t j = i % 3 == 2 ? i - 2 : i + 1;
            const std::uint64_t a = static_cast<std::uint64_t>(std::min(T[i], T[j])), b = static_cast<std::uint64_t>(std::max(T[i], T[j]));
            E.push_back({a * nv + b, static_cast<int>(i / 3)});
        }
        std::sort(E.begin(), E.end());
        const double c = std::cos(angle * kPi / 180);
        for (std::size_t i = 1; i < E.size(); ++i) {
            const int a = E[i - 1].second, b = E[i].second;
            if (E[i].first == E[i - 1].first && (dot(N[a], N[b]) > c || len(N[a]) < 0.5 || len(N[b]) < 0.5)) root[find(a)] = find(b);
        }
        for (std::size_t t = 0; t < nt; ++t) root[t] = find(static_cast<int>(t));
        ss_mesh *out = ss_mesh_decode_ids(P.data(), static_cast<int>(nv), T.data(), static_cast<int>(nt), root.data());
        if (!out) put(err, err_cap, "Operation produced invalid geometry");
        return out;
    } catch (const std::exception &e) { put(err, err_cap, e.what()); return nullptr; }
}

extern "C" ss_mesh *ss_mesh_ring_groove(const ss_mesh *m, const double n[3], double d, double width, char *err, int err_cap) {
    if (!m || !n || !(width > 0)) { put(err, err_cap, "Draw a line across the body first"); return nullptr; }
    try {
        const V N = unit(V{n[0], n[1], n[2]});
        const Manifold body = ss::to_manifold(m->mesh);
        const V a = across(N), b = cross(N, a);
        // the body turned so that the plane is z = 0: its section's loops, then back on the body
        manifold::mat3x4 M;
        M[0] = V{a.x, b.x, N.x}; M[1] = V{a.y, b.y, N.y}; M[2] = V{a.z, b.z, N.z}; M[3] = V{0, 0, -d};
        const manifold::Polygons loops = body.Transform(M).Slice(0);
        std::vector<Manifold> cuts;
        for (const auto &l : loops) {
            std::vector<double> flat;
            for (const auto &q : l) { const V w = a * q.x + b * q.y + N * d; flat.push_back(w.x); flat.push_back(w.y); flat.push_back(w.z); }
            std::vector<V> p = points(flat.data(), static_cast<int>(l.size()), true);
            if (p.size() < 3) continue;
            double L = 0;
            for (std::size_t i = 0; i < p.size(); ++i) L += len(p[(i + 1) % p.size()] - p[i]);
            if (L < 4 * width) continue;
            // corners closer than half the width would fold the round section: thin them
            std::vector<V> q{p[0]};
            for (std::size_t i = 1; i < p.size(); ++i) if (len(p[i] - q.back()) > 0.5 * width && len(p[i] - q[0]) > 0.5 * width) q.push_back(p[i]);
            if (q.size() < 3) continue;
            const Manifold t = tube(q, std::vector<double>(q.size(), width / 2), 8, true);
            if (good(t)) cuts.push_back(t);
        }
        if (cuts.empty()) { put(err, err_cap, "The line does not cross the body"); return nullptr; }
        const Manifold out = body - Manifold::BatchBoolean(cuts, manifold::OpType::Add);
        return result(out, err, err_cap);
    } catch (const std::exception &e) { put(err, err_cap, e.what()); return nullptr; }
}

extern "C" ss_mesh *ss_mesh_opening(const ss_mesh *m, const double *path, int n, double depth, double slope, char *err, int err_cap) {
    if (!m || !path || n < 3 || depth == 0 || !std::isfinite(depth)) { put(err, err_cap, "Draw a closed outline on the body first"); return nullptr; }
    try {
        const Manifold body = ss::to_manifold(m->mesh);
        const MeshGL64 g = body.GetMeshGL64();
        std::vector<V> p = points(path, n, true);
        if (p.size() < 3) { put(err, err_cap, "Draw a closed outline on the body first"); return nullptr; }
        double L = 0;
        for (std::size_t i = 0; i < p.size(); ++i) L += len(p[(i + 1) % p.size()] - p[i]);
        p = dense(p, L / 72, true);
        V c{0, 0, 0}, N{0, 0, 0};
        for (V &q : p) { q = onto(g, q); c = c + q * (1.0 / p.size()); }
        for (std::size_t i = 0; i < p.size(); ++i) N = N + cross(p[i] - c, p[(i + 1) % p.size()] - c);
        if (len(N) < 1e-9 * L * L) { put(err, err_cap, "The outline is too thin"); return nullptr; }
        N = unit(N);
        // outward: a short step along N from the surface's middle must leave the body
        const V mid = onto(g, c);
        const double probe = L * 1e-3;
        const Manifold dot3 = Manifold::Cube({probe, probe, probe}, true);
        if ((dot3.Translate(mid + N * (2 * probe)) ^ body).Volume() > (dot3.Translate(mid - N * (2 * probe)) ^ body).Volume()) {
            N = N * -1.0;
            std::reverse(p.begin(), p.end());
        }
        const int k = static_cast<int>(p.size());
        const double out = std::max(std::fabs(depth), L * 0.05), s = std::min(0.9, std::max(0.0, slope));
        std::vector<V> rings;
        auto ring = [&](double h, double in) { for (const V &q : p) rings.push_back(q + (c - q) * in + N * h); };
        // from inside to outside: a sunk cutter opens outwards, a raised block starts under the skin
        if (depth > 0) { ring(-depth, s); ring(0, 0); ring(out, 0); }
        else { ring(-out, 0); ring(0, 0); ring(-depth, s); }
        std::vector<double> pos;
        std::vector<std::uint64_t> tri;
        for (const V &q : rings) { pos.push_back(q.x); pos.push_back(q.y); pos.push_back(q.z); }
        const std::uint64_t K = static_cast<std::uint64_t>(k);
        for (std::uint64_t r = 0; r < 2; ++r)
            for (std::uint64_t j = 0; j < K; ++j) {
                const std::uint64_t a = r * K + j, b = r * K + (j + 1) % K;
                for (std::uint64_t t : {a, b, b + K, a, b + K, a + K}) tri.push_back(t);
            }
        // the two lids: the outline seen along N, cut into triangles
        const V U = across(N), W = cross(N, U);
        manifold::SimplePolygonIdx poly;
        for (int j = 0; j < k; ++j) poly.push_back({{dot(p[j], U), dot(p[j], W)}, j});
        for (const auto &t : manifold::TriangulateIdx({poly}, 0)) {
            for (int v : {t[0], t[2], t[1]}) tri.push_back(static_cast<std::uint64_t>(v));
            for (int v : {t[0], t[1], t[2]}) tri.push_back(2 * K + static_cast<std::uint64_t>(v));
        }
        const Manifold tool = made(pos, tri);
        if (!good(tool)) { put(err, err_cap, "The outline crosses itself"); return nullptr; }
        const Manifold res = depth > 0 ? body - tool : body + tool;
        if (depth > 0 ? !(res.Volume() < body.Volume()) : !(res.Volume() > body.Volume())) { put(err, err_cap, "The outline does not touch the body"); return nullptr; }
        return result(res, err, err_cap);
    } catch (const std::exception &e) { put(err, err_cap, e.what()); return nullptr; }
}
