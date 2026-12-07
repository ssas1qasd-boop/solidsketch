package com.solidsketchapp.app.ai

/** JNI of libss_llama.so (app/src/main/cpp/ss_llama_jni.cpp, debug builds only): llama.cpp (MIT) with one GGUF base and
 *  run-time LoRA role adapters. */
object SsLlama : AiLlama.Native {
    val available: Boolean = try { System.loadLibrary("ss_llama"); true } catch (t: Throwable) { false }
    @JvmStatic external fun load(path: String, loras: Array<String>, nctx: Int, threads: Int): Boolean
    @JvmStatic external fun nGenerate(prompt: String, adapter: Int, maxTokens: Int): String
    @JvmStatic external fun nFormat(roles: Array<String>, contents: Array<String>): String
    @JvmStatic external fun lastError(): String
    @JvmStatic external fun lastSwapUs(): Long
    @JvmStatic external fun free()
    override fun format(roles: Array<String>, contents: Array<String>): String = nFormat(roles, contents)
    override fun generate(prompt: String, adapter: Int, maxTokens: Int): String = nGenerate(prompt, adapter, maxTokens)
}
