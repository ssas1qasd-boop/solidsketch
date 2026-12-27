// Scene tools host tests: cases 1800..1899 (docs/sky/RANGES.md, docs/SCENE-TOOLS.md).
        {"scene smooth: a cube 20 rounds towards a ball, keeps its size at amount 0, closed", [] {
             Outcome o = checks();
             P b = box(0, 0, 0, 20, 20, 20);
             char err[256] = "";
             P z = own(ss_mesh_smooth(b.get(), 0, 3, err, sizeof err)), h = own(ss_mesh_smooth(b.get(), 0.5, 3, err, sizeof err)), f = own(ss_mesh_smooth(b.get(), 1, 3, err, sizeof err));
             expect(o, z && h && f, std::string("made: ") + err);
             if (!o.error.empty()) return o;
             const double vz = ss_mesh_volume(z.get()), vh = ss_mesh_volume(h.get()), vf = ss_mesh_volume(f.get());
             expect(o, std::fabs(vz - 8000) < 1e-3, "amount 0 = 8000: " + std::to_string(vz));
             expect(o, vf < vh && vh < 8000 && vf > 4000, "rounder and smaller: " + std::to_string(vh) + ", " + std::to_string(vf));
             expect(o, ss_mesh_is_solid(f.get()) == 1, "closed");
             return o;
         }, false},
        {"scene field line: a straight line r 1 x 100 with 4 threads and an arrow is one closed body of the right length", [] {
             Outcome o = checks();
             std::vector<double> p; for (int i = 0; i <= 20; ++i) p.insert(p.end(), {5.0 * i, 0, 0});
             const double side[3] = {0, 1, 0}, ar[1] = {0.5};
             char err[256] = "";
             P line = own(ss_field_line(p.data(), 21, 1, 0, 0, side, nullptr, 0, err, sizeof err));
             P all = own(ss_field_line(p.data(), 21, 1, 4, 6, side, ar, 1, err, sizeof err));
             expect(o, line && all, std::string("made: ") + err);
             if (!o.error.empty()) return o;
             // decagons (area 5 sin 36 deg r^2) of the line's own radii, 40 rings
             double want = 0;
             const auto rr = [](double x) { return (1 - 0.35 * x) * std::min(1.0, 0.05 + 0.95 * (1 - x) / 0.3) * std::min(1.0, 0.15 + 0.85 * x / 0.08); };
             for (int i = 0; i < 39; ++i) {
                 const double a = rr(i / 39.0), b = rr((i + 1) / 39.0);
                 want += 5 * std::sin(std::acos(-1.0) / 5) * 100 / 39 * (a * a + a * b + b * b) / 3;
             }
             const double v = ss_mesh_volume(line.get());
             expect(o, std::fabs(v - want) < 0.002 * want, "volume " + std::to_string(v) + " wanted " + std::to_string(want));
             expect(o, ss_mesh_volume(all.get()) > 1.2 * v && ss_mesh_is_solid(all.get()) == 1, "threads and the arrow added, closed");
             int n = 0; float *d = ss_mesh_render_data(all.get(), 0, &n);
             float x0 = 1e9f, x1 = -1e9f, y = 0, z = 0;
             for (int i = 0; i < n; i += 6) { x0 = std::min(x0, d[i]); x1 = std::max(x1, d[i]); y = std::max(y, std::fabs(d[i + 1])); z = std::max(z, std::fabs(d[i + 2])); }
             ss_free(d);
             expect(o, std::fabs(x0) < 0.2 && std::fabs(x1 - 100) < 0.2, "runs from 0 to 100: " + std::to_string(x0) + " to " + std::to_string(x1));
             expect(o, z > 8.3 && z < 8.8 && y < 4.4, "the threads fan out in the plane at right angles to side: y " + std::to_string(y) + " z " + std::to_string(z));
             return o;
         }, false},
        {"scene terrain: a ridge 40 high keeps its crest height, the far ground stays flat, closed; the same seed gives the same body", [] {
             Outcome o = checks();
             const double c[3] = {0, 0, 0}, u[3] = {200, 0, 0}, v[3] = {0, 100, 0};
             const double pts[6] = {50, 50, 40, 150, 50, 20}; const int cn[1] = {2}; const double sl[1] = {30};
             char err[256] = "";
             P flat = own(ss_terrain(c, u, v, 40, 20, 5, nullptr, nullptr, nullptr, 0, 0, 1, err, sizeof err));
             P a = own(ss_terrain(c, u, v, 80, 40, 5, pts, cn, sl, 1, 0.5, 7, err, sizeof err)), b = own(ss_terrain(c, u, v, 80, 40, 5, pts, cn, sl, 1, 0.5, 7, err, sizeof err));
             expect(o, flat && a && b, std::string("made: ") + err);
             if (!o.error.empty()) return o;
             expect(o, std::fabs(ss_mesh_volume(flat.get()) - 100000) < 1e-3, "flat patch 200 x 100 x 5");
             expect(o, ss_mesh_volume(a.get()) == ss_mesh_volume(b.get()), "the same body twice");
             expect(o, ss_mesh_volume(a.get()) > 120000 && ss_mesh_is_solid(a.get()) == 1, "a closed mountain");
             int n = 0; float *d = ss_mesh_render_data(a.get(), 0, &n);
             double at = 0; for (int i = 0; i < n; i += 6) if (std::fabs(d[i] - 50) < 1e-3 && std::fabs(d[i + 1] - 50) < 1e-3) at = std::max(at, double(d[i + 2]));
             ss_free(d);
             expect(o, std::fabs(at - 40) < 1e-3, "crest at 40: " + std::to_string(at));
             return o;
         }, false},
        {"studio wires: a 32-sided tube of 4 rings keeps its clean cells after a cut", [] {
             Outcome o = checks();
             std::vector<double> pts; std::vector<int> cn;
             for (int r = 0; r < 4; ++r) { cn.push_back(32); for (int i = 0; i < 32; ++i) { const double a = 2 * kPi * i / 32, R = 10 + 2 * r; pts.insert(pts.end(), {R * std::cos(a + 0.05 * r), R * std::sin(a + 0.05 * r), 10.0 * r}); } }
             char err[256] = "";
             P t = own(ss_loft(pts.data(), cn.data(), 4, 0, err, sizeof err));
             expect(o, bool(t), std::string("made: ") + err);
             if (!o.error.empty()) return o;
             auto wires = [](const ss_mesh *m) { int n = 0; float *d = ss_mesh_wire_data(m, &n); std::vector<float> v(d, d + n); ss_free(d); return v; };
             const std::vector<float> w = wires(t.get());
             expect(o, w.size() / 6 == 32 * 7, "7 x 32 cell sides, no diagonals: " + std::to_string(w.size() / 6));  // 4 rings + 3 rows
             P b = own(ss_box(8, -3, 12, 20, 6, 6)), c = own(ss_boolean(t.get(), b.get(), SS_SUBTRACT));
             expect(o, bool(c), "cut");
             if (!o.error.empty()) return o;
             // away from the box every wire is as it was
             auto far = [](const std::vector<float> &v) { int n = 0; for (std::size_t i = 0; i < v.size(); i += 6) n += v[i] < 0 && v[i + 3] < 0; return n; };
             const std::vector<float> x = wires(c.get());
             expect(o, far(x) == far(w), "the far side is unchanged");
             // on the outer wall no new line runs into the uncut cells: each wire lies on an old one or on the box
             int stray = 0;
             for (std::size_t i = 0; i < x.size(); i += 6) {
                 const double q[3] = {(x[i] + x[i + 3]) / 2, (x[i + 1] + x[i + 4]) / 2, (x[i + 2] + x[i + 5]) / 2};
                 bool ok = std::fabs(std::fabs(q[1]) - 3) < 1e-3 || std::fabs(q[2] - 12) < 1e-3 || std::fabs(q[2] - 18) < 1e-3 || std::fabs(q[0] - 8) < 1e-3;
                 for (std::size_t j = 0; j < w.size() && !ok; j += 6) {
                     double ab = 0, l = 0, d = 0;
                     for (int k = 0; k < 3; ++k) { const double e = w[j + 3 + k] - w[j + k]; l += e * e; ab += e * (q[k] - w[j + k]); }
                     for (int k = 0; k < 3; ++k) { const double e = q[k] - w[j + k] - std::min(1.0, std::max(0.0, ab / l)) * (w[j + 3 + k] - w[j + k]); d += e * e; }
                     ok = d < 1e-6;
                 }
                 stray += !ok;
             }
             expect(o, stray == 0, std::to_string(stray) + " stray wires");
             return o;
         }, false},
        {"scene opening: a square drawn on a box's top sinks 3 or rises 2; one on a ball follows it", [] {
             Outcome o = checks();
             P b = own(ss_box(0, 0, 0, 40, 40, 20));
             const double sq[12] = {10, 10, 20, 30, 10, 20, 30, 30, 20, 10, 30, 20};
             char err[256] = "";
             P s = own(ss_mesh_opening(b.get(), sq, 4, 3, 0, err, sizeof err)), r = own(ss_mesh_opening(b.get(), sq, 4, -2, 0, err, sizeof err));
             expect(o, s && r, std::string("made: ") + err);
             if (!o.error.empty()) return o;
             expect(o, std::fabs(ss_mesh_volume(s.get()) - (32000 - 1200)) < 12, "sunk: " + std::to_string(ss_mesh_volume(s.get())));
             expect(o, std::fabs(ss_mesh_volume(r.get()) - (32000 + 800)) < 8, "raised: " + std::to_string(ss_mesh_volume(r.get())));
             P ball = own(ss_sphere(0, 0, 0, 20, 64, 32));
             std::vector<double> oval; for (int i = 0; i < 40; ++i) { const double a = -2 * kPi * i / 40; oval.insert(oval.end(), {19, 9 * std::cos(a), 4 * std::sin(a)}); }
             P q = own(ss_mesh_opening(ball.get(), oval.data(), 40, 1, 0.1, err, sizeof err));
             expect(o, q && ss_mesh_is_solid(q.get()) == 1 && ss_mesh_volume(q.get()) < ss_mesh_volume(ball.get()) - 50, std::string("on a ball: ") + err);
             return o;
         }, false},
        {"scene groove: a ring 0.5 wide round a cylinder r 10 takes a half torus; an open line works too", [] {
             Outcome o = checks();
             P cyl = own(ss_cylinder(0, 0, 0, 10, 20, 128));
             std::vector<double> ring; for (int i = 0; i < 90; ++i) { const double a = 2 * kPi * i / 90; ring.insert(ring.end(), {10.3 * std::cos(a), 10.3 * std::sin(a), 10}); }
             char err[256] = "";
             P g = own(ss_mesh_groove(cyl.get(), ring.data(), 90, 1, 0.5, err, sizeof err)), l = own(ss_mesh_groove(cyl.get(), ring.data(), 30, 0, 0.5, err, sizeof err));
             expect(o, g && l, std::string("made: ") + err);
             if (!o.error.empty()) return o;
             const double cut = ss_mesh_volume(cyl.get()) - ss_mesh_volume(g.get()), want = 0.5 * std::sqrt(2.0) * 2 * 0.0625 * 2 * kPi * 10;
             expect(o, std::fabs(cut - want) < 0.05 * want, "took " + std::to_string(cut) + " wanted " + std::to_string(want));
             expect(o, ss_mesh_is_solid(g.get()) == 1 && ss_mesh_volume(l.get()) < ss_mesh_volume(cyl.get()), "closed");
             return o;
         }, false},
        {"scene surface lines: a ring and an open line on a cylinder become one closed body lying on it", [] {
             Outcome o = checks();
             P cyl = own(ss_cylinder(0, 0, 0, 10, 20, 128));
             std::vector<double> l; for (int i = 0; i < 90; ++i) { const double a = 2 * kPi * i / 90; l.insert(l.end(), {10.3 * std::cos(a), 10.3 * std::sin(a), 10}); }
             l.insert(l.end(), {10, 0, 3, 10, 0, 17});
             const int c[2] = {-90, 2};
             const double w[2] = {0.2, 0.2}, bad[2] = {0.2, 0};
             char err[256] = "";
             P g = own(ss_surface_lines(cyl.get(), l.data(), c, w, 2, err, sizeof err));
             expect(o, g != nullptr, std::string("made: ") + err);
             if (!o.error.empty()) return o;
             const double want = 1.5 * std::sqrt(3.0) * 0.01 * (2 * kPi * 10 + 14 - 0.2), v = ss_mesh_volume(g.get());
             expect(o, std::fabs(v - want) < 0.03 * want && ss_mesh_is_solid(g.get()) == 1, "volume " + std::to_string(v) + " wanted " + std::to_string(want));
             P none = own(ss_surface_lines(cyl.get(), l.data(), c, bad, 2, err, sizeof err));
             expect(o, !none && err[0], "no width is refused");
             return o;
         }, false},
        {"scene clean lines: a sphere keeps its shape and loses its mesh lines; a box keeps its 12 edges", [] {
             Outcome o = checks();
             P ball = own(ss_sphere(0, 0, 0, 10, 48, 24)), box = own(ss_box(0, 0, 0, 5, 5, 5));
             char err[256] = "";
             P a = own(ss_mesh_clean(ball.get(), 40, err, sizeof err)), b = own(ss_mesh_clean(box.get(), 40, err, sizeof err));
             expect(o, a && b, std::string("made: ") + err);
             if (!o.error.empty()) return o;
             auto wires = [](const P &m) { int n = 0; float *w = ss_mesh_wire_data(m.get(), &n); ss_free(w); return n; };
             expect(o, wires(ball) > 0 && wires(a) == 0, "ball lines " + std::to_string(wires(ball)) + " to " + std::to_string(wires(a)));
             expect(o, wires(b) == wires(box), "box lines " + std::to_string(wires(b)));
             expect(o, std::fabs(ss_mesh_volume(a.get()) - ss_mesh_volume(ball.get())) < 1e-6, "same shape");
             return o;
         }, false},
        {"loft with round ends: closes past both profiles without a flat cap", [] {
             Outcome o = checks();
             std::vector<double> p; std::vector<int> c{32, 32};
             for (double x : {0.0, 20.0}) for (int i = 0; i < 32; ++i) { const double t = 2 * kPi * i / 32; p.insert(p.end(), {x, 5 * std::cos(t), 5 * std::sin(t)}); }
             char err[256] = "";
             P flat = own(ss_loft(p.data(), c.data(), 2, 1, err, sizeof err)), round = own(ss_loft(p.data(), c.data(), 2, 3, err, sizeof err));
             expect(o, flat && round, std::string("made: ") + err);
             if (!o.error.empty()) return o;
             expect(o, ss_mesh_is_solid(round.get()) == 1 && ss_mesh_volume(round.get()) >= ss_mesh_volume(flat.get()) - 1e-6, "solid");
             return o;
         }, false},
        {"scene ring groove: the plane z = 10 through a cylinder r 10 cuts the same groove all round", [] {
             Outcome o = checks();
             P cyl = own(ss_cylinder(0, 0, 0, 10, 20, 128));
             const double n[3] = {0, 0, 1};
             char err[256] = "";
             P g = own(ss_mesh_ring_groove(cyl.get(), n, 10, 0.5, err, sizeof err));
             expect(o, g != nullptr, std::string("made: ") + err);
             if (!o.error.empty()) return o;
             const double cut = ss_mesh_volume(cyl.get()) - ss_mesh_volume(g.get()), want = 0.5 * std::sqrt(2.0) * 2 * 0.0625 * 2 * kPi * 10;
             expect(o, std::fabs(cut - want) < 0.05 * want, "took " + std::to_string(cut) + " wanted " + std::to_string(want));
             P none = own(ss_mesh_ring_groove(cyl.get(), n, 50, 0.5, err, sizeof err));
             expect(o, !none && err[0], "a plane off the body is refused");
             return o;
         }, false},
        {"mirror of a moved body is exact: a box 1e17 away keeps its 5 mm sides", [] {
             Outcome o = checks();
             P box = own(ss_box(0, 0, 0, 5, 5, 5));
             const double far[16] = {1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1, 0, 0, 1e17, 0, 1}, back[16] = {1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1, 0, 0, 1e17, 0, 1};
             const double mir[16] = {1, 0, 0, 0, 0, -1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1};
             P a = own(ss_mesh_transform(box.get(), far)), b = own(a ? ss_mesh_transform(a.get(), mir) : nullptr), c = own(b ? ss_mesh_transform(b.get(), back) : nullptr);
             expect(o, a && b && c, "made");
             if (!o.error.empty()) return o;
             expect(o, ss_mesh_is_solid(c.get()) == 1 && std::fabs(ss_mesh_volume(c.get()) - ss_mesh_volume(box.get())) < 1e-9, "volume " + std::to_string(ss_mesh_volume(c.get())));
             return o;
         }, false},
