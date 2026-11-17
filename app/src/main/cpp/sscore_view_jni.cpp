// JNI glue for com.solidsketchapp.app.SsView (debug-only native Editor, milestone 5): sketch planes and the 3D view
// camera from sscore.h. Compiled only into debug builds (SSCORE_EDITOR). A camera crosses JNI as a double[14]:
// target x, y, z, dist, yaw, pitch, fov_deg, width, height, q w, x, y, z, ortho.
#include <jni.h>

#include "sscore.h"

namespace {

constexpr int kCam = 14;  // + the turn q (w, x, y, z) and ortho (0 / 1), owner 2026-11-17

ss_camera get_cam(JNIEnv *env, jdoubleArray a) {
    double v[kCam] = {};
    env->GetDoubleArrayRegion(a, 0, kCam, v);
    return ss_camera{{v[0], v[1], v[2]}, v[3], v[4], v[5], v[6], v[7], v[8], {v[9], v[10], v[11], v[12]}, v[13]};
}

void put_cam(JNIEnv *env, jdoubleArray a, const ss_camera &c) {
    const double v[kCam] = {c.target[0], c.target[1], c.target[2], c.dist, c.yaw, c.pitch, c.fov_deg, c.width, c.height,
                            c.q[0], c.q[1], c.q[2], c.q[3], c.ortho};
    env->SetDoubleArrayRegion(a, 0, kCam, v);
}

jdoubleArray make(JNIEnv *env, const double *v, int n) {
    jdoubleArray out = env->NewDoubleArray(n);
    if (out) env->SetDoubleArrayRegion(out, 0, n, v);
    return out;
}

// an optional double[3] (null: none)
struct Opt {
    double v[3] = {};
    const double *p = nullptr;
    Opt(JNIEnv *env, jdoubleArray a) {
        if (!a) return;
        env->GetDoubleArrayRegion(a, 0, 3, v);
        p = v;
    }
};

bool plane(int which, ss_plane *p) { return ss_plane_principal(which, p) == 1; }

// a plane as 12 doubles: origin, u, v, n (step 5.7: faces and offset planes, not only the principal planes)
bool plane(JNIEnv *env, jdoubleArray a, ss_plane *p) {
    if (!a || env->GetArrayLength(a) < 12) return false;
    double v[12];
    env->GetDoubleArrayRegion(a, 0, 12, v);
    for (int k = 0; k < 3; ++k) p->origin[k] = v[k], p->u[k] = v[3 + k], p->v[k] = v[6 + k], p->n[k] = v[9 + k];
    return true;
}

} // namespace

extern "C" JNIEXPORT jdoubleArray JNICALL
Java_com_solidsketchapp_app_SsView_cameraDefault(JNIEnv *env, jclass, jdouble width, jdouble height) {
    ss_camera c;
    ss_camera_default(&c, width, height);
    jdoubleArray out = env->NewDoubleArray(kCam);
    if (out) put_cam(env, out, c);
    return out;
}

extern "C" JNIEXPORT void JNICALL
Java_com_solidsketchapp_app_SsView_matrices(JNIEnv *env, jclass, jdoubleArray cam, jfloatArray view, jfloatArray proj) {
    const ss_camera c = get_cam(env, cam);
    float v[16], p[16];
    ss_camera_matrices(&c, v, p);
    env->SetFloatArrayRegion(view, 0, 16, v);
    env->SetFloatArrayRegion(proj, 0, 16, p);
}

extern "C" JNIEXPORT jdoubleArray JNICALL
Java_com_solidsketchapp_app_SsView_position(JNIEnv *env, jclass, jdoubleArray cam) {
    const ss_camera c = get_cam(env, cam);
    double p[3];
    ss_camera_position(&c, p);
    return make(env, p, 3);
}

extern "C" JNIEXPORT jdoubleArray JNICALL
Java_com_solidsketchapp_app_SsView_ray(JNIEnv *env, jclass, jdoubleArray cam, jdouble x, jdouble y) {
    const ss_camera c = get_cam(env, cam);
    double r[6];
    ss_camera_ray(&c, x, y, r, r + 3);
    return make(env, r, 6);
}

extern "C" JNIEXPORT jdoubleArray JNICALL
Java_com_solidsketchapp_app_SsView_project(JNIEnv *env, jclass, jdoubleArray cam, jdoubleArray world) {
    const ss_camera c = get_cam(env, cam);
    const Opt w(env, world);
    double xy[2];
    return w.p && ss_camera_project(&c, w.p, xy) ? make(env, xy, 2) : nullptr;
}

extern "C" JNIEXPORT jdouble JNICALL
Java_com_solidsketchapp_app_SsView_worldPerPx(JNIEnv *env, jclass, jdoubleArray cam, jdoubleArray at) {
    const ss_camera c = get_cam(env, cam);
    const Opt a(env, at);
    return ss_camera_world_per_px(&c, a.p);
}

extern "C" JNIEXPORT void JNICALL
Java_com_solidsketchapp_app_SsView_orbit(JNIEnv *env, jclass, jdoubleArray cam, jdouble dx, jdouble dy,
                                         jdoubleArray pivot) {
    ss_camera c = get_cam(env, cam);
    const Opt p(env, pivot);
    ss_camera_orbit(&c, dx, dy, p.p);
    put_cam(env, cam, c);
}

extern "C" JNIEXPORT jdoubleArray JNICALL
Java_com_solidsketchapp_app_SsView_pointUnder(JNIEnv *env, jclass, jdoubleArray cam, jdouble x, jdouble y) {
    const ss_camera c = get_cam(env, cam);
    double q[3];
    return ss_camera_point_under(&c, x, y, q) ? make(env, q, 3) : nullptr;
}

extern "C" JNIEXPORT jdoubleArray JNICALL
Java_com_solidsketchapp_app_SsView_zoomAt(JNIEnv *env, jclass, jdoubleArray cam, jdouble x, jdouble y, jdouble k,
                                          jdoubleArray about) {
    ss_camera c = get_cam(env, cam);
    const Opt a(env, about);
    double q[3];
    const int ok = ss_camera_zoom_at(&c, x, y, k, a.p, q);
    put_cam(env, cam, c);
    return ok ? make(env, q, 3) : nullptr;
}

extern "C" JNIEXPORT void JNICALL
Java_com_solidsketchapp_app_SsView_pan(JNIEnv *env, jclass, jdoubleArray cam, jdouble dx, jdouble dy, jdoubleArray at) {
    ss_camera c = get_cam(env, cam);
    const Opt a(env, at);
    ss_camera_pan(&c, dx, dy, a.p);
    put_cam(env, cam, c);
}

extern "C" JNIEXPORT jdoubleArray JNICALL
Java_com_solidsketchapp_app_SsView_lookAtPlane(JNIEnv *env, jclass, jdoubleArray cam, jdoubleArray basis, jdoubleArray extent) {
    const ss_camera c = get_cam(env, cam);
    ss_plane p;
    if (!plane(env, basis, &p)) return nullptr;
    double e[4];
    const double *ep = nullptr;
    if (extent) {
        env->GetDoubleArrayRegion(extent, 0, 4, e);
        ep = e;
    }
    ss_camera out;
    ss_camera_look_at_plane(&c, &p, ep, &out);
    jdoubleArray a = env->NewDoubleArray(kCam);
    if (a) put_cam(env, a, out);
    return a;
}

extern "C" JNIEXPORT jdouble JNICALL
Java_com_solidsketchapp_app_SsView_gridStep(JNIEnv *env, jclass, jdoubleArray cam) {
    const ss_camera c = get_cam(env, cam);
    return ss_grid_step(&c);
}

extern "C" JNIEXPORT jdoubleArray JNICALL
Java_com_solidsketchapp_app_SsView_planeBasis(JNIEnv *env, jclass, jint which) {
    ss_plane p;
    if (!plane(which, &p)) return nullptr;
    const double v[12] = {p.origin[0], p.origin[1], p.origin[2], p.u[0], p.u[1], p.u[2],
                          p.v[0],      p.v[1],      p.v[2],      p.n[0], p.n[1], p.n[2]};
    return make(env, v, 12);
}

extern "C" JNIEXPORT jdoubleArray JNICALL
Java_com_solidsketchapp_app_SsView_planeRayHit(JNIEnv *env, jclass, jdoubleArray basis, jdoubleArray ray) {
    ss_plane p;
    if (!plane(env, basis, &p)) return nullptr;
    double r[6];
    env->GetDoubleArrayRegion(ray, 0, 6, r);
    double hit[3];
    return ss_plane_ray_hit(&p, r, r + 3, hit, hit + 2) ? make(env, hit, 3) : nullptr;
}

// owner 2026-11-17 "Change view": a standard view of the scene centre (SS_VIEW_*), or null for an unknown view.
extern "C" JNIEXPORT jdoubleArray JNICALL
Java_com_solidsketchapp_app_SsView_standardView(JNIEnv *env, jclass, jdoubleArray cam, jint which, jdoubleArray center) {
    const ss_camera c = get_cam(env, cam);
    double ctr[3];
    env->GetDoubleArrayRegion(center, 0, 3, ctr);
    ss_camera out;
    if (!ss_camera_standard_view(&c, which, ctr, &out)) return nullptr;
    jdoubleArray a = env->NewDoubleArray(kCam);
    if (a) put_cam(env, a, out);
    return a;
}
