package com.solidsketchapp.app

import org.junit.Assert.assertEquals
import org.junit.Test

class DebugRulesTest {
    @Test fun text() {
        assertEquals("frame 4.2 ms · gap 16.7 ms (60 fps)\nmem java 12 MB · native 80 MB · free 1500 MB\nlast: Fillet apply 7226 ms",
            DebugRules.text(4.24, 16.67, 12.3, 80.4, 1500.0, "Fillet apply 7226 ms"))
        assertEquals("frame 1.0 ms · gap 0.0 ms\nmem java 1 MB · native 2 MB · free 3 MB", DebugRules.text(1.0, 0.0, 1.0, 2.0, 3.0, ""))
    }
}
