package com.solidsketchapp.app

import android.app.Application

/** AI-0 (owner 2026-11-24), debug builds only (declared in the debug manifest; the release has no Application class):
 *  the Qualcomm QNN runtime's search paths, set in every process (the :ai process loads the NPU) before anything loads it.
 *  The app's own nativeLibraryDir first, so the bundled QNN 2.44.0 libraries win over the phone's /vendor copies
 *  (LiteRT-LM issue #2226: /vendor's libQnnSystem 1.7.0 is too old for this model). */
class SolidSketchApp : Application() {
    override fun onCreate() {
        super.onCreate()
        // AI-0b: the library set picked in the AI panel goes first (the :ai process restarts when it changes)
        val (adsp, ld) = com.solidsketchapp.app.ai.AiNpuSets.paths(this, com.solidsketchapp.app.ai.AiNpuSets.current(this))
        try {
            android.system.Os.setenv("ADSP_LIBRARY_PATH", adsp, true)
            android.system.Os.setenv("LD_LIBRARY_PATH", ld, true)
        } catch (e: Exception) {
            android.util.Log.w("SsAi", "could not set the QNN paths: $e")
        }
    }
}
