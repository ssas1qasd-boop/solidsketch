package com.solidsketchapp.app

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipFile

/** Step 7.4: the export zip (ZipStore) as the web build's zipStore makes it, read back by Java's own zip reader. */
class ZipStoreTest {
    @get:Rule val tmp = TemporaryFolder()

    @Test
    fun storedFilesReadBack() {
        val stl = ByteArray(84 + 50 * 12) { (it * 37 % 251).toByte() }
        val obj = "# SolidSketch Android\no body_1\nv 0 0 0\n".toByteArray()
        val zip = ZipStore.zip(listOf("model.stl" to stl, "model.obj" to obj))
        val f = tmp.newFile("solidsketch-model.zip").apply { writeBytes(zip) }
        ZipFile(f).use { z ->
            val names = z.entries().toList().map { it.name }
            assertEquals(listOf("model.stl", "model.obj"), names)
            for ((name, body) in listOf("model.stl" to stl, "model.obj" to obj)) {
                val e = z.getEntry(name)
                assertEquals(ZipEntry.STORED, e.method)  // stored, not compressed (web)
                assertEquals(body.size.toLong(), e.size)
                assertEquals(body.size.toLong(), e.compressedSize)
                assertEquals(CRC32().apply { update(body) }.value, e.crc)
                assertArrayEquals(body, z.getInputStream(e).readBytes())
            }
        }
    }

    @Test
    fun headersAsTheWebBuild() {
        val zip = ZipStore.zip(listOf("a.txt" to "hi".toByteArray()))
        val u16 = { o: Int -> (zip[o].toInt() and 0xff) or ((zip[o + 1].toInt() and 0xff) shl 8) }
        assertEquals(0x4b50, u16(0)); assertEquals(0x0403, u16(2))
        assertEquals(20, u16(4))      // version
        assertEquals(0, u16(6))       // flags
        assertEquals(0, u16(8))       // method: stored
        assertEquals(0, u16(10))      // time
        assertEquals(0x21, u16(12))   // date 1980-01-01
        assertEquals(30 + 5 + 2 + 46 + 5 + 22, zip.size)  // local header, name, data; central entry; end record
        val end = zip.size - 22
        assertEquals(0x4b50, u16(end)); assertEquals(0x0605, u16(end + 2))
        assertEquals(1, u16(end + 8)); assertEquals(1, u16(end + 10))
    }
}
