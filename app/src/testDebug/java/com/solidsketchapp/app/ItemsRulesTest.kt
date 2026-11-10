package com.solidsketchapp.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Step 6.7 (plan: "hidden bodies: never picked (face, edge, double tap), kept through undo / redo as the web code
 * does"): the Items list's rules on plain records standing in for bodies and kept sketches (the Editor uses the same
 * functions with Extruder.Body and KeptSketch; their meshes need the native core, which the JVM does not load).
 */
class ItemsRulesTest {
    /** A body or kept sketch: a record whose visibility only changes by being replaced (web: { ...b, hidden }). */
    private class Rec(val name: String, val hidden: Boolean = false) {
        fun withHidden(h: Boolean) = Rec(name, h)
    }

    private fun toggle(list: List<Rec>, r: Rec) = ItemsRules.toggle(list, r, { it.hidden }) { x, h -> x.withHidden(h) }

    @Test
    fun hiddenBodiesAreNeverPicked() {
        val a = Rec("Extrusion 1")
        val b = Rec("Extrusion 2")
        val bodies = toggle(listOf(a, b), a)
        // a ray through both: a is nearer (2 mm) but hidden, so b (5 mm) is picked; the same rule serves faces, edges
        // and the double tap, which all start from this pick
        val dist = mapOf("Extrusion 1" to 2.0, "Extrusion 2" to 5.0)
        assertEquals("Extrusion 2", ItemsRules.nearest(bodies, { it.hidden }) { dist[it.name] }?.name)
        // only the hidden one under the point: nothing is picked
        assertNull(ItemsRules.nearest(bodies, { it.hidden }) { if (it.name == "Extrusion 1") 2.0 else null })
        // shown again: picked again
        val back = toggle(bodies, bodies[0])
        assertEquals("Extrusion 1", ItemsRules.nearest(back, { it.hidden }) { dist[it.name] }?.name)
        assertEquals(listOf("Extrusion 2"), ItemsRules.shown(bodies) { it.hidden }.map { it.name })
    }

    @Test
    fun theEyeReplacesOnlyItsOwnRecord() {
        val a = Rec("A")
        val b = Rec("B")
        val c = Rec("C")
        val after = toggle(listOf(a, b, c), b)
        assertSame(a, after[0])
        assertSame(c, after[2])
        assertTrue(after[1] !== b && after[1].hidden && after[1].name == "B")
        assertTrue(!b.hidden)  // the old record (held by an earlier undo step) is unchanged
    }

    @Test
    fun visibilityIsKeptThroughUndoAndRedoAsTheWebBuild() {
        // web: hiding is not a step of its own; every step's snapshot holds the records as they were then
        val history = ArrayList<List<Rec>>()
        var bodies = listOf(Rec("Box"))
        history.add(bodies)                       // step "Extrude" recorded before the second body came
        bodies = bodies + Rec("Cylinder")
        bodies = toggle(bodies, bodies[0])        // Box hidden (no step)
        history.add(bodies)                       // the next step ("Move") records Box hidden
        bodies = bodies.map { it }                // the move (same visibility)
        // Undo the move: Box comes back hidden, as it was when that step began
        bodies = history.removeAt(history.size - 1)
        assertTrue(bodies[0].hidden && !bodies[1].hidden)
        // Undo the extrusion: the snapshot from before Box was hidden shows it again
        bodies = history.removeAt(history.size - 1)
        assertEquals(1, bodies.size)
        assertTrue(!bodies[0].hidden)
    }

    @Test
    fun rowLabelsAsTheWebBuild() {
        assertEquals("Sketch plane 01", ItemsRules.sketchName(0))
        assertEquals("Sketch plane 12", ItemsRules.sketchName(11))
        assertEquals("1 line", ItemsRules.lineCount(1))
        assertEquals("4 lines", ItemsRules.lineCount(4))
        // owner's M7 answer 3: a circle shows as 1 circle (it was its 96 drawn sides, as the web build counts)
        assertEquals("1 circle", ItemsRules.lineCount(0, 1))
        assertEquals("4 lines · 1 circle", ItemsRules.lineCount(4, 1))
        assertEquals("2 circles", ItemsRules.lineCount(0, 2))
    }
}
