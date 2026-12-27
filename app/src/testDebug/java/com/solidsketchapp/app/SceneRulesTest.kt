package com.solidsketchapp.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SceneRulesTest {
    private fun v(vararg d: Double) = d

    @Test fun resampleKeepsEndsAndSpacing() {
        val r = SceneRules.resample(listOf(v(0.0, 0.0), v(1.0, 0.0), v(1.0, 3.0)), 5)
        assertEquals(5, r.size); assertEquals(1.0, r[1][0], 1e-9); assertEquals(0.0, r[1][1], 1e-9)
        assertEquals(1.0, r[2][1], 1e-9); assertEquals(3.0, r[4][1], 1e-9)
    }

    @Test fun drawPlaneIsUprightUnlessLookingDown() {
        assertEquals(0.0, SceneRules.drawNormal(v(1.0, 1.0, -0.5))[2], 1e-12)
        assertEquals(-1.0, SceneRules.drawNormal(v(0.0, 0.0, -1.0))[2], 1e-12)
    }

    @Test fun skylineGivesHeights() {
        // eye at (0, -10, 2) looking at the upright through (0, 0, 0): the ray to (0, 0, 5) gives height 5
        assertEquals(5.0, SceneRules.heightAt(v(0.0, 0.0, 0.0), v(0.0, 0.0, 1.0), v(0.0, -10.0, 2.0, 0.0, 10.0, 3.0))!!, 1e-9)
        val c = SceneRules.crossing(listOf(v(0.0, 50.0), v(100.0, 30.0)), v(50.0, 200.0), v(50.0, 100.0))
        assertEquals(50.0, c[0], 1e-9); assertEquals(40.0, c[1], 1e-9)
        assertTrue(SceneRules.isPull(listOf(v(0.0, 0.0), v(5.0, 90.0)), 100.0))
    }

    @Test fun ringPlaneSnapsToAnAxis() {
        val r = SceneRules.ringPlane(v(0.0, 1.0, 0.0), v(108.43, 0.0, 0.0), v(108.45, 0.0, 40.0))!!
        assertEquals(1.0, r[0], 0.0); assertEquals(108.4, r[3], 1e-9)
        assertNull(SceneRules.ringPlane(v(0.0, 1.0, 0.0), v(1.0, 1.0, 1.0), v(1.0, 1.0, 1.0)))
    }

    @Test fun rectangleOutline() {
        assertNotNull(SceneRules.rectangle(v(0.0, 0.0, 2.0, 0.0, 4.0, 0.0, 4.0, 3.0, 0.0, 3.0)))
        assertNull(SceneRules.rectangle(v(0.0, 0.0, 4.0, 0.0, 5.0, 3.0, 0.0, 3.0)))
    }

    @Test fun boxShowsItsTwelveEdges() {
        // two triangles per side of a unit box
        val q = listOf(
            listOf(v(0.0, 0.0, 0.0), v(0.0, 1.0, 0.0), v(1.0, 1.0, 0.0), v(1.0, 0.0, 0.0)), listOf(v(0.0, 0.0, 1.0), v(1.0, 0.0, 1.0), v(1.0, 1.0, 1.0), v(0.0, 1.0, 1.0)),
            listOf(v(0.0, 0.0, 0.0), v(1.0, 0.0, 0.0), v(1.0, 0.0, 1.0), v(0.0, 0.0, 1.0)), listOf(v(1.0, 0.0, 0.0), v(1.0, 1.0, 0.0), v(1.0, 1.0, 1.0), v(1.0, 0.0, 1.0)),
            listOf(v(1.0, 1.0, 0.0), v(0.0, 1.0, 0.0), v(0.0, 1.0, 1.0), v(1.0, 1.0, 1.0)), listOf(v(0.0, 1.0, 0.0), v(0.0, 0.0, 0.0), v(0.0, 0.0, 1.0), v(0.0, 1.0, 1.0)))
        val t = ArrayList<Float>()
        for (f in q) for (i in listOf(0, 1, 2, 0, 2, 3)) { for (c in f[i]) t.add(c.toFloat()); repeat(3) { t.add(0f) } }
        assertEquals(12 * 6, SceneRules.meshEdges(t.toFloatArray()).size)
    }

    @Test fun lightRadiusIsThatOfTheThickestPart() {
        // two tubes along z: radius 0.5 with full normals, and a thin thread whose normals say 0.3 of it
        val t = ArrayList<Float>()
        fun tube(r: Double, w: Double) {
            val k = 24
            fun c(i: Int, z: Double) { val a = 2 * Math.PI * i / k; for (x in listOf(r * Math.cos(a), r * Math.sin(a), z, w * Math.cos(a), w * Math.sin(a), 0.0)) t.add(x.toFloat()) }
            for (i in 0 until k) { c(i, 0.0); c(i + 1, 0.0); c(i + 1, 5.0); c(i, 0.0); c(i + 1, 5.0); c(i, 5.0) }
        }
        tube(0.5, 1.0); tube(0.15, 0.3)
        assertEquals(0.5, SceneRules.lightRadius(t.toFloatArray()), 0.01)
        // a flat side has no bend: no limit
        assertEquals(Double.MAX_VALUE, SceneRules.lightRadius(FloatArray(18) { if (it % 6 == 5) 1f else if (it % 6 > 2) 0f else (it * 7 % 5).toFloat() }), 0.0)
    }

    @Test fun loopNormalOfADrawnProfile() {
        val n = SceneRules.loopNormal(listOf(v(0.0, 0.0, 2.0), v(4.0, 0.0, 2.0), v(4.0, 3.0, 2.0), v(0.0, 3.0, 2.0)))!!
        assertEquals(1.0, n[2], 1e-9)
        assertEquals(-1.0, SceneRules.facing(n, v(0.0, 0.0, -5.0))[2], 1e-9)
        assertNull(SceneRules.loopNormal(listOf(v(0.0, 0.0, 0.0), v(1.0, 0.0, 0.0), v(2.0, 0.0, 0.0))))
    }

    @Test fun projectPutsAProfileOnTheSurface() {
        // the surface is the plane z = x / 2, seen from above; x > 5 is empty
        val hit = { r: DoubleArray -> if (r[0] > 5) null else r[2] - r[0] / 2 }
        val square = listOf(v(0.0, 0.0, 30.0), v(4.0, 0.0, 30.0), v(4.0, 4.0, 30.0), v(0.0, 4.0, 30.0))
        val q = SceneRules.projected(square, true, v(0.0, 0.0, 1.0), 1.0, hit)!!
        assertEquals(16, q.size)
        for (p in q) assertEquals(p[0] / 2, p[2], 1e-6)
        assertNull(SceneRules.projected(square.map { v(it[0] + 3, it[1], it[2]) }, true, v(0.0, 0.0, 1.0), 1.0, hit))
    }

    @Test fun lightsThatStartTogetherAreOneLamp() {
        // reach is 0.07 of 100 = 7: two starts near each other, one far away
        val l = SceneRules.lamps(listOf(v(50.0, 0.0, 0.0), v(0.0, 0.0, 10.0), v(2.0, 0.0, 10.0)), 100.0)
        assertEquals(8, l.size)
        assertEquals(1f, l[0], 1e-5f); assertEquals(50f, l[4], 1e-5f)
        assertEquals((SceneRules.LAMP_REACH * 100).toFloat(), l[3], 1e-5f)
        assertEquals((10 - SceneRules.LAMP_DROP * SceneRules.LAMP_REACH * 100).toFloat(), l[2], 1e-4f)
        assertEquals(4 * SceneRules.LAMPS, SceneRules.lamps(List(20) { v(it * 50.0, 0.0, 0.0) }, 100.0).size)
        assertEquals(0, SceneRules.lamps(emptyList(), 0.0).size)
    }
}
