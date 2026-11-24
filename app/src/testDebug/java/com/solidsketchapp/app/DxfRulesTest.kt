package com.solidsketchapp.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.hypot

class DxfRulesTest {
    private fun dxf(vararg ents: String) = "0\nSECTION\n2\nENTITIES\n" + ents.joinToString("") + "0\nENDSEC\n0\nEOF\n"
    @Test fun lineCircleArcPolyline() {
        val (d, skipped) = DxfRules.parse(dxf(
            "0\nLINE\n8\n0\n10\n0\n20\n0\n11\n40\n21\n0\n",
            "0\nCIRCLE\n8\n0\n10\n5\n20\n5\n40\n3\n",
            "0\nARC\n8\n0\n10\n0\n20\n0\n40\n10\n50\n0\n51\n90\n",
            "0\nLWPOLYLINE\n90\n4\n70\n1\n10\n0\n20\n0\n10\n10\n20\n0\n10\n10\n20\n10\n10\n0\n20\n10\n",
            "0\nTEXT\n1\nhello\n"))
        assertEquals(1, skipped)
        assertEquals(1, d.circles.size); assertEquals(3.0, d.circles[0][2], 0.0)
        // 1 line + an arc of 90 degrees in 18 pieces + a closed square of 4
        assertEquals(1 + 18 + 4, d.segs.size)
        val arc = d.segs.subList(1, 19)
        assertTrue(arc.all { hypot(it[0], it[1]) in 9.999999..10.000001 })
        assertEquals(10.0, arc.first()[0], 1e-9); assertEquals(10.0, arc.last()[3], 1e-9)
    }
    @Test fun bulgeIsAHalfCircle() {
        // bulge 1 = a half circle from (0,0) to (10,0), counter-clockwise: it goes below the chord
        val s = DxfRules.bulge(0.0, 0.0, 10.0, 0.0, 1.0)
        assertEquals(36, s.size)
        assertTrue(s.all { hypot(it[0] - 5, it[1]) in 4.999999..5.000001 && it[1] <= 1e-9 })
        assertEquals(10.0, s.last()[2], 0.0)
        val t = DxfRules.bulge(0.0, 0.0, 10.0, 0.0, -1.0)
        assertTrue(t.all { it[1] >= -1e-9 })
    }
    @Test fun scaleModes() {
        val (d, _) = DxfRules.parse(dxf("0\nLINE\n10\n0\n20\n0\n11\n40\n21\n10\n"))
        assertEquals(0.5, DxfRules.scale(DxfRules.FIT_20, d), 1e-12)
        assertEquals(0.1, DxfRules.scale(DxfRules.MM_TO_CM, d), 0.0)
        val p = d.placed(0.5, true)
        assertEquals(-10.0, p.segs[0][0], 1e-12); assertEquals(2.5, p.segs[0][3], 1e-12)
    }
}

class DxfWriteTest {
    @Test fun roundTrip() {
        val segs = listOf(doubleArrayOf(0.0, 0.0, 12.5, 0.0), doubleArrayOf(12.5, 0.0, 12.5, -3.25))
        val text = DxfRules.write(listOf("OUTLINE" to segs, "SKETCH" to listOf(doubleArrayOf(1.0, 1.0, 2.0, 2.0))))
        val (d, skipped) = DxfRules.parse(text)
        assertEquals(0, skipped); assertEquals(3, d.segs.size)
        assertEquals(-3.25, d.segs[1][3], 0.0); assertEquals(12.5, d.segs[0][2], 0.0)
        assertTrue(text.startsWith("0\nSECTION\n2\nENTITIES\n") && text.endsWith("0\nEOF\n"))
    }
}
