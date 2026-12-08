package com.solidsketchapp.app.ai

import android.content.Context
import java.io.File
import java.security.MessageDigest

/** AI-0d (owner 2026-11-26): the model inside the debug APK. scripts/pack_model.ps1 (or .sh) splits the .litertlm file into
 *  parts of at most 1 GiB in app/src/debug/assets/model/ (stored uncompressed: noCompress "litertlm"), with manifest.tsv:
 *    model <name> <bytes> <sha256>
 *    part  <name> <bytes> <sha256>   (in order)
 *  On the first start the parts are joined into files/model/<name> (LiteRT-LM needs a real file path), each part and the whole
 *  file checked with sha256; a marker file keeps the checked sha so later starts only compare the size and the marker.
 *  Without the assets the app reads the model from Download as before. */
object AiModel {
    const val DIR = "model"
    private const val MANIFEST = "$DIR/manifest.tsv"

    class Part(val name: String, val size: Long, val sha: String)
    class Manifest(val name: String, val size: Long, val sha: String, val parts: List<Part>)

    fun parse(lines: List<String>): Manifest? {
        var model: Array<String>? = null
        val parts = ArrayList<Part>()
        for (l in lines) {
            val c = l.trim().split('\t')
            if (c.size < 4) continue
            when (c[0]) {
                "model" -> model = c.toTypedArray()
                "part" -> parts.add(Part(c[1], c[2].toLong(), c[3].lowercase()))
            }
        }
        val m = model ?: return null
        if (parts.isEmpty() || parts.sumOf { it.size } != m[2].toLong()) return null
        return Manifest(m[1], m[2].toLong(), m[3].lowercase(), parts)
    }

    /** Which loader a packed model belongs to: a ".tar" is agent 3's Genie/QAIRT bundle (genie_config.json + context binaries,
     *  loaded by the chat command /genie through libGenie); anything else is a LiteRT-LM file (AiService). The two must never
     *  be mixed (owner's phone 2026-12-08: the LiteRT-LM loader was given genie.tar, header 2e 2f = "./"). */
    fun isGenieBundle(m: Manifest?): Boolean = m != null && m.name.endsWith(".tar", ignoreCase = true)
    const val GENIE_HINT = "This APK carries the Genie NPU bundle (genie.tar), not a LiteRT-LM file; the app loads it by itself (Model screen, Genie lines)."

    /** The manifest packed in the APK, or null (the model is not in this APK). */
    fun inApk(ctx: Context): Manifest? = try {
        ctx.assets.open(MANIFEST).bufferedReader().readLines().let { parse(it) }
    } catch (e: Exception) { null }

    fun target(ctx: Context, m: Manifest) = File(File(ctx.filesDir, DIR), m.name)
    private fun marker(f: File) = File(f.path + ".sha256")

    /** The marker holds the sha256 the copy was checked against. A Genie bundle is re-packed by every build (new tar timestamps, new sha) with the same
     *  size and content, so a copy that was checked by an earlier build of the same bundle size is reused: the owner updates base.apk only and does
     *  not download the 5.7 GB again (owner 2026-12-09). Other models need the exact sha. */
    fun reusable(m: Manifest, markerSha: String): Boolean = markerSha == m.sha || (isGenieBundle(m) && markerSha.length == 64)

    /** True when the copy in files/model is complete and was checked. */
    fun ready(ctx: Context, m: Manifest): Boolean {
        val f = target(ctx, m)
        return f.length() == m.size && marker(f).let { it.exists() && reusable(m, it.readText().trim()) }
    }

    /** Joins the parts into files/model (if not done yet) and returns the path. [progress] gets bytes done / total.
     *  Throws with a clear text on a short disk, a missing part or a sha256 mismatch (the partial file is removed). */
    fun ensure(ctx: Context, m: Manifest, progress: (Long, Long) -> Unit): String {
        val f = target(ctx, m)
        if (ready(ctx, m)) return f.path
        val dir = f.parentFile!!.apply { mkdirs() }
        dir.listFiles()?.forEach { if (it.name != f.name + ".part") it.delete() }  // an older model copy
        val free = dir.usableSpace
        if (free < m.size + 200L * 1024 * 1024)
            error("Not enough free space to unpack the model: needs ${mb(m.size + 200L * 1024 * 1024)} MB, free ${mb(free)} MB")
        val tmp = File(f.path + ".part")
        val all = MessageDigest.getInstance("SHA-256")
        val buf = ByteArray(1 shl 20)
        var done = 0L
        try {
            tmp.outputStream().buffered(1 shl 20).use { out ->
                for (p in m.parts) {
                    val one = MessageDigest.getInstance("SHA-256")
                    var n = 0L
                    ctx.assets.open("$DIR/${p.name}").use { i ->
                        while (true) {
                            val k = i.read(buf); if (k < 0) break
                            out.write(buf, 0, k); one.update(buf, 0, k); all.update(buf, 0, k)
                            n += k; done += k
                            if (done % (64L shl 20) < k) progress(done, m.size)
                        }
                    }
                    if (n != p.size) error("Model part ${p.name}: $n bytes, expected ${p.size}")
                    val got = hex(one.digest())
                    if (got != p.sha) error("Model part ${p.name}: sha256 $got, expected ${p.sha}")
                }
            }
            val got = hex(all.digest())
            if (got != m.sha) error("Model ${m.name}: sha256 $got, expected ${m.sha}")
            if (!tmp.renameTo(f)) error("Could not rename ${tmp.name}")
            marker(f).writeText(m.sha)
            progress(m.size, m.size)
            return f.path
        } catch (t: Throwable) {
            tmp.delete(); throw t
        }
    }

    private fun hex(b: ByteArray) = b.joinToString("") { "%02x".format(it) }
    private fun mb(b: Long) = b / (1024 * 1024)
}
