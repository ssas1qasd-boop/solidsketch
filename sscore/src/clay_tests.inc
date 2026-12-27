// Clay host tests: cases 1900..1999 (docs/sky/RANGES.md, docs/CLAY.md).
        {"clay cage: a box keeps its size at level 0, rounds with every level, and stays sharp when all its edges are creased", [] {
             Outcome o = checks();
             const double a[9] = {0, 0, 0, 20, 10, 6, 1, 1, 1};
             char err[256] = ""; int n = 0, k = 0;
             double *c = ss_clay_make(SS_CLAY_BOX, a, 9, &n, err, sizeof err);
             expect(o, c != nullptr, std::string("cage: ") + err);
             if (!c) return o;
             P m0 = own(ss_clay_mesh(c, n, 0, err, sizeof err)), m3 = own(ss_clay_mesh(c, n, 3, err, sizeof err));
             expect(o, m0 && m3, std::string("bodies: ") + err);
             if (m0 && m3) {
                 expect(o, std::fabs(ss_mesh_volume(m0.get()) - 1200) < 1e-6, "level 0 = 1200: " + std::to_string(ss_mesh_volume(m0.get())));
                 expect(o, ss_mesh_volume(m3.get()) < 800 && ss_mesh_is_solid(m3.get()) == 1, "level 3 is round and closed: " + std::to_string(ss_mesh_volume(m3.get())));
             }
             std::vector<int> all;
             for (int f = 0; f < 6; ++f) for (int i = 0; i < 4; ++i) { const double *q = c + 3 + 3 * 8 + 5 * f + 1; all.push_back(int(q[i])); all.push_back(int(q[(i + 1) % 4])); }
             double *s = ss_clay_edit(c, n, SS_CLAY_CREASE, all.data(), int(all.size()), 10, &k, err, sizeof err);
             P sharp = own(s ? ss_clay_mesh(s, k, 3, err, sizeof err) : nullptr);
             expect(o, sharp && std::fabs(ss_mesh_volume(sharp.get()) - 1200) < 1e-6, std::string("creased: 1200 ") + err);
             ss_free(c); if (s) ss_free(s);
             return o;
         }, false},
        {"clay cage: the points of a box and a ball are numbered in one order, whatever the compiler (a recorded build names them)", [] {
             Outcome o = checks();
             const double a[9] = {0, 0, 0, 20, 10, 6, 2, 2, 2}, b[7] = {-20, -20, 0, 20, 20, 40, 8};
             for (int ball = 0; ball < 2; ++ball) {
                 char err[256] = ""; int n = 0;
                 double *c = ss_clay_make(ball ? SS_CLAY_BALL : SS_CLAY_BOX, ball ? b : a, ball ? 7 : 9, &n, err, sizeof err);
                 expect(o, c != nullptr, std::string("cage: ") + err);
                 if (!c) return o;
                 int next = 0; bool order = true;  // walking the faces, a point not seen before has the next number
                 const double *q = c + 3 + 3 * int(c[0]);
                 for (int f = 0; f < int(c[1]); ++f) { const int m = int(*q++); for (int i = 0; i < m; ++i) { const int p = int(*q++); if (p > next) order = false; if (p == next) ++next; } }
                 expect(o, order && next == int(c[0]), std::string(ball ? "ball" : "box") + ": in order, " + std::to_string(next) + " points");
                 ss_free(c);
             }
             return o;
         }, false},
        {"clay hollow: the top of a box inset by 1 and pushed 3 in leaves an open pocket of the right size", [] {
             Outcome o = checks();
             const double a[9] = {0, 0, 0, 20, 10, 6, 4, 3, 2};
             char err[256] = ""; int n = 0, k = 0, j = 0;
             double *c = ss_clay_make(SS_CLAY_BOX, a, 9, &n, err, sizeof err);
             expect(o, c != nullptr, err);
             if (!c) return o;
             std::vector<int> top;
             const double *q = c + 3 + 3 * int(c[0]);
             for (int f = 0; f < int(c[1]); ++f) {
                 bool up = true;
                 for (int i = 1; i <= int(q[0]); ++i) up = up && c[3 + 3 * int(q[i]) + 2] == 6;
                 if (up) top.push_back(f);
                 q += 1 + int(q[0]);
             }
             expect(o, top.size() == 12, "12 faces on top: " + std::to_string(top.size()));
             double *i1 = ss_clay_edit(c, n, SS_CLAY_INSET, top.data(), int(top.size()), 1, &k, err, sizeof err);
             double *h = i1 ? ss_clay_edit(i1, k, SS_CLAY_EXTRUDE, top.data(), int(top.size()), -3, &j, err, sizeof err) : nullptr;
             P m = own(h ? ss_clay_mesh(h, j, 0, err, sizeof err) : nullptr);
             expect(o, m && std::fabs(ss_mesh_volume(m.get()) - (1200 - 18 * 8 * 3)) < 1e-6 && ss_mesh_is_solid(m.get()) == 1, std::string("1200 - 432: ") + (m ? std::to_string(ss_mesh_volume(m.get())) : err));
             ss_free(c); if (i1) ss_free(i1); if (h) ss_free(h);
             return o;
         }, false},
        {"clay bevel: the top of a box pulled up by 4 and its outline 1 smaller makes a sloped block of the exact volume", [] {
             Outcome o = checks();
             const double a[9] = {0, 0, 0, 20, 10, 6, 2, 2, 1};
             char err[256] = ""; int n = 0, k = 0, j = 0;
             double *c = ss_clay_make(SS_CLAY_BOX, a, 9, &n, err, sizeof err);
             expect(o, c != nullptr, err);
             if (!c) return o;
             std::vector<int> top;
             const double *q = c + 3 + 3 * int(c[0]);
             for (int f = 0; f < int(c[1]); ++f) {
                 bool up = true;
                 for (int i = 1; i <= int(q[0]); ++i) up = up && c[3 + 3 * int(q[i]) + 2] == 6;
                 if (up) top.push_back(f);
                 q += 1 + int(q[0]);
             }
             double *h = ss_clay_edit(c, n, SS_CLAY_EXTRUDE, top.data(), int(top.size()), 4, &k, err, sizeof err);
             double *b = h ? ss_clay_edit(h, k, SS_CLAY_OUTLINE, top.data(), int(top.size()), -1, &j, err, sizeof err) : nullptr;
             P m = own(b ? ss_clay_mesh(b, j, 0, err, sizeof err) : nullptr);
             const double want = 1200 + 4.0 / 6 * (200 + 4 * 19 * 9 + 144);
             expect(o, m && j == k && std::fabs(ss_mesh_volume(m.get()) - want) < 1e-6 && ss_mesh_is_solid(m.get()) == 1, std::string("1200 + 685.333: ") + (m ? std::to_string(ss_mesh_volume(m.get())) : err));
             std::vector<int> all;
             for (int f = 0; f < int(c[1]); ++f) all.push_back(f);
             expect(o, ss_clay_edit(c, n, SS_CLAY_OUTLINE, all.data(), int(all.size()), 1, &j, err, sizeof err) == nullptr, "every face: no border, refused");
             ss_free(c); if (h) ss_free(h); if (b) ss_free(b);
             return o;
         }, false},
        {"clay from a body: a box's faces become a closed cage of the same volume", [] {
             Outcome o = checks();
             char err[256] = ""; int n = 0;
             P b = box(0, 0, 0, 20, 10, 6);
             double *c = ss_clay_from_mesh(b.get(), &n, err, sizeof err);
             expect(o, c && int(c[1]) == 6, std::string("six faces: ") + (c ? std::to_string(int(c[1])) : err));
             P m = own(c ? ss_clay_mesh(c, n, 0, err, sizeof err) : nullptr);
             expect(o, m && std::fabs(ss_mesh_volume(m.get()) - 1200) < 1e-6, std::string("1200 ") + err);
             if (c) ss_free(c);
             return o;
         }, false},
        {"lattice on a part: only the framed part of a box bulges, every point outside stays exactly where it was", [] {
             Outcome o = checks();
             P b = box(0, 0, 0, 100, 20, 20);
             const double part[6] = {30, 2, 10, 60, 18, 22};
             int capped = 1;
             P r = own(ss_mesh_refine_part(b.get(), part, 1.5, 150000, &capped));
             expect(o, r && capped == 0 && std::fabs(ss_mesh_volume(r.get()) - 40000) < 1e-6, "cut only, same shape");
             if (!r) return o;
             const int n[3] = {3, 3, 3};
             const double frame[12] = {30, 2, 10, 30, 0, 0, 0, 16, 0, 0, 0, 12};
             std::vector<double> rest, moved;
             for (int k = 0; k < 3; ++k) for (int j = 0; j < 3; ++j) for (int i = 0; i < 3; ++i) rest.insert(rest.end(), {30 + 15.0 * i, 2 + 8.0 * j, 10 + 6.0 * k});
             moved = rest;
             for (std::size_t i = 2; i < moved.size(); i += 3) moved[i] += 5;
             char err[256] = "";
             P m = own(ss_mesh_lattice_part(r.get(), n, frame, rest.data(), moved.data(), part, 6, 1 << 5, 0, 0, err, sizeof err));  // open on top: the body ends there
             expect(o, m != nullptr, err);
             if (!m) return o;
             expect(o, ss_mesh_is_solid(m.get()) == 1 && ss_mesh_volume(m.get()) > 40100, "a closed bulge: " + std::to_string(ss_mesh_volume(m.get())));
             int na = 0; float *A = ss_mesh_render_data(m.get(), 0, &na);
             double hi = 0; bool out = true;
             for (int i = 0; i < na; i += 6) {
                 const float *p = A + i;
                 hi = std::max(hi, double(p[2]));
                 if (p[0] < 30 || p[0] > 60 || p[1] < 2 || p[1] > 18) out = out && p[2] <= 20.0f;
             }
             ss_free(A);
             expect(o, hi > 22 && hi <= 25.0001, "bulges by up to 5: top " + std::to_string(hi));
             expect(o, out, "nothing outside the part is higher than before");
             P same = own(ss_mesh_lattice_part(r.get(), n, frame, rest.data(), rest.data(), part, 6, 0, 0, 0, err, sizeof err));
             expect(o, same && std::fabs(ss_mesh_volume(same.get()) - 40000) < 1e-6, "untouched lattice: no change");
             return o;
         }, false},
        {"clay bridge: two opposite faces of a box joined make a square hole through it; fit: the smooth body passes through the points it is given", [] {
             Outcome o = checks();
             const double a[9] = {0, 0, 0, 30, 30, 10, 3, 3, 1};
             char err[256] = ""; int n = 0, k = 0;
             double *c = ss_clay_make(SS_CLAY_BOX, a, 9, &n, err, sizeof err);
             expect(o, c != nullptr, err);
             if (!c) return o;
             std::vector<int> mid;
             const double *q = c + 3 + 3 * int(c[0]);
             for (int f = 0; f < int(c[1]); ++f) {
                 double m[3] = {0, 0, 0};
                 for (int i = 1; i <= int(q[0]); ++i) for (int d = 0; d < 3; ++d) m[d] += c[3 + 3 * int(q[i]) + d] / q[0];
                 if (m[0] == 15 && m[1] == 15) mid.push_back(f);
                 q += 1 + int(q[0]);
             }
             expect(o, mid.size() == 2, "a face on top and one below");
             double *h = ss_clay_edit(c, n, SS_CLAY_BRIDGE, mid.data(), int(mid.size()), 0, &k, err, sizeof err);
             P m = own(h ? ss_clay_mesh(h, k, 0, err, sizeof err) : nullptr), r = own(h ? ss_clay_mesh(h, k, 3, err, sizeof err) : nullptr);
             expect(o, m && std::fabs(ss_mesh_volume(m.get()) - 8000) < 1e-6 && ss_mesh_is_solid(m.get()) == 1, std::string("9000 - 1000: ") + (m ? std::to_string(ss_mesh_volume(m.get())) : err));
             expect(o, r && ss_mesh_is_solid(r.get()) == 1, "closed when smoothed");
             int one = mid[0], j = 0;
             expect(o, ss_clay_edit(c, n, SS_CLAY_BRIDGE, &one, 1, 0, &j, err, sizeof err) == nullptr, "one face: refused");
             std::vector<int> ids; std::vector<double> to;  // all 32 points out to a ball of 20 round the middle
             for (int p = 0; p < int(c[0]); ++p) {
                 const double *x = c + 3 + 3 * p; double u[3] = {x[0] - 15, x[1] - 15, x[2] - 5};
                 const double l = std::sqrt(u[0] * u[0] + u[1] * u[1] + u[2] * u[2]);
                 ids.push_back(p); for (int d = 0; d < 3; ++d) to.push_back((d == 2 ? 5 : 15) + 20 * u[d] / l);
             }
             double *f = ss_clay_fit(c, n, 4, ids.data(), to.data(), int(ids.size()), &k, err, sizeof err);
             double *s = f ? ss_clay_on_surface(f, k, 4, &j, err, sizeof err) : nullptr;
             double far = s ? 0 : 99;
             if (s) for (int i = 0; i < j; ++i) far = std::max(far, std::fabs(s[i] - to[i]));
             expect(o, far < 1e-3, "on the ball to 0.001: " + std::to_string(far) + " " + err);
             double *dv = f ? ss_clay_edit(f, k, SS_CLAY_DIVIDE, nullptr, 0, 1, &j, err, sizeof err) : nullptr;
             P b4 = own(f ? ss_clay_mesh(f, k, 3, err, sizeof err) : nullptr), d3 = own(dv ? ss_clay_mesh(dv, j, 2, err, sizeof err) : nullptr);
             expect(o, b4 && d3 && ss_mesh_triangle_count(b4.get()) == ss_mesh_triangle_count(d3.get()) && std::fabs(ss_mesh_volume(b4.get()) - ss_mesh_volume(d3.get())) < 1e-6,
                    std::string("divided: the same body smoothed once less ") + err);
             for (double *x : {c, h, f, s, dv}) if (x) ss_free(x);
             return o;
         }, false},
