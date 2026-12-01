// M10 Loft / faces step host tests: cases 1700..1799 (docs/sky/RANGES.md). Entries like sky_tests.inc.
// L1 / L2: ss_loft Smooth through 3+ sections of different sizes and shapes (owner 2026-12-01: "first check": it passed
// before any change; these cases keep it so).
        {"sky LF vase: Smooth loft through circles r 10 @0, r 20 @10, r 8 @25 passes through each radius, closed", [] {
             Outcome o = checks();
             auto circ = [](double r, double z) { std::vector<double> v; for (int i = 0; i < 64; ++i) { const double a = 2 * kPi * i / 64; v.insert(v.end(), {r * std::cos(a), r * std::sin(a), z}); } return v; };
             std::vector<double> pts; for (auto &p : {circ(10, 0), circ(20, 10), circ(8, 25)}) pts.insert(pts.end(), p.begin(), p.end());
             const int counts[3] = {64, 64, 64};
             char err[256] = "";
             ss_mesh *m = ss_loft(pts.data(), counts, 3, 1, err, sizeof err);
             expect(o, m != nullptr, std::string("loft made: ") + err);
             if (!m) return o;
             expect(o, ss_mesh_is_solid(m) == 1, "closed solid");
             int n = 0; float *d = ss_mesh_render_data(m, 0, &n);
             auto rmax = [&](double z) { double r = 0; for (int i = 0; i < n; i += 6) if (std::fabs(d[i + 2] - z) < 0.05) r = std::max(r, std::hypot(double(d[i]), double(d[i + 1]))); return r; };
             expect(o, std::fabs(rmax(0) - 10) < 0.01, "r 10 at z 0: " + std::to_string(rmax(0)));
             expect(o, std::fabs(rmax(10) - 20) < 0.01, "r 20 at z 10: " + std::to_string(rmax(10)));
             expect(o, std::fabs(rmax(25) - 8) < 0.01, "r 8 at z 25: " + std::to_string(rmax(25)));
             ss_free(d); ss_mesh_free(m);
             return o;
         }, false},
        {"sky LF shapes: circle r 10 -> square 20 -> circle r 10 (Smooth): the middle section is the square, closed", [] {
             Outcome o = checks();
             auto circ = [](double r, double z) { std::vector<double> v; for (int i = 0; i < 48; ++i) { const double a = 2 * kPi * i / 48; v.insert(v.end(), {r * std::cos(a), r * std::sin(a), z}); } return v; };
             const std::vector<double> sq = {-10, -10, 10, 10, -10, 10, 10, 10, 10, -10, 10, 10};
             std::vector<double> pts; for (auto &p : {circ(10, 0), sq, circ(10, 20)}) pts.insert(pts.end(), p.begin(), p.end());
             const int counts[3] = {48, 4, 48};
             char err[256] = "";
             ss_mesh *m = ss_loft(pts.data(), counts, 3, 1, err, sizeof err);
             expect(o, m != nullptr, std::string("loft made: ") + err);
             if (!m) return o;
             expect(o, ss_mesh_is_solid(m) == 1, "closed solid");
             int n = 0; float *d = ss_mesh_render_data(m, 0, &n);
             double x0 = 1e9, x1 = -1e9, r = 0;
             for (int i = 0; i < n; i += 6) if (std::fabs(d[i + 2] - 10) < 0.05) { x0 = std::min(x0, double(d[i])); x1 = std::max(x1, double(d[i])); r = std::max(r, std::hypot(double(d[i]), double(d[i + 1]))); }
             expect(o, std::fabs(x0 + 10) < 0.01 && std::fabs(x1 - 10) < 0.01, "square sides at x -10..10");
             expect(o, std::fabs(r - std::sqrt(200.0)) < 0.01, "square corners at r 14.142: " + std::to_string(r));
             ss_free(d); ss_mesh_free(m);
             return o;
         }, false},
// L3: a guide rail
        {"sky LF rail: circles r 10 at z 0 and z 30 with a rail out to x 20 at z 15: the outline follows it (r 20 at z 15)", [] {
             Outcome o = checks();
             auto circ = [](double r, double z) { std::vector<double> v; for (int i = 0; i < 64; ++i) { const double a = 2 * kPi * i / 64; v.insert(v.end(), {r * std::cos(a), r * std::sin(a), z}); } return v; };
             std::vector<double> pts; for (auto &p : {circ(10, 0), circ(10, 30)}) pts.insert(pts.end(), p.begin(), p.end());
             const int counts[2] = {64, 64};
             std::vector<double> rail;  // a smooth bulge: x = 10 + 10 sin(pi z / 30)
             for (int i = 0; i <= 30; ++i) { const double z = i; rail.insert(rail.end(), {10 + 10 * std::sin(kPi * z / 30), 0, z}); }
             char err[256] = "";
             ss_mesh *m = ss_loft_rail(pts.data(), counts, 2, 1, rail.data(), static_cast<int>(rail.size() / 3), err, sizeof err);
             expect(o, m != nullptr, std::string("loft made: ") + err);
             if (!m) return o;
             expect(o, ss_mesh_is_solid(m) == 1, "closed solid");
             int n = 0; float *d = ss_mesh_render_data(m, 0, &n);
             auto rmax = [&](double z0, double z1) { double r = 0; for (int i = 0; i < n; i += 6) if (d[i + 2] >= z0 && d[i + 2] <= z1) r = std::max(r, std::hypot(double(d[i]), double(d[i + 1]))); return r; };
             expect(o, std::fabs(rmax(14.5, 15.5) - 20) < 0.2, "r 20 at z 15: " + std::to_string(rmax(14.5, 15.5)));
             expect(o, std::fabs(rmax(-0.01, 0.01) - 10) < 0.01, "r 10 at z 0 (the profile)");
             expect(o, std::fabs(rmax(7, 8) - (10 + 10 * std::sin(kPi * 7.5 / 30))) < 0.4, "r follows the rail at z 7.5: " + std::to_string(rmax(7, 8)));
             ss_free(d); ss_mesh_free(m);
             return o;
         }, false},
