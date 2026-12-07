package com.solidsketchapp.app.ai

import org.json.JSONObject

/** AI team (owner 2026-12-06, docs/ai/IN-APP-AGENTS.md): the liaison's side of a request. Plain Kotlin (org.json) for the
 *  JVM tests.
 *  - [optIn]: the team runs only when the user asks for it (never chosen by length or content).
 *  - [split]: the request cut into steps done in order, each piece a dictionary command ([AiCommands.parse]) or a team
 *    phrase ([phrase]: extrude a rectangle / circle, copy); null when a piece is neither (then the model plans).
 *  - [prompt] / [parse]: the model's plan, checked.
 *  - [control]: the chat's controls while a team runs (status, pause, resume, cancel, skip, retry, interval, change, add).
 *  Copy is a team operation ([Op.Copy]); the model's tools and grammar are not changed (the training data stays valid). */
object AiTeamPlan {
    const val MAX_STEPS = 8
    /** The gap between copies (mm) when the user names none. */
    const val COPY_GAP = 10.0

    sealed class Op {
        /** One checked tool call of the app ([AiAgent.Call]). */
        data class Tool(val call: AiAgent.Call, val line: String) : Op()
        /** [n] new separate bodies, each a copy of [body] moved by its size along [axis] plus [gap] (k times for copy k). */
        data class Copy(val body: String, val n: Int, val axis: Char, val gap: Double) : Op()
    }

    /** What the reviewer expects of a step: the change of the body count, the added volume (mm3; null: not checked). */
    data class Expect(val bodies: Int? = null, val volume: Double? = null,
                      /** The size (X, Y, Z mm) of what the step makes, as its text names it (a disc: d, d, thickness). */
                      val size: DoubleArray? = null)

    /** One step: [ops] run directly (no model); empty = a model step for the worker ([text] is its instruction). */
    data class Step(val title: String, val text: String, val ops: List<Op>, val expect: Expect?)

    sealed class Parsed {
        data class Steps(val steps: List<Step>) : Parsed()
        data class Invalid(val why: String) : Parsed()
    }

    sealed class Control {
        object Status : Control() { override fun toString() = "Status" }
        object Pause : Control() { override fun toString() = "Pause" }
        object Resume : Control() { override fun toString() = "Resume" }
        object Cancel : Control() { override fun toString() = "Cancel" }
        object Skip : Control() { override fun toString() = "Skip" }
        object Retry : Control() { override fun toString() = "Retry" }
        /** Minutes between statuses; 0 = off. */
        data class Interval(val minutes: Int) : Control()
        data class Change(val step: Int, val text: String) : Control()
        data class Add(val text: String) : Control()
    }

    private fun d(s: String) = AiPlan.digits(s)
    fun arabic(s: String) = s.any { it in '؀'..'ۿ' }
    private fun f(v: Double) = if (v == Math.rint(v)) v.toLong().toString() else "%.1f".format(java.util.Locale.US, v)

    // ---- opt-in ----
    private val OPT_IN = Regex("^\\s*(?:team|فريق|فرقة|اشتغل(?:وا)?\\s+(?:ب|كـ\\s*)?فريق|اشتغل\\s+بالفريق|قس[ّ]?م\\s+الشغل\\s+على\\s+(?:ال)?عمال|" +
        "(?:work|do\\s+it)\\s+as\\s+a\\s+team|use\\s+the\\s+team)\\s*[:：،,\\-]\\s*(.+)$", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))

    /** The request after the user's opt-in words ("team: ...", "فريق: ...", "اشتغل بفريق: ...", "قسّم الشغل على عمال: ..."),
     *  or null: a normal request (it runs as before, however long it is). */
    fun optIn(text: String): String? = OPT_IN.find(text)?.groupValues?.get(1)?.trim()?.takeIf { it.isNotEmpty() }

    // ---- the split ----
    private val PIECES = Regex("\\s*(?:;|؛|\\n|،|,?\\s*\\band then\\b|,?\\s*\\bthen\\b|,\\s*and\\b)\\s*|\\s+(?:ثم|وبعدين|بعدين|وبعد كده|وبعدها)\\s+")

    private val LEAD = Regex("^(?:and then|then|and|ثم|وبعدين|بعدين|وبعد كده|وبعدها)\\s+", RegexOption.IGNORE_CASE)

    fun pieces(text: String): List<String> = PIECES.split(text.trim()).map { LEAD.replace(it.trim().trim(',', '.', '،').trim(), "").trim() }.filter { it.isNotEmpty() }

    /** The request as steps in order, without the model; null if a piece is not a dictionary command or a team phrase. */
    fun split(text: String, bodies: List<String> = emptyList()): List<Step>? {
        val ps = pieces(text)
        if (ps.isEmpty() || ps.size > MAX_STEPS) return null
        return ps.map { stepOf(it, bodies) ?: return null }
    }

    /** Several pieces where some are not exact: each exact piece runs directly, each other piece is a model step for the
     *  worker (no planner turn: a small model splits badly, the user's own "then" is the split). Null for one piece. */
    fun mixed(text: String, bodies: List<String> = emptyList()): List<Step>? {
        val ps = pieces(text)
        if (ps.size < 2 || ps.size > MAX_STEPS) return null
        return ps.map { stepOf(it, bodies) ?: whole(it) }
    }

    /** One piece as a step with exact operations, or null. */
    fun stepOf(piece: String, bodies: List<String> = emptyList()): Step? {
        val ar = arabic(piece)
        phrase(piece)?.let { op -> return Step(title(op, ar), piece, listOf(op), expectOf(listOf(op))) }
        val r = AiCommands.parse(piece, bodies) as? AiCommands.Result.Direct ?: return null
        val ops = r.calls.mapIndexed { i, c -> Op.Tool(c, r.lines[i]) }
        return Step(piece.take(48), piece, ops, expectOf(ops))
    }

    private fun title(op: Op, ar: Boolean): String = when (op) {
        is Op.Copy -> if (ar) "نسخ ${if (op.body == "last") "الأخير" else op.body} ${op.n} ${if (op.n == 1) "مرة" else "مرات"}" else "Copy ${op.body} ${op.n} ${if (op.n == 1) "time" else "times"}"
        is Op.Tool -> when (val c = op.call) {
            is AiAgent.Call.SketchExtrude -> if (c.circles.size >= 3) (if (ar) "بثق دائرة قطر ${f(2 * c.circles[2])} بارتفاع ${f(c.to - c.from)}" else "Extrude circle d ${f(2 * c.circles[2])} ${f(c.to - c.from)} mm")
                else { val (w, dd) = rectSize(c); if (ar) "بثق مستطيل ${f(w)} x ${f(dd)} بارتفاع ${f(c.to - c.from)}" else "Extrude ${f(w)} x ${f(dd)} rectangle ${f(c.to - c.from)} mm" }
            else -> op.line.take(48)
        }
    }

    private fun rectSize(c: AiAgent.Call.SketchExtrude): Pair<Double, Double> {
        val xs = c.lines.filterIndexed { i, _ -> i % 2 == 0 }; val ys = c.lines.filterIndexed { i, _ -> i % 2 == 1 }
        return (xs.maxOrNull() ?: 0.0) - (xs.minOrNull() ?: 0.0) to (ys.maxOrNull() ?: 0.0) - (ys.minOrNull() ?: 0.0)
    }

    private const val N = "(-?\\d+(?:\\.\\d+)?)"
    private val AT = Regex("(?i)\\s*(?:at|عند)\\s+((?:[xyz]\\s*=?\\s*-?\\d+(?:\\.\\d+)?\\s*,?\\s*)+)")
    private val PAIR = Regex("(\\d+(?:\\.\\d+)?)\\s*(?:x|×|\\*|في)\\s*(\\d+(?:\\.\\d+)?)")

    /** A team phrase: "extrude a 40x20 rectangle 10 mm", "extrude a circle d 30 by 10", "copy it twice", Arabic too. */
    fun phrase(piece: String): Op? {
        var t = d(piece.lowercase()).replace('،', ',')
        var x = 0.0; var y = 0.0; var z = 0.0
        AT.find(t)?.let { m ->
            Regex("([xyz])\\s*=?\\s*(-?\\d+(?:\\.\\d+)?)").findAll(m.groupValues[1]).forEach {
                val v = it.groupValues[2].toDouble(); when (it.groupValues[1]) { "x" -> x = v; "y" -> y = v; else -> z = v } }
            t = t.removeRange(m.range)
        }
        copy(t)?.let { return it }
        val extrude = Regex("extrud|بثق|ابثق|اطلع|طلع|طلّع|ارفع|بارتفاع|ارتفاع|height|\\bby\\b|\\bh\\b").containsMatchIn(t)
        if (Regex("rectangle|مستطيل").containsMatchIn(t) && extrude) {
            val p = PAIR.find(t) ?: return null
            val w = p.groupValues[1].toDouble(); val dd = p.groupValues[2].toDouble()
            val rest = t.removeRange(p.range)
            val h = Regex(N).findAll(rest).map { it.value.toDouble() }.singleOrNull() ?: return null
            if (w <= 0 || dd <= 0 || h <= 0 || maxOf(w, dd, h) > AiAgent.MAX_MM) return null
            val ax = x - w / 2; val ay = y - dd / 2; val bx = x + w / 2; val by = y + dd / 2
            val lines = doubleArrayOf(ax, ay, bx, ay, bx, ay, bx, by, bx, by, ax, by, ax, by, ax, ay)
            val c = AiAgent.Call.SketchExtrude(doubleArrayOf(0.0, 0.0, z), doubleArrayOf(1.0, 0.0, 0.0), doubleArrayOf(0.0, 1.0, 0.0), lines, DoubleArray(0), 0.0, h, "new", "")
            return Op.Tool(c, "sketchExtrude rectangle ${f(w)} x ${f(dd)} 0..${f(h)}")
        }
        if (Regex("circle|دائرة|دايرة").containsMatchIn(t) && extrude) {
            val dm = Regex("(?:\\bd\\b|dia(?:meter)?|قطر)\\s*=?\\s*(\\d+(?:\\.\\d+)?)").find(t)
            val rm = Regex("(?:radius|\\br\\b|نصف قطر|نص قطر)\\s*=?\\s*(\\d+(?:\\.\\d+)?)").find(t)
            val r = dm?.groupValues?.get(1)?.toDouble()?.div(2) ?: rm?.groupValues?.get(1)?.toDouble() ?: return null
            val used = (dm ?: rm)!!.range
            val h = Regex(N).findAll(t.removeRange(used)).map { it.value.toDouble() }.singleOrNull() ?: return null
            if (r <= 0 || h <= 0 || maxOf(2 * r, h) > AiAgent.MAX_MM) return null
            val c = AiAgent.Call.SketchExtrude(doubleArrayOf(0.0, 0.0, z), doubleArrayOf(1.0, 0.0, 0.0), doubleArrayOf(0.0, 1.0, 0.0), DoubleArray(0), doubleArrayOf(x, y, r), 0.0, h, "new", "")
            return Op.Tool(c, "sketchExtrude circle d ${f(2 * r)} 0..${f(h)}")
        }
        return null
    }

    private val COPY = Regex("^(?:please\\s+)?(?:copy|duplicate|clone|انسخ(?:ه|ها|هم)?|نسخ|اعمل\\s+نسخ(?:ة|ه)?(?:\\s+من)?|كرر(?:ه|ها)?)(?=\\s|$)\\s*(.*)$")

    private fun copy(t0: String): Op.Copy? {
        val m = COPY.find(t0.trim()) ?: return null
        var t = " " + m.groupValues[1] + " "
        var axis = 'x'; var gap = COPY_GAP; var n = 1
        Regex("\\s(?:along|on|in|على|في\\s+اتجاه|ناحية)\\s+([xyz])\\b").find(t)?.let { axis = it.groupValues[1][0]; t = t.removeRange(it.range) + " " }
        Regex("\\s(?:gap|spacing|apart|مسافة|بمسافة|بينهم)\\s*=?\\s*(\\d+(?:\\.\\d+)?)\\s*(?:mm)?").find(t)?.let { gap = it.groupValues[1].toDouble(); t = t.removeRange(it.range) + " " }
        val count = Regex("\\s(?:(\\d+)\\s*(?:times|copies|x|مرات|مرة|نسخ|نسخة)|(once|twice|مرتين|مرة|مره|three times|four times))\\s").find(t)
        if (count != null) {
            n = count.groupValues[1].toIntOrNull() ?: when (count.groupValues[2]) { "twice", "مرتين" -> 2; "three times" -> 3; "four times" -> 4; else -> 1 }
            t = t.removeRange(count.range) + " "
        }
        if (n < 1 || n > 20) return null
        val name = t.trim().removePrefix("of ").trim().replace(Regex("^(?:واحدة|واحده|بس|only|more)$"), "").trim()
        val body = when {
            name.isEmpty() || name in setOf("it", "that", "this", "last", "the last one", "الأخير", "الاخير", "ده", "دي") -> "last"
            Regex("^[a-z]+ \\d+$").matches(name) -> name.split(' ').let { it[0].replaceFirstChar { c -> c.uppercase() } + " " + it[1] }
            else -> return null
        }
        return Op.Copy(body, n, axis, gap)
    }

    /** The volume [ops] add (mm3), when it can be known before they run; null otherwise. */
    fun addedVolume(ops: List<Op>): Double? {
        var v = 0.0
        for (o in ops) v += when (o) {
            is Op.Copy -> return null
            is Op.Tool -> when (val c = o.call) {
                is AiAgent.Call.Box -> c.w * c.d * c.h
                is AiAgent.Call.Block -> c.box().let { it.w * it.d * it.h }
                is AiAgent.Call.Cylinder -> Math.PI * c.dia * c.dia / 4 * c.h
                is AiAgent.Call.Sphere -> Math.PI / 6 * c.dia * c.dia * c.dia
                is AiAgent.Call.SketchExtrude -> if (c.op != "new") return null else if (c.circles.size >= 3 && c.lines.isEmpty()) Math.PI * c.circles[2] * c.circles[2] * (c.to - c.from)
                    else if (c.circles.isEmpty() && c.arcs.isEmpty()) rectSize(c).let { it.first * it.second } * (c.to - c.from) else return null
                is AiAgent.Call.Move, is AiAgent.Call.Rotate, AiAgent.Call.ListBodies, is AiAgent.Call.Calc -> 0.0
                else -> return null
            }
        }
        return v
    }

    /** The body count change of [ops], when known. */
    fun bodiesDelta(ops: List<Op>): Int? {
        var n = 0
        for (o in ops) n += when (o) {
            is Op.Copy -> o.n
            is Op.Tool -> when (val c = o.call) {
                is AiAgent.Call.Box, is AiAgent.Call.Block, is AiAgent.Call.Cylinder, is AiAgent.Call.Sphere, is AiAgent.Call.Prism,
                is AiAgent.Call.HexBolt, is AiAgent.Call.HexNut, is AiAgent.Call.Revolve, is AiAgent.Call.Loft, is AiAgent.Call.Sweep -> 1
                is AiAgent.Call.SketchExtrude -> if (c.op == "new") 1 else 0
                is AiAgent.Call.Combine, is AiAgent.Call.Delete -> -1
                else -> 0
            }
        }
        return n
    }

    fun expectOf(ops: List<Op>): Expect? = if (ops.isEmpty()) null else Expect(bodiesDelta(ops), addedVolume(ops))

    // ---- the model's plan ----
    fun prompt(request: String, bodies: String): String = buildString {
        append("You are the liaison of an AI team in SolidSketch (CAD). Split the user's request into steps done one after the ")
        append("other; each step works on the result of the steps before (\"it\" = the newest body). At most $MAX_STEPS steps.\n")
        append("Answer with exactly ONE line of JSON and nothing else:\n")
        append("{\"steps\":[{\"title\":\"<3 to 6 words>\",\"do\":\"<the full instruction for the worker>\",\"call\":<optional: ONE tool call>}]}\n")
        append("A call is {\"tool\":\"<name>\",...} with one of the tools: ").append(AiAgent.TOOLS.joinToString(", ") { it.name })
        append(", or {\"tool\":\"copy\",\"body\":\"last\",\"n\":<copies>} (separate copies side by side). Leave call out when the step needs several tools.\n")
        append("Units mm, Z up, ground z = 0. Bodies now: ").append(bodies.ifEmpty { "none" }).append('\n')
        append("The user wrote in ${AiPlan.language(request)}: write each title and do in ${AiPlan.language(request)}; keep the JSON keys and tool names in English.\n")
        append("Request: ").append(request)
    }

    /** The model's plan, checked: 1..[MAX_STEPS] steps with a title; a call must be a valid tool line or a copy. */
    fun parse(answer: String): Parsed {
        val s = answer.indexOf('{'); val e = answer.lastIndexOf('}')
        if (s < 0 || e <= s) return Parsed.Invalid("the plan is not JSON")
        val o = try { JSONObject(answer.substring(s, e + 1)) } catch (x: Exception) { return Parsed.Invalid("the plan's JSON could not be read") }
        val arr = o.optJSONArray("steps") ?: return Parsed.Invalid("the plan has no \"steps\" list")
        if (arr.length() == 0) return Parsed.Invalid("the plan has no steps")
        if (arr.length() > MAX_STEPS) return Parsed.Invalid("the plan has ${arr.length()} steps; at most $MAX_STEPS")
        val out = ArrayList<Step>()
        for (i in 0 until arr.length()) {
            val st = arr.optJSONObject(i) ?: return Parsed.Invalid("step ${i + 1} is not an object")
            val title = st.optString("title").trim().ifEmpty { return Parsed.Invalid("step ${i + 1} has no title") }.take(48)
            val text = st.optString("do").trim().ifEmpty { title }
            val call = st.optJSONObject("call")
            val ops: List<Op> = if (call != null) {
                if (call.optString("tool") == "copy") {
                    val n = call.optInt("n", 1); if (n !in 1..20) return Parsed.Invalid("step ${i + 1}: copy n must be 1..20")
                    listOf(Op.Copy(call.optString("body", "last").ifEmpty { "last" }, n, call.optString("axis", "x").firstOrNull()?.takeIf { it in "xyz" } ?: 'x',
                        call.optDouble("gap", COPY_GAP)))
                } else when (val v = AiAgent.validate(call.toString())) {
                    is AiAgent.Parsed.Tool -> listOf(Op.Tool(v.call, call.toString()))
                    is AiAgent.Parsed.Invalid -> return Parsed.Invalid("step ${i + 1}: ${v.error}")
                    else -> return Parsed.Invalid("step ${i + 1}: the call is not a tool call")
                }
            } else stepOf(text)?.ops ?: emptyList()
            val ex = st.optJSONObject("expect")
            val expect = expectOf(ops)?.let { if (ex != null && ex.has("bodies")) it.copy(bodies = ex.optInt("bodies")) else it }
                ?: ex?.takeIf { it.has("bodies") }?.let { Expect(it.optInt("bodies"), null) }
                ?: if (ops.isEmpty()) sizeOf(text)?.let { Expect(size = it) } else null   // a model step: the size it names is checked
            out += Step(title, text, ops, expect)
        }
        return Parsed.Steps(out)
    }

    /** One model step doing the whole request (a plan that could not be made or read); the size it names is checked. */
    fun whole(request: String) = Step(request.take(48), request, emptyList(), sizeOf(request)?.let { Expect(size = it) })

    private val HOLE_WORD = Regex("(?i)\\bholes?\\b|خروم|خرم|ثقوب|ثقب|فتحات|فتحة")
    private val DIA = listOf(Regex("(?i)(\\d+(?:\\.\\d+)?)\\s*(?:mm|مم)?\\s*(?:in\\s+)?(?:outside\\s+|outer\\s+)?(?:diameter|dia)\\b"),
        Regex("(?i)(?:diameter|dia|\\bd\\b|Ø|قطرها|قطره|قطر)\\s*(?:الخارجي|الخارجى)?\\s*(?:of\\s+)?=?\\s*(\\d+(?:\\.\\d+)?)"))
    private val THICK = listOf(Regex("(?i)(\\d+(?:\\.\\d+)?)\\s*(?:mm|مم)?\\s*(?:thick|high|tall)\\b"),
        Regex("(?i)(?:thickness|thick|height|\\bh\\b|\\bt\\b|وسمكها|وسمكه|سمكها|سمكه|سمك|وارتفاعها|ارتفاعها|ارتفاع)\\s*(?:of\\s+)?=?\\s*(\\d+(?:\\.\\d+)?)"))

    /** The size of a round part the text names before any hole ("80 mm diameter 10 mm thick", "قطرها 80 وسمكها 10",
     *  "d 50 h 12"): (d, d, t); null when it does not name both. */
    fun sizeOf(text: String): DoubleArray? {
        val t0 = d(text)
        val t = HOLE_WORD.find(t0)?.let { t0.substring(0, it.range.first) } ?: t0
        val dia = DIA.firstNotNullOfOrNull { it.find(t)?.groupValues?.get(1)?.toDoubleOrNull() } ?: return null
        val th = THICK.firstNotNullOfOrNull { it.find(t)?.groupValues?.get(1)?.toDoubleOrNull() } ?: return null
        if (dia <= 0 || th <= 0) return null
        return doubleArrayOf(dia, dia, th)
    }

    // ---- the chat's controls ----
    /** Minutes in "every 5 minutes", "كل 5 دقايق", "كل ربع ساعة"; 0 for "stop the reports"; null if none. */
    fun interval(text: String): Int? {
        val t = d(text.lowercase().trim())
        if (Regex("(stop|no more|turn off)\\s+(the\\s+)?(status|reports?|updates?)|(وقف|بطل|بلاش|الغي)\\s*(ال)?(تقارير|تقرير|التحديثات)").containsMatchIn(t)) return 0
        if (!Regex("every|each|كل").containsMatchIn(t)) return null
        if (!Regex("status|report|update|تقرير|تحديث|حالة|min|دقيق|دقايق|دقائق|ساعة|hour").containsMatchIn(t)) return null
        if (Regex("ربع ساعة|quarter").containsMatchIn(t)) return 15
        if (Regex("نص ساعة|نصف ساعة|half an hour|half hour").containsMatchIn(t)) return 30
        Regex("(\\d+)\\s*(?:min|minutes?|دقيقة|دقايق|دقائق|دقيقه|د\\b)").find(t)?.let { return it.groupValues[1].toInt().coerceIn(1, 600) }
        Regex("(\\d+)\\s*(?:hours?|ساعات|ساعة)").find(t)?.let { return (it.groupValues[1].toInt() * 60).coerceIn(1, 600) }
        if (Regex("\\bhour\\b|كل ساعة").containsMatchIn(t)) return 60
        return null
    }

    fun control(text: String): Control? {
        val t = d(text.trim()).trimEnd('?', '؟', '!', '.').trim()
        val l = t.lowercase()
        Regex("^(?:change|edit|replace)\\s+step\\s+(\\d+)\\s*[:：]\\s*(.+)$", RegexOption.IGNORE_CASE).find(t)?.let { return Control.Change(it.groupValues[1].toInt(), it.groupValues[2].trim()) }
        Regex("^(?:غير|غيّر|عدل|عدّل|بدل)\\s+(?:ال)?خطوة\\s+(?:رقم\\s+)?(\\d+)\\s*[:：]\\s*(.+)$").find(t)?.let { return Control.Change(it.groupValues[1].toInt(), it.groupValues[2].trim()) }
        Regex("^(?:add(?:\\s+a)?(?:\\s+step)?|زود(?:\\s+خطوة)?|ضيف(?:\\s+خطوة)?)\\s*[:：]\\s*(.+)$", RegexOption.IGNORE_CASE).find(t)?.let { return Control.Add(it.groupValues[1].trim()) }
        interval(t)?.let { return Control.Interval(it) }
        return when {
            Regex("^(where are we|status|progress|how is it going|what'?s the status|فين وصلنا|وصلنا لفين|وصلنا فين|الحالة|ايه الأخبار|إيه الأخبار|ايه الاخبار|تقرير|عملتوا ايه)$").matches(l) -> Control.Status
            Regex("^(pause|hold on|wait|استنى|استني|وقف شوية|اوقف مؤقت|إيقاف مؤقت)$").matches(l) -> Control.Pause
            Regex("^(resume|continue|go on|go ahead|كمل|كمّل|كملوا|استمر|يلا كمل)$").matches(l) -> Control.Resume
            Regex("^(cancel|stop|abort|stop the team|الغي|إلغاء|الغاء|وقف|بطل|وقف الشغل)$").matches(l) -> Control.Cancel
            Regex("^(skip|skip it|skip this step|نط|سيبها|عدي الخطوة|تخطى|تخطي)$").matches(l) -> Control.Skip
            Regex("^(retry|try again|again|حاول تاني|حاول تانى|تاني|جرب تاني)$").matches(l) -> Control.Retry
            else -> null
        }
    }
}
