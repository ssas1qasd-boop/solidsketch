package com.solidsketchapp.app.sky

/** Sky mode (M10, docs/sky/MAPPING.md): the Sky engines in sscore (sscore/include/sscore_sky.h), debug builds. */
object SsSky {
    init {
        System.loadLibrary("sscore_jni")
    }

    /** "skycore <version> (<milestone>)". */
    @JvmStatic external fun version(): String
}
