// JNI glue for com.solidsketchapp.app.SsSketch (debug-only native Editor, milestone 5): sketch lines, snapping and
// typed lengths from sscore.h. Compiled only into debug builds (SSCORE_EDITOR). A sketch crosses JNI as a jlong handle.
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
