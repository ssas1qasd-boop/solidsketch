package com.solidsketchapp.app

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class ClayRulesTest {
    /** A box of 2 x 2 x 2 faces a side, 20 x 20 x 20 round the origin (as sscore ss_clay_make builds one). */
    private fun box(): ClayRules.Cage {
        val id = HashMap<List<Int>, Int>(); val pts = ArrayList<Double>(); val fs = ArrayList<List<Int>>()
        fun at(i: Int, j: Int, k: Int) = id.getOrPut(listOf(i, j, k)) { pts += listOf(i * 10.0 - 10, j * 10.0 - 10, k * 10.0 - 10); id.size }
        for (a in 0..1) for (b in 0..1) {
            fs += listOf(at(a, b, 0), at(a, b + 1, 0), at(a + 1, b + 1, 0), at(a + 1, b, 0)); fs += listOf(at(a, b, 2), at(a + 1, b, 2), at(a + 1, b + 1, 2), at(a, b + 1, 2))
            fs += listOf(at(a, 0, b), at(a + 1, 0, b), at(a + 1, 0, b + 1), at(a, 0, b + 1)); fs += listOf(at(a, 2, b), at(a, 2, b + 1), at(a + 1, 2, b + 1), at(a + 1, 2, b))
            fs += listOf(at(0, a, b), at(0, a, b + 1), at(0, a + 1, b + 1), at(0, a + 1, b)); fs += listOf(at(2, a, b), at(2, a + 1, b), at(2, a + 1, b + 1), at(2, a, b + 1))
        }
        return ClayRules.Cage((listOf(id.size.toDouble(), fs.size.toDouble(), 0.0) + pts + fs.flatMap { f -> listOf(4.0) + f.map { it.toDouble() } }).toDoubleArray())
    }
    private fun ClayRules.Cage.find(x: Double, y: Double, z: Double) = (0 until nv).first { abs(x(it, 0) - x) + abs(x(it, 1) - y) + abs(x(it, 2) - z) < 1e-9 }

    @Test fun topology() {
        val c = box()
        assertEquals(26, c.nv); assertEquals(24, c.nf); assertEquals(48, c.edges.size)
        assertTrue(c.edgeFaces.all { it[0] >= 0 && it[1] >= 0 })
        // round the middle of the box: the edge from (0, -10, 0) along x on the front goes round all four sides
        val e = c.edge(c.find(0.0, -10.0, 0.0), c.find(10.0, -10.0, 0.0))!!
        assertEquals(8, ClayRules.loop(c, e).size)
        assertTrue(ClayRules.loop(c, e).all { abs(c.x(c.edges[it][0], 2)) < 1e-9 && abs(c.x(c.edges[it][1], 2)) < 1e-9 })
        assertEquals(8, ClayRules.ring(c, e).size)
        assertTrue("points up", c.pointNormals[c.find(0.0, 0.0, 10.0)][2] > 0.99)
    }

    @Test fun pickModes() {
        val c = box()
        val top = (0 until c.nf).filter { f -> c.faces[f].all { c.x(it, 2) == 10.0 } }
        assertEquals(4, top.size)
        assertEquals(9, ClayRules.pointsOf(c, ClayRules.FACES, top).size)
        assertEquals(top.toSet(), ClayRules.convert(c, ClayRules.POINTS, ClayRules.pointsOf(c, ClayRules.FACES, top), ClayRules.FACES))
        assertEquals(12, ClayRules.convert(c, ClayRules.FACES, top, ClayRules.EDGES).size)
        assertEquals(12, ClayRules.grow(c, ClayRules.FACES, top).size)
    }

    @Test fun softSelection() {
        val c = box(); val p = c.find(0.0, 0.0, 10.0)
        val w = ClayRules.weights(c, listOf(p), 20.0, false)
        assertEquals(1.0, w[p], 0.0)
        assertEquals("half way", 0.5, w[c.find(10.0, 0.0, 10.0)], 1e-12)
        assertEquals("the far side stays", 0.0, w[c.find(0.0, 0.0, -10.0)], 0.0)
        assertEquals("no soft selection", 1.0, ClayRules.weights(c, listOf(p), 0.0, false).sum(), 0.0)
    }

    @Test fun bothSides() {
        val c = box(); val t = ClayRules.twins(c, 1, 0.0)
        val a = c.find(10.0, 10.0, 10.0); val b = c.find(10.0, -10.0, 10.0); val m = c.find(10.0, 0.0, 10.0)
        assertEquals(b, t[a]); assertEquals(m, t[m])
        fun w(vararg p: Int) = DoubleArray(c.nv).also { for (q in p) it[q] = 1.0 }
        val up = { q: DoubleArray -> doubleArrayOf(q[0] + 1, q[1] + 3, q[2]) }
        var r = ClayRules.moved(c, w(a), t, 1, 0.0, up)
        assertArrayEquals(doubleArrayOf(11.0, 13.0, 10.0), r.copyOfRange(3 * a, 3 * a + 3), 1e-12)
        assertArrayEquals(doubleArrayOf(11.0, -13.0, 10.0), r.copyOfRange(3 * b, 3 * b + 3), 1e-12)
        r = ClayRules.moved(c, w(b), t, 1, 0.0, up)
        assertArrayEquals("the picked one leads", doubleArrayOf(11.0, 7.0, 10.0), r.copyOfRange(3 * a, 3 * a + 3), 1e-12)
        r = ClayRules.moved(c, w(a, b, m), t, 1, 0.0, up)
        assertArrayEquals("both picked: the + side leads", doubleArrayOf(11.0, -13.0, 10.0), r.copyOfRange(3 * b, 3 * b + 3), 1e-12)
        assertArrayEquals("the middle stays in the middle", doubleArrayOf(11.0, 0.0, 10.0), r.copyOfRange(3 * m, 3 * m + 3), 1e-12)
        val f = (0 until c.nf).first { q -> c.faces[q].all { c.x(it, 1) == 10.0 } }
        assertEquals(2, ClayRules.withTwins(c, ClayRules.FACES, listOf(f), t).size)
    }

    @Test fun scaleAndScreen() {
        val c = box()
        val r = ClayRules.moved(c, DoubleArray(c.nv) { 1.0 }, null, 1, 0.0, ClayRules.scaling(ClayRules.centre(c, (0 until c.nv).toList()), doubleArrayOf(2.0, 1.0, 0.5)))
        assertArrayEquals(doubleArrayOf(-20.0, -10.0, -5.0, 20.0, 10.0, 5.0), c.withPoints(r).bounds, 1e-12)
        assertEquals(5.0, ClayRules.lineDistance(5.0, 5.0, 0.0, 0.0, 10.0, 0.0), 1e-12)
        assertTrue(ClayRules.inside(5.0, 5.0, doubleArrayOf(0.0, 0.0, 10.0, 0.0, 10.0, 10.0, 0.0, 10.0)))
        assertTrue(!ClayRules.inside(15.0, 5.0, doubleArrayOf(0.0, 0.0, 10.0, 0.0, 10.0, 10.0, 0.0, 10.0)))
    }

    @Test fun partOfABody() {
        // one big square 100 x 100 at z 0 facing up, seen from above: a frame inside it finds that part
        val n = floatArrayOf(0f, 0f, 1f)
        fun q(x: Float, y: Float) = floatArrayOf(x, y, 0f) + n
        val tris = q(0f, 0f) + q(100f, 0f) + q(100f, 100f) + q(0f, 0f) + q(100f, 100f) + q(0f, 100f)
        val top = { p: DoubleArray -> doubleArrayOf(p[0], p[1]) as DoubleArray? }
        val eye = { _: DoubleArray -> doubleArrayOf(0.0, 0.0, 1.0) }
        val b = ClayRules.partBox(tris, top, eye, doubleArrayOf(30.0, 20.0, 60.0, 50.0), true, null)!!
        assertEquals(30.0, b[0], 3.0); assertEquals(60.0, b[3], 3.0); assertEquals(20.0, b[1], 3.0); assertEquals(50.0, b[4], 3.0)
        assertTrue("some depth", b[5] - b[2] > 1)
        assertNull(ClayRules.partBox(tris, top, eye, doubleArrayOf(130.0, 20.0, 160.0, 50.0), true, null))
        assertNull("from below", ClayRules.partBox(tris, top, { doubleArrayOf(0.0, 0.0, -1.0) }, doubleArrayOf(30.0, 20.0, 60.0, 50.0), true, null))
        assertEquals(0b000001, ClayRules.openSides(doubleArrayOf(0.0, 2.0, 2.0, 5.0, 5.0, 5.0), doubleArrayOf(0.0, 0.0, 0.0, 10.0, 10.0, 10.0)))
    }

    /** A drawing of a square, 4 pixels thick lines, middle lines at 100 and 300 of 400 pixels. */
    private fun square(): Ink {
        val px = IntArray(400 * 400) { -1 }
        for (y in 0 until 400) for (x in 0 until 400) {
            val h = (y in 98..101 || y in 298..301) && x in 98..301
            val v = (x in 98..101 || x in 298..301) && y in 98..301
            if (h || v) px[y * 400 + x] = 0xff000000.toInt()
        }
        return Ink.of(px, 400, 400)
    }

    @Test fun snapFindsTheMiddleOfTheNearestLine() {
        val ink = square()
        // 40 mm wide, middle at (5, 0): 10 pixels a mm; the square runs -5..15 across, -10..10 up
        val a = SnapRules.target(ink, 40.0, 5.0, 0.0, 17.0, 3.0, 5.0)!!
        assertEquals(15.0, a[0], 0.06); assertEquals(3.0, a[1], 0.06)
        val b = SnapRules.target(ink, 40.0, 5.0, 0.0, 2.0, -8.5, 5.0)!!
        assertEquals(2.0, b[0], 0.06); assertEquals(-10.0, b[1], 0.06)
        assertNull(SnapRules.target(ink, 40.0, 5.0, 0.0, 5.0, 0.0, 5.0))
        val far = SnapRules.target(ink, 40.0, 5.0, 0.0, 0.0, 0.0, 6.0)!!
        assertEquals(-5.0, far[0], 0.06)
    }

    @Test fun relaxEvensTheLinesAndKeepsTheFlat() {
        val c = box()
        val p = c.points(); val i = (0 until c.nv).first { q -> (0..2).count { c.x(q, it) == c.bounds[it] || c.x(q, it) == c.bounds[3 + it] } == 1 }
        val out = (0..2).first { c.x(i, it) == c.bounds[it] || c.x(i, it) == c.bounds[3 + it] }
        val along = (out + 1) % 3
        p[3 * i + along] += 1.0
        val r = SnapRules.relax(c.withPoints(p), listOf(i), 8)
        assertEquals(c.x(i, along), r[3 * i + along], 0.01)
        assertEquals(c.x(i, out), r[3 * i + out], 1e-9)
    }

    @Test fun rungsSpreadAndSlideAsConnectDoes() {
        assertArrayEquals(doubleArrayOf(1 / 3.0, 2 / 3.0), ClayRules.rungs(2, 0.0, 0.0), 1e-12)
        val far = ClayRules.rungs(2, 57.0, 0.0)  // close to both ends, the same on both sides
        assertTrue(far[0] < 0.17 && far[0] > 0); assertEquals(1.0, far[0] + far[1], 1e-12)
        val near = ClayRules.rungs(3, -90.0, 0.0)
        assertTrue(near[2] - near[0] < 0.06); assertEquals(0.5, near[1], 1e-12)
        assertEquals(0.5, ClayRules.rungs(1, 80.0, 0.0)[0], 1e-12)
        val up = ClayRules.rungs(1, 0.0, 90.0)[0]
        assertEquals(0.95, up, 1e-12)
        for (p in listOf(-99.0, 0.0, 99.0)) for (s in listOf(-99.0, 0.0, 99.0)) ClayRules.rungs(5, p, s).let { r -> assertTrue(r.all { it > 0 && it < 1 }); assertTrue((1 until 5).all { r[it] > r[it - 1] }) }
    }

    @Test fun aCylinderIsTypedAsSidesAndRings() {
        assertArrayEquals(intArrayOf(24, 3), ClayRules.sidesRings("24"))
        assertArrayEquals(intArrayOf(96, 20), ClayRules.sidesRings("96 x 20"))
        assertNull(ClayRules.sidesRings("2")); assertNull(ClayRules.sidesRings("24 x ")); assertNull(ClayRules.sidesRings("a"))
    }
}
