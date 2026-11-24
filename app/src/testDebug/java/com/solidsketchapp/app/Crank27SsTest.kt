package com.solidsketchapp.app

import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

/** M9-D: the crankshaft the host test built in 27 steps (build/host/crank27.json, from scripts/host_tests.sh) written as a .ss
 *  by the app's own writer (SsDoc.encode) to tests/models/crankshaft-27steps.ss, read back: 1 body, the same volume. The web
 *  build opens that file in scripts/web_open_ss.js (and the app opens the web's crankshaft.ss in the emulator check). */
class Crank27SsTest {
    private fun volume(vp: DoubleArray, tv: IntArray): Double {
        var v = 0.0
        for (t in 0 until tv.size / 3) {
            val a = 3 * tv[3 * t]; val b = 3 * tv[3 * t + 1]; val c = 3 * tv[3 * t + 2]
            v += vp[a] * (vp[b + 1] * vp[c + 2] - vp[b + 2] * vp[c + 1]) - vp[a + 1] * (vp[b] * vp[c + 2] - vp[b + 2] * vp[c]) +
                 vp[a + 2] * (vp[b] * vp[c + 1] - vp[b + 1] * vp[c])
        }
        return v / 6
    }

    @Test fun writeAndReadBack() {
        val src = File("../build/host/crank27.json")
        assumeTrue("run scripts/host_tests.sh first (it writes build/host/crank27.json)", src.exists())
        val json = src.readText()
        fun nums(key: String): List<String> { val i = json.indexOf("\"$key\":[") + key.length + 4; return json.substring(i, json.indexOf(']', i)).split(',') }
        val vp = nums("vp").map { it.toDouble() }.toDoubleArray()
        val tv = nums("tv").map { it.toInt() }.toIntArray()
        val front = SketchPlane(doubleArrayOf(0.0, 0.0, 0.0, 1.0, 0.0, 0.0, 0.0, 0.0, 1.0, 0.0, -1.0, 0.0), "Front (elevation)", principal = 1)
        // the kept sketch of the nose (the revolve profile), as in the web's file
        val nose = SsDoc.Sketch(doubleArrayOf(-193.0, 60.0, -193.0, 75.0, -193.0, 75.0, -158.0, 75.0, -158.0, 75.0, -158.0, 80.0,
            -158.0, 80.0, -143.0, 80.0, -143.0, 80.0, -143.0, 60.0, -143.0, 60.0, -193.0, 60.0), IntArray(6), DoubleArray(0))
        val doc = SsDoc.Doc(24, 23, SsDoc.Sketch(DoubleArray(0), IntArray(0), DoubleArray(0)), front,
            listOf(SsDoc.Kept(front, false, nose)), listOf(SsDoc.Body(1, "Extrusion 1", 0x5c9eed, false, vp, tv)))
        val bytes = SsDoc.encode("crankshaft-27steps.ss", "2026-11-24T00:00:00.000Z", doc)
        File("../tests/models/crankshaft-27steps.ss").writeBytes(bytes)
        val back = SsDoc.decode(bytes).doc
        assertEquals(1, back.bodies.size)
        val v0 = volume(vp, tv); val v1 = volume(back.bodies[0].vp, back.bodies[0].tv)
        assertEquals(v0, v1, 1e-6 * v0)
        assertEquals(1112579.052, v1, 1e-3 * 1112579.052)  // within 0.1 % of the web's crankshaft
    }
}
