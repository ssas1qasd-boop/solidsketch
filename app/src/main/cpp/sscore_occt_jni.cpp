// JNI glue for the OpenCASCADE steps (milestone 8). Builds without OCCT too: the functions then report "not available".
#include <jni.h>

#include <string>
#include <vector>

#include "sscore.h"
#ifdef SS_HAVE_OCCT
#include "ss_brep.h"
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
