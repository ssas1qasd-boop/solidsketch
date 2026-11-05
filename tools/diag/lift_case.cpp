// 6.6e diagnostic: the owner's case, lifted 1.5 then 0.6, undo; per-face report and dumps for rendering
#include "sscore.h"
#include <cstdio>
#include <cmath>
#include <vector>
#include <string>
#include <cstdlib>
static std::string D;
static void dump(const char *tag, ss_mesh *m, int sel) {
    int cnt = 0;
    float *d = ss_mesh_render_data(m, 40, &cnt);
    std::string fn = D + "/" + tag + ".rd";
    FILE *f = fopen(fn.c_str(), "wb"); fwrite(d, 4, cnt, f); fclose(f);
    int nt = cnt / 18;
    std::vector<int> tf(nt); ss_mesh_tri_faces(m, tf.data(), nt);
    fn = D + "/" + tag + ".tf"; f = fopen(fn.c_str(), "wb"); fwrite(tf.data(), 4, nt, f); fclose(f);
    ss_free(d);
    { int ec = 0; float *e = ss_mesh_feature_edges(m, &ec); fn = D + "/" + tag + ".ed"; f = fopen(fn.c_str(), "wb"); fwrite(e, 4, ec, f); fclose(f); ss_free(e);
      printf("   feature edge segments: %d\n", ec / 6); }
    int nf = ss_mesh_face_count(m);
    std::vector<int> cntf(nf, 0); for (int t : tf) if (t >= 0) cntf[t]++;
    printf("== %s: solid %d, triangles %d, faces %d, volume %.6f, area %.6f, selected %d\n", tag, ss_mesh_is_solid(m), nt, nf,
           ss_mesh_volume(m), ss_mesh_area(m), sel);
    for (int i = 0; i < nf; ++i) {
        double w[8], c[8];
        ss_mesh_face_info(m, i, w);
        printf("  face %2d: %4d tris, area %9.4f, centre (%.3f %.3f %.3f), n (%.3f %.3f %.3f) %s", i, cntf[i], w[0], w[1], w[2], w[3], w[4], w[5], w[6], w[7] ? "flat" : "curved");
        if (ss_mesh_face_cylinder(m, i, c)) printf("  CYL R %.5f c (%.3f %.3f %.3f) axis (%.3f %.3f %.3f) %s", c[0], c[1], c[2], c[3], c[4], c[5], c[6], c[7] ? "HOLE" : "boss");
        printf("%s\n", i == sel ? "  <== target" : "");
    }
}
int main(int argc, char **argv) {
    D = argv[1];
    // args: out_dir [hole x (1.5)] [R (1.118)] [box height (5)] [first lift (1.5)] [hole y (2.5)]
    const double W = 6, Dp = 5, cx = atof(argc > 2 ? argv[2] : "1.5"), R = atof(argc > 3 ? argv[3] : "1.118"),
                 H = atof(argc > 4 ? argv[4] : "5"), L1 = atof(argc > 5 ? argv[5] : "1.5"), cy = atof(argc > 6 ? argv[6] : "2.5");
    ss_sketch *s1 = ss_sketch_new();
    ss_sketch_add_rect(s1, 0, 0, W, Dp, nullptr);
    ss_regions *r1 = ss_sketch_regions(s1);
    const ss_plane top = {{0, 0, 0}, {1, 0, 0}, {0, 1, 0}, {0, 0, 1}};
    ss_mesh *body = ss_extrude_region(r1, 0, &top, 0, H);
    ss_sketch *s2 = ss_sketch_new();
    ss_sketch_add_circle(s2, cx, cy, R, ss_sketch_new_shape(s2));
    ss_regions *r2 = ss_sketch_regions(s2);
    const ss_plane face = {{0, 0, H}, {1, 0, 0}, {0, 1, 0}, {0, 0, 1}};
    ss_mesh *prism = ss_extrude_region(r2, 0, &face, -H, 0);
    ss_mesh *b0 = ss_boolean(body, prism, SS_SUBTRACT);
    int hole = -1;
    for (int f = 0; f < ss_mesh_face_count(b0); ++f) { double ci[8]; if (ss_mesh_face_cylinder(b0, f, ci) && ci[7] == 1) hole = f; }
    dump("s0_original", b0, hole);
    double M1[16] = {1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1, 0, 0, 0, L1, 1};
    int nf1 = -1;
    ss_mesh *b1 = ss_mesh_move_face(b0, hole, M1, &nf1);
    if (!b1) { printf("lift 1 failed: %s\n", ss_last_error()); return 1; }
    dump("s1_lift", b1, nf1);
    double M2[16] = {1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1, 0, 0, 0, 0.6, 1};
    int nf2 = -1;
    ss_mesh *b2 = ss_mesh_move_face(b1, nf1, M2, &nf2);
    if (!b2) { printf("lift 2 failed: %s\n", ss_last_error()); return 1; }
    dump("s2_lift06", b2, nf2);
    // a live (dragging) result for comparison
    int nfl = -1;
    ss_mesh *bl = ss_mesh_move_face_ex(b1, nf1, M2, 1, &nfl);
    if (bl) dump("s2_live", bl, nfl);
    // one 2.1 lift straight from the original for comparison
    double M3[16] = {1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1, 0, 0, 0, 2.1, 1};
    int nf3 = -1;
    ss_mesh *b3 = ss_mesh_move_face(b0, hole, M3, &nf3);
    if (b3) dump("s3_lift21_once", b3, nf3);
    dump("s4_undo", b0, hole);
    return 0;
}
