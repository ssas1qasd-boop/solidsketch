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

    /** Each tests/ai/fixtures/deepcad-*.calls.jsonl: 0071 (pinched along edges, lost 4 mm³ before the fix), 0015 and
     *  0028 (no longer read as closed solids after a first fix that split points by fans alone). */
    @Test fun fixturesKeepVolume() {
        assumeTrue("host libsscore_jni.so (bash scripts/host_jni.sh)", AiPartsTest.hostLib())
        val files = File(root, "tests/ai/fixtures").listFiles { f -> f.name.endsWith(".calls.jsonl") }!!.sorted()
        assertTrue(files.size >= 3)
        for (f in files) check(f)
    }

    private fun check(f: File) {
        val h = AiLoopTest.Host(emptyList())
        try {
            for (l in f.readLines().filter { it.isNotBlank() }) {
                val p = AiAgent.validate(l); assertTrue("$p", p is AiAgent.Parsed.Tool); h.exec((p as AiAgent.Parsed.Tool).call)
            }
            for (b in h.bodies) {
                val m = b.mesh; val built = Math.abs(SsNative.volume(m))
                if (f.name.contains("0071")) assertEquals("${f.name} built (exact area 82.82 mm² x 1 mm)", 82.82, built, 0.1)
                val vp = SsFile.points(m)!!; val tv = SsFile.triangles(m)!!
                var raw = 0.0
                for (t in 0 until tv.size / 3) { val a = tv[3 * t] * 3; val bb = tv[3 * t + 1] * 3; val c = tv[3 * t + 2] * 3
                    raw += (vp[a] * (vp[bb + 1] * vp[c + 2] - vp[bb + 2] * vp[c + 1]) - vp[a + 1] * (vp[bb] * vp[c + 2] - vp[bb + 2] * vp[c]) + vp[a + 2] * (vp[bb] * vp[c + 1] - vp[bb + 1] * vp[c])) / 6 }
                val edges = HashMap<Long, Int>()
                for (t in 0 until tv.size / 3) for (k in 0..2) { val i = tv[3 * t + k]; val j = tv[3 * t + (k + 1) % 3]; edges.merge(minOf(i, j).toLong() * 1_000_000 + maxOf(i, j), 1, Int::plus) }
                assertEquals("${f.name} written volume", built, raw, built * 0.001)
                assertEquals("${f.name}: every written edge has two triangles (pinch points written as separate copies)", setOf(2), edges.values.toSet())
                val back = SsFile.body(vp, tv)
                assertTrue("${f.name} read back is a closed solid", back != 0L)
                try { assertEquals("${f.name} read back", built, Math.abs(SsNative.volume(back)), built * 0.001) } finally { SsNative.free(back) }
            }
        } finally { h.bodies.forEach { SsNative.free(it.mesh) } }
    }
}
