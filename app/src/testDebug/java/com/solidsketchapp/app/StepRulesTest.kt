package com.solidsketchapp.app

import org.junit.Assert.assertEquals
import org.junit.Test

class StepRulesTest {
    @Test fun notes() {
        assertEquals(" · true surfaces", StepRules.facetNote(0, 3, 0))
        assertEquals(" · partly faceted: 1200 triangles (free-form faces such as threads or lattice-deformed shapes are not true surfaces)", StepRules.facetNote(1, 1, 1200))
        assertEquals(false, StepRules.warns(5000))
        assertEquals(true, StepRules.warns(5001))
        assertEquals("about 99 MB", StepRules.sizeText(37943))
        assertEquals("about 520 KB", StepRules.sizeText(200))
        assertEquals("The body has 37,943 triangles. Curved faces that are not true surfaces are written as triangles, so the file can reach " +
            "about 99 MB and the export can take minutes on a phone. You can cancel it while it runs.", StepRules.warnText(37943, 1))
        assertEquals(" · 1 of 2 bodies partly faceted (40 triangles: free-form faces such as threads or lattice-deformed shapes are not true surfaces)", StepRules.facetNote(1, 2, 40))
    }
}
