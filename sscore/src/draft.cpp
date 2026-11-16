// Stretch body with a tilted wall (web v27 draftMatrix, line 5429): the matrix that moves a flat face out by `distance`
// along its normal and scales its outline about its centre so the side walls lean by draft_deg from their base.
#include "sscore.h"

#include <algorithm>
#include <cmath>
#include <set>
#include <tuple>
#include <vector>

extern "C" int ss_mesh_draft_matrix(const ss_mesh *m, int face, double distance, double draft_deg, double out[16], double *base_h) {
    if (!m || !out) return 0;
    double *vp = nullptr;
    int *tv = nullptr, nv = 0, nt = 0;
    if (!ss_mesh_encode(m, &vp, &nv, &tv, &nt)) return 0;
    std::vector<int> tf(nt);
    const int got = ss_mesh_tri_faces(m, tf.data(), nt);
    int tri0 = -1;
    for (int t = 0; t < nt && t < got; ++t) if (tf[t] == face) { tri0 = t; break; }
    ss_plane pl;
    const int need = tri0 >= 0 ? ss_mesh_flat_face(m, tri0, &pl, nullptr, 0) : 0;
    if (need <= 0) { ss_free(vp); ss_free(tv); return 0; }
    std::vector<double> loops(need);
    ss_mesh_flat_face(m, tri0, &pl, loops.data(), need);
    const double *n = pl.n;
    // the face's vertices, the wall faces round it and how far back along the normal each reaches: the nearest is the base
    std::vector<char> on(nv, 0);
    for (int t = 0; t < nt; ++t) if (tf[t] == face) for (int e = 0; e < 3; ++e) on[tv[3 * t + e]] = 1;
    auto depth = [&](int i) { return (pl.origin[0] - vp[3 * i]) * n[0] + (pl.origin[1] - vp[3 * i + 1]) * n[1] + (pl.origin[2] - vp[3 * i + 2]) * n[2]; };
    std::set<int> walls;
    for (int t = 0; t < nt; ++t) {
        const int a = on[tv[3 * t]], b = on[tv[3 * t + 1]], c = on[tv[3 * t + 2]];
        if ((a || b || c) && !(a && b && c)) walls.insert(tf[t]);
    }
    std::vector<std::pair<int, double>> reach;
    for (int w : walls) {
        double r = 0;
        for (int t = 0; t < nt; ++t) if (tf[t] == w) for (int e = 0; e < 3; ++e) r = std::max(r, depth(tv[3 * t + e]));
        reach.push_back({w, r});
    }
    double H = INFINITY;
    for (auto &p : reach) if (p.second > 1e-9 && p.second < H) H = p.second;
    if (!std::isfinite(H)) H = 0;
    ss_free(vp);
    ss_free(tv);
    // the outer loop: the largest by area; its area-weighted centre and inradius (2 area / perimeter), web regionShape
    const int nl = static_cast<int>(loops[0]);
    size_t k = 1;
    double bestA = -1, cx = 0, cy = 0, inr = 1e-6;
    for (int l = 0; l < nl; ++l) {
        const int np = static_cast<int>(loops[k++]);
        const double *P = &loops[k];
        k += 2 * np;
        double a = 0, x = 0, y = 0, per = 0;
        for (int i = 0; i < np; ++i) {
            const double *p = P + 2 * i, *q = P + 2 * ((i + 1) % np);
            const double c = p[0] * q[1] - q[0] * p[1];
            a += c;
            x += (p[0] + q[0]) * c;
            y += (p[1] + q[1]) * c;
            per += std::hypot(q[0] - p[0], q[1] - p[1]);
        }
        a /= 2;
        if (std::fabs(a) > bestA) {
            bestA = std::fabs(a);
            cx = a ? x / (6 * a) : P[0];
            cy = a ? y / (6 * a) : P[1];
            inr = std::max(1e-6, 2 * std::fabs(a) / std::max(per, 1e-9));
        }
    }
    const double sc = std::max(0.02, 1 - std::max(0.0, H + distance) * std::tan(draft_deg * M_PI / 180) / inr);
    double C0[3];
    for (int r = 0; r < 3; ++r) C0[r] = pl.origin[r] + cx * pl.u[r] + cy * pl.v[r];
    double A[3][3];
    for (int r = 0; r < 3; ++r) for (int q = 0; q < 3; ++q) A[r][q] = (r == q ? sc : 0) + (1 - sc) * n[r] * n[q];
    double tr[3];
    for (int r = 0; r < 3; ++r) tr[r] = C0[r] - (A[r][0] * C0[0] + A[r][1] * C0[1] + A[r][2] * C0[2]) + distance * n[r];
    const double M[16] = {A[0][0], A[1][0], A[2][0], 0, A[0][1], A[1][1], A[2][1], 0, A[0][2], A[1][2], A[2][2], 0, tr[0], tr[1], tr[2], 1};
    std::copy(M, M + 16, out);
    if (base_h) *base_h = H;
    return 1;
}
