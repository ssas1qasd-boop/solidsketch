package com.solidsketchapp.app.ai

import com.solidsketchapp.app.ai.AiAgent.Call
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

/** Coordinator 2026-12-18 (stage-6 rows recorded through genie-diag): three refusals of correct first creates in notInRequest. */
class AiRequestFixesTest {
    @Test fun aHolesPlaceIsNotTheBodysPlace() {
        val req = "plate 100 x 64 x 5 mm, centred on the origin, with 8 mm through holes at x -25 y 0 and x 25 y 0"
        assertNull(AiAgent.notInRequest(Call.Box(100.0, 64.0, 5.0, 0.0, 0.0, 0.0), req))
        assertNotNull(AiAgent.notInRequest(Call.Box(100.0, 64.0, 5.0, -25.0, 0.0, 0.0), req))
        // a body named after the hole clause keeps its own place
        val req2 = "a hole d 5 at x 3 in a box 20 x 20 x 10 at x 40"
        assertNull(AiAgent.notInRequest(Call.Box(20.0, 20.0, 10.0, 40.0, 0.0, 0.0), req2))
        assertNotNull(AiAgent.notInRequest(Call.Box(20.0, 20.0, 10.0, 3.0, 0.0, 0.0), req2))
        // without a hole word nothing changes
        assertNotNull(AiAgent.notInRequest(Call.Box(10.0, 10.0, 10.0, 0.0, 0.0, 0.0), "box 10 x 10 x 10 at x 5"))
    }

    @Test fun aCubeInATwoBodyRequestKeepsItsOneSize() {
        val req = "make a cube 36 mm at x 0 and a cylinder 120 mm diameter 110 mm high at x 120"
        assertNull(AiAgent.notInRequest(Call.Box(36.0, 36.0, 36.0, 0.0, 0.0, 0.0), req))
        assertNull(AiAgent.notInRequest(Call.Cylinder(120.0, 110.0, 120.0, 0.0, 0.0), req))
        assertNotNull(AiAgent.notInRequest(Call.Box(36.0, 36.0, 50.0, 0.0, 0.0, 0.0), req))
    }

    @Test fun cmAfterTheLastSizeScalesAllOfThem() {
        assertEquals("صندوق 100 في 50 في 20 mm", AiAgent.normTask("صندوق ١٠ في ٥ في ٢ سم"))
        assertNull(AiAgent.notInRequest(Call.Box(100.0, 50.0, 20.0, 0.0, 0.0, 0.0), "صندوق ١٠ في ٥ في ٢ سم"))
        assertNotNull(AiAgent.notInRequest(Call.Box(10.0, 5.0, 20.0, 0.0, 0.0, 0.0), "صندوق ١٠ في ٥ في ٢ سم"))
        assertEquals("box 10 x 20 x 30 mm", AiAgent.normTask("box 1 x 2 x 3 cm"))
    }
}
