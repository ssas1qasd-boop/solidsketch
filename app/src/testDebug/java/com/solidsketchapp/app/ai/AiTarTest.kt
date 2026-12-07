package com.solidsketchapp.app.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** The Genie bundle (genie.tar, stored) unpacked on the phone: plain ustar files, no folders outside the target. */
class AiTarTest {
    private fun tar(dir: File, vararg files: Pair<String, ByteArray>): File {
        val out = java.io.ByteArrayOutputStream()
        for ((name, data) in files) {
            val h = ByteArray(512)
            name.toByteArray().copyInto(h, 0)
            "%011o\u0000".format(data.size.toLong()).toByteArray().copyInto(h, 124)
            h[156] = '0'.code.toByte()
            "ustar\u0000".toByteArray().copyInto(h, 257)
            out.write(h); out.write(data); out.write(ByteArray((512 - data.size % 512) % 512))
        }
        out.write(ByteArray(1024))
        return File(dir, "b.tar").apply { writeBytes(out.toByteArray()) }
    }

    @Test fun extractsFilesAndSizes() {
        val d = kotlin.io.path.createTempDirectory().toFile()
        val t = tar(d, "genie_config.json" to "{}".toByteArray(), "lora-worker.bin" to ByteArray(1000) { it.toByte() })
        val out = File(d, "out")
        val n = AiTar.extract(t, out)
        assertEquals(2, n)
        assertEquals("{}", File(out, "genie_config.json").readText())
        assertEquals(1000L, File(out, "lora-worker.bin").length())
        assertEquals(999 % 256, File(out, "lora-worker.bin").readBytes()[999].toInt() and 0xff)
    }

    @Test fun refusesPathsOutsideTheTarget() {
        val d = kotlin.io.path.createTempDirectory().toFile()
        val t = tar(d, "../evil" to "x".toByteArray())
        val ok = try { AiTar.extract(t, File(d, "out")); true } catch (e: Exception) { false }
        assertTrue(!ok && !File(d, "evil").exists())
    }
}
