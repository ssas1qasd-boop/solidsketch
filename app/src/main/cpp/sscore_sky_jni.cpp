// JNI glue for Sky mode (M10, debug builds: SsSky.kt).
#include <jni.h>

#include "sscore_sky.h"

extern "C" JNIEXPORT jstring JNICALL Java_com_solidsketchapp_app_sky_SsSky_version(JNIEnv *env, jclass) {
    return env->NewStringUTF(sscore_sky_version());
}
