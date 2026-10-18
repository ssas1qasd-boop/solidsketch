// JNI glue for com.solidsketchapp.app.SsBench (debug builds only, compiled with SSCORE_BENCH): the engine benchmark.
#include <jni.h>
#include <android/log.h>

#include "sscore.h"

extern "C" JNIEXPORT jint JNICALL
Java_com_solidsketchapp_app_SsBench_count(JNIEnv *, jclass) {
    return sscore_bench_count();
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_solidsketchapp_app_SsBench_name(JNIEnv *env, jclass, jint index) {
    return env->NewStringUTF(sscore_bench_name(index));
}

// Runs one case on one engine; returns its SS_BENCH_FIELDS numbers (see sscore.h) and writes the error into err[0].
extern "C" JNIEXPORT jdoubleArray JNICALL
Java_com_solidsketchapp_app_SsBench_run(JNIEnv *env, jclass, jint index, jint engine, jobjectArray err) {
    double f[SS_BENCH_FIELDS];
    char text[512];
    __android_log_print(ANDROID_LOG_INFO, "sscore", "bench %d engine %d start: %s", index, engine, sscore_bench_name(index));
    sscore_bench_run(index, engine, f, text, sizeof text);
    __android_log_print(ANDROID_LOG_INFO, "sscore", "bench %d engine %d: pass=%.0f total=%.0f ms %s", index, engine, f[0],
                        f[5], text);
    if (err && env->GetArrayLength(err) > 0) env->SetObjectArrayElement(err, 0, env->NewStringUTF(text));
    jdoubleArray out = env->NewDoubleArray(SS_BENCH_FIELDS);
    if (out) env->SetDoubleArrayRegion(out, 0, SS_BENCH_FIELDS, f);
    return out;
}
