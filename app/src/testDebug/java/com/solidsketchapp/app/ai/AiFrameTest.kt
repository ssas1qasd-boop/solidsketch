package com.solidsketchapp.app.ai

import org.json.JSONObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Owner 2026-12-04 (docs/ai/ID-FRAMES.md, F2): frames compose into world positions; the model gives only local values. */
class AiFrameTest {
    private fun f(parent: String, x: Double, y: Double, z: Double, ax: DoubleArray = doubleArrayOf(0.0, 0.0, 1.0), deg: Double = 0.0) =
        AiFrame(parent, doubleArrayOf(x, y, z), ax, deg)

    @Test fun nestedFramesGiveTheWorldPoint() {
        // THROW1 at x 40; its pin P1 at (0, 23.5, 0) in THROW1. THROW2 = THROW1 turned 180° about X at x 140.
        val x = doubleArrayOf(1.0, 0.0, 0.0)
        val frames = mapOf("THROW1" to f("", 40.0, 0.0, 0.0), "P1" to f("THROW1", 0.0, 23.5, 0.0),
            "THROW2" to f("", 140.0, 0.0, 0.0, x, 180.0), "P2" to f("THROW2", 0.0, 23.5, 0.0))
        assertArrayEquals(doubleArrayOf(40.0, 23.5, 0.0), AiFrame.point(AiFrame.world("P1", frames), doubleArrayOf(0.0, 0.0, 0.0)), 1e-12)
        assertArrayEquals(doubleArrayOf(140.0, -23.5, 0.0), AiFrame.point(AiFrame.world("P2", frames), doubleArrayOf(0.0, 0.0, 0.0)), 1e-12)
        // a local point 5 mm up the pin's z goes down in THROW2 (180° about X)
        assertArrayEquals(doubleArrayOf(140.0, -23.5, -5.0), AiFrame.point(AiFrame.world("P2", frames), doubleArrayOf(0.0, 0.0, 5.0)), 1e-12)
    }

    @Test fun movingAParentMovesItsChildren() {
        val frames = HashMap(mapOf("G1" to f("", 10.0, 0.0, 0.0), "H1" to f("G1", 0.0, 5.0, 0.0, deg = 90.0)))
        val before = AiFrame.world("H1", frames)
        frames["G1"] = f("", 30.0, 0.0, 0.0, deg = 90.0)
        val after = AiFrame.world("H1", frames)
        // the change to apply to a built body: after · before⁻¹
        val delta = AiFrame.mul(after, AiFrame.inverse(before))
        assertArrayEquals(AiFrame.point(after, doubleArrayOf(1.0, 2.0, 3.0)), AiFrame.point(delta, AiFrame.point(before, doubleArrayOf(1.0, 2.0, 3.0))), 1e-9)
        assertArrayEquals(doubleArrayOf(25.0, 0.0, 0.0), AiFrame.point(after, doubleArrayOf(0.0, 0.0, 0.0)), 1e-12)
    }

    @Test fun anyAxisTurnAndParse() {
        val m = AiFrame.rotation(doubleArrayOf(1.0, 1.0, 1.0), 120.0)  // turns x → y → z
        assertArrayEquals(doubleArrayOf(0.0, 1.0, 0.0), AiFrame.vector(m, doubleArrayOf(1.0, 0.0, 0.0)), 1e-12)
        val p = AiFrame.parse(JSONObject("""{"in":"J1","at":[1,2,3],"axis":[0,1,0],"deg":45}"""))
        assertTrue(p == AiFrame("J1", doubleArrayOf(1.0, 2.0, 3.0), doubleArrayOf(0.0, 1.0, 0.0), 45.0))
        assertTrue(AiFrame.parse(null) == AiFrame.WORLD)
        // loop map-9: "axis":[0,0,0] with no turn is the default axis; with a turn it is refused
        assertTrue(AiFrame.parse(JSONObject("""{"in":"","at":[0,0,0],"axis":[0,0,0],"deg":0}""")) == AiFrame.WORLD)
        assertTrue(runCatching { AiFrame.parse(JSONObject("""{"axis":[0,0,0],"deg":90}""")) }.isFailure)
        assertTrue(runCatching { AiFrame.world("A", mapOf("A" to f("B", 0.0, 0.0, 0.0), "B" to f("A", 0.0, 0.0, 0.0))) }.isFailure)
    }
}
