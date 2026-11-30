package com.solidsketchapp.app.sky

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * M10 K5 (agent A): the body-command routing of SkyInk on a fake column (x 180..230, y 200..600) with a virtual clock:
 * two / three finger quick taps = Undo / Redo (HTML block 4: under 320 ms, under 14 px), three fingers swiping on empty
 * space = Array, a quick swipe across the body = Slice (and not when slow), the tools Copy / Mirror / Polar / Measure.
 */
class SkyK5Test {
    private val calls = mutableListOf<String>()
    private var now = 0L
    private val jobs = mutableListOf<Pair<Long, () -> Unit>>()
    private fun runTo(t: Long) { now = t; while (true) { val j = jobs.firstOrNull { it.first <= t } ?: break; jobs.remove(j); j.second() } }
    private val ink = SkyInk(object : SkyInk.Host {
        override fun emptyAt(x: Double, y: Double) = !(x in 180.0..230.0 && y in 195.0..605.0)
        override fun later(ms: Long, r: () -> Unit): Any { val j = (now + ms) to r; jobs.add(j); return j }
        override fun cancel(handle: Any?) { jobs.remove(handle) }
        override fun now() = now
        override fun takeOver() {}
        override fun redraw() {}
        override fun command(k: String) = k
        override fun holdAt(x: Double, y: Double): Any? = if (emptyAt(x, y)) null else Any()
        override fun undoTap(): String { calls.add("undo"); return "Undo" }
        override fun redoTap(): String { calls.add("redo"); return "Redo" }
        override fun arrayMove(dx: Double, dy: Double) { calls.add("arrayMove") }
        override fun arrayEnd(moved: Boolean): String? { calls.add("arrayEnd $moved"); return if (moved) "Array" else null }
        override fun slice(sx: Double, sy: Double, x: Double, y: Double): String? { calls.add("slice"); return "Sliced" }
        override fun copyBegin(x: Double, y: Double): Boolean { calls.add("copy"); return true }
        override fun copyMove(x: Double, y: Double) { calls.add("copyMove") }
        override fun copyEnd() { calls.add("copyEnd") }
        override fun lineBegin(x: Double, y: Double): Boolean { calls.add("line"); return true }
        override fun mirrorEnd(): String { calls.add("mirror"); return "Mirrored" }
        override fun polarCentre(x: Double, y: Double): Boolean { calls.add("centre"); return true }
        override fun polarSweep(x: Double, y: Double) { calls.add("sweep") }
        override fun polarEnd(): String? { calls.add("polarEnd"); return "Polar" }
        override fun measureTap(x: Double, y: Double): String? { calls.add("tap"); return "t" }
        override fun measureDone() = calls.count { it == "tap" } >= 2
    })

    @Test fun twoFingerTapUndoThreeRedo() {
        ink.down(1, 100.0, 700.0); ink.down(2, 260.0, 700.0); now = 90; ink.up(1); ink.up(2); runTo(200)
        assertEquals(listOf("undo"), calls)
        now = 1000; ink.down(3, 110.0, 700.0); ink.down(4, 200.0, 720.0); ink.down(5, 290.0, 700.0); now = 1090
        ink.up(3); ink.up(4); ink.up(5); runTo(1300)
        assertEquals(listOf("undo", "arrayEnd false", "redo"), calls)
        // a slow two-finger touch is no tap
        now = 3000; ink.down(6, 100.0, 700.0); ink.down(7, 260.0, 700.0); now = 3500; ink.up(6); ink.up(7); runTo(3700)
        assertEquals(3, calls.size)
    }

    @Test fun threeFingerSwipeIsArray() {
        ink.down(1, 60.0, 680.0); ink.down(2, 100.0, 700.0); ink.down(3, 140.0, 690.0); now = 150
        for (k in 1..30) { now += 25; ink.move(1, 60.0 + 200.0 * k / 30, 680.0 - 40.0 * k / 30); ink.move(2, 100.0 + 200.0 * k / 30, 700.0 - 40.0 * k / 30); ink.move(3, 140.0 + 200.0 * k / 30, 690.0 - 40.0 * k / 30) }
        ink.up(1); ink.up(2); ink.up(3); runTo(now + 200)
        assertTrue(calls.contains("arrayMove"))
        assertEquals(1, calls.count { it == "arrayEnd true" })
        assertTrue("no redo after a swipe", calls.none { it == "redo" })
    }

    @Test fun quickSwipeSlices() {
        ink.down(1, 75.0, 430.0); for (k in 1..4) { now += 10; ink.move(1, 75.0 + 65 * k, 430.0 - 15 * k) }; ink.up(1)
        assertEquals(listOf("slice"), calls)
        calls.clear(); now = 5000
        ink.down(2, 75.0, 430.0); for (k in 1..4) { now += 200; ink.move(2, 75.0 + 65 * k, 430.0 - 15 * k) }; ink.up(2)
        assertTrue("a slow drag is an orbit", calls.isEmpty())
    }

    @Test fun tools() {
        ink.tool = "copy"; ink.down(1, 205.0, 400.0); ink.move(1, 260.0, 420.0); now = 500; ink.up(1)
        assertEquals(listOf("copy", "copyMove", "copyEnd"), calls); assertEquals(null, ink.tool)
        calls.clear(); now = 2000
        ink.tool = "mirror"; ink.down(2, 280.0, 650.0); ink.move(2, 250.0, 560.0); now = 2600; ink.up(2)
        assertEquals(listOf("line", "mirror"), calls)
        calls.clear(); now = 4000
        ink.tool = "polar"; ink.down(3, 250.0, 650.0); now = 4400; ink.down(4, 350.0, 650.0); ink.move(4, 250.0, 750.0); now = 5000; ink.up(4); ink.up(3)
        assertEquals(listOf("centre", "sweep", "polarEnd"), calls); assertEquals(null, ink.tool)
        calls.clear(); now = 7000
        ink.tool = "measure"; ink.down(5, 110.0, 620.0); now = 7090; ink.up(5); now = 8000; ink.down(6, 320.0, 560.0); now = 8090; ink.up(6)
        assertEquals(listOf("tap", "tap"), calls); assertEquals(null, ink.tool)
    }
}
