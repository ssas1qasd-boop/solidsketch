package com.solidsketchapp.app.ai

import android.content.Context
import java.io.File

/** AI-0b (owner 2026-11-25): two Qualcomm library sets for the NPU, picked in the AI panel without reinstalling
 *  (the :ai process restarts; the backend is chosen once per process, no CPU/GPU fallback).
 *  maven = the app's nativeLibraryDir: Dispatch + CompilerPlugin from Maven litert-npu-runtime-qualcomm 2.4.0, QNN 2.44.0 libs.
 *  pr407 = the six files of litert-samples PR #407 (its own Dispatch build + the same QNN 2.44.0), copied from the APK's
 *  assets to files/npu/pr407. */
object AiNpuSets {
    const val MAVEN = "maven"
    const val PR407 = "pr407"
    private const val PREFS = "ai_npu"
    private const val KEY = "libset"

    fun current(ctx: Context): String =
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, MAVEN) ?: MAVEN

    fun choose(ctx: Context, set: String) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY, set).commit()
    }

    fun label(set: String) = if (set == PR407) "PR #407 (6 files)" else "Maven 2.4.0 + QNN 2.44"

    /** The folder given to Backend.NPU for [set] (the first one on the library paths). */
    fun dir(ctx: Context, set: String): String =
        if (set == PR407) File(ctx.filesDir, "npu/pr407").path else ctx.applicationInfo.nativeLibraryDir

    /** Copies the PR #407 set out of the assets (again if a size differs). Returns the folder. */
    fun prepare(ctx: Context, set: String): String {
        val d = dir(ctx, set)
        if (set != PR407) return d
        val out = File(d).apply { mkdirs() }
        for (name in ctx.assets.list("npu/pr407") ?: emptyArray()) {
            val f = File(out, name)
            val tmp = File(out, "$name.part")
            ctx.assets.open("npu/pr407/$name").use { i -> tmp.outputStream().use { o -> i.copyTo(o) } }
            if (!f.exists() || f.length() != tmp.length()) tmp.renameTo(f) else tmp.delete()
            f.setReadable(true, false)
        }
        return d
    }

    /** The ADSP_LIBRARY_PATH / LD_LIBRARY_PATH for [set] (the set's folder first, then the app's, then the phone's DSP folder). */
    fun paths(ctx: Context, set: String): Pair<String, String> {
        val lib = ctx.applicationInfo.nativeLibraryDir
        val dirs = listOf(dir(ctx, set), lib, "/vendor/lib64/rfs/dsp/snap").distinct()
        return dirs.joinToString(";") to dirs.joinToString(":")
    }

    private val QNN_BUILD = Regex("v?2\\.\\d{2}\\.\\d+\\.\\d{6,}")

    /** Names, sizes and the QNN build id found inside each .so of the folders, plus the two path variables. */
    fun describe(ctx: Context, set: String): String {
        val sb = StringBuilder()
        sb.append("library set: ").append(label(set)).append('\n')
        sb.append("ADSP_LIBRARY_PATH=").append(android.system.Os.getenv("ADSP_LIBRARY_PATH")).append('\n')
        sb.append("LD_LIBRARY_PATH=").append(android.system.Os.getenv("LD_LIBRARY_PATH")).append('\n')
        for (d in listOf(ctx.applicationInfo.nativeLibraryDir, dir(ctx, set)).distinct()) {
            sb.append("[").append(d).append("]\n")
            val files = File(d).listFiles { f -> f.name.endsWith(".so") }?.sortedBy { it.name } ?: emptyList()
            if (files.isEmpty()) sb.append("  (no .so files)\n")
            for (f in files) {
                sb.append("  ").append(f.name).append("  ").append(f.length())
                if (f.name.contains("Qnn") || f.name.contains("Dispatch")) qnnBuild(f)?.let { sb.append("  ").append(it) }
                sb.append('\n')
            }
        }
        return sb.toString()
    }

    /** The first QNN build id string ("v2.44.0.260225143659") in a library file. */
    private fun qnnBuild(f: File): String? = try {
        val text = String(f.readBytes(), Charsets.ISO_8859_1)
        QNN_BUILD.find(text)?.value
    } catch (e: Throwable) { null }
}
