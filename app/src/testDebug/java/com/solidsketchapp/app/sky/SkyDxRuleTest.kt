package com.solidsketchapp.app.sky

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Owner 2026-11-30: Twist = a rotation round the body's section, any shape, any size; Follow path = a movement that does
 * not go round the section (SkyDxRule). The HTML's own strokes of videos 04 and 41 (tools/sky-golden/g_dx.py) and drawn
 * cases round a body standing at x 200 (axis on screen 200,600 -> 200,200).
 */
class SkyDxRuleTest {
    private val a0 = doubleArrayOf(200.0, 600.0)
    private val a1 = doubleArrayOf(200.0, 200.0)
    private fun xy(x: Double, y: Double) = doubleArrayOf(x, y)
    private fun loop(r: (Double) -> Double, n: Int = 72, a: Double = 0.4, dir: Int = 1) =
        (0..n).map { k -> val t = a + dir * 2 * PI * k / n; xy(200 + r(t) * cos(t), 300 + r(t) * sin(t)) }
    /** A finger tracing a regular m-gon of circumradius [r] round the section (straight edges, sharp corners). */
    private fun polygon(m: Int, r: Double, a: Double = 0.3): List<DoubleArray> {
        val v = (0..m).map { j -> xy(200 + r * cos(a + 2 * PI * j / m), 300 + r * sin(a + 2 * PI * j / m)) }
        return (0 until m).flatMap { j -> (0 until 8).map { t -> xy(v[j][0] + (v[j + 1][0] - v[j][0]) * t / 8, v[j][1] + (v[j + 1][1] - v[j][1]) * t / 8) } } + listOf(v[m])
    }
    private fun decide(st: List<DoubleArray>) = SkyDxRule.decide(a0, a1, st)

    private fun golden(): JSONObject {
        val f = listOf(File("../tests/sky/golden/dx_rule.json"), File("tests/sky/golden/dx_rule.json")).first { it.exists() }
        return JSONObject(f.readText())
    }
    private fun pts(a: JSONArray) = (0 until a.length()).map { a.getJSONArray(it).let { p -> xy(p.getDouble(0), p.getDouble(1)) } }
    private fun htmlCase(name: String): Int {
        val o = golden().getJSONObject(name)
        val ax = pts(o.getJSONArray("axis"))
        return SkyDxRule.decide(ax[0], ax[1], pts(o.getJSONArray("stroke")))
    }

    @Test fun video04TwistReadsAsTwist() = assertEquals(SkyDxRule.TWIST, htmlCase("twist04"))
    /** Video 41's path passes the held copy and sweeps about 90 degrees round it, but turns the other way: Follow path. */
    @Test fun video41PathReadsAsPath() = assertEquals(SkyDxRule.PATH, htmlCase("path41"))

    @Test fun circlingABigBodyIsTwist() = assertEquals(SkyDxRule.TWIST, decide(loop({ 275.0 })))
    @Test fun circlingASmallBodyIsTwist() = assertEquals(SkyDxRule.TWIST, decide(loop({ 40.0 })))
    @Test fun circlingTheOtherWayIsTwist() = assertEquals(SkyDxRule.TWIST, decide(loop({ 60.0 }, dir = -1)))
    @Test fun roundAHexagonIsTwist() {
        assertEquals(SkyDxRule.TWIST, decide(polygon(6, 120.0)))
        assertEquals(SkyDxRule.TWIST, decide(polygon(6, 120.0, 0.0)))  // starting at a corner
    }
    @Test fun roundAPentagonIsTwist() {
        assertEquals(SkyDxRule.TWIST, decide(polygon(5, 90.0)))
        assertEquals(SkyDxRule.TWIST, decide(polygon(5, 90.0, 0.0)))
    }
    @Test fun roundAnIrregularSectionIsTwist() {
        assertEquals(SkyDxRule.TWIST, decide(loop({ t -> 100 * (1 + 0.3 * sin(3 * t)) })))
        assertEquals(SkyDxRule.TWIST, decide(loop({ t -> 120 * (1 + 0.4 * sin(2 * t)) })))
    }
    @Test fun aStraightPathPastTheBodyIsPath() {
        assertEquals(SkyDxRule.PATH, decide((0..40).map { xy(10.0 * it, 650.0) }))  // below the bottom end
        assertEquals(SkyDxRule.PATH, decide((0..40).map { xy(10.0 * it, 420.0) }))  // right past the side
    }
    @Test fun aPathAlongTheBodyIsPath() = assertEquals(SkyDxRule.PATH, decide((0..44).map { xy(260.0, 650.0 - 10 * it) }))
    @Test fun aWavyPathPastTheBodyIsPath() = assertEquals(SkyDxRule.PATH, decide((0..40).map { xy(10.0 * it, 650 - 60 * sin(it / 5.0)) }))
    @Test fun tooShortIsUndecided() = assertEquals(SkyDxRule.UNDECIDED, decide(loop({ 100.0 }, n = 72).take(4)))
}
