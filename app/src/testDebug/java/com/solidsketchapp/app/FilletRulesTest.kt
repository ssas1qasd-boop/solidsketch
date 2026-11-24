package com.solidsketchapp.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class FilletRulesTest {
    private fun pts(vararg xy: Double) = (0 until xy.size / 2).map { doubleArrayOf(xy[2 * it], xy[2 * it + 1]) }
    @Test fun webRule() {
        assertNull(FilletRules.classifyStroke(pts(0.0, 0.0, 5.0, 5.0)))                 // 2 points
        assertNull(FilletRules.classifyStroke(pts(0.0, 0.0, 5.0, 1.0, 10.0, 0.0)))      // chord 10 < 12
        assertEquals(true, FilletRules.classifyStroke(pts(0.0, 0.0, 50.0, 5.0, 100.0, 0.0)))   // bend 5 < max(10, 15): chamfer
        assertEquals(false, FilletRules.classifyStroke(pts(0.0, 0.0, 50.0, 20.0, 100.0, 0.0))) // bend 20 > 15: fillet
        // a short stroke (chord 20): 0.15 x 20 = 3, but the 10 dp floor decides: a bend of 8 is still a chamfer
        assertEquals(true, FilletRules.classifyStroke(pts(0.0, 0.0, 10.0, 8.0, 20.0, 0.0)))
        assertEquals(false, FilletRules.classifyStroke(pts(0.0, 0.0, 10.0, 11.0, 20.0, 0.0)))
    }
}
