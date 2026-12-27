// JNI glue for com.solidsketchapp.app.SsFaces (debug-only native Editor, milestone 6, step 6.2): a body's faces and
// edges from sscore.h ("faces and edges of a body"). Compiled only into debug builds (SSCORE_EDITOR). Meshes cross JNI
// as jlong handles; a camera as a double[9] (target x, y, z, dist, yaw, pitch, fov_deg, width, height).
#include <jni.h>

#include "sscore.h"

#include <cstring>
#include <string>
#include <vector>
#include <algorithm>

namespace {

const ss_mesh *mesh(jlong m) { return reinterpret_cast<const ss_mesh *>(m); }

ss_camera get_cam(JNIEnv *env, jdoubleArray a) {
    double v[14] = {};
    env->GetDoubleArrayRegion(a, 0, 14, v);
    return ss_camera{{v[0], v[1], v[2]}, v[3], v[4], v[5], v[6], v[7], v[8], {v[9], v[10], v[11], v[12]}, v[13]};
}

jdoubleArray make(JNIEnv *env, const double *v, int n) {
    jdoubleArray out = env->NewDoubleArray(n);
    if (out) env->SetDoubleArrayRegion(out, 0, n, v);
    return out;
}

} // namespace

// The face of every triangle (render order).
extern "C" JNIEXPORT jintArray JNICALL Java_com_solidsketchapp_app_SsFaces_triFaces(JNIEnv *env, jclass, jlong m) {
    std::vector<int> f(ss_mesh_tri_faces(mesh(m), nullptr, 0));
    ss_mesh_tri_faces(mesh(m), f.data(), static_cast<int>(f.size()));
    jintArray out = env->NewIntArray(static_cast<jsize>(f.size()));
    if (out) env->SetIntArrayRegion(out, 0, static_cast<jsize>(f.size()), reinterpret_cast<const jint *>(f.data()));
    return out;
}

// area, centre x, y, z, normal x, y, z, flat (1/0); or null.
extern "C" JNIEXPORT jdoubleArray JNICALL Java_com_solidsketchapp_app_SsFaces_faceInfo(JNIEnv *env, jclass, jlong m,
                                                                                      jint face) {
    double v[8];
    return ss_mesh_face_info(mesh(m), face, v) ? make(env, v, 8) : nullptr;
}

// A round face: radius, centre x, y, z, axis x, y, z, hole (1/0); or null.
extern "C" JNIEXPORT jdoubleArray JNICALL Java_com_solidsketchapp_app_SsFaces_faceCylinder(JNIEnv *env, jclass, jlong m,
                                                                                          jint face) {
    double v[8];
    return ss_mesh_face_cylinder(mesh(m), face, v) ? make(env, v, 8) : nullptr;
}

extern "C" JNIEXPORT jdouble JNICALL Java_com_solidsketchapp_app_SsFaces_area(JNIEnv *, jclass, jlong m) {
    return ss_mesh_area(mesh(m));
}

// The edges to draw: 6 floats per segment.
extern "C" JNIEXPORT jfloatArray JNICALL Java_com_solidsketchapp_app_SsFaces_featureEdges(JNIEnv *env, jclass, jlong m) {
    int n = 0;
    float *e = ss_mesh_feature_edges(mesh(m), &n);
    jfloatArray out = env->NewFloatArray(n);
    if (out && e) env->SetFloatArrayRegion(out, 0, n, e);
    ss_free(e);
    return out;
}

extern "C" JNIEXPORT jint JNICALL Java_com_solidsketchapp_app_SsFaces_chainCount(JNIEnv *, jclass, jlong m) {
    return ss_mesh_chain_count(mesh(m));
}

// Chain i: face a, face b, closed (1/0), length, then x, y, z per point; or null.
extern "C" JNIEXPORT jdoubleArray JNICALL Java_com_solidsketchapp_app_SsFaces_chain(JNIEnv *env, jclass, jlong m, jint i) {
    int info[3];
    double length = 0;
    const int n = ss_mesh_chain(mesh(m), i, info, &length, nullptr, 0);
    if (n <= 0) return nullptr;
    std::vector<double> v(4 + 3 * n);
    ss_mesh_chain(mesh(m), i, info, &length, v.data() + 4, n);
    v[0] = info[0], v[1] = info[1], v[2] = info[2], v[3] = length;
    return make(env, v.data(), static_cast<int>(v.size()));
}

// The nearest triangle hit by a ray (6 doubles: origin, unit direction): triangle, distance; or null.
extern "C" JNIEXPORT jdoubleArray JNICALL Java_com_solidsketchapp_app_SsFaces_pick(JNIEnv *env, jclass, jlong m,
                                                                                  jdoubleArray ray) {
    double r[6], t = 0;
    env->GetDoubleArrayRegion(ray, 0, 6, r);
    const int tri = ss_mesh_pick(mesh(m), r, r + 3, &t);
    if (tri < 0) return nullptr;
    const double v[2] = {static_cast<double>(tri), t};
    return make(env, v, 2);
}

// web edgeAt for one body: chain, screen distance, point x, y, z; or null.
extern "C" JNIEXPORT jdoubleArray JNICALL Java_com_solidsketchapp_app_SsFaces_edgeAt(JNIEnv *env, jclass, jlong m,
    jdoubleArray cam, jdouble x, jdouble y, jdouble tol, jdouble hit) {
    const ss_camera c = get_cam(env, cam);
    double d = 0, q[3] = {};
    const int i = ss_mesh_edge_at(mesh(m), &c, x, y, tol, hit, &d, q);
    if (i < 0) return nullptr;
    const double v[5] = {static_cast<double>(i), d, q[0], q[1], q[2]};
    return make(env, v, 5);
}

extern "C" JNIEXPORT jdouble JNICALL Java_com_solidsketchapp_app_SsFaces_chainScreenDist(JNIEnv *env, jclass, jlong m,
    jdoubleArray cam, jint i, jdouble x, jdouble y) {
    const ss_camera c = get_cam(env, cam);
    return ss_mesh_chain_screen_dist(mesh(m), &c, i, x, y);
}

// ---- moving and turning a body (step 6.3), com.solidsketchapp.app.SsMove ----
// A matrix crosses JNI as a double[16], column-major.

// The body moved and turned by m: a new mesh handle, or 0 if the result would not be a valid body.
extern "C" JNIEXPORT jlong JNICALL Java_com_solidsketchapp_app_SsMove_transform(JNIEnv *env, jclass, jlong m,
                                                                               jdoubleArray mat) {
    double M[16];
    env->GetDoubleArrayRegion(mat, 0, 16, M);
    return reinterpret_cast<jlong>(ss_mesh_transform(mesh(m), M));
}

// Turn by deg degrees about axis through c (web: rotMat).
extern "C" JNIEXPORT jdoubleArray JNICALL Java_com_solidsketchapp_app_SsMove_rotation(JNIEnv *env, jclass,
    jdoubleArray axis, jdouble deg, jdoubleArray c) {
    double a[3], p[3], M[16];
    env->GetDoubleArrayRegion(axis, 0, 3, a);
    env->GetDoubleArrayRegion(c, 0, 3, p);
    ss_mat_rotation(a, deg, p, M);
    return make(env, M, 16);
}

// Points a move snaps to (web scaleSnapPoints): x, y, z each.
extern "C" JNIEXPORT jdoubleArray JNICALL Java_com_solidsketchapp_app_SsMove_snapPoints(JNIEnv *env, jclass, jlong m) {
    std::vector<double> v(3 * static_cast<size_t>(ss_mesh_snap_points(mesh(m), nullptr, 0)));
    ss_mesh_snap_points(mesh(m), v.data(), static_cast<int>(v.size() / 3));
    return make(env, v.data(), static_cast<int>(v.size()));
}

// One face moved by M (step 6.6, web applyMove for a face): [new mesh handle, its moved face, error code]; the handle
// is 0 when it failed (SS_ERR_INVALID: the result would not be a valid body).
extern "C" JNIEXPORT jlongArray JNICALL Java_com_solidsketchapp_app_SsMove_moveFace(JNIEnv *env, jclass, jlong m,
                                                                                 jint face, jdoubleArray mat, jboolean live) {
    double M[16];
    env->GetDoubleArrayRegion(mat, 0, 16, M);
    int nf = -1;
    ss_mesh *r = ss_mesh_move_face_ex(mesh(m), face, M, live ? 1 : 0, &nf);
    const jlong out[3] = {reinterpret_cast<jlong>(r), nf, r ? 0 : ss_last_error_code()};
    jlongArray a = env->NewLongArray(3);
    env->SetLongArrayRegion(a, 0, 3, out);
    return a;
}

// Owner 6.6g: flat face `face` turned by deg degrees about its own normal: a twist (3ds Max Twist): [new mesh handle,
// the turned face in it, error code]; angles above 360 do not wrap.
extern "C" JNIEXPORT jlongArray JNICALL Java_com_solidsketchapp_app_SsMove_twistFace(JNIEnv *env, jclass, jlong m,
                                                                                  jint face, jdouble deg, jboolean live) {
    int nf = -1;
    ss_mesh *r = ss_mesh_twist_face(mesh(m), face, deg, live ? 1 : 0, &nf);
    const jlong out[3] = {reinterpret_cast<jlong>(r), nf, r ? 0 : ss_last_error_code()};
    jlongArray a = env->NewLongArray(3);
    env->SetLongArrayRegion(a, 0, 3, out);
    return a;
}

// Owner 6.6g, the twist label: the twist already on `face` (degrees) and the body's length along its normal; null if
// the face is not flat.
extern "C" JNIEXPORT jdoubleArray JNICALL Java_com_solidsketchapp_app_SsMove_faceTwist(JNIEnv *env, jclass, jlong m, jint face) {
    double out[2];
    if (!ss_mesh_face_twist(mesh(m), face, out)) return nullptr;
    return make(env, out, 2);
}

// ---- the owner's Mirror panel (step 6.5) ----
namespace {
jdoubleArray plane_out(JNIEnv *env, int ok, const double p[3], const double n[3]) {
    if (!ok) return nullptr;
    const double v[6] = {p[0], p[1], p[2], n[0], n[1], n[2]};
    return make(env, v, 6);
}
} // namespace

// Mirror across the plane through p with normal n: a double[16].
extern "C" JNIEXPORT jdoubleArray JNICALL Java_com_solidsketchapp_app_SsMove_mirror(JNIEnv *env, jclass, jdoubleArray p,
                                                                                   jdoubleArray n) {
    double a[3], b[3], M[16];
    env->GetDoubleArrayRegion(p, 0, 3, a);
    env->GetDoubleArrayRegion(n, 0, 3, b);
    ss_mat_mirror(a, b, M);
    return make(env, M, 16);
}

// The plane through the line a-b, perpendicular to the plane with normal ref: point, unit normal; or null.
extern "C" JNIEXPORT jdoubleArray JNICALL Java_com_solidsketchapp_app_SsMove_planeLine(JNIEnv *env, jclass,
    jdoubleArray a, jdoubleArray b, jdoubleArray ref) {
    double pa[3], pb[3], r[3], p[3], n[3];
    env->GetDoubleArrayRegion(a, 0, 3, pa);
    env->GetDoubleArrayRegion(b, 0, 3, pb);
    env->GetDoubleArrayRegion(ref, 0, 3, r);
    return plane_out(env, ss_mirror_plane_line(pa, pb, r, p, n), p, n);
}

// The plane through edge i, perpendicular to its face facing `toward` more: point, unit normal; or null.
extern "C" JNIEXPORT jdoubleArray JNICALL Java_com_solidsketchapp_app_SsMove_planeEdge(JNIEnv *env, jclass, jlong m,
    jint i, jdoubleArray toward) {
    double t[3], p[3], n[3];
    env->GetDoubleArrayRegion(toward, 0, 3, t);
    return plane_out(env, ss_mirror_plane_edge(mesh(m), i, t, p, n), p, n);
}

// A side of the body's box, the index-th most facing `toward`: point, outward unit normal; or null.
extern "C" JNIEXPORT jdoubleArray JNICALL Java_com_solidsketchapp_app_SsMove_planeSide(JNIEnv *env, jclass, jlong m,
    jdoubleArray toward, jint index) {
    double t[3], p[3], n[3];
    env->GetDoubleArrayRegion(toward, 0, 3, t);
    return plane_out(env, ss_mirror_plane_side(mesh(m), t, index, p, n), p, n);
}

// ---- owner 6.6h: Bend ----
// The bend frame (14 numbers, sscore.h ss_mesh_bend_frame), or null.
extern "C" JNIEXPORT jdoubleArray JNICALL Java_com_solidsketchapp_app_SsMove_bendFrame(JNIEnv *env, jclass, jlong m) {
    double out[14];
    if (!ss_mesh_bend_frame(mesh(m), out)) return nullptr;
    return make(env, out, 14);
}

// The bent body: [mesh (0 if refused), error code, the angle made (double bits)].
extern "C" JNIEXPORT jlongArray JNICALL Java_com_solidsketchapp_app_SsMove_bend(JNIEnv *env, jclass, jlong m, jdoubleArray o,
                                                                            jdoubleArray a, jdoubleArray b, jdouble start,
                                                                            jdouble r, jdouble deg, jboolean live) {
    double ov[3], av[3], bv[3];
    env->GetDoubleArrayRegion(o, 0, 3, ov);
    env->GetDoubleArrayRegion(a, 0, 3, av);
    env->GetDoubleArrayRegion(b, 0, 3, bv);
    double applied = 0;
    ss_mesh *res = ss_mesh_bend(mesh(m), ov, av, bv, start, r, deg, live ? 1 : 0, &applied);
    jlong bits;
    static_assert(sizeof(bits) == sizeof(applied), "double bits");
    std::memcpy(&bits, &applied, sizeof bits);
    const jlong out[3] = {reinterpret_cast<jlong>(res), res ? 0 : ss_last_error_code(), bits};
    jlongArray arr = env->NewLongArray(3);
    env->SetLongArrayRegion(arr, 0, 3, out);
    return arr;
}

// ---- step 8.2b: Fillet / Chamfer (sscore ss_mesh_fillet_edges, the web's algorithm on Manifold) ----
static thread_local std::string g_fil_err;
// [mesh (0 if refused), warn (1: adjoining edge not blended)]; the reason of a refusal: filletError() on the same thread.
extern "C" JNIEXPORT jlongArray JNICALL Java_com_solidsketchapp_app_SsMove_filletEdges(JNIEnv *env, jclass, jlong m, jintArray ids,
                                                                                   jboolean chamfer, jdouble r, jdouble r2,
                                                                                   jdouble angle, jdouble rho, jboolean live, jlong cancel) {
    const jsize n = env->GetArrayLength(ids);
    std::vector<int> v(n);
    env->GetIntArrayRegion(ids, 0, n, v.data());
    char err[256] = "";
    int warn = 0;
    ss_mesh *res = ss_mesh_fillet_edges_ex(mesh(m), v.data(), n, chamfer ? 1 : 0, r, r2, angle, rho, live ? 1 : 0,
                                           reinterpret_cast<ss_cancel *>(cancel), &warn, err, sizeof err);
    g_fil_err = res ? "" : (err[0] ? err : "Operation failed because the resulting body wouldn't be valid");
    const jlong out[2] = {reinterpret_cast<jlong>(res), warn};
    jlongArray arr = env->NewLongArray(2);
    env->SetLongArrayRegion(arr, 0, 2, out);
    return arr;
}

extern "C" JNIEXPORT jstring JNICALL Java_com_solidsketchapp_app_SsMove_filletError(JNIEnv *env, jclass) {
    return env->NewStringUTF(g_fil_err.c_str());
}

// ---- owner 2026-11-16: Stretch body with tilt (web draftMatrix) and Extrude face ----
extern "C" JNIEXPORT jdoubleArray JNICALL Java_com_solidsketchapp_app_SsMove_draftMatrix(JNIEnv *env, jclass, jlong m, jint face,
                                                                                     jdouble dist, jdouble deg) {
    double out[16];
    if (!ss_mesh_draft_matrix(mesh(m), face, dist, deg, out, nullptr)) return nullptr;
    return make(env, out, 16);
}

extern "C" JNIEXPORT jlong JNICALL Java_com_solidsketchapp_app_SsMove_extrudeFace(JNIEnv *, jclass, jlong m, jint face, jdouble v) {
    return reinterpret_cast<jlong>(ss_mesh_extrude_face(mesh(m), face, v));
}

// ---- step 8.4: Shell (sscore ss_mesh_shell, the web's shell / shellAny on Manifold) ----
static thread_local std::string g_shell_err;
// The shelled body (0 if refused; shellError() says why on the same thread). n, p: the open face's normal and a point (null: closed hollow).
extern "C" JNIEXPORT jlong JNICALL Java_com_solidsketchapp_app_SsMove_shell(JNIEnv *env, jclass, jlong m, jdouble t, jdoubleArray n, jdoubleArray p, jlong cancel) {
    double nv[3], pv[3];
    const bool open = n && p;
    if (open) { env->GetDoubleArrayRegion(n, 0, 3, nv); env->GetDoubleArrayRegion(p, 0, 3, pv); }
    char err[256] = "";
    ss_mesh *res = ss_mesh_shell_ex(mesh(m), t, open ? nv : nullptr, open ? pv : nullptr, reinterpret_cast<ss_cancel *>(cancel), err, sizeof err);
    g_shell_err = res ? "" : (err[0] ? err : "Operation failed because the resulting body wouldn't be valid");
    return reinterpret_cast<jlong>(res);
}

extern "C" JNIEXPORT jstring JNICALL Java_com_solidsketchapp_app_SsMove_shellError(JNIEnv *env, jclass) {
    return env->NewStringUTF(g_shell_err.c_str());
}

// ---- bolt task: Revolve / helical revolve (sscore ss_revolve, web x24Rev / x24Helix) ----
static thread_local std::string g_rev_err;
// loop [r, z, ...]; frame [origin, U, V, N] (12 numbers). 0 if refused (revolveError() says why on the same thread).
extern "C" JNIEXPORT jlong JNICALL Java_com_solidsketchapp_app_SsMove_revolve(JNIEnv *env, jclass, jdoubleArray loop, jdouble ang, jdouble h, jdoubleArray frame) {
    const jsize n = env->GetArrayLength(loop) / 2;
    std::vector<double> L(2 * static_cast<std::size_t>(n));
    env->GetDoubleArrayRegion(loop, 0, 2 * n, L.data());
    double f[12];
    env->GetDoubleArrayRegion(frame, 0, 12, f);
    char err[256] = "";
    ss_mesh *res = ss_revolve(L.data(), static_cast<int>(n), ang, h, f, f + 3, f + 6, f + 9, err, sizeof err);
    g_rev_err = res ? "" : (err[0] ? err : "Operation produced invalid geometry");
    return reinterpret_cast<jlong>(res);
}

extern "C" JNIEXPORT jstring JNICALL Java_com_solidsketchapp_app_SsMove_revolveError(JNIEnv *env, jclass) {
    return env->NewStringUTF(g_rev_err.c_str());
}

// ---- bolt task: Section View (sscore ss_mesh_trim_plane) ----
extern "C" JNIEXPORT jlong JNICALL Java_com_solidsketchapp_app_SsMove_trimPlane(JNIEnv *env, jclass, jlong m, jdoubleArray n, jdouble d) {
    double nv[3];
    env->GetDoubleArrayRegion(n, 0, 3, nv);
    return reinterpret_cast<jlong>(ss_mesh_trim_plane(mesh(m), nv, d));
}

// ---- owner 2026-11-18: Lattice deform (sscore ss_mesh_lattice / ss_mesh_refine_to) ----
static thread_local std::string g_lat_err;
static thread_local bool g_lat_capped = false;
// m refined to edges of at most maxEdge, within maxTris (latticeCapped() says whether a longer edge had to be used).
extern "C" JNIEXPORT jlong JNICALL Java_com_solidsketchapp_app_SsMove_latticeRefine(JNIEnv *, jclass, jlong m, jdouble maxEdge, jint maxTris) {
    int capped = 0;
    ss_mesh *r = ss_mesh_refine_to(mesh(m), maxEdge, maxTris, &capped);
    g_lat_capped = capped != 0;
    return reinterpret_cast<jlong>(r);
}
extern "C" JNIEXPORT jboolean JNICALL Java_com_solidsketchapp_app_SsMove_latticeCapped(JNIEnv *, jclass) { return g_lat_capped; }
extern "C" JNIEXPORT jlong JNICALL Java_com_solidsketchapp_app_SsMove_lattice(JNIEnv *env, jclass, jlong m, jint kind, jintArray n,
                                                                               jdoubleArray frame, jdoubleArray rest, jdoubleArray moved,
                                                                               jint flags, jdouble tension, jdouble continuity) {
    int nn[3];
    env->GetIntArrayRegion(n, 0, 3, nn);
    double f[12];
    env->GetDoubleArrayRegion(frame, 0, 12, f);
    const jsize c = env->GetArrayLength(rest);
    std::vector<double> r(c), mv(c);
    env->GetDoubleArrayRegion(rest, 0, c, r.data());
    env->GetDoubleArrayRegion(moved, 0, c, mv.data());
    char err[256] = "";
    ss_mesh *res = (c == 3 * nn[0] * nn[1] * nn[2]) ? ss_mesh_lattice_ex(mesh(m), kind, nn, f, r.data(), mv.data(), flags, tension, continuity, err, sizeof err) : nullptr;
    g_lat_err = res ? "" : (err[0] ? err : "Operation failed because the resulting body wouldn't be valid");
    return reinterpret_cast<jlong>(res);
}
extern "C" JNIEXPORT jstring JNICALL Java_com_solidsketchapp_app_SsMove_latticeError(JNIEnv *env, jclass) { return env->NewStringUTF(g_lat_err.c_str()); }

// ---- M9 items 9-10: Sweep and Loft (sscore sweep.cpp) ----
static thread_local std::string g_sw_err;
// profile: x, y, z per point (a closed loop); path: x, y, z per point. 0 if refused (sweepError() on the same thread).
extern "C" JNIEXPORT jlong JNICALL Java_com_solidsketchapp_app_SsMove_sweep(JNIEnv *env, jclass, jdoubleArray prof, jdoubleArray path, jdouble round) {
    const jsize n = env->GetArrayLength(prof), m = env->GetArrayLength(path);
    std::vector<double> P(n), Q(m);
    env->GetDoubleArrayRegion(prof, 0, n, P.data());
    env->GetDoubleArrayRegion(path, 0, m, Q.data());
    char err[256] = "";
    ss_mesh *res = ss_sweep(P.data(), static_cast<int>(n / 3), Q.data(), static_cast<int>(m / 3), round, err, sizeof err);
    g_sw_err = res ? "" : (err[0] ? err : "Operation produced invalid geometry");
    return reinterpret_cast<jlong>(res);
}
// pts: every profile's points one after the other (x, y, z); counts: points per profile, in the loft's order.
extern "C" JNIEXPORT jlong JNICALL Java_com_solidsketchapp_app_SsMove_loftEnds(JNIEnv *env, jclass, jdoubleArray pts, jintArray counts, jboolean smooth, jboolean round) {
    const jsize n = env->GetArrayLength(pts), k = env->GetArrayLength(counts);
    std::vector<double> P(n);
    std::vector<int> C(k);
    env->GetDoubleArrayRegion(pts, 0, n, P.data());
    env->GetIntArrayRegion(counts, 0, k, C.data());
    char err[256] = "";
    ss_mesh *res = ss_loft(P.data(), C.data(), static_cast<int>(k), (smooth ? 1 : 0) | (round ? 2 : 0), err, sizeof err);
    g_sw_err = res ? "" : (err[0] ? err : "Operation produced invalid geometry");
    return reinterpret_cast<jlong>(res);
}
// M10 Loft L3: the same with a guide rail (x, y, z points; empty = no rail).
extern "C" JNIEXPORT jlong JNICALL Java_com_solidsketchapp_app_SsMove_loftRail(JNIEnv *env, jclass, jdoubleArray pts, jintArray counts, jboolean smooth, jdoubleArray rail) {
    const jsize n = env->GetArrayLength(pts), k = env->GetArrayLength(counts), m = env->GetArrayLength(rail);
    std::vector<double> P(n), R(m);
    std::vector<int> C(k);
    env->GetDoubleArrayRegion(pts, 0, n, P.data());
    env->GetIntArrayRegion(counts, 0, k, C.data());
    env->GetDoubleArrayRegion(rail, 0, m, R.data());
    char err[256] = "";
    ss_mesh *res = ss_loft_rail(P.data(), C.data(), static_cast<int>(k), smooth ? 1 : 0, R.data(), static_cast<int>(m / 3), err, sizeof err);
    g_sw_err = res ? "" : (err[0] ? err : "Operation produced invalid geometry");
    return reinterpret_cast<jlong>(res);
}
// M10 Loft L4: the same with tangent ends (t0 / t1: 3 numbers or empty).
extern "C" JNIEXPORT jlong JNICALL Java_com_solidsketchapp_app_SsMove_loftTangent(JNIEnv *env, jclass, jdoubleArray pts, jintArray counts, jboolean smooth, jdoubleArray rail,
                                                                                  jdoubleArray t0, jdouble w0, jdoubleArray t1, jdouble w1) {
    const jsize n = env->GetArrayLength(pts), k = env->GetArrayLength(counts), m = env->GetArrayLength(rail);
    std::vector<double> P(n), R(m), A(3), B(3);
    std::vector<int> C(k);
    env->GetDoubleArrayRegion(pts, 0, n, P.data());
    env->GetIntArrayRegion(counts, 0, k, C.data());
    env->GetDoubleArrayRegion(rail, 0, m, R.data());
    const bool h0 = env->GetArrayLength(t0) == 3, h1 = env->GetArrayLength(t1) == 3;
    if (h0) env->GetDoubleArrayRegion(t0, 0, 3, A.data());
    if (h1) env->GetDoubleArrayRegion(t1, 0, 3, B.data());
    char err[256] = "";
    ss_mesh *res = ss_loft_tangent(P.data(), C.data(), static_cast<int>(k), smooth ? 1 : 0, R.data(), static_cast<int>(m / 3),
                                   h0 ? A.data() : nullptr, w0, h1 ? B.data() : nullptr, w1, err, sizeof err);
    g_sw_err = res ? "" : (err[0] ? err : "Operation produced invalid geometry");
    return reinterpret_cast<jlong>(res);
}
// Scene tools (docs/SCENE-TOOLS.md): Smooth, Field line, Mountain, Groove (0 if refused: sweepError on the same thread).
static jlong scene_result(ss_mesh *res, const char *err) {
    g_sw_err = res ? "" : (err[0] ? err : "Operation produced invalid geometry");
    return reinterpret_cast<jlong>(res);
}
static std::vector<double> doubles(JNIEnv *env, jdoubleArray a) {
    std::vector<double> v(env->GetArrayLength(a));
    env->GetDoubleArrayRegion(a, 0, static_cast<jsize>(v.size()), v.data());
    return v;
}
extern "C" JNIEXPORT jlong JNICALL Java_com_solidsketchapp_app_SsMove_smooth(JNIEnv *, jclass, jlong m, jdouble amount, jint level) {
    char err[256] = "";
    return scene_result(ss_mesh_smooth(mesh(m), amount, level, err, sizeof err), err);
}
extern "C" JNIEXPORT jlong JNICALL Java_com_solidsketchapp_app_SsMove_fieldLine(JNIEnv *env, jclass, jdoubleArray pts, jdouble r, jint companions,
                                                                                jdouble spread, jdoubleArray side, jdoubleArray arrows) {
    const auto P = doubles(env, pts), S = doubles(env, side), A = doubles(env, arrows);
    char err[256] = "";
    return scene_result(ss_field_line(P.data(), static_cast<int>(P.size() / 3), r, companions, spread, S.size() == 3 ? S.data() : nullptr,
                                      A.data(), static_cast<int>(A.size()), err, sizeof err), err);
}
extern "C" JNIEXPORT jlong JNICALL Java_com_solidsketchapp_app_SsMove_terrain(JNIEnv *env, jclass, jdoubleArray frame, jint nu, jint nv, jdouble thick,
                                                                              jdoubleArray pts, jintArray counts, jdoubleArray slope, jdouble rough, jint seed) {
    const auto F = doubles(env, frame), P = doubles(env, pts), W = doubles(env, slope);
    std::vector<jint> C(env->GetArrayLength(counts));
    env->GetIntArrayRegion(counts, 0, static_cast<jsize>(C.size()), C.data());
    char err[256] = "";
    if (F.size() != 9 || W.size() != C.size()) return scene_result(nullptr, "Bad ground");
    return scene_result(ss_terrain(F.data(), F.data() + 3, F.data() + 6, nu, nv, thick, P.data(), reinterpret_cast<const int *>(C.data()), W.data(),
                                   static_cast<int>(C.size()), rough, static_cast<unsigned>(seed), err, sizeof err), err);
}
extern "C" JNIEXPORT jlong JNICALL Java_com_solidsketchapp_app_SsMove_groove(JNIEnv *env, jclass, jlong m, jdoubleArray path, jboolean closed, jdouble width) {
    const auto P = doubles(env, path);
    char err[256] = "";
    return scene_result(ss_mesh_groove(mesh(m), P.data(), static_cast<int>(P.size() / 3), closed ? 1 : 0, width, err, sizeof err), err);
}
extern "C" JNIEXPORT jlong JNICALL Java_com_solidsketchapp_app_SsMove_opening(JNIEnv *env, jclass, jlong m, jdoubleArray path, jdouble depth, jdouble slope) {
    const auto P = doubles(env, path);
    char err[256] = "";
    return scene_result(ss_mesh_opening(mesh(m), P.data(), static_cast<int>(P.size() / 3), depth, slope, err, sizeof err), err);
}
extern "C" JNIEXPORT jlong JNICALL Java_com_solidsketchapp_app_SsMove_surfaceLines(JNIEnv *env, jclass, jlong m, jdoubleArray pts, jintArray counts, jdoubleArray widths) {
    const auto P = doubles(env, pts), W = doubles(env, widths);
    std::vector<jint> C(env->GetArrayLength(counts));
    env->GetIntArrayRegion(counts, 0, static_cast<jsize>(C.size()), C.data());
    char err[256] = "";
    size_t n = 0;
    for (jint c : C) n += static_cast<size_t>(c < 0 ? -c : c);
    if (n * 3 != P.size() || W.size() != C.size() || C.empty()) return scene_result(nullptr, "No lines");
    return scene_result(ss_surface_lines(mesh(m), P.data(), reinterpret_cast<const int *>(C.data()), W.data(), static_cast<int>(C.size()), err, sizeof err), err);
}
extern "C" JNIEXPORT jlong JNICALL Java_com_solidsketchapp_app_SsMove_clean(JNIEnv *, jclass, jlong m, jdouble angle) {
    char err[256] = "";
    return scene_result(ss_mesh_clean(mesh(m), angle, err, sizeof err), err);
}
extern "C" JNIEXPORT jlong JNICALL Java_com_solidsketchapp_app_SsMove_ringGroove(JNIEnv *env, jclass, jlong m, jdoubleArray n, jdouble d, jdouble width) {
    const auto N = doubles(env, n);
    char err[256] = "";
    if (N.size() != 3) return scene_result(nullptr, "Bad plane");
    return scene_result(ss_mesh_ring_groove(mesh(m), N.data(), d, width, err, sizeof err), err);
}
extern "C" JNIEXPORT jstring JNICALL Java_com_solidsketchapp_app_SsMove_sweepError(JNIEnv *env, jclass) {
    return env->NewStringUTF(g_sw_err.c_str());
}

// M9 items 14-16: the body's box [min x, y, z, max x, y, z] (web boundingBox), or null.
extern "C" JNIEXPORT jdoubleArray JNICALL Java_com_solidsketchapp_app_SsMove_bounds(JNIEnv *env, jclass, jlong m) {
    double *vp = nullptr; int *tv = nullptr, nv = 0, nt = 0;
    if (!ss_mesh_encode(mesh(m), &vp, &nv, &tv, &nt) || nv == 0) { ss_free(vp); ss_free(tv); return nullptr; }
    double b[6] = {1e300, 1e300, 1e300, -1e300, -1e300, -1e300};
    for (int i = 0; i < nv; ++i) for (int k = 0; k < 3; ++k) { b[k] = std::min(b[k], vp[3 * i + k]); b[3 + k] = std::max(b[3 + k], vp[3 * i + k]); }
    ss_free(vp); ss_free(tv);
    return make(env, b, 6);
}
