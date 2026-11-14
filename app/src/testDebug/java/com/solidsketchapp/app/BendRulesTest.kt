package com.solidsketchapp.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Owner 6.6h: the Bend tool's rules as the agreed concept has them, on the owner's bar 2 x 2 x 16 mm. */
class BendRulesTest {
    private fun bar() = BendRules.State(16.0, doubleArrayOf(1.0, 1.0, 1.0, 1.0))

    @Test
    fun startsAsTheConcept() {
        val s = bar()
        assertEquals(7.0, s.start, 0.0)
        assertEquals(3.0, s.r, 0.0)
        assertEquals(90.0, s.phi, 0.0)
        assertEquals(BendRules.UP, s.side)
        assertTrue(s.valid)
        assertEquals("Bend 90° · R 3.0 · arc 4.71 · length 16.0 mm", s.status())
        assertEquals("90° · arc 4.71 mm", s.angleTag())
        assertEquals("R 3.0 mm", s.rTag())
        assertEquals("start 7.0 mm", s.startTag())
        assertEquals(4.29, s.leg, 0.005)
        assertTrue(s.note().startsWith("The length stays 16.0 mm: held 7.0 + arc 4.71 + free leg 4.29 mm."))
        assertTrue(s.note().endsWith("the 2.0 × 2.0 section does not change."))
    }

    @Test
    fun radiusBelowHalfTheThicknessIsRefused() {
        val s = bar()
        s.typeR(0.6)
        assertFalse(s.valid)
        assertEquals("invalid · R < half thickness", s.angleTag())
        assertEquals("Operation refused · R must be over 1.0 mm", s.status())
        assertTrue(s.note().startsWith("The radius is smaller than half the body's thickness (1.0 mm)"))
        s.typeR(1.05)
        assertFalse("0.05 mm to spare, as the concept", s.valid)
        s.typeR(1.1)
        assertTrue(s.valid)
    }

    @Test
    fun theAngleStopsWhereTheFreePartIsUsedUp() {
        val s = bar()
        s.typeAngle(400.0)
        assertEquals(171.0, s.phi, 0.0)  // floor((16 - 7) / 3 rad) = 171 degrees
        assertTrue(s.note().startsWith("Max angle here 171°: the free part is used up. "))
        s.typeR(10.0)
        assertEquals(51.0, s.phi, 0.0)   // a bigger R: (16 - 7) / 10 rad = 51.6 degrees
        s.typeR(1.5)
        s.typeAngle(400.0)
        assertEquals(180.0, s.phi, 0.0)  // never past 180
        assertFalse(s.atMax)
    }

    @Test
    fun dragsAsTheConcept() {
        val s = bar()
        // the finger round the centre (7, 3): straight ahead of it = 90, below it = 0, behind = 171 at most
        s.angleFrom(12.0, 3.0); assertEquals(90.0, s.phi, 0.0)
        s.angleFrom(7.0, -2.0); assertEquals(0.0, s.phi, 0.0)
        s.angleFrom(9.0, 5.0); assertEquals(135.0, s.phi, 0.0)
        s.angleFrom(2.0, 3.5); assertEquals(171.0, s.phi, 0.0)
        // the centre: R in 0.1 mm steps; past the axis the bend flips to the other side
        s.dragR(4.26); assertEquals(4.3, s.r, 0.0); assertEquals(BendRules.UP, s.side)
        s.dragR(-2.5); assertEquals(2.5, s.r, 0.0); assertEquals(BendRules.DOWN, s.side)
        s.dragR(0.04); assertEquals(0.2, s.r, 0.0)
        // the start arrows: 0.1 mm steps, from 0.5 mm to 1 mm before the end
        s.dragStart(9.34); assertEquals(9.3, s.start, 0.0)
        s.dragStart(-3.0); assertEquals(0.5, s.start, 0.0)
        s.dragStart(40.0); assertEquals(15.0, s.start, 0.0)
    }

    @Test
    fun sidesKeepTheirOwnThickness() {
        // a flat bar 4 wide (left / right) and 2 thick (up / down)
        val s = BendRules.State(20.0, doubleArrayOf(1.0, 1.0, 2.0, 2.0))
        s.typeR(1.5)
        assertTrue(s.valid)            // up: half thickness 1
        s.chooseSide(BendRules.LEFT)
        assertFalse(s.valid)           // left: half the width, 2
        assertEquals("Operation refused · R must be over 2.0 mm", s.status())
        assertEquals(4.0, s.thick(), 0.0)
        assertEquals(2.0, s.width(), 0.0)
    }

    @Test
    fun tagsNeverCoverEachOther() {
        // owner's m7.4 + Bend phone test: "Bend centre" hidden under "R 65.3 mm" (the two anchors nearly on one spot)
        val boxes = listOf(doubleArrayOf(200.0, 300.0, 90.0, 20.0), doubleArrayOf(400.0, 100.0, 120.0, 20.0),
            doubleArrayOf(205.0, 302.0, 80.0, 20.0), doubleArrayOf(203.0, 298.0, 100.0, 20.0))
        val y = BendRules.unstack(boxes)
        assertEquals(300.0, y[0], 0.0)  // the centre's tag stays where it is
        assertEquals(100.0, y[1], 0.0)  // a tag far away does not move
        for (i in boxes.indices) for (j in 0 until i) {
            val apart = Math.abs(boxes[i][0] - boxes[j][0]) >= (boxes[i][2] + boxes[j][2]) / 2 + 3 ||
                Math.abs(y[i] - y[j]) >= (boxes[i][3] + boxes[j][3]) / 2 + 3
            assertTrue("tags $i and $j apart", apart)
        }
    }
}
