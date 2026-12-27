package com.solidsketchapp.app

import org.junit.Assert.assertEquals
import org.junit.Test

class MatRulesTest {
    @Test fun materials() {
        assertEquals(12, MatRules.NAMES.size)
        assertEquals("Ice glass", MatRules.name(MatRules.keyOf(MatRules.ICE)))
        assertEquals("Deep glass", MatRules.name(MatRules.keyOf(MatRules.DEEP)))
        assertEquals("Bright white", MatRules.name(MatRules.keyOf(MatRules.BRIGHT)))
        assertEquals("Glow", MatRules.name(MatRules.keyOf(MatRules.GLOW)))
        assertEquals(0xe0b54a, MatRules.color(2, 0x123456))
        assertEquals(0x123456, MatRules.color(-1, 0x123456))
        assertEquals("Default", MatRules.name(-1)); assertEquals("Matte black", MatRules.name(3))
        assertEquals(4, MatRules.keyOf(0xc8202a)); assertEquals(-1, MatRules.keyOf(0x123456))
    }
}
