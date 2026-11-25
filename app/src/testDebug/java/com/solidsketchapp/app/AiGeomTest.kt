package com.solidsketchapp.app

import com.solidsketchapp.app.ai.AiGeom
import org.junit.Assert.assertArrayEquals
import org.junit.Test

/** AI-1: rotate tool's matrix (about the body's centre, column-major like SsMove.translation). */
class AiGeomTest {
    private val c = doubleArrayOf(10.0, 20.0, 5.0)

    @Test fun quarterTurnsAboutTheCentre() {
        // a point 1 mm along +x from the centre goes to +y (z axis), to -z (y axis); the centre stays
        assertArrayEquals(doubleArrayOf(10.0, 21.0, 5.0), AiGeom.apply(AiGeom.rotationAbout(c, 'z', 90.0), doubleArrayOf(11.0, 20.0, 5.0)), 0.0)
        assertArrayEquals(doubleArrayOf(10.0, 20.0, 4.0), AiGeom.apply(AiGeom.rotationAbout(c, 'y', 90.0), doubleArrayOf(11.0, 20.0, 5.0)), 0.0)
        assertArrayEquals(doubleArrayOf(10.0, 20.0, 6.0), AiGeom.apply(AiGeom.rotationAbout(c, 'x', 90.0), doubleArrayOf(10.0, 21.0, 5.0)), 0.0)
        assertArrayEquals(c, AiGeom.apply(AiGeom.rotationAbout(c, 'z', 37.0), c), 1e-12)
        assertArrayEquals(doubleArrayOf(9.0, 20.0, 5.0), AiGeom.apply(AiGeom.rotationAbout(c, 'z', -180.0), doubleArrayOf(11.0, 20.0, 5.0)), 0.0)
    }

    @Test fun anyAngle() {
        val p = AiGeom.apply(AiGeom.rotationAbout(c, 'z', 45.0), doubleArrayOf(11.0, 20.0, 5.0))
        assertArrayEquals(doubleArrayOf(10.0 + Math.sqrt(0.5), 20.0 + Math.sqrt(0.5), 5.0), p, 1e-12)
    }
}
