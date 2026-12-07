package com.solidsketchapp.app.ai

import org.json.JSONArray
import org.json.JSONObject

/** NPU LoRA per role (owner 2026-12-07): the team's role adapters (worker / retry / judge / plan, LoRA v2 binary sections
 *  of the QAIRT context binary that agent 3's build makes) on the Snapdragon NPU through Qualcomm Genie
 *  (libGenie.so, QAIRT 2.52, "AI Stack License": object code inside our app only). Plugs into [AiLlama] as its
 *  [AiLlama.Native]: the seats, chat format and conversations stay there. Each turn resets the dialog and sends the
 *  whole conversation (AiLlama writes the Gemma format), after applying the role's adapter if it changed.
 *  Debug builds only; the real runtime is [SsGenie]. NOT VERIFIED on the phone. */
class AiGenie(private val rt: Runtime, private val names: List<String>) : AiLlama.Native {
    interface Runtime {
        fun reset(): Boolean
        fun applyLora(name: String): Boolean
        fun query(prompt: String, maxTokens: Int): String?
        fun lastError(): String
    }

    private var current = -1
    var swaps = 0; private set
    var lastSwapMs = 0L; private set

    override fun format(roles: Array<String>, contents: Array<String>): String =
        AiLlama.chat("gemma4", roles.indices.map { roles[it] to contents[it] })

    @Synchronized override fun generate(prompt: String, adapter: Int, maxTokens: Int): String {
        rt.reset()
        if (adapter in names.indices && adapter != current) {
            val t0 = System.currentTimeMillis()
            if (!rt.applyLora(names[adapter])) { current = -1; return "Tool error: NPU adapter ${names[adapter]} not applied: ${rt.lastError()}" }
            lastSwapMs = System.currentTimeMillis() - t0; current = adapter; swaps++
        }
        return rt.query(prompt, maxTokens) ?: "Tool error: NPU query failed: ${rt.lastError()}"
    }

    companion object {
        /** Genie's dialog config from the base config agent 3's build writes (Genie's own gemma4-e2b-htp.json layout),
         *  with relative file names made absolute under [dir] and the role adapters as LoRA v2 binary sections
         *  (lora-<role>.bin), as in the SDK's llama3-3b-htp-loraV1.json example. */
        fun config(base: String, dir: String, roles: List<String>): String {
            val c = JSONObject(base)
            val bin = c.getJSONObject("dialog").getJSONObject("engine").getJSONObject("model").getJSONObject("binary")
            bin.optJSONArray("ctx-bins")?.let { a -> for (i in 0 until a.length()) a.put(i, abs(dir, a.getString(i))) }
            // agent 3's build may write the lora block itself (kept, paths made absolute); else the SDK example's shape
            // (llama3-3b-htp-loraV1.json: version, alpha-tensor-name, lora-version, adapters[name, ...]) with LoRA v2
            // binary sections. The v2 key names are NOT VERIFIED until a config from the real build loads on the phone.
            val have = bin.optJSONObject("lora")
            if (have != null) have.optJSONArray("adapters")?.let { a -> for (i in 0 until a.length()) a.getJSONObject(i).let { o ->
                o.optString("path").takeIf { it.isNotEmpty() }?.let { o.put("path", abs(dir, it)) }
                o.optJSONArray("bin-sections")?.let { b -> for (k in 0 until b.length()) b.put(k, abs(dir, b.getString(k))) } } }
            else {
                val ad = JSONArray()
                for (r in roles) ad.put(JSONObject().put("version", 1).put("name", r).put("bin-sections", JSONArray().put("$dir/lora-$r.bin")))
                bin.put("lora", JSONObject().put("version", 1).put("alpha-tensor-name", "lora_scale").put("lora-version", 2).put("adapters", ad))
            }
            c.getJSONObject("dialog").optJSONObject("tokenizer")?.let { t -> t.optString("path").takeIf { it.isNotEmpty() }?.let { t.put("path", abs(dir, it)) } }
            return c.toString()
        }

        private fun abs(dir: String, p: String) = if (p.startsWith("/")) p else "$dir/$p"
    }
}

/** JNI of libss_genie.so (app/src/main/cpp/ss_genie_jni.cpp, debug builds): opens libGenie.so with dlopen, so the app
 *  still starts where it is missing (emulator, x86_64): [available] is then false and [load] says why. */
object SsGenie : AiGenie.Runtime {
    val available: Boolean = try { System.loadLibrary("ss_genie"); true } catch (t: Throwable) { false }
    @JvmStatic external fun load(configJson: String): Boolean
    @JvmStatic external fun nReset(): Boolean
    @JvmStatic external fun nApplyLora(name: String): Boolean
    @JvmStatic external fun nQuery(prompt: String, maxTokens: Int): String?
    @JvmStatic external fun nLastError(): String
    @JvmStatic external fun free()
    override fun reset() = nReset()
    override fun applyLora(name: String) = nApplyLora(name)
    override fun query(prompt: String, maxTokens: Int) = nQuery(prompt, maxTokens)
    override fun lastError() = nLastError()
}
