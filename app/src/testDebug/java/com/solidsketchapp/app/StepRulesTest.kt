package com.solidsketchapp.app

import org.junit.Assert.assertEquals
import org.junit.Test

class StepRulesTest {
    @Test fun notes() {
        assertEquals(" · true surfaces", StepRules.facetNote(0, 3, 0))
        assertEquals(" · faceted: 1200 triangles (fillets, shells, free-form and deformed bodies are not true surfaces)", StepRules.facetNote(1, 1, 1200))
        assertEquals(" · 1 of 2 bodies partly faceted (40 triangles; fillets, shells, free-form and deformed bodies are not true surfaces)", StepRules.facetNote(1, 2, 40))
    }
}
