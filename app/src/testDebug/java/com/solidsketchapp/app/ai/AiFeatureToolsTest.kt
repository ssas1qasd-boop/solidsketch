package com.solidsketchapp.app.ai

import com.solidsketchapp.app.SsMove
import com.solidsketchapp.app.SsNative
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

/** Spot check error 7 (approach d): hole, holeCircle and keyway do the arithmetic the small model got wrong. Each case is
 *  a development sample (tests/ai/factory, not in a spot list) built with the feature tools; it must give the factory's
 *  own build (calls.jsonl): same box ± 0.05 mm, volume ± 0.5 %. Every line also matches the model's grammar. */
class AiFeatureToolsTest {
    private val root = File(System.getProperty("ss.root") ?: "..")

    private val cases = mapOf(
        "bushing/001" to listOf("""{"tool":"createCylinder","d":26,"h":54,"x":0,"y":0,"z":0}""",
            """{"tool":"hole","body":"Cylinder 1","d":11,"axis":"z","x":0,"y":0,"z":0,"depth":0,"cbore":21,"cdepth":17}"""),
        "stepped_shaft/002" to listOf("""{"tool":"createCylinder","d":34,"h":30,"x":0,"y":0,"z":0}""",
            """{"tool":"createCylinder","d":22,"h":15,"x":0,"y":0,"z":30}""",
            """{"tool":"combine","op":"union","target":"Cylinder 1","with":"Cylinder 2"}""",
            """{"tool":"createCylinder","d":12,"h":55,"x":0,"y":0,"z":45}""",
            """{"tool":"combine","op":"union","target":"Cylinder 1","with":"Cylinder 3"}""",
            """{"tool":"keyway","body":"Cylinder 1","b":4,"t1":2.5,"length":49,"z":48}"""),
        "flange/002" to listOf("""{"tool":"createCylinder","d":120,"h":16,"x":0,"y":0,"z":0}""",
            """{"tool":"createCylinder","d":56,"h":38,"x":0,"y":0,"z":16}""",
            """{"tool":"combine","op":"union","target":"Cylinder 1","with":"Cylinder 2"}""",
            """{"tool":"hole","body":"Cylinder 1","d":32,"axis":"z","x":0,"y":0,"z":0,"depth":0,"cbore":0,"cdepth":0}""",
            """{"tool":"holeCircle","body":"Cylinder 1","n":4,"d":11,"pcd":88,"x":0,"y":0,"angle":0,"depth":0}"""),
        "l_bracket/001" to listOf("""{"tool":"createBox","w":50,"d":50,"h":8,"x":25,"y":0,"z":0}""",
            """{"tool":"createBox","w":8,"d":50,"h":112,"x":4,"y":0,"z":8}""",
            """{"tool":"combine","op":"union","target":"Box 1","with":"Box 2"}""",
            """{"tool":"hole","body":"Box 1","d":4,"axis":"z","x":29,"y":-12.5,"z":0,"depth":0,"cbore":0,"cdepth":0}""",
            """{"tool":"hole","body":"Box 1","d":4,"axis":"z","x":29,"y":12.5,"z":0,"depth":0,"cbore":0,"cdepth":0}""",
            """{"tool":"hole","body":"Box 1","d":4,"axis":"x","x":0,"y":-12.5,"z":64,"depth":0,"cbore":0,"cdepth":0}""",
            """{"tool":"hole","body":"Box 1","d":4,"axis":"x","x":0,"y":12.5,"z":64,"depth":0,"cbore":0,"cdepth":0}"""))

    private fun build(lines: List<String>): Pair<DoubleArray, Double> {
        val h = AiLoopTest.Host(emptyList())
        try {
            for (l in lines) { val p = AiAgent.validate(l); assertTrue("$l: $p", p is AiAgent.Parsed.Tool); h.exec((p as AiAgent.Parsed.Tool).call) }
            assertEquals(1, h.bodies.size)
            val m = h.bodies[0].mesh
            return SsMove.bounds(m)!! to Math.abs(SsNative.volume(m))
        } finally { h.bodies.forEach { SsNative.free(it.mesh) } }
    }

    @Test fun featureToolsGiveTheFactoryBuild() {
        assumeTrue("host libsscore_jni.so (bash scripts/host_jni.sh)", AiPartsTest.hostLib())
        for ((id, lines) in cases) {
            for (l in lines) assertTrue("grammar: $l", AiCommands.allowed(l))
            val want = build(File(root, "tests/ai/factory/$id/calls.jsonl").readLines().filter { it.isNotBlank() })
            val got = build(lines)
            for (i in 0..5) assertEquals("$id box[$i]", want.first[i], got.first[i], 0.05)
            assertEquals("$id volume", want.second, got.second, want.second * 0.005)
        }
    }

    @Test fun keywayTooDeepIsRefused() {
        assumeTrue(AiPartsTest.hostLib())
        val h = AiLoopTest.Host(emptyList())
        try {
            h.exec((AiAgent.validate("""{"tool":"createCylinder","d":10,"h":20,"x":0,"y":0,"z":0}""") as AiAgent.Parsed.Tool).call)
            val e = runCatching { h.exec((AiAgent.validate("""{"tool":"keyway","body":"Cylinder 1","b":3,"t1":6,"length":10,"z":5}""") as AiAgent.Parsed.Tool).call) }
            assertTrue("${e.exceptionOrNull()}", e.exceptionOrNull()?.message?.contains("shaft radius") == true)
        } finally { h.bodies.forEach { SsNative.free(it.mesh) } }
    }
}
