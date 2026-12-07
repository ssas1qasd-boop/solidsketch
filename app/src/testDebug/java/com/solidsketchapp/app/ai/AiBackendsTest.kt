package com.solidsketchapp.app.ai

import org.junit.Assert.assertEquals
import org.junit.Test

/** Owner 2026-12-07 (S25 Ultra, stage 2 split APKs): "Failed to create conversation: NOT_FOUND: tf_lite_audio_encoder_hw not
 *  found in the model". An encoder backend is given only for an encoder the model file has. */
class AiBackendsTest {
    class Both(val vision: Boolean, val audio: Boolean)          // Kotlin properties: getVision() / getAudio()
    class VisionOnly { val vision = true }                         // a runtime without an audio flag at all
    class Fields { @JvmField val vision = false; @JvmField val audio = true }

    @Test fun anEncoderBackendOnlyForAnEncoderTheModelHas() {
        assertEquals(AiBackends.Need(vision = true, audio = false), AiBackends.need(Both(vision = true, audio = false)))  // our stage 2 file
        assertEquals(AiBackends.Need(vision = false, audio = false), AiBackends.need(Both(vision = false, audio = false)))
        assertEquals(AiBackends.Need(vision = true, audio = true), AiBackends.need(Both(vision = true, audio = true)))
        assertEquals(AiBackends.Need(vision = true, audio = false), AiBackends.need(VisionOnly()))
        assertEquals(AiBackends.Need(vision = false, audio = true), AiBackends.need(Fields()))
        assertEquals(AiBackends.Need(vision = false, audio = false), AiBackends.need(null))  // ModelInfo could not be read
    }
}
