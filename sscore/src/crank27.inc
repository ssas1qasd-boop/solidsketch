// M9-D (owner, docs/V27-ADDITIONS.md section 3): the crankshaft of the owner's video built in its 27 steps with the operations
// the app uses (sketch + regions + Extrude on offset planes, Arc line type, Revolve, Mirror, Union, Fillet, Chamfer, holes on
// a pitch circle, Subtract). The sizes were read off the web build's own result, tests/models/crankshaft.ss (the video has no
// numbers): journals Ø50, pins Ø42 (stroke 30, throws 0/180/180/0), webs 12 thick (arc R50 about the shaft, half circle R25
// about the pin), nose Ø30/Ø40 revolved from the kept sketch, flange Ø100 x 14, fillets R1.6 on 18 edges, chamfer 1 on the
// flange, 6 holes Ø6.8 on PCD 75, bore Ø22 x 12, nose hole Ø8.5 x 20, keyway 8 wide to r11. Pass: one body, closed, volume
// within 0.1 % of the web build's (1,112,579 mm3).
namespace crank {
struct Step { int n; std::string what; double v; };

ss_plane side(double x) { ss_plane p{}; p.origin[0] = x; p.u[1] = 1; p.v[2] = 1; p.n[0] = 1; return p; }

// web arcSegs: the arc from a to b through m as straight pieces, max(8, ceil(sweep / 2pi * 72))
void arc(ss_sketch *s, double ax, double ay, double bx, double by, double mx, double my) {
    const double d = 2 * (ax * (by - my) + bx * (my - ay) + mx * (ay - by));
    const double a2 = ax * ax + ay * ay, b2 = bx * bx + by * by, c2 = mx * mx + my * my;
    const double ux = (a2 * (by - my) + b2 * (my - ay) + c2 * (ay - by)) / d, uy = (a2 * (mx - bx) + b2 * (ax - mx) + c2 * (bx - ax)) / d;
    const double r = std::hypot(ax - ux, ay - uy), T = 2 * kPi;
    auto norm = [&](double v) { return std::fmod(std::fmod(v, T) + T, T); };
    const double a0 = std::atan2(ay - uy, ax - ux), a1 = std::atan2(by - uy, bx - ux), am = std::atan2(my - uy, mx - ux);
    double sweep = norm(a1 - a0);
    if (norm(am - a0) > sweep) sweep -= T;
    const int n = std::max(8, static_cast<int>(std::ceil(std::fabs(sweep) / T * 72)));
    double px = ax, py = ay;
    for (int i = 1; i <= n; ++i) {
        const double th = a0 + sweep * i / n;
        const double x = i == n ? bx : ux + r * std::cos(th), y = i == n ? by : uy + r * std::sin(th);
        ss_sketch_add_line(s, px, py, x, y, 0);
        px = x; py = y;
    }
}

// the sketch's region around (u, v) extruded from the plane by len (web: tap inside the shape, Extrude)
P extrude(ss_sketch *s, const ss_plane &pl, double u, double v, double len) {
    ss_regions *r = ss_sketch_regions(s);
    const int i = ss_regions_at(r, u, v);
    P m = own(i >= 0 ? ss_extrude_region(r, i, &pl, 0, len) : nullptr);
    ss_regions_free(r);
    return m;
}

P circleBody(double x, double cy, double cz, double rad, double len) {  // Circle with a typed diameter, Extrude
    ss_sketch *s = ss_sketch_new();
    ss_sketch_add_circle(s, cy, cz, rad, 0);
    P m = extrude(s, side(x), cy, cz, len);
    ss_sketch_free(s);
    return m;
}

// a web: Arc (R50 about the shaft, through the far side), Line, Arc (R25 about the pin), Line; pz is the pin's height
P web(double x, double pz) {
    const double s = pz > 60 ? 1 : -1;  // the pin above (z 90) or below (z 30) the shaft (z 60)
    ss_sketch *sk = ss_sketch_new();
    arc(sk, 48, 60 - 14 * s, -48, 60 - 14 * s, 0, 60 - 50 * s);
    ss_sketch_add_line(sk, -48, 60 - 14 * s, -25, pz, 0);
    arc(sk, -25, pz, 25, pz, 0, pz + 25 * s);
    ss_sketch_add_line(sk, 25, pz, 48, 60 - 14 * s, 0);
    P m = extrude(sk, side(x), 0, 60, 12);
    ss_sketch_free(sk);
    return m;
}

// the closed edge chain on the plane x = xk at distance r from (0, cz) (a tap on that edge)
int ring(const P &m, double xk, double cz, double r) {
    for (int i = 0; i < ss_mesh_chain_count(m.get()); ++i) {
        int info[3]; double len = 0;
        const int np = ss_mesh_chain(m.get(), i, info, &len, nullptr, 0);
        if (np < 8 || info[2] == 0) continue;
        std::vector<double> pts(3 * np);
        ss_mesh_chain(m.get(), i, info, &len, pts.data(), np);
        bool ok = true;
        for (int k = 0; k < np && ok; ++k) ok = std::fabs(pts[3 * k] - xk) < 1e-6 && std::fabs(std::hypot(pts[3 * k + 1], pts[3 * k + 2] - cz) - r) < 0.02 * r;
        if (ok) return i;
    }
    return -1;
}

Outcome build(std::vector<Step> &log, P &out) {
    Outcome o = checks();
    auto note = [&](const std::string &w, const P &m) { log.push_back({static_cast<int>(log.size()) + 1, w, m ? ss_mesh_volume(m.get()) : -1}); };
    auto uni = [&](P a, const P &b) { return own(a && b ? ss_boolean(a.get(), b.get(), SS_UNION) : nullptr); };
    // 1-9: the left half, journal to the middle, on offset planes from Side
    P half = circleBody(-143, 0, 60, 25, 22); note("Main journal M1: offset plane x -143, circle Ø50, Extrude 22", half);
    struct W { double x, pz; };
    const W webs[4] = {{-121, 90}, {-89, 90}, {-55, 30}, {-23, 30}};
    P w1 = web(-121, 90); note("Web 1: offset plane x -121, Arc R50 + Line + Arc R25 + Line, Extrude 12", w1); half = uni(std::move(half), w1);
    P p1 = circleBody(-109, 0, 90, 21, 20); note("Pin P1: circle Ø42 at stroke 30 (up), Extrude 20", p1); half = uni(std::move(half), p1);
    P w2 = web(-89, 90); note("Web 2: Extrude 12", w2); half = uni(std::move(half), w2);
    P j2 = circleBody(-77, 0, 60, 25, 22); note("Main journal M2: circle Ø50, Extrude 22", j2); half = uni(std::move(half), j2);
    P w3 = web(-55, 30); note("Web 3 (throw 180°): Extrude 12", w3); half = uni(std::move(half), w3);
    P p2 = circleBody(-43, 0, 30, 21, 20); note("Pin P2: circle Ø42 (down), Extrude 20", p2); half = uni(std::move(half), p2);
    P w4 = web(-23, 30); note("Web 4: Extrude 12", w4); half = uni(std::move(half), w4);
    P j3 = circleBody(-11, 0, 60, 25, 11); note("Main journal M3 (half): circle Ø50, Extrude 11 to the middle", j3); half = uni(std::move(half), j3);
    (void)webs;
    note("Union: the left half as one body", half);
    // 11-12: Mirror across the X = 0 plane (keep the original), Union
    const double M[16] = {-1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1};
    P right = own(half ? ss_mesh_transform(half.get(), M) : nullptr); note("Mirror across X = 0 (copy)", right);
    P shaft = uni(std::move(half), right); note("Union (keep originals off): journals M1-M5, 8 webs, 4 pins", shaft);
    // 13-14: the nose and seal step, Revolve of the kept sketch (Front plane) about the shaft's axis, Union
    const double prof[] = {0, -193, 15, -193, 15, -158, 20, -158, 20, -143, 0, -143};  // [r, along the axis]
    const double O[3] = {0, 0, 60}, U[3] = {0, 1, 0}, V[3] = {0, 0, 1}, N[3] = {1, 0, 0};
    char err[256] = "";
    P nose = own(ss_revolve(prof, 6, 360, 0, O, U, V, N, err, sizeof err)); note("Nose and seal step: Revolve the kept sketch 360°", nose);
    shaft = uni(std::move(shaft), nose); note("Union nose", shaft);
    // 15-16: the flange
    P fl = circleBody(143, 0, 60, 50, 14); note("Flange: offset plane x 143, circle Ø100, Extrude 14", fl);
    shaft = uni(std::move(shaft), fl); note("Union flange", shaft);
    if (!shaft) { o.error = "the shaft was not made"; return o; }
    // 17: Fillet R1.6 on 18 edges (web roots on journals and pins, the nose step and the flange root)
    std::vector<int> ch;
    const double xs[16] = {-121, -109, -89, -77, -55, -43, -23, -11, 11, 23, 43, 55, 77, 89, 109, 121};
    const double cz[16] = {60, 90, 90, 60, 60, 30, 30, 60, 60, 30, 30, 60, 60, 90, 90, 60};
    const double rr[16] = {25, 21, 21, 25, 25, 21, 21, 25, 25, 21, 21, 25, 25, 21, 21, 25};
    for (int k = 0; k < 16; ++k) ch.push_back(ring(shaft, xs[k], cz[k], rr[k]));
    ch.push_back(ring(shaft, -143, 60, 25));  // the web rounds journal M1's outer rim here (convex), not the nose step
    ch.push_back(ring(shaft, 143, 60, 25));
    const int found = static_cast<int>(std::count_if(ch.begin(), ch.end(), [](int c) { return c >= 0; }));
    expect(o, found == 18, "the 18 fillet edges found (" + std::to_string(found) + ")");
    ch.erase(std::remove(ch.begin(), ch.end(), -1), ch.end());
    int warn = 0;
    P filleted = own(ss_mesh_fillet_edges(shaft.get(), ch.data(), static_cast<int>(ch.size()), 0, 2.5, 0, 0, 0, 0, &warn, err, sizeof err));
    note("Fillet R2.5 on 18 edges (Auto fillet)", filleted);
    if (!filleted) { o.error = std::string("fillet: ") + err; return o; }
    // 18: Chamfer 1 on the flange's two rims
    std::vector<int> cc = {ring(filleted, 143, 60, 50), ring(filleted, 157, 60, 50)};
    expect(o, cc[0] >= 0 && cc[1] >= 0, "the flange rims found");
    cc.erase(std::remove(cc.begin(), cc.end(), -1), cc.end());
    P chamfered = own(ss_mesh_fillet_edges(filleted.get(), cc.data(), static_cast<int>(cc.size()), 1, 1, 0, 0, 0, 0, &warn, err, sizeof err));
    note("Chamfer 1 mm on the flange rims", chamfered);
    if (!chamfered) { o.error = std::string("chamfer: ") + err; return o; }
    // 19-24: the hole tools: 1 hole Ø6.8 on PCD 75, Move/Rotate Copy by 60° five times; the bore, the nose hole, the keyway
    std::vector<P> tools;
    P hole = circleBody(141, 37.5, 60, 3.4, 18);
    note("Hole tool: circle Ø6.8 on PCD 75 on the flange face, Extrude 18", hole);
    for (int k = 1; k < 6; ++k) {
        double R[16]; const double ax[3] = {1, 0, 0}, c[3] = {0, 0, 60};
        ss_mat_rotation(ax, 60.0 * k, c, R);
        tools.push_back(own(ss_mesh_transform(hole.get(), R)));
    }
    note("Move/Rotate with Copy: Rotate° 60, five copies (6 x M8 on PCD 75)", tools.back());
    tools.push_back(std::move(hole));
    // 4 oil holes Ø5, 22.5° from upright, through the shaft's axis at the outer face of each journal's web, into the pin:
    // a circle Ø5 on Top extruded 120 (both sides), turned 22.5° about Y and moved (Move/Rotate with typed values)
    {
        const double ox[4] = {-121, -55, 55, 121}, tilt[4] = {22.5, 157.5, -157.5, -22.5};
        for (int k = 0; k < 4; ++k) {
            ss_sketch *s = ss_sketch_new();
            ss_sketch_add_circle(s, 0, 0, 2.5, 0);
            ss_plane top{}; top.origin[2] = -60; top.u[0] = 1; top.v[1] = 1; top.n[2] = 1;
            P rod = extrude(s, top, 0, 0, 120);
            ss_sketch_free(s);
            double R[16]; const double ay[3] = {0, 1, 0}, c0[3] = {0, 0, 0};
            ss_mat_rotation(ay, tilt[k], c0, R);
            R[12] += ox[k]; R[14] += 60;
            tools.push_back(own(rod ? ss_mesh_transform(rod.get(), R) : nullptr));
        }
        note("Oil holes: circle Ø5 Extrude 120, Move/Rotate 22.5° and into place, 4 tools", tools.back());
    }
    tools.push_back(circleBody(145, 0, 60, 11, 14)); note("Bore Ø22 x 12 (tool from x 145)", tools.back());
    tools.push_back(circleBody(-195, 0, 60, 4.25, 22)); note("Nose hole Ø8.5 x 20 (tool to x -173)", tools.back());
    {
        ss_sketch *s = ss_sketch_new();
        double r4[4]; (void)r4;
        int ids[4]; ss_sketch_add_rect(s, -188, -4, -163, 4, ids);
        ss_plane pl{}; pl.origin[2] = 71; pl.u[0] = 1; pl.v[1] = 1; pl.n[2] = 1;  // offset plane from Top at z 71
        tools.push_back(extrude(s, pl, -175, 0, 6)); ss_sketch_free(s);
        note("Keyway: offset plane z 71, rectangle 25 x 8, Extrude 6 (tool)", tools.back());
    }
    // 25: Subtract the tool bodies
    P part = std::move(chamfered);
    for (const P &t : tools) { if (!t) { o.error = "a tool body was not made"; return o; } part = own(ss_boolean(part.get(), t.get(), SS_SUBTRACT)); if (!part) break; }
    note("Subtract " + std::to_string(tools.size()) + " tool bodies", part);
    if (!part) { o.error = "subtract failed"; return o; }
    out = std::move(part);
    return o;
}
}  // namespace crank
