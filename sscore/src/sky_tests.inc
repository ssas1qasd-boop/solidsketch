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
#ifdef SS_HOST_TESTS  // CGAL's self-intersection test: the PC runner only (the app's library stays without it)
                 const bool si = CGAL::Polygon_mesh_processing::does_self_intersect(t->mesh);
                 expect(o, !si, name + ": twisted body intersects itself");
#else
                 const bool si = false;
#endif
                 std::fprintf(stderr, "    %-12s %6d triangles refined, volume %.3f -> %.3f (%+.3f %%), self-intersection %s\n", name.c_str(),
                              ss_mesh_triangle_count(r.get()), v0, v1, (v1 - v0) / v0 * 100, si ? "YES" : "no");
             }
             return o;
         }, false},
        {"sky Fix 2: Clipper2 offsets (square +1 / -1 mm miter and round, a shape with a hole, sharp corners, a thin wall) and Manifold CrossSection on the same Clipper2", [] {
             Outcome o = checks();
             struct R { int n = 0; double area = 0; double *p = nullptr; int *c = nullptr; ~R() { ss_free(p); ss_free(c); } };
             auto off = [](const std::vector<double> &pts, const std::vector<int> &cnt, double d, int join, R &r) {
                 r.n = sscore_sky_offset(pts.data(), cnt.data(), static_cast<int>(cnt.size()), d, join, 2, 0.001, &r.p, &r.c);
                 r.area = r.n > 0 ? sscore_sky_area(r.p, r.c, r.n) : 0;
             };
             auto near = [&](double a, double b, double tol, const std::string &what) {
                 expect(o, std::fabs(a - b) <= tol, what + ": " + std::to_string(a) + " vs " + std::to_string(b));
                 std::fprintf(stderr, "    %-48s %10.4f (expected %10.4f)\n", what.c_str(), a, b);
             };
             const std::vector<double> sq = {0, 0, 10, 0, 10, 10, 0, 10};
             { R r; off(sq, {4}, 1, SKY_JOIN_MITER, r); near(r.area, 144, 1e-3, "square +1 miter (12 x 12)"); expect(o, r.n == 1, "one loop"); }
             { R r; off(sq, {4}, -1, SKY_JOIN_MITER, r); near(r.area, 64, 1e-3, "square -1 miter (8 x 8)"); }
             { R r; off(sq, {4}, 1, SKY_JOIN_ROUND, r); near(r.area, 140 + kPi, 0.01, "square +1 round (100 + 40 + pi)"); }
             { R r; off(sq, {4}, -1, SKY_JOIN_ROUND, r); near(r.area, 64, 1e-3, "square -1 round (8 x 8)"); }
             // 20 x 20 with a 10 x 10 hole (clockwise)
             const std::vector<double> holed = {0, 0, 20, 0, 20, 20, 0, 20, 5, 5, 5, 15, 15, 15, 15, 5};
             { R r; off(holed, {4, 4}, 1, SKY_JOIN_MITER, r); near(r.area, 22 * 22 - 8 * 8, 1e-3, "holed +1 miter (22^2 - 8^2)"); expect(o, r.n == 2, "outer + hole"); }
             { R r; off(holed, {4, 4}, -1, SKY_JOIN_MITER, r); near(r.area, 18 * 18 - 12 * 12, 1e-3, "holed -1 miter (18^2 - 12^2)"); expect(o, r.n == 2, "outer + hole"); }
             { R r; off(holed, {4, 4}, -2.4, SKY_JOIN_MITER, r); near(r.area, 15.2 * 15.2 - 14.8 * 14.8, 1e-3, "holed -2.4 (a 0.2 mm ring left)"); }
             { R r; off(holed, {4, 4}, -2.6, SKY_JOIN_MITER, r); expect(o, r.n == 0, "holed -2.6: the 5 mm wall is gone (" + std::to_string(r.n) + " loops)"); }
             // a sharp spike (10 degrees): the miter is cut at 2 x delta, the round join is smaller still
             const std::vector<double> spike = {0, 0, 40, 3.5, 0, 7};
             { R m, rd; off(spike, {3}, 1, SKY_JOIN_MITER, m); off(spike, {3}, 1, SKY_JOIN_ROUND, rd);
               double xmax = 0; for (int i = 0; i < m.c[0]; ++i) xmax = std::max(xmax, m.p[2 * i]);
               expect(o, xmax <= 40 + 2 * 1 + 1e-6 && m.c[0] > 3, "miter cut at the spike: tip x " + std::to_string(xmax));
               expect(o, rd.area < m.area && rd.area > 140, "round spike area under the miter one");
               std::fprintf(stderr, "    spike +1: miter tip x %.4f, %d points; round area %.4f < miter %.4f\n", xmax, m.c[0], rd.area, m.area); }
             // a thin wall 20 x 1: -0.4 leaves 19.2 x 0.2, -0.6 leaves nothing
             const std::vector<double> wall = {0, 0, 20, 0, 20, 1, 0, 1};
             { R r; off(wall, {4}, -0.4, SKY_JOIN_MITER, r); near(r.area, 19.2 * 0.2, 1e-3, "thin wall -0.4 (19.2 x 0.2)"); }
             { R r; off(wall, {4}, -0.6, SKY_JOIN_MITER, r); expect(o, r.n == 0, "thin wall -0.6 is empty"); }
             const int c4[1] = {4};
             near(sscore_sky_cross_section_offset_area(sq.data(), c4, 1, 1), 140 + kPi, 0.01, "Manifold CrossSection square +1 round");
             return o;
         }, false},
        {"sky K2 layer: skycore_eval = the HTML's video 04 column (0.1 mm), parent map + inverse land on the base, an early op changed after a later fillet", [] {
             Outcome o = checks();
#include "sky_golden_twist.inc"
             const P c = box(-5, -5, 0, 10, 10, 60);
             sky_op tw{};
             tw.type = SKY_OP_TWIST; tw.axis[5] = 1; tw.region[0] = kTwistT0; tw.region[1] = 1; tw.p[0] = kTwistTh;
             int *par = nullptr;
             const P s = own(skycore_eval(c.get(), &tw, 1, 0, 0.01, &par));
             expect(o, s && ss_mesh_is_solid(s.get()) == 1, "shown column closed");
             if (!s) { ss_free(par); return o; }
             double *vp = nullptr, *bp = nullptr; int *tv = nullptr, *bt = nullptr, nv = 0, nt = 0, bn = 0, btn = 0;
             ss_mesh_encode(s.get(), &vp, &nv, &tv, &nt);
             ss_mesh_encode(c.get(), &bp, &bn, &bt, &btn);
             // the HTML's ring corners on the shown surface: nearest shown vertex of the same height band is enough here
             double worst = 0;
             for (int k = 0; k < kTwistPts; ++k) {
                 double best = 1e300;
                 const double *h = &kTwistRing[k][1];
                 for (int q = 0; q < 3 * nt; q += 3) {
                     const double *a = &vp[3 * tv[q]], *b = &vp[3 * tv[q + 1]], *d = &vp[3 * tv[q + 2]];
                     const double zlo = std::min({a[2], b[2], d[2]}) - 1e-9, zhi = std::max({a[2], b[2], d[2]}) + 1e-9;
                     if (h[2] < zlo || h[2] > zhi) continue;
                     // distance from h to the segment where this triangle crosses the plane z = h[2] (or its points)
                     for (int e = 0; e < 3; ++e) {
                         const double *p0 = &vp[3 * tv[q + e]], *p1 = &vp[3 * tv[q + (e + 1) % 3]];
                         if ((p0[2] - h[2]) * (p1[2] - h[2]) > 0 || p0[2] == p1[2]) continue;
                         const double t = (h[2] - p0[2]) / (p1[2] - p0[2]);
                         best = std::min(best, std::hypot(p0[0] + t * (p1[0] - p0[0]) - h[0], p0[1] + t * (p1[1] - p0[1]) - h[1]));
                     }
                 }
                 worst = std::max(worst, best);
             }
             expect(o, worst <= 0.1, "HTML ring corners on the shown surface: worst " + std::to_string(worst) + " mm");
             // every shown triangle's corners, taken back by the inverse, lie on its parent base triangle (the pick map)
             std::vector<double> cen(9 * nt);
             for (int q = 0; q < nt; ++q)
                 for (int c3 = 0; c3 < 3; ++c3)
                     for (int j = 0; j < 3; ++j) cen[9 * q + 3 * c3 + j] = vp[3 * tv[3 * q + c3] + j];
             const int exact = skycore_inverse_points(c.get(), &tw, 1, cen.data(), 3 * nt, cen.data());
             double off = 0;
             for (int q3 = 0; q3 < 3 * nt; ++q3) {
                 const int q = q3 / 3;
                 const int b = par[q];
                 const double *a = &bp[3 * bt[3 * b]], *b1 = &bp[3 * bt[3 * b + 1]], *b2 = &bp[3 * bt[3 * b + 2]];
                 double u[3], v[3], n[3];
                 for (int j = 0; j < 3; ++j) u[j] = b1[j] - a[j], v[j] = b2[j] - a[j];
                 n[0] = u[1] * v[2] - u[2] * v[1], n[1] = u[2] * v[0] - u[0] * v[2], n[2] = u[0] * v[1] - u[1] * v[0];
                 const double nl = std::hypot(n[0], n[1], n[2]);
                 off = std::max(off, std::fabs(((cen[3 * q3] - a[0]) * n[0] + (cen[3 * q3 + 1] - a[1]) * n[1] + (cen[3 * q3 + 2] - a[2]) * n[2]) / nl));
             }
             expect(o, exact == 1 && off < 1e-6, "pick map: inverse of every shown corner is on its parent base triangle (worst " + std::to_string(off) + " mm)");
             std::fprintf(stderr, "    eval: %d shown triangles from %d base; HTML corners worst %.4f mm; pick map worst %.2e mm\n", nt, btn, worst, off);
             ss_free(vp); ss_free(tv); ss_free(bp); ss_free(bt); ss_free(par);
             // no bake: twist 90 deg, then a fillet on the base, then the early twist changed to 45 deg = eval(fillet(base), 45)
             const P bx = box(0, 0, 0, 12, 12, 36);
             int ch[1] = {0}, warn = 0; char err[200] = "";
             const P f1 = own(ss_mesh_fillet_edges(bx.get(), ch, 1, 0, 2, 0, 0, 0, 0, &warn, err, sizeof err));
             sky_op t2{}; t2.type = SKY_OP_TWIST; t2.axis[5] = 1; t2.region[0] = 0.2; t2.region[1] = 1; t2.p[0] = kPi / 2;
             const P s90 = own(skycore_eval(bx.get(), &t2, 1, 0, 0.01, nullptr));
             t2.p[0] = kPi / 4;
             const P s45 = own(f1 ? skycore_eval(f1.get(), &t2, 1, 0, 0.01, nullptr) : nullptr);
             const P again = own(f1 ? skycore_eval(f1.get(), &t2, 1, 0, 0.01, nullptr) : nullptr);
             expect(o, s90 && s45 && again && ss_mesh_is_solid(s45.get()) == 1, "twist 90, fillet on the base, twist changed to 45: closed");
             if (s45 && again) {
                 double *a1 = nullptr, *a2 = nullptr; int *t1 = nullptr, *t3 = nullptr, n1 = 0, n2 = 0, m1 = 0, m2 = 0;
                 ss_mesh_encode(s45.get(), &a1, &n1, &t1, &m1); ss_mesh_encode(again.get(), &a2, &n2, &t3, &m2);
                 bool same = n1 == n2 && m1 == m2;
                 for (int i = 0; same && i < 3 * n1; ++i) same = a1[i] == a2[i];
                 expect(o, same, "the same base + ops give the same mesh, bit for bit");
                 std::fprintf(stderr, "    no bake: fillet volume %.3f, its twist 45 deg %.3f (%d triangles), twist 90 on the box %.3f\n",
                              ss_mesh_volume(f1.get()), ss_mesh_volume(s45.get()), m1, ss_mesh_volume(s90.get()));
                 ss_free(a1); ss_free(a2); ss_free(t1); ss_free(t3);
             }
             return o;
         }, false},
        {"sky K2 layer: re-apply time on a 50,000-triangle body (twist 90 deg; live preview and checked)", [] {
             Outcome o = checks();
             const P sp = sph(0, 0, 0, 20, 160, 158);
             const int nb = ss_mesh_triangle_count(sp.get());
             sky_op tw{}; tw.type = SKY_OP_TWIST; tw.axis[5] = 1; tw.region[0] = 0.1; tw.region[1] = 1; tw.p[0] = kPi / 2;
             double ms[2] = {0, 0}; int nt[2] = {0, 0};
             for (int live = 1; live >= 0; --live) {
                 const auto t0 = std::chrono::steady_clock::now();
                 const P s = own(skycore_eval(sp.get(), &tw, 1, live, 0.01, nullptr));
                 ms[live] = std::chrono::duration<double, std::milli>(std::chrono::steady_clock::now() - t0).count();
                 nt[live] = s ? ss_mesh_triangle_count(s.get()) : -1;
                 expect(o, s != nullptr, live ? "live eval" : "checked eval");
             }
             std::fprintf(stderr, "    base %d triangles -> shown %d; live (no check) %.1f ms, checked %.1f ms (this PC; phone NOT VERIFIED)\n", nb, nt[0], ms[1], ms[0]);
             expect(o, nb >= 50000, "base has 50,000 triangles or more: " + std::to_string(nb));
             return o;
         }, false},
// ---- K7 / K8 (agent D): the contact engine on real geometry, flag ops ----
        {"sky K7 contact: collide on meshes (apart, flush faces, touching edge, overlap 0.5 mm, inside, ball in an L-shaped notch)", [] {
             Outcome o = checks();
             const P a = box(0, 0, 0, 10, 10, 10);
             const double o0[3] = {0, 0, 0}, ofar[3] = {15, 0, 0}, oflush[3] = {10, 0, 0}, oedge[3] = {10, 10, 0}, oin[3] = {9.5, 2, 2};
             const P b = box(0, 0, 0, 10, 10, 10), small = box(3, 3, 3, 2, 2, 2);
             expect(o, skycore_collide(a.get(), b.get(), ofar, 1e-6) == 0, "apart");
             expect(o, skycore_collide(a.get(), b.get(), oflush, 1e-6) == 0, "flush faces do not collide");
             expect(o, skycore_collide(a.get(), b.get(), oedge, 1e-6) == 0, "an edge touching does not collide");
             expect(o, skycore_collide(a.get(), b.get(), oin, 1e-6) == 1, "0.5 mm into the face collides");
             expect(o, skycore_collide(a.get(), small.get(), o0, 1e-6) == 1, "a small box inside collides (no crossing surfaces)");
             // an L: the box with its top corner cut away (x > 4, z > 4); a 4 mm ball there overlaps the boxes, not the body
             const P L = op(box(0, 0, 0, 10, 10, 10), box(4, -1, 4, 7, 12, 7), SS_SUBTRACT);
             const P ball = sph(0, 0, 0, 2, 32, 16);
             const double inNotch[3] = {7.5, 5, 7.5}, intoWall[3] = {5, 5, 7.5};
             expect(o, skycore_collide(L.get(), ball.get(), inNotch, 1e-6) == 0, "a ball in the notch: boxes overlap, the meshes do not");
             expect(o, skycore_collide(L.get(), ball.get(), intoWall, 1e-6) == 1, "the same ball pushed into the wall collides");
             return o;
         }, false},
        {"sky K7 contact: gap along a direction (face to face, a turned cube's edge, crossing bars, into an L-shaped notch, nothing in the way)", [] {
             Outcome o = checks();
             const P a = box(0, 0, 0, 10, 10, 10), b = box(0, 0, 0, 4, 4, 4);
             const double mx[3] = {-1, 0, 0}, mz[3] = {0, 0, -1}, pz[3] = {0, 0, 1};
             const double o1[3] = {25, 3, 3};
             const double g1 = skycore_gap(a.get(), b.get(), o1, mx, 100);
             expect(o, std::fabs(g1 - 15) < 1e-9, "face to face: 15 mm (" + std::to_string(g1) + ")");
             expect(o, std::fabs(skycore_gap(a.get(), b.get(), o1, pz, 100) - 100) < 1e-12, "nothing in the way: max");
             // a 4 mm cube turned 45 deg about X, its lowest edge 20 mm above the top: gap = 20
             double M[16];
             const double ax[3] = {1, 0, 0}, c[3] = {2, 2, 2};
             ss_mat_rotation(ax, 45, c, M);
             const P t = own(ss_mesh_transform(b.get(), M));
             const double o2[3] = {3, 3, 10 + 20 + 2 * std::sqrt(2.0) - 2};
             const double g2 = skycore_gap(a.get(), t.get(), o2, mz, 100);
             expect(o, std::fabs(g2 - 20) < 1e-9, "turned cube's edge onto the top: 20 mm (" + std::to_string(g2) + ")");
             // crossing bars: a bar along X on the top, a bar along Y 5 mm above it, moving down: only edges meet
             const P rx = box(0, 4.5, 10, 10, 1, 1), ry = box(4.5, 0, 0, 1, 10, 1);
             const double o3[3] = {0, 0, 16};
             const double g3 = skycore_gap(rx.get(), ry.get(), o3, mz, 100);
             expect(o, std::fabs(g3 - 5) < 1e-9, "crossing bars: 5 mm (" + std::to_string(g3) + ")");
             double R[16];
             const double zz[3] = {0, 0, 1}, cc[3] = {5, 5, 10};
             ss_mat_rotation(zz, 30, cc, R);
             const P rx30 = own(ss_mesh_transform(rx.get(), R));
             const double g4 = skycore_gap(rx30.get(), ry.get(), o3, mz, 100);
             expect(o, std::fabs(g4 - 5) < 1e-9, "bars crossing at 30 deg (edge on edge): 5 mm (" + std::to_string(g4) + ")");
             // into the notch of the L from above: the boxes overlap already (box gap 0), the real gap is 2 mm onto the floor
             const P L = op(box(0, 0, 0, 10, 10, 10), box(4, -1, 4, 7, 12, 7), SS_SUBTRACT);
             const double o5[3] = {5, 3, 6};
             const double g5 = skycore_gap(L.get(), b.get(), o5, mz, 100);
             expect(o, std::fabs(g5 - 2) < 1e-9, "into the notch: 2 mm (" + std::to_string(g5) + ")");
             return o;
         }, false},
        {"sky K7 contact: time on two 50,000-triangle spheres (collide and gap, BVH)", [] {
             Outcome o = checks();
             const P s = sph(0, 0, 0, 20, 160, 158);
             const double off[3] = {39.9, 0, 0}, apart[3] = {45, 0, 0}, mx[3] = {-1, 0, 0};
             const auto t0 = std::chrono::steady_clock::now();
             const int c1 = skycore_collide(s.get(), s.get(), off, 1e-6);
             const auto t1 = std::chrono::steady_clock::now();
             const double g = skycore_gap(s.get(), s.get(), apart, mx, 100);
             const auto t2 = std::chrono::steady_clock::now();
             const double ms1 = std::chrono::duration<double, std::milli>(t1 - t0).count(), ms2 = std::chrono::duration<double, std::milli>(t2 - t1).count();
             std::fprintf(stderr, "    %d triangles each: collide %.1f ms, gap %.1f ms (= %.4f mm; 5 mm on the true spheres) (this PC; phone NOT VERIFIED)\n",
                          ss_mesh_triangle_count(s.get()), ms1, ms2, g);
             expect(o, c1 == 1, "0.1 mm overlap collides");
             expect(o, g > 4.9 && g < 5.1, "gap about 5 mm: " + std::to_string(g));
             return o;
         }, false},
        {"sky K7 flags: lock / group ops carry no geometry (eval, forward and inverse skip them)", [] {
             Outcome o = checks();
             const P c = box(-5, -5, 0, 10, 10, 60);
             sky_op ops[3]{};
             ops[0].type = SKY_OP_LOCK;
             ops[1].type = SKY_OP_TWIST; ops[1].axis[5] = 1; ops[1].region[0] = 0.2; ops[1].region[1] = 1; ops[1].p[0] = 1.0;
             ops[2].type = SKY_OP_GROUP; ops[2].p[0] = 7;
             int *par = nullptr;
             const P f = own(skycore_eval(c.get(), ops, 1, 0, 0.01, &par));
             expect(o, f && ss_mesh_triangle_count(f.get()) == ss_mesh_triangle_count(c.get()) && std::fabs(ss_mesh_volume(f.get()) - 6000) < 1e-9, "lock only = the base");
             ss_free(par);
             const P t1 = own(skycore_eval(c.get(), ops, 3, 0, 0.01, nullptr)), t2 = own(skycore_eval(c.get(), ops + 1, 1, 0, 0.01, nullptr));
             expect(o, t1 && t2 && ss_mesh_triangle_count(t1.get()) == ss_mesh_triangle_count(t2.get()) &&
                           std::fabs(ss_mesh_volume(t1.get()) - ss_mesh_volume(t2.get())) < 1e-9, "twist + lock + group = twist");
             const double p[3] = {5, 5, 50};
             double a[3], b[3], q[3];
             skycore_forward_points(c.get(), ops, 3, p, 1, a);
             skycore_forward_points(c.get(), ops + 1, 1, p, 1, b);
             expect(o, std::fabs(a[0] - b[0]) + std::fabs(a[1] - b[1]) + std::fabs(a[2] - b[2]) < 1e-12, "forward skips the flags");
             expect(o, skycore_inverse_points(c.get(), ops, 3, a, 1, q) == 1 && std::fabs(q[0] - 5) + std::fabs(q[1] - 5) + std::fabs(q[2] - 50) < 1e-9, "inverse skips the flags");
             return o;
         }, false},
