package com.solidsketchapp.app.ai

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Owner 2026-12-07 ~05:00 Cairo (stage2_lessons option b, the stage 2 typed-request test: commands 3/34): typed-request
 *  command rows. 8 commands (extrude, copy, loft, fillet, hole, pattern, revolve, sweep) x English / Egyptian Arabic with
 *  fresh numbers; each row = the agent conversation the app opens for a typed request (one agent, the whole request as
 *  its task, all tools, skills chosen within the 4096-token budget, the body list before the task) and the first correct
 *  tool call. Checked here: the system and first message equal what AiAgents really opens and sends, and every gold call
 *  passes AiAgent.validate. AI_CMD_ROWS_OUT=dir [AI_CMD_ROWS_N=8] writes turns.jsonl + systems.json (factory layout). */
class AiCommandRowsTest {
    private val root = File(System.getProperty("ss.root") ?: "..")
    private val skills by lazy { AiSkills.trainable(AiSkills.fromDir(File(root, "app/src/debug/assets/ai/skills"))) }

    /** One typed request: [text], the bodies already there ([bodies]: name to the app's description), the gold call. */
    class Req(val cmd: String, val lang: String, val text: String, val bodies: List<Pair<String, String>>, val gold: String)

    private fun f(v: Double) = AiCommands.f(v)
    private fun desc(w: Double, d: Double, h: Double) = "%.1f x %.1f x %.1f mm at x 0.0, y 0.0, z 0.0..%.1f".format(java.util.Locale.US, w, d, h, h)

    /** The requests of sample [n] (fresh numbers from its seed). */
    fun requests(n: Int): List<Req> {
        val r = java.util.Random(7_000_003L * n + 11)
        fun pick(lo: Int, hi: Int, step: Int = 5) = (lo + step * r.nextInt((hi - lo) / step + 1)).toDouble()
        val w = pick(20, 120, 1); val d = pick(20, 80, 1); val h = pick(5, 40, 1); val dia = pick(10, 60, 2); val hc = pick(10, 60, 1)
        val box = listOf("Box 1" to desc(w, d, h)); val cyl = listOf("Cylinder 1" to desc(dia, dia, hc))
        val rr = pick(1, 6, 1) + (if (r.nextBoolean()) 0.5 else 0.0); val hd = pick(4, 16, 1); val nn = 3 + r.nextInt(5); val step = pick(12, 45, 1)
        val ri = pick(10, 35, 1); val t = pick(3, 14, 1); val L = pick(30, 140, 1); val sd = pick(5, 20, 1); val top = pick(5, 30, 1)
        val out = ArrayList<Req>()
        fun both(cmd: String, en: String, ar: String, b: List<Pair<String, String>>, gold: String) { out += Req(cmd, "en", en, b, gold); out += Req(cmd, "ar", ar, b, gold) }
        val rect = "[[${f(-w / 2)},${f(-d / 2)},${f(w / 2)},${f(-d / 2)}],[${f(w / 2)},${f(-d / 2)},${f(w / 2)},${f(d / 2)}],[${f(w / 2)},${f(d / 2)},${f(-w / 2)},${f(d / 2)}],[${f(-w / 2)},${f(d / 2)},${f(-w / 2)},${f(-d / 2)}]]"
        both("extrude", "Draw a rectangle ${f(w)} by ${f(d)} centred on the origin and extrude it ${f(h)} mm up.", "ارسم مستطيل ${f(w)} في ${f(d)} في النص عند الأصل واعمله extrude لفوق ${f(h)} مم.", emptyList(),
            """{"tool":"sketchExtrude","origin":[0,0,0],"u":[1,0,0],"v":[0,1,0],"lines":$rect,"circles":[],"arcs":[],"from":0,"to":${f(h)},"op":"new"}""")
        both("copy", "Copy Box 1 once, ${f(step)} mm further along X.", "انسخ Box 1 مرة واحدة على بعد ${f(step)} مم على X.", box,
            """{"tool":"linearPattern","body":"Box 1","n":2,"dx":${f(step)},"dy":0,"dz":0}""")
        both("loft", "Make a loft from a circle of diameter ${f(dia)} at z = 0 to a circle of diameter ${f(dia / 2)} at z = ${f(hc)}.", "اعمل loft من دايرة قطرها ${f(dia)} عند z = 0 لدايرة قطرها ${f(dia / 2)} عند z = ${f(hc)}.", emptyList(),
            """{"tool":"loft","sections":[[0,${f(dia)}],[${f(hc)},${f(dia / 2)}]]}""")
        both("fillet", "Round all the edges of Box 1 with radius ${f(rr)}.", "دوّر كل حروف Box 1 بنص قطر ${f(rr)}.", box,
            """{"tool":"fillet","body":"Box 1","r":${f(rr)},"edges":"all"}""")
        both("hole", "Drill a through hole of diameter ${f(hd)} in the middle of Box 1.", "اعمل خرم نافذ قطره ${f(hd)} في نص Box 1.", box,
            """{"tool":"hole","body":"Box 1","d":${f(hd)},"axis":"z","x":0,"y":0,"z":0,"depth":0,"cbore":0,"cdepth":0}""")
        both("pattern", "Repeat Cylinder 1 $nn times in a row along X, ${f(step)} mm apart.", "كرر Cylinder 1 $nn مرات في صف على X، المسافة بينهم ${f(step)} مم.", cyl,
            """{"tool":"linearPattern","body":"Cylinder 1","n":$nn,"dx":${f(step)},"dy":0,"dz":0}""")
        both("revolve", "Revolve a rectangle ${f(t)} wide and ${f(top)} tall, its inner side ${f(ri)} mm from the Z axis, a full turn around Z.", "لف مستطيل عرضه ${f(t)} وطوله ${f(top)}، جنبه الداخلي على بعد ${f(ri)} مم من محور Z، لفة كاملة حوالين Z.", emptyList(),
            """{"tool":"revolve","profile":[[${f(ri)},0],[${f(ri + t)},0],[${f(ri + t)},${f(top)}],[${f(ri)},${f(top)}]],"deg":360}""")
        both("sweep", "Sweep a circle of diameter ${f(sd)} along a straight path ${f(L)} mm long along X.", "اعمل sweep لدايرة قطرها ${f(sd)} على مسار مستقيم طوله ${f(L)} مم على X.", emptyList(),
            """{"tool":"sweep","d":${f(sd)},"path":[[0,0,0],[${f(L)},0,0]]}""")
        return out
    }

    /** The system prompt and first message the app opens for typed request [q] (EditorActivity.aiRun's whole()). */
    fun prompt(q: Req): Pair<String, String> {
        val t = AiPlan.Task(q.text.take(40), q.text, AiAgent.TOOLS.map { it.name }, AiPlan.Target.Region(0.0, 0.0, 0.0, 2.0e6))
        val a = AiAgents.Agent(1, 1, t, null, "r1-agent-1")
        val block = AiSkills.promptBlock(AiSkills.choose(skills, t.task, emptyList(), AiAgent.skillsBudget(-1)))
        val list = AiAgent.bodyList(q.bodies, null)
        return (AiAgent.questionSystem(block) ?: (AiAgents.system(a) + block)) to "$list\nTask: ${q.text}"
    }

    @Test fun theRowsAreWhatTheAppOpensAndSends() {
        for (q in requests(1).filter { it.lang == "en" && (it.cmd == "fillet" || it.cmd == "extrude") } + requests(2).filter { it.lang == "ar" && it.cmd == "hole" }) {
            val opened = HashMap<String, String>(); val sent = ArrayList<String>()
            val model = object : AiAgents.Model {
                override fun open(id: String, system: String) { opened[id] = system }
                override fun send(id: String, text: String): String { sent += text; return if (sent.size == 1) q.gold else "{\"answer\":\"done\"}" }
                override fun close(id: String) {}
            }
            val ag = AiAgents(model, object : AiAgents.Listener { override fun changed(a: AiAgents.Agent) {} })
            ag.skills = { a -> AiSkills.promptBlock(AiSkills.choose(skills, a.task.task, emptyList(), AiAgent.skillsBudget(-1))) }
            ag.bodies = { AiAgent.bodyList(q.bodies, null) }
            val list = ag.agents(listOf(AiPlan.Task(q.text.take(40), q.text, AiAgent.TOOLS.map { it.name }, AiPlan.Target.Region(0.0, 0.0, 0.0, 2.0e6))), "r1") { null }
            ag.runAll(list, { object : AiAgent.Host { override fun beginChange() {}; override fun exec(call: AiAgent.Call) = "created \"Body 2\"" } })
            val (sys, first) = prompt(q)
            assertEquals("${q.cmd} ${q.lang}: system", opened.values.single(), sys)
            assertEquals("${q.cmd} ${q.lang}: first message", sent.first(), first)
        }
    }

    @Test fun everyGoldCallPassesTheAppsGrammar() {
        for (n in 1000..1009) for (q in requests(n)) {
            val p = AiAgent.validate(q.gold)
            assertTrue("${q.cmd} ${q.lang} #$n: ${q.gold} -> $p", p is AiAgent.Parsed.Tool)
        }
        val all = (1000..1007).flatMap { requests(it) }
        assertEquals(8, all.map { it.cmd }.toSet().size); assertEquals(setOf("en", "ar"), all.map { it.lang }.toSet())
        val firsts = all.map { prompt(it).second + it.gold }.toSet()
        assertTrue("fresh numbers: ${firsts.size} distinct rows of ${all.size}", firsts.size >= all.size * 9 / 10)
        assertTrue("numbers differ between samples", requests(1000)[0].text != requests(1001)[0].text)
    }

    @Test fun writeRows() {
        val dir = System.getenv("AI_CMD_ROWS_OUT") ?: return
        val out = File(root, dir).apply { mkdirs() }; val n = System.getenv("AI_CMD_ROWS_N")?.toIntOrNull() ?: 8
        val systems = LinkedHashMap<String, String>(); val sb = StringBuilder()
        for (k in 1000 until 1000 + n) for (q in requests(k)) {
            val (sys, first) = prompt(q); val hsh = Integer.toHexString(sys.hashCode()); systems[hsh] = sys
            sb.append(JSONObject().put("sample", "cmd_${q.cmd}_${q.lang}/$k").put("split", "train").put("kind", "command:${q.cmd}").put("lang", q.lang)
                .put("sys", hsh).put("prompt", first).put("answer", q.gold).toString()).append('\n')
        }
        File(out, "turns.jsonl").writeText(sb.toString()); File(out, "systems.json").writeText(JSONObject(systems as Map<*, *>).toString())
        println("command rows: ${sb.lines().count { it.isNotBlank() }} into $out")
    }
}
