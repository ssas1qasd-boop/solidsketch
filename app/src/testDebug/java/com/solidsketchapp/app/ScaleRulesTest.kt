package com.solidsketchapp.app

import org.junit.Assert.assertEquals
import org.junit.Test

class ScaleRulesTest {
    @Test fun bodyAboutCentre() {
        val m = ScaleRules.body(doubleArrayOf(10.0, 0.0, 0.0), 200.0, 100.0, 50.0)
        val p = ScaleRules.apply(m, doubleArrayOf(12.0, 3.0, 4.0))
        assertEquals(14.0, p[0], 1e-12); assertEquals(3.0, p[1], 1e-12); assertEquals(2.0, p[2], 1e-12)
        val c = ScaleRules.apply(m, doubleArrayOf(10.0, 0.0, 0.0)); assertEquals(10.0, c[0], 1e-12)
    }
    @Test fun faceKeepsItsPlane() {
        // a top face (normal +z) at z 10, centre (5, 5, 10): 50 % uniform pulls (9, 5, 10) to (7, 5, 10), height stays
        val m = ScaleRules.face(doubleArrayOf(5.0, 5.0, 10.0), doubleArrayOf(0.0, 0.0, 1.0), 50.0, 50.0)
        val p = ScaleRules.apply(m, doubleArrayOf(9.0, 5.0, 10.0))
        assertEquals(7.0, p[0], 1e-12); assertEquals(5.0, p[1], 1e-12); assertEquals(10.0, p[2], 1e-12)
        // a slanted normal: points on the normal line through the centre do not move
        val n = doubleArrayOf(0.6, 0.0, 0.8)
        val q = ScaleRules.apply(ScaleRules.face(doubleArrayOf(0.0, 0.0, 0.0), n, 30.0, 170.0), doubleArrayOf(0.6, 0.0, 0.8))
        assertEquals(0.6, q[0], 1e-12); assertEquals(0.8, q[2], 1e-12)
        assertEquals(1.0, ScaleRules.clampPct(-5.0), 0.0)
    }
}
