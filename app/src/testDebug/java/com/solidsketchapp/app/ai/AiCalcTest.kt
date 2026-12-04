package com.solidsketchapp.app.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Owner 2026-12-04: the model never does arithmetic in its head; {"tool":"calc","expr":"..."} gives the number. */
class AiCalcTest {
    @Test fun evaluates() {
        assertEquals(21.25, AiCalc.eval("46/2 - 5.5 + (5.5 + 2)/2"), 1e-9)
        assertEquals(15.556, AiCalc.eval("44/2 * cos(45)"), 1e-3)
        assertEquals(1.0, AiCalc.eval("sin(90)"), 1e-12)
        assertEquals(1.0, AiCalc.eval("tan(45)"), 1e-12)
        assertEquals(5.0, AiCalc.eval("sqrt(3*3 + 4*4)"), 1e-12)
        assertEquals(Math.PI * 4, AiCalc.eval("pi * 2^2"), 1e-12)
        assertEquals(-13.0, AiCalc.eval("-26/2"), 1e-12)
        assertEquals(10.0, AiCalc.eval("2 × 5"), 1e-12)
    }

    @Test fun refusesBadInput() {
        for (e in listOf("", "2 +", "foo(3)", "1/0", "(1", "sqrt(-1)"))
            assertTrue(e, runCatching { AiCalc.eval(e) }.isFailure)
    }

    @Test fun isAToolTheModelCanCall() {
        val l = """{"tool":"calc","expr":"60/2 - 3"}"""
        assertTrue(AiCommands.allowed(l))
        val p = AiAgent.validate(l)
        assertEquals(AiAgent.Parsed.Tool(AiAgent.Call.Calc("60/2 - 3")), p)
        assertEquals(false, (p as AiAgent.Parsed.Tool).call.changes)
        assertEquals("60/2 - 3 = 27", AiCalc.result("60/2 - 3"))
    }
}
