package com.solidsketchapp.app

import java.io.ByteArrayOutputStream
import java.util.zip.CRC32

/**
 * A zip with its files stored, not compressed (milestone 7, step 7.4; web zipStore, byte for byte: version 20, no
 * flags, method 0, time 0, date 0x21 (1980-01-01), CRC-32, then the central directory and its end record). Free of
 * Android, so the JVM unit tests check it.
 */
object ZipStore {
    fun zip(files: List<Pair<String, ByteArray>>): ByteArray {
        val out = ByteArrayOutputStream()
        val central = ByteArrayOutputStream()
        var offset = 0L
        for ((name, body) in files) {
            val n = name.toByteArray(Charsets.UTF_8)
            val crc = CRC32().apply { update(body) }.value
            out.u32(0x04034b50); out.u16(20); out.u16(0); out.u16(0); out.u16(0); out.u16(0x21)
            out.u32(crc); out.u32(body.size.toLong()); out.u32(body.size.toLong()); out.u16(n.size); out.u16(0)
            out.write(n); out.write(body)
            central.u32(0x02014b50); central.u16(20); central.u16(20); central.u16(0); central.u16(0); central.u16(0)
            central.u16(0x21); central.u32(crc); central.u32(body.size.toLong()); central.u32(body.size.toLong())
            central.u16(n.size); central.u16(0); central.u16(0); central.u16(0); central.u16(0); central.u32(0); central.u32(offset)
            central.write(n)
            offset += 30 + n.size + body.size
        }
        val cd = central.toByteArray()
        out.write(cd)
        out.u32(0x06054b50); out.u16(0); out.u16(0); out.u16(files.size); out.u16(files.size)
        out.u32(cd.size.toLong()); out.u32(offset); out.u16(0)
        return out.toByteArray()
    }

    private fun ByteArrayOutputStream.u16(v: Int) { write(v and 0xff); write((v shr 8) and 0xff) }
    private fun ByteArrayOutputStream.u32(v: Long) { for (k in 0..3) write(((v shr (8 * k)) and 0xff).toInt()) }
}
