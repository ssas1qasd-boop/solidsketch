// Sky mode (M10 Fix 2): 2D work on slices with Clipper2 (sscore_sky.h): offsets for Round and Shell (round and miter
// joins, outer loops and holes); polygon booleans come here when K4 needs them.
#include "sscore_sky.h"

#include <clipper2/clipper.h>
#include <manifold/cross_section.h>

#include <cstdlib>
#include <vector>

namespace {
constexpr int kPrecision = 4;  // Clipper2 works on integers: 0.0001 mm

Clipper2Lib::PathsD paths(const double *pts, const int *counts, int nloops) {
    Clipper2Lib::PathsD out;
    int k = 0;
    for (int i = 0; i < nloops; ++i) {
        Clipper2Lib::PathD p;
        for (int j = 0; j < counts[i]; ++j, ++k) p.emplace_back(pts[2 * k], pts[2 * k + 1]);
        out.push_back(std::move(p));
    }
    return out;
}
} // namespace

extern "C" int sscore_sky_offset(const double *pts, const int *counts, int nloops, double delta, int join, double miter_limit,
                                 double arc_tol, double **out_pts, int **out_counts) {
    if (!out_pts || !out_counts || nloops < 0 || (nloops > 0 && (!pts || !counts))) return -1;
    *out_pts = nullptr, *out_counts = nullptr;
    const Clipper2Lib::PathsD in = paths(pts, counts, nloops);
    const Clipper2Lib::PathsD r = Clipper2Lib::InflatePaths(in, delta, join == SKY_JOIN_MITER ? Clipper2Lib::JoinType::Miter : Clipper2Lib::JoinType::Round,
                                                            Clipper2Lib::EndType::Polygon, miter_limit > 2 ? miter_limit : 2.0, kPrecision,
                                                            arc_tol > 0 ? arc_tol : 0.01);
    if (r.empty()) return 0;
    std::size_t n = 0;
    for (const auto &p : r) n += p.size();
    *out_pts = static_cast<double *>(std::malloc(2 * n * sizeof(double)));
    *out_counts = static_cast<int *>(std::malloc(r.size() * sizeof(int)));
    if (!*out_pts || !*out_counts) { std::free(*out_pts), std::free(*out_counts); *out_pts = nullptr, *out_counts = nullptr; return -1; }
    std::size_t k = 0;
    for (std::size_t i = 0; i < r.size(); ++i) {
        (*out_counts)[i] = static_cast<int>(r[i].size());
        for (const auto &q : r[i]) (*out_pts)[2 * k] = q.x, (*out_pts)[2 * k + 1] = q.y, ++k;
    }
    return static_cast<int>(r.size());
}

extern "C" double sscore_sky_area(const double *pts, const int *counts, int nloops) {
    double a = 0;
    for (const auto &p : paths(pts, counts, nloops)) a += Clipper2Lib::Area(p);
    return a;
}

extern "C" double sscore_sky_cross_section_offset_area(const double *pts, const int *counts, int nloops, double delta) {
    manifold::Polygons poly;
    int k = 0;
    for (int i = 0; i < nloops; ++i) {
        manifold::SimplePolygon sp;
        for (int j = 0; j < counts[i]; ++j, ++k) sp.push_back({pts[2 * k], pts[2 * k + 1]});
        poly.push_back(sp);
    }
    const manifold::CrossSection cs(poly, manifold::CrossSection::FillRule::NonZero);
    return cs.Offset(delta, manifold::CrossSection::JoinType::Round, 2.0, 256).Area();  // 256 segments a circle
}
