package com.solidsketchapp.app.ai

import java.io.File

/** NPU LoRA APK (owner 2026-12-07): the Genie bundle (agent 3's context binary, the 4 role adapters, genie_config.json,
 *  tokenizer) travels as one stored tar (scripts/pack_model.sh --any genie.tar, the same parts + sha256 scheme as the
 *  model) and is unpacked here into files/<dir>. Plain ustar regular files only; a name that leaves the target is refused. */
object AiTar {
    fun extract(tar: File, out: File): Int {
        out.mkdirs(); val root = out.canonicalFile; var n = 0
        tar.inputStream().buffered(1 shl 20).use { inp ->
            val h = ByteArray(512)
            while (true) {
                if (readFully(inp, h) < 512 || h.all { it.toInt() == 0 }) break
                val name = String(h, 0, 100).trimEnd('\u0000').let { nm ->
                    val pre = String(h, 345, 155).trimEnd('\u0000'); if (pre.isNotEmpty()) "$pre/$nm" else nm }
                val size = String(h, 124, 12).trim { it <= ' ' || it == '\u0000' }.ifEmpty { "0" }.toLong(8)
                val type = h[156].toInt().toChar()
                val pad = (512 - size % 512) % 512
                if (type == '0' || type == '\u0000') {
                    val f = File(root, name).canonicalFile
                    require(f.path.startsWith(root.path + File.separator)) { "tar entry outside the target: $name" }
                    f.parentFile?.mkdirs()
                    f.outputStream().buffered(1 shl 20).use { o ->
                        var left = size; val buf = ByteArray(1 shl 20)
                        while (left > 0) { val r = inp.read(buf, 0, minOf(buf.size.toLong(), left).toInt()); require(r > 0) { "short tar" }; o.write(buf, 0, r); left -= r }
                    }
                    n++
                } else skip(inp, size)
                skip(inp, pad)
            }
        }
        return n
    }

    // minSdk 24: no InputStream.readNBytes / skipNBytes
    private fun readFully(i: java.io.InputStream, b: ByteArray): Int { var o = 0; while (o < b.size) { val r = i.read(b, o, b.size - o); if (r <= 0) break; o += r }; return o }
    private fun skip(i: java.io.InputStream, n: Long) { var left = n; while (left > 0) { val s = i.skip(left); if (s <= 0) { require(i.read() >= 0) { "short tar" }; left-- } else left -= s } }
}
