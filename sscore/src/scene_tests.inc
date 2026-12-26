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
             // an octagon r going from 1 to 0.45: area 2 sqrt(2) r^2
             const double want = 2 * std::sqrt(2.0) * 100 * (1 + 0.45 + 0.45 * 0.45) / 3, v = ss_mesh_volume(line.get());
             expect(o, std::fabs(v - want) < 0.002 * want, "volume " + std::to_string(v) + " wanted " + std::to_string(want));
             expect(o, ss_mesh_volume(all.get()) > 1.2 * v && ss_mesh_is_solid(all.get()) == 1, "threads and the arrow added, closed");
             int n = 0; float *d = ss_mesh_render_data(all.get(), 0, &n);
             float x0 = 1e9f, x1 = -1e9f, y = 0, z = 0;
             for (int i = 0; i < n; i += 6) { x0 = std::min(x0, d[i]); x1 = std::max(x1, d[i]); y = std::max(y, std::fabs(d[i + 1])); z = std::max(z, std::fabs(d[i + 2])); }
             ss_free(d);
             expect(o, std::fabs(x0) < 0.2 && std::fabs(x1 - 100) < 0.2, "runs from 0 to 100: " + std::to_string(x0) + " to " + std::to_string(x1));
             expect(o, z > 5.9 && z < 6.5 && y < 3.5, "the threads fan out in the plane at right angles to side: y " + std::to_string(y) + " z " + std::to_string(z));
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
