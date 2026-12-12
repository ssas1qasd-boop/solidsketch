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
        /** {applyLora us, query ms, tokens} of the last calls (empty = not measured) */
        fun stats(): LongArray = LongArray(0)
    }

    /** One turn as the owner sees it in the chat (no adb on the phone): seat adapter, swap, query time, tokens/s, error. */
    class TurnStat(val adapter: String, val swapped: Boolean, val applyUs: Long, val queryMs: Long, val tokens: Long, val error: String?) {
        fun line(): String = buildString {
            append("NPU ").append(adapter.ifEmpty { "base" })
            if (swapped) append(" · applyLora ").append(applyUs).append(" µs")
            append(" · query ").append(queryMs).append(" ms")
            if (queryMs > 0 && tokens > 0) append(" · ").append(tokens).append(" tok · ").append("%.1f".format(java.util.Locale.US, tokens * 1000.0 / queryMs)).append(" tok/s")
            error?.let { append(" · ERROR ").append(it) }
        }
    }
    var onTurn: ((TurnStat) -> Unit)? = null

    private var current = -1
    var swaps = 0; private set
    var lastSwapMs = 0L; private set

    override fun format(roles: Array<String>, contents: Array<String>): String =
        AiLlama.chat("gemma4", roles.indices.map { roles[it] to contents[it] })

    @Synchronized override fun generate(prompt: String, adapter: Int, maxTokens: Int): String {
        rt.reset()
        var swapped = false
        val name = if (adapter in names.indices) names[adapter] else names.getOrNull(current) ?: ""
        if (adapter in names.indices && adapter != current) {
            val t0 = System.currentTimeMillis()
            if (!rt.applyLora(names[adapter])) {
                current = -1; val e = rt.lastError()
                onTurn?.invoke(TurnStat(name, true, 0, 0, 0, "applyLora: $e"))
                return "Tool error: NPU adapter ${names[adapter]} not applied: $e"
            }
            lastSwapMs = System.currentTimeMillis() - t0; current = adapter; swaps++; swapped = true
        }
        val t1 = System.currentTimeMillis()
        val out = rt.query(prompt, maxTokens)
        val st = rt.stats(); val qms = st.getOrNull(1) ?: (System.currentTimeMillis() - t1)
        onTurn?.invoke(TurnStat(name, swapped, st.getOrNull(0) ?: lastSwapMs * 1000, qms, st.getOrNull(2) ?: 0, if (out == null) rt.lastError() else null))
        return out ?: "Tool error: NPU query failed: ${rt.lastError()}"
    }

    companion object {
        /** Genie's dialog config from the base config agent 3's build writes (Genie's own gemma4-e2b-htp.json layout),
         *  with relative file names made absolute under [dir] and the role adapters as LoRA v2 binary sections
         *  (lora-<role>.bin), as in the SDK's llama3-3b-htp-loraV1.json example. */
        fun config(base: String, dir: String, roles: List<String>, keepEmptyLora: Boolean = false): String {
            val c = JSONObject(base)
            val bin = c.getJSONObject("dialog").getJSONObject("engine").getJSONObject("model").getJSONObject("binary")
            bin.optJSONArray("ctx-bins")?.let { a -> for (i in 0 until a.length()) a.put(i, abs(dir, a.getString(i))) }
            // agent 3's build may write the lora block itself (kept, paths made absolute); else the SDK example's shape
            // (llama3-3b-htp-loraV1.json: version, alpha-tensor-name, lora-version, adapters[name, ...]) with LoRA v2
            // binary sections. The v2 key names are NOT VERIFIED until a config from the real build loads on the phone.
            val have = bin.optJSONObject("lora")
            // the build lists all four role adapters, but a bundle may ship without their files (stage 2: none): an adapter whose
            // name is not in [roles] (= its lora-<role>.bin is on disk) is dropped, and with none left the block goes (no-adapter config)
            have?.optJSONArray("adapters")?.let { a ->
                val keep = JSONArray(); for (i in 0 until a.length()) if (a.getJSONObject(i).optString("name") in roles) keep.put(a.getJSONObject(i))
                have.put("adapters", keep) }
            if (have != null) have.optJSONArray("adapters")?.let { a -> for (i in 0 until a.length()) a.getJSONObject(i).let { o ->
                o.optString("path").takeIf { it.isNotEmpty() }?.let { o.put("path", abs(dir, it)) }
                o.optJSONArray("bin-sections")?.let { b -> for (k in 0 until b.length()) b.put(k, abs(dir, b.getString(k))) } } }
            else {
                val ad = JSONArray()
                for (r in roles) ad.put(JSONObject().put("version", 1).put("name", r).put("bin-sections", JSONArray().put("$dir/lora-$r.bin")))
                bin.put("lora", JSONObject().put("version", 1).put("alpha-tensor-name", "lora_scale").put("lora-version", 2).put("adapters", ad))
            }
            c.getJSONObject("dialog").optJSONObject("tokenizer")?.let { t -> t.optString("path").takeIf { it.isNotEmpty() }?.let { t.put("path", abs(dir, it)) } }
            // Genie opens relative names from the process's working directory ("/" in an app), not the config's folder:
            // the embedding tables and the backend extensions file must be absolute too (phone: GenieDialog_create -1)
            for (k in listOf("embedding", "perlayer-embedding")) c.getJSONObject("dialog").optJSONObject(k)?.let { e ->
                e.optString("lut-path").takeIf { it.isNotEmpty() }?.let { e.put("lut-path", abs(dir, it)) } }
            val eng = c.getJSONObject("dialog").getJSONObject("engine"); val backend = eng.optJSONObject("backend") ?: JSONObject().also { eng.put("backend", it) }
            // the SDK's own gemma4 example sets backend.extensions (htp_backend_ext_config.json); the build left it out
            backend.put("extensions", abs(dir, backend.optString("extensions").ifEmpty { EXT_FILE }))
            // an adapters list with no adapter makes Genie look for LoRA tensors a context binary built without LoRA does not have
            if (!keepEmptyLora && bin.optJSONObject("lora")?.optJSONArray("adapters")?.length() == 0) bin.remove("lora")
            return c.toString()
        }

        /** Owner 2026-12-11 (phone log: the engine's "Model Init complete" is followed straight by "model destruct", no error
         *  line, GenieDialog_create -1): config-only tries after try 1/2, in ONE launch, each one step toward the SDK's own gemma4
         *  example (enable-graph-switching false, allow-async-init false, mmap-budget 0) and then without the embedding tables,
         *  so the next phone test needs only base.apk, not the 5 GB model splits. First = most likely. */
        fun variants(cfg: String): List<Pair<String, String>> {
            fun edit(f: (JSONObject, JSONObject) -> Unit): String {
                val c = JSONObject(cfg); val d = c.getJSONObject("dialog")
                val eng = d.getJSONObject("engine"); val be = eng.optJSONObject("backend") ?: JSONObject().also { eng.put("backend", it) }
                f(d, be.optJSONObject("QnnHtp") ?: JSONObject().put("version", 1).also { be.put("QnnHtp", it) }); return c.toString()
            }
            fun off(h: JSONObject, async: Boolean) { h.put("enable-graph-switching", false); if (!async) h.put("allow-async-init", false) }
            return listOf(
                "graph switching off" to edit { _, h -> off(h, true) },
                "graph switching off, async init off" to edit { _, h -> off(h, false) },
                "graph switching off, async init off, mmap-budget 0" to edit { _, h -> off(h, false); h.put("mmap-budget", 0) },
                "graph switching off, async init off, no per-layer embedding" to edit { d, h -> off(h, false); d.remove("perlayer-embedding") },
                "graph switching off, async init off, no embedding tables" to edit { d, h -> off(h, false); d.remove("perlayer-embedding"); d.remove("embedding") })
        }

        /** The config tries help only when libGenie loaded and read the config, and Genie itself refused the dialog. */
        fun triesHelp(error: String): Boolean = error.startsWith("GenieDialog_create")

        /** A short view of one try's Genie log: the line count, every L1/L2 line and the last [tail] lines, in order. */
        fun logDigest(log: String, tail: Int = 15): List<String> {
            val ls = log.lines().filter { it.isNotBlank() }; val from = (ls.size - tail).coerceAtLeast(0)
            return ls.filterIndexed { i, l -> i == 0 || i >= from || l.startsWith("L1 ") || l.startsWith("L2 ") }
        }

        /** What the phone shows when GenieDialog_create fails: the error, the lib folder listing and the WHOLE Genie log (no line cut, no line dropped). */
        fun failureReport(error: String, log: String, libs: String): String {
            val n = if (log.isBlank()) 0 else log.trimEnd('\n').lines().size
            return "Genie load failed: $error\nlib/arm64-v8a: $libs\n--- genie log ($n lines) ---\n${log.trimEnd('\n')}\n"
        }

        /** Everything the owner needs from a failed load in ONE text (file Download/SolidSketch/genie-log.txt and the Copy button). */
        fun fullLog(header: String, steps: String, error: String, versions: String, genieLogs: String = "", logcat: String = ""): String =
            header.trimEnd('\n') + "\nversions: $versions\nerror: $error\n--- steps ---\n" + steps.trimEnd('\n') + "\n" +
                (if (genieLogs.isBlank()) "" else "--- genie log of every try, every line (SS lines = which Genie call and its status) ---\n" + genieLogs.trimEnd('\n') + "\n") +
                (if (logcat.isBlank()) "" else "--- logcat of the app process (QnnDsp, adsprpc, Genie, SsAi), every line ---\n" + logcat.trimEnd('\n') + "\n")

        /** owner 2026-12-11 12:33 UTC: the file the owner shares is never cut. Plain text up to [plainMax] bytes, gzip above it
         *  (same text, smaller to send). Returns the file name and its bytes. */
        fun logFile(text: String, plainMax: Int = 4_000_000, base: String = "genie-log"): Pair<String, ByteArray> {
            val b = text.toByteArray(Charsets.UTF_8)
            if (b.size <= plainMax) return "$base.txt" to b
            val o = java.io.ByteArrayOutputStream(); java.util.zip.GZIPOutputStream(o).use { it.write(b) }
            return "$base.txt.gz" to o.toByteArray()
        }

        /** owner 2026-12-12 09:18 UTC ("/log"): a loaded model's request writes no file (only logcat, which needs adb), so the chat
         *  command saves the chat, the load steps, Genie's own log and this app's logcat in one uncut text (file ai-log.txt). */
        fun chatLog(state: String, chat: List<String>, steps: String, genieLog: String, logcat: String): String =
            "SolidSketch /log\nmodel: $state\n--- chat (${chat.size} messages) ---\n" + chat.joinToString("\n") + "\n" +
                "--- model load steps ---\n" + steps.trimEnd('\n') + "\n--- genie log (load + every query), every line ---\n" + genieLog.trimEnd('\n') +
                "\n--- logcat of the app process (SsAi, Genie, QnnDsp, errors), every line ---\n" + logcat.trimEnd('\n') + "\n"

        private val QAIRT_VER = Regex("2\\.\\d{2}\\.\\d+\\.\\d{6,}")
        /** QAIRT/QNN build numbers ("2.52.0.261104115025") embedded in a binary (ctx bin, libGenie, libQnn*): the sorted distinct matches. Streams the file. */
        fun qairtVersions(f: java.io.File): List<String> {
            if (!f.isFile) return emptyList()
            val found = java.util.TreeSet<String>(); val buf = ByteArray(65536); var tail = ""
            f.inputStream().use { i -> while (true) {
                val n = i.read(buf); if (n <= 0) break
                val text = tail + String(buf, 0, n, Charsets.ISO_8859_1)
                QAIRT_VER.findAll(text).forEach { found.add(it.value) }
                tail = text.takeLast(24) } }
            return found.toList()
        }

        /** Files of a native-lib folder with their sizes ("name bytes, ..."), sorted by name. */
        fun libListing(dir: java.io.File?): String =
            if (dir == null) "(none)" else dir.listFiles()?.sortedBy { it.name }?.joinToString(", ") { "${it.name} ${it.length()}" } ?: "(no folder)"

        const val EXT_FILE = "htp_backend_ext_config.json"
        /** The SDK's own examples/Genie/configs/htp_backend_ext_config.json (QAIRT 2.52.0.261104, read from the SDK zip in CI run
         *  48234240119), verbatim. The SDK's gemma4 example uses the same weight-sharing ctx-bin layout as ours with exactly this file. */
        const val EXT_JSON = "{\"devices\":[{\"cores\":[{\"perf_profile\":\"burst\",\"rpc_control_latency\":100}]}]}"

        /** Files the final config names that are not on disk (empty = the bundle is complete). Checked before Genie is asked, so a
         *  missing file is named instead of "GenieDialog_create -1". */
        fun missingFiles(config: String): List<String> {
            val d = JSONObject(config).getJSONObject("dialog"); val out = mutableListOf<String>()
            fun chk(p: String?) { if (!p.isNullOrEmpty() && !java.io.File(p).exists()) out.add(p) }
            val bin = d.getJSONObject("engine").getJSONObject("model").getJSONObject("binary")
            bin.optJSONArray("ctx-bins")?.let { a -> for (i in 0 until a.length()) chk(a.getString(i)) }
            bin.optJSONObject("lora")?.optJSONArray("adapters")?.let { a -> for (i in 0 until a.length()) a.getJSONObject(i).let { o ->
                chk(o.optString("path")); o.optJSONArray("bin-sections")?.let { b -> for (k in 0 until b.length()) chk(b.getString(k)) } } }
            chk(d.optJSONObject("tokenizer")?.optString("path"))
            for (k in listOf("embedding", "perlayer-embedding")) chk(d.optJSONObject(k)?.optString("lut-path"))
            return out
        }

        /** The context window (tokens) of a bundle's base config (dialog.context.size); 0 when it has none or is not JSON. */
        fun contextSize(base: String): Int = try { JSONObject(base).getJSONObject("dialog").getJSONObject("context").optInt("size", 0) } catch (e: Exception) { 0 }

        private fun abs(dir: String, p: String) = if (p.startsWith("/")) p else "$dir/${p.removePrefix("./")}"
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
    /** Genie's own log (VERBOSE) of the last [load], every line, with SS lines naming each Genie call and its status. */
    @JvmStatic external fun nLog(): String
    @JvmStatic external fun nStats(): LongArray
    @JvmStatic external fun free()
    override fun reset() = nReset()
    override fun applyLora(name: String) = nApplyLora(name)
    override fun query(prompt: String, maxTokens: Int) = nQuery(prompt, maxTokens)
    override fun lastError() = nLastError()
    override fun stats(): LongArray = nStats()
}
