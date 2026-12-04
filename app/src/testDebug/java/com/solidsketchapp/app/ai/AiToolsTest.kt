package com.solidsketchapp.app.ai

import com.solidsketchapp.app.SsMove
import com.solidsketchapp.app.SsNative
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import com.solidsketchapp.app.ai.AiPartsTest.Companion.hostLib

/** docs/ai/TOOLS.md (owner 2026-12-04): every app operation is one of Gemma's tools, one test each. Each line goes through
 *  the same parser as the model's answers, runs on the app's own geometry (host JNI, scripts/host_jni.sh), is checked by
 *  volume / box, and its grammar line (AiFactory.json) reads back as the same call. */
class AiToolsTest {
    private val h by lazy { AiLoopTest.Host(emptyList()) }

    private fun run(vararg lines: String): Pair<Double, DoubleArray> {
        assumeTrue("host JNI (scripts/host_jni.sh)", hostLib())
        for (l in lines) {
            val p = AiAgent.validate(l)
            assertTrue("$l -> $p", p is AiAgent.Parsed.Tool)
            val c = (p as AiAgent.Parsed.Tool).call
            assertEquals("grammar line reads back", AiFactory.json(c), AiFactory.json((AiAgent.validate(AiFactory.json(c)) as AiAgent.Parsed.Tool).call))
            h.exec(c)
        }
        val m = h.bodies.last().mesh
        return Math.abs(SsNative.volume(m)) to SsMove.bounds(m)!!
    }
    private fun near(want: Double, got: Double, tol: Double) = assertTrue("volume $got, want $want ± ${tol * 100} %", Math.abs(got - want) <= want * tol)

    @After fun free() { if (hostLib()) h.bodies.forEach { SsNative.free(it.mesh) } }

    @Test fun revolve() {
        val (v, b) = run("""{"tool":"revolve","profile":[[0,0],[10,0],[10,20],[0,20]],"deg":360,"x":5,"y":0}""")
        near(Math.PI * 100 * 20, v, 0.01); assertEquals(-5.0, b[0], 0.05); assertEquals(20.0, b[5], 1e-6)
    }
    @Test fun revolveHalf() = near(Math.PI * 100 * 20 / 2, run("""{"tool":"revolve","profile":[[0,0],[10,0],[10,20],[0,20]],"deg":180}""").first, 0.01)
    @Test fun loftCircles() = near(Math.PI * 30 / 3 * (100 + 50 + 25), run("""{"tool":"loft","sections":[[0,20],[30,10]]}""").first, 0.01)
    @Test fun loftOutlines() = near(4000.0, run("""{"tool":"loft","sections":[[0,-10,-10,10,-10,10,10,-10,10],[10,-10,-10,10,-10,10,10,-10,10]]}""").first, 0.001)
    @Test fun sweep() {
        val (v, b) = run("""{"tool":"sweep","d":10,"path":[[0,0,0],[0,0,50]]}""")
        near(Math.PI * 25 * 50, v, 0.01); assertEquals(50.0, b[5], 1e-6)
    }
    @Test fun sweepProfile() = near(4 * 50.0 * 6, run("""{"tool":"sweep","profile":[[-2,-3],[2,-3],[2,3],[-2,3]],"path":[[0,0,0],[50,0,0]]}""").first, 0.001)
    @Test fun fillet() {
        val (v, b) = run("""{"tool":"createBox","w":20,"d":20,"h":10}""", """{"tool":"fillet","body":"Box 1","r":2,"edges":"top"}""")
        // four top edges 80 mm long lose r²(1 - π/4) each mm; the corners take a little less
        assertTrue("volume $v", v < 4000 - 60 && v > 4000 - 80 * 4 * (1 - Math.PI / 4) - 5); assertEquals(10.0, b[5], 1e-6)
    }
    @Test fun filletVertical() {
        val v = run("""{"tool":"createBox","w":20,"d":20,"h":10}""", """{"tool":"fillet","body":"Box 1","r":2,"edges":"vertical"}""").first
        near(4000 - 4 * 10 * 4 * (1 - Math.PI / 4), v, 0.002)   // four vertical edges 10 long, r²(1 - π/4) per mm
    }
    @Test fun chamferEdges() {
        val v = run("""{"tool":"createBox","w":20,"d":20,"h":10}""", """{"tool":"chamferEdges","body":"Box 1","c":1,"edges":"top"}""").first
        near(4000 - 80 * 0.5 + 4.0 / 3, v, 1e-6)   // c²/2 per mm of the 80 mm rim, less the 4 corner pyramids (c³/3 each)
    }
    @Test fun mirror() {
        val (v, b) = run("""{"tool":"createBox","w":10,"d":10,"h":10,"x":5}""", """{"tool":"mirror","body":"Box 1","plane":"x","at":0}""")
        near(2000.0, v, 1e-6); assertEquals(-10.0, b[0], 1e-6); assertEquals(10.0, b[3], 1e-6)
    }
    @Test fun linearPattern() {
        val (v, b) = run("""{"tool":"createBox","w":10,"d":10,"h":5}""", """{"tool":"linearPattern","body":"Box 1","n":4,"dx":20,"dy":0,"dz":0}""")
        near(2000.0, v, 1e-6); assertEquals(65.0, b[3], 1e-6)
    }
    @Test fun circularPattern() {
        val (v, b) = run("""{"tool":"createCylinder","d":4,"h":5,"x":20}""", """{"tool":"circularPattern","body":"Cylinder 1","n":6,"x":0,"y":0}""")
        near(6 * Math.PI * 4 * 5, v, 0.01)
        assertEquals(22.0, b[3], 0.05); assertEquals(-22.0, b[0], 0.05)
    }
    private fun vol(name: String) = Math.abs(SsNative.volume(h.bodies.first { it.name == name }.mesh))

    // ---- the tools the app had before TOOLS.md: one test each ----
    @Test fun createBox() = near(6000.0, run("""{"tool":"createBox","w":10,"d":20,"h":30}""").first, 1e-9)
    @Test fun createBlock() { val (v, b) = run("""{"tool":"createBlock","x0":0,"x1":10,"y0":0,"y1":10,"z0":0,"z1":5}"""); near(500.0, v, 1e-9); assertEquals(0.0, b[0], 1e-9) }
    @Test fun createCylinder() = near(Math.PI * 25 * 10, run("""{"tool":"createCylinder","d":10,"h":10}""").first, 0.01)
    @Test fun createSphere() = near(Math.PI / 6 * 1000, run("""{"tool":"createSphere","d":10}""").first, 0.02)
    @Test fun move() = assertEquals(0.0, run("""{"tool":"createBox","w":10,"d":10,"h":10}""", """{"tool":"move","body":"Box 1","dx":5,"dy":0,"dz":0}""").second[0], 1e-9)
    @Test fun rotate() { val b = run("""{"tool":"createBox","w":10,"d":20,"h":30}""", """{"tool":"rotate","body":"Box 1","axis":"z","deg":90}""").second; assertEquals(20.0, b[3] - b[0], 1e-6) }
    @Test fun combine() = near(6000.0, run("""{"tool":"createBox","w":20,"d":20,"h":20}""", """{"tool":"createBox","w":10,"d":10,"h":30,"z":-5}""",
        """{"tool":"combine","op":"subtract","target":"Box 1","with":"Box 2"}""").first, 1e-6)
    @Test fun shell() = near(8000.0 - 4096.0, run("""{"tool":"createBox","w":20,"d":20,"h":20}""", """{"tool":"shell","body":"Box 1","t":2}""").first, 0.001)
    @Test fun delete() { run("""{"tool":"createBox","w":10,"d":10,"h":10}""", """{"tool":"createBox","w":5,"d":5,"h":5}""", """{"tool":"delete","body":"Box 1"}"""); assertEquals(listOf("Box 2"), h.bodies.map { it.name }) }
    @Test fun listBodies() { run("""{"tool":"createBox","w":10,"d":10,"h":10}"""); assertTrue(h.exec(AiAgent.Call.ListBodies).contains("Box 1")) }
    @Test fun sketchExtrude() = near(500.0, run("""{"tool":"sketchExtrude","origin":[0,0,0],"u":[1,0,0],"v":[0,1,0],"lines":[[0,0,10,0],[10,0,10,10],[10,10,0,10],[0,10,0,0]],"circles":[],"arcs":[],"from":0,"to":5,"op":"new"}""").first, 1e-6)
    @Test fun calc() { assumeTrue(hostLib()); assertTrue(h.exec((AiAgent.validate("""{"tool":"calc","expr":"3+4*2"}""") as AiAgent.Parsed.Tool).call).contains("11")) }
    @Test fun createPrism() = near(Math.sqrt(3.0) / 2 * 100 * 10, run("""{"tool":"createPrism","sides":6,"af":10,"h":10}""").first, 1e-6)
    @Test fun chamfer() {
        val v = run("""{"tool":"createCylinder","d":20,"h":10}""", """{"tool":"chamfer","body":"Cylinder 1","c":1,"edges":"top"}""").first
        near(Math.PI * 100 * 10 - Math.PI * 20 * 0.5, v, 0.01)   // the ring cut off is about π D c² / 2
    }
    @Test fun thread() {
        val v = run("""{"tool":"createCylinder","d":12,"h":30}""", """{"tool":"thread","body":"Cylinder 1","d":12,"pitch":1.75,"length":20,"from":"top"}""").first
        assertTrue("volume $v", v < Math.PI * 36 * 30 * 0.97 && v > Math.PI * 36 * 30 * 0.8)
    }
    @Test fun hole() = near(4000.0 - Math.PI * 9 * 10, run("""{"tool":"createBox","w":20,"d":20,"h":10}""", """{"tool":"hole","body":"Box 1","d":6,"axis":"z","x":0,"y":0,"z":0,"depth":0}""").first, 0.002)
    @Test fun holeCircle() = near(4000.0 - 4 * Math.PI * 4 * 10, run("""{"tool":"createBox","w":20,"d":20,"h":10}""", """{"tool":"holeCircle","body":"Box 1","n":4,"d":4,"pcd":14,"x":0,"y":0}""").first, 0.002)
    @Test fun keyway() {
        val v = run("""{"tool":"createCylinder","d":20,"h":40}""", """{"tool":"keyway","body":"Cylinder 1","b":6,"t1":3,"length":20,"z":10}""").first
        val full = Math.PI * 100 * 40; assertTrue("volume $v", v < full - 6 * 3 * 20 * 0.95 && v > full - 6 * 3.6 * 20 - 30)
    }
    @Test fun subtractKeep() {
        run("""{"tool":"createBox","w":20,"d":20,"h":10}""", """{"tool":"createCylinder","d":6,"h":30,"z":-10}""", """{"tool":"subtractKeep","target":"Box 1","with":"Cylinder 2"}""")
        near(4000.0 - Math.PI * 9 * 10, vol("Box 1"), 0.002); near(Math.PI * 9 * 30, vol("Cylinder 2"), 0.01)
    }
    @Test fun hexBolt() { val b = run("""{"tool":"hexBolt","d":12,"pitch":1.75,"L":40,"b":30,"s":19,"k":7.5,"endChamfer":1,"headChamfer":30,"x":0,"y":0,"z":0}""").second; assertEquals(47.5, b[5] - b[2], 0.05) }
    @Test fun hexNut() { val b = run("""{"tool":"hexNut","d":12,"pitch":1.75,"s":19,"m":10,"hole":10.1,"chamfer":30,"x":0,"y":0,"z":0}""").second; assertEquals(10.0, b[5] - b[2], 0.05); assertEquals(19.0, b[4] - b[1], 0.05) }

    @Test fun wrongArgumentsAreRefused() {
        for (l in listOf("""{"tool":"revolve","profile":[[0,0],[10,0]]}""", """{"tool":"loft","sections":[[0,20]]}""",
                """{"tool":"loft","sections":[[10,20],[0,10]]}""", """{"tool":"sweep","path":[[0,0,0],[0,0,50]]}""",
                """{"tool":"fillet","body":"Box 1","r":2,"edges":"side"}""", """{"tool":"mirror","body":"Box 1","plane":"q","at":0}""",
                """{"tool":"linearPattern","body":"Box 1","n":3,"dx":0,"dy":0,"dz":0}"""))
            assertTrue(l, AiAgent.validate(l) is AiAgent.Parsed.Invalid)
    }
}
