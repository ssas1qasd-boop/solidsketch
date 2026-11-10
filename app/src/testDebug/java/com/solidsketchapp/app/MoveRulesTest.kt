package com.solidsketchapp.app

import org.junit.Assert.assertArrayEquals
import org.junit.Test

class MoveRulesTest {
    private val now = doubleArrayOf(-14.9, 0.0, 0.0)

    @Test fun faceLabelShowsTheResultOnScreen() {
        // the finger is at 14.9 mm, the body on screen was made for 9.2 mm: the label says 9.2
        assertArrayEquals(doubleArrayOf(-9.2, 0.0, 0.0), MoveRules.applied(true, false, now, doubleArrayOf(-9.2, 0.0, 0.0, -9.3)), 0.0)
        // nothing worked out yet: the body has not moved
        assertArrayEquals(doubleArrayOf(0.0, 0.0, 0.0), MoveRules.applied(true, false, now, null), 0.0)
    }

    @Test fun otherMovesAndInvalidValuesShowTheFinger() {
        assertArrayEquals(now, MoveRules.applied(false, false, now, doubleArrayOf(-9.2, 0.0, 0.0, 0.0)), 0.0)
        assertArrayEquals(now, MoveRules.applied(true, true, now, doubleArrayOf(-9.2, 0.0, 0.0, 0.0)), 0.0)
    }
}
