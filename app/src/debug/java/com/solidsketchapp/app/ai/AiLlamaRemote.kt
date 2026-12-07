package com.solidsketchapp.app.ai

import org.json.JSONArray
import org.json.JSONObject

/** Stage 5 (emulator only): the same GGUF base + role adapters served by llama-server on the CI runner (adb reverse),
 *  for runs where the emulator's own CPU is too slow for 3-4k-token prompts (run 47795360246: ~1 token/s prefill).
 *  The app's team code and [AiLlama] (roles, seats, chat format) are the same; only where the tokens are computed
 *  differs. Per request: {"prompt", "lora": [{"id", "scale"}], "n_predict", greedy, prompt cache on}. */
class AiLlamaRemote(private val url: String, private val adapters: Int = 4) : AiLlama.Native {
    var lastMs = 0L; private set

    override fun format(roles: Array<String>, contents: Array<String>): String = error("the chat is formatted by AiLlama")

    fun body(prompt: String, adapter: Int, maxTokens: Int): JSONObject = JSONObject().put("prompt", prompt).put("n_predict", maxTokens)
        .put("temperature", 0).put("cache_prompt", true).put("stop", JSONArray(listOf("<turn|>", "<end_of_turn>")))
        .put("lora", JSONArray().apply { for (i in 0 until adapters) put(JSONObject().put("id", i).put("scale", if (i == adapter) 1.0 else 0.0)) })

    override fun generate(prompt: String, adapter: Int, maxTokens: Int): String {
        val t0 = System.currentTimeMillis()
        val c = java.net.URL("$url/completion").openConnection() as java.net.HttpURLConnection
        c.connectTimeout = 5000; c.readTimeout = 1_800_000; c.requestMethod = "POST"; c.doOutput = true
        c.setRequestProperty("Content-Type", "application/json")
        c.outputStream.use { it.write(body(prompt, adapter, maxTokens).toString().toByteArray()) }
        val o = JSONObject((if (c.responseCode < 400) c.inputStream else c.errorStream).bufferedReader().readText())
        lastMs = System.currentTimeMillis() - t0
        return o.optString("content")
    }
}
