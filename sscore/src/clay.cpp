// Clay (docs/CLAY.md, owner 2026-12-27): the C functions round clay_geom.hpp. No exception crosses this boundary.
#include "ss_clay.h"
#include "clay_geom.hpp"
#include "manifold_bridge.hpp"
#include "mesh_handle.hpp"

#include <cstdio>
#include <cstdlib>
#include <cstring>

namespace {
using clay::operator+;  // the points are std::array, so the compiler doesn't look in clay by itself
using clay::operator-;
using clay::operator*;
constexpr const char *kInvalid = "Operation failed because the resulting body wouldn't be valid";

void say(char *err, int cap, const char *s) { if (err && cap > 0) std::snprintf(err, static_cast<std::size_t>(cap), "%s", s); }

template <class F> auto guard(char *err, int cap, F f) -> decltype(f()) {
    say(err, cap, "");
    try { return f(); } catch (const std::runtime_error &e) { say(err, cap, e.what()); } catch (...) { say(err, cap, kInvalid); }
    return nullptr;
}

double *out(const clay::Cage &c, int *count) {
    clay::check(c);
    const std::vector<double> d = clay::pack(c);
    double *p = static_cast<double *>(std::malloc(d.size() * sizeof(double)));
    if (!p) clay::refuse("Out of memory");
    std::memcpy(p, d.data(), d.size() * sizeof(double));
    *count = static_cast<int>(d.size());
    return p;
}

clay::Triangles triangles(const ss_mesh *m) {
    const manifold::MeshGL64 g = ss::to_manifold(m->mesh).GetMeshGL64();
    std::vector<std::uint64_t> id(g.NumVert());
    for (std::size_t i = 0; i < id.size(); ++i) id[i] = i;
    for (std::size_t i = 0; i < g.mergeFromVert.size(); ++i) id[g.mergeFromVert[i]] = g.mergeToVert[i];
    clay::Triangles t;
    std::vector<int> at(id.size(), -1);
    const auto v = [&](std::uint64_t i) {
        i = id[i];
        if (at[i] < 0) { at[i] = static_cast<int>(t.v.size()); const double *p = &g.vertProperties[i * g.numProp]; t.v.push_back({p[0], p[1], p[2]}); }
        return at[i];
    };
    for (std::size_t k = 0; k + 2 < g.triVerts.size(); k += 3) t.t.push_back({v(g.triVerts[k]), v(g.triVerts[k + 1]), v(g.triVerts[k + 2])});
    return t;
}

ss_mesh *body(const clay::Triangles &t) {
    manifold::MeshGL64 g;
    g.numProp = 3;
    for (const clay::V3 &p : t.v) g.vertProperties.insert(g.vertProperties.end(), p.begin(), p.end());
    for (const auto &q : t.t) for (int i : q) g.triVerts.push_back(static_cast<std::uint64_t>(i));
    const manifold::Manifold r(g);
    if (r.Status() != manifold::Manifold::Error::NoError || !(r.Volume() > 1e-12)) clay::refuse(kInvalid);
    return new ss_mesh{ss::from_manifold(r)};
}

bool sizes(const int n[3]) { for (int d = 0; d < 3; ++d) if (n[d] < 2 || n[d] > 64) return false; return true; }

void deform(std::vector<clay::V3> &pts, const int n[3], const double frame[12], const double *rest, const double *moved,
            const double box[6], double soft, int open, double tension, double continuity) {
    const int cnt = n[0] * n[1] * n[2];
    std::vector<double> disp(3 * static_cast<std::size_t>(cnt)), w(cnt);
    for (int i = 0; i < 3 * cnt; ++i) disp[i] = moved[i] - rest[i];
    for (clay::V3 &p : pts) {
        const double k = clay::part_weight(box, soft, open, p);
        if (k == 0) continue;
        if (!ss_lattice_weights_ex(SS_LATTICE_BOX, n, frame, p.data(), SS_LATTICE_ALL_VERTICES, tension, continuity, w.data())) clay::refuse("The lattice needs 2 to 64 points a side");
        clay::V3 d{0, 0, 0};
        for (int c = 0; c < cnt; ++c) if (w[c] != 0) for (int a = 0; a < 3; ++a) d[a] += w[c] * disp[3 * c + a];
        p = p + d * k;
    }
}
} // namespace

extern "C" double *ss_clay_make(int kind, const double *a, int na, int *count, char *err, int err_cap) {
    return guard(err, err_cap, [&]() -> double * {
        if (!a || !count) clay::refuse("No size");
        const auto whole = [&](int i) { return static_cast<int>(std::lround(std::max(0.0, std::min(1000.0, a[i])))); };
        if (kind == SS_CLAY_BOX && na == 9) return out(clay::box(a, whole(6), whole(7), whole(8)), count);
        if (kind == SS_CLAY_BALL && na == 7) return out(clay::ball(a, whole(6)), count);
        if (kind == SS_CLAY_CYLINDER && na == 11) return out(clay::cylinder(a, a + 3, a + 6, whole(9), whole(10)), count);
        clay::refuse("No size");
    });
}

extern "C" double *ss_clay_from_mesh(const ss_mesh *m, int *count, char *err, int err_cap) {
    return guard(err, err_cap, [&]() -> double * {
        if (!m || !count) clay::refuse("No body");
        const clay::Triangles t = triangles(m);
        return out(clay::from_triangles(t.v, t.t), count);
    });
}

extern "C" double *ss_clay_edit(const double *cage, int n, int op, const int *ids, int ni, double v, int *count, char *err, int err_cap) {
    return guard(err, err_cap, [&]() -> double * {
        if (!count || n < 0 || ni < 0 || (ni > 0 && !ids) || !std::isfinite(v)) clay::refuse("Nothing picked");
        clay::Cage c = clay::unpack(cage, static_cast<std::size_t>(n));
        const std::vector<int> pick(ids, ids + ni);
        switch (op) {
            case SS_CLAY_EXTRUDE: return out(clay::extrude(std::move(c), pick, v), count);
            case SS_CLAY_INSET: return out(clay::inset(std::move(c), pick, v), count);
            case SS_CLAY_RING: if (ni != 2) clay::refuse("Pick one edge first"); return out(clay::cut_ring(std::move(c), pick[0], pick[1], v), count);
            case SS_CLAY_DIVIDE: return out(v > 0 && pick.empty() ? clay::divide_smooth(c) : clay::divide(std::move(c), pick), count);
            case SS_CLAY_CREASE: return out(clay::set_crease(std::move(c), pick, v), count);
            case SS_CLAY_BRIDGE: return out(clay::bridge(std::move(c), pick), count);
            case SS_CLAY_OUTLINE: return out(clay::outline(std::move(c), pick, v), count);
            default: clay::refuse("Bad edit");
        }
    });
}

extern "C" double *ss_clay_on_surface(const double *cage, int n, int level, int *count, char *err, int err_cap) {
    return guard(err, err_cap, [&]() -> double * {
        if (!count || n < 0 || level < 0 || level > 5) clay::refuse("Bad cage");
        const std::vector<clay::V3> v = clay::on_surface(clay::unpack(cage, static_cast<std::size_t>(n)), level);
        double *p = static_cast<double *>(std::malloc(v.size() * 3 * sizeof(double)));
        if (!p) clay::refuse("Out of memory");
        for (std::size_t i = 0; i < v.size(); ++i) for (int d = 0; d < 3; ++d) p[3 * i + d] = v[i][d];
        *count = static_cast<int>(3 * v.size());
        return p;
    });
}

extern "C" double *ss_clay_fit(const double *cage, int n, int level, const int *ids, const double *to, int ni, int *count, char *err, int err_cap) {
    return guard(err, err_cap, [&]() -> double * {
        if (!count || n < 0 || ni < 1 || !ids || !to || level < 0 || level > 5) clay::refuse("Pick points first");
        std::vector<clay::V3> t(static_cast<std::size_t>(ni));
        for (int i = 0; i < 3 * ni; ++i) t[i / 3][i % 3] = to[i];
        return out(clay::fit(clay::unpack(cage, static_cast<std::size_t>(n)), level, std::vector<int>(ids, ids + ni), t), count);
    });
}

extern "C" ss_mesh *ss_clay_mesh(const double *cage, int n, int level, char *err, int err_cap) {
    return guard(err, err_cap, [&]() -> ss_mesh * { return body(clay::surface(clay::unpack(cage, static_cast<std::size_t>(std::max(0, n))), level)); });
}

extern "C" ss_mesh *ss_mesh_refine_part(const ss_mesh *m, const double box[6], double max_edge, int max_tris, int *capped) {
    if (capped) *capped = 0;
    if (!m || !box || !(max_edge > 0)) return nullptr;
    try {
        const clay::Triangles t = triangles(m);
        for (double len = max_edge; len < max_edge * 1e4; len *= 1.3) {
            clay::Triangles r = t;
            if (clay::refine_part(r, box, len, static_cast<std::size_t>(std::max(0, max_tris)))) {
                if (len > max_edge && capped) *capped = 1;
                return r.t.size() == t.t.size() ? ss_mesh_retain(const_cast<ss_mesh *>(m)) : body(r);
            }
        }
        if (capped) *capped = 1;
        return ss_mesh_retain(const_cast<ss_mesh *>(m));
    } catch (...) {
        return nullptr;
    }
}

extern "C" double ss_part_weight(const double box[6], double soft, int open, const double p[3]) {
    return clay::part_weight(box, soft, open, {p[0], p[1], p[2]});
}

extern "C" ss_mesh *ss_mesh_lattice_part(const ss_mesh *m, const int n[3], const double frame[12], const double *rest, const double *moved,
                                         const double box[6], double soft, int open, double tension, double continuity, char *err, int err_cap) {
    return guard(err, err_cap, [&]() -> ss_mesh * {
        if (!m || !n || !frame || !rest || !moved || !box) clay::refuse("No body");
        if (!sizes(n)) clay::refuse("The lattice needs 2 to 64 points a side");
        clay::Triangles t = triangles(m);
        deform(t.v, n, frame, rest, moved, box, soft, open, tension, continuity);
        return body(t);
    });
}

extern "C" int ss_points_lattice_part(double *pts, int np, const int n[3], const double frame[12], const double *rest, const double *moved,
                                      const double box[6], double soft, int open, double tension, double continuity) {
    if (!pts || np < 0 || !n || !frame || !rest || !moved || !box || !sizes(n)) return 0;
    try {
        std::vector<clay::V3> v(np);
        for (int i = 0; i < np; ++i) v[i] = {pts[3 * i], pts[3 * i + 1], pts[3 * i + 2]};
        deform(v, n, frame, rest, moved, box, soft, open, tension, continuity);
        for (int i = 0; i < np; ++i) for (int d = 0; d < 3; ++d) pts[3 * i + d] = v[i][d];
        return 1;
    } catch (...) {
        return 0;
    }
}
