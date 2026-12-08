package com.solidsketchapp.app.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Owner's phone 2026-12-08: the LiteRT-LM loader was handed the Genie bundle (genie.tar). The loader route follows the bundle format. */
class AiModelRouteTest {
    private fun man(name: String) = AiModel.Manifest(name, 10, "ab", emptyList())

    @Test fun aTarIsTheGenieBundleAndNeverGoesToLiteRtLm() {
        assertTrue(AiModel.isGenieBundle(man("genie.tar")))
        assertTrue(AiModel.isGenieBundle(man("Bundle.TAR")))
    }

    @Test fun aLitertlmFileOrNoModelIsNotTheGenieBundle() {
        assertFalse(AiModel.isGenieBundle(man("gemma-4-E2B-it.litertlm")))
        assertFalse(AiModel.isGenieBundle(null))
    }

    @Test fun theHintTellsTheOwnerWhatToType() {
        assertTrue(AiModel.GENIE_HINT.contains("by itself"))
        assertEquals(-1, AiModel.GENIE_HINT.indexOf("not a LiteRT-LM model"))
    }

    @Test fun aCopyCheckedByAnEarlierBuildOfTheBundleIsReused() {
        val sha64 = "a".repeat(64)
        assertTrue(AiModel.reusable(man("genie.tar"), sha64))          // new build, new tar sha, same bundle
        assertTrue(AiModel.reusable(man("gemma.litertlm"), "ab"))      // exact sha as before
        assertFalse(AiModel.reusable(man("gemma.litertlm"), sha64))    // other models need the exact sha
    }

    @Test fun genieAutoStartsOnceAndOnlyForTheGenieBundle() {
        assertTrue(AiGenieRoute.shouldAutoStart(true, "idle", false))
        assertFalse(AiGenieRoute.shouldAutoStart(true, "idle", true))
        assertFalse(AiGenieRoute.shouldAutoStart(true, "failed", false))
        assertFalse(AiGenieRoute.shouldAutoStart(true, "ready", false))
        assertFalse(AiGenieRoute.shouldAutoStart(false, "idle", false))
        assertTrue(AiSendRule.canSend(AiGenieRoute.ready("ready"), true, false, "make a box", false))
        assertFalse(AiSendRule.canSend(AiGenieRoute.ready("unpacking"), true, false, "make a box", false))
    }

    @Test fun theServiceChecksTheRouteBeforeCopyingOrOpening() {
        val src = java.io.File("src/debug/java/com/solidsketchapp/app/ai/AiService.kt").takeIf { it.exists() }
            ?: java.io.File("app/src/debug/java/com/solidsketchapp/app/ai/AiService.kt")
        val t = src.readText()
        assertTrue(t.indexOf("isGenieBundle(packed)") in 0 until t.indexOf("AiModel.ensure(this, packed)"))
    }
}
