package com.solidsketchapp.app.ai

import java.nio.ByteBuffer
import java.nio.ByteOrder

/** AI agents, "+" > Files (owner 2026-12-03): an STL file (binary or ASCII) as points and triangles for SsFile.body, with
 *  shared corners merged (1e-6 mm). Plain Kotlin for the JVM tests. */
object AiFiles {
    fun stl(bytes: ByteArray): Pair<DoubleArray, IntArray> {
        val tris = if (isAscii(bytes)) ascii(String(bytes, Charsets.US_ASCII)) else binary(bytes)
        if (tris.isEmpty()) error("no triangles in the STL file")
        val index = HashMap<Triple<Long, Long, Long>, Int>()
        val vp = ArrayList<Double>(); val tv = IntArray(tris.size)
        fun key(v: Double) = Math.round(v * 1e6)
        for (i in tris.indices step 3) for (k in 0..2) {
            val x = tris[i][k]; val y = tris[i + 1][k]; val z = tris[i + 2][k]
            // tris holds per corner: [x0,x1,x2], [y..], [z..] grouped by triangle (see below)
            val id = index.getOrPut(Triple(key(x), key(y), key(z))) { vp.add(x); vp.add(y); vp.add(z); vp.size / 3 - 1 }
            tv[i + k] = id
        }
        return vp.toDoubleArray() to tv
    }

    // triangle t: rows 3t, 3t+1, 3t+2 = the x, y, z of its three corners
    private fun binary(b: ByteArray): List<DoubleArray> {
        if (b.size < 84) error("the STL file is too short")
        val bb = ByteBuffer.wrap(b).order(ByteOrder.LITTLE_ENDIAN)
        val n = bb.getInt(80)
        if (n <= 0 || 84L + 50L * n > b.size) error("the binary STL file is cut short")
        val out = ArrayList<DoubleArray>(3 * n)
        for (t in 0 until n) {
            val o = 84 + 50 * t + 12
            val x = DoubleArray(3); val y = DoubleArray(3); val z = DoubleArray(3)
            for (k in 0..2) { x[k] = bb.getFloat(o + 12 * k).toDouble(); y[k] = bb.getFloat(o + 12 * k + 4).toDouble(); z[k] = bb.getFloat(o + 12 * k + 8).toDouble() }
            out.add(x); out.add(y); out.add(z)
        }
        return out
    }

    private fun ascii(s: String): List<DoubleArray> {
        val v = Regex("""vertex\s+(\S+)\s+(\S+)\s+(\S+)""").findAll(s).map { m -> DoubleArray(3) { m.groupValues[it + 1].toDouble() } }.toList()
        val out = ArrayList<DoubleArray>()
        for (t in 0 until v.size / 3) {
            val c = v.subList(3 * t, 3 * t + 3)
            out.add(DoubleArray(3) { c[it][0] }); out.add(DoubleArray(3) { c[it][1] }); out.add(DoubleArray(3) { c[it][2] })
        }
        return out
    }

    private fun isAscii(b: ByteArray): Boolean {
        val head = String(b, 0, minOf(b.size, 512), Charsets.US_ASCII).trimStart()
        return head.startsWith("solid") && String(b, Charsets.US_ASCII).contains("facet") &&
            (b.size < 84 || 84L + 50L * ByteBuffer.wrap(b).order(ByteOrder.LITTLE_ENDIAN).getInt(80) != b.size.toLong())
    }
}
