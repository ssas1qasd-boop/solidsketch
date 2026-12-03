// JNI glue for the OpenCASCADE steps (milestone 8). Builds without OCCT too: the functions then report "not available".
#include <jni.h>

#include <string>
#include <vector>

#include "sscore.h"
#ifdef SS_HAVE_OCCT
#include "ss_brep.h"
#include "ss_step.h"
#endif

namespace {
thread_local std::string g_err;
}

extern "C" JNIEXPORT jboolean JNICALL Java_com_solidsketchapp_app_SsOcct_available(JNIEnv *, jclass) {
#ifdef SS_HAVE_OCCT
    return JNI_TRUE;
#else
    return JNI_FALSE;
#endif
}

// Step 8.2: the filleted body (a mesh handle, 0 if it failed; lastError() says why, per calling thread).
extern "C" JNIEXPORT jlong JNICALL Java_com_solidsketchapp_app_SsOcct_fillet(JNIEnv *env, jclass, jlong m, jdoubleArray pts, jintArray counts,
                                                                           jdouble radius, jint timeMs) {
#ifdef SS_HAVE_OCCT
    const jsize np = env->GetArrayLength(pts), nc = env->GetArrayLength(counts);
    std::vector<double> p(np);
    std::vector<int> c(nc);
    env->GetDoubleArrayRegion(pts, 0, np, p.data());
    env->GetIntArrayRegion(counts, 0, nc, c.data());
    char err[256] = "";
    int rounded = 0;
    ss_mesh *res = ss_mesh_fillet(reinterpret_cast<ss_mesh *>(m), p.data(), c.data(), nc, radius, timeMs, nullptr, &rounded, err, sizeof err);
    g_err = res ? "" : (err[0] ? err : "The fillet failed");
    return reinterpret_cast<jlong>(res);
#else
    (void)env; (void)m; (void)pts; (void)counts; (void)radius; (void)timeMs;
    g_err = "The exact engine is not in this build";
    return 0;
#endif
}

extern "C" JNIEXPORT jstring JNICALL Java_com_solidsketchapp_app_SsOcct_lastError(JNIEnv *env, jclass) {
    return env->NewStringUTF(g_err.c_str());
}

// ---- Step 8.5: STEP export (AP214, mm), one body at a time so the app can show "body i of n" ----
extern "C" JNIEXPORT jlong JNICALL Java_com_solidsketchapp_app_SsOcct_stepNew(JNIEnv *, jclass) {
#ifdef SS_HAVE_OCCT
    return reinterpret_cast<jlong>(ss_step_new());
#else
    g_err = "The exact engine is not in this build";
    return 0;
#endif
}
// [ok, exact, true faces, faceted faces, faceted triangles, fallback, volume written, volume of the mesh]; lastError() if ok is 0
extern "C" JNIEXPORT jdoubleArray JNICALL Java_com_solidsketchapp_app_SsOcct_stepAdd(JNIEnv *env, jclass, jlong h, jlong m) {
    double v[8] = {0, 0, 0, 0, 0, 0, 0, 0};
#ifdef SS_HAVE_OCCT
    ss_step_body b;
    v[0] = ss_step_add(reinterpret_cast<ss_step *>(h), reinterpret_cast<ss_mesh *>(m), &b);
    v[1] = b.exact; v[2] = b.true_faces; v[3] = b.faceted_faces; v[4] = b.faceted_tris; v[5] = b.fallback; v[6] = b.volume; v[7] = b.volume_mesh;
    g_err = v[0] != 0 ? "" : b.err;
#else
    (void)h; (void)m;
    g_err = "The exact engine is not in this build";
#endif
    jdoubleArray out = env->NewDoubleArray(8);
    if (out) env->SetDoubleArrayRegion(out, 0, 8, v);
    return out;
}
extern "C" JNIEXPORT jboolean JNICALL Java_com_solidsketchapp_app_SsOcct_stepWrite(JNIEnv *env, jclass, jlong h, jstring path) {
#ifdef SS_HAVE_OCCT
    const char *p = env->GetStringUTFChars(path, nullptr);
    char err[200] = "";
    const int ok = ss_step_write(reinterpret_cast<ss_step *>(h), p, err, sizeof err);
    env->ReleaseStringUTFChars(path, p);
    g_err = ok ? "" : err;
    return ok ? JNI_TRUE : JNI_FALSE;
#else
    (void)env; (void)h; (void)path;
    g_err = "The exact engine is not in this build";
    return JNI_FALSE;
#endif
}
// M8 gap 4: the cancel token (SsNative.cancelNew; 0: none) stepAdd polls; a cancelled writer is freed, not written.
extern "C" JNIEXPORT void JNICALL Java_com_solidsketchapp_app_SsOcct_stepSetCancel(JNIEnv *, jclass, jlong h, jlong c) {
#ifdef SS_HAVE_OCCT
    ss_step_set_cancel(reinterpret_cast<ss_step *>(h), reinterpret_cast<ss_cancel *>(c));
#else
    (void)h; (void)c;
#endif
}
extern "C" JNIEXPORT void JNICALL Java_com_solidsketchapp_app_SsOcct_stepFree(JNIEnv *, jclass, jlong h) {
#ifdef SS_HAVE_OCCT
    ss_step_free(reinterpret_cast<ss_step *>(h));
#else
    (void)h;
#endif
}

// AI agents ("+" > Files): the solids of a STEP file as mesh handles (empty, and lastError(), if none).
extern "C" JNIEXPORT jlongArray JNICALL Java_com_solidsketchapp_app_SsOcct_stepRead(JNIEnv *env, jclass, jstring path) {
#ifdef SS_HAVE_OCCT
    const char *p = env->GetStringUTFChars(path, nullptr);
    std::vector<ss_mesh *> out(64);
    char err[256] = "";
    const int n = ss_step_read_meshes(p, out.data(), static_cast<int>(out.size()), err, sizeof err);
    env->ReleaseStringUTFChars(path, p);
    g_err = n > 0 ? "" : (err[0] ? err : "The STEP file could not be read");
    jlongArray r = env->NewLongArray(n);
    std::vector<jlong> h(n);
    for (int i = 0; i < n; ++i) h[i] = reinterpret_cast<jlong>(out[i]);
    if (n > 0) env->SetLongArrayRegion(r, 0, n, h.data());
    return r;
#else
    (void)path;
    g_err = "STEP import needs the exact engine, which is not in this build";
    return env->NewLongArray(0);
#endif
}
