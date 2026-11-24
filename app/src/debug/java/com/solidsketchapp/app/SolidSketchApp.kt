package com.solidsketchapp.app

import android.app.Application

/** AI-0 (owner 2026-11-24), debug builds only (declared in the debug manifest; the release has no Application class):
 *  the Qualcomm QNN runtime's search paths, set in every process (the :ai process loads the NPU) before anything loads it.
 *  The app's own nativeLibraryDir first, so the bundled QNN 2.44.0 libraries win over the phone's /vendor copies
 *  (LiteRT-LM issue #2226: /vendor's libQnnSystem 1.7.0 is too old for this model). */
class SolidSketchApp : Application() {
    override fun onCreate() {
        super.onCreate()
        val lib = applicationInfo.nativeLibraryDir
        try {
            android.system.Os.setenv("ADSP_LIBRARY_PATH", "$lib;/vendor/lib64/rfs/dsp/snap", true)
            android.system.Os.setenv("LD_LIBRARY_PATH", "$lib:/vendor/lib64/rfs/dsp/snap", true)
        } catch (e: Exception) {
            android.util.Log.w("SsAi", "could not set the QNN paths: $e")
        }
    }
}
