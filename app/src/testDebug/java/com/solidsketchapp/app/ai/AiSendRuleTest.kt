package com.solidsketchapp.app.ai

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Owner's phone 2026-12-09: in the Genie APK the model is "not ready", so Send stayed grey and /genie could not be sent. */
class AiSendRuleTest {
    @Test fun genieCommandIsSendableWhenTheBundleIsGenieAndTheModelIsNotReady() {
        assertTrue(AiSendRule.canSend(false, true, false, "/genie", false))
        assertTrue(AiSendRule.canSend(false, true, false, "  /genie 3 ", false))
    }
    @Test fun otherTextStaysBlockedUntilReady() {
        assertFalse(AiSendRule.canSend(false, true, false, "make a box", false))
        assertFalse(AiSendRule.canSend(false, false, false, "/genie", false))   // not a Genie APK: the old rule
        assertFalse(AiSendRule.canSend(false, true, false, "/genie", true))     // with an attachment it is a normal message
    }
    @Test fun readyAndBusyBehaveAsBefore() {
        assertTrue(AiSendRule.canSend(true, false, false, "box", false))
        assertTrue(AiSendRule.canSend(true, false, false, "", true))
        assertFalse(AiSendRule.canSend(true, false, false, "  ", false))
        assertFalse(AiSendRule.canSend(true, true, true, "/genie", false))
    }
}
