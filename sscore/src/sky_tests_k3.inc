// M10 Sky K3 host tests: cases 1100..1199 (docs/sky/RANGES.md). Entries like sky_tests.inc.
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
