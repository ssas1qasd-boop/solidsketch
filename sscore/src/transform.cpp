// Moving and turning a body (milestone 6, step 6.3), as the web build v27 does it (reference/solidsketch_v27.html:
// rotMat, transMat, applyMat, transformSolid): a column-major 4x4 matrix applied to every vertex. A move (the linear
// part exactly the identity) is exact; a turn is worked out in double precision, as Manifold does, with matrix entries
// within 1e-12 of 0 or +-1 taken as exactly that, so quarter turns stay exact. A mirroring matrix turns the triangles
// round, so the body still faces outward.
#include "sscore.h"

#include "mesh_handle.hpp"
#include "facemove.hpp"

#include <CGAL/Polygon_mesh_processing/orientation.h>

#include <cmath>
#include <new>

namespace {

double clean(double x) {
    for (double r : {0.0, 1.0, -1.0})
        if (std::fabs(x - r) < 1e-12) return r;
    return x;
}

} // namespace

extern "C" {

void ss_mat_rotation(const double axis[3], double deg, const double c[3], double M[16]) {
    const double a = deg * 3.14159265358979323846 / 180, co = std::cos(a), si = std::sin(a), t = 1 - co;
    const double l = std::sqrt(axis[0] * axis[0] + axis[1] * axis[1] + axis[2] * axis[2]);
    const double x = l > 0 ? axis[0] / l : 0, y = l > 0 ? axis[1] / l : 0, z = l > 0 ? axis[2] / l : 1;
    const double R[9] = {t * x * x + co,     t * x * y + si * z, t * x * z - si * y, t * x * y - si * z, t * y * y + co,
                         t * y * z + si * x, t * x * z + si * y, t * y * z - si * x, t * z * z + co};
    const double tx = c[0] - (R[0] * c[0] + R[3] * c[1] + R[6] * c[2]);
    const double ty = c[1] - (R[1] * c[0] + R[4] * c[1] + R[7] * c[2]);
    const double tz = c[2] - (R[2] * c[0] + R[5] * c[1] + R[8] * c[2]);
    const double out[16] = {R[0], R[1], R[2], 0, R[3], R[4], R[5], 0, R[6], R[7], R[8], 0, tx, ty, tz, 1};
    for (int i = 0; i < 16; ++i) M[i] = out[i];
}

void ss_mat_apply(const double M[16], const double p[3], double out[3]) {
    const double x = p[0], y = p[1], z = p[2];
    out[0] = M[0] * x + M[4] * y + M[8] * z + M[12];
    out[1] = M[1] * x + M[5] * y + M[9] * z + M[13];
    out[2] = M[2] * x + M[6] * y + M[10] * z + M[14];
}

void ss_mat_mirror(const double p[3], const double n[3], double M[16]) {
    const double l = std::sqrt(n[0] * n[0] + n[1] * n[1] + n[2] * n[2]);
    const double u[3] = {l > 0 ? n[0] / l : 1, l > 0 ? n[1] / l : 0, l > 0 ? n[2] / l : 0};
    const double d = 2 * (p[0] * u[0] + p[1] * u[1] + p[2] * u[2]);
    for (int c = 0; c < 3; ++c)
        for (int r = 0; r < 3; ++r) M[4 * c + r] = (r == c ? 1 : 0) - 2 * u[r] * u[c];
    M[3] = M[7] = M[11] = 0;
    for (int r = 0; r < 3; ++r) M[12 + r] = d * u[r];
    M[15] = 1;
}

int ss_mirror_plane_line(const double a[3], const double b[3], const double ref_n[3], double p[3], double n[3]) {
    const double d[3] = {b[0] - a[0], b[1] - a[1], b[2] - a[2]};
    const double c[3] = {d[1] * ref_n[2] - d[2] * ref_n[1], d[2] * ref_n[0] - d[0] * ref_n[2], d[0] * ref_n[1] - d[1] * ref_n[0]};
    const double l = std::sqrt(c[0] * c[0] + c[1] * c[1] + c[2] * c[2]);
    const double dl = std::sqrt(d[0] * d[0] + d[1] * d[1] + d[2] * d[2]);
    if (!(dl > 0) || !(l > 1e-9 * dl)) return 0;
    for (int k = 0; k < 3; ++k) p[k] = a[k], n[k] = c[k] / l;
    return 1;
}

ss_mesh *ss_mesh_transform(const ss_mesh *m, const double M[16]) {
    if (!m || !M) return nullptr;
    for (int i = 0; i < 16; ++i)
        if (!std::isfinite(M[i])) return nullptr;
    try {
        double A[16];
        for (int i = 0; i < 16; ++i) A[i] = clean(M[i]);
        bool plain = true;  // moves, mirrors across an axis plane, quarter turns: only sums of coordinates
        for (int c = 0; c < 3; ++c)
            for (int r = 0; r < 3; ++r) plain = plain && (A[4 * c + r] == 0 || std::fabs(A[4 * c + r]) == 1);
        auto *out = new ss_mesh{m->mesh};
        auto &mesh = out->mesh;
        for (auto v : mesh.vertices()) {
            const ss::Point p = mesh.point(v);
            if (plain) {  // exact: a sum of exact numbers, so no sliver of the body can fold over
                const auto at = [&](int r) {
                    auto s = p.x() * 0 + A[12 + r];
                    for (int c = 0; c < 3; ++c)
                        if (A[4 * c + r] == 1) s = s + p[c];
                        else if (A[4 * c + r] == -1) s = s - p[c];
                    return s;
                };
                mesh.point(v) = ss::Point(at(0), at(1), at(2));
            } else {
                const double q[3] = {CGAL::to_double(p.x()), CGAL::to_double(p.y()), CGAL::to_double(p.z())};
                double r[3];
                ss_mat_apply(A, q, r);
                mesh.point(v) = ss::Point(r[0], r[1], r[2]);
            }
        }
        const double det = A[0] * (A[5] * A[10] - A[9] * A[6]) - A[4] * (A[1] * A[10] - A[9] * A[2]) +
                           A[8] * (A[1] * A[6] - A[5] * A[2]);
        if (det < 0) CGAL::Polygon_mesh_processing::reverse_face_orientations(mesh);
        out->lift = ss::carry_lift(m->lift, A);  // web carryRigid: a lifted hole goes with the body
        out->twist = ss::carry_twist(m->twist, A);  // owner 6.6g: a twist goes with it too
        out->run = m->run;  // the same triangles in the same order: the same runs
        if (!(std::fabs(det) > 1e-12) || ss_mesh_is_solid(out) != 1) {
            ss_mesh_free(out);
            return nullptr;
        }
        return out;
    } catch (const std::bad_alloc &) {
        return nullptr;
    } catch (...) {
        return nullptr;
    }
}

} // extern "C"
