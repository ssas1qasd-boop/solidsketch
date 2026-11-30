package com.solidsketchapp.app.sky

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.math.abs

/**
 * M10 K7 (agent D): sky/SkyContact.kt replays the HTML's own contact steps (tests/sky/golden/contact_35.json, from
 * tools/sky-golden/g_contact.py: settle / freeMove / the stuck slide / sendTo, videos 35 and 36) and lands where the HTML
 * did, within 0.1 mm, on the same face, after every step. Proto (x, y, z) -> native (x, -z, y), 1 unit = 10 mm.
 * Also the Move rules (mvAxis, mvTarget) on a plain projection.
 */
class SkyContactTest {
    private fun golden(n: String) = listOf(File("../tests/sky/golden/$n"), File("tests/sky/golden/$n")).first { it.exists() }
    private fun pt(a: JSONArray) = doubleArrayOf(10 * a.getDouble(0), -10 * a.getDouble(2), 10 * a.getDouble(1))
    private fun box(o: JSONObject): SkyContact.Box {
        val a = o.getJSONArray("a"); val b = o.getJSONArray("b")
        return SkyContact.Box(doubleArrayOf(10 * a.getDouble(0), -10 * b.getDouble(2), 10 * a.getDouble(1)),
            doubleArrayOf(10 * b.getDouble(0), -10 * a.getDouble(2), 10 * b.getDouble(1)))
    }
    /** HTML face (ax 0 x, 1 y up, 2 z) -> native (0 X, 2 Z up, 1 Y with the sign turned). */
    private fun face(ax: Int, sg: Int) = when (ax) { 0 -> 0 to sg; 1 -> 2 to sg; else -> 1 to -sg }

    @Test fun contactStepsAsTheHtml() {
        val g = JSONObject(golden("contact_35.json").readText())
        val c = SkyContact()
        c.targets = listOf(box(g.getJSONObject("A")))
        val m = SkyContact.Mover(box(g.getJSONObject("B0")), pt(g.getJSONArray("off0")))
        val steps = g.getJSONArray("steps")
        var worst = 0.0
        for (i in 0 until steps.length()) {
            val s = steps.getJSONObject(i)
            val d = s.getJSONArray("d")
            when (s.getString("kind")) {
                "free" -> c.freeMove(m, pt(d))
                "slide" -> c.slide(m, pt(d))
                "send" -> { val (ax, sg) = face(d.getInt(0), d.getInt(1)); m.off = c.sendTo(m, ax, sg) }
            }
            val want = box(s.getJSONObject("B"))
            val got = m.box()
            for (k in 0..2) { worst = maxOf(worst, abs(got.a[k] - want.a[k]), abs(got.b[k] - want.b[k])) }
            val at = s.optJSONObject("att")
            val wf = at?.let { face(it.getInt("ax"), it.getInt("sg")) }
            assertEquals("step $i ${s.getString("kind")} face", wf, m.att?.let { it.ax to it.sg })
            assertTrue("step $i: $got vs $want", (0..2).all { abs(got.a[it] - want.a[it]) < 0.1 && abs(got.b[it] - want.b[it]) < 0.1 })
        }
        println("contact golden: ${steps.length()} steps, worst ${"%.2e".format(worst)} mm")
    }

    @Test fun freeMoveStopsAtTheFirstOfSeveralBodies() {
        val c = SkyContact()
        c.targets = listOf(SkyContact.Box(doubleArrayOf(0.0, 0.0, 0.0), doubleArrayOf(10.0, 10.0, 10.0)),
            SkyContact.Box(doubleArrayOf(30.0, 0.0, 0.0), doubleArrayOf(40.0, 10.0, 10.0)))
        val m = SkyContact.Mover(SkyContact.Box(doubleArrayOf(15.0, 2.0, 0.0), doubleArrayOf(20.0, 7.0, 5.0)))
        assertTrue("sticks", c.freeMove(m, doubleArrayOf(30.0, 0.0, 0.0)))
        assertEquals(SkyContact.Att(1, 0, -1), m.att)
        assertEquals(30.0, m.box().b[0], 1e-9)
        assertEquals("Stuck to −X side", c.msg)
    }

    @Test fun moveAxisSnapAndLift() {
        // a plain view: X right, Z up on screen, Y into the screen (seen end-on: never chosen)
        val proj = { p: DoubleArray -> doubleArrayOf(200 + 4 * p[0], 400 - 4 * p[2]) }
        val o = doubleArrayOf(0.0, 0.0, 0.0)
        assertEquals(0, SkyContact.mvAxis(o, 50.0, 5.0, proj))     // 5.7° off X
        assertEquals(-1, SkyContact.mvAxis(o, 50.0, 15.0, proj))   // 16.7°: free on the level
        assertEquals(2, SkyContact.mvAxis(o, 3.0, -40.0, proj))    // up
        // lift: the bottom at 3.04 mm goes to whole 0.1 mm steps
        val re = doubleArrayOf(0.0, -100.0, 12.37); val rd = doubleArrayOf(0.0, 1.0, 0.0)
        val dv = SkyContact.mvTarget(2, o, 3.04, re, rd)!!
        assertEquals(15.4, 3.04 + dv[2], 1e-9)
        // free on the level through o: the ray from above lands on z = 0
        val f = SkyContact.mvTarget(-1, o, 0.0, doubleArrayOf(5.0, 6.0, 50.0), doubleArrayOf(0.0, 0.0, -1.0))!!
        assertEquals(5.0, f[0], 1e-9); assertEquals(6.0, f[1], 1e-9); assertEquals(0.0, f[2], 0.0)
        val r = SkyContact.rounded(doubleArrayOf(1.04, -2.06, 0.149))
        assertEquals(1.0, r[0], 1e-9); assertEquals(-2.1, r[1], 1e-9); assertEquals(0.1, r[2], 1e-9)
    }

    /** Run 46406309911: A (20 x 20 x 30) stuck to the smaller B (8 x 8 x 10) and dragged past B's corner wrapped from
     *  side to side for ever (StackOverflowError in settle). It must stop and stay outside B. */
    @Test fun aBigBodyOnASmallOneDoesNotWrapForEver() {
        val c = SkyContact()
        c.targets = listOf(SkyContact.Box(doubleArrayOf(30.0, -4.0, 0.0), doubleArrayOf(38.0, 4.0, 10.0)))
        val m = SkyContact.Mover(SkyContact.Box(doubleArrayOf(10.0, -10.0, 0.0), doubleArrayOf(30.0, 10.0, 30.0)), DoubleArray(3),
            SkyContact.Att(0, 0, -1), free = false)
        c.slide(m, doubleArrayOf(0.0, 30.0, 0.0))
        val b = m.box()
        assertTrue("A stays outside B", b.b[0] <= 30.0 + 1e-6 || b.a[0] >= 38.0 - 1e-6 || b.b[1] <= -4.0 + 1e-6 || b.a[1] >= 4.0 - 1e-6 || b.a[2] >= 10.0 - 1e-6)
    }
}
