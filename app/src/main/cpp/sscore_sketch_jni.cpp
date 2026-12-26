// JNI glue for com.solidsketchapp.app.SsSketch (debug-only native Editor, milestone 5): sketch lines, circles,
// snapping and typed sizes from sscore.h. Compiled only into debug builds (SSCORE_EDITOR). A sketch crosses JNI as a
// jlong handle.
#include <jni.h>

#include <cmath>
#include <vector>

#include "sscore.h"

namespace {

ss_sketch *sk(jlong h) { return reinterpret_cast<ss_sketch *>(h); }

jdoubleArray make(JNIEnv *env, const double *v, int n) {
    jdoubleArray out = env->NewDoubleArray(n);
    if (out) env->SetDoubleArrayRegion(out, 0, n, v);
    return out;
}

// an optional double[2] (null: none)
struct Opt2 {
    double v[2] = {};
    const double *p = nullptr;
    Opt2(JNIEnv *env, jdoubleArray a) {
        if (!a) return;
        env->GetDoubleArrayRegion(a, 0, 2, v);
        p = v;
    }
};

} // namespace

extern "C" JNIEXPORT jlong JNICALL Java_com_solidsketchapp_app_SsSketch_create(JNIEnv *, jclass) {
    return reinterpret_cast<jlong>(ss_sketch_new());
}

extern "C" JNIEXPORT void JNICALL Java_com_solidsketchapp_app_SsSketch_free(JNIEnv *, jclass, jlong h) {
    ss_sketch_free(sk(h));
}

extern "C" JNIEXPORT void JNICALL Java_com_solidsketchapp_app_SsSketch_clear(JNIEnv *, jclass, jlong h) {
    ss_sketch_clear(sk(h));
}

// Undo (step 6.1): a full copy, copying one sketch into another, and comparing two.
extern "C" JNIEXPORT jlong JNICALL Java_com_solidsketchapp_app_SsSketch_clone(JNIEnv *, jclass, jlong h) {
    return reinterpret_cast<jlong>(ss_sketch_clone(sk(h)));
}

extern "C" JNIEXPORT void JNICALL Java_com_solidsketchapp_app_SsSketch_assign(JNIEnv *, jclass, jlong dst, jlong src) {
    ss_sketch_assign(sk(dst), sk(src));
}

extern "C" JNIEXPORT jboolean JNICALL Java_com_solidsketchapp_app_SsSketch_same(JNIEnv *, jclass, jlong a, jlong b) {
    return ss_sketch_same(sk(a), sk(b)) == 1;
}

extern "C" JNIEXPORT jint JNICALL Java_com_solidsketchapp_app_SsSketch_newShape(JNIEnv *, jclass, jlong h) {
    return ss_sketch_new_shape(sk(h));
}

extern "C" JNIEXPORT jint JNICALL Java_com_solidsketchapp_app_SsSketch_addLine(JNIEnv *, jclass, jlong h, jdouble ax,
                                                                               jdouble ay, jdouble bx, jdouble by,
                                                                               jint shape) {
    return ss_sketch_add_line(sk(h), ax, ay, bx, by, shape);
}

extern "C" JNIEXPORT jboolean JNICALL Java_com_solidsketchapp_app_SsSketch_setLine(JNIEnv *, jclass, jlong h, jint id,
                                                                                   jdouble ax, jdouble ay, jdouble bx,
                                                                                   jdouble by) {
    return ss_sketch_set_line(sk(h), id, ax, ay, bx, by) == 1;
}

extern "C" JNIEXPORT jboolean JNICALL Java_com_solidsketchapp_app_SsSketch_removeLine(JNIEnv *, jclass, jlong h,
                                                                                      jint id) {
    return ss_sketch_remove_line(sk(h), id) == 1;
}

extern "C" JNIEXPORT jdoubleArray JNICALL Java_com_solidsketchapp_app_SsSketch_line(JNIEnv *env, jclass, jlong h,
                                                                                    jint id) {
    double l[4];
    return ss_sketch_line(sk(h), id, l) ? make(env, l, 4) : nullptr;
}

extern "C" JNIEXPORT jdoubleArray JNICALL Java_com_solidsketchapp_app_SsSketch_lines(JNIEnv *env, jclass, jlong h) {
    const int n = ss_sketch_line_count(sk(h));
    std::vector<double> v(6 * static_cast<size_t>(n));
    const int got = ss_sketch_lines(sk(h), v.data(), n);
    return make(env, v.data(), 6 * got);
}

extern "C" JNIEXPORT jdoubleArray JNICALL Java_com_solidsketchapp_app_SsSketch_snap(JNIEnv *env, jclass, jlong h,
                                                                                    jdouble x, jdouble y, jdouble tol,
                                                                                    jdouble grid, jdoubleArray anchor,
                                                                                    jdoubleArray start) {
    const Opt2 a(env, anchor), s(env, start);
    double out[3];
    out[2] = ss_sketch_snap(sk(h), x, y, tol, grid, a.p, s.p, out);
    return make(env, out, 3);
}

extern "C" JNIEXPORT jdouble JNICALL Java_com_solidsketchapp_app_SsSketch_gridStep(JNIEnv *, jclass, jdouble wpp) {
    return ss_snap_grid_step(wpp);
}

extern "C" JNIEXPORT jdoubleArray JNICALL Java_com_solidsketchapp_app_SsSketch_withLength(JNIEnv *env, jclass,
                                                                                          jdouble ax, jdouble ay,
                                                                                          jdouble bx, jdouble by,
                                                                                          jdouble length) {
    const double a[2] = {ax, ay}, b[2] = {bx, by};
    double e[2];
    return ss_line_with_length(a, b, length, e) ? make(env, e, 2) : nullptr;
}

extern "C" JNIEXPORT jdouble JNICALL Java_com_solidsketchapp_app_SsSketch_parseLength(JNIEnv *env, jclass,
                                                                                      jstring text) {
    if (!text) return NAN;
    const char *t = env->GetStringUTFChars(text, nullptr);
    double v = NAN;
    if (t) {
        if (!ss_parse_length(t, &v)) v = NAN;
        env->ReleaseStringUTFChars(text, t);
    }
    return v;
}

// ---- rectangles, circles, typed diameters (step 5.3) ----

extern "C" JNIEXPORT jintArray JNICALL Java_com_solidsketchapp_app_SsSketch_addRect(JNIEnv *env, jclass, jlong h,
                                                                                   jdouble ax, jdouble ay, jdouble bx,
                                                                                   jdouble by) {
    jint v[5] = {};
    int ids[4] = {};
    v[0] = ss_sketch_add_rect(sk(h), ax, ay, bx, by, ids);
    if (!v[0]) return nullptr;
    for (int k = 0; k < 4; ++k) v[k + 1] = ids[k];
    jintArray out = env->NewIntArray(5);
    if (out) env->SetIntArrayRegion(out, 0, 5, v);
    return out;
}

extern "C" JNIEXPORT jint JNICALL Java_com_solidsketchapp_app_SsSketch_addCircle(JNIEnv *, jclass, jlong h, jdouble cx,
                                                                                 jdouble cy, jdouble r, jint shape) {
    return ss_sketch_add_circle(sk(h), cx, cy, r, shape);
}

extern "C" JNIEXPORT jboolean JNICALL Java_com_solidsketchapp_app_SsSketch_setCircle(JNIEnv *, jclass, jlong h, jint id,
                                                                                     jdouble cx, jdouble cy, jdouble r) {
    return ss_sketch_set_circle(sk(h), id, cx, cy, r) == 1;
}

extern "C" JNIEXPORT jboolean JNICALL Java_com_solidsketchapp_app_SsSketch_removeCircle(JNIEnv *, jclass, jlong h,
                                                                                        jint id) {
    return ss_sketch_remove_circle(sk(h), id) == 1;
}

extern "C" JNIEXPORT jdoubleArray JNICALL Java_com_solidsketchapp_app_SsSketch_circle(JNIEnv *env, jclass, jlong h,
                                                                                      jint id) {
    double c[3];
    return ss_sketch_circle(sk(h), id, c) ? make(env, c, 3) : nullptr;
}

extern "C" JNIEXPORT jdoubleArray JNICALL Java_com_solidsketchapp_app_SsSketch_circles(JNIEnv *env, jclass, jlong h) {
    const int n = ss_sketch_circle_count(sk(h));
    std::vector<double> v(5 * static_cast<size_t>(n));
    const int got = ss_sketch_circles(sk(h), v.data(), n);
    return make(env, v.data(), 5 * got);
}

extern "C" JNIEXPORT jdouble JNICALL Java_com_solidsketchapp_app_SsSketch_parseDiameter(JNIEnv *env, jclass,
                                                                                        jstring text) {
    if (!text) return NAN;
    const char *t = env->GetStringUTFChars(text, nullptr);
    double v = NAN;
    if (t) {
        if (!ss_parse_diameter(t, &v)) v = NAN;
        env->ReleaseStringUTFChars(text, t);
    }
    return v;
}

extern "C" JNIEXPORT jdoubleArray JNICALL Java_com_solidsketchapp_app_SsSketch_parseSizePair(JNIEnv *env, jclass,
                                                                                            jstring text) {
    if (!text) return nullptr;
    const char *t = env->GetStringUTFChars(text, nullptr);
    double v[2];
    int n = 0;
    if (t) {
        n = ss_parse_size_pair(t, &v[0], &v[1]);
        env->ReleaseStringUTFChars(text, t);
    }
    return n ? make(env, v, n) : nullptr;
}

extern "C" JNIEXPORT jint JNICALL Java_com_solidsketchapp_app_SsSketch_version(JNIEnv *, jclass, jlong h) {
    return static_cast<jint>(ss_sketch_version(sk(h)));
}

// regions: a jlong handle of ss_regions, freed with regionsFree
extern "C" JNIEXPORT jlong JNICALL Java_com_solidsketchapp_app_SsSketch_regions(JNIEnv *, jclass, jlong h) {
    return reinterpret_cast<jlong>(ss_sketch_regions(sk(h)));
}

extern "C" JNIEXPORT void JNICALL Java_com_solidsketchapp_app_SsSketch_regionsFree(JNIEnv *, jclass, jlong r) {
    ss_regions_free(reinterpret_cast<ss_regions *>(r));
}

// All regions in one array: count, then per region: area, inside x, y, loop count, each loop (point count, x, y...),
// triangle count, triangles (6 doubles each).
extern "C" JNIEXPORT jdoubleArray JNICALL Java_com_solidsketchapp_app_SsSketch_regionsData(JNIEnv *env, jclass,
                                                                                          jlong rh) {
    const ss_regions *r = reinterpret_cast<const ss_regions *>(rh);
    const int n = ss_regions_count(r);
    std::vector<double> v{static_cast<double>(n)};
    for (int i = 0; i < n; ++i) {
        double p[2] = {};
        ss_region_point(r, i, p);
        const int loops = ss_region_loop_count(r, i);
        v.insert(v.end(), {ss_region_area(r, i), p[0], p[1], static_cast<double>(loops)});
        for (int k = 0; k < loops; ++k) {
            const int m = ss_region_loop(r, i, k, nullptr, 0);
            v.push_back(m);
            const size_t at = v.size();
            v.resize(at + 2 * static_cast<size_t>(m));
            ss_region_loop(r, i, k, v.data() + at, m);
        }
        const int t = ss_region_triangles(r, i, nullptr, 0);
        v.push_back(t);
        const size_t at = v.size();
        v.resize(at + 6 * static_cast<size_t>(t));
        ss_region_triangles(r, i, v.data() + at, t);
    }
    return make(env, v.data(), static_cast<int>(v.size()));
}

extern "C" JNIEXPORT jint JNICALL Java_com_solidsketchapp_app_SsSketch_regionAt(JNIEnv *, jclass, jlong r, jdouble x,
                                                                                jdouble y) {
    return ss_regions_at(reinterpret_cast<const ss_regions *>(r), x, y);
}

// a plane as 12 doubles: origin, u, v, n
static bool plane_of(JNIEnv *env, jdoubleArray a, ss_plane *p) {
    if (!a || env->GetArrayLength(a) < 12) return false;
    double v[12];
    env->GetDoubleArrayRegion(a, 0, 12, v);
    for (int k = 0; k < 3; ++k) p->origin[k] = v[k], p->u[k] = v[3 + k], p->v[k] = v[6 + k], p->n[k] = v[9 + k];
    return true;
}

// Region i of a regions handle extruded on a plane (12 doubles) from offset `from` to `to`: an ss_mesh handle
// (SsNative.free), or 0 (SsNative.lastError says why).
extern "C" JNIEXPORT jlong JNICALL Java_com_solidsketchapp_app_SsSketch_extrude(JNIEnv *env, jclass, jlong r, jint i,
                                                                                jdoubleArray plane, jdouble from,
                                                                                jdouble to) {
    ss_plane p;
    if (!plane_of(env, plane, &p)) return 0;
    return reinterpret_cast<jlong>(ss_extrude_region(reinterpret_cast<const ss_regions *>(r), i, &p, from, to));
}

// How far a long prism from the plane through origin along unit normal n goes before it enters body (step 5.8, the
// cut preview): {1, reach}, {0} if they do not overlap, or {-1} if Manifold failed.
extern "C" JNIEXPORT jdoubleArray JNICALL Java_com_solidsketchapp_app_SsSketch_overlapReach(JNIEnv *env, jclass,
                                                                                           jlong body, jlong prism,
                                                                                           jdoubleArray origin,
                                                                                           jdoubleArray n) {
    double o[3], d[3], reach = 0;
    env->GetDoubleArrayRegion(origin, 0, 3, o);
    env->GetDoubleArrayRegion(n, 0, 3, d);
    const int r = ss_overlap_reach(reinterpret_cast<const ss_mesh *>(body), reinterpret_cast<const ss_mesh *>(prism), o, d,
                                   &reach);
    const double v[2] = {static_cast<double>(r), reach};
    return make(env, v, r == 1 ? 2 : 1);
}

// ---- body faces (step 5.7) ----
// The nearest triangle of a mesh hit by a ray (6 doubles: origin, direction): triangle, t; or null.
extern "C" JNIEXPORT jdoubleArray JNICALL Java_com_solidsketchapp_app_SsSketch_rayHit(JNIEnv *env, jclass, jlong m,
                                                                                     jdoubleArray ray) {
    double r[6], t = 0;
    env->GetDoubleArrayRegion(ray, 0, 6, r);
    const int tri = ss_mesh_ray_hit(reinterpret_cast<const ss_mesh *>(m), r, r + 3, &t);
    if (tri < 0) return nullptr;
    const double v[2] = {static_cast<double>(tri), t};
    return make(env, v, 2);
}

// The flat face of a mesh that a triangle lies in: its plane (12 doubles) then its loops as ss_mesh_flat_face writes
// them; null if the triangle is on a curved surface.
extern "C" JNIEXPORT jdoubleArray JNICALL Java_com_solidsketchapp_app_SsSketch_flatFace(JNIEnv *env, jclass, jlong m,
                                                                                       jint tri) {
    const auto *mesh = reinterpret_cast<const ss_mesh *>(m);
    const int need = ss_mesh_flat_face(mesh, tri, nullptr, nullptr, 0);
    if (need <= 0) return nullptr;
    std::vector<double> v(12 + need);
    ss_plane p;
    ss_mesh_flat_face(mesh, tri, &p, v.data() + 12, need);
    for (int k = 0; k < 3; ++k) v[k] = p.origin[k], v[3 + k] = p.u[k], v[6 + k] = p.v[k], v[9 + k] = p.n[k];
    return make(env, v.data(), static_cast<int>(v.size()));
}

// The face being sketched on: its loops (as flatFace gives them after the plane), or null for none.
extern "C" JNIEXPORT void JNICALL Java_com_solidsketchapp_app_SsSketch_setFace(JNIEnv *env, jclass, jlong h,
                                                                               jdoubleArray loops) {
    if (!loops) {
        ss_sketch_set_face(sk(h), nullptr, 0);
        return;
    }
    const int n = env->GetArrayLength(loops);
    std::vector<double> v(n);
    env->GetDoubleArrayRegion(loops, 0, n, v.data());
    ss_sketch_set_face(sk(h), v.data(), n);
}

// Where the world origin lies on the plane (u, v), or null if it does not.
extern "C" JNIEXPORT void JNICALL Java_com_solidsketchapp_app_SsSketch_setOrigin(JNIEnv *env, jclass, jlong h,
                                                                                 jdoubleArray uv) {
    const Opt2 o(env, uv);
    ss_sketch_set_origin(sk(h), o.p);
}

// A body's edge lines: 6 floats per edge (both ends), or null.
extern "C" JNIEXPORT jfloatArray JNICALL Java_com_solidsketchapp_app_SsSketch_edgeData(JNIEnv *env, jclass, jlong m,
                                                                                      jdouble crease) {
    int n = 0;
    float *e = ss_mesh_edge_data(reinterpret_cast<const ss_mesh *>(m), crease, &n);
    if (!e) return nullptr;
    jfloatArray out = env->NewFloatArray(n);
    if (out) env->SetFloatArrayRegion(out, 0, n, e);
    ss_free(e);
    return out;
}

// Studio view's wires: 6 floats per edge, or null.
extern "C" JNIEXPORT jfloatArray JNICALL Java_com_solidsketchapp_app_SsSketch_wireData(JNIEnv *env, jclass, jlong m) {
    int n = 0;
    float *e = ss_mesh_wire_data(reinterpret_cast<const ss_mesh *>(m), &n);
    if (!e) return nullptr;
    jfloatArray out = env->NewFloatArray(n);
    if (out) env->SetFloatArrayRegion(out, 0, n, e);
    ss_free(e);
    return out;
}

// ---- editing (step 5.6). A drag crosses JNI as a jlong handle; release it with dragFree. ----
namespace {
ss_sketch_drag *dr(jlong d) { return reinterpret_cast<ss_sketch_drag *>(d); }
} // namespace

// The rectangle with a corner at (x, y): its 4 corners from there (8 doubles), or null.
extern "C" JNIEXPORT jdoubleArray JNICALL Java_com_solidsketchapp_app_SsSketch_rectAt(JNIEnv *env, jclass, jlong h,
                                                                                    jdouble x, jdouble y) {
    double out[8];
    return ss_sketch_rect_at(sk(h), x, y, out) ? make(env, out, 8) : nullptr;
}

// Horizontal (vertical false) or Vertical for line id: SS_LEVEL_* (step 5.8).
extern "C" JNIEXPORT jint JNICALL Java_com_solidsketchapp_app_SsSketch_level(JNIEnv *, jclass, jlong h, jint id,
                                                                             jboolean vertical) {
    return ss_sketch_level(sk(h), id, vertical ? 1 : 0);
}

// The angle of line id in degrees (step 5.8b): SS_LEVEL_*.
extern "C" JNIEXPORT jint JNICALL Java_com_solidsketchapp_app_SsSketch_setAngle(JNIEnv *, jclass, jlong h, jint id,
                                                                                jdouble degrees) {
    return ss_sketch_set_angle(sk(h), id, degrees);
}

extern "C" JNIEXPORT jboolean JNICALL Java_com_solidsketchapp_app_SsSketch_setLength(JNIEnv *, jclass, jlong h, jint id,
                                                                                     jdouble length) {
    return ss_sketch_set_length(sk(h), id, length) == 1;
}

extern "C" JNIEXPORT jint JNICALL Java_com_solidsketchapp_app_SsSketch_deletePoint(JNIEnv *, jclass, jlong h, jdouble x,
                                                                                   jdouble y) {
    return ss_sketch_delete_point(sk(h), x, y);
}

extern "C" JNIEXPORT jint JNICALL Java_com_solidsketchapp_app_SsSketch_deleteLoop(JNIEnv *, jclass, jlong h, jlong r,
                                                                                  jint i, jint k) {
    return ss_sketch_delete_loop(sk(h), reinterpret_cast<const ss_regions *>(r), i, k);
}

extern "C" JNIEXPORT jlong JNICALL Java_com_solidsketchapp_app_SsSketch_dragPoint(JNIEnv *, jclass, jlong h, jdouble x,
                                                                                  jdouble y) {
    return reinterpret_cast<jlong>(ss_sketch_drag_point(sk(h), x, y));
}

extern "C" JNIEXPORT jlong JNICALL Java_com_solidsketchapp_app_SsSketch_dragLine(JNIEnv *, jclass, jlong h, jint id,
                                                                                 jdouble px, jdouble py) {
    return reinterpret_cast<jlong>(ss_sketch_drag_line(sk(h), id, px, py));
}

extern "C" JNIEXPORT jlong JNICALL Java_com_solidsketchapp_app_SsSketch_dragCircle(JNIEnv *, jclass, jlong h, jint id,
                                                                                   jboolean radius) {
    return reinterpret_cast<jlong>(ss_sketch_drag_circle(sk(h), id, radius ? 1 : 0));
}

extern "C" JNIEXPORT jint JNICALL Java_com_solidsketchapp_app_SsSketch_dragKind(JNIEnv *, jclass, jlong d) {
    return ss_sketch_drag_kind(dr(d));
}

// The drag's new position: snap kind, then the 4 doubles of ss_sketch_drag_to.
extern "C" JNIEXPORT jdoubleArray JNICALL Java_com_solidsketchapp_app_SsSketch_dragTo(JNIEnv *env, jclass, jlong d,
                                                                                    jdouble x, jdouble y, jdouble tol,
                                                                                    jdouble grid) {
    double v[5] = {};
    v[0] = ss_sketch_drag_to(dr(d), x, y, tol, grid, v + 1);
    return make(env, v, 5);
}

extern "C" JNIEXPORT void JNICALL Java_com_solidsketchapp_app_SsSketch_dragCancel(JNIEnv *, jclass, jlong d) {
    ss_sketch_drag_cancel(dr(d));
}

extern "C" JNIEXPORT void JNICALL Java_com_solidsketchapp_app_SsSketch_dragFree(JNIEnv *, jclass, jlong d) {
    ss_sketch_drag_free(dr(d));
}
