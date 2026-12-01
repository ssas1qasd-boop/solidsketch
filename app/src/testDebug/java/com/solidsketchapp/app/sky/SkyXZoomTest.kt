package com.solidsketchapp.app.sky

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Owner 2026-12-01 (emulator plan ovl, step "30 Delete: hold B, write X"): after the letter C, Move (M V) on B and a tap
 * on empty space, holding B and writing X beside it gave "C · Copy 46 · 0.0 mm out" instead of Delete. The ovl run
 * wrote C earlier (step 36); k7 did not, and passed. The reading must be the same zoomed close (B fills most of the
 * screen) and far (B small): C beside an anchor reads C, X beside the held body reads X (Delete).
 */
class SkyXZoomTest {
    private class Rig(val bx0: Double, val by0: Double, val bx1: Double, val by1: Double) {
        val calls = mutableListOf<String>()
        var now = 0L
        val jobs = mutableListOf<Pair<Long, () -> Unit>>()
        var moveArmed = false
        fun runTo(t: Long) { now = t; while (true) { val j = jobs.filter { it.first <= t }.minByOrNull { it.first } ?: break; jobs.remove(j); now = j.first; j.second() }; now = t }
        fun on(x: Double, y: Double) = x in bx0..bx1 && y in by0..by1
        lateinit var ink: SkyInk
        init {
            ink = SkyInk(object : SkyInk.Host {
                override fun emptyAt(x: Double, y: Double) = !on(x, y)
                override fun later(ms: Long, r: () -> Unit): Any { val j = (now + ms) to r; jobs.add(j); return j }
                override fun cancel(handle: Any?) { jobs.remove(handle) }
                override fun now() = now
                override fun takeOver() {}
                override fun redraw() {}
                // as SkyController: C arms the Copy tool, M then V arms Move (SkyBodyTools.armMove)
                override fun command(k: String): String {
                    calls.add("cmd $k")
                    when (k) { "C" -> ink.tool = "copy"; "V" -> if (calls.contains("cmd M")) moveArmed = true }
                    return k
                }
                override fun holdAt(x: Double, y: Double): Any? = if (on(x, y)) "B" else null
                // SkyBodyTools.claim / startMove: Move armed takes a finger on a body; on empty space it stops
                override fun claim(id: Int, x: Double, y: Double): Boolean {
                    if (!moveArmed) return false
                    if (!on(x, y)) { moveArmed = false; return false }
                    calls.add("move"); return true
                }
                override fun bodyWrite(hold: Any, strokes: List<List<DoubleArray>>): Pair<String, String>? {
                    calls.add("bodyWrite ${strokes.size}")
                    return if (SkyBodyTools.isCross(strokes)) "X" to "Sky B deleted" else null
                }
                override fun copyBegin(x: Double, y: Double): Boolean { calls.add("copy"); return true }
                override fun copyEnd() { calls.add("copyEnd") }
            })
        }
        fun drag(id: Int, pts: List<DoubleArray>, dt: Long) {
            ink.down(id, pts[0][0], pts[0][1])
            for (p in pts.drop(1)) { runTo(now + dt); ink.move(id, p[0], p[1]) }
            ink.up(id, pts.last()[0], pts.last()[1])
        }
    }

    private fun lin(a: DoubleArray, b: DoubleArray, n: Int = 30) = List(n + 1) { k -> doubleArrayOf(a[0] + (b[0] - a[0]) * k / n, a[1] + (b[1] - a[1]) * k / n) }
    /** A C: an arc from 45 deg round the left to 315 deg (screen y down). */
    private fun cee(cx: Double, cy: Double, r: Double) = List(31) { k -> val a = (45.0 + 270.0 * k / 30) * PI / 180; doubleArrayOf(cx + r * cos(-a), cy + r * sin(-a)) }

    /** The ovl sequence on a body [bx0..bx1] x [by0..by1] (dp); the empty writing place [e]. */
    private fun ovl(r: Rig, e: DoubleArray) {
        val ink = r.ink
        val hold = doubleArrayOf((r.bx0 + r.bx1) / 2, (r.by0 + r.by1) / 2)
        // 36: C beside an anchor on empty space
        ink.down(1, e[0], e[1] + 200); r.runTo(r.now + 300)
        r.drag(2, cee(e[0] + 35, e[1], 30.0), 14)
        r.runTo(r.now + 1100)
        assertEquals("C reads C", "C", ink.log.last().k)
        ink.up(1); r.runTo(r.now + 200)
        // 34: M V, Move drags B
        ink.key('M', 200.0, 400.0); ink.key('V', 200.0, 400.0)
        r.drag(3, lin(hold, doubleArrayOf(hold[0] + 5, hold[1] - 20), 20), 14); r.runTo(r.now + 500)
        // tapEmpty: a tap on empty space ends Move
        ink.down(9, e[0], e[1]); r.runTo(r.now + 60); ink.up(9, e[0], e[1]); r.runTo(r.now + 500)
        // 30: hold B 600 ms, two 60 dp diagonals at the empty place, lift after 1.3 s
        ink.down(1, hold[0], hold[1]); r.runTo(r.now + 600)
        r.drag(2, lin(e, doubleArrayOf(e[0] + 60, e[1] + 60)), 14); r.runTo(r.now + 150)
        r.drag(3, lin(doubleArrayOf(e[0] + 60, e[1]), doubleArrayOf(e[0], e[1] + 60)), 14); r.runTo(r.now + 1300)
        ink.up(1, hold[0], hold[1]); r.runTo(r.now + 500)
    }

    private fun check(r: Rig, what: String) {
        assertTrue("$what: no copy (${r.calls})", r.calls.none { it == "copy" })
        assertTrue("$what: both strokes reach Delete (${r.calls})", r.calls.contains("bodyWrite 2"))
        val x = r.ink.log.last()
        assertEquals("$what: ${r.ink.log.map { it.k + ":" + it.msg }}", "X", x.k)
        assertEquals("Sky B deleted", x.msg)
    }

    /** Zoomed close (ovl): B covers x 0..320, y 100..760 of a 411 dp wide view; the X goes at the right edge. */
    @Test fun closeZoomXIsDelete() { val r = Rig(0.0, 100.0, 320.0, 760.0); ovl(r, doubleArrayOf(330.0, 150.0)); check(r, "close") }

    /** Fitted (k7): B is small. */
    @Test fun farZoomXIsDelete() { val r = Rig(240.0, 400.0, 270.0, 440.0); ovl(r, doubleArrayOf(321.0, 150.0)); check(r, "far") }
}
