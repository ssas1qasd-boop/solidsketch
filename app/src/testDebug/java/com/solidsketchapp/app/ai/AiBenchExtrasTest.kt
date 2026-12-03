package com.solidsketchapp.app.ai

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AiBenchExtrasTest {
    private fun b(name: String, cx: Double, dx: Double, dy: Double, dz: Double, z0: Double = 0.0, vol: Double = dx * dy * dz) =
        AiBenchExtras.Body(name, doubleArrayOf(cx - dx / 2, -dy / 2, z0, cx + dx / 2, dy / 2, z0 + dz), vol)

    private val crank = listOf(-100.0, 0.0, 100.0).mapIndexed { i, x -> b("Cylinder ${i + 1}", x, 40.0, 49.6, 49.6, 15.0) } +
        listOf(-70.0, -30.0, 30.0, 70.0).mapIndexed { i, x -> b("Box ${i + 1}", x, 20.0, 60.0, 100.0, 30.0) } +
        listOf(-50.0, 50.0).mapIndexed { i, x -> b("Cylinder ${i + 4}", x, 20.0, 39.7, 39.7, 70.0) }

    @Test fun theCrankshaftIsRightOnlyWithAllNineBodiesInPlace() {
        assertTrue(AiBenchExtras.crank(crank).why, AiBenchExtras.crank(crank).right)
        // the phone's "rotate journal" that ran nothing: journals standing up (not turned)
        val unturned = crank.mapIndexed { i, x -> if (i < 3) b(x.name, x.cx, 49.6, 49.6, 40.0) else x }
        val c = AiBenchExtras.crank(unturned)
        assertFalse(c.right); assertTrue(c.why, c.why.contains("journals 0/3"))
        assertFalse(AiBenchExtras.crank(emptyList()).right)
        assertTrue(AiBenchExtras.crank(crank.drop(2)).why.contains("7 bodies"))
    }

    @Test fun thePlateNeedsItsHoles() {
        val solid = 100.0 * 60 * 10
        val holes = 2 * Math.PI * 7.5 * 7.5 * 10
        assertTrue(AiBenchExtras.plate(listOf(b("Plate", 0.0, 60.0, 100.0, 10.0, vol = solid - holes))).right)
        assertFalse(AiBenchExtras.plate(listOf(b("Plate", 0.0, 100.0, 60.0, 10.0))).why.let { it.contains("no holes") }.not())
        assertFalse(AiBenchExtras.plate(listOf(b("Box", 0.0, 100.0, 100.0, 100.0))).right)
        assertFalse(AiBenchExtras.plate(emptyList()).right)
    }

    @Test fun aQuestionChangesNothingAndGivesTheCount() {
        assertTrue(AiBenchExtras.question(crank, crank, "There are 9 bodies; the biggest is Box 1.").right)
        assertTrue(AiBenchExtras.question(crank, crank, "فيه ٩ أجسام، أكبرهم Box 1").right)
        assertFalse(AiBenchExtras.question(crank, crank, "There are 19 bodies.").right)
        assertFalse(AiBenchExtras.question(crank, crank + b("Box 9", 0.0, 1.0, 1.0, 1.0), "There are 9 bodies.").right)
    }
}
