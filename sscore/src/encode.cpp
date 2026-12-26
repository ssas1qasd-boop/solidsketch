// Milestone 7, step 7.1: a body as the web build's .ss file stores it (C.serialize / C.deserialize), and the export's
// binary STL and OBJ (stlBinary, objText). No exception crosses this boundary.
#include "sscore.h"
#include "geometry.hpp"
#include "manifold_bridge.hpp"
#include "mesh_handle.hpp"
#include "surfaces.hpp"

#include <manifold/manifold.h>

#include <CGAL/Polygon_mesh_processing/measure.h>
#include <CGAL/boost/graph/helpers.h>

#include <algorithm>
#include <charconv>
#include <cmath>
#include <cstdint>
#include <cstdlib>
#include <cstring>
#include <exception>
#include <initializer_list>
#include <string>
#include <system_error>
#include <unordered_map>
#include <vector>

namespace PMP = CGAL::Polygon_mesh_processing;

namespace {

template <class T> T *copy_out(const std::vector<T> &v) {
    T *p = static_cast<T *>(std::malloc(std::max<std::size_t>(1, v.size()) * sizeof(T)));
    if (p && !v.empty()) std::memcpy(p, v.data(), v.size() * sizeof(T));
    return p;
}

// a double as the shortest text that reads back the same (JavaScript prints numbers this way)
void put_num(std::string &s, double x) {
    char buf[32];
    const auto r = std::to_chars(buf, buf + sizeof buf, x == 0 ? 0.0 : x);  // no "-0"
    s.append(buf, r.ec == std::errc() ? r.ptr : buf);
}

void put_f32(unsigned char *p, float f) {
    std::uint32_t u;
    std::memcpy(&u, &f, 4);
    for (int k = 0; k < 4; ++k) p[k] = static_cast<unsigned char>(u >> (8 * k));  // little-endian
}

void put_u32(unsigned char *p, std::uint32_t u) {
    for (int k = 0; k < 4; ++k) p[k] = static_cast<unsigned char>(u >> (8 * k));
}

// Topo welds points by position (picking needs that), so where a body pinches (two parts touching along an edge or at
// a point) an edge gets four triangles and Manifold's import misreads it (DeepCAD 0071/00718514 read back 4 mm³ short).
// The web build writes Manifold's own mesh, which keeps such a point as separate copies: do the same. Welding can
// also turn a sliver into a triangle with a repeated point; it is dropped. At an edge with
// more than two triangles they are sorted by angle round the edge and paired across the solid (each part its own
// manifold, as Manifold keeps a pinch); then round each point the triangles are grouped into fans joined only through
// two-triangle edges or those pairs, and every fan after the first gets its own copy of the point.
void split_pinches(std::vector<double> &P, std::vector<int> &I) {
    {  // welding can leave a sliver as a triangle with a repeated point (a, b, a): no area, its edges cancel; drop it
        std::size_t w = 0;
        for (std::size_t t = 0; t + 2 < I.size(); t += 3)
            if (I[t] != I[t + 1] && I[t + 1] != I[t + 2] && I[t] != I[t + 2]) I[w] = I[t], I[w + 1] = I[t + 1], I[w + 2] = I[t + 2], w += 3;
        I.resize(w);
    }
    const int nt = static_cast<int>(I.size() / 3), nv = static_cast<int>(P.size() / 3);
    const auto key = [](int a, int b) { return (static_cast<std::uint64_t>(std::min(a, b)) << 32) | static_cast<std::uint32_t>(std::max(a, b)); };
    std::unordered_map<std::uint64_t, std::vector<int>> tris;  // edge -> triangles on it
    for (int t = 0; t < nt; ++t)
        for (int k = 0; k < 3; ++k) tris[key(I[3 * t + k], I[3 * t + (k + 1) % 3])].push_back(t);
    std::unordered_map<std::uint64_t, int> partner;  // (edge, triangle) -> the triangle it pairs with there
    const auto pk = [](std::uint64_t e, int t) { return e * 1000003u ^ static_cast<std::uint64_t>(t); };
    bool any = false;
    for (const auto &kv : tris) {
        const std::vector<int> &ts = kv.second;
        if (ts.size() == 2) continue;
        if (ts.size() % 2) return;  // an open edge: not a solid, leave it as it is
        any = true;
        const int a = static_cast<int>(kv.first >> 32), b = static_cast<int>(kv.first & 0xffffffffu);
        const double ex = P[3 * b] - P[3 * a], ey = P[3 * b + 1] - P[3 * a + 1], ez = P[3 * b + 2] - P[3 * a + 2];
        const double el = std::sqrt(ex * ex + ey * ey + ez * ez);
        if (!(el > 0)) return;
        const double e[3] = {ex / el, ey / el, ez / el};
        struct R { double ang; int t, s; };
        std::vector<R> rs;
        double r0[3] = {0, 0, 0};
        for (int t : ts) {
            int q = -1, s = -1;
            for (int k = 0; k < 3; ++k) {
                const int u = I[3 * t + k], w = I[3 * t + (k + 1) % 3];
                if (u == a && w == b) s = 1;
                if (u != a && u != b) q = u;
            }
            double d[3] = {P[3 * q] - P[3 * a], P[3 * q + 1] - P[3 * a + 1], P[3 * q + 2] - P[3 * a + 2]};
            const double de = d[0] * e[0] + d[1] * e[1] + d[2] * e[2];
            for (int i = 0; i < 3; ++i) d[i] -= de * e[i];
            if (rs.empty()) std::copy(d, d + 3, r0);
            const double c[3] = {r0[1] * d[2] - r0[2] * d[1], r0[2] * d[0] - r0[0] * d[2], r0[0] * d[1] - r0[1] * d[0]};
            rs.push_back({std::atan2(c[0] * e[0] + c[1] * e[1] + c[2] * e[2], r0[0] * d[0] + r0[1] * d[1] + r0[2] * d[2]), t, s});
        }
        // two parts touching flat across a plane give two triangles at one angle: the one closing a part (+1) first
        std::sort(rs.begin(), rs.end(), [](const R &x, const R &y) { return std::abs(x.ang - y.ang) > 1e-9 ? x.ang < y.ang : x.s > y.s; });
        // a triangle wound b->a (s = -1) has the solid on its larger-angle side, one wound a->b on its smaller-angle
        // side: pair each s = -1 with the next one round, which must be s = +1
        const std::size_t n = rs.size();
        std::size_t first = n;
        for (std::size_t i = 0; i < n; ++i)
            if (rs[i].s < 0 && rs[(i + 1) % n].s > 0) { first = i; break; }
        if (first == n) return;
        for (std::size_t j = 0; j < n; j += 2) {
            const R &x = rs[(first + j) % n], &y = rs[(first + j + 1) % n];
            if (x.s > 0 || y.s < 0) return;  // not alternating: leave it
            partner[pk(kv.first, x.t)] = y.t, partner[pk(kv.first, y.t)] = x.t;
        }
    }
    if (!any) return;
    std::vector<std::vector<int>> around(nv);  // corner numbers (3 t + k) at each point
    for (int c = 0; c < 3 * nt; ++c) around[I[c]].push_back(c);
    std::vector<std::pair<int, int>> moves;  // (corner, copy) found on the original numbers, applied after
    for (int v = 0; v < nv; ++v) {
        const std::vector<int> &cs = around[v];
        if (cs.size() < 2) continue;
        std::unordered_map<int, std::size_t> slot;  // triangle -> its corner's place in cs
        for (std::size_t i = 0; i < cs.size(); ++i) slot[cs[i] / 3] = i;
        std::vector<int> group(cs.size(), -1);
        int groups = 0;
        for (std::size_t s0 = 0; s0 < cs.size(); ++s0) {
            if (group[s0] >= 0) continue;
            group[s0] = groups;
            std::vector<std::size_t> todo{s0};
            while (!todo.empty()) {
                const int c = cs[todo.back()];
                todo.pop_back();
                const int t = c / 3, k = c % 3;
                for (int o : {I[3 * t + (k + 1) % 3], I[3 * t + (k + 2) % 3]}) {
                    const std::uint64_t ek = key(v, o);
                    const std::vector<int> &on = tris[ek];
                    int next = -1;
                    if (on.size() == 2) next = on[0] == t ? on[1] : on[0];
                    else { const auto it = partner.find(pk(ek, t)); if (it != partner.end()) next = it->second; }
                    const auto sl = slot.find(next);
                    if (next >= 0 && sl != slot.end() && group[sl->second] < 0) group[sl->second] = groups, todo.push_back(sl->second);
                }
            }
            ++groups;
        }
        for (int g = 1; g < groups; ++g) {
            const int copy = static_cast<int>(P.size() / 3);
            P.insert(P.end(), {P[3 * v], P[3 * v + 1], P[3 * v + 2]});
            for (std::size_t s1 = 0; s1 < cs.size(); ++s1)
                if (group[s1] == g) moves.emplace_back(cs[s1], copy);
        }
    }
    for (const auto &m : moves) I[m.first] = m.second;
}

} // namespace

int ss_mesh_encode(const ss_mesh *m, double **vp, int *nv, int **tv, int *nt) {
    if (vp) *vp = nullptr;
    if (tv) *tv = nullptr;
    if (nv) *nv = 0;
    if (nt) *nt = 0;
    if (!m || !vp || !tv || !nv || !nt) {
        ss::set_error(SS_ERR_ARGS, "ss_mesh_encode: bad arguments");
        return 0;
    }
    try {
        const ss::Topo *T = ss::topo_of(m);
        if (!T) throw std::runtime_error("no mesh");
        std::vector<double> P = T->P;
        std::vector<int> I = T->I;
        split_pinches(P, I);
        double *a = copy_out(P);
        int *b = copy_out(I);
        if (!a || !b) {
            std::free(a), std::free(b);
            ss::set_error(SS_ERR_MEMORY, "Out of memory");
            return 0;
        }
        *vp = a, *tv = b;
        *nv = static_cast<int>(P.size() / 3), *nt = static_cast<int>(I.size() / 3);
        ss::set_error(SS_OK, "");
        return 1;
    } catch (const std::exception &e) {
        ss::set_error(SS_ERR_FAILED, e.what());
        return 0;
    }
}

ss_mesh *ss_mesh_decode(const double *vp, int nv, const int *tv, int nt) { return ss_mesh_decode_cells(vp, nv, tv, nt, 0); }

// ss_mesh_decode whose first 2 * cells triangles are, two by two, the four-sided cells of a skin (Studio's wires)
ss_mesh *ss_mesh_decode_cells(const double *vp, int nv, const int *tv, int nt, int cells) {
    std::vector<int> id;
    if (cells > 0) for (int i = 0; i < nt; ++i) id.push_back(i < 2 * cells ? i / 2 : cells + (i - 2 * cells) % 2);
    return ss_mesh_decode_ids(vp, nv, tv, nt, id.empty() ? nullptr : id.data());
}

// ss_mesh_decode with the number of the cell each triangle belongs to (Studio's wires run between the cells); null: none known
ss_mesh *ss_mesh_decode_ids(const double *vp, int nv, const int *tv, int nt, const int *id) {
    if (!vp || !tv || nv < 3 || nt < 1) {
        ss::set_error(SS_ERR_ARGS, "ss_mesh_decode: bad arguments");
        return nullptr;
    }
    try {
        manifold::MeshGL64 g;
        g.numProp = 3;
        g.vertProperties.assign(vp, vp + 3 * static_cast<std::size_t>(nv));
        for (double x : g.vertProperties)
            if (!std::isfinite(x)) {
                ss::set_error(SS_ERR_INVALID, "The body has a point that is not a number");
                return nullptr;
            }
        g.triVerts.resize(3 * static_cast<std::size_t>(nt));
        for (std::size_t i = 0; i < g.triVerts.size(); ++i) {
            if (tv[i] < 0 || tv[i] >= nv) {
                ss::set_error(SS_ERR_INVALID, "The body has a triangle with a corner that does not exist");
                return nullptr;
            }
            g.triVerts[i] = static_cast<std::uint64_t>(tv[i]);
        }
        if (id)
            for (int i = 0; i < nt; ++i) g.faceID.push_back(ss::kCellId + static_cast<std::uint64_t>(id[i]));
        // web C.deserialize: Manifold.ofMesh (throws when the mesh is not a closed solid; the body is skipped)
        const manifold::Manifold in(g);
        if (in.Status() != manifold::Manifold::Error::NoError || !(in.Volume() > 1e-12)) {
            ss::set_error(SS_ERR_INVALID, "The body is not a closed solid");
            return nullptr;
        }
        // web clean: seam scraps removed (simplify at max(1e-9, 2e-6 x box diagonal)), kept only if a volume stays
        const manifold::Box bb = in.BoundingBox();
        const manifold::vec3 d = bb.max - bb.min;
        const double diag = std::sqrt(d.x * d.x + d.y * d.y + d.z * d.z);
        manifold::Manifold r = in;
        try {
            const manifold::Manifold s = in.Simplify(std::max(1e-9, 2e-6 * diag));
            if (s.Status() == manifold::Manifold::Error::NoError && s.Volume() > 1e-12) r = s;
        } catch (...) {
        }
        auto *out = new ss_mesh{ss::from_manifold(r)};
        if (!CGAL::is_closed(out->mesh) || !(CGAL::to_double(PMP::volume(out->mesh)) > 1e-12)) {
            ss_mesh_free(out);
            ss::set_error(SS_ERR_INVALID, "The body is not a closed solid");
            return nullptr;
        }
        ss::set_error(SS_OK, "");
        return out;
    } catch (const std::bad_alloc &) {
        ss::set_error(SS_ERR_MEMORY, "Out of memory");
        return nullptr;
    } catch (const std::exception &e) {
        ss::set_error(SS_ERR_INVALID, e.what());
        return nullptr;
    }
}

unsigned char *ss_stl_binary(const ss_mesh *const *m, int n, const char *header, int *size) {
    if (size) *size = 0;
    if (!size || n < 0 || (n > 0 && !m)) {
        ss::set_error(SS_ERR_ARGS, "ss_stl_binary: bad arguments");
        return nullptr;
    }
    try {
        std::vector<const ss::Topo *> T(n);
        std::size_t tris = 0;
        for (int b = 0; b < n; ++b) {
            T[b] = m[b] ? ss::topo_of(m[b]) : nullptr;
            if (T[b]) tris += T[b]->I.size() / 3;
        }
        const std::size_t bytes = 84 + 50 * tris;
        if (bytes > 0x7fffffff) {
            ss::set_error(SS_ERR_MEMORY, "The model is too big for one STL file");
            return nullptr;
        }
        auto *p = static_cast<unsigned char *>(std::calloc(bytes, 1));
        if (!p) {
            ss::set_error(SS_ERR_MEMORY, "Out of memory");
            return nullptr;
        }
        const std::string h = header ? header : "SolidSketch Android binary STL";
        std::memcpy(p, h.data(), std::min<std::size_t>(80, h.size()));
        put_u32(p + 80, static_cast<std::uint32_t>(tris));
        std::size_t off = 84;
        for (int b = 0; b < n; ++b) {
            if (!T[b]) continue;
            const std::vector<double> &P = T[b]->P;
            const std::vector<int> &I = T[b]->I;
            for (std::size_t t = 0; t + 2 < I.size(); t += 3) {
                const double *a = &P[3 * I[t]], *c1 = &P[3 * I[t + 1]], *c2 = &P[3 * I[t + 2]];
                // web triNormal: the unit normal of the corners (0 for a degenerate triangle)
                const double ux = c1[0] - a[0], uy = c1[1] - a[1], uz = c1[2] - a[2];
                const double vx = c2[0] - a[0], vy = c2[1] - a[1], vz = c2[2] - a[2];
                double nx = uy * vz - uz * vy, ny = uz * vx - ux * vz, nz = ux * vy - uy * vx;
                double l = std::sqrt(nx * nx + ny * ny + nz * nz);
                if (!(l > 0)) l = 1;
                put_f32(p + off, static_cast<float>(nx / l)), put_f32(p + off + 4, static_cast<float>(ny / l)),
                    put_f32(p + off + 8, static_cast<float>(nz / l));
                off += 12;
                for (const double *q : {a, c1, c2}) {
                    for (int k = 0; k < 3; ++k) put_f32(p + off + 4 * k, static_cast<float>(q[k]));
                    off += 12;
                }
                off += 2;  // attribute word 0
            }
        }
        *size = static_cast<int>(bytes);
        ss::set_error(SS_OK, "");
        return p;
    } catch (const std::exception &e) {
        ss::set_error(SS_ERR_FAILED, e.what());
        return nullptr;
    }
}

char *ss_obj_text(const ss_mesh *const *m, int n, const char *app, int *size) {
    if (size) *size = 0;
    if (!size || n < 0 || (n > 0 && !m)) {
        ss::set_error(SS_ERR_ARGS, "ss_obj_text: bad arguments");
        return nullptr;
    }
    try {
        std::string s = std::string("# ") + (app ? app : "SolidSketch Android") + "\n";
        std::size_t base = 1;
        for (int b = 0; b < n; ++b) {
            const ss::Topo *T = m[b] ? ss::topo_of(m[b]) : nullptr;
            s += "o body_" + std::to_string(b + 1) + "\n";
            if (!T) continue;
            for (std::size_t i = 0; i + 2 < T->P.size(); i += 3) {
                s += "v ";
                put_num(s, T->P[i]), s += ' ', put_num(s, T->P[i + 1]), s += ' ', put_num(s, T->P[i + 2]), s += '\n';
            }
            for (std::size_t i = 0; i + 2 < T->I.size(); i += 3)
                s += "f " + std::to_string(T->I[i] + base) + " " + std::to_string(T->I[i + 1] + base) + " " +
                     std::to_string(T->I[i + 2] + base) + "\n";
            base += T->P.size() / 3;
        }
        if (s.size() > 0x7ffffffe) {
            ss::set_error(SS_ERR_MEMORY, "The model is too big for one OBJ file");
            return nullptr;
        }
        char *p = static_cast<char *>(std::malloc(s.size() + 1));
        if (!p) {
            ss::set_error(SS_ERR_MEMORY, "Out of memory");
            return nullptr;
        }
        std::memcpy(p, s.c_str(), s.size() + 1);
        *size = static_cast<int>(s.size());
        ss::set_error(SS_OK, "");
        return p;
    } catch (const std::bad_alloc &) {
        ss::set_error(SS_ERR_MEMORY, "Out of memory");
        return nullptr;
    } catch (const std::exception &e) {
        ss::set_error(SS_ERR_FAILED, e.what());
        return nullptr;
    }
}
