// C API over the CGAL implementation (geometry.hpp). No exception crosses this boundary.
#include "sscore.h"
#include "geometry.hpp"
#include "mesh_handle.hpp"
#include "surfaces.hpp"

#include <CGAL/Polygon_mesh_processing/measure.h>
#include <CGAL/Polygon_mesh_processing/orientation.h>
#include <CGAL/boost/graph/helpers.h>

#include <algorithm>
#include <array>
#include <atomic>
#include <chrono>
#include <cstdlib>
#include <cstring>
#include <exception>
#include <map>
#include <new>
#include <string>
#include <utility>
#include <vector>

namespace PMP = CGAL::Polygon_mesh_processing;


struct ss_cancel {
    std::atomic<bool> flag{false};
};

namespace ss {
thread_local double g_kernel_ms = 0;
thread_local int g_boolean_count = 0;
} // namespace ss

namespace {

thread_local std::string g_error;
thread_local int g_error_code = SS_OK;
thread_local int g_engine = -1;
thread_local std::string g_fallback_reason;

void fail(int code, const char *text) {
    g_error_code = code;
    g_error = text;
}

template <class F>
ss_mesh *make(F &&build) {
    try {
        g_error.clear();
        g_error_code = SS_OK;
        return new ss_mesh{build()};
    } catch (const ss::Interrupted &e) {
        fail(e.timeout ? SS_ERR_TIMEOUT : SS_ERR_CANCELLED, e.what());
    } catch (const ss::MemoryError &e) {
        fail(SS_ERR_MEMORY, e.what());
    } catch (const std::bad_alloc &) {
        fail(SS_ERR_MEMORY, "Not enough memory for this operation. Use fewer segments or close other apps.");
    } catch (const std::exception &e) {
        fail(SS_ERR_FAILED, e.what());
    } catch (...) {
        fail(SS_ERR_FAILED, "unknown error");
    }
    return nullptr;
}

} // namespace

void ss::set_error(int code, const char *text) { fail(code, text); }

extern "C" {

ss_mesh *ss_box(double x, double y, double z, double dx, double dy, double dz) {
    return make([&] { return ss::make_box(x, y, z, dx, dy, dz); });
}

ss_mesh *ss_cylinder(double cx, double cy, double cz, double r, double h, int segments) {
    return make([&] { return ss::make_cylinder(cx, cy, cz, r, h, segments); });
}

ss_mesh *ss_sphere(double cx, double cy, double cz, double r, int segments, int rings) {
    return make([&] { return ss::make_sphere(cx, cy, cz, r, segments, rings); });
}

ss_mesh *ss_boolean_ex(const ss_mesh *a, const ss_mesh *b, int op, int fallback_ms, ss_cancel *cancel,
                       long long mem_available) {
    g_engine = -1;
    g_fallback_reason.clear();
    if (!a || !b || op < SS_UNION || op > SS_INTERSECT) {
        fail(SS_ERR_ARGS, "ss_boolean: bad arguments");
        return nullptr;
    }
    ss::AutoInfo info;
    ss_mesh *r = make([&] {
        return ss::auto_boolean(a->mesh, b->mesh, static_cast<ss::Op>(op), fallback_ms, cancel ? &cancel->flag : nullptr,
                                mem_available, info);
    });
    g_engine = r ? info.engine : -1;
    g_fallback_reason = info.fallback_reason;
    return r;
}

ss_mesh *ss_boolean(const ss_mesh *a, const ss_mesh *b, int op) {
    return ss_boolean_ex(a, b, op, SS_FALLBACK_MS_DEFAULT, nullptr, 0);
}

ss_mesh *ss_boolean_engine(int engine, const ss_mesh *a, const ss_mesh *b, int op) {
    if (engine == SS_ENGINE_AUTO) return ss_boolean(a, b, op);
    g_engine = -1;
    g_fallback_reason.clear();
    if (!a || !b || op < SS_UNION || op > SS_INTERSECT || (engine != SS_ENGINE_CGAL && engine != SS_ENGINE_MANIFOLD)) {
        fail(SS_ERR_ARGS, "ss_boolean_engine: bad arguments");
        return nullptr;
    }
    const ss::Op o = static_cast<ss::Op>(op);
    if (engine == SS_ENGINE_MANIFOLD) {
        ss_mesh *r = make([&] { return ss::manifold_boolean(a->mesh, b->mesh, o); });
        if (r) g_engine = SS_ENGINE_MANIFOLD;
        return r;
    }
    if (ss_mesh *r = make([&] {  // the old CGAL path (M3), unchanged, timed for the benchmark
        const auto t0 = std::chrono::steady_clock::now();
        ss::Mesh r = ss::boolean_op(a->mesh, b->mesh, o);
        ss::g_kernel_ms += std::chrono::duration<double, std::milli>(std::chrono::steady_clock::now() - t0).count();
        ++ss::g_boolean_count;
        return r;
    })) {
        g_engine = SS_ENGINE_CGAL;
        return r;
    }
    return nullptr;
}

ss_cancel *ss_cancel_new(void) { return new (std::nothrow) ss_cancel; }
void ss_cancel_request(ss_cancel *c) {
    if (c) c->flag.store(true);
}
void ss_cancel_free(ss_cancel *c) { delete c; }

extern "C" int ss_cancel_requested(const ss_cancel *c) { return c && c->flag.load() ? 1 : 0; }

void ss_mesh_free(ss_mesh *m) {
    if (m && m->refs.fetch_sub(1, std::memory_order_acq_rel) == 1) delete m;
}

ss_mesh *ss_mesh_retain(ss_mesh *m) {
    if (m) m->refs.fetch_add(1, std::memory_order_relaxed);
    return m;
}

int ss_mesh_holders(const ss_mesh *m) { return m ? m->refs.load(std::memory_order_acquire) : 0; }

int ss_mesh_triangle_count(const ss_mesh *m) { return m ? static_cast<int>(m->mesh.number_of_faces()) : 0; }

double ss_mesh_volume(const ss_mesh *m) {
    if (!m || m->mesh.is_empty()) return 0.0;
    try {
        return CGAL::to_double(PMP::volume(m->mesh));
    } catch (const std::exception &e) {
        fail(SS_ERR_FAILED, e.what());
        return 0.0;
    }
}

int ss_overlap_reach(const ss_mesh *body, const ss_mesh *prism, const double origin[3], const double n[3],
                     double *reach) {
    if (!body || !prism || !origin || !n || !reach) {
        fail(SS_ERR_ARGS, "missing argument");
        return -1;
    }
    if (body->mesh.is_empty() || prism->mesh.is_empty()) return 0;
    try {
        g_error.clear();
        g_error_code = SS_OK;
        return ss::manifold_overlap_reach(body->mesh, prism->mesh, origin, n, reach) ? 1 : 0;
    } catch (const std::bad_alloc &) {
        fail(SS_ERR_MEMORY, "Not enough memory for this operation.");
    } catch (const std::exception &e) {
        fail(SS_ERR_FAILED, e.what());
    }
    return -1;
}

int ss_mesh_is_solid(const ss_mesh *m) {
    if (!m) return 0;
    if (m->mesh.is_empty()) return 1;
    try {
        return CGAL::is_closed(m->mesh) && PMP::does_bound_a_volume(m->mesh) ? 1 : 0;
    } catch (...) {
        return 0;
    }
}

// Light: the length of each normal says how thick the body is there (its bend radius against the thickest part, 0.12..1),
// so the glow of a line narrows and fades with it.
static void light_width(std::vector<float> &d) {
    std::map<std::array<float, 3>, double> bend;
    const auto at = [&](size_t c) { return std::array<float, 3>{d[6 * c], d[6 * c + 1], d[6 * c + 2]}; };
    for (size_t c = 0; c < d.size() / 6; ++c) {
        const size_t e = c / 3 * 3 + (c + 1) % 3;
        double l = 0, n = 0;
        for (int j = 0; j < 3; ++j) {
            l += std::pow(d[6 * c + j] - d[6 * e + j], 2);
            n += std::pow(d[6 * c + 3 + j] - d[6 * e + 3 + j], 2);
        }
        const double k = l > 0 ? std::sqrt(n / l) : 0;
        for (const size_t x : {c, e}) { double &b = bend[at(x)]; b = std::max(b, k); }
    }
    if (bend.empty()) return;
    std::vector<double> all;
    for (const auto &b : bend) all.push_back(b.second);
    std::nth_element(all.begin(), all.begin() + all.size() / 16, all.end());
    const double thick = all[all.size() / 16];
    for (size_t c = 0; c < d.size() / 6; ++c) {
        const double w = std::max(0.12, std::min(1.0, thick / std::max(1e-9, bend[at(c)])));
        for (int j = 3; j < 6; ++j) d[6 * c + j] *= static_cast<float>(w);
    }
}

float *ss_mesh_render_data(const ss_mesh *m, double crease_deg, int *count) {
    if (count) *count = 0;
    if (!m || !count) {
        fail(SS_ERR_ARGS, "ss_mesh_render_data: bad arguments");
        return nullptr;
    }
    try {
        std::vector<float> data = ss::render_data(m->mesh, crease_deg > 0 && crease_deg < 180 ? 0 : crease_deg);
        if (crease_deg > 0 && crease_deg < 180) {  // 180: one skin, smooth over every edge (light, Studio's glow)
            // step 6.6e (web rebuildShading): smooth within each face, never across faces
            const ss::Topo *t = ss::topo_of(m);
            if (t && t->shade.size() * 2 == data.size())
                for (size_t c = 0; c < t->shade.size() / 3; ++c)
                    for (int j = 0; j < 3; ++j) data[6 * c + 3 + j] = t->shade[3 * c + j];
            else data = ss::render_data(m->mesh, crease_deg);
        }
        if (crease_deg >= 180) light_width(data);
        float *out = static_cast<float *>(std::malloc(data.size() * sizeof(float) + 1));
        if (!out) throw std::bad_alloc();
        if (!data.empty()) std::memcpy(out, data.data(), data.size() * sizeof(float));
        *count = static_cast<int>(data.size());
        return out;
    } catch (const std::exception &e) {
        fail(SS_ERR_FAILED, e.what());
        return nullptr;
    }
}

float *ss_mesh_edge_data(const ss_mesh *m, double crease_deg, int *count) {
    if (count) *count = 0;
    if (!m || !count) {
        fail(SS_ERR_ARGS, "ss_mesh_edge_data: bad arguments");
        return nullptr;
    }
    try {
        const std::vector<float> data = ss::edge_data(m->mesh, crease_deg);
        float *out = static_cast<float *>(std::malloc(data.size() * sizeof(float) + 1));
        if (!out) throw std::bad_alloc();
        if (!data.empty()) std::memcpy(out, data.data(), data.size() * sizeof(float));
        *count = static_cast<int>(data.size());
        return out;
    } catch (const std::exception &e) {
        fail(SS_ERR_FAILED, e.what());
        return nullptr;
    }
}

float *ss_mesh_wire_data(const ss_mesh *m, int *count) {
    if (count) *count = 0;
    if (!m || !count) {
        fail(SS_ERR_ARGS, "ss_mesh_wire_data: bad arguments");
        return nullptr;
    }
    try {
        const std::vector<float> data = ss::wire_data(m->mesh);
        float *out = static_cast<float *>(std::malloc(data.size() * sizeof(float) + 1));
        if (!out) throw std::bad_alloc();
        if (!data.empty()) std::memcpy(out, data.data(), data.size() * sizeof(float));
        *count = static_cast<int>(data.size());
        return out;
    } catch (const std::exception &e) {
        fail(SS_ERR_FAILED, e.what());
        return nullptr;
    }
}

ss_mesh *ss_extrude_region(const ss_regions *r, int i, const ss_plane *p, double from, double to) {
    if (!r || !p || i < 0 || i >= ss_regions_count(r)) {
        fail(SS_ERR_ARGS, "ss_extrude_region: bad arguments");
        return nullptr;
    }
    return make([&] {
        std::vector<std::vector<double>> loops(static_cast<std::size_t>(ss_region_loop_count(r, i)));
        for (std::size_t k = 0; k < loops.size(); ++k) {
            loops[k].resize(2 * static_cast<std::size_t>(ss_region_loop(r, i, static_cast<int>(k), nullptr, 0)));
            ss_region_loop(r, i, static_cast<int>(k), loops[k].data(), static_cast<int>(loops[k].size() / 2));
        }
        return ss::extrude_loops(loops, p->origin, p->u, p->v, p->n, from, to);
    });
}

// web extrudeFaceBody (no draft): a straight block grown from (v > 0) or cut into (v < 0) flat face `face`, joined with the body.
ss_mesh *ss_mesh_extrude_face(const ss_mesh *m, int face, double v) {
    if (!m || !(std::fabs(v) > 1e-9)) { fail(SS_ERR_ARGS, "ss_mesh_extrude_face: bad arguments"); return nullptr; }
    const int nt = ss_mesh_triangle_count(m);
    std::vector<int> tf(static_cast<std::size_t>(nt));
    ss_mesh_tri_faces(m, tf.data(), nt);
    int tri = -1;
    for (int t = 0; t < nt; ++t) if (tf[t] == face) { tri = t; break; }
    ss_plane pl;
    const int need = tri >= 0 ? ss_mesh_flat_face(m, tri, &pl, nullptr, 0) : 0;
    if (need <= 0) { fail(SS_ERR_ARGS, "Push/pull works on flat faces"); return nullptr; }
    std::vector<double> d(static_cast<std::size_t>(need));
    ss_mesh_flat_face(m, tri, &pl, d.data(), need);
    std::vector<std::vector<double>> loops;
    std::size_t k = 1;
    for (int l = 0; l < static_cast<int>(d[0]); ++l) {
        const std::size_t np = static_cast<std::size_t>(d[k++]);
        loops.emplace_back(d.begin() + static_cast<long>(k), d.begin() + static_cast<long>(k + 2 * np));
        k += 2 * np;
    }
    const double eps = 1e-4, h = std::fabs(v);
    ss_mesh *prism = make([&] { return v > 0 ? ss::extrude_loops(loops, pl.origin, pl.u, pl.v, pl.n, -eps, h)
                                             : ss::extrude_loops(loops, pl.origin, pl.u, pl.v, pl.n, -h, eps); });
    if (!prism) return nullptr;
    ss_mesh *r = ss_boolean(m, prism, v > 0 ? SS_UNION : SS_SUBTRACT);
    ss_mesh_free(prism);
    return r;
}

void ss_free(void *p) { std::free(p); }

const char *ss_last_error(void) { return g_error.c_str(); }
int ss_last_error_code(void) { return g_error_code; }
int ss_last_engine(void) { return g_engine; }
const char *ss_last_fallback_reason(void) { return g_fallback_reason.c_str(); }

} // extern "C"
