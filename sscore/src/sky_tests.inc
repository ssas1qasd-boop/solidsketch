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
        // ---- K3 (agent A, branch sky-a): the other deformers ----
        {"sky K3: golden vs the HTML (videos 02, 03, 05-08, 19): Spin, Bulge, Bend, Neck, belly, Bend from a point, Taper, Stretch, Wave on the column within 0.1 mm", [] {
             Outcome o = checks();
#include "sky_golden_k3.inc"
             const P c = box(-5, -5, 0, 10, 10, 60);
             for (const K3Golden &g : kK3) {
                 std::vector<sky_op> ops(g.nops);
                 for (int i = 0; i < g.nops; ++i) {
                     sky_op &q = ops[i];
                     q = sky_op{};
                     q.type = static_cast<int>(g.ops[i][0]);
                     for (int k = 0; k < 4; ++k) q.region[k] = g.ops[i][1 + k];
                     for (int k = 0; k < 8; ++k) q.p[k] = g.ops[i][5 + k];
                     for (int k = 0; k < 3; ++k) q.axis[3 + k] = g.ops[i][13 + k];
                 }
                 // the forward map on every HTML ring corner (the base corner (5a, 5b, 60 s))
                 std::vector<double> pts(3 * g.n);
                 for (int k = 0; k < g.n; ++k) pts[3 * k] = 5 * g.ring[k][1], pts[3 * k + 1] = 5 * g.ring[k][2], pts[3 * k + 2] = 60 * g.ring[k][0];
                 const int fw = skycore_forward_points(c.get(), ops.data(), g.nops, pts.data(), g.n, pts.data());
                 double worst = 0;
                 for (int k = 0; k < g.n; ++k)
                     worst = std::max(worst, std::hypot(pts[3 * k] - g.ring[k][3], pts[3 * k + 1] - g.ring[k][4], pts[3 * k + 2] - g.ring[k][5]));
                 expect(o, fw == 1 && worst <= 0.1, std::string(g.name) + ": deformer vs HTML rings, worst " + std::to_string(worst) + " mm");
                 // the shown mesh: closed, every HTML corner on its surface
                 const P s = own(skycore_eval(c.get(), ops.data(), g.nops, 0, 0.01, nullptr));
                 expect(o, s && ss_mesh_is_solid(s.get()) == 1, std::string(g.name) + ": shown column closed (" + ss_last_error() + ")");
                 if (!s) continue;
                 double *vp = nullptr; int *tv = nullptr, nv = 0, nt = 0;
                 ss_mesh_encode(s.get(), &vp, &nv, &tv, &nt);
                 auto d3 = [](const double *x, const double *y) { return x[0] * y[0] + x[1] * y[1] + x[2] * y[2]; };
                 auto ptTri = [&](const double *p, const double *a, const double *b, const double *cc) {
                     double ab[3], ac[3], ap[3];
                     for (int j = 0; j < 3; ++j) ab[j] = b[j] - a[j], ac[j] = cc[j] - a[j], ap[j] = p[j] - a[j];
                     const double d1 = d3(ab, ap), d2 = d3(ac, ap), aa = d3(ab, ab), bb = d3(ac, ac), abac = d3(ab, ac), den = aa * bb - abac * abac;
                     const double v = den > 0 ? (bb * d1 - abac * d2) / den : -1, w = den > 0 ? (aa * d2 - abac * d1) / den : -1;
                     if (v < 0 || w < 0 || v + w > 1) {
                         auto seg = [&](const double *x, const double *y) {
                             double xy[3], xp[3];
                             for (int j = 0; j < 3; ++j) xy[j] = y[j] - x[j], xp[j] = p[j] - x[j];
                             const double t = std::max(0.0, std::min(1.0, d3(xy, xp) / std::max(1e-300, d3(xy, xy))));
                             return std::hypot(xp[0] - t * xy[0], xp[1] - t * xy[1], xp[2] - t * xy[2]);
                         };
                         return std::min({seg(a, b), seg(b, cc), seg(cc, a)});
                     }
                     return std::hypot(ap[0] - v * ab[0] - w * ac[0], ap[1] - v * ab[1] - w * ac[1], ap[2] - v * ab[2] - w * ac[2]);
                 };
                 double wm = 0;
                 for (int k = 0; k < g.n; ++k) {
                     const double *h = &g.ring[k][3];
                     double best = 1e300;
                     for (int q = 0; q < 3 * nt; q += 3) {
                         const double *a = &vp[3 * tv[q]], *b = &vp[3 * tv[q + 1]], *cc = &vp[3 * tv[q + 2]];
                         bool far = false;
                         for (int j = 0; j < 3 && !far; ++j) far = h[j] < std::min({a[j], b[j], cc[j]}) - 0.5 || h[j] > std::max({a[j], b[j], cc[j]}) + 0.5;
                         if (!far) best = std::min(best, ptTri(h, a, b, cc));
                     }
                     wm = std::max(wm, best);
                 }
                 expect(o, wm <= 0.1, std::string(g.name) + ": HTML corners on the shown surface, worst " + std::to_string(wm) + " mm");
                 std::fprintf(stderr, "    %-11s %d ops: rings worst %.4f mm, mesh worst %.4f mm, %d triangles, volume %.1f mm3\n", g.name, g.nops, worst, wm, nt,
                              ss_mesh_volume(s.get()));
                 ss_free(vp); ss_free(tv);
             }
             return o;
         }, false},
        {"sky K3: properties on four bodies that are not columns (revolved, through-hole, branched, filleted): every K3 op at zero = unchanged, closed, volume bounds, no self-intersection at moderate values", [] {
             Outcome o = checks();
             std::vector<std::pair<std::string, P>> bodies;
             {
                 const double loop[] = {3, 0, 6, 0, 8, 12, 6, 24, 4, 30, 3, 30};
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
             struct Case { const char *name; int type; double r0, r1, p0, p1, p2; double zero0; double vlo, vhi; };
             // zero0: the value of p[0] that means no change (Push: p0 = p1 = 0, Wave: p1 = 0); vlo / vhi: the volume ratio bounds
             // (a push or a bend keeps each section full size across the curved centerline, as the HTML: a push adds volume)
             const Case cs[] = {
                 {"taper 0.7", SKY_OP_TAPER, 0.3, 0, 0.7, 0, 0, 1, 0.45, 0.95},
                 {"neck 0.6", SKY_OP_NECK, 0.5, 0, 0.6, 0, 0, 1, 0.6, 0.99},
                 {"belly 1.4", SKY_OP_NECK, 0.5, 0, 1.4, 0, 0, 1, 1.01, 1.6},
                 {"wave 4 x 0.1", SKY_OP_WAVE, 0, 0, 4, 0.1, 0, 0, 0.95, 1.06},
                 {"push 6 mm both pinned", SKY_OP_PUSH, 0.5, 3, 6, 0, 0, 0, 1.0, 1.15},
                 {"push 6 mm bottom pinned", SKY_OP_PUSH, 0.6, 1, 0, 6, 0, 0, 1.0, 1.1},
                 {"bend 0.4 rad", SKY_OP_BEND, 0.3, 0, 0.4, 1, 0, 0, 0.97, 1.03},
                 {"stretch 1.3", SKY_OP_STRETCH, 0, 0, 1.3, 0, 0, 1, 1.25, 1.35},
                 {"spin 40 deg", SKY_OP_SPIN, 0, 0, 0.7, 0, 0, 0, 0.999999, 1.000001},
             };
             for (auto &[name, b] : bodies) {
                 if (!b) { expect(o, false, name + ": no test body (" + std::string(ss_last_error()) + ")"); continue; }
                 double f[SKY_FRAME];
                 sscore_sky_frame(b.get(), -1, f);
                 const double v0 = ss_mesh_volume(b.get());
                 for (const Case &c : cs) {
                     sky_op q{};
                     q.type = c.type;
                     for (int k = 0; k < 3; ++k) q.axis[3 + k] = f[3 + k];
                     if (c.type == SKY_OP_SPIN) { q.axis[3] = 0.3, q.axis[4] = -0.5, q.axis[5] = 0.8; }  // a view direction across the body
                     q.region[0] = c.r0, q.region[1] = c.r1, q.p[0] = c.p0, q.p[1] = c.p1, q.p[2] = c.p2;
                     sky_op z = q;  // zero
                     if (c.type == SKY_OP_PUSH) z.p[0] = z.p[1] = 0;
                     else if (c.type == SKY_OP_WAVE) z.p[1] = 0;
                     else z.p[0] = c.zero0;
                     const P u = own(skycore_eval(b.get(), &z, 1, 0, 0.01, nullptr));
                     expect(o, u && std::fabs(ss_mesh_volume(u.get()) - v0) <= 1e-6 * v0, name + " " + c.name + ": zero keeps the volume");
                     const P t = own(skycore_eval(b.get(), &q, 1, 0, 0.01, nullptr));
                     expect(o, t && ss_mesh_is_solid(t.get()) == 1, name + " " + c.name + ": a closed solid (" + ss_last_error() + ")");
                     if (!t) continue;
                     const double v1 = ss_mesh_volume(t.get());
                     expect(o, v1 >= c.vlo * v0 && v1 <= c.vhi * v0, name + " " + c.name + ": volume ratio " + std::to_string(v1 / v0));
#ifdef SS_HOST_TESTS
                     const bool si = CGAL::Polygon_mesh_processing::does_self_intersect(t->mesh);
                     expect(o, !si, name + " " + c.name + ": intersects itself");
#else
                     const bool si = false;
#endif
                     // the inverse takes the shown vertices back to the base and forward again (the pick map's inverse)
                     double *vp = nullptr; int *tv = nullptr, nv = 0, nt = 0;
                     ss_mesh_encode(t.get(), &vp, &nv, &tv, &nt);
                     std::vector<double> back(vp, vp + 3 * nv), again(3 * nv);
                     skycore_inverse_points(b.get(), &q, 1, back.data(), nv, back.data());
                     skycore_forward_points(b.get(), &q, 1, back.data(), nv, again.data());
                     double rt = 0;
                     for (int k = 0; k < 3 * nv; ++k) rt = std::max(rt, std::fabs(again[k] - vp[k]));
                     expect(o, rt < 1e-6, name + " " + c.name + ": forward(inverse(shown)) = shown, worst " + std::to_string(rt));
                     ss_free(vp); ss_free(tv);
                     std::fprintf(stderr, "    %-12s %-24s %7d triangles, volume x %.4f, self-intersection %s, round trip %.1e mm\n", name.c_str(), c.name, nt, v1 / v0,
                                  si ? "YES" : "no", rt);
                 }
             }
             return o;
         }, false},
        // ---- end K3 ----
