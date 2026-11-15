// JNI glue for com.solidsketchapp.app.SsCore (Java, debug self-tests) and SsNative (Kotlin, solids).
// Keep logic out of here: it belongs in sscore, behind the C API in sscore.h.
#include <jni.h>
#include <android/log.h>

#include <vector>

#include "sscore.h"
#ifdef SS_HAVE_OCCT
#include "ss_occt.h"
#endif

namespace {

ss_mesh *mesh(jlong h) { return reinterpret_cast<ss_mesh *>(h); }
jlong handle(ss_mesh *m) { return reinterpret_cast<jlong>(m); }

} // namespace

// ---- SsCore (debug self-tests) ----

extern "C" JNIEXPORT jstring JNICALL
Java_com_solidsketchapp_app_SsCore_buildInfo(JNIEnv *env, jclass) {
    char buf[256];
    sscore_build_info(buf, sizeof buf);
    return env->NewStringUTF(buf);
}

// Milestone 8.0: null when this build has no OpenCASCADE, else the self-test line ("FAILED: ..." on a bad result).
extern "C" JNIEXPORT jstring JNICALL
Java_com_solidsketchapp_app_SsCore_occtInfo(JNIEnv *env, jclass) {
#ifdef SS_HAVE_OCCT
    char buf[256];
    int rc = ss_occt_selftest(buf, sizeof buf);
    __android_log_print(rc == 0 ? ANDROID_LOG_INFO : ANDROID_LOG_ERROR, "sscore", "occt rc=%d %s", rc, buf);
    if (rc != 0) { char b2[300]; snprintf(b2, sizeof b2, "FAILED: %s", buf); return env->NewStringUTF(b2); }
    return env->NewStringUTF(buf);
#else
    return nullptr;
#endif
}

extern "C" JNIEXPORT jint JNICALL
Java_com_solidsketchapp_app_SsCore_selfTest(JNIEnv *, jclass) {
    int rc = sscore_selftest();
    __android_log_print(rc == 0 ? ANDROID_LOG_INFO : ANDROID_LOG_ERROR, "sscore", "selftest rc=%d", rc);
    return rc;
}

extern "C" JNIEXPORT jint JNICALL
Java_com_solidsketchapp_app_SsCore_testCount(JNIEnv *, jclass) {
    return sscore_test_count();
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_solidsketchapp_app_SsCore_testName(JNIEnv *env, jclass, jint index) {
    return env->NewStringUTF(sscore_test_name(index));
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_solidsketchapp_app_SsCore_runTest(JNIEnv *env, jclass, jint index) {
    char buf[512];
    __android_log_print(ANDROID_LOG_INFO, "sscore", "test %d start: %s", index, sscore_test_name(index));
    int ok = sscore_run_test(index, buf, sizeof buf);
    __android_log_print(ok ? ANDROID_LOG_INFO : ANDROID_LOG_ERROR, "sscore", "test %d: %s", index, buf);
    return env->NewStringUTF(buf);
}

// ---- SsNative (solids; handles are ss_mesh pointers, 0 = failure) ----

extern "C" JNIEXPORT jlong JNICALL
Java_com_solidsketchapp_app_SsNative_box(JNIEnv *, jclass, jdouble x, jdouble y, jdouble z, jdouble dx, jdouble dy,
                                         jdouble dz) {
    return handle(ss_box(x, y, z, dx, dy, dz));
}

extern "C" JNIEXPORT jlong JNICALL
Java_com_solidsketchapp_app_SsNative_cylinder(JNIEnv *, jclass, jdouble cx, jdouble cy, jdouble cz, jdouble r, jdouble h,
                                              jint segments) {
    return handle(ss_cylinder(cx, cy, cz, r, h, segments));
}

extern "C" JNIEXPORT jlong JNICALL
Java_com_solidsketchapp_app_SsNative_sphere(JNIEnv *, jclass, jdouble cx, jdouble cy, jdouble cz, jdouble r,
                                            jint segments, jint rings) {
    return handle(ss_sphere(cx, cy, cz, r, segments, rings));
}

extern "C" JNIEXPORT jlong JNICALL
Java_com_solidsketchapp_app_SsNative_booleanOp(JNIEnv *, jclass, jlong a, jlong b, jint op) {
    return handle(ss_boolean(mesh(a), mesh(b), op));
}

extern "C" JNIEXPORT jlong JNICALL
Java_com_solidsketchapp_app_SsNative_booleanEx(JNIEnv *, jclass, jlong a, jlong b, jint op, jint fallbackMs,
                                               jlong cancel, jlong memAvailable) {
    return handle(ss_boolean_ex(mesh(a), mesh(b), op, fallbackMs, reinterpret_cast<ss_cancel *>(cancel), memAvailable));
}

extern "C" JNIEXPORT jlong JNICALL
Java_com_solidsketchapp_app_SsNative_cancelNew(JNIEnv *, jclass) {
    return reinterpret_cast<jlong>(ss_cancel_new());
}

extern "C" JNIEXPORT void JNICALL
Java_com_solidsketchapp_app_SsNative_cancelRequest(JNIEnv *, jclass, jlong c) {
    ss_cancel_request(reinterpret_cast<ss_cancel *>(c));
}

extern "C" JNIEXPORT void JNICALL
Java_com_solidsketchapp_app_SsNative_cancelFree(JNIEnv *, jclass, jlong c) {
    ss_cancel_free(reinterpret_cast<ss_cancel *>(c));
}

extern "C" JNIEXPORT void JNICALL
Java_com_solidsketchapp_app_SsNative_free(JNIEnv *, jclass, jlong h) {
    ss_mesh_free(mesh(h));
}

// Undo (step 6.1): one more holder of a mesh; SsNative.free drops one.
extern "C" JNIEXPORT jlong JNICALL
Java_com_solidsketchapp_app_SsNative_retain(JNIEnv *, jclass, jlong h) {
    return reinterpret_cast<jlong>(ss_mesh_retain(reinterpret_cast<ss_mesh *>(h)));
}

extern "C" JNIEXPORT jint JNICALL
Java_com_solidsketchapp_app_SsNative_holders(JNIEnv *, jclass, jlong h) {
    return ss_mesh_holders(reinterpret_cast<const ss_mesh *>(h));
}

extern "C" JNIEXPORT jint JNICALL
Java_com_solidsketchapp_app_SsNative_triangleCount(JNIEnv *, jclass, jlong h) {
    return ss_mesh_triangle_count(mesh(h));
}

extern "C" JNIEXPORT jdouble JNICALL
Java_com_solidsketchapp_app_SsNative_volume(JNIEnv *, jclass, jlong h) {
    return ss_mesh_volume(mesh(h));
}

extern "C" JNIEXPORT jfloatArray JNICALL
Java_com_solidsketchapp_app_SsNative_renderData(JNIEnv *env, jclass, jlong h, jdouble creaseDeg) {
    int count = 0;
    float *data = ss_mesh_render_data(mesh(h), creaseDeg, &count);
    if (!data) return nullptr;
    jfloatArray out = env->NewFloatArray(count);
    if (out) env->SetFloatArrayRegion(out, 0, count, data);
    ss_free(data);
    return out;
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_solidsketchapp_app_SsNative_lastError(JNIEnv *env, jclass) {
    return env->NewStringUTF(ss_last_error());
}

extern "C" JNIEXPORT jint JNICALL
Java_com_solidsketchapp_app_SsNative_lastErrorCode(JNIEnv *, jclass) {
    return ss_last_error_code();
}

extern "C" JNIEXPORT jint JNICALL
Java_com_solidsketchapp_app_SsNative_lastEngine(JNIEnv *, jclass) {
    return ss_last_engine();
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_solidsketchapp_app_SsNative_lastFallbackReason(JNIEnv *env, jclass) {
    return env->NewStringUTF(ss_last_fallback_reason());
}
