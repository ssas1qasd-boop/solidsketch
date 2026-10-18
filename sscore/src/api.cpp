// C API over the CGAL implementation (geometry.hpp). No exception crosses this boundary.
#include "sscore.h"
#include "geometry.hpp"

#include <CGAL/Polygon_mesh_processing/measure.h>
#include <CGAL/Polygon_mesh_processing/orientation.h>
#include <CGAL/boost/graph/helpers.h>

#include <chrono>
#include <cstdlib>
#include <cstring>
#include <exception>
#include <string>
#include <utility>

namespace PMP = CGAL::Polygon_mesh_processing;

struct ss_mesh {
    ss::Mesh mesh;
};

namespace ss {
thread_local double g_kernel_ms = 0;
thread_local int g_boolean_count = 0;
} // namespace ss

namespace {

thread_local std::string g_error;

template <class F>
ss_mesh *make(F &&build) {
    try {
        g_error.clear();
        return new ss_mesh{build()};
    } catch (const std::exception &e) {
        g_error = e.what();
    } catch (...) {
        g_error = "unknown error";
    }
    return nullptr;
}

} // namespace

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

ss_mesh *ss_boolean(const ss_mesh *a, const ss_mesh *b, int op) {
    if (!a || !b || op < SS_UNION || op > SS_INTERSECT) {
        g_error = "ss_boolean: bad arguments";
        return nullptr;
    }
    return make([&] { return ss::boolean_op(a->mesh, b->mesh, static_cast<ss::Op>(op)); });
}

ss_mesh *ss_boolean_engine(int engine, const ss_mesh *a, const ss_mesh *b, int op) {
    if (!a || !b || op < SS_UNION || op > SS_INTERSECT || (engine != SS_ENGINE_CGAL && engine != SS_ENGINE_MANIFOLD)) {
        g_error = "ss_boolean_engine: bad arguments";
        return nullptr;
    }
    const ss::Op o = static_cast<ss::Op>(op);
    if (engine == SS_ENGINE_MANIFOLD) return make([&] { return ss::manifold_boolean(a->mesh, b->mesh, o); });
    return make([&] {  // the same call as ss_boolean, timed for the benchmark
        const auto t0 = std::chrono::steady_clock::now();
        ss::Mesh r = ss::boolean_op(a->mesh, b->mesh, o);
        ss::g_kernel_ms += std::chrono::duration<double, std::milli>(std::chrono::steady_clock::now() - t0).count();
        ++ss::g_boolean_count;
        return r;
    });
}

void ss_mesh_free(ss_mesh *m) { delete m; }

int ss_mesh_triangle_count(const ss_mesh *m) { return m ? static_cast<int>(m->mesh.number_of_faces()) : 0; }

double ss_mesh_volume(const ss_mesh *m) {
    if (!m || m->mesh.is_empty()) return 0.0;
    try {
        return CGAL::to_double(PMP::volume(m->mesh));
    } catch (const std::exception &e) {
        g_error = e.what();
        return 0.0;
    }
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

float *ss_mesh_render_data(const ss_mesh *m, double crease_deg, int *count) {
    if (count) *count = 0;
    if (!m || !count) {
        g_error = "ss_mesh_render_data: bad arguments";
        return nullptr;
    }
    try {
        const std::vector<float> data = ss::render_data(m->mesh, crease_deg);
        float *out = static_cast<float *>(std::malloc(data.size() * sizeof(float) + 1));
        if (!out) throw std::bad_alloc();
        if (!data.empty()) std::memcpy(out, data.data(), data.size() * sizeof(float));
        *count = static_cast<int>(data.size());
        return out;
    } catch (const std::exception &e) {
        g_error = e.what();
        return nullptr;
    }
}

void ss_free(void *p) { std::free(p); }

const char *ss_last_error(void) { return g_error.c_str(); }

} // extern "C"
