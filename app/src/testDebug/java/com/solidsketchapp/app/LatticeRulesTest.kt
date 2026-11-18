package com.solidsketchapp.app

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LatticeRulesTest {
    private val cube = doubleArrayOf(0.0, 0.0, 0.0, 10.0, 10.0, 10.0)

    @Test fun boxLatticeRoundTheBody() {
        val l = LatticeRules.box(cube, 4, 4, 4)
        assertEquals(64, l.count)
        val m = 0.02 * Math.sqrt(300.0)
        assertArrayEquals(doubleArrayOf(-m, -m, -m), l.rest.copyOfRange(0, 3), 1e-12)
        assertArrayEquals(doubleArrayOf(10 + m, 10 + m, 10 + m), l.rest.copyOfRange(3 * 63, 3 * 64), 1e-12)
        assertEquals(3 * 4 * 4 * 3, l.lines().size)  // 3 lines a row, 16 rows, 3 directions
    }

    @Test fun cylinderOnTheRoundAxis() {
        val tall = doubleArrayOf(-5.0, -5.0, 0.0, 5.0, 5.0, 20.0)
        assertEquals(2, LatticeRules.cylinderAxis(tall))
        val lying = doubleArrayOf(0.0, -5.0, -5.0, 30.0, 5.0, 5.0)
        assertEquals(0, LatticeRules.cylinderAxis(lying))
        val l = LatticeRules.cylinder(tall, 8, 4)
        assertEquals(2 * 8 * 4, l.count)
        val rim = l.rest.copyOfRange(3 * 1, 3 * 2)  // ring 1, point 0, level 0: on the rim along X
        assertEquals(Math.hypot(10.0, 10.0) / 2 + 0.02 * Math.sqrt(600.0), Math.hypot(rim[0], rim[1]), 1e-9)
    }

    @Test fun customSizes() {
        assertArrayEquals(intArrayOf(5, 5, 5), LatticeRules.parseSize("5"))
        assertArrayEquals(intArrayOf(5, 4, 3), LatticeRules.parseSize("5 x 4 x 3"))
        assertNull(LatticeRules.parseSize("1"))
        assertNull(LatticeRules.parseSize("9"))
        assertNull(LatticeRules.parseSize("2 3"))
    }

    @Test fun pickTapFrameAndMove() {
        val screen = doubleArrayOf(10.0, 10.0, 50.0, 50.0, 100.0, 10.0, Double.NaN, Double.NaN)
        assertEquals(1, LatticeRules.nearest(screen, 55.0, 45.0, 24.0))
        assertEquals(-1, LatticeRules.nearest(screen, 300.0, 300.0, 24.0))
        assertEquals(listOf(0, 1), LatticeRules.inRect(screen, 0.0, 0.0, 60.0, 60.0))
        val pts = doubleArrayOf(0.0, 0.0, 0.0, 2.0, 0.0, 0.0, 9.0, 9.0, 9.0)
        val t = doubleArrayOf(1.0, 0.0, 0.0, 0.0, 0.0, 1.0, 0.0, 0.0, 0.0, 0.0, 1.0, 0.0, 0.0, 0.0, 5.0, 1.0)  // up 5
        assertArrayEquals(doubleArrayOf(0.0, 0.0, 5.0, 2.0, 0.0, 5.0, 9.0, 9.0, 9.0), LatticeRules.transform(pts, listOf(0, 1), t), 1e-12)
        assertArrayEquals(doubleArrayOf(-1.0, 0.0, 0.0, 3.0, 0.0, 0.0, 9.0, 9.0, 9.0), LatticeRules.scale(pts, listOf(0, 1), 2.0), 1e-12)
        assertArrayEquals(doubleArrayOf(-1.0, 0.0, 0.0, 3.0, 0.0, 0.0, 9.0, 9.0, 9.0), LatticeRules.scaleAxes(pts, listOf(0, 1), 2.0, 5.0, 5.0), 1e-12)
        // Y only: two points 4 apart in Y and 2 in X, Y x 1.5 → 6 apart in Y, X unchanged
        assertArrayEquals(doubleArrayOf(0.0, -3.0, 1.0, 2.0, 3.0, 1.0),
            LatticeRules.scaleAxes(doubleArrayOf(0.0, -2.0, 1.0, 2.0, 2.0, 1.0), listOf(0, 1), 1.0, 1.5, 1.0), 1e-12)
        assertEquals("Lattice deform · 2 of 64 points · drag the gizmo to move or turn them", LatticeRules.hint(2, 64, false))
    }
}
