package com.solidsketchapp.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.hypot

class SketchOpsTest {
    @Test fun arcThroughThreePoints() {
        // half circle r 10 about the origin, from (10,0) to (-10,0) through (0,10): 36 pieces (180° of 72 per turn)
        val s = SketchOps.arcSegs(doubleArrayOf(10.0, 0.0), doubleArrayOf(-10.0, 0.0), doubleArrayOf(0.0, 10.0))!!
        assertEquals(36, s.size)
        for (g in s) { assertEquals(10.0, hypot(g[0], g[1]), 1e-9); assertEquals(10.0, hypot(g[2], g[3]), 1e-9); assertTrue(g[1] >= -1e-9) }
        assertEquals(10.0, s.first()[0], 1e-12); assertEquals(-10.0, s.last()[2], 1e-12)
        // the other way round: through (0,-10) the arc goes below
        val t = SketchOps.arcSegs(doubleArrayOf(10.0, 0.0), doubleArrayOf(-10.0, 0.0), doubleArrayOf(0.0, -10.0))!!
        assertTrue(t.all { it[1] <= 1e-9 && it[3] <= 1e-9 })
        // a short arc still has 8 pieces; points in a line: none
        assertEquals(8, SketchOps.arcSegs(doubleArrayOf(10.0, 0.0), doubleArrayOf(9.99, 0.5), doubleArrayOf(9.999, 0.2))!!.size)
        assertNull(SketchOps.arcSegs(doubleArrayOf(0.0, 0.0), doubleArrayOf(2.0, 0.0), doubleArrayOf(1.0, 0.0)))
    }

    @Test fun trimBackToCrossings() {
        val lines = listOf(doubleArrayOf(0.0, 0.0, 10.0, 0.0), doubleArrayOf(3.0, -5.0, 3.0, 5.0), doubleArrayOf(7.0, -5.0, 7.0, 5.0))
        // the middle piece goes, both ends stay
        val mid = SketchOps.trimPieces(lines, 0, doubleArrayOf(5.0, 0.1))
        assertEquals(2, mid.size)
        assertEquals(3.0, mid[0][2], 1e-12); assertEquals(7.0, mid[1][0], 1e-12)
        // an end piece: one piece stays
        val end = SketchOps.trimPieces(lines, 0, doubleArrayOf(9.0, 0.0))
        assertEquals(1, end.size); assertEquals(0.0, end[0][0], 1e-12); assertEquals(7.0, end[0][2], 1e-12)
        // a line with no crossing goes entirely
        assertEquals(0, SketchOps.trimPieces(listOf(doubleArrayOf(0.0, 0.0, 1.0, 0.0)), 0, doubleArrayOf(0.5, 0.0)).size)
        // nearest line within the tolerance
        assertEquals(1, SketchOps.nearest(lines, doubleArrayOf(3.2, 2.0), 0.5))
        assertEquals(-1, SketchOps.nearest(lines, doubleArrayOf(5.0, 3.0), 0.5))
    }
}

class SketchOpsChainTest {
    @Test fun chainThroughJoinedLines() {
        // an L of two lines, a separate line, and a closed triangle
        val segs = listOf(doubleArrayOf(0.0, 0.0, 10.0, 0.0), doubleArrayOf(10.0, 0.0, 10.0, 5.0), doubleArrayOf(20.0, 0.0, 30.0, 0.0),
            doubleArrayOf(0.0, 20.0, 5.0, 20.0), doubleArrayOf(5.0, 20.0, 0.0, 25.0), doubleArrayOf(0.0, 25.0, 0.0, 20.0))
        val l = SketchOps.chain(segs, 1)
        assertEquals(setOf(0, 1), l.used); assertEquals(3, l.pts.size); assertEquals(false, l.closed)
        assertEquals(0.0, l.pts[0][0], 0.0); assertEquals(5.0, l.pts[2][1], 0.0)
        assertEquals(setOf(2), SketchOps.chain(segs, 2).used)
        val t = SketchOps.chain(segs, 3)
        assertEquals(true, t.closed); assertEquals(3, t.pts.size); assertEquals(setOf(3, 4, 5), t.used)
    }
}

class SketchOpsSymmetryTest {
    @Test fun mirrorAndSymmetry() {
        val yAxis = doubleArrayOf(0.0, -10.0, 0.0, 10.0)
        val m = SketchOps.mirror(doubleArrayOf(2.0, 1.0, 5.0, 3.0), yAxis)
        assertEquals(-2.0, m[0], 1e-12); assertEquals(1.0, m[1], 1e-12); assertEquals(-5.0, m[2], 1e-12); assertEquals(3.0, m[3], 1e-12)
        // the target line's ends go to the nearer mirrored ends (here they swap)
        val to = SketchOps.symmetric(doubleArrayOf(2.0, 1.0, 5.0, 3.0), doubleArrayOf(-4.0, 3.5, -1.0, 0.0), yAxis)
        assertEquals(-5.0, to[0], 1e-12); assertEquals(3.0, to[1], 1e-12); assertEquals(-2.0, to[2], 1e-12); assertEquals(1.0, to[3], 1e-12)
        // a slanted axis: y = x mirrors (3, 0) to (0, 3)
        val p = SketchOps.mirPt(3.0, 0.0, doubleArrayOf(0.0, 0.0, 1.0, 1.0))
        assertEquals(0.0, p[0], 1e-12); assertEquals(3.0, p[1], 1e-12)
    }
}

class SketchOpsOffsetTest {
    private val sq = doubleArrayOf(0.0, 0.0, 10.0, 0.0, 10.0, 10.0, 0.0, 10.0)
    @Test fun offsetSquare() {
        assertEquals(144.0, SketchOps.area(SketchOps.offsetLoop(sq, 1.0)!!), 1e-9)
        assertEquals(36.0, SketchOps.area(SketchOps.offsetLoop(sq, -2.0)!!), 1e-9)
        // clockwise input gives the same result; too far inside leaves nothing
        val cw = doubleArrayOf(0.0, 0.0, 0.0, 10.0, 10.0, 10.0, 10.0, 0.0)
        assertEquals(144.0, SketchOps.area(SketchOps.offsetLoop(cw, 1.0)!!), 1e-9)
        assertNull(SketchOps.offsetLoop(sq, -5.0)); assertNull(SketchOps.offsetLoop(sq, -6.0))
    }
    @Test fun offsetCircleAndLShape() {
        // a 96-gon of r 10 offset by +1 is the 96-gon of apothem + 1
        val n = 96
        val c = DoubleArray(2 * n) { if (it % 2 == 0) 10 * Math.cos(2 * Math.PI * (it / 2) / n) else 10 * Math.sin(2 * Math.PI * (it / 2) / n) }
        val ap = 10 * Math.cos(Math.PI / n)
        val area = { a: Double -> n * a * a * Math.tan(Math.PI / n) }
        assertEquals(area(ap + 1), SketchOps.area(SketchOps.offsetLoop(c, 1.0)!!), 1e-6)
        // an L (20x20 minus a 10x10 corner) offset -1 inside: 18x18 minus 10x10... = 324 - 100 = 224? the inner corner moves too:
        val l = doubleArrayOf(0.0, 0.0, 20.0, 0.0, 20.0, 10.0, 10.0, 10.0, 10.0, 20.0, 0.0, 20.0)
        assertEquals(18.0 * 8 + 8.0 * 10, SketchOps.area(SketchOps.offsetLoop(l, -1.0)!!), 1e-9)
    }
    @Test fun curveThroughTaps() {
        // 16 taps on a circle of 100: passes through every tap, 4 pieces a span, within 0.06 mm of the circle (0.055 half way between two taps)
        val t = List(16) { doubleArrayOf(100 * Math.cos(it * Math.PI / 8), 100 * Math.sin(it * Math.PI / 8)) }
        val c = SketchOps.curve(t, emptySet(), true)
        assertEquals(64, c.size)
        for (i in t.indices) assertEquals(0.0, Math.hypot(c[4 * i][0] - t[i][0], c[4 * i][1] - t[i][1]), 1e-9)
        for (q in c) assertEquals(100.0, Math.hypot(q[0], q[1]), 0.06)
        // two sharp taps in a row give one straight line; an open curve ends on its last tap
        val sq4 = listOf(doubleArrayOf(0.0, 0.0), doubleArrayOf(10.0, 0.0), doubleArrayOf(10.0, 10.0), doubleArrayOf(0.0, 10.0))
        assertEquals(4, SketchOps.curve(sq4, setOf(0, 1, 2, 3), true).size)
        val open = SketchOps.curve(sq4, emptySet(), false)
        assertEquals(13, open.size)
        assertEquals(10.0, open.last()[1], 1e-12)
        assertEquals(4 + 4 + 1 + 4, SketchOps.curve(sq4, setOf(2, 3), true).size)
    }
    @Test fun insidePoint() {  // an L: the point lies in it whichever way round it is drawn, never in the notch
        val l = listOf(0.0 to 0.0, 20.0 to 0.0, 20.0 to 4.0, 4.0 to 4.0, 4.0 to 20.0, 0.0 to 20.0).map { doubleArrayOf(it.first, it.second) }
        for (c in listOf(l, l.reversed())) {
            val p = SketchOps.inside(c)!!
            assertTrue(p[0] > 0 && p[1] > 0 && p[0] < 20 && p[1] < 20 && (p[0] < 4 || p[1] < 4))
        }
        assertEquals(null, SketchOps.inside(l.take(2)))
    }
    @Test fun paperSize() {
        assertEquals(420.0, RefImageRules.paperMm(1191), 0.0)
        assertEquals(297.0, RefImageRules.paperMm(842), 0.0)
    }
}
