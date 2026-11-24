package com.solidsketchapp.app

import org.junit.Assert.assertEquals
import org.junit.Test

class XfRulesTest {
    private val box = doubleArrayOf(0.0, 0.0, 0.0, 20.0, 10.0, 4.0)
    @Test fun pattern() {
        assertEquals(25.0, XfRules.startGap(box, 0), 0.0)
        assertEquals(12.5, XfRules.startGap(box, 1), 0.0)
        val m = XfRules.patternMoves(1, 3, 12.5)
        assertEquals(2, m.size)
        assertEquals(12.5, m[0][13], 0.0); assertEquals(25.0, m[1][13], 0.0); assertEquals(0.0, m[1][12], 0.0); assertEquals(1.0, m[1][0], 0.0)
        assertEquals(2, XfRules.count(1.0)); assertEquals(20, XfRules.count(31.0)); assertEquals(4, XfRules.count(3.6))
    }
    @Test fun splitAndCentre() {
        val p = XfRules.splitPlanes(box, 2, 0.25)
        assertEquals(1.0, p[0].second, 1e-12); assertEquals(1.0, p[0].first[2], 0.0)
        assertEquals(-1.0, p[1].second, 1e-12); assertEquals(-1.0, p[1].first[2], 0.0)
        assertEquals(0.01, XfRules.at(0.0), 0.0); assertEquals(0.99, XfRules.at(150.0), 0.0)
        assertEquals(10.0, XfRules.centre(box)[0], 0.0); assertEquals(2.0, XfRules.centre(box)[2], 0.0)
    }
}
