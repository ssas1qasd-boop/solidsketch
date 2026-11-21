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

// Step 8.5: the bodies written to path as one STEP file (AP242, mm, one named solid each). Returns
// [exact, faceted] on success, or null (lastError() says why).
extern "C" JNIEXPORT jintArray JNICALL Java_com_solidsketchapp_app_SsOcct_stepWrite(JNIEnv *env, jclass, jlongArray meshes, jobjectArray names,
                                                                                   jstring path, jint timeMs) {
#ifdef SS_HAVE_OCCT
    const jsize n = meshes ? env->GetArrayLength(meshes) : 0;
    std::vector<jlong> h(n);
    if (n) env->GetLongArrayRegion(meshes, 0, n, h.data());
    std::vector<const ss_mesh *> m;
    std::vector<std::string> nm;
    for (jsize i = 0; i < n; ++i) {
        m.push_back(reinterpret_cast<const ss_mesh *>(h[i]));
        std::string s;
        jstring js = names && i < env->GetArrayLength(names) ? static_cast<jstring>(env->GetObjectArrayElement(names, i)) : nullptr;
        if (js) {
            const char *c = env->GetStringUTFChars(js, nullptr);
            if (c) { s = c; env->ReleaseStringUTFChars(js, c); }
            env->DeleteLocalRef(js);
        }
        nm.push_back(s);
    }
    std::vector<const char *> np;
    for (auto &s : nm) np.push_back(s.c_str());
    const char *p = env->GetStringUTFChars(path, nullptr);
    char err[256] = "";
    ss_step_report rep{};
    const int rc = ss_step_write(m.data(), np.data(), static_cast<int>(n), p, timeMs, nullptr, &rep, err, sizeof err);
    env->ReleaseStringUTFChars(path, p);
    g_err = rc == 0 ? "" : (err[0] ? err : "STEP export failed");
    if (rc != 0) return nullptr;
    jintArray out = env->NewIntArray(2);
    const jint v[2] = {rep.exact, rep.faceted};
    if (out) env->SetIntArrayRegion(out, 0, 2, v);
    return out;
#else
    (void)env; (void)meshes; (void)names; (void)path; (void)timeMs;
    g_err = "STEP export is not in this build (no OpenCASCADE)";
    return nullptr;
#endif
}

extern "C" JNIEXPORT jstring JNICALL Java_com_solidsketchapp_app_SsOcct_lastError(JNIEnv *env, jclass) {
    return env->NewStringUTF(g_err.c_str());
}
