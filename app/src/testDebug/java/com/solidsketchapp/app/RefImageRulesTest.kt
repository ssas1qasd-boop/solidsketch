package com.solidsketchapp.app

import org.junit.Assert.assertEquals
import org.junit.Test

class RefImageRulesTest {
    @Test fun corners() {
        val c = RefImageRules.cornersUv(400, 200, 100.0, 10.0, -5.0)
        assertEquals(-40.0, c[0][0], 0.0); assertEquals(-30.0, c[0][1], 0.0)
        assertEquals(60.0, c[3][0], 0.0); assertEquals(20.0, c[3][1], 0.0)
    }
}
