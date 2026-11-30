// M10 Sky K4 host tests: cases 1200..1299 (docs/sky/RANGES.md). Entries like sky_tests.inc.
        // ---- K4 (agent B): the slicer effects (Round, Shell, Hole, Emboss; sky_slicer.cpp) ----
        {"sky K4: slicer effects on the 10 x 10 x 60 column: volumes, closed, zero = unchanged, parent map (-1 only on new faces)", [] {
             Outcome o = checks();
             const P c = box(-5, -5, 0, 10, 10, 60);
             auto mk = [](int type, double p0) { sky_op s{}; s.type = type; s.axis[5] = 1; s.region[1] = 1; s.p[0] = p0; return s; };
             struct Case { const char *name; sky_op op; double vol, tol; };
             sky_op em{}; em.type = SKY_OP_EMBOSS; em.axis[5] = 1; em.region[0] = 3; em.region[2] = 0.35; em.region[3] = 0.3;
             const double ep[6] = {-3, -2, 0, 2, 3, -2};
             std::copy(ep, ep + 6, em.p);
             const double seg = std::hypot(3, 4), embVol = 2 * seg * 0.35 * 0.3;  // two ribbons above the top (the joint overlaps a little)
             const Case cases[] = {
                 {"round 0", mk(SKY_OP_ROUND, 0), 6000, 1e-6},
                 {"round 0.5", mk(SKY_OP_ROUND, 0.5), 60 * (100 - (4 - kPi) * 2.5 * 2.5), 0.003},
                 {"round 1", mk(SKY_OP_ROUND, 1), 60 * kPi * 25, 0.004},
                 {"shell 1 mm", mk(SKY_OP_SHELL, 1), 6000 - 8 * 8 * 59, 1e-3},
                 {"hole r 3", mk(SKY_OP_HOLE, 3), 6000 - 60 * 20 * 9 * std::sin(2 * kPi / 40), 1e-6},  // a 40-gon (0.01 mm chords)
                 {"emboss", em, 6000 + embVol, 0.2 * embVol / 6000 + 1e-4},
             };
             for (const Case &k : cases) {
                 int *par = nullptr;
                 const auto t0 = std::chrono::steady_clock::now();
                 const P s = own(skycore_eval(c.get(), &k.op, 1, 0, 0.01, &par));
                 const double ms = std::chrono::duration<double, std::milli>(std::chrono::steady_clock::now() - t0).count();
                 expect(o, s && ss_mesh_is_solid(s.get()) == 1, std::string(k.name) + ": closed solid (" + ss_last_error() + ")");
                 if (!s) { ss_free(par); continue; }
                 const double v = ss_mesh_volume(s.get());
                 expect(o, std::fabs(v - k.vol) <= k.tol * k.vol, std::string(k.name) + ": volume " + std::to_string(v) + " vs " + std::to_string(k.vol));
                 const int nt = ss_mesh_triangle_count(s.get());
                 int neg = 0;
                 for (int t = 0; t < nt; ++t) neg += par[t] < 0;
                 const bool newFaces = k.op.type != SKY_OP_ROUND && (k.op.p[0] != 0 || k.op.type == SKY_OP_EMBOSS);
                 expect(o, newFaces ? (neg > 0 && neg < nt) : neg == 0, std::string(k.name) + ": " + std::to_string(neg) + " of " + std::to_string(nt) + " triangles only in the result");
                 std::fprintf(stderr, "    %-10s volume %10.3f (expected %10.3f, %+.4f %%), %6d triangles, %5d new (parent -1), %.1f ms\n", k.name, v, k.vol,
                              (v - k.vol) / k.vol * 100, nt, neg, ms);
                 ss_free(par);
             }
             return o;
         }, false},
        {"sky K4: golden vs the HTML (videos 09, 10, 17, 18 on the column): Round, Shell, Hole, Emboss surface points within 0.1 mm", [] {
             Outcome o = checks();
#include "sky_golden_k4.inc"
             const P c = box(-5, -5, 0, 10, 10, 60);
             auto ptTri = [](const double *p, const double *a, const double *b, const double *d) {
                 double ab[3], ac[3], ap[3];
                 for (int j = 0; j < 3; ++j) ab[j] = b[j] - a[j], ac[j] = d[j] - a[j], ap[j] = p[j] - a[j];
                 auto d3 = [](const double *x, const double *y) { return x[0] * y[0] + x[1] * y[1] + x[2] * y[2]; };
                 const double d1 = d3(ab, ap), d2 = d3(ac, ap), aa = d3(ab, ab), bb = d3(ac, ac), abac = d3(ab, ac), den = aa * bb - abac * abac;
                 const double v = den > 0 ? (bb * d1 - abac * d2) / den : -1, w = den > 0 ? (aa * d2 - abac * d1) / den : -1;
                 if (v >= 0 && w >= 0 && v + w <= 1) return std::hypot(ap[0] - v * ab[0] - w * ac[0], ap[1] - v * ab[1] - w * ac[1], ap[2] - v * ab[2] - w * ac[2]);
                 auto seg = [&](const double *x, const double *y) {
                     double xy[3], xp[3];
                     for (int j = 0; j < 3; ++j) xy[j] = y[j] - x[j], xp[j] = p[j] - x[j];
                     const double t = std::max(0.0, std::min(1.0, d3(xy, xp) / std::max(1e-300, d3(xy, xy))));
                     return std::hypot(xp[0] - t * xy[0], xp[1] - t * xy[1], xp[2] - t * xy[2]);
                 };
                 return std::min({seg(a, b), seg(b, d), seg(d, a)});
             };
             auto check = [&](const char *name, const sky_op *ops, int n, const double (*pts)[3], int np) {
                 const P s = own(skycore_eval(c.get(), ops, n, 0, 0.01, nullptr));
                 expect(o, s && ss_mesh_is_solid(s.get()) == 1, std::string(name) + ": closed (" + ss_last_error() + ")");
                 if (!s) return;
                 double *vp = nullptr; int *tv = nullptr, nv = 0, nt = 0;
                 ss_mesh_encode(s.get(), &vp, &nv, &tv, &nt);
                 double worst = 0; int wk = 0;
                 for (int k = 0; k < np; ++k) {
                     double best = 1e300;
                     for (int q = 0; q < 3 * nt; q += 3) best = std::min(best, ptTri(pts[k], &vp[3 * tv[q]], &vp[3 * tv[q + 1]], &vp[3 * tv[q + 2]]));
                     if (best > worst) worst = best, wk = k;
                 }
                 expect(o, worst <= 0.1, std::string(name) + ": HTML points on the native surface, worst " + std::to_string(worst) + " mm");
                 std::fprintf(stderr, "    %-8s %4d HTML points, worst %.4f mm at (%.3f %.3f %.3f); %d triangles, volume %.3f\n", name, np, worst,
                              pts[wk][0], pts[wk][1], pts[wk][2], nt, ss_mesh_volume(s.get()));
                 ss_free(vp); ss_free(tv);
             };
             auto mk = [](int type, double p0) { sky_op s{}; s.type = type; s.axis[5] = 1; s.region[1] = 1; s.p[0] = p0; return s; };
             const sky_op r = mk(SKY_OP_ROUND, kK4Round), sh = mk(SKY_OP_SHELL, kK4Shell * 5), ho = mk(SKY_OP_HOLE, kK4Hole * 5);
             check("round", &r, 1, kK4RoundPts, kK4RoundN);
             check("shell", &sh, 1, kK4ShellPts, kK4ShellN);
             check("hole", &ho, 1, kK4HolePts, kK4HoleN);
             // Emboss: the HTML stroke as native ops (pieces of 4 points, as SkySlicerTool makes them); width 0.07, height 0.06 x 5 mm
             std::vector<sky_op> em;
             for (int i = 0; i < kK4EmbN - 1;) {
                 const int n = std::min(4, kK4EmbN - i);
                 sky_op e{}; e.type = SKY_OP_EMBOSS; e.axis[5] = 1; e.region[0] = n; e.region[1] = 1; e.region[2] = 0.35; e.region[3] = 0.3;
                 for (int j = 0; j < n; ++j) e.p[2 * j] = kK4Emb[i + j][0], e.p[2 * j + 1] = kK4Emb[i + j][1];
                 em.push_back(e);
                 i += n - 1;
             }
             check("emboss", em.data(), static_cast<int>(em.size()), kK4EmbTop, kK4EmbTopN);
             std::fprintf(stderr, "    HTML amounts: round %.4f, shell %.4f (wall %.3f mm), hole %.4f (radius %.3f mm); emboss %d points -> %zu ops\n",
                          kK4Round, kK4Shell, kK4Shell * 5, kK4Hole, kK4Hole * 5, kK4EmbN, em.size());
             return o;
         }, false},
        {"sky K4: properties on four bodies that are not columns (revolved, through-hole, branched, filleted): zero = unchanged, closed, volume bounds, no self-intersection", [] {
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
             for (auto &[name, b] : bodies) {
                 if (!b) { expect(o, false, name + ": no test body"); continue; }
                 double f[SKY_FRAME];
                 sscore_sky_frame(b.get(), -1, f);
                 // half width across (HTML hx, hz): the smaller half extent on u, v
                 double *vp = nullptr; int *tv = nullptr, nv = 0, nt = 0;
                 ss_mesh_encode(b.get(), &vp, &nv, &tv, &nt);
                 double hu = 0, hv = 0;
                 for (int k = 0; k < nv; ++k) {
                     const double d[3] = {vp[3 * k] - f[0], vp[3 * k + 1] - f[1], vp[3 * k + 2] - f[2]};
                     hu = std::max(hu, std::fabs(d[0] * f[6] + d[1] * f[7] + d[2] * f[8])), hv = std::max(hv, std::fabs(d[0] * f[9] + d[1] * f[10] + d[2] * f[11]));
                 }
                 ss_free(vp); ss_free(tv);
                 const double h = std::min(hu, hv), v0 = ss_mesh_volume(b.get()), len = f[12];
                 auto mk = [&](int type, double p0) { sky_op s{}; s.type = type; std::copy(f, f + SKY_FRAME, s.axis); s.region[1] = 1; s.p[0] = p0; return s; };
                 sky_op em{}; em.type = SKY_OP_EMBOSS; std::copy(f, f + SKY_FRAME, em.axis); em.region[0] = 3; em.region[2] = 0.07 * h; em.region[3] = 0.06 * h;
                 const double ep[6] = {-0.6 * h, -0.4 * h, 0, 0.4 * h, 0.6 * h, -0.4 * h};
                 std::copy(ep, ep + 6, em.p);
                 const double ribbons = 2 * std::hypot(0.6 * h, 0.8 * h) * 0.07 * h * 0.06 * h;
                 struct C { const char *what; sky_op op; double lo, hi; };
                 const C cs[] = {
                     {"round 0", mk(SKY_OP_ROUND, 0), v0, v0}, {"shell 0", mk(SKY_OP_SHELL, 0), v0, v0}, {"hole 0", mk(SKY_OP_HOLE, 0), v0, v0},
                     {"round 0.5", mk(SKY_OP_ROUND, 0.5), 0.6 * v0, 1.005 * v0},
                     {"round 1", mk(SKY_OP_ROUND, 1), 0.4 * v0, 1.005 * v0},
                     {"shell 0.15h", mk(SKY_OP_SHELL, 0.15 * h), 0.05 * v0, v0 * (1 - 1e-6)},
                     {"hole 0.3h", mk(SKY_OP_HOLE, 0.3 * h), v0 - kPi * 0.09 * h * h * len * 1.01, v0},
                     {"emboss", em, v0, v0 + ribbons * 1.01},
                 };
                 for (const C &k : cs) {
                     const P s = own(skycore_eval(b.get(), &k.op, 1, 0, 0.01, nullptr));
                     expect(o, s && ss_mesh_is_solid(s.get()) == 1, name + " " + k.what + ": closed (" + ss_last_error() + ")");
                     if (!s) continue;
                     const double v = ss_mesh_volume(s.get());
                     const bool zero = k.lo == k.hi;
                     if (zero) expect(o, v == v0 && ss_mesh_triangle_count(s.get()) == nt, name + " " + k.what + ": unchanged");
                     else expect(o, v >= k.lo - 1e-9 && v <= k.hi + 1e-9, name + " " + k.what + ": volume " + std::to_string(v) + " in [" + std::to_string(k.lo) + ", " + std::to_string(k.hi) + "]");
#ifdef SS_HOST_TESTS
                     const bool si = CGAL::Polygon_mesh_processing::does_self_intersect(s->mesh);
                     expect(o, !si, name + " " + k.what + ": intersects itself");
#else
                     const bool si = false;
#endif
                     if (!zero) std::fprintf(stderr, "    %-12s %-11s volume %10.3f -> %10.3f (%+7.2f %%), %6d triangles, self-intersection %s\n", name.c_str(), k.what, v0, v,
                                             (v - v0) / v0 * 100, ss_mesh_triangle_count(s.get()), si ? "YES" : "no");
                 }
             }
             return o;
         }, false},
        {"sky K4: Clipper2 cases in the slicer: thin walls (Round to a stadium, Shell that fits, Shell too thick refused), a square tube (holes)", [] {
             Outcome o = checks();
             auto mk = [](int type, double p0) { sky_op s{}; s.type = type; s.axis[5] = 1; s.region[1] = 1; s.p[0] = p0; return s; };
             struct C { const char *what; const ss_mesh *body; sky_op op; double vol, tol; };
             const P wall = box(0, 0, 0, 20, 1, 30);
             const P tube = op(box(0, 0, 0, 20, 20, 30), box(5, 5, -1, 10, 10, 32), SS_SUBTRACT);
             const C cs[] = {
                 {"thin wall, round 1 (a stadium, r 0.5)", wall.get(), mk(SKY_OP_ROUND, 1), 30 * (20 - (4 - kPi) * 0.25), 0.003},
                 {"thin wall, shell 0.3 (19.4 x 0.4 inside)", wall.get(), mk(SKY_OP_SHELL, 0.3), 600 - 19.4 * 0.4 * 29.7, 0.002},
                 {"thin wall, shell 0.6 (too thick: refused)", wall.get(), mk(SKY_OP_SHELL, 0.6), -1, 0},
                 {"square tube, shell 1 (cavity 12..18)", tube.get(), mk(SKY_OP_SHELL, 1), 9000 - 180 * 29, 0.002},
                 {"square tube, round 1 (outer corners r 2.5, the hole's stay)", tube.get(), mk(SKY_OP_ROUND, 1), 30 * (300 - (4 - kPi) * 6.25), 0.004},
                 {"square tube, hole r 4 (inside the hole: no change)", tube.get(), mk(SKY_OP_HOLE, 4), 9000, 1e-9},
             };
             for (const C &k : cs) {
                 if (!k.body) { expect(o, false, std::string(k.what) + ": no body"); continue; }
                 const P s = own(skycore_eval(k.body, &k.op, 1, 0, 0.01, nullptr));
                 if (k.vol < 0) {
                     expect(o, !s && std::string(ss_last_error()).size() > 0, std::string(k.what) + ": refused with a message");
                     std::fprintf(stderr, "    %-58s refused: %s\n", k.what, ss_last_error());
                     continue;
                 }
                 expect(o, s && ss_mesh_is_solid(s.get()) == 1, std::string(k.what) + ": closed (" + ss_last_error() + ")");
                 if (!s) continue;
                 const double v = ss_mesh_volume(s.get());
                 expect(o, std::fabs(v - k.vol) <= k.tol * k.vol + 1e-9, std::string(k.what) + ": volume " + std::to_string(v) + " vs " + std::to_string(k.vol));
                 std::fprintf(stderr, "    %-58s volume %9.3f (expected %9.3f, %+.4f %%), %5d triangles\n", k.what, v, k.vol, (v - k.vol) / k.vol * 100, ss_mesh_triangle_count(s.get()));
             }
             return o;
         }, false},
        {"sky K4: re-apply time on a 50,000-triangle body (Shell, Round, Hole, Emboss; live and checked)", [] {
             Outcome o = checks();
             const P sp = sph(0, 0, 0, 20, 160, 158);
             const int nb = ss_mesh_triangle_count(sp.get());
             auto mk = [](int type, double p0) { sky_op s{}; s.type = type; s.axis[5] = 1; s.region[1] = 1; s.p[0] = p0; return s; };
             sky_op em{}; em.type = SKY_OP_EMBOSS; em.axis[5] = 1; em.region[0] = 2; em.region[2] = 1.4; em.region[3] = 1.2;
             em.p[0] = -8, em.p[2] = 8;
             const std::pair<const char *, sky_op> cs[] = {{"shell 2", mk(SKY_OP_SHELL, 2)}, {"round 0.5", mk(SKY_OP_ROUND, 0.5)}, {"hole 6", mk(SKY_OP_HOLE, 6)}, {"emboss", em}};
             for (const auto &[what, k] : cs) {
                 double ms[2] = {0, 0}; int nt[2] = {0, 0};
                 for (int live = 1; live >= 0; --live) {
                     const auto t0 = std::chrono::steady_clock::now();
                     int *par = nullptr;
                     const P s = own(skycore_eval(sp.get(), &k, 1, live, 0.01, &par));
                     ss_free(par);
                     ms[live] = std::chrono::duration<double, std::milli>(std::chrono::steady_clock::now() - t0).count();
                     nt[live] = s ? ss_mesh_triangle_count(s.get()) : -1;
                     expect(o, s && (live || ss_mesh_is_solid(s.get()) == 1), std::string(what) + (live ? ": live eval" : ": checked eval") + " (" + ss_last_error() + ")");
                 }
                 std::fprintf(stderr, "    %-9s base %d triangles -> %d; live %.1f ms, checked (with the pick map) %.1f ms (this PC; phone NOT VERIFIED)\n", what, nb, nt[0], ms[1], ms[0]);
             }
             expect(o, nb >= 50000, "base has 50,000 triangles or more: " + std::to_string(nb));
             return o;
         }, false},
        {"sky K4: Emboss after Shell and Hole (the emulator's order): ribbons only on the rim that is left, nothing floats over the opening", [] {
             Outcome o = checks();
             const P c = box(-5, -5, 0, 10, 10, 60);
             auto mk = [](int type, double p0) { sky_op s{}; s.type = type; s.axis[5] = 1; s.region[1] = 1; s.p[0] = p0; return s; };
             sky_op em{}; em.type = SKY_OP_EMBOSS; em.axis[5] = 1; em.region[0] = 2; em.region[1] = 1; em.region[2] = 0.35; em.region[3] = 0.3;
             em.p[0] = -4.7, em.p[2] = 4.7;  // across the top: over the opening, its two ends on the rim
             const sky_op a[] = {mk(SKY_OP_SHELL, 1.875), mk(SKY_OP_HOLE, 4.25)}, b[] = {a[0], a[1], em};
             const P s0 = own(skycore_eval(c.get(), a, 2, 0, 0.01, nullptr)), s1 = own(skycore_eval(c.get(), b, 3, 0, 0.01, nullptr));
             expect(o, s0 && s1 && ss_mesh_is_solid(s1.get()) == 1, std::string("closed (") + ss_last_error() + ")");
             if (!s0 || !s1) return o;
             // on the rim along x at y = 0 only: 4.25..4.7 on both sides, 0.35 wide, 0.3 above the top (the dip is inside)
             const double added = ss_mesh_volume(s1.get()) - ss_mesh_volume(s0.get()), rim = 2 * 0.45 * 0.35 * 0.3;
             expect(o, std::fabs(added - rim) <= 0.02 * rim, "added volume " + std::to_string(added) + " vs " + std::to_string(rim) + " on the rim");
             std::fprintf(stderr, "    emboss over the opening: added %.4f mm3 (%.4f on the rim)\n", added, rim);
             return o;
         }, false},
