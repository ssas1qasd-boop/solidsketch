// M10 Sky tests (included in tests.cpp's case list). K2: frame, refinement, Twist golden vs the HTML (0.1 mm on the
// column), property tests on four bodies that are not columns (revolved, through-hole, branched, filleted).
        {"sky K2: frame of a 10 x 10 x 60 column is Z from its bottom middle; refinement keeps it closed with the same volume", [] {
             Outcome o = checks();
             const P c = box(-5, -5, 0, 10, 10, 60);
             double f[SKY_FRAME];
             expect(o, sscore_sky_frame(c.get(), -1, f) == 1, "a frame");
             expect(o, std::fabs(f[0]) < 1e-12 && std::fabs(f[1]) < 1e-12 && std::fabs(f[2]) < 1e-12 && f[5] == 1 && f[6] == 1 && f[10] == 1 &&
                           std::fabs(f[12] - 60) < 1e-12, "origin (0,0,0), t = Z, u = X, v = Y, length 60");
             double fx[SKY_FRAME];
             sscore_sky_frame(c.get(), 0, fx);
             expect(o, fx[3] == 1 && fx[7] == 1 && fx[11] == 1 && std::fabs(fx[0] + 5) < 1e-12 && std::fabs(fx[12] - 10) < 1e-12, "axis X: t = X, u = Y, v = Z");
             const P r = own(sscore_sky_refine(c.get(), f, 1.0 / 64, nullptr, 0));
             expect(o, r && ss_mesh_is_solid(r.get()) == 1, "refined body closed");
             if (r) {
                 expect(o, std::fabs(ss_mesh_volume(r.get()) - 6000) < 1e-6, "volume 6000 after refinement: " + std::to_string(ss_mesh_volume(r.get())));
                 double *vp = nullptr; int *tv = nullptr, nv = 0, nt = 0;
                 ss_mesh_encode(r.get(), &vp, &nv, &tv, &nt);
                 double worst = 0;
                 for (int k = 0; k < 3 * nt; k += 3)
                     for (int e = 0; e < 3; ++e) worst = std::max(worst, std::fabs(vp[3 * tv[k + e] + 2] - vp[3 * tv[k + (e + 1) % 3] + 2]));
                 expect(o, worst <= 60.0 / 64 + 1e-9, "no edge spans more than 60/64 along Z (worst " + std::to_string(worst) + ")");
                 std::fprintf(stderr, "    column refined: %d triangles, worst span %.4f mm\n", nt, worst);
                 ss_free(vp); ss_free(tv);
             }
             return o;
         }, false},
        {"sky K2: Twist golden, video 04 on the HTML (-720 deg from 0.30): the column's ring corners within 0.1 mm", [] {
             Outcome o = checks();
#include "sky_golden_twist.inc"
             const P c = box(-5, -5, 0, 10, 10, 60);
             double f[SKY_FRAME];
             sscore_sky_frame(c.get(), -1, f);
             const double op[3] = {SKY_OP_TWIST, kTwistT0, kTwistTh};
             // the deformer on every HTML ring: the HTML corner is one of the four base corners moved
             double worst = 0;
             for (int k = 0; k < kTwistPts; ++k) {
                 const double s = kTwistRing[k][0] / kTwistN;
                 double best = 1e300;
                 for (int j = 0; j < 4; ++j) {
                     const double base[3] = {j & 1 ? 5.0 : -5.0, j & 2 ? 5.0 : -5.0, s * 60}, *h = &kTwistRing[k][1];
                     double q[3];
                     sscore_sky_points(f, op, 3, base, 1, q);
                     best = std::min(best, std::hypot(q[0] - h[0], q[1] - h[1], q[2] - h[2]));
                 }
                 worst = std::max(worst, best);
             }
             expect(o, worst <= 0.1, "deformer vs HTML rings: worst " + std::to_string(worst) + " mm");
             // the refined, twisted body: closed, and its corner vertices on the HTML's rings at the same height
             const double frac = sscore_sky_frac(c.get(), f, op, 3, 0.01);
             double kinks[4];
             const int nk = sscore_sky_kinks(op, 3, kinks, 4);
             const P r = own(sscore_sky_refine(c.get(), f, frac, kinks, nk));
             const P t = own(r ? sscore_sky_apply(r.get(), f, op, 3, 0) : nullptr);
             expect(o, t && ss_mesh_is_solid(t.get()) == 1, "twisted body closed");
             double wm = 0;
             int matched = 0, wk = 0;
             if (t) {
                 double *vp = nullptr; int *tv = nullptr, nv = 0, nt = 0;
                 ss_mesh_encode(t.get(), &vp, &nv, &tv, &nt);
                 // every HTML ring corner: its distance to the body's surface (point to triangle)
                 auto ptTri = [](const double *p, const double *a, const double *b, const double *c) {
                     double ab[3], ac[3], ap[3];
                     for (int j = 0; j < 3; ++j) ab[j] = b[j] - a[j], ac[j] = c[j] - a[j], ap[j] = p[j] - a[j];
                     auto d3 = [](const double *x, const double *y) { return x[0] * y[0] + x[1] * y[1] + x[2] * y[2]; };
                     const double d1 = d3(ab, ap), d2 = d3(ac, ap), aa = d3(ab, ab), bb = d3(ac, ac), abac = d3(ab, ac);
                     const double den = aa * bb - abac * abac;
                     double v = den > 0 ? (bb * d1 - abac * d2) / den : 0, w = den > 0 ? (aa * d2 - abac * d1) / den : 0;
                     if (v < 0 || w < 0 || v + w > 1) {  // outside: the nearest of the three edges
                         auto seg = [&](const double *x, const double *y) {
                             double xy[3], xp[3];
                             for (int j = 0; j < 3; ++j) xy[j] = y[j] - x[j], xp[j] = p[j] - x[j];
                             const double t = std::max(0.0, std::min(1.0, d3(xy, xp) / std::max(1e-300, d3(xy, xy))));
                             return std::hypot(xp[0] - t * xy[0], xp[1] - t * xy[1], xp[2] - t * xy[2]);
                         };
                         return std::min({seg(a, b), seg(b, c), seg(c, a)});
                     }
                     return std::hypot(ap[0] - v * ab[0] - w * ac[0], ap[1] - v * ab[1] - w * ac[1], ap[2] - v * ab[2] - w * ac[2]);
                 };
                 for (int k = 0; k < kTwistPts; ++k) {
                     const double *h = &kTwistRing[k][1];
                     double best = 1e300;
                     for (int q = 0; q < 3 * nt; q += 3)
                         best = std::min(best, ptTri(h, &vp[3 * tv[q]], &vp[3 * tv[q + 1]], &vp[3 * tv[q + 2]]));
                     if (best > wm) wk = k;
                     wm = std::max(wm, best), ++matched;
                 }
                 std::fprintf(stderr, "    worst at HTML ring %g: (%.3f %.3f %.3f)\n", kTwistRing[wk][0], kTwistRing[wk][1], kTwistRing[wk][2], kTwistRing[wk][3]);
                 const double vol = ss_mesh_volume(t.get());
                 std::fprintf(stderr, "    twisted column: slices of %.4f mm, %d triangles, volume %.3f (exact 6000; the HTML's quads %.1f), %d HTML corners on the surface, worst %.5f mm\n",
                              frac * 60, nt, vol, kTwistHtmlVol, matched, wm);
                 // a twist keeps the volume (6000); a twisted quad between two rings is two flat triangles, so the body is a little
                 // smaller (one diagonal) or larger (the other): the HTML's own quads give +1.7 %, these -1.7 %, both within 2 %
                 expect(o, std::fabs(vol - 6000) <= 0.02 * 6000, "volume within 2 % of 6000: " + std::to_string(vol));
                 ss_free(vp); ss_free(tv);
             }
             expect(o, matched == kTwistPts && wm <= 0.1, "mesh vs HTML rings: worst " + std::to_string(wm) + " mm on " + std::to_string(matched) + " corners");
             return o;
         }, false},
        {"sky K2: Twist properties on four bodies that are not columns (revolved, through-hole, branched, filleted)", [] {
             Outcome o = checks();
             std::vector<std::pair<std::string, P>> bodies;
             {
                 const double loop[] = {3, 0, 6, 0, 8, 12, 6, 24, 4, 30, 3, 30};  // a vase wall: r, z
                 const double org[3] = {0, 0, 0}, U[3] = {1, 0, 0}, V[3] = {0, 1, 0}, N[3] = {0, 0, 1};
                 char err[200] = "";
                 bodies.emplace_back("revolved", own(ss_revolve(loop, 6, 360, 0, org, U, V, N, err, sizeof err)));
             }
             bodies.emplace_back("through-hole", op(box(0, 0, 0, 20, 12, 40), cyl(10, 6, -1, 3, 42, 32), SS_SUBTRACT));
             bodies.emplace_back("branched", op(box(0, 0, 0, 8, 8, 40), box(-10, 0, 25, 28, 8, 6), SS_UNION));
             {
                 const P b = box(0, 0, 0, 12, 12, 36);
                 int chains[1] = {0}, warn = 0;
                 char err[200] = "";
                 bodies.emplace_back("filleted", own(ss_mesh_fillet_edges(b.get(), chains, 1, 0, 2, 0, 0, 0, 0, &warn, err, sizeof err)));
             }
             for (auto &[name, b] : bodies) {
                 if (!b) { expect(o, false, name + ": no test body (" + std::string(ss_last_error()) + ")"); continue; }
                 double f[SKY_FRAME];
                 sscore_sky_frame(b.get(), -1, f);
                 const double k02 = 0.2;
                 const P r = own(sscore_sky_refine(b.get(), f, 1.0 / 64, &k02, 1));
                 expect(o, r && ss_mesh_is_solid(r.get()) == 1, name + ": refined body closed");
                 if (!r) continue;
                 const double v0 = ss_mesh_volume(b.get());
                 // zero twist = unchanged
                 const double z[3] = {SKY_OP_TWIST, 0.2, 0};
                 const P u = own(sscore_sky_apply(r.get(), f, z, 3, 0));
                 expect(o, u && std::fabs(ss_mesh_volume(u.get()) - v0) <= 1e-6 * v0, name + ": zero twist keeps the volume");
                 // a moderate twist: closed, volume within 1 %, no self-intersection
                 const double tw[3] = {SKY_OP_TWIST, 0.2, kPi / 3};
                 const P t = own(sscore_sky_apply(r.get(), f, tw, 3, 0));
                 expect(o, t && ss_mesh_is_solid(t.get()) == 1, name + ": twisted 60 deg is a closed solid");
                 if (!t) continue;
                 const double v1 = ss_mesh_volume(t.get());
                 expect(o, std::fabs(v1 - v0) <= 0.01 * v0, name + ": volume " + std::to_string(v1) + " vs " + std::to_string(v0));
                 const bool si = CGAL::Polygon_mesh_processing::does_self_intersect(t->mesh);
                 if (si) std::fprintf(stderr, "    %s: base self-intersects %d, refined %d, zero twist %d\n", name.c_str(),
                                      (int)CGAL::Polygon_mesh_processing::does_self_intersect(b->mesh), (int)CGAL::Polygon_mesh_processing::does_self_intersect(r->mesh),
                                      u ? (int)CGAL::Polygon_mesh_processing::does_self_intersect(u->mesh) : -1);
                 if (si) {
                     std::vector<std::pair<ss::Mesh::Face_index, ss::Mesh::Face_index>> pr;
                     CGAL::Polygon_mesh_processing::self_intersections(t->mesh, std::back_inserter(pr));
                     std::fprintf(stderr, "    %s: %zu pairs\n", name.c_str(), pr.size());
                     for (std::size_t q = 0; q < pr.size() && q < 6; ++q)
                         for (auto fc : {pr[q].first, pr[q].second}) {
                             std::fprintf(stderr, "      f%u:", (unsigned)fc);
                             for (auto hv : CGAL::vertices_around_face(t->mesh.halfedge(fc), t->mesh)) {
                                 const auto &pt = t->mesh.point(hv);
                                 std::fprintf(stderr, " (%.3f %.3f %.3f)", CGAL::to_double(pt.x()), CGAL::to_double(pt.y()), CGAL::to_double(pt.z()));
                             }
                             std::fprintf(stderr, "\n");
                         }
                     for (double deg : {5.0, 15.0, 30.0, 45.0}) {
                         const double tw2[3] = {SKY_OP_TWIST, 0.2, deg * kPi / 180};
                         const P t2 = own(sscore_sky_apply(r.get(), f, tw2, 3, 0));
                         std::fprintf(stderr, "      %g deg: self-intersection %d\n", deg, t2 ? (int)CGAL::Polygon_mesh_processing::does_self_intersect(t2->mesh) : -1);
                     }
                 }
                 expect(o, !si, name + ": twisted body intersects itself");
                 std::fprintf(stderr, "    %-12s %6d triangles refined, volume %.3f -> %.3f (%+.3f %%), self-intersection %s\n", name.c_str(),
                              ss_mesh_triangle_count(r.get()), v0, v1, (v1 - v0) / v0 * 100, si ? "YES" : "no");
             }
             return o;
         }, false},
