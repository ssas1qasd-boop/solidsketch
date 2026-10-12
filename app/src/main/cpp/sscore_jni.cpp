// JNI glue for com.solidsketchapp.app.SsCore. Keep logic out of here: it belongs in sscore.
#include <jni.h>
#include <android/log.h>

#include "sscore.h"

extern "C" JNIEXPORT jstring JNICALL
Java_com_solidsketchapp_app_SsCore_buildInfo(JNIEnv *env, jclass) {
    char buf[256];
    sscore_build_info(buf, sizeof buf);
    return env->NewStringUTF(buf);
}

extern "C" JNIEXPORT jint JNICALL
Java_com_solidsketchapp_app_SsCore_selfTest(JNIEnv *, jclass) {
    int rc = sscore_selftest();
    __android_log_print(rc == 0 ? ANDROID_LOG_INFO : ANDROID_LOG_ERROR, "sscore", "selftest rc=%d", rc);
    return rc;
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_solidsketchapp_app_SsCore_booleanSelfTest(JNIEnv *env, jclass) {
    char buf[256];
    int rc = sscore_boolean_selftest(buf, sizeof buf);
    __android_log_print(rc == 0 ? ANDROID_LOG_INFO : ANDROID_LOG_ERROR, "sscore", "%s", buf);
    return env->NewStringUTF(buf);
}
