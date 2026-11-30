// M10 Sky K7 host tests: cases 1500..1599 (docs/sky/RANGES.md). Entries like sky_tests.inc.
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
        {"sky K7 contact: gap of a body resting on the top, flush with two sides, a hair in or out (emulator run 46390934374)", [] {
             Outcome o = checks();
             // A 20 x 16 x 30 at the origin; B 8 x 8 x 10 slid from A's +Y side onto its top: x 2..10 (flush with A's +X
             // side), y 0..8 (flush with A's +Y side), its bottom on the top (z 30). Already touching: gap 0, no overlap.
             const P a = box(-10, -8, 0, 20, 16, 30), b = box(2, 8, 12.18, 8, 8, 10);
             const double off[3] = {0, -8, 30 - 12.18}, mz[3] = {0, 0, -1};
             const double g = skycore_gap(a.get(), b.get(), off, mz, 10);
             expect(o, std::fabs(g) < 1e-9, "resting on the top: gap 0 (" + std::to_string(g) + ")");
             expect(o, skycore_collide(a.get(), b.get(), off, 0.01) == 0, "resting on the top: no overlap");
             // a hair in or out (float bounds, sums of moves): still touching, never the 2 mm of its side's diagonal over
             // the top's diagonal (the edge pass) that sank it in on the emulator
             std::string r;
             for (double ex : {0.0, 1e-9, -1e-6, 1e-5}) for (double ey : {0.0, 1e-9, -1e-6, 1e-5}) for (double ez : {0.0, 1e-9, -1e-9, -1e-6, -1e-5, 1e-5}) {
                 const double o2[3] = {ex, -8 + ey, 30 - 12.18 + ez};
                 const double g2 = skycore_gap(a.get(), b.get(), o2, mz, 10);
                 if (g2 > 1e-4) r += " [" + std::to_string(ex) + "," + std::to_string(ey) + "," + std::to_string(ez) + "]=" + std::to_string(g2);
             }
             expect(o, r.empty(), "a hair in or out: gap under 0.0001 mm" + r);
             return o;
         }, false},
