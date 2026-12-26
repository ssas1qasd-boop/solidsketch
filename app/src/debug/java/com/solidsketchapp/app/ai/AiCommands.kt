package com.solidsketchapp.app.ai

/** The command dictionary (owner 2026-12-03, point 10; docs/ai/COMMANDS.md). One table, three layers:
 *  a) [promptBlock]: examples request -> exact tool call (English and Arabic) and question -> listBodies -> answer, put in
 *     the agent's system prompt so Gemma learns the one format;
 *  b) [REGEX]: the only lines the model may write (constrained decoding: LiteRT-LM ResponseFormat REGEX);
 *  c) [parse]: explicit commands run directly by the app, without the model; several commands separated by ";", "then",
 *     "ثم" run in order. Anything the parser does not fully understand goes to the model.
 *  Every command is turned into the same JSON line the model would write and checked by [AiAgent.validate], so both paths
 *  run the same calls. Plain Kotlin, so the JVM tests check every entry. */
object AiCommands {
    /** One dictionary entry: an English and an Arabic request, and the exact tool call (one JSON line). */
    class Entry(val en: String, val ar: String, val call: String)

    val TABLE = listOf(
        Entry("box w 20 d 60 h 100", "صندوق عرض 20 عمق 60 ارتفاع 100",
            """{"tool":"createBox","w":20,"d":60,"h":100}"""),
        Entry("box w 20 d 60 h 100 at x 70 y -30 z 0", "صندوق عرض ٢٠ عمق ٦٠ ارتفاع ١٠٠ عند x 70 y -30 z 0",
            """{"tool":"createBox","w":20,"d":60,"h":100,"x":70,"y":-30,"z":0}"""),
        Entry("box 40 x 30 x 10", "مكعب 40 x 30 x 10",
            """{"tool":"createBox","w":40,"d":30,"h":10}"""),
        Entry("cylinder d 50 h 40 at x -100 y 0 z 40", "اسطوانة قطر 50 ارتفاع 40 عند x -100 y 0 z 40",
            """{"tool":"createCylinder","d":50,"h":40,"x":-100,"y":0,"z":40}"""),
        Entry("cylinder radius 10 h 30", "اسطوانة نصف قطر 10 ارتفاع 30",
            """{"tool":"createCylinder","d":20,"h":30}"""),
        Entry("sphere d 30 at x 0 y 0 z 50", "كرة قطر 30 عند x 0 y 0 z 50",
            """{"tool":"createSphere","d":30,"x":0,"y":0,"z":50}"""),
        Entry("move Box 1 by x 10 z 5", "حرك Box 1 بمقدار x 10 z 5",
            """{"tool":"move","body":"Box 1","dx":10,"dy":0,"dz":5}"""),
        Entry("rotate Box 2 about y by 90", "لف Box 2 حول y بزاوية 90",
            """{"tool":"rotate","body":"Box 2","axis":"y","deg":90}"""),
        Entry("rotate last about z by -45", "لف الأخير حول z بزاوية -45",
            """{"tool":"rotate","body":"last","axis":"z","deg":-45}"""),
        Entry("union Box 1 with Cylinder 2", "ادمج Box 1 مع Cylinder 2",
            """{"tool":"combine","op":"union","target":"Box 1","with":"Cylinder 2"}"""),
        Entry("subtract Cylinder 2 from Box 1", "اطرح Cylinder 2 من Box 1",
            """{"tool":"combine","op":"subtract","target":"Box 1","with":"Cylinder 2"}"""),
        Entry("intersect Box 1 with Sphere 3", "تقاطع Box 1 مع Sphere 3",
            """{"tool":"combine","op":"intersect","target":"Box 1","with":"Sphere 3"}"""),
        Entry("shell Box 1 t 3", "فرغ Box 1 سمك 3",
            """{"tool":"shell","body":"Box 1","t":3}"""),
        Entry("delete Sphere 3", "امسح Sphere 3",
            """{"tool":"delete","body":"Sphere 3"}"""),
        Entry("where is Box 1?", "فين Box 1؟",
            """{"tool":"listBodies"}"""),
        Entry("list bodies", "اعرض الأجسام",
            """{"tool":"listBodies"}"""),
        // SKILLS-LOOP composite tools (one call = one finished feature, AiParts)
        Entry("createPrism sides 6 af 19 h 8 z -8", "منشور sides 6 af 19 h 8 z -8",
            """{"tool":"createPrism","sides":6,"af":19,"h":8,"x":0,"y":0,"z":-8}"""),
        Entry("chamfer Cylinder 2 c 1.5 edges top", "شطف Cylinder 2 c 1.5 edges top",
            """{"tool":"chamfer","body":"Cylinder 2","c":1.5,"edges":"top","deg":45}"""),
        Entry("thread Cylinder 2 d 12 pitch 1.75 length 60 from top", "سن Cylinder 2 d 12 pitch 1.75 length 60 from top",
            """{"tool":"thread","body":"Cylinder 2","d":12,"pitch":1.75,"length":60,"from":"top","hand":"r"}"""),
        Entry("subtractKeep Prism 3 with Bolt 1", "subtractKeep Prism 3 with Bolt 1",
            """{"tool":"subtractKeep","target":"Prism 3","with":"Bolt 1"}"""),
        Entry("hexBolt d 12 pitch 1.75 L 80 b 60 s 19 k 8 endChamfer 1.5 headChamfer 30", "مسمار hexBolt d 12 pitch 1.75 L 80 b 60 s 19 k 8 endChamfer 1.5 headChamfer 30",
            """{"tool":"hexBolt","d":12,"pitch":1.75,"L":80,"b":60,"s":19,"k":8,"endChamfer":1.5,"headChamfer":30,"x":0,"y":0,"z":0}"""),
        Entry("hexNut d 12 pitch 1.75 s 19 m 7 hole 10.1 chamfer 30 z 40", "صامولة hexNut d 12 pitch 1.75 s 19 m 7 hole 10.1 chamfer 30 z 40",
            """{"tool":"hexNut","d":12,"pitch":1.75,"s":19,"m":7,"hole":10.1,"chamfer":30,"x":0,"y":0,"z":40}"""))

    /** Arabic names of the composite tools. */
    private val AR_TOOL = mapOf("منشور" to "createPrism", "شطف" to "chamfer", "سن" to "thread", "مسمار" to "hexBolt",
        "صامولة" to "hexNut", "صاموله" to "hexNut")

    /** The composite tools written as "<tool> key value ..." (any order, keys as in [AiAgent.KEYS]). */
    val KEYED = listOf("createPrism", "chamfer", "thread", "subtractKeep", "hexBolt", "hexNut")

    /** "union all" (the first visible body with each of the others, in order) needs the body list; see [parse]. */
    const val UNION_ALL_EN = "union all"
    const val UNION_ALL_AR = "ادمج الكل"

    /** The prompt's examples and rules (owner 2026-12-18 "الأمثلة تقل": a few examples; the Dec 14 QDC rules kept). */
    val PROMPT_EXAMPLES = listOf(
        "box w 20 d 60 h 100 at x 70 y -30 z 0 -> {\"tool\":\"createBox\",\"w\":20,\"d\":60,\"h\":100,\"x\":70,\"y\":-30,\"z\":0}",
        "cylinder radius 10 h 30 -> {\"tool\":\"createCylinder\",\"d\":20,\"h\":30}",
        "move Box 1 by x 10 z 5 -> {\"tool\":\"move\",\"body\":\"Box 1\",\"dx\":10,\"dy\":0,\"dz\":5}",
        "subtract Cylinder 2 from Box 1 -> {\"tool\":\"combine\",\"op\":\"subtract\",\"target\":\"Box 1\",\"with\":\"Cylinder 2\"}",
        "صندوق عرض ٢٠ عمق ٦٠ ارتفاع ١٠٠ -> {\"tool\":\"createBox\",\"w\":20,\"d\":60,\"h\":100}",
        "box 1 x 2 x 3 cm -> {\"tool\":\"createBox\",\"w\":10,\"d\":20,\"h\":30,\"x\":0,\"y\":0,\"z\":0}",
        "where is Box 1? / فين Box 1؟ -> {\"tool\":\"listBodies\"}, then answer from its Result",
        "cylinder d 25 at x 3 y 3 -> {\"answer\":\"What height should the cylinder be?\"}",
        "pentagon prism af 16 h 4 -> {\"cannot\":\"createPrism makes 4, 6 or 8 sides only\"}")
    fun promptBlock(): String = buildString {
        append("Examples:\n")
        for (e in PROMPT_EXAMPLES) append(e).append('\n')
        append("Never write Result lines, never more than one line, never a size or position the user did not give.\n")
        append("A needed size left out (cylinder: d, h; box: w, d, h; sphere: d; prism: af, h): ask for it with {\"answer\":\"...?\"} and build nothing.\n")
        append("createPrism makes 4, 6 or 8 sides only; any other count -> cannot.\n")
        append("cm x 10 = mm (2 cm -> 20). Arabic digits ٠-٩ are 0-9 (١٨ -> 18); a letter O in a number is 0 (5O -> 50).")
    }

    // ---- b) the grammar ----
    private const val NUM = "-?[0-9]{1,6}(\\.[0-9]{1,3})?"
    private const val BODY = "\"[A-Za-z][A-Za-z0-9 ]{0,30}\""
    private const val TEXT = "\"[^\"\\\\\\n]{1,400}\""
    private fun k(key: String, v: String) = "\"$key\":$v"
    private const val V3 = "\\[$NUM,$NUM,$NUM\\]"
    /** sketchExtrude: a list of groups of [n] numbers, maybe empty. */
    // a loft's sections: [z,d] or [z,x1,y1,x2,y2,...] each (AiAgent.validate checks the sizes); list(2) refused outlines
    private val SECTIONS = "\\[\\[$NUM(,$NUM)+\\](,\\[$NUM(,$NUM)+\\])+\\]"
    private fun list(n: Int): String { val g = (1..n).joinToString(",", "\\[", "\\]") { NUM }; return "\\[($g(,$g)*)?\\]" }
    private const val POS = "(,\"x\":$NUM,\"y\":$NUM,\"z\":$NUM)?"

    /** b) Every line the model may write: one tool call of the dictionary (keys in this order), an answer or a "cannot". */
    /** The tool lines alone (the map grammar of [AiMap] puts one inside each map line). */
    val TOOL_LINES: List<String> = listOf(
        "\\{\"tool\":\"createBox\",${k("w", NUM)},${k("d", NUM)},${k("h", NUM)}$POS\\}",
        "\\{\"tool\":\"createBlock\",${k("x0", NUM)},${k("x1", NUM)},${k("y0", NUM)},${k("y1", NUM)},${k("z0", NUM)},${k("z1", NUM)}\\}",
        "\\{\"tool\":\"createCylinder\",${k("d", NUM)},${k("h", NUM)}$POS\\}",
        "\\{\"tool\":\"createSphere\",${k("d", NUM)}$POS\\}",
        "\\{\"tool\":\"move\",${k("body", BODY)},${k("dx", NUM)},${k("dy", NUM)},${k("dz", NUM)}\\}",
        "\\{\"tool\":\"rotate\",${k("body", BODY)},${k("axis", "\"[xyz]\"")},${k("deg", NUM)}\\}",
        "\\{\"tool\":\"combine\",${k("op", "\"(union|subtract|intersect)\"")},${k("target", BODY)},${k("with", BODY)}\\}",
        "\\{\"tool\":\"shell\",${k("body", BODY)},${k("t", NUM)}\\}",
        "\\{\"tool\":\"delete\",${k("body", BODY)}\\}",
        "\\{\"tool\":\"listBodies\"\\}",
        "\\{\"tool\":\"sketchExtrude\",\"origin\":$V3,\"u\":$V3,\"v\":$V3,\"lines\":${list(4)},\"circles\":${list(3)},\"arcs\":${list(7)},${k("from", NUM)},${k("to", NUM)},(\"op\":\"new\"|\"op\":\"(union|subtract|intersect)\",${k("target", BODY)})\\}",
        "\\{\"tool\":\"calc\",\"expr\":\"[-+*/^(). 0-9a-z×]{1,120}\"\\}",
        "\\{\"tool\":\"createPrism\",${k("sides", "(4|6|8)")},${k("af", NUM)},${k("h", NUM)}$POS\\}",
        "\\{\"tool\":\"chamfer\",${k("body", BODY)},${k("c", NUM)},${k("edges", "\"(top|bottom|both)\"")},${k("deg", NUM)}\\}",
        "\\{\"tool\":\"thread\",${k("body", BODY)},${k("d", NUM)},${k("pitch", NUM)},${k("length", NUM)},${k("from", "\"(top|bottom)\"")},${k("hand", "\"r\"")}\\}",
        "\\{\"tool\":\"subtractKeep\",${k("target", BODY)},${k("with", BODY)}\\}",
        "\\{\"tool\":\"hole\",${k("body", BODY)},${k("d", NUM)},${k("axis", "\"[zxy]\"")},${k("x", NUM)},${k("y", NUM)},${k("z", NUM)},${k("depth", NUM)},${k("cbore", NUM)},${k("cdepth", NUM)}\\}",
        "\\{\"tool\":\"smooth\",${k("body", BODY)},${k("amount", NUM)},${k("level", "[1-3]")}\\}",
        "\\{\"tool\":\"fieldLine\",\"points\":${list(3)},${k("thickness", NUM)},${k("threads", "[0-8]")},${k("spread", NUM)},${k("arrow", "(true|false)")}\\}",
        "\\{\"tool\":\"groove\",${k("body", BODY)},\"path\":${list(3)},${k("width", NUM)},${k("closed", "(true|false)")}\\}",
        "\\{\"tool\":\"ringGroove\",${k("body", BODY)},${k("axis", "\"[xyz]\"")},${k("at", NUM)},${k("width", NUM)}\\}",
        "\\{\"tool\":\"opening\",${k("body", BODY)},\"outline\":${list(3)},${k("depth", NUM)},${k("slope", NUM)}\\}",
        "\\{\"tool\":\"mountain\",${k("body", BODY)},\"ridge\":${list(3)},${k("width", NUM)},${k("rough", NUM)}\\}",
        "\\{\"tool\":\"material\",${k("body", BODY)},${k("mat", "\"(glow|graphite|blueGlass)\"")}\\}",
        "\\{\"tool\":\"studioView\",${k("on", "(true|false)")}\\}",
        "\\{\"tool\":\"lens\",${k("kind", "\"(normal|wide|veryWide)\"")}\\}",
        "\\{\"tool\":\"cornerHole\",${k("body", BODY)},${k("d", NUM)},${k("corner", "\"(all|\\+x\\+y|\\+x-y|-x\\+y|-x-y)\"")},${k("ex", NUM)},${k("ey", NUM)},${k("depth", NUM)},${k("cbore", NUM)},${k("cdepth", NUM)}\\}",
        "\\{\"tool\":\"holeCircle\",${k("body", BODY)},${k("n", "[0-9]{1,2}")},${k("d", NUM)},${k("pcd", NUM)},${k("x", NUM)},${k("y", NUM)},${k("angle", NUM)},${k("depth", NUM)}\\}",
        "\\{\"tool\":\"keyway\",${k("body", BODY)},${k("b", NUM)},${k("t1", NUM)},${k("length", NUM)},${k("z", NUM)}\\}",
        "\\{\"tool\":\"hexBolt\",${k("d", NUM)},${k("pitch", NUM)},${k("L", NUM)},${k("b", NUM)},${k("s", NUM)},${k("k", NUM)},${k("endChamfer", NUM)},${k("headChamfer", NUM)}$POS\\}",
        "\\{\"tool\":\"hexNut\",${k("d", NUM)},${k("pitch", NUM)},${k("s", NUM)},${k("m", NUM)},${k("hole", NUM)},${k("chamfer", NUM)}$POS\\}",
        "\\{\"tool\":\"revolve\",\"profile\":${list(2)},${k("deg", NUM)},${k("x", NUM)},${k("y", NUM)}\\}",
        "\\{\"tool\":\"loft\",\"sections\":$SECTIONS,${k("x", NUM)},${k("y", NUM)},${k("smooth", "(true|false)")}\\}",
        "\\{\"tool\":\"sweep\",(${k("d", NUM)}|\"profile\":${list(2)}),\"path\":${list(3)},${k("round", NUM)}\\}",
        "\\{\"tool\":\"(fillet\",${k("body", BODY)},${k("r", NUM)}|chamferEdges\",${k("body", BODY)},${k("c", NUM)}),${k("edges", "\"(all|top|bottom|vertical)\"")}\\}",
        "\\{\"tool\":\"mirror\",${k("body", BODY)},${k("plane", "\"[xyz]\"")},${k("at", NUM)}\\}",
        "\\{\"tool\":\"linearPattern\",${k("body", BODY)},${k("n", "[0-9]{1,2}")},${k("dx", NUM)},${k("dy", NUM)},${k("dz", NUM)}\\}",
        "\\{\"tool\":\"circularPattern\",${k("body", BODY)},${k("n", "[0-9]{1,2}")},${k("x", NUM)},${k("y", NUM)},${k("deg", NUM)}\\}",
    )
    val REGEX: String = (TOOL_LINES + listOf(
        "\\{\"load_skill\":\"[^\"\\\\\\n]{1,60}\"\\}",
        "\\{\"unload_skill\":\"[^\"\\\\\\n]{1,60}\"\\}",
        "\\{\"read_skill\":\"[a-z-]{1,40}\",\"section\":\"[^\"\\\\\\n]{1,60}\"\\}",
        "\\{\"answer\":$TEXT\\}",
        "\\{\"cannot\":$TEXT\\}")).joinToString("|", "(", ")")

    private val REGEX_J = Regex(REGEX)
    fun allowed(line: String) = REGEX_J.matches(line)

    // ---- c) the direct parser ----
    sealed class Result {
        /** Every part was a dictionary command: the JSON lines and their checked calls, in order. */
        data class Direct(val lines: List<String>, val calls: List<AiAgent.Call>) : Result()
        /** The text is a command but a value is wrong or missing (told to the user; the model is not asked). */
        data class Bad(val part: String, val why: String) : Result()
        /** Not (all) explicit commands: the model handles the request. */
        object Model : Result() { override fun toString() = "Model" }
    }

    private val SPLIT = Regex("\\s*(?:;|؛|\\n|\\band then\\b|\\bthen\\b)\\s*|\\s+(?:ثم|وبعدين|بعدين|وبعد كده|وبعدها)\\s+")

    /** Arabic words -> the English command words (after [norm]); a word not here and not English is not understood. */
    private val AR = linkedMapOf(
        "نصف قطر" to "radius", "نص قطر" to "radius", "اخر جسم" to "last", "الجسم الاخير" to "last",
        "صندوق" to "box", "مكعب" to "box", "بلوك" to "box", "اسطوانه" to "cylinder", "عمود" to "cylinder", "كره" to "sphere",
        "اعمل" to "make", "ارسم" to "make", "ضيف" to "make", "اضف" to "make", "انشئ" to "make",
        "عرض" to "w", "عمق" to "depth", "ارتفاع" to "h", "قطر" to "dia", "سمك" to "t", "سماكه" to "t",
        "عند" to "at", "في" to "at", "بمقدار" to "by", "بزاويه" to "by", "زاويه" to "by", "ب" to "by", "درجه" to "deg", "درجات" to "deg",
        "حرك" to "move", "انقل" to "move", "لف" to "rotate", "دور" to "rotate", "حول" to "about", "محور" to "axis",
        "ادمج" to "union", "وحد" to "union", "الكل" to "all", "مع" to "with", "اطرح" to "subtract", "من" to "from",
        "تقاطع" to "intersect", "فرغ" to "shell", "امسح" to "delete", "احذف" to "delete", "شيل" to "delete",
        "فين" to "where", "اين" to "where", "اعرض" to "list", "الاجسام" to "bodies", "اجسام" to "bodies", "ايه" to "what",
        "الاخير" to "last", "مم" to "mm")

    /** Lower case, Western digits, plain Arabic letters, Arabic command words in English, numbers apart from words. */
    fun norm(s: String): String {
        var t = s.lowercase().map {
            when (it) {
                in '٠'..'٩' -> '0' + (it - '٠'); in '۰'..'۹' -> '0' + (it - '۰')
                'أ', 'إ', 'آ' -> 'ا'; 'ة' -> 'ه'; 'ى' -> 'ي'; '−', '–' -> '-'; '٫' -> '.'; '×', '*' -> 'x'; '؟' -> '?'; '،' -> ','
                else -> it
            }
        }.joinToString("").replace(Regex("[\\u064B-\\u0652\\u0640]"), "")
        t = t.replace(Regex("([\\u0600-\\u06FFa-z])(-?[0-9])"), "$1 $2").replace(Regex("([0-9])([\\u0600-\\u06FFa-z])"), "$1 $2")
        t = t.replace(Regex("\\byou(?=\\s+-?[0-9])"), "y")   // owner's phone: the keyboard turns "y 0" into "you 0"
        t = t.replace(Regex("[(),=:?!]"), " ")
        for ((a, e) in AR) t = t.replace(Regex("(?<![\\u0600-\\u06FF])$a(?![\\u0600-\\u06FF])"), e)
        return t.replace(Regex("\\s+"), " ").trim()
    }

    private val NUM_T = Regex("-?[0-9]+(\\.[0-9]+)?")
    private fun isNum(t: String) = NUM_T.matches(t)
    private val FILLER = setOf("a", "an", "the", "new", "make", "create", "add", "draw", "please", "mm", "deg", "degrees", "axis", "of")

    /** A number written as JSON: 50 not 50.0. */
    fun f(v: Double): String = if (v == Math.rint(v) && kotlin.math.abs(v) < 1e9) v.toLong().toString()
        else "%.3f".format(java.util.Locale.US, v).trimEnd('0').trimEnd('.')

    private class NotCommand : Exception()
    private class Wrong(msg: String) : Exception(msg)

    /** c) [text] as dictionary commands, or [Result.Model]. [bodies]: the visible bodies' names (for "union all"). */
    fun parse(text: String, bodies: List<String> = emptyList()): Result {
        val parts = SPLIT.split(text.trim()).map { it.trim() }.filter { it.isNotEmpty() }
        if (parts.isEmpty()) return Result.Model
        val lines = ArrayList<String>()
        for (p in parts) {
            try { lines += keyed(p) ?: part(norm(p), bodies) }
            catch (e: NotCommand) { return Result.Model }
            catch (e: Wrong) { return Result.Bad(p, e.message ?: "") }
        }
        val calls = ArrayList<AiAgent.Call>()
        for ((i, l) in lines.withIndex()) when (val v = AiAgent.validate(l)) {
            is AiAgent.Parsed.Tool -> calls += v.call
            is AiAgent.Parsed.Invalid -> return Result.Bad(parts.getOrElse(i) { text }, v.error)
            else -> return Result.Model
        }
        return Result.Direct(lines, calls)
    }

    /** "hexBolt d 12 pitch 1.75 L 80 ..." / "chamfer Cylinder 2 c 1.5 edges top": a composite tool with key value pairs
     *  (a body name is the words up to the next key). Null if the text does not start with one of [KEYED]. */
    private fun keyed(text: String): List<String>? {
        val t = text.trim().split(Regex("\\s+")).dropWhile { it.lowercase() in FILLER }
        var i = 1
        val tool = KEYED.firstOrNull { it.equals(t.firstOrNull(), ignoreCase = true) }
            ?: AR_TOOL[t.firstOrNull()]?.also { if (it.equals(t.getOrNull(1), ignoreCase = true)) i = 2 } ?: return null
        val keys = AiAgent.KEYS[tool]!!
        val o = org.json.JSONObject().put("tool", tool)
        fun key(w: String) = keys.firstOrNull { it.equals(w, ignoreCase = true) } ?: if (w.equals("with", true)) "with" else null
        if (tool == "subtractKeep" || keys.first() == "body") {  // the first name is the body / target
            val stop = keys.toSet() + "with"
            val w = ArrayList<String>(); while (i < t.size && key(t[i]) == null) w += t[i++]
            if (w.isEmpty()) throw Wrong("name the body: " + TABLE.first { it.call.contains("\"$tool\"") }.en)
            o.put(keys.first(), w.joinToString(" "))
            if (stop.isEmpty()) return null
        }
        while (i < t.size) {
            val k = key(t[i]) ?: throw NotCommand()
            i++
            val w = ArrayList<String>(); while (i < t.size && key(t[i]) == null) w += t[i++]
            val v = w.joinToString(" ")
            if (v.isEmpty()) throw Wrong("give a value for $k")
            o.put(k, v.toDoubleOrNull() ?: v)
        }
        val call = when (val v = AiAgent.validate(o.toString())) {
            is AiAgent.Parsed.Tool -> v.call
            is AiAgent.Parsed.Invalid -> throw Wrong(v.error)
            else -> throw NotCommand()
        }
        return listOf(line(call) ?: o.toString())
    }

    /** The exact grammar line of a composite call (keys in order, optional keys written out), or null for others. */
    fun line(c: AiAgent.Call): String? {
        fun pos(x: Double, y: Double, z: Double) = ",\"x\":${f(x)},\"y\":${f(y)},\"z\":${f(z)}"
        fun groups(a: DoubleArray, n: Int) = (0 until a.size / n).joinToString(",", "[", "]") { i -> (0 until n).joinToString(",", "[", "]") { f(a[n * i + it]) } }
        return when (c) {
            is AiAgent.Call.Prism -> "{\"tool\":\"createPrism\",\"sides\":${c.sides},\"af\":${f(c.af)},\"h\":${f(c.h)}${pos(c.x, c.y, c.z)}}"
            is AiAgent.Call.Chamfer -> "{\"tool\":\"chamfer\",\"body\":\"${c.body}\",\"c\":${f(c.c)},\"edges\":\"${c.edges}\",\"deg\":${f(c.deg)}}"
            is AiAgent.Call.Thread -> "{\"tool\":\"thread\",\"body\":\"${c.body}\",\"d\":${f(c.d)},\"pitch\":${f(c.pitch)},\"length\":${f(c.length)},\"from\":\"${c.from}\",\"hand\":\"${c.hand}\"}"
            is AiAgent.Call.Hole -> "{\"tool\":\"hole\",\"body\":\"${c.body}\",\"d\":${f(c.d)},\"axis\":\"${c.axis}\"${pos(c.x, c.y, c.z)},\"depth\":${f(c.depth)},\"cbore\":${f(c.cbore)},\"cdepth\":${f(c.cdepth)}}"
            is AiAgent.Call.Smooth -> "{\"tool\":\"smooth\",\"body\":\"${c.body}\",\"amount\":${f(c.amount)},\"level\":${c.level}}"
            is AiAgent.Call.FieldLine -> "{\"tool\":\"fieldLine\",\"points\":${groups(c.points, 3)},\"thickness\":${f(c.thickness)},\"threads\":${c.threads},\"spread\":${f(c.spread)},\"arrow\":${c.arrow}}"
            is AiAgent.Call.Groove -> "{\"tool\":\"groove\",\"body\":\"${c.body}\",\"path\":${groups(c.path, 3)},\"width\":${f(c.width)},\"closed\":${c.closed}}"
            is AiAgent.Call.RingGroove -> "{\"tool\":\"ringGroove\",\"body\":\"${c.body}\",\"axis\":\"${c.axis}\",\"at\":${f(c.at)},\"width\":${f(c.width)}}"
            is AiAgent.Call.Opening -> "{\"tool\":\"opening\",\"body\":\"${c.body}\",\"outline\":${groups(c.outline, 3)},\"depth\":${f(c.depth)},\"slope\":${f(c.slope)}}"
            is AiAgent.Call.Mountain -> "{\"tool\":\"mountain\",\"body\":\"${c.body}\",\"ridge\":${groups(c.ridge, 3)},\"width\":${f(c.width)},\"rough\":${f(c.rough)}}"
            is AiAgent.Call.Material -> "{\"tool\":\"material\",\"body\":\"${c.body}\",\"mat\":\"${c.mat}\"}"
            is AiAgent.Call.StudioView -> "{\"tool\":\"studioView\",\"on\":${c.on}}"
            is AiAgent.Call.Lens -> "{\"tool\":\"lens\",\"kind\":\"${c.kind}\"}"
            is AiAgent.Call.CornerHole -> "{\"tool\":\"cornerHole\",\"body\":\"${c.body}\",\"d\":${f(c.d)},\"corner\":\"${c.corner}\",\"ex\":${f(c.ex)},\"ey\":${f(c.ey)},\"depth\":${f(c.depth)},\"cbore\":${f(c.cbore)},\"cdepth\":${f(c.cdepth)}}"
            is AiAgent.Call.HoleCircle -> "{\"tool\":\"holeCircle\",\"body\":\"${c.body}\",\"n\":${c.n},\"d\":${f(c.d)},\"pcd\":${f(c.pcd)},\"x\":${f(c.x)},\"y\":${f(c.y)},\"angle\":${f(c.angle)},\"depth\":${f(c.depth)}}"
            is AiAgent.Call.Block -> "{\"tool\":\"createBlock\",\"x0\":${f(c.x0)},\"x1\":${f(c.x1)},\"y0\":${f(c.y0)},\"y1\":${f(c.y1)},\"z0\":${f(c.z0)},\"z1\":${f(c.z1)}}"
            // key order fixed by hand: the host JVM's org.json does not keep it, and the grammar wants "tool" first
            is AiAgent.Call.Calc -> "{\"tool\":\"calc\",\"expr\":" + org.json.JSONObject.quote(c.expr) + "}"
            is AiAgent.Call.Keyway -> "{\"tool\":\"keyway\",\"body\":\"${c.body}\",\"b\":${f(c.b)},\"t1\":${f(c.t1)},\"length\":${f(c.length)},\"z\":${f(c.z)}}"
            is AiAgent.Call.SubtractKeep -> "{\"tool\":\"subtractKeep\",\"target\":\"${c.target}\",\"with\":\"${c.with}\"}"
            is AiAgent.Call.HexBolt -> "{\"tool\":\"hexBolt\",\"d\":${f(c.d)},\"pitch\":${f(c.pitch)},\"L\":${f(c.L)},\"b\":${f(c.b)},\"s\":${f(c.s)},\"k\":${f(c.k)}," +
                "\"endChamfer\":${f(c.endChamfer)},\"headChamfer\":${f(c.headChamfer)}${pos(c.x, c.y, c.z)}}"
            is AiAgent.Call.Revolve -> "{\"tool\":\"revolve\",\"profile\":${groups(c.profile, 2)},\"deg\":${f(c.deg)},\"x\":${f(c.x)},\"y\":${f(c.y)}}"
            is AiAgent.Call.Loft -> "{\"tool\":\"loft\",\"sections\":${c.sections.joinToString(",", "[", "]") { s -> s.joinToString(",", "[", "]") { f(it) } }},\"x\":${f(c.x)},\"y\":${f(c.y)},\"smooth\":${c.smooth}}"
            is AiAgent.Call.Sweep -> "{\"tool\":\"sweep\"," + (if (c.d > 0) "\"d\":${f(c.d)}" else "\"profile\":${groups(c.profile, 2)}") + ",\"path\":${groups(c.path, 3)},\"round\":${f(c.round)}}"
            is AiAgent.Call.Fillet -> if (c.chamfer) "{\"tool\":\"chamferEdges\",\"body\":\"${c.body}\",\"c\":${f(c.r)},\"edges\":\"${c.edges}\"}"
                else "{\"tool\":\"fillet\",\"body\":\"${c.body}\",\"r\":${f(c.r)},\"edges\":\"${c.edges}\"}"
            is AiAgent.Call.Mirror -> "{\"tool\":\"mirror\",\"body\":\"${c.body}\",\"plane\":\"${c.plane}\",\"at\":${f(c.at)}}"
            is AiAgent.Call.LinearPattern -> "{\"tool\":\"linearPattern\",\"body\":\"${c.body}\",\"n\":${c.n},\"dx\":${f(c.dx)},\"dy\":${f(c.dy)},\"dz\":${f(c.dz)}}"
            is AiAgent.Call.CircularPattern -> "{\"tool\":\"circularPattern\",\"body\":\"${c.body}\",\"n\":${c.n},\"x\":${f(c.x)},\"y\":${f(c.y)},\"deg\":${f(c.deg)}}"
            is AiAgent.Call.HexNut -> "{\"tool\":\"hexNut\",\"d\":${f(c.d)},\"pitch\":${f(c.pitch)},\"s\":${f(c.s)},\"m\":${f(c.m)},\"hole\":${f(c.hole)}," +
                "\"chamfer\":${f(c.chamfer)}${pos(c.x, c.y, c.z)}}"
            else -> null
        }
    }

    private fun title(name: String) = if (name == "last") name else name.split(' ').joinToString(" ") { w -> w.replaceFirstChar { it.uppercase() } }

    /** A body name: "last", or a kind word and a number ("box 2"), up to one of [stop]. Returns the name and the next index. */
    private fun body(t: List<String>, i0: Int, stop: Set<String>): Pair<String, Int> {
        var i = i0
        val w = ArrayList<String>()
        while (i < t.size && t[i] !in stop) { if (t[i] !in FILLER) w += t[i]; i++ }
        val name = w.joinToString(" ")
        if (name == "last") return name to i
        if (!Regex("[a-z][a-z ]{0,29} [0-9]{1,6}").matches(name)) throw NotCommand()
        return title(name) to i
    }

    private fun num(t: List<String>, i: Int): Double = t.getOrNull(i)?.takeIf(::isNum)?.toDouble() ?: throw NotCommand()

    private fun part(s: String, bodies: List<String>): List<String> {
        val t0 = s.split(' ').filter { it.isNotEmpty() }
        if (t0.isEmpty()) throw NotCommand()
        // questions about the model
        if (t0[0] == "where" || t0 == listOf("list") || t0.take(2) == listOf("list", "bodies") || t0 == listOf("bodies") ||
            t0.take(2) == listOf("what", "bodies") || t0 == listOf("what", "is", "there")) return listOf("""{"tool":"listBodies"}""")
        val t = t0.dropWhile { it in FILLER }
        if (t.isEmpty()) throw NotCommand()
        return when (t[0]) {
            "box", "cube", "block" -> listOf(create("createBox", t))
            "cylinder", "cyl" -> listOf(create("createCylinder", t))
            "sphere", "ball" -> listOf(create("createSphere", t))
            "move" -> {
                val (b, i) = body(t, 1, setOf("by", "x", "y", "z", "dx", "dy", "dz", "up", "down"))
                val d = DoubleArray(3); var j = i; var any = false
                while (j < t.size) {
                    when (t[j]) {
                        "by" -> j++
                        "x", "dx" -> { d[0] = num(t, j + 1); j += 2; any = true }
                        "y", "dy" -> { d[1] = num(t, j + 1); j += 2; any = true }
                        "z", "dz" -> { d[2] = num(t, j + 1); j += 2; any = true }
                        "up" -> { d[2] = num(t, j + 1); j += 2; any = true }
                        "down" -> { d[2] = -num(t, j + 1); j += 2; any = true }
                        "mm" -> j++
                        else -> throw NotCommand()
                    }
                }
                if (!any) throw Wrong("say how far: move ${b} by x 10 y 0 z 5")
                listOf("""{"tool":"move","body":"$b","dx":${f(d[0])},"dy":${f(d[1])},"dz":${f(d[2])}}""")
            }
            "rotate", "turn" -> {
                val (b, i) = body(t, 1, setOf("about", "around", "by", "axis"))
                var axis: String? = null; var deg: Double? = null; var j = i
                while (j < t.size) {
                    when (t[j]) {
                        "about", "around", "axis", "deg", "degrees" -> j++
                        "x", "y", "z" -> { axis = t[j]; j++ }
                        "by" -> { deg = num(t, j + 1); j += 2 }
                        else -> if (isNum(t[j]) && deg == null) { deg = t[j].toDouble(); j++ } else throw NotCommand()
                    }
                }
                if (axis == null || deg == null) throw Wrong("give the axis and the angle: rotate $b about y by 90")
                listOf("""{"tool":"rotate","body":"$b","axis":"$axis","deg":${f(deg)}}""")
            }
            "union", "intersect" -> {
                val op = t[0]
                if (op == "union" && t.drop(1) == listOf("all")) {
                    if (bodies.size < 2) throw Wrong("union all needs at least two bodies")
                    return bodies.drop(1).map { """{"tool":"combine","op":"union","target":"${bodies[0]}","with":"$it"}""" }
                }
                val (a, i) = body(t, 1, setOf("with", "and"))
                if (i >= t.size) throw NotCommand()
                val (b, j) = body(t, i + 1, emptySet())
                if (j != t.size) throw NotCommand()
                listOf("""{"tool":"combine","op":"$op","target":"$a","with":"$b"}""")
            }
            "subtract" -> {
                val (b, i) = body(t, 1, setOf("from"))
                if (i >= t.size) throw NotCommand()
                val (a, _) = body(t, i + 1, emptySet())
                listOf("""{"tool":"combine","op":"subtract","target":"$a","with":"$b"}""")
            }
            "shell", "hollow" -> {
                val (b, i) = body(t, 1, setOf("t", "thickness", "wall", "by"))
                var th: Double? = null; var j = i
                while (j < t.size) {
                    when (t[j]) {
                        "t", "thickness", "wall", "by" -> if (j + 1 < t.size && isNum(t[j + 1])) { th = t[j + 1].toDouble(); j += 2 } else j++
                        "mm" -> j++
                        else -> throw NotCommand()
                    }
                }
                listOf("""{"tool":"shell","body":"$b","t":${f(th ?: throw Wrong("give the wall: shell $b t 3"))}}""")
            }
            "delete", "remove" -> {
                val (b, j) = body(t, 1, emptySet())
                if (j != t.size) throw NotCommand()
                listOf("""{"tool":"delete","body":"$b"}""")
            }
            else -> throw NotCommand()
        }
    }

    /** createBox / createCylinder / createSphere from "kind key n key n [at x n y n z n | at n n n]" or "box 40 x 30 x 10". */
    private fun create(tool: String, t: List<String>): String {
        val v = HashMap<String, Double>()
        val pos = arrayOfNulls<Double>(3)
        var at = false; var j = 1; var bare = 0
        val box = tool == "createBox"
        // "box 40 x 30 x 10"
        if (box && t.size >= 6 && isNum(t[1]) && t[2] == "x" && isNum(t[3]) && t[4] == "x" && isNum(t[5])) {
            v["w"] = t[1].toDouble(); v["d"] = t[3].toDouble(); v["h"] = t[5].toDouble(); j = 6
        }
        while (j < t.size) {
            val w = t[j]
            when {
                w == "at" -> { at = true; j++ }
                w in FILLER -> j++
                at && w in listOf("x", "y", "z") -> { pos["xyz".indexOf(w)] = num(t, j + 1); j += 2 }
                at && isNum(w) -> { if (bare > 2) throw NotCommand(); pos[bare++] = w.toDouble(); j++ }
                else -> {
                    val key = when (w) {
                        "w", "width", "wide" -> if (box) "w" else throw NotCommand()
                        "depth", "deep" -> if (box) "d" else throw NotCommand()
                        "d" -> "d"
                        "dia", "diameter" -> if (box) throw NotCommand() else "d"
                        "r", "radius" -> if (box) throw NotCommand() else "r"
                        "h", "height", "high", "tall" -> if (tool == "createSphere") throw NotCommand() else "h"
                        else -> throw NotCommand()
                    }
                    v[key] = num(t, j + 1); j += 2
                }
            }
        }
        v.remove("r")?.let { v["d"] = it * 2 }
        val keys = when (tool) { "createBox" -> listOf("w", "d", "h"); "createCylinder" -> listOf("d", "h"); else -> listOf("d") }
        val miss = keys.filter { it !in v }
        if (miss.isNotEmpty()) throw Wrong("missing ${miss.joinToString(", ")}: e.g. " + TABLE.first { it.call.contains(tool) }.en)
        val sb = StringBuilder("{\"tool\":\"$tool\"")
        for (k in keys) sb.append(",\"$k\":").append(f(v[k]!!))
        if (at) { for ((i, k) in listOf("x", "y", "z").withIndex()) sb.append(",\"$k\":").append(f(pos[i] ?: 0.0)) }
        return sb.append('}').toString()
    }
}
