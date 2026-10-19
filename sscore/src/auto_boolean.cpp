// The production boolean since the owner's decision of 2026-10-19 (docs/m4-phone-decision.md): Manifold first, CGAL
// only as a fallback, with a time limit and a cancel flag. Manifold's result is used if it passes a cheap check:
// closed, positive volume, and empty only where an empty result is plausible.
#include "geometry.hpp"
#include "sscore.h"

#include <CGAL/Bbox_3.h>
#include <CGAL/boost/graph/Euler_operations.h>
#include <CGAL/boost/graph/helpers.h>

#include <cstdio>
#include <new>
#include <string>

namespace ss {

thread_local ForceFail g_force_fail;

namespace {

// Memory guard. Peak heap per input triangle measured in the M4 benchmark on the owner's phone: Manifold about
// 0.65 KB (cases 22, 23); CGAL 2.2-2.9 KB (cases 14, 21, 25), more where many faces intersect. The triangle limits
// keep both near 350 MB when the free memory is unknown.
constexpr double kManifoldBytesPerTri = 700, kCgalBytesPerTri = 4000;
constexpr std::size_t kManifoldMaxTris = 500000, kCgalMaxTris = 80000;
constexpr const char *kOutOfMemory = "Not enough memory for this operation. Use fewer segments or close other apps.";

// Throws MemoryError if an engine needing bytes_per_tri for tris triangles is too big. lead starts the message.
void check_memory(std::size_t tris, double bytes_per_tri, std::size_t max_tris, long long available, const char *lead) {
    const double need = bytes_per_tri * static_cast<double>(tris), usable = static_cast<double>(available) / 4;
    char msg[320];
    if (available > 0 && need > usable)
        std::snprintf(msg, sizeof msg,
                      "%s about %.0f MB of memory, but only %.0f MB can be used safely (a quarter of the free memory). "
                      "Use fewer segments or close other apps.",
                      lead, need / 1048576, usable / 1048576);
    else if (tris > max_tris)
        std::snprintf(msg, sizeof msg, "%s too much memory: %zu triangles (limit %zu). Use fewer segments.", lead, tris,
                      max_tris);
    else
        return;
    throw MemoryError(msg);
}

CGAL::Bbox_3 bbox(const Mesh &m) {
    CGAL::Bbox_3 b;
    for (auto v : m.vertices()) b += m.point(v).bbox();
    return b;
}

bool inside(const CGAL::Bbox_3 &a, const CGAL::Bbox_3 &b) {
    for (int i = 0; i < 3; ++i)
        if (a.min(i) < b.min(i) || a.max(i) > b.max(i)) return false;
    return true;
}

// Can a op b be empty? Only then is an empty Manifold result accepted without asking CGAL. A subtraction can only
// be empty if a lies inside b, an intersection is surely empty if the boxes do not overlap; otherwise CGAL decides.
bool empty_plausible(const Mesh &a, const Mesh &b, Op op) {
    if (a.is_empty()) return op != Op::Union || b.is_empty();
    switch (op) {
    case Op::Union: return false;
    case Op::Subtract: return inside(bbox(a), bbox(b));
    case Op::Intersect: return b.is_empty() || !CGAL::do_overlap(bbox(a), bbox(b));
    }
    return false;
}

// Volume in double precision (Manifold's result has double coordinates; the sign is all that matters here).
double volume_double(const Mesh &m) {
    double v6 = 0;
    for (auto f : m.faces()) {
        double p[3][3];
        int k = 0;
        for (auto v : CGAL::vertices_around_face(m.halfedge(f), m)) {
            if (k == 3) break;
            const Point &q = m.point(v);
            p[k][0] = CGAL::to_double(q.x());
            p[k][1] = CGAL::to_double(q.y());
            p[k][2] = CGAL::to_double(q.z());
            ++k;
        }
        if (k < 3) continue;
        v6 += p[0][0] * (p[1][1] * p[2][2] - p[1][2] * p[2][1]) - p[0][1] * (p[1][0] * p[2][2] - p[1][2] * p[2][0]) +
              p[0][2] * (p[1][0] * p[2][1] - p[1][1] * p[2][0]);
    }
    return v6 / 6;
}

// Why Manifold's result cannot be used ("" if it can).
std::string problem(const Mesh &r, const Mesh &a, const Mesh &b, Op op) {
    if (r.is_empty()) return empty_plausible(a, b, op) ? "" : "Manifold: empty result where one was expected";
    if (!CGAL::is_closed(r)) return "Manifold: result is not closed";
    if (!(volume_double(r) > 0)) return "Manifold: result has no positive volume";
    return "";
}

Mesh run_manifold(const Mesh &a, const Mesh &b, Op op) {
    switch (g_force_fail.manifold) {
    case ForceFail::None: break;
    case ForceFail::Throw: throw std::runtime_error("Manifold: forced failure (test)");
    case ForceFail::Empty: return Mesh();
    case ForceFail::Open: {
        Mesh m = manifold_boolean(a, b, op);
        if (!m.is_empty()) CGAL::Euler::remove_face(m.halfedge(*m.faces().begin()), m);
        m.collect_garbage();
        return m;
    }
    }
    return manifold_boolean(a, b, op);
}

// CGAL's result holds lazily-exact coordinates that are slow to use later (checks, volume, the next boolean; see
// docs/BENCHMARK.md). Rounding them to doubles, as Manifold's results are, keeps the model fast.
Mesh rounded(Mesh m) {
    for (auto v : m.vertices()) {
        const Point &p = m.point(v);
        m.point(v) = Point(CGAL::to_double(p.x()), CGAL::to_double(p.y()), CGAL::to_double(p.z()));
    }
    return m;
}

} // namespace

Mesh auto_boolean(const Mesh &a, const Mesh &b, Op op, int fallback_ms, const std::atomic<bool> *cancel,
                  long long mem_available, AutoInfo &info) {
    info = AutoInfo();
    Interrupt stop;
    stop.cancel = cancel;
    stop.check();
    const std::size_t tris = a.number_of_faces() + b.number_of_faces();
    check_memory(tris, kManifoldBytesPerTri, kManifoldMaxTris, mem_available, "This operation needs");
    std::string why;
    try {
        if (g_force_fail.oom) throw std::bad_alloc();
        Mesh r = run_manifold(a, b, op);
        why = problem(r, a, b, op);
        if (why.empty()) {
            stop.check();  // cancelled while Manifold ran (one Manifold boolean cannot be stopped midway)
            info.engine = SS_ENGINE_MANIFOLD;
            return r;
        }
    } catch (const Interrupted &) {
        throw;
    } catch (const std::bad_alloc &) {
        info.fallback_reason = "Manifold: out of memory";
        throw MemoryError(kOutOfMemory);  // CGAL would need even more
    } catch (const std::exception &e) {
        why = e.what();
    }
    info.fallback_reason = why;
    stop.check();
    check_memory(tris, kCgalBytesPerTri, kCgalMaxTris, mem_available,
                 "Manifold could not do this operation, and the exact fallback engine (CGAL) would need");
    if (fallback_ms > 0) stop.deadline = std::chrono::steady_clock::now() + std::chrono::milliseconds(fallback_ms);
    try {
        if (g_force_fail.cgal) throw std::runtime_error("forced failure (test)");
        Mesh r = rounded(boolean_op(a, b, op, &stop));
        info.engine = SS_ENGINE_CGAL;
        return r;
    } catch (const Interrupted &) {
        throw;
    } catch (const std::bad_alloc &) {
        throw MemoryError(kOutOfMemory);
    } catch (const std::exception &e) {
        throw std::runtime_error(why + "; CGAL: " + e.what());
    }
}

} // namespace ss
