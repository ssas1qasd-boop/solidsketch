package com.solidsketchapp.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class UbRulesTest {
    @Test fun subtractTapsTurnRedAndBack() {
        val u = UbRules(UbRules.SUBTRACT, 1)
        assertEquals("Tap at least one body to subtract", u.refusal())
        u.tap(2); u.tap(3)
        assertEquals(listOf(2, 3), u.tools); assertEquals(1, u.role(2)); assertEquals(0, u.role(1)); assertEquals(-1, u.role(9))
        u.tap(3)
        assertEquals(listOf(2), u.tools)
        u.tap(1)  // the only kept body stays kept
        assertEquals(listOf(1), u.ids)
        assertNull(u.refusal())
        assertEquals("Blue: kept body · Red: 1 body to cut away", u.note())
        assertEquals("Subtract · tap more bodies to subtract, or Done", u.hint())
    }

    @Test fun keepOriginalsOff_replacesTarget_removesTools() {
        val u = UbRules(UbRules.SUBTRACT, 4); u.tap(7)
        assertEquals(UbRules.Outcome(setOf(7), 4), u.outcome())
        assertEquals("Subtract 2 bodies", u.label())
    }

    @Test fun keepOriginalsOn_subtractKeepsTools() {
        val u = UbRules(UbRules.SUBTRACT, 4); u.tap(7); u.keep = true
        assertEquals(UbRules.Outcome(emptySet(), 4), u.outcome())
        assertEquals("Subtract 2 bodies (keep originals)", u.label())
    }

    @Test fun keepOriginalsOn_unionAddsNewBody() {
        val u = UbRules(UbRules.UNION, 1); u.tap(2); u.keep = true
        assertEquals(UbRules.Outcome(emptySet(), null), u.outcome())
    }

    @Test fun unionSelectAllAndNeedsTwo() {
        val u = UbRules(UbRules.UNION, 1)
        assertEquals("Tap at least two bodies", u.refusal())
        u.selectAll(listOf(1, 2, 3, 5))
        assertEquals(listOf(1, 2, 3, 5), u.ids)
        assertEquals("Union · select intersecting bodies to unite (4)", u.hint())
        assertEquals("Uniting 4 bodies…", u.busy())
        assertEquals(UbRules.Outcome(setOf(2, 3, 5), 1), u.outcome())
    }

    @Test fun subtractSelectAllPutsOthersInTools() {
        val u = UbRules(UbRules.SUBTRACT, 2); u.selectAll(listOf(1, 2, 3))
        assertEquals(listOf(1, 3), u.tools)
        u.keepOnly(listOf(2, 3)); assertEquals(listOf(3), u.tools)
    }
}
