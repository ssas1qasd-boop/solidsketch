package com.solidsketchapp.app.ai

import com.solidsketchapp.app.SsFile
import com.solidsketchapp.app.SsNative
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

/** A body written to a .ss file (SsFile.points / triangles) and read back (SsFile.body = ss_mesh_decode) keeps its
 *  volume. Found by the AI factory (DeepCAD 0071/00718514: six 1 mm profiles touching at corners and edges; exact
 *  area 82.82 mm², the read-back body had 78.54). */
class SsRoundTripTest {
    private val root = File(System.getProperty("ss.root") ?: "..")

    @Test fun deepcad0071KeepsVolume() {
        assumeTrue("host libsscore_jni.so (bash scripts/host_jni.sh)", AiPartsTest.hostLib())
        val h = AiLoopTest.Host(emptyList())
        try {
            for (l in File(root, "tests/ai/fixtures/deepcad-0071-00718514.calls.jsonl").readLines().filter { it.isNotBlank() }) {
                val p = AiAgent.validate(l); assertTrue("$p", p is AiAgent.Parsed.Tool); h.exec((p as AiAgent.Parsed.Tool).call)
            }
            assertEquals(1, h.bodies.size)
            val m = h.bodies[0].mesh
            assertEquals("built", 82.82, Math.abs(SsNative.volume(m)), 0.1)
            val vp = SsFile.points(m)!!; val tv = SsFile.triangles(m)!!
            var raw = 0.0
            for (t in 0 until tv.size / 3) { val a = tv[3 * t] * 3; val b = tv[3 * t + 1] * 3; val c = tv[3 * t + 2] * 3
                raw += (vp[a] * (vp[b + 1] * vp[c + 2] - vp[b + 2] * vp[c + 1]) - vp[a + 1] * (vp[b] * vp[c + 2] - vp[b + 2] * vp[c]) + vp[a + 2] * (vp[b] * vp[c + 1] - vp[b + 1] * vp[c])) / 6 }
            val edges = HashMap<Long, Int>()
            for (t in 0 until tv.size / 3) for (k in 0..2) { val i = tv[3 * t + k]; val j = tv[3 * t + (k + 1) % 3]; edges.merge(minOf(i, j).toLong() * 1_000_000 + maxOf(i, j), 1, Int::plus) }
            assertEquals("written volume", 82.82, raw, 0.1)
            assertEquals("every written edge has two triangles (the pinch points are written as separate copies)", setOf(2), edges.values.toSet())
            val back = SsFile.body(vp, tv)
            assertTrue("read back is a closed solid", back != 0L)
            try { assertEquals("read back", 82.82, Math.abs(SsNative.volume(back)), 0.1) } finally { SsNative.free(back) }
        } finally { h.bodies.forEach { SsNative.free(it.mesh) } }
    }
}
