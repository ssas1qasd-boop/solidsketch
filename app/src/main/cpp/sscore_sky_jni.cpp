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

// ---- the Sky layer (K2): ops as 26 doubles each: type, axis[13], region[4], p[8] ----
static std::vector<sky_op> ops_of(JNIEnv *env, jdoubleArray a) {
    const auto v = doubles(env, a);
    std::vector<sky_op> out(v.size() / 26);
    for (std::size_t i = 0; i < out.size(); ++i) {
        const double *q = &v[26 * i];
        out[i].type = static_cast<int>(q[0]);
        for (int k = 0; k < SKY_FRAME; ++k) out[i].axis[k] = q[1 + k];
        for (int k = 0; k < 4; ++k) out[i].region[k] = q[14 + k];
        for (int k = 0; k < 8; ++k) out[i].p[k] = q[18 + k];
    }
    return out;
}
static thread_local std::vector<int> last_parent;  // the parent map of this thread's last eval

JNIEXPORT jlong JNICALL Java_com_solidsketchapp_app_sky_SsSky_eval(JNIEnv *env, jclass, jlong base, jdoubleArray ops, jboolean live, jdouble tol) {
    const auto o = ops_of(env, ops);
    int *par = nullptr;
    ss_mesh *m = skycore_eval(mesh(base), o.data(), static_cast<int>(o.size()), live ? 1 : 0, tol, &par);
    last_parent.clear();
    if (m && par) last_parent.assign(par, par + ss_mesh_triangle_count(m));
    ss_free(par);
    return reinterpret_cast<jlong>(m);
}

JNIEXPORT jintArray JNICALL Java_com_solidsketchapp_app_sky_SsSky_lastParent(JNIEnv *env, jclass) {
    jintArray a = env->NewIntArray(static_cast<jsize>(last_parent.size()));
    if (a && !last_parent.empty()) env->SetIntArrayRegion(a, 0, static_cast<jsize>(last_parent.size()), last_parent.data());
    return a;
}

JNIEXPORT jdoubleArray JNICALL Java_com_solidsketchapp_app_sky_SsSky_frameDir(JNIEnv *env, jclass, jlong m, jdoubleArray dir) {
    const auto d = doubles(env, dir);
    double f[SKY_FRAME];
    return d.size() == 3 && sscore_sky_frame_dir(mesh(m), d.data(), f) ? array(env, f, SKY_FRAME) : nullptr;
}

JNIEXPORT jdoubleArray JNICALL Java_com_solidsketchapp_app_sky_SsSky_forward(JNIEnv *env, jclass, jlong base, jdoubleArray ops, jdoubleArray pts) {
    const auto o = ops_of(env, ops);
    auto q = doubles(env, pts);
    skycore_forward_points(mesh(base), o.data(), static_cast<int>(o.size()), q.data(), static_cast<int>(q.size() / 3), q.data());
    return array(env, q.data(), static_cast<int>(q.size()));
}

JNIEXPORT jdoubleArray JNICALL Java_com_solidsketchapp_app_sky_SsSky_inverse(JNIEnv *env, jclass, jlong base, jdoubleArray ops, jdoubleArray pts) {
    const auto o = ops_of(env, ops);
    auto q = doubles(env, pts);
    skycore_inverse_points(mesh(base), o.data(), static_cast<int>(o.size()), q.data(), static_cast<int>(q.size() / 3), q.data());
    return array(env, q.data(), static_cast<int>(q.size()));
}


// ---- K7 (agent D): the contact engine on meshes ----
JNIEXPORT jint JNICALL Java_com_solidsketchapp_app_sky_SsSky_collide(JNIEnv *env, jclass, jlong a, jlong b, jdoubleArray off, jdouble tol) {
    const auto o = doubles(env, off);
    return skycore_collide(mesh(a), mesh(b), o.size() == 3 ? o.data() : nullptr, tol);
}

JNIEXPORT jdouble JNICALL Java_com_solidsketchapp_app_sky_SsSky_gap(JNIEnv *env, jclass, jlong a, jlong b, jdoubleArray off, jdoubleArray dir, jdouble max) {
    const auto o = doubles(env, off), d = doubles(env, dir);
    if (d.size() != 3) return -1;
    return skycore_gap(mesh(a), mesh(b), o.size() == 3 ? o.data() : nullptr, d.data(), max);
}

// K8 (agent D): a tool into a Sky target's base space
JNIEXPORT jlong JNICALL Java_com_solidsketchapp_app_sky_SsSky_toBase(JNIEnv *env, jclass, jlong base, jdoubleArray ops, jlong tool) {
    const auto o = ops_of(env, ops);
    return reinterpret_cast<jlong>(skycore_tool_to_base(mesh(base), o.data(), static_cast<int>(o.size()), mesh(tool)));
}
} // extern "C"
