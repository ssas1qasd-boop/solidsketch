package com.solidsketchapp.app

import org.junit.Assert.assertEquals
import org.junit.Test

class PolygonRulesTest {
    @Test fun hexagon19AcrossFlats() {  // bolt step 1: a hexagon 19 mm across flats
        val c = doubleArrayOf(0.0, 0.0)
        val v = PolygonRules.cornerFor(c, doubleArrayOf(5.0, 0.0), 6, 19.0)
        assertEquals(19.0 / Math.sqrt(3.0), v[0], 1e-12)
        val p = PolygonRules.points(c, v, 6)
        assertEquals(6, p.size)
        assertEquals(19.0, 2 * Math.abs(p[1][1]), 1e-9)  // the flats are at y = ±9.5
        assertEquals(19.0, PolygonRules.af(v[0], 6), 1e-12)
    }

    @Test fun octagonDefaultAndOddAcrossFlats() {
        assertEquals(2 * Math.cos(Math.PI / 8), PolygonRules.af(1.0, 8), 1e-12)
        assertEquals(1 + Math.cos(Math.PI / 5), PolygonRules.af(1.0, 5), 1e-12)
        assertEquals(3, PolygonRules.sides(1.0)); assertEquals(64, PolygonRules.sides(99.0)); assertEquals(6, PolygonRules.sides(6.4))
        assertEquals("Polygon · 8 sides · tap the centre", PolygonRules.hint(false, false, 8))
    }
}
