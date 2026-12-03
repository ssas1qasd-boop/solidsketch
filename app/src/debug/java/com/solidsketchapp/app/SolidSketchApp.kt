package com.solidsketchapp.app

import android.app.Application

/** Debug builds only (declared in the debug manifest; the release has no Application class): where the Hexagon DSP side
 *  finds its library. llama.cpp's Hexagon backend (GenieX's libggml-hexagon.so) loads libggml-htp-v79.so on the NPU through
 *  FastRPC, which looks in ADSP_LIBRARY_PATH: the app's own nativeLibraryDir first (debug packaging extracts the .so files
 *  there), then the phone's DSP folders. Set in every process before anything loads it. */
class SolidSketchApp : Application() {
    override fun onCreate() {
        super.onCreate()
        val lib = applicationInfo.nativeLibraryDir
        try {
            android.system.Os.setenv("ADSP_LIBRARY_PATH", "$lib;/vendor/dsp/cdsp;/vendor/lib/rfsa/adsp;/system/lib/rfsa/adsp;/dsp", true)
        } catch (e: Exception) {
            android.util.Log.w("SsAi", "could not set ADSP_LIBRARY_PATH: $e")
        }
    }
}
