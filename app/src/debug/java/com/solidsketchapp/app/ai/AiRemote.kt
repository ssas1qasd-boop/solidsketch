package com.solidsketchapp.app.ai

import org.json.JSONObject

/** SKILLS-LOOP (debug only, emulator recording): the agents' model is the REAL Gemma 4 E2B CPU build running on the PC
 *  (tools/ai_loop/gemma_server.py) instead of the NPU file the phone uses; the emulator has no NPU. Same protocol as the
 *  harness: one conversation per agent, the command grammar for agent sessions, the first turn's picture sent as bytes.
 *  Set by the emulator plan hook "ai-remote <url>"; never used on the phone. */
class AiRemote(private val url: String) : AiAgents.Model {
    private val systems = java.util.concurrent.ConcurrentHashMap<String, String>()

    private fun call(path: String, body: JSONObject?): JSONObject {
        val c = java.net.URL("$url$path").openConnection() as java.net.HttpURLConnection
        c.connectTimeout = 5000; c.readTimeout = 600000
        if (body != null) {
            c.requestMethod = "POST"; c.doOutput = true; c.setRequestProperty("Content-Type", "application/json")
            c.outputStream.use { it.write(body.toString().toByteArray()) }
        }
        val o = JSONObject((if (c.responseCode < 400) c.inputStream else c.errorStream).bufferedReader().readText())
        if (o.has("error")) error("model server: ${o.getString("error")}")
        return o
    }

    /** {"model", "ctx"} of the server. */
    fun info(): JSONObject = call("/info", null)

    override fun open(id: String, system: String) { systems[id] = system; call("/open", JSONObject().put("id", id).put("system", system)) }
    /** Owner 2026-12-06 23:30: the warm map turn after a repeat (AiDecode.WARM on the server). */
    override fun openHot(id: String, system: String) { systems[id] = system
        call("/open", JSONObject().put("id", id).put("system", system).put("top_k", AiDecode.WARM.topK).put("top_p", AiDecode.WARM.topP).put("temperature", AiDecode.WARM.temperature)) }
    override fun send(id: String, text: String): String = send(id, text, null)
    fun send(id: String, text: String, imagePath: String?): String {
        val req = JSONObject().put("id", id).put("text", text)
        AiMap.regexFor(systems[id])?.let { req.put("regex", it) }  // map lines or command lines
        if (imagePath != null) req.put("image_b64", android.util.Base64.encodeToString(java.io.File(imagePath).readBytes(), android.util.Base64.NO_WRAP))
        return call("/send", req).getString("text")
    }
    override fun close(id: String) { try { call("/close", JSONObject().put("id", id)) } catch (t: Throwable) { } }
}
