package com.solidsketchapp.app.ai

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Test

/** aiStart() runs in onCreate before glView exists: it must not touch glView (crash found by the emulator check, run 48182883355). */
class AiStartOrderTest {
    @Test fun aiStartDoesNotUseGlView() {
        val f = listOf("src/debug/java", "app/src/debug/java").map { File(it, "com/solidsketchapp/app/EditorActivity.kt") }.first { it.exists() }
        val t = f.readText()
        val a = t.indexOf("private fun aiStart()")
        val b = t.indexOf("/** The model's context", a)
        assertFalse("aiStart() uses glView before onCreate creates it", t.substring(a, b).contains("glView"))
    }
}
