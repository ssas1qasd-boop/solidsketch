// Clay and the lattice on a part (docs/CLAY.md; sscore ss_clay.h). 0 or null when refused: SsClay.error() on the same thread.
#include <jni.h>
#include <string>
#include <vector>

#include "ss_clay.h"

namespace {
thread_local std::string g_err;
thread_local bool g_capped = false;
const ss_mesh *mesh(jlong m) { return reinterpret_cast<const ss_mesh *>(m); }
std::vector<double> doubles(JNIEnv *env, jdoubleArray a) {
    std::vector<double> v(a ? env->GetArrayLength(a) : 0);
    if (!v.empty()) env->GetDoubleArrayRegion(a, 0, static_cast<jsize>(v.size()), v.data());
    return v;
}
std::vector<int> ints(JNIEnv *env, jintArray a) {
    std::vector<int> v(a ? env->GetArrayLength(a) : 0);
    if (!v.empty()) env->GetIntArrayRegion(a, 0, static_cast<jsize>(v.size()), v.data());
    return v;
}
void note(bool ok, const char *err) { g_err = ok ? "" : (err[0] ? err : "Operation failed because the resulting body wouldn't be valid"); }
jdoubleArray cage(JNIEnv *env, double *d, int n, const char *err) {
    note(d != nullptr, err);
    if (!d) return nullptr;
    jdoubleArray a = env->NewDoubleArray(n);
    if (a) env->SetDoubleArrayRegion(a, 0, n, d);
    ss_free(d);
    return a;
}
jlong body(ss_mesh *m, const char *err) { note(m != nullptr, err); return reinterpret_cast<jlong>(m); }
} // namespace

#define CLAY(ret, name) extern "C" JNIEXPORT ret JNICALL Java_com_solidsketchapp_app_SsClay_##name

CLAY(jstring, error)(JNIEnv *env, jclass) { return env->NewStringUTF(g_err.c_str()); }
CLAY(jboolean, capped)(JNIEnv *, jclass) { return g_capped; }
CLAY(jdoubleArray, make)(JNIEnv *env, jclass, jint kind, jdoubleArray a) {
    const auto A = doubles(env, a);
    char err[256] = ""; int n = 0;
    return cage(env, ss_clay_make(kind, A.data(), static_cast<int>(A.size()), &n, err, sizeof err), n, err);
}
CLAY(jdoubleArray, fromMesh)(JNIEnv *env, jclass, jlong m) {
    char err[256] = ""; int n = 0;
    return cage(env, ss_clay_from_mesh(mesh(m), &n, err, sizeof err), n, err);
}
CLAY(jdoubleArray, edit)(JNIEnv *env, jclass, jdoubleArray c, jint op, jintArray ids, jdouble v) {
    const auto C = doubles(env, c); const auto I = ints(env, ids);
    char err[256] = ""; int n = 0;
    return cage(env, ss_clay_edit(C.data(), static_cast<int>(C.size()), op, I.data(), static_cast<int>(I.size()), v, &n, err, sizeof err), n, err);
}
CLAY(jdoubleArray, onSurface)(JNIEnv *env, jclass, jdoubleArray c, jint level) {
    const auto C = doubles(env, c);
    char err[256] = ""; int n = 0;
    return cage(env, ss_clay_on_surface(C.data(), static_cast<int>(C.size()), level, &n, err, sizeof err), n, err);
}
CLAY(jdoubleArray, fit)(JNIEnv *env, jclass, jdoubleArray c, jint level, jintArray ids, jdoubleArray to) {
    const auto C = doubles(env, c), T = doubles(env, to); const auto I = ints(env, ids);
    char err[256] = ""; int n = 0;
    return cage(env, T.size() == 3 * I.size() ? ss_clay_fit(C.data(), static_cast<int>(C.size()), level, I.data(), T.data(), static_cast<int>(I.size()), &n, err, sizeof err) : nullptr, n, err);
}
CLAY(jlong, mesh)(JNIEnv *env, jclass, jdoubleArray c, jint level) {
    const auto C = doubles(env, c);
    char err[256] = "";
    return body(ss_clay_mesh(C.data(), static_cast<int>(C.size()), level, err, sizeof err), err);
}
CLAY(jlong, refinePart)(JNIEnv *env, jclass, jlong m, jdoubleArray box, jdouble maxEdge, jint maxTris) {
    const auto B = doubles(env, box);
    int capped = 0;
    ss_mesh *r = B.size() == 6 ? ss_mesh_refine_part(mesh(m), B.data(), maxEdge, maxTris, &capped) : nullptr;
    g_capped = capped != 0;
    return body(r, "");
}
CLAY(jlong, latticePart)(JNIEnv *env, jclass, jlong m, jintArray n, jdoubleArray frame, jdoubleArray rest, jdoubleArray moved, jdoubleArray box,
                         jdouble soft, jint open, jdouble tension, jdouble continuity) {
    const auto N = ints(env, n);
    const auto F = doubles(env, frame), R = doubles(env, rest), M = doubles(env, moved), B = doubles(env, box);
    char err[256] = "";
    if (N.size() != 3 || F.size() != 12 || B.size() != 6 || R.size() != M.size() || R.size() != static_cast<std::size_t>(3) * N[0] * N[1] * N[2]) return body(nullptr, "Bad lattice");
    return body(ss_mesh_lattice_part(mesh(m), N.data(), F.data(), R.data(), M.data(), B.data(), soft, open, tension, continuity, err, sizeof err), err);
}
CLAY(jdoubleArray, latticePoints)(JNIEnv *env, jclass, jdoubleArray pts, jintArray n, jdoubleArray frame, jdoubleArray rest, jdoubleArray moved,
                                  jdoubleArray box, jdouble soft, jint open, jdouble tension, jdouble continuity) {
    auto P = doubles(env, pts);
    const auto N = ints(env, n);
    const auto F = doubles(env, frame), R = doubles(env, rest), M = doubles(env, moved), B = doubles(env, box);
    const bool ok = N.size() == 3 && F.size() == 12 && B.size() == 6 && P.size() % 3 == 0 && R.size() == M.size() &&
                    R.size() == static_cast<std::size_t>(3) * N[0] * N[1] * N[2] &&
                    ss_points_lattice_part(P.data(), static_cast<int>(P.size() / 3), N.data(), F.data(), R.data(), M.data(), B.data(), soft, open, tension, continuity);
    note(ok, "Bad lattice");
    if (!ok) return nullptr;
    jdoubleArray a = env->NewDoubleArray(static_cast<jsize>(P.size()));
    if (a) env->SetDoubleArrayRegion(a, 0, static_cast<jsize>(P.size()), P.data());
    return a;
}
