// JNI glue for the native Editor's files (milestone 7, debug builds only): a body as the .ss file's vp / tv and back
// (ss_mesh_encode, ss_mesh_decode). Kotlin side: SsFile.kt.
#include <jni.h>

#include "sscore.h"

#include <cstdint>
#include <vector>

namespace {
ss_mesh *mesh(jlong h) { return reinterpret_cast<ss_mesh *>(static_cast<intptr_t>(h)); }
}

// The body's welded points (x, y, z each, full doubles), or null on failure.
extern "C" JNIEXPORT jdoubleArray JNICALL Java_com_solidsketchapp_app_SsFile_points(JNIEnv *env, jclass, jlong m) {
    double *vp = nullptr;
    int *tv = nullptr, nv = 0, nt = 0;
    if (!ss_mesh_encode(mesh(m), &vp, &nv, &tv, &nt)) return nullptr;
    jdoubleArray a = env->NewDoubleArray(3 * nv);
    if (a) env->SetDoubleArrayRegion(a, 0, 3 * nv, vp);
    ss_free(vp);
    ss_free(tv);
    return a;
}

// Its triangles (three point numbers each, outward), or null on failure.
extern "C" JNIEXPORT jintArray JNICALL Java_com_solidsketchapp_app_SsFile_triangles(JNIEnv *env, jclass, jlong m) {
    double *vp = nullptr;
    int *tv = nullptr, nv = 0, nt = 0;
    if (!ss_mesh_encode(mesh(m), &vp, &nv, &tv, &nt)) return nullptr;
    jintArray a = env->NewIntArray(3 * nt);
    if (a) env->SetIntArrayRegion(a, 0, 3 * nt, reinterpret_cast<const jint *>(tv));
    ss_free(vp);
    ss_free(tv);
    return a;
}

// A body from a file's points and triangles (web C.deserialize + clean), or 0 if it is not a closed solid.
extern "C" JNIEXPORT jlong JNICALL Java_com_solidsketchapp_app_SsFile_body(JNIEnv *env, jclass, jdoubleArray vp,
                                                                           jintArray tv) {
    if (!vp || !tv) return 0;
    const jsize nv = env->GetArrayLength(vp), nt = env->GetArrayLength(tv);
    if (nv % 3 || nt % 3) return 0;
    std::vector<double> p(nv);
    std::vector<int> t(nt);
    env->GetDoubleArrayRegion(vp, 0, nv, p.data());
    env->GetIntArrayRegion(tv, 0, nt, reinterpret_cast<jint *>(t.data()));
    return reinterpret_cast<jlong>(ss_mesh_decode(p.data(), nv / 3, t.data(), nt / 3));
}

// ---- step 7.4: Export STL + OBJ (web stlBinary, objText) ----
namespace {
std::vector<const ss_mesh *> meshes_of(JNIEnv *env, jlongArray a) {
    const jsize n = a ? env->GetArrayLength(a) : 0;
    std::vector<jlong> h(n);
    if (n) env->GetLongArrayRegion(a, 0, n, h.data());
    std::vector<const ss_mesh *> out;
    for (jlong x : h) out.push_back(mesh(x));
    return out;
}
} // namespace

// Binary STL of every body given (header "SolidSketch Android binary STL"), or null.
extern "C" JNIEXPORT jbyteArray JNICALL Java_com_solidsketchapp_app_SsFile_stl(JNIEnv *env, jclass, jlongArray meshes) {
    const std::vector<const ss_mesh *> m = meshes_of(env, meshes);
    int size = 0;
    unsigned char *p = ss_stl_binary(m.data(), static_cast<int>(m.size()), nullptr, &size);
    if (!p) return nullptr;
    jbyteArray a = env->NewByteArray(size);
    if (a) env->SetByteArrayRegion(a, 0, size, reinterpret_cast<const jbyte *>(p));
    ss_free(p);
    return a;
}

// OBJ text of every body given ("# SolidSketch Android", o body_1 …), as UTF-8 bytes, or null.
extern "C" JNIEXPORT jbyteArray JNICALL Java_com_solidsketchapp_app_SsFile_obj(JNIEnv *env, jclass, jlongArray meshes) {
    const std::vector<const ss_mesh *> m = meshes_of(env, meshes);
    int size = 0;
    char *p = ss_obj_text(m.data(), static_cast<int>(m.size()), nullptr, &size);
    if (!p) return nullptr;
    jbyteArray a = env->NewByteArray(size);
    if (a) env->SetByteArrayRegion(a, 0, size, reinterpret_cast<const jbyte *>(p));
    ss_free(p);
    return a;
}
