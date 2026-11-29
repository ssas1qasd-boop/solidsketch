package com.solidsketchapp.app.sky

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * M10 K1: the touch layer replays the prototype's own pointer sequences (tests/sky/golden/traces, from
 * tools/sky-golden/g_traces.py) on a virtual clock: held anchor 250 ms, writer strokes, read 1 s after the last stroke
 * or when the anchor lifts; the letter is the HTML's; the two-letter rules (P then L, M then V) hold.
 */
class SkyInkTest {
    private class Clock {
        var now = 0L
        val jobs = sortedMapOf<Long, MutableList<Pair<Any, () -> Unit>>>()
        fun later(ms: Long, r: () -> Unit): Any { val h = Any(); jobs.getOrPut(now + ms) { mutableListOf() }.add(h to r); return h }
        fun cancel(h: Any?) { for (l in jobs.values) l.removeAll { it.first === h } }
        fun runTo(t: Long) {
            while (true) {
                val k = jobs.keys.firstOrNull { it <= t && jobs[it]!!.isNotEmpty() } ?: break
                now = k; val j = jobs[k]!!.removeAt(0); j.second()
            }
            now = t
        }
    }

    private fun setup(clock: Clock): Pair<SkyInk, SkyCommands> {
        lateinit var ink: SkyInk
        val cmd = SkyCommands(object : SkyCommands.Actions {
            override fun later(ms: Long, r: () -> Unit) = clock.later(ms, r)
            override fun cancel(handle: Any?) = clock.cancel(handle)
            override fun writing() = ink.wr != null || ink.fingers.isNotEmpty()
            override fun flash(k: String, msg: String) = ink.show(k, msg, 0.0, 0.0)
            override fun undo() = "Undo"
            override fun fit() = "Fit"
            override fun topView() = "Top view"
            override fun help() = "Help"
            override fun notYet(k: String) = "notYet:$k"
            override fun nextAxis() = "Axis"
            override fun reset() = "Reset"
            override fun stl() = "STL"
        })
        ink = SkyInk(object : SkyInk.Host {
            override fun emptyAt(x: Double, y: Double) = true
            override fun later(ms: Long, r: () -> Unit) = clock.later(ms, r)
            override fun cancel(handle: Any?) = clock.cancel(handle)
            override fun now() = clock.now
            override fun takeOver() {}
            override fun redraw() {}
            override fun command(k: String) = cmd.run(k)
        })
        return ink to cmd
    }

    private fun dir() = listOf(File("../tests/sky/golden/traces"), File("tests/sky/golden/traces")).first { it.exists() }

    private fun replay(f: File, clock: Clock, ink: SkyInk): JSONObject {
        val o = JSONObject(f.readText()); val ev = o.getJSONArray("events")
        for (i in 0 until ev.length()) {
            val e = ev.getJSONObject(i)
            clock.runTo(e.getLong("t"))
            val id = e.getInt("id"); val x = e.getDouble("x"); val y = e.getDouble("y")
            when (e.getString("type")) { "down" -> ink.down(id, x, y); "move" -> ink.move(id, x, y); "up" -> ink.up(id) }
        }
        clock.runTo(clock.now + 3000)
        return o
    }

    @Test fun everyLetterTraceReadsLikeTheHtml() {
        val files = dir().listFiles { f -> f.name.endsWith(".json") && !f.name.startsWith("replay") }!!.sortedBy { it.name }
        assertEquals(26, files.size)
        val bad = mutableListOf<String>()
        for (f in files) {
            val clock = Clock(); val (ink, _) = setup(clock)
            val o = replay(f, clock, ink)
            val html = o.optString("html"); val got = ink.log.firstOrNull()?.k
            // P and Z also flash their delayed command (STL, Reset)
            if (got != html || ink.log.size != (if (html == "P" || html == "Z") 2 else 1)) bad.add("${f.name}: html=$html native=${ink.log.map { it.k }}")
        }
        assertTrue(bad.joinToString("\n"), bad.isEmpty())
    }

    @Test fun twoLetterRulesInOneReplay() {
        val clock = Clock(); val (ink, _) = setup(clock)
        replay(File(dir(), "replay_k1.json"), clock, ink)
        val seen = ink.log.map { "${it.k}=${it.msg}" }
        println("SKY replay_k1: $seen")
        assertEquals(listOf("H", "H", "T", "F", "R", "Ex", "P", "L", "M", "V", "Q"), ink.log.map { it.k })
        assertEquals("notYet:PL", ink.log[7].msg)  // P then L = Polyline, no STL
        assertTrue(ink.log.none { it.k == "P" && it.msg == "STL" })
        assertEquals("notYet:MV", ink.log[9].msg)  // M then V = Move
    }

    @Test fun pAloneIsStlAfterTwoSeconds() {
        val clock = Clock(); val (ink, cmd) = setup(clock)
        cmd.run("P"); clock.runTo(1999); assertTrue(ink.log.isEmpty())
        clock.runTo(2001); assertEquals("STL", ink.log.single().msg)
    }

    @Test fun aMovedOrShortHoldIsNoAnchor() {
        val clock = Clock(); val (ink, _) = setup(clock)
        ink.down(1, 50.0, 50.0); clock.runTo(200)
        assertEquals(false, ink.down(2, 120.0, 50.0))  // held 200 ms only: the second finger is the editor's (pinch)
        ink.up(2); ink.up(1)
        ink.down(3, 50.0, 50.0); ink.move(3, 70.0, 50.0); clock.runTo(1000)
        assertEquals(null, ink.anchor())  // moved 20 px: an orbit, not an anchor
    }
}
