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

// Region i of a regions handle extruded on principal plane `plane` from offset `from` to `to`: an ss_mesh handle
// (SsNative.free), or 0 (SsNative.lastError says why).
extern "C" JNIEXPORT jlong JNICALL Java_com_solidsketchapp_app_SsSketch_extrude(JNIEnv *, jclass, jlong r, jint i,
                                                                                jint plane, jdouble from, jdouble to) {
    ss_plane p;
    if (!ss_plane_principal(plane, &p)) return 0;
    return reinterpret_cast<jlong>(ss_extrude_region(reinterpret_cast<const ss_regions *>(r), i, &p, from, to));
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
