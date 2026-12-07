package com.solidsketchapp.app.ai

/** Owner 2026-12-07 (S25 Ultra, stage 2 split APKs): the NPU load failed at createConversation with "NOT_FOUND:
 *  tf_lite_audio_encoder_hw not found in the model": the engine was given an audio backend although our .litertlm has no
 *  audio encoder (vision was grafted in, audio was not). The model's input modalities (ModelInfo.inputModalities(), read
 *  BEFORE the engine is built) decide which encoder backends are given; the rest stay null. Read by reflection (getVision /
 *  getAudio, isVision, or a field), so a runtime without one of the flags means "not there". Plain Kotlin for the JVM test. */
object AiBackends {
    data class Need(val vision: Boolean, val audio: Boolean)

    fun need(modalities: Any?): Need = Need(flag(modalities, "vision"), flag(modalities, "audio"))

    private fun flag(o: Any?, name: String): Boolean {
        if (o == null) return false
        val cap = name.replaceFirstChar { it.uppercase() }
        for (m in listOf("get$cap", "is$cap", name)) {
            val f = o.javaClass.methods.firstOrNull { it.name == m && it.parameterCount == 0 } ?: continue
            return (try { f.invoke(o) } catch (t: Throwable) { null }) as? Boolean ?: false
        }
        return try { o.javaClass.getField(name).get(o) as? Boolean ?: false } catch (t: Throwable) { false }
    }
}
