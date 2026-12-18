package com.solidsketchapp.app.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** NPU LoRA runtime (owner 2026-12-07): the role adapters through Genie, tested on a fake runtime (no NPU here). */
class AiGenieTest {
    private class Fake(val fail: String? = null) : AiGenie.Runtime {
        val calls = mutableListOf<String>()
        override fun reset(): Boolean { calls += "reset"; return true }
        override fun applyLora(name: String): Boolean { calls += "lora:$name"; return fail != name }
        override fun query(prompt: String, maxTokens: Int): String? { calls += "query:$maxTokens"; return "{\"tool\":\"x\"} from ${prompt.length}" }
        override fun lastError(): String = "boom"
    }

    private val roles = listOf(AiLlama.Role.WORKER, AiLlama.Role.RETRY, AiLlama.Role.JUDGE, AiLlama.Role.PLAN)

    @Test fun appliesTheRoleAdapterOnlyWhenItChanges() {
        val f = Fake(); val g = AiGenie(f, roles.map { it.name.lowercase() })
        g.generate("a", 0, 50); g.generate("b", 0, 50); g.generate("c", 2, 50)
        assertEquals(listOf("reset", "lora:worker", "query:50", "reset", "query:50", "reset", "lora:judge", "query:50"), f.calls)
        assertEquals(2, g.swaps)
    }

    @Test fun noRoleKeepsTheLastAdapter() {
        val f = Fake(); val g = AiGenie(f, listOf("worker"))
        g.generate("a", -1, 10)
        assertEquals(listOf("reset", "query:10"), f.calls)
    }

    @Test fun aFailedSwapIsReportedAndRetriedNextTime() {
        val f = Fake(fail = "retry"); val g = AiGenie(f, listOf("worker", "retry"))
        val out = g.generate("a", 1, 10)
        assertTrue(out, out.startsWith("Tool error: NPU adapter retry"))
        g.generate("a", 1, 10)
        assertEquals(2, f.calls.count { it == "lora:retry" })
    }

    @Test fun teamSeatsReachTheirAdapters() {
        val f = Fake(); val lm = AiLlama(AiGenie(f, roles.map { it.name.lowercase() }), roles)
        lm.open("t-liaison", "sys"); lm.send("t-liaison", "plan this")
        lm.open("t-worker-1-1", "sys"); lm.send("t-worker-1-1", "step")
        lm.open("t-worker-1-2", "sys"); lm.send("t-worker-1-2", "step")
        lm.open("t-review-1", "sys"); lm.send("t-review-1", "check")
        assertEquals(listOf("lora:plan", "lora:worker", "lora:retry", "lora:judge"), f.calls.filter { it.startsWith("lora:") })
    }

    @Test fun configKeepsAgent3sFileAndSetsTheAdapters() {
        val base = """{"dialog":{"engine":{"backend":{"type":"QnnHtp"},"model":{"type":"binary","binary":{"ctx-bins":["m.bin"]}}}}}"""
        val c = org.json.JSONObject(AiGenie.config(base, "/d", listOf("worker", "plan")))
        val lora = c.getJSONObject("dialog").getJSONObject("engine").getJSONObject("model").getJSONObject("binary").getJSONObject("lora")
        assertEquals("worker", lora.getJSONArray("adapters").getJSONObject(0).getString("name"))
        assertEquals("/d/lora-plan.bin", lora.getJSONArray("adapters").getJSONObject(1).getJSONArray("bin-sections").getString(0))
        assertEquals("/d/m.bin", c.getJSONObject("dialog").getJSONObject("engine").getJSONObject("model").getJSONObject("binary").getJSONArray("ctx-bins").getString(0))
    }

    @Test fun aLoraBlockFromTheBuildIsKept() {
        val base = """{"dialog":{"engine":{"model":{"binary":{"ctx-bins":["m.bin"],"lora":{"version":1,"adapters":[{"version":1,"name":"worker","bin-sections":["w.bin"]}]}}}}}}"""
        val lora = org.json.JSONObject(AiGenie.config(base, "/d", listOf("worker", "plan"))).getJSONObject("dialog").getJSONObject("engine")
            .getJSONObject("model").getJSONObject("binary").getJSONObject("lora")
        assertEquals(1, lora.getJSONArray("adapters").length())
        assertEquals("/d/w.bin", lora.getJSONArray("adapters").getJSONObject(0).getJSONArray("bin-sections").getString(0))
    }

    @Test fun eachTurnIsReportedForTheChat() {
        val f = object : AiGenie.Runtime {
            override fun reset() = true
            override fun applyLora(name: String) = name != "judge"
            override fun query(prompt: String, maxTokens: Int): String? = "ok"
            override fun lastError() = "Genie 1003"
            override fun stats() = longArrayOf(850, 2000, 40)
        }
        val g = AiGenie(f, listOf("worker", "judge")); val seen = mutableListOf<String>()
        g.onTurn = { seen += it.line() }
        g.generate("a", 0, 10); g.generate("b", 0, 10); g.generate("c", 1, 10)
        assertEquals("NPU worker · applyLora 850 µs · query 2000 ms · 40 tok · 20.0 tok/s", seen[0])
        assertEquals("NPU worker · query 2000 ms · 40 tok · 20.0 tok/s", seen[1])
        assertTrue(seen[2], seen[2].contains("ERROR applyLora: Genie 1003"))
    }

    /** Owner 2026-12-08: the Genie build of the full stage 2 has a context of 8192 (CL 8192); the LiteRT NPU build has 4096.
     *  The chat prompt is fitted to the window the loaded bundle really has, so the size is read from its config. */
    @Test fun contextSizeComesFromTheBundleConfig() {
        assertEquals(8192, AiGenie.contextSize("""{"dialog":{"context":{"version":1,"size":8192,"n-vocab":262144}}}"""))
        assertEquals(0, AiGenie.contextSize("""{"dialog":{}}"""))
        assertEquals(0, AiGenie.contextSize("not json"))
    }

    @Test fun the8192WindowKeepsTheFullPromptThe4096OneCannot() {
        // owner 2026-12-18: real Gemma 4 tokens; the prompt (1,667) + solidsketch-commands (1,259) + recipe-crank-shaft (1,072)
        // pass a 4,096 window's room (2,996) but fit 8,192
        val all = AiSkills.fromDir(java.io.File(System.getProperty("ss.root") ?: "..", "app/src/debug/assets/ai/skills"))
        val skills = listOf("solidsketch-commands", "recipe-crank-shaft")
            .joinToString("") { n -> all.first { it.name == n }.let { "\n# Skill: ${it.name}\n${it.body}\n" } }
        val req = "make a box 10 x 10 x 10"
        val c = AiGenie.contextSize("""{"dialog":{"context":{"size":8192}}}""")
        assertTrue("4096 cannot keep the full prompt", AiAgent.fitSystem(req, 4096, skills).kind != "full")
        assertEquals("full", AiAgent.fitSystem(req, c, skills).kind)
    }

    /** Owner 2026-12-12 (ai-log.txt: "draw circle" -> "The AI service is not connected", no Genie query): with the Genie
     *  bundle the LiteRT service is never connected, so a plain chat agent (role null) must go to Genie, not to it. */
    @Test fun chatAgentGoesToGenieWhenTheAiServiceIsNotConnected() {
        val f = Fake(); val lm = AiLlama(AiGenie(f, listOf("worker")), listOf(AiLlama.Role.WORKER))
        var mainCalls = 0
        val main = object : AiAgents.Model {
            override fun open(id: String, system: String) {}
            override fun send(id: String, text: String): String { mainCalls++; error("The AI service is not connected") }
            override fun close(id: String) {}
        }
        val m = AiLlama.team(main, lm, liaisonToo = false, mainUsable = false)
        m.open("r1-agent-1", "system"); m.open("r1-liaison", "system")
        assertTrue(m.send("r1-agent-1", "draw circle").startsWith("{\"tool\""))
        assertTrue(m.send("r1-liaison", "draw circle").startsWith("{\"tool\""))
        assertEquals(0, mainCalls)
        assertEquals(2, f.calls.count { it.startsWith("query:") })
        // with the service connected the coordinator keeps plain chat agents (unchanged)
        assertTrue(AiLlama.team(main, lm, liaisonToo = false, mainUsable = true) is AiLlama.Route)
        assertTrue(AiLlama.team(null, lm, liaisonToo = false) === lm)
    }
}

/** The stage 2 bundle's genie_config.json (agent 3's build) turned into the phone's config: every file name absolute (Genie resolves from "/"). */
class AiGenieConfigTest {
    private val base = """{"dialog":{"tokenizer":{"version":1,"path":"tokenizer.json"},"engine":{"backend":{"type":"QnnHtp","QnnHtp":{"version":1}},
      "model":{"type":"binary","binary":{"ctx-bins":["m.bin"],"lora":{"version":1,"alpha-tensor-name":"lora_alpha","lora-version":2,"adapters":[]}}}},
      "embedding":{"type":"lut","lut-path":"./embedding_int16_lut.bin"},"perlayer-embedding":{"type":"lut","lut-path":"./embed_token_int8_lut.bin"}}}"""

    @Test fun everyFileNameIsAbsoluteAndTheEmptyLoraBlockIsGone() {
        val c = org.json.JSONObject(AiGenie.config(base, "/d", emptyList())).getJSONObject("dialog")
        assertEquals("/d/tokenizer.json", c.getJSONObject("tokenizer").getString("path"))
        assertEquals("/d/m.bin", c.getJSONObject("engine").getJSONObject("model").getJSONObject("binary").getJSONArray("ctx-bins").getString(0))
        assertEquals("/d/embedding_int16_lut.bin", c.getJSONObject("embedding").getString("lut-path"))
        assertEquals("/d/embed_token_int8_lut.bin", c.getJSONObject("perlayer-embedding").getString("lut-path"))
        assertEquals("/d/htp_backend_ext_config.json", c.getJSONObject("engine").getJSONObject("backend").getString("extensions"))
        assertTrue(!c.getJSONObject("engine").getJSONObject("model").getJSONObject("binary").has("lora"))
    }

    private val four = """{"dialog":{"engine":{"model":{"binary":{"ctx-bins":["m.bin"],"lora":{"version":1,"alpha-tensor-name":"lora_scale","lora-version":2,"adapters":[
      {"version":1,"name":"worker","path":"lora-worker.bin"},{"version":1,"name":"retry","path":"lora-retry.bin"},{"version":1,"name":"judge","path":"lora-judge.bin"},{"version":1,"name":"plan","path":"lora-plan.bin"}]}}}}}}"""
    // owner 2026-12-09: the LoRA-free bundle (npu-nolora build): genie_config.json has NO lora block and no lora-<role>.bin; the app must add none
    @Test fun aBundleWithoutLoraBlockStaysWithoutOneAndKeepsAbsolutePaths() {
        val noLora = """{"dialog":{"tokenizer":{"path":"tokenizer.json"},"engine":{"backend":{"type":"QnnHtp"},"model":{"type":"binary","binary":{"version":1,"ctx-bins":["m.bin"]}}}}}"""
        val b = bin(AiGenie.config(noLora, "/d", emptyList()))
        assertTrue(!b.has("lora")); assertEquals("/d/m.bin", b.getJSONArray("ctx-bins").getString(0))
    }

    private fun bin(c: String) = org.json.JSONObject(c).getJSONObject("dialog").getJSONObject("engine").getJSONObject("model").getJSONObject("binary")

    @Test fun adaptersWithoutFilesAreDroppedAndAnEmptyBlockGoes() {
        assertTrue(!bin(AiGenie.config(four, "/d", emptyList())).has("lora"))
        val one = bin(AiGenie.config(four, "/d", listOf("judge"))).getJSONObject("lora").getJSONArray("adapters")
        assertEquals(1, one.length()); assertEquals("/d/lora-judge.bin", one.getJSONObject(0).getString("path"))
    }

    // owner 2026-12-11 phone log: the engine's "Model Init complete" is followed straight by "model destruct", no error line;
    // config-only tries in ONE launch, each one step toward the SDK's gemma4 example, so only base.apk changes (no 5 GB download)
    private val phone = """{"dialog":{"engine":{"backend":{"type":"QnnHtp","QnnHtp":{"version":1,"enable-graph-switching":true,"allow-async-init":true,"mmap-budget":40}},
      "model":{"type":"binary","binary":{"ctx-bins":["/d/m.bin"]}}},"embedding":{"type":"lut","lut-path":"/d/e.bin"},"perlayer-embedding":{"type":"lut","lut-path":"/d/p.bin"}}}"""
    private fun dlg(c: String) = org.json.JSONObject(c).getJSONObject("dialog")
    private fun htp(c: String) = dlg(c).getJSONObject("engine").getJSONObject("backend").getJSONObject("QnnHtp")

    @Test fun configTriesChangeOneThingAtATimeTowardTheSdkExample() {
        val v = AiGenie.variants(phone)
        assertEquals(5, v.size)
        assertEquals(5, v.map { it.second }.distinct().size); assertEquals(5, v.map { it.first }.distinct().size)
        assertTrue(v.none { it.second == phone })
        assertEquals(false, htp(v[0].second).getBoolean("enable-graph-switching")); assertEquals(true, htp(v[0].second).getBoolean("allow-async-init"))
        assertTrue(v.drop(1).all { !htp(it.second).getBoolean("enable-graph-switching") && !htp(it.second).getBoolean("allow-async-init") })
        assertEquals(0, htp(v[2].second).getInt("mmap-budget")); assertEquals(40, htp(v[3].second).getInt("mmap-budget"))
        assertTrue(dlg(v[3].second).has("embedding") && !dlg(v[3].second).has("perlayer-embedding"))
        assertTrue(!dlg(v[4].second).has("embedding") && !dlg(v[4].second).has("perlayer-embedding"))
        assertTrue(v.take(3).all { dlg(it.second).has("embedding") && dlg(it.second).has("perlayer-embedding") })
        assertTrue(v.all { bin(it.second).getJSONArray("ctx-bins").getString(0) == "/d/m.bin" })
    }

    @Test fun aConfigWithoutAnHtpBlockStillGetsDifferentTries() {
        val bare = """{"dialog":{"engine":{"backend":{"type":"QnnHtp"},"model":{"type":"binary","binary":{"ctx-bins":["/d/m.bin"]}}}}}"""
        val v = AiGenie.variants(bare)
        assertTrue(v.none { it.second == bare })
        assertEquals(false, htp(v[0].second).getBoolean("enable-graph-switching"))
    }

    @Test fun theTriesRunOnlyWhenGenieItselfRefusedTheDialog() {
        assertTrue(AiGenie.triesHelp("GenieDialog_create -1"))
        assertTrue(!AiGenie.triesHelp("dlopen libGenie.so: not found"))
        assertTrue(!AiGenie.triesHelp("GenieDialogConfig_createFromJson 3"))
    }

    // owner 2026-12-11 12:33 UTC: the shared file is the whole log, never cut (plain text, gzip only when big)
    @Test fun theLogFileKeepsEveryLineOfEveryTryAndTheLogcat() {
        val genie = (1..30000).joinToString("\n") { "L5 verbose line $it" } + "\nSS call 4 GenieDialog_create status -1"
        val logcat = (1..5000).joinToString("\n") { "12-11 12:00:00.000 1 2 E adsprpc : line $it" }
        val text = AiGenie.fullLog("summary", "step 1 ok", "GenieDialog_create -1", "2.52", genie, logcat)
        assertTrue(text.contains("L5 verbose line 1\n") && text.contains("L5 verbose line 15000\n") && text.contains("L5 verbose line 30000\n"))
        assertTrue(text.contains("SS call 4 GenieDialog_create status -1") && text.contains("adsprpc : line 5000"))
        assertFalse(text.contains("cut"))
        val (small, sb) = AiGenie.logFile("abc\n")
        assertEquals("genie-log.txt", small); assertEquals("abc\n", String(sb))
        val (big, bb) = AiGenie.logFile(text, plainMax = 1000)
        assertEquals("genie-log.txt.gz", big)
        assertEquals(text, java.util.zip.GZIPInputStream(bb.inputStream()).readBytes().toString(Charsets.UTF_8))
        assertTrue(bb.size < text.length)
        assertEquals("genie-log.txt", AiGenie.logFile(text).first)   // the real limit (4 MB) keeps this plain
    }

    @Test fun logDigestKeepsTheCountErrorsWarningsAndTheLastLines() {
        val log = "genie log lines seen: 33\n" + (1..30).joinToString("\n") { "L4 line $it" } + "\nL1 boom\nL2 warn\nL4 last\n"
        val d = AiGenie.logDigest(log, 3)
        assertEquals(listOf("genie log lines seen: 33", "L1 boom", "L2 warn", "L4 last"), d)
        assertEquals(listOf("genie log lines seen: 33", "L4 line 1", "L4 line 2"), AiGenie.logDigest("genie log lines seen: 33\nL4 line 1\nL4 line 2", 5))
    }

    @Test fun theBackendExtensionsFileIsTheSdksAndKeepEmptyLoraKeepsTheBlock() {
        val c = org.json.JSONObject(AiGenie.EXT_JSON).getJSONArray("devices").getJSONObject(0).getJSONArray("cores").getJSONObject(0)
        assertEquals("burst", c.getString("perf_profile")); assertEquals(100, c.getInt("rpc_control_latency"))
        assertTrue(bin(AiGenie.config(base, "/d", emptyList(), keepEmptyLora = true)).has("lora"))
    }

    @Test fun missingFilesAreNamed() {
        val d = java.nio.file.Files.createTempDirectory("g").toFile()
        java.io.File(d, "m.bin").writeText("x")
        val m = AiGenie.missingFiles(AiGenie.config(base, d.path, emptyList()))
        assertTrue(m.toString(), m.any { it.endsWith("tokenizer.json") } && m.any { it.endsWith("embedding_int16_lut.bin") } && m.none { it.endsWith("m.bin") })
    }

    // owner 2026-12-09 (phone: GenieDialog_create -1, the log line was cut off): the failure report keeps the WHOLE Genie log text and lists lib/arm64-v8a
    @Test fun failureReportKeepsTheFullLogAndTheLibListing() {
        val long = "L3 QnnDsp <I> " + "x".repeat(3000)
        val r = AiGenie.failureReport("GenieDialog_create -1", listOf("L2 first", long, "L1 last").joinToString("\n"), "libGenie.so 100, libQnnHtp.so 200")
        assertTrue(r.contains("GenieDialog_create -1")); assertTrue(r.contains("libGenie.so 100, libQnnHtp.so 200"))
        assertTrue("long line kept whole", r.contains(long)); assertTrue(r.contains("3 lines")); assertTrue(r.indexOf("L2 first") < r.indexOf("L1 last"))
        assertTrue(AiGenie.failureReport("e", "", "none").contains("0 lines"))
    }

    @Test fun libListingNamesFilesWithSizesAndSaysWhenTheFolderIsMissing() {
        val d = java.nio.file.Files.createTempDirectory("libs").toFile()
        java.io.File(d, "libb.so").writeBytes(ByteArray(5)); java.io.File(d, "liba.so").writeBytes(ByteArray(7))
        assertEquals("liba.so 7, libb.so 5", AiGenie.libListing(d)); assertEquals("(no folder)", AiGenie.libListing(java.io.File(d, "nope")))
        assertEquals("(none)", AiGenie.libListing(null)); d.deleteRecursively()
    }

    // owner 2026-12-09: the QAIRT version of the ctx bin and libGenie goes into the log
    @Test fun qairtVersionsAreFoundInBinaryFiles() {
        val f = java.io.File.createTempFile("ctx", ".bin")
        val junk = ByteArray(70000) { (it % 7).toByte() }
        f.writeBytes(junk + "xx v2.44.0.260225143659 yy".toByteArray() + junk + "\u0000QNN v2.52.0.261104115025\u0000".toByteArray())
        assertEquals(listOf("2.44.0.260225143659", "2.52.0.261104115025"), AiGenie.qairtVersions(f))
        f.writeBytes(ByteArray(10) + "2.52.0.26".toByteArray()); assertEquals(emptyList<String>(), AiGenie.qairtVersions(f))
        assertEquals(emptyList<String>(), AiGenie.qairtVersions(java.io.File(f.path + ".none"))); f.delete()
        // a version split over the read-chunk boundary is still found
        val g = java.io.File.createTempFile("ctx2", ".bin"); g.writeBytes(ByteArray(65536 - 8) + "v2.52.0.261104115025".toByteArray())
        assertEquals(listOf("2.52.0.261104115025"), AiGenie.qairtVersions(g)); g.delete()
    }

    @Test fun fullLogTextHasHeaderStepsErrorAndVersions() {
        val r = AiGenie.fullLog("Genie bundle: state failed", "10:00:01 step 1 ok\n10:00:02 genie log try 1: L3 x\n", "try 1: -1; try 2: -1", "ctx bin 2.52.0.261104115025; libGenie sha256 abc")
        assertTrue(r.startsWith("Genie bundle: state failed")); assertTrue(r.contains("genie log try 1: L3 x")); assertTrue(r.contains("try 1: -1; try 2: -1"))
        assertTrue(r.contains("ctx bin 2.52.0.261104115025")); assertTrue(r.endsWith("\n"))
    }

    @Test fun chatLogKeepsEverySectionUncutAndSavesAsAiLog() {
        val cat = (1..5000).joinToString("\n") { "logcat line $it" }
        val t = AiGenie.chatLog("ready", listOf("you: draw a circle", "bot: → the model"), "step 3 ok", "SS call 5 query status 0", cat)
        assertTrue(t.contains("you: draw a circle") && t.contains("step 3 ok") && t.contains("SS call 5 query status 0"))
        assertTrue(t.contains("logcat line 1\n") && t.contains("logcat line 5000\n"))
        assertEquals("ai-log.txt", AiGenie.logFile(t, base = "ai-log").first)
        assertEquals("ai-log.txt.gz", AiGenie.logFile(t, plainMax = 10, base = "ai-log").first)
        assertEquals("genie-log.txt", AiGenie.logFile("x").first)
    }

}
