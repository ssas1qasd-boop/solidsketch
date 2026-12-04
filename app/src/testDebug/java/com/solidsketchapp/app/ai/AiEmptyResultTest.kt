package com.solidsketchapp.app.ai

import com.solidsketchapp.app.SsNative
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

/** Spot check 2026-12-04 (bushing-047 on the emulator): the model subtracted a box from an identical box; the empty result
 *  was kept as a body and the renderer crashed on it. As the UI's own boolean ("Result is empty"), an AI boolean whose
 *  result is empty is refused and the bodies stay as they were. */
class AiEmptyResultTest {
    private fun run(h: AiLoopTest.Host, line: String): String {
        val p = AiAgent.validate(line); assertTrue("$p", p is AiAgent.Parsed.Tool)
        return h.exec((p as AiAgent.Parsed.Tool).call)
    }

    @Test fun subtractEverythingIsRefused() {
        assumeTrue("host libsscore_jni.so (bash scripts/host_jni.sh)", AiPartsTest.hostLib())
        val h = AiLoopTest.Host(emptyList())
        try {
            run(h, """{"tool":"createBox","w":70,"d":30,"h":34,"x":0,"y":0,"z":0}""")
            run(h, """{"tool":"createBox","w":70,"d":30,"h":34,"x":0,"y":0,"z":0}""")
            val e = try { run(h, """{"tool":"combine","op":"subtract","target":"Box 2","with":"Box 1"}"""); null } catch (t: Throwable) { t }
            assertTrue("refused: ${e?.message}", e != null && e.message!!.contains("empty"))
            assertEquals(2, h.bodies.size)
            for (b in h.bodies) assertEquals(70.0 * 30 * 34, Math.abs(SsNative.volume(b.mesh)), 1.0)
        } finally { h.bodies.forEach { SsNative.free(it.mesh) } }
    }
}
