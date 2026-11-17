package com.solidsketchapp.app

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RevolveRulesTest {
    @Test fun boltThreadNote() {  // owner: angle -12348, height -60 → 34.3 turns, pitch 1.749
        assertEquals("Right-hand Thread · 34.3 turns · pitch 1.749 mm", RevolveRules.note(-12348.0, -60.0))
        assertEquals("Left-hand Thread · 34.3 turns · pitch 1.749 mm", RevolveRules.note(12348.0, -60.0))
        assertNull(RevolveRules.note(360.0, 0.0))
    }

    @Test fun angleClampedOnlyWithoutHeight() {
        assertEquals(360.0, RevolveRules.clampAngle(400.0, 0.0), 0.0)
        assertEquals(-12348.0, RevolveRules.clampAngle(-12348.0, -60.0), 0.0)
    }

    @Test fun webNumbers() {
        assertEquals("34.3", RevolveRules.num(34.3))
        assertEquals("1.749", RevolveRules.num(60 / 34.3, 3))
        assertEquals("360", RevolveRules.num(360.0))
    }

    @Test fun axesOfTheFrontPlane() {  // Front: origin 0, u = X, v = Z, n = -Y: holds the X and Z axes
        val front = doubleArrayOf(0.0, 0.0, 0.0, 1.0, 0.0, 0.0, 0.0, 0.0, 1.0, 0.0, -1.0, 0.0)
        val ax = RevolveRules.axes(front)
        assertEquals(listOf("X axis", "Z axis"), ax.map { it.first })
        assertArrayEquals(doubleArrayOf(0.0, 0.0, 0.0, 1.0), ax[1].second, 1e-12)
        val off = front.copyOf().also { it[1] = 10.0 }   // an offset plane holds none
        assertEquals(0, RevolveRules.axes(off).size)
    }

    @Test fun planPutsTheProfileOnThePositiveSide() {
        val top = doubleArrayOf(0.0, 0.0, 0.0, 1.0, 0.0, 0.0, 0.0, 1.0, 0.0, 0.0, 0.0, 1.0)
        val sq = doubleArrayOf(-6.0, 0.0, -4.0, 0.0, -4.0, 10.0, -6.0, 10.0)  // left of the Y axis
        val pl = RevolveRules.plan(doubleArrayOf(0.0, 0.0, 0.0, 1.0), listOf(listOf(sq)), top) as RevolveRules.Plan
        assertArrayEquals(doubleArrayOf(6.0, 0.0, 4.0, 0.0, 4.0, 10.0, 6.0, 10.0), pl.loops[0][0], 1e-12)
        assertArrayEquals(doubleArrayOf(0.0, 1.0, 0.0), pl.frame.copyOfRange(9, 12), 1e-12)
        val across = doubleArrayOf(-1.0, 0.0, 1.0, 0.0, 1.0, 1.0)
        assertEquals("The shape crosses the line — keep it on one side of the axis",
            RevolveRules.plan(doubleArrayOf(0.0, 0.0, 0.0, 1.0), listOf(listOf(across)), top))
    }
}
