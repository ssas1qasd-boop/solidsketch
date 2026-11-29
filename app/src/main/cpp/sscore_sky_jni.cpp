// JNI glue for Sky mode (M10, debug builds: SsSky.kt). Meshes are ss_mesh handles (jlong), as in SsNative.
#include <jni.h>

#include <vector>

#include "sscore_sky.h"

namespace {
std::vector<double> doubles(JNIEnv *env, jdoubleArray a) {
    std::vector<double> v(a ? env->GetArrayLength(a) : 0);
    if (!v.empty()) env->GetDoubleArrayRegion(a, 0, static_cast<jsize>(v.size()), v.data());
    return v;
}
jdoubleArray array(JNIEnv *env, const double *p, int n) {
    jdoubleArray a = env->NewDoubleArray(n);
    if (a) env->SetDoubleArrayRegion(a, 0, n, p);
    return a;
}
const ss_mesh *mesh(jlong h) { return reinterpret_cast<const ss_mesh *>(h); }
} // namespace

extern "C" {

JNIEXPORT jstring JNICALL Java_com_solidsketchapp_app_sky_SsSky_version(JNIEnv *env, jclass) {
    return env->NewStringUTF(sscore_sky_version());
}

JNIEXPORT jdoubleArray JNICALL Java_com_solidsketchapp_app_sky_SsSky_frame(JNIEnv *env, jclass, jlong m, jint axis) {
    double f[SKY_FRAME];
    return sscore_sky_frame(mesh(m), axis, f) ? array(env, f, SKY_FRAME) : nullptr;
}

JNIEXPORT jdouble JNICALL Java_com_solidsketchapp_app_sky_SsSky_frac(JNIEnv *env, jclass, jlong m, jdoubleArray frame, jdoubleArray ops, jdouble tol) {
    const auto f = doubles(env, frame), p = doubles(env, ops);
    return f.size() == SKY_FRAME ? sscore_sky_frac(mesh(m), f.data(), p.data(), static_cast<int>(p.size()), tol) : 1.0 / 64;
}

JNIEXPORT jlong JNICALL Java_com_solidsketchapp_app_sky_SsSky_refine(JNIEnv *env, jclass, jlong m, jdoubleArray frame, jdouble frac, jdoubleArray ops) {
    const auto f = doubles(env, frame), p = doubles(env, ops);
    if (f.size() != SKY_FRAME) return 0;
    double k[16];
    const int nk = sscore_sky_kinks(p.data(), static_cast<int>(p.size()), k, 16);
    return reinterpret_cast<jlong>(sscore_sky_refine(mesh(m), f.data(), frac, k, nk));
}

JNIEXPORT jlong JNICALL Java_com_solidsketchapp_app_sky_SsSky_apply(JNIEnv *env, jclass, jlong m, jdoubleArray frame, jdoubleArray ops, jboolean live) {
    const auto f = doubles(env, frame), p = doubles(env, ops);
    if (f.size() != SKY_FRAME) return 0;
    return reinterpret_cast<jlong>(sscore_sky_apply(mesh(m), f.data(), p.data(), static_cast<int>(p.size()), live ? 1 : 0));
}

JNIEXPORT jdoubleArray JNICALL Java_com_solidsketchapp_app_sky_SsSky_points(JNIEnv *env, jclass, jdoubleArray frame, jdoubleArray ops, jdoubleArray pts) {
    const auto f = doubles(env, frame), p = doubles(env, ops);
    auto q = doubles(env, pts);
    if (f.size() != SKY_FRAME || !sscore_sky_points(f.data(), p.data(), static_cast<int>(p.size()), q.data(), static_cast<int>(q.size() / 3), q.data()))
        return nullptr;
    return array(env, q.data(), static_cast<int>(q.size()));
}

} // extern "C"
