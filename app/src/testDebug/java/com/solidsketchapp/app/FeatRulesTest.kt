package com.solidsketchapp.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FeatRulesTest {
    private fun k(id: Int, m: Long, c: Int = 1) = FeatRules.Key(id, m, c)
    @Test fun editableOnlyWhenNothingElseCameAfter() {
        val a0 = listOf(k(1, 10)); val a1 = listOf(k(1, 11)); val a2 = listOf(k(1, 12))
        val pre = listOf(a0, a1); val post = listOf(a1, a2)
        assertTrue(FeatRules.editable(0, pre, post, a2))
        assertTrue(FeatRules.editable(1, pre, post, a2))
        // an extrude after the last step: nothing can be edited
        assertFalse(FeatRules.editable(0, pre, post, a2 + k(2, 20)))
        // something happened between the two steps: the first is locked, the second is not
        val pre2 = listOf(a0, listOf(k(1, 99))); val post2 = listOf(a1, a2)
        assertFalse(FeatRules.editable(0, pre2, post2, a2)); assertTrue(FeatRules.editable(1, pre2, post2, a2))
        // a material (colour) change counts as a change; the order of bodies does not
        assertFalse(FeatRules.same(listOf(k(1, 10, 1)), listOf(k(1, 10, 2))))
        assertTrue(FeatRules.same(listOf(k(1, 10), k(2, 20)), listOf(k(2, 20), k(1, 10))))
    }
    @Test fun summaries() {
        assertEquals("wall 0.5", FeatRules.shellSummary(0.5)); assertEquals("wall 2", FeatRules.shellSummary(2.0))
        assertEquals("1 edge · 2.5", FeatRules.filletSummary(1, 2.5)); assertEquals("3 edges · 1.25", FeatRules.filletSummary(3, 1.249))
        assertEquals("3 × 25", FeatRules.xfSummary(XfRules.PATTERN, 3, 25.0, 0.0, 0.0))
        assertEquals("90°", FeatRules.xfSummary(XfRules.ROTATE, 0, 0.0, 90.0, 0.0)); assertEquals("at 50%", FeatRules.xfSummary(XfRules.SPLIT, 0, 0.0, 0.0, 0.5))
    }
}
