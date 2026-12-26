package com.solidsketchapp.app.ai

import org.json.JSONObject

/** AI-1 (owner 2026-11-26): every tool of the assistant, the ToolValidator for each and the AgentLoop. Plain Kotlin (org.json),
 *  so the JVM tests run it with a fake LLM and a fake CAD host.
 *
 *  Protocol: each model turn is ONE line of JSON, either a tool call {"tool":"<name>", ...arguments} or the final answer
 *  {"answer":"<text>"}; plain text is also taken as the final answer. After each call the app sends back "Result: ..." or
 *  "Tool error: ..." and the model goes on. An invalid call (unknown tool, missing or out-of-range argument, unknown body) is
 *  sent back as an error; [TRIES] invalid answers in a row end the request. At most [MAX_STEPS] tool calls per request. */
object AiAgent {
    const val TRIES = 3
    const val MAX_STEPS = 8
    /** SKILLS-LOOP: a drawing task (a bolt is ~10 calls) gets more turns. */
    const val MAX_STEPS_DRAWING = 20
    /** Part C: sizes above this need the user's yes (the model asks first). */
    const val ASK_MM = 1000.0
    /** A drawing / multi-feature task: more steps ([MAX_STEPS_DRAWING]). */
    fun maxSteps(task: String): Int = if (Regex("(?i)drawing|pdf|bolt|nut|thread|chamfer|hex|رسم|مسمار|صامول|سن ").containsMatchIn(task)) MAX_STEPS_DRAWING else MAX_STEPS
    /** The user's words say yes to a big size ("yes", "sure", "confirm", "أيوه", "نعم", "أكيد"). */
    fun confirmed(user: String) = Regex("(?i)\\b(yes|sure|confirm(ed)?|ok)\\b|أيوه|ايوه|نعم|أكيد|اكيد|تمام").containsMatchIn(user)
    const val MIN_MM = 0.1
    const val MAX_MM = 10000.0
    const val MAX_POS = 100000.0

    /** A validated tool call. Sizes and positions in mm, angles in degrees. Positions: the base centre of a box or a
     *  cylinder (Z up), the centre of a sphere. */
    sealed class Call {
        /** Changes the model (one undo step per request covers all of them). */
        open val changes = true
        data class Box(val w: Double, val d: Double, val h: Double, val x: Double, val y: Double, val z: Double) : Call()
        /** createBlock: a box by the extents a drawing gives (x0..x1, y0..y1, z0..z1); runs as [box]. */
        data class Block(val x0: Double, val x1: Double, val y0: Double, val y1: Double, val z0: Double, val z1: Double) : Call() {
            fun box() = Box(Math.abs(x1 - x0), Math.abs(y1 - y0), Math.abs(z1 - z0), (x0 + x1) / 2, (y0 + y1) / 2, minOf(z0, z1))
        }
        data class Cylinder(val dia: Double, val h: Double, val x: Double, val y: Double, val z: Double) : Call()
        data class Sphere(val dia: Double, val x: Double, val y: Double, val z: Double) : Call()
        data class Move(val body: String, val dx: Double, val dy: Double, val dz: Double) : Call()
        data class Rotate(val body: String, val axis: Char, val deg: Double) : Call()
        data class Combine(val op: String, val target: String, val with: String) : Call()
        data class Shell(val body: String, val t: Double) : Call()
        data class Delete(val body: String) : Call()
        /** Owner 2026-12-04: {"tool":"calc","expr":"..."} (AiCalc): a number, nothing changes. */
        data class Calc(val expr: String) : Call() { override val changes = false }
        object ListBodies : Call() { override val changes = false; override fun toString() = "ListBodies" }
        /** SKILLS-LOOP composite tools (AiParts): one call = one finished feature. */
        data class Prism(val sides: Int, val af: Double, val h: Double, val x: Double, val y: Double, val z: Double) : Call()
        data class Chamfer(val body: String, val c: Double, val edges: String, val deg: Double) : Call()
        data class Thread(val body: String, val d: Double, val pitch: Double, val length: Double, val from: String, val hand: Char) : Call()
        data class SubtractKeep(val target: String, val with: String) : Call()
        /** TOOLS.md (owner 2026-12-04): the app's other operations as tools. A closed (r, z) [profile] (r, z, ...) turned
         *  [deg] about the vertical axis through (x, y). */
        class Revolve(val profile: DoubleArray, val deg: Double, val x: Double, val y: Double) : Call() {
            override fun toString() = "Revolve(${profile.toList()}, $deg, $x, $y)" }
        /** A loft through [sections] in order, each [z, d] (a circle of d round the Z axis through x, y) or
         *  [z, x1, y1, x2, y2, ...] (a closed outline at height z); [smooth] a curve through them, else ruled. */
        class Loft(val sections: List<DoubleArray>, val x: Double, val y: Double, val smooth: Boolean) : Call() {
            override fun toString() = "Loft(${sections.map { it.toList() }}, $x, $y, $smooth)" }
        /** A circle of [d] (or the closed [profile] u, v, ... in the plane square to the path's first leg, round its start)
         *  swept along [path] (x, y, z, ...); [round] > 0 rounds the path's corners. */
        class Sweep(val profile: DoubleArray, val d: Double, val path: DoubleArray, val round: Double) : Call() {
            override fun toString() = "Sweep(${profile.toList()}, $d, ${path.toList()}, $round)" }
        /** Rounds the [edges] (top | bottom | vertical | all) of [body] with radius [r]; [chamfer]: cuts them flat by r instead. */
        data class Fillet(val body: String, val r: Double, val edges: String, val chamfer: Boolean = false) : Call()
        /** [body] joined with its mirror image across the plane [plane] = [at] (plane x: the plane x = at). */
        data class Mirror(val body: String, val plane: Char, val at: Double) : Call()
        /** [body] joined with n - 1 copies, copy k moved by k (dx, dy, dz). */
        data class LinearPattern(val body: String, val n: Int, val dx: Double, val dy: Double, val dz: Double) : Call()
        /** [body] joined with n - 1 copies turned about the vertical axis through (x, y): equally spaced round [deg] (360:
         *  the full circle, n steps of 360 / n; less: n - 1 steps of deg / (n - 1)). */
        data class CircularPattern(val body: String, val n: Int, val x: Double, val y: Double, val deg: Double) : Call()
        /** AI plan Phase 1 feature tools (the arithmetic in code, not in the model): a round hole of [d] cut into [body]
         *  along [axis] at the position (x, y) for z, (y, z) for x, (x, z) for y, from the body's top (+ side) [depth] deep
         *  (0 = through the whole body); [cbore] > 0 adds a counterbore of that diameter [cdepth] deep from the same face. */
        data class Hole(val body: String, val d: Double, val axis: Char, val x: Double, val y: Double, val z: Double,
                        val depth: Double, val cbore: Double, val cdepth: Double) : Call()
        /** owner 2026-12-18 "هنعمل رقم ١": vertical holes of [d] at the body's corners, each centre [ex] mm from its X edge
         *  and [ey] mm from its Y edge as the request says; the app works out x and y from the body's box ([cornerPoints]).
         *  [corner] is all (the 4 corners) or one of +x+y, +x-y, -x+y, -x-y. Shape agreed with the stage-6 Kaggle thread. */
        data class CornerHole(val body: String, val d: Double, val corner: String, val ex: Double, val ey: Double,
                              val depth: Double, val cbore: Double, val cdepth: Double) : Call()
        /** [n] vertical holes of [d] on a circle of diameter [pcd] round (x, y), the first at [angle]° from +X, [depth] from
         *  the top (0 = through). */
        data class HoleCircle(val body: String, val n: Int, val d: Double, val pcd: Double, val x: Double, val y: Double,
                              val angle: Double, val depth: Double) : Call()
        /** A keyway [b] wide (Y), [t1] deep into the shaft's +X side, [length] long from [z] up; the shaft radius there is
         *  read from the body. */
        data class Keyway(val body: String, val b: Double, val t1: Double, val length: Double, val z: Double) : Call()
        /** docs/SCENE-TOOLS.md as model tools (owner 2026-12-26, stage 6): the numeric forms of the finger gestures ([AiScene]).
         *  Points are x, y, z triples on the body; [Mountain.ridge] is x, y, height triples on a box's top face. */
        data class Smooth(val body: String, val amount: Double, val level: Int) : Call()
        data class FieldLine(val points: DoubleArray, val thickness: Double, val threads: Int, val spread: Double, val arrow: Boolean) : Call()
        data class Groove(val body: String, val path: DoubleArray, val width: Double, val closed: Boolean) : Call()
        data class RingGroove(val body: String, val axis: Char, val at: Double, val width: Double) : Call()
        data class Opening(val body: String, val outline: DoubleArray, val depth: Double, val slope: Double) : Call()
        data class Mountain(val body: String, val ridge: DoubleArray, val width: Double, val rough: Double) : Call()
        data class Material(val body: String, val mat: String) : Call()
        data class StudioView(val on: Boolean) : Call()
        data class Lens(val kind: String) : Call()
        /** Not a model tool: the map code places a body built in its local frame by the world matrix [m] (4 x 4,
         *  column-major; docs/ai/ID-FRAMES.md). */
        data class Place(val body: String, val m: List<Double>) : Call()
        data class HexBolt(val d: Double, val pitch: Double, val L: Double, val b: Double, val s: Double, val k: Double,
                           val endChamfer: Double, val headChamfer: Double, val x: Double, val y: Double, val z: Double) : Call()
        data class HexNut(val d: Double, val pitch: Double, val s: Double, val m: Double, val hole: Double, val chamfer: Double,
                          val x: Double, val y: Double, val z: Double) : Call()
        /** AI plan Phase 1: the app's sketch + extrude. A profile of [lines] (ax, ay, bx, by each) and [circles] (cx, cy, r
         *  each) on the plane through [origin] spanned by unit [u], [v] (normal u x v), filled even-odd, extruded from
         *  [from] to [to] mm along the normal; [op] "new" makes a body, union / subtract / intersect change [target].
         *  [arcs]: sx, sy, ex, ey, cx, cy, sweep (degrees, + counter-clockwise) each, as a drawing gives them; cut into
         *  lines every 6° or less ([segs]). In the model's tool list since 2026-12-04 (owner: DeepCAD chat). */
        class SketchExtrude(val origin: DoubleArray, val u: DoubleArray, val v: DoubleArray, val lines: DoubleArray, val circles: DoubleArray,
                            val from: Double, val to: Double, val op: String, val target: String, val arcs: DoubleArray = DoubleArray(0)) : Call() {
            /** [lines] and every arc as lines. */
            val segs: DoubleArray by lazy {
                val o = ArrayList<Double>(lines.toList())
                for (i in 0 until arcs.size / 7) {
                    val sx = arcs[7 * i]; val sy = arcs[7 * i + 1]; val ex = arcs[7 * i + 2]; val ey = arcs[7 * i + 3]
                    val cx = arcs[7 * i + 4]; val cy = arcs[7 * i + 5]; val sw = Math.toRadians(arcs[7 * i + 6])
                    val r = Math.hypot(sx - cx, sy - cy); val a0 = Math.atan2(sy - cy, sx - cx)
                    val k = maxOf(2, Math.ceil(Math.abs(sw) / Math.toRadians(6.0) - 1e-9).toInt())
                    var px = sx; var py = sy
                    for (j in 1..k) {
                        val t = a0 + sw * j / k
                        val qx = if (j == k) ex else cx + r * Math.cos(t); val qy = if (j == k) ey else cy + r * Math.sin(t)
                        o += listOf(px, py, qx, qy); px = qx; py = qy
                    }
                }
                o.toDoubleArray()
            }
        }
        /** {"read_skill":"<name>","section":"<id>"}: a reference section of a loaded skill (AiSkills.section). */
        data class ReadSkill(val skill: String, val section: String) : Call() { override val changes = false }
        /** {"load_skill":"<name or words>"}: the skills are not in the system prompt (owner 2026-12-08); the model asks for one (AiSkills.load). */
        data class LoadSkill(val skill: String) : Call() { override val changes = false }
        /** {"unload_skill":"<name>"} (stage 6, owner 2026-12-17): the model is done with a loaded skill; the app takes its text
         *  out of the context (a new session with the same system prompt, see [run]) and answers "unloaded: <name>". */
        data class UnloadSkill(val skill: String, val reopen: Boolean = false) : Call() { override val changes = false }
    }

    class Spec(val name: String, val args: String, val what: String)

    // owner 2026-12-18 "الأمثلة تقل": short descriptions (keys unchanged; the grammar checks them)
    val TOOLS = listOf(
        Spec("createBox", "w, d, h, x, y, z (base centre, optional)", "box: w along X, d along Y, h up"),
        Spec("createBlock", "x0, x1, y0, y1, z0, z1", "box between these extents (a drawing's)"),
        Spec("createCylinder", "d, h, x, y, z (base centre, optional)", "upright cylinder"),
        Spec("createSphere", "d, x, y, z (centre, optional)", "sphere"),
        Spec("move", "body, dx, dy, dz", "moves a body"),
        Spec("rotate", "body, axis (x|y|z), deg", "turns a body about its centre"),
        Spec("combine", "op (union|subtract|intersect), target, with", "keeps the target's name; with is used up"),
        Spec("shell", "body, t", "hollows a body to wall t"),
        Spec("delete", "body", "removes a body"),
        Spec("listBodies", "", "the bodies and their sizes"),
        Spec("sketchExtrude", "origin [x,y,z], u [x,y,z], v [x,y,z], lines [[ax,ay,bx,by],...], circles [[cx,cy,r],...], arcs [[sx,sy,ex,ey,cx,cy,sweep deg],...], from, to, op (new|union|subtract|intersect), target (not for new)", "sketch on the plane origin, u, v extruded from..to along u x v; copy the drawing's sketch list"),
        Spec("calc", "expr (+ - * / ^ ( ) sqrt sin cos tan pi, degrees)", "use it for EVERY value you would compute"),
        Spec("createPrism", "sides (4|6|8), af (across flats), h, x, y, z (optional)", "regular prism, corners on X (hex heads, nuts)"),
        Spec("chamfer", "body, c, edges (top|bottom|both), deg (optional, 45)", "cone chamfer of a round face, c inside the outline (hex head or nut: c 0, deg 30)"),
        Spec("thread", "body, d, pitch, length, from (top|bottom), hand (r)", "outer thread M d x pitch from that end"),
        Spec("hole", "body, d, axis (z|x|y), x, y, z (centre), depth (0 = through), cbore (0 = none), cdepth", "round hole from the + side, optional counterbore"),
        Spec("cornerHole", "body, d, corner (all|+x+y|+x-y|-x+y|-x-y), ex, ey, depth, cbore, cdepth", "corner holes (all = 4); ex, ey = edge distances as written; the app finds x, y"),
        Spec("holeCircle", "body, n, d, pcd, x, y (centre), angle (first hole, from +X), depth (0 = through)", "n vertical holes on the bolt circle pcd"),
        Spec("keyway", "body, b, t1, length, z (start)", "keyway b wide, t1 deep, +X side, along Z"),
        Spec("subtractKeep", "target, with", "target minus with; with stays (tap a nut with its bolt)"),
        Spec("revolve", "profile [[r,z],...] (closed, r >= 0), deg (optional, 360), x, y (optional, axis)", "outline turned about the vertical axis"),
        Spec("loft", "sections [[z,d] or [z,x1,y1,x2,y2,...],...] (bottom up), x, y (optional), smooth (optional, false)", "body through the sections"),
        Spec("sweep", "d or profile [[u,v],...], path [[x,y,z],...], round (optional, corner radius)", "section carried along the path (pipes, springs)"),
        Spec("fillet", "body, r, edges (top|bottom|vertical|all)", "rounds those edges"),
        Spec("chamferEdges", "body, c, edges (top|bottom|vertical|all)", "45° chamfer on those edges"),
        Spec("mirror", "body, plane (x|y|z), at", "joined with its mirror across plane = at"),
        Spec("linearPattern", "body, n, dx, dy, dz (step)", "n copies in a row, joined"),
        Spec("circularPattern", "body, n, x, y (axis), deg (optional, 360)", "n copies round the vertical axis, joined"),
        Spec("hexBolt", "d, pitch, L, b, s, k, endChamfer, headChamfer (deg), x, y, z (head bearing face, optional)", "finished hex bolt"),
        Spec("hexNut", "d, pitch, s, m, hole, chamfer (deg), x, y, z (bottom face, optional)", "finished hex nut (tap it with subtractKeep)"))

    /** The scene tools: in the grammar, but not in [SYSTEM_PROMPT] (their lines come with the scene-tools skill, so the
     *  base prompt and the longest training rows do not grow). */
    val SCENE_TOOLS = listOf(
        Spec("smooth", "body, amount (0..1), level (1..3)", "rounds the whole shape"),
        Spec("fieldLine", "points [[x,y,z],...], thickness, threads (0..8), spread, arrow (true|false)", "a new glowing line through the points"),
        Spec("groove", "body, path [[x,y,z],...], width, closed (true|false)", "a groove along the path on the body"),
        Spec("ringGroove", "body, axis (x|y|z), at, width", "a groove all round where the plane axis = at cuts the body"),
        Spec("opening", "body, outline [[x,y,z],...], depth (+ sunk, - raised), slope (0..0.9)", "window, vent or pad inside the outline"),
        Spec("mountain", "body, ridge [[x,y,h],...], width, rough (0..1)", "a mountain under the ridge on a box's top face; h = crest height above it"),
        Spec("material", "body, mat (glow|graphite|blueGlass)", "the body's material"),
        Spec("studioView", "on (true|false)", "all edges on a dark background"),
        Spec("lens", "kind (normal|wide|veryWide)", "the camera lens"))

    /** The first line of every command-conversation system prompt (the grammar is chosen by it). */
    const val SYSTEM_HEAD = "You are the assistant of SolidSketch, a CAD app. Units are millimetres; Z is up; the ground is z = 0.\n"

    /** Context (owner 2026-12-04): a map task's system prompt with only its own [tools] and no examples. */
    fun systemFor(tools: Collection<String>): String = buildString {
        append(SYSTEM_HEAD)
        append("Each answer is exactly ONE line of JSON: a tool call {\"tool\":\"<name>\", <arguments>}, then {\"answer\":\"<short reply>\"} when done.\n")
        append("After a call you get \"Result: ...\" or \"Tool error: ...\" (fix the call).\nTools:\n")
        for (t in TOOLS + SCENE_TOOLS) if (t.name in tools) append("- ").append(t.name).append('(').append(t.args).append("): ").append(t.what).append('\n')
    }

    /** A question answered from the user guide (owner 2026-12-04): when the chosen skills include a guide-* section, the
     *  small prompt its training turns used (the head, no tools) with only the guide sections; else null (full prompt). */
    fun questionSystem(skillsBlock: String): String? {
        val parts = skillsBlock.split("\n# Skill: ").filter { it.isNotBlank() }
        val guide = parts.filter { it.startsWith("guide-") }
        if (guide.isEmpty()) return null
        return systemFor(emptySet()) + guide.joinToString("") { "\n# Skill: $it" }
    }

    // ---- owner's S25 Ultra 2026-12-08: the NPU build's window is 4,096 tokens and the full prompt alone is ~4,000 ----
    /** Tokens kept free for the first message (bodies, selection, request), the tool turns and the answer. */
    const val RESERVE = 1100
    /** General questions and small talk (no number, no modelling word): the light prompt, no tools, no skills. */
    const val LIGHT_SYSTEM = SYSTEM_HEAD +
        "Answer in the user's language with exactly one line of JSON: {\"answer\":\"<your reply>\"}.\n" +
        "You build 3D parts from typed requests (boxes, cylinders, spheres, holes, extrudes, fillets, copies, flanges, shafts); " +
        "short commands like \"box 40 x 20 x 10\" run directly. Bend and twist are not tools: they are Sky-mode gestures (bulge and bend).\n"
    private const val NO_BEND = "No tool bends or twists a body: for bend / twist / انحناء / لف answer " +
        "{\"cannot\":\"Bend and twist are Sky-mode gestures (bulge and bend), not a typed tool\"}.\n"
    private val MODEL_WORD = Regex("(?i)\\b(box|cube|block|cylinder|sphere|ball|hole|extrude|sketch|fillet|chamfer|shell|bend|twist|flange|shaft|bracket|plate|" +
        "pipe|bushing|nut|bolt|gear|make|create|draw|move|rotate|copy|delete|combine|union|subtract|bigger|smaller)\\b|صندوق|مكعب|اسطوان|أسطوان|كور|كره|كرة|خرم|ثقب|" +
        "اعمل|إعمل|ارسم|فلانش|عمود|لوح|انحن|انحني|لف |تويست|قص|احذف|امسح|حرك|لف|انسخ|ماسور|جلب|صامول|مسمار")
    private val DIGIT = Regex("[0-9\u0660-\u0669\u06F0-\u06F9]")

    fun isChat(text: String): Boolean = !DIGIT.containsMatchIn(text) && !MODEL_WORD.containsMatchIn(text)

    private val CORE_TOOLS = setOf("createBox", "createBlock", "createCylinder", "createSphere", "move", "rotate", "combine", "delete", "listBodies")
    /** The tools a request needs: the core ones plus every tool named (or hinted) in it. */
    fun relevantTools(text: String): Set<String> {
        val t = text.lowercase()
        return CORE_TOOLS + TOOLS.map { it.name }.filter { n -> t.contains(n.lowercase()) ||
            (n == "shell" && Regex("shell|hollow|فرغ|قشر").containsMatchIn(t)) ||
            (n == "sketchExtrude" && Regex("extrude|sketch|profile|بثق|اسكتش").containsMatchIn(t)) }
    }

    /** The skills index in the system prompt: each loadable skill's name and one-line description (the guide-* sections and the
     *  exam answer are left out). Owner 2026-12-08 ~08:35 UTC: the skills' bodies are not in the system prompt; stage 6
     *  (owner 2026-12-17): one line of description each, and the model unloads a skill when it is done with it. */
    fun skillIndex(all: List<AiSkills.Skill>): String {
        val list = all.filter { !it.name.startsWith("guide-") && !AiSkills.examAnswer(it) }
        if (list.isEmpty()) return ""
        return "\nSkills (load one when needed with {\"load_skill\":\"<name>\"}; when you are done with it, {\"unload_skill\":\"<name>\"}):\n" +
            list.joinToString("") { "- ${it.name}: ${oneLine(it.description)}\n" }
    }

    /** A skill's description as one short line: brackets dropped, the first sentence, at most [DESC_MAX] characters
     *  (the 8,192 window is tight; SYSTEM_PROMPT is about 1,700 Gemma 4 tokens since 2026-12-18). */
    fun oneLine(d: String): String {
        var t = d.replace(Regex("\\s*\\([^()]*\\)"), "").replace(Regex("\\s+"), " ").trim()
        Regex("^(.+?[.!?])(?:\\s|$)").find(t)?.let { t = it.groupValues[1] }
        return if (t.length <= DESC_MAX) t else t.take(DESC_MAX - 3).trimEnd() + "..."
    }
    const val DESC_MAX = 100

    class Fit(val kind: String, val system: String)

    /** The biggest system prompt that leaves [reserve] tokens of [ctx]: full + skills, full, compact (the request's tools,
     *  the skills that still fit, smallest first), else the light prompt. General questions always take the light one. */
    fun fitSystem(request: String, ctx: Int, skillsBlock: String, agentLines: String = "", reserve: Int = RESERVE): Fit {
        if (isChat(request)) return Fit("light", LIGHT_SYSTEM)
        val room = (if (ctx > 0) ctx else 4096) - reserve
        fun fits(s: String) = AiTokens.count(s) <= room   // owner 2026-12-18: real Gemma 4 tokens
        (SYSTEM_PROMPT + agentLines + skillsBlock).let { if (fits(it)) return Fit("full", it) }
        // 2026-12-18: the shrunk SYSTEM_PROMPT fits a 4,096 window without skills, so this fit keeps the no-bend rule too
        (SYSTEM_PROMPT + "\n" + NO_BEND.trimEnd() + agentLines).let { if (fits(it)) return Fit("no-skills", it) }
        var c = systemFor(relevantTools(request)) + NO_BEND + agentLines
        if (!fits(c)) return Fit("light", LIGHT_SYSTEM)
        for (sk in skillsBlock.split("\n# Skill: ").filter { it.isNotBlank() }.sortedBy { it.length })
            ("$c\n# Skill: $sk").let { if (fits(it)) c = it }
        return Fit("compact", c)
    }

    val SYSTEM_PROMPT: String = buildString {
        append(SYSTEM_HEAD)
        append("Each turn, answer with exactly ONE line of JSON: a tool call {\"tool\":\"<name>\", <arguments>}; when done {\"answer\":\"<short reply>\"}; if the tools cannot do it {\"cannot\":\"<why>\"} (never pretend it is done).\n")
        append("After a call you get \"Result: ...\" (new bodies are named there, e.g. \"Box 3\") or \"Tool error: ...\" (fix the call).\n")
        append("Tools (sizes in mm):\n")
        for (t in TOOLS) append("- ").append(t.name).append('(').append(t.args).append("): ").append(t.what).append('\n')
        append("Bodies are named as listBodies shows them; \"last\" is the newest. Sizes $MIN_MM to $MAX_MM mm.\n")
        append(AiCommands.promptBlock())  // point 10a: the command dictionary's examples
    }

    sealed class Parsed {
        data class Tool(val call: Call) : Parsed()
        data class Invalid(val error: String) : Parsed()
        data class Answer(val text: String) : Parsed()
        /** {"cannot":"<why>"}: the model says it cannot do the task with these tools; the request fails (a cross, not a tick). */
        data class Cannot(val text: String) : Parsed()
    }

    /** ToolValidator for every tool. */
    fun validate(answer: String): Parsed {
        val start = answer.indexOf('{')
        val end = answer.lastIndexOf('}')
        if (start < 0 || end <= start) return Parsed.Answer(answer.trim())
        val json = try { JSONObject(answer.substring(start, end + 1)) } catch (e: Exception) {
            return if ((TOOLS + SCENE_TOOLS).any { answer.contains(it.name) }) Parsed.Invalid("the JSON could not be read (${e.message})")
            else Parsed.Answer(answer.trim())
        }
        if (json.has("cannot")) return Parsed.Cannot(json.optString("cannot"))
        if (json.has("answer")) return Parsed.Answer(json.optString("answer"))
        if (json.has("load_skill")) return Parsed.Tool(Call.LoadSkill(json.optString("load_skill").trim().ifEmpty { return Parsed.Invalid("load_skill needs a skill name") }))
        if (json.has("unload_skill")) return Parsed.Tool(Call.UnloadSkill(json.optString("unload_skill").trim().ifEmpty { return Parsed.Invalid("unload_skill needs a skill name") }))
        if (json.has("read_skill")) return Parsed.Tool(Call.ReadSkill(json.optString("read_skill"), json.optString("section", "")))
        val tool = json.optString("tool", json.optString("name", ""))
        if (tool.isEmpty()) return Parsed.Invalid("write a tool call {\"tool\":...} or the final {\"answer\":\"...\"}")
        val a = json.optJSONObject("args") ?: json.optJSONObject("arguments") ?: json
        return try { Parsed.Tool(call(tool, a)) } catch (e: Bad) { Parsed.Invalid(e.message ?: "invalid call") }
    }

    private class Bad(msg: String) : Exception(msg)

    private fun num(a: JSONObject, k: String, lo: Double, hi: Double, def: Double? = null): Double {
        if (!a.has(k)) return def ?: throw Bad("\"$k\" is missing")
        val v = a.optDouble(k, Double.NaN)
        if (v.isNaN()) throw Bad("\"$k\" must be a number, got ${a.opt(k)}")
        if (v < lo || v > hi) throw Bad("\"$k\" = $v is out of range: give $lo to $hi")
        return v
    }

    private fun size(a: JSONObject, k: String) = num(a, k, MIN_MM, MAX_MM)
    private fun pos(a: JSONObject, k: String) = num(a, k, -MAX_POS, MAX_POS, 0.0)
    /** [[a, b], ...] (n numbers each) as one flat list. */
    private fun pairs(a: JSONObject, k: String, n: Int): DoubleArray {
        val j = a.optJSONArray(k) ?: throw Bad("\"$k\" is missing")
        val o = ArrayList<Double>()
        for (i in 0 until j.length()) { val e = j.optJSONArray(i) ?: throw Bad("\"$k\": each point is a list of $n numbers")
            if (e.length() != n) throw Bad("\"$k\": each point is a list of $n numbers")
            for (q in 0 until n) o += e.optDouble(q, Double.NaN).also { if (it.isNaN() || Math.abs(it) > MAX_POS) throw Bad("\"$k\" has a bad number") } }
        return o.toDoubleArray()
    }
    private fun points(a: JSONObject, k: String, min: Int): DoubleArray = pairs(a, k, 3).also {
        if (it.size < 3 * min) throw Bad("\"$k\" needs at least $min points")
    }
    private fun body(a: JSONObject, k: String = "body"): String {
        val v = a.optString(k, "").trim()
        if (v.isEmpty()) throw Bad("\"$k\" is missing: give a body name from listBodies, or \"last\"")
        return v
    }

    private fun call(tool: String, a: JSONObject): Call = when (tool) {
        "createBox" -> Call.Box(size(a, "w"), size(a, "d"), size(a, "h"), pos(a, "x"), pos(a, "y"), pos(a, "z"))
        "createCylinder" -> Call.Cylinder(size(a, "d"), size(a, "h"), pos(a, "x"), pos(a, "y"), pos(a, "z"))
        "createSphere" -> Call.Sphere(size(a, "d"), pos(a, "x"), pos(a, "y"), pos(a, "z"))
        "move" -> Call.Move(body(a), pos(a, "dx"), pos(a, "dy"), pos(a, "dz")).also {
            if (it.dx == 0.0 && it.dy == 0.0 && it.dz == 0.0) throw Bad("give at least one of dx, dy, dz")
        }
        "rotate" -> {
            val ax = a.optString("axis", "").lowercase()
            if (ax !in listOf("x", "y", "z")) throw Bad("\"axis\" must be x, y or z")
            Call.Rotate(body(a), ax[0], num(a, "deg", -360.0, 360.0))
        }
        "combine" -> {
            val op = a.optString("op", "").lowercase()
            if (op !in listOf("union", "subtract", "intersect")) throw Bad("\"op\" must be union, subtract or intersect")
            val t = body(a, "target"); val u = body(a, "with")  // not "tool": that key names the tool
            if (t.equals(u, ignoreCase = true)) throw Bad("target and with must be two different bodies")
            Call.Combine(op, t, u)
        }
        "shell" -> Call.Shell(body(a), size(a, "t"))
        "delete" -> Call.Delete(body(a))
        "listBodies" -> Call.ListBodies
        "calc" -> {
            val e = a.optString("expr", "").trim()
            if (e.isEmpty()) throw Bad("\"expr\" is missing (for example \"46/2 - 5.5\")")
            if (e.length > 120) throw Bad("\"expr\" is too long (120 characters at most)")
            try { AiCalc.eval(e) } catch (x: IllegalStateException) { throw Bad("calc: ${x.message}") }
            Call.Calc(e)
        }
        "createPrism" -> {
            val n = num(a, "sides", 3.0, 12.0, 6.0).toInt()
            if (n !in listOf(4, 6, 8)) throw Bad("\"sides\" must be 4, 6 or 8")
            Call.Prism(n, size(a, "af"), size(a, "h"), pos(a, "x"), pos(a, "y"), pos(a, "z"))
        }
        "chamfer" -> {
            val e = a.optString("edges", "top").lowercase().let { if (it == "all") "both" else it }
            if (e !in listOf("top", "bottom", "both")) throw Bad("\"edges\" must be top, bottom or both")
            val c = num(a, "c", 0.0, MAX_MM); val deg = num(a, "deg", 1.0, 89.0, 45.0)
            if (c == 0.0 && deg == 45.0) throw Bad("c 0 needs a deg below 45 (e.g. 30 for a hexagon head)")
            Call.Chamfer(body(a), c, e, deg)
        }
        "thread" -> {
            val from = a.optString("from", "top").lowercase()
            if (from !in listOf("top", "bottom")) throw Bad("\"from\" must be top or bottom")
            val hand = a.optString("hand", "r").lowercase().firstOrNull() ?: 'r'
            if (hand != 'r') throw Bad("only right-hand threads (hand r)")
            Call.Thread(body(a), size(a, "d"), num(a, "pitch", 0.2, 10.0), size(a, "length"), from, hand)
        }
        "sketchExtrude" -> {
            fun vec(k: String, n: Int): DoubleArray { val j = a.optJSONArray(k) ?: throw Bad("\"$k\" is missing")
                if (j.length() % n != 0 || (n == 3 && k != "circles" && j.length() != 3)) throw Bad("\"$k\" needs ${if (n == 3 && k != "circles") "3 numbers" else "groups of $n numbers"}")
                return DoubleArray(j.length()) { i -> j.optDouble(i, Double.NaN).also { if (it.isNaN() || Math.abs(it) > MAX_POS) throw Bad("\"$k\" has a bad number") } } }
            fun flat(k: String, n: Int): DoubleArray { val j = a.optJSONArray(k) ?: return DoubleArray(0)
                val o = ArrayList<Double>(); for (i in 0 until j.length()) { val e = j.optJSONArray(i) ?: throw Bad("\"$k\": each item is a list of $n numbers")
                    if (e.length() != n) throw Bad("\"$k\": each item is a list of $n numbers"); for (q in 0 until n) o += e.optDouble(q, Double.NaN).also { if (it.isNaN()) throw Bad("\"$k\" has a bad number") } }
                return o.toDoubleArray() }
            val u = vec("u", 3); val v = vec("v", 3)
            if (Math.abs(Math.sqrt(u[0] * u[0] + u[1] * u[1] + u[2] * u[2]) - 1) > 1e-3 || Math.abs(Math.sqrt(v[0] * v[0] + v[1] * v[1] + v[2] * v[2]) - 1) > 1e-3 ||
                Math.abs(u[0] * v[0] + u[1] * v[1] + u[2] * v[2]) > 1e-3) throw Bad("u and v must be unit vectors at right angles")
            val lines = flat("lines", 4); val circles = flat("circles", 3); val arcs = flat("arcs", 7)
            if (lines.isEmpty() && circles.isEmpty() && arcs.isEmpty()) throw Bad("the profile needs lines, arcs or circles")
            for (i in 0 until arcs.size / 7) {
                val r0 = Math.hypot(arcs[7 * i] - arcs[7 * i + 4], arcs[7 * i + 1] - arcs[7 * i + 5]); val r1 = Math.hypot(arcs[7 * i + 2] - arcs[7 * i + 4], arcs[7 * i + 3] - arcs[7 * i + 5])
                if (r0 < 1e-6 || Math.abs(r0 - r1) > maxOf(0.01, 0.001 * r0)) throw Bad("arc ${i + 1}: start and end must be the same distance from the centre")
                if (Math.abs(arcs[7 * i + 6]) < 1e-6 || Math.abs(arcs[7 * i + 6]) > 360) throw Bad("arc ${i + 1}: sweep must be -360..360 degrees, not 0")
            }
            val op = a.optString("op", "new").lowercase()
            if (op !in listOf("new", "union", "subtract", "intersect")) throw Bad("\"op\" must be new, union, subtract or intersect")
            val from = num(a, "from", -MAX_MM, MAX_MM, 0.0); val to = num(a, "to", -MAX_MM, MAX_MM)
            if (Math.abs(to - from) < MIN_MM) throw Bad("from and to must differ")
            Call.SketchExtrude(vec("origin", 3), u, v, lines, circles, minOf(from, to), maxOf(from, to), op, if (op == "new") "" else body(a, "target"), arcs)
        }
        "createBlock" -> {
            val v = listOf("x0", "x1", "y0", "y1", "z0", "z1").map { pos(a, it).also { _ -> if (!a.has(it)) throw Bad("\"$it\" is missing") } }
            val w = Math.abs(v[1] - v[0]); val d = Math.abs(v[3] - v[2]); val h = Math.abs(v[5] - v[4])
            if (minOf(w, d, h) < MIN_MM) throw Bad("each extent needs two different values (x0 ≠ x1, y0 ≠ y1, z0 ≠ z1)")
            if (maxOf(w, d, h) > MAX_MM) throw Bad("sizes must be $MIN_MM..$MAX_MM mm")
            Call.Block(v[0], v[1], v[2], v[3], v[4], v[5])
        }
        "hole" -> {
            val ax = a.optString("axis", "z").lowercase().firstOrNull() ?: 'z'
            if (ax !in "xyz") throw Bad("\"axis\" must be z, x or y")
            val cb = num(a, "cbore", 0.0, MAX_MM, 0.0); val d = size(a, "d")
            if (cb > 0 && cb <= d) throw Bad("cbore must be bigger than d (or 0 for none)")
            Call.Hole(body(a), d, ax, pos(a, "x"), pos(a, "y"), pos(a, "z"), num(a, "depth", 0.0, MAX_MM, 0.0), cb,
                if (cb > 0) size(a, "cdepth") else num(a, "cdepth", 0.0, MAX_MM, 0.0))
        }
        "smooth" -> Call.Smooth(body(a), num(a, "amount", 0.01, 1.0), num(a, "level", 1.0, 3.0, 2.0).toInt())
        "fieldLine" -> Call.FieldLine(points(a, "points", 2), size(a, "thickness"), num(a, "threads", 0.0, 8.0, 2.0).toInt(),
            num(a, "spread", 0.0, MAX_MM, 0.0), a.optBoolean("arrow", false))
        "groove" -> Call.Groove(body(a), points(a, "path", 2), size(a, "width"), a.optBoolean("closed", false))
        "ringGroove" -> {
            val ax = a.optString("axis", "").lowercase()
            if (ax !in listOf("x", "y", "z")) throw Bad("\"axis\" must be x, y or z")
            Call.RingGroove(body(a), ax[0], pos(a, "at"), size(a, "width"))
        }
        "opening" -> {
            val depth = num(a, "depth", -MAX_MM, MAX_MM)
            if (depth == 0.0) throw Bad("\"depth\" must not be 0 (+ sunk, - raised)")
            Call.Opening(body(a), points(a, "outline", 3), depth, num(a, "slope", 0.0, 0.9, 0.1))
        }
        "mountain" -> Call.Mountain(body(a), points(a, "ridge", 2), size(a, "width"), num(a, "rough", 0.0, 1.0, 0.35))
        "material" -> {
            val m = a.optString("mat", "").trim()
            Call.Material(body(a), listOf("glow", "graphite", "blueGlass").firstOrNull { it.equals(m, true) } ?: throw Bad("\"mat\" must be glow, graphite or blueGlass"))
        }
        "studioView" -> { if (!a.has("on")) throw Bad("\"on\" is missing"); Call.StudioView(a.optBoolean("on")) }
        "lens" -> Call.Lens(listOf("normal", "wide", "veryWide").firstOrNull { it.equals(a.optString("kind"), true) } ?: throw Bad("\"kind\" must be normal, wide or veryWide"))
        "cornerHole" -> {
            val corner = a.optString("corner", "").trim().lowercase()
            if (corner !in CORNERS) throw Bad("\"corner\" must be one of ${CORNERS.joinToString(", ")}")
            val cb = num(a, "cbore", 0.0, MAX_MM, 0.0); val d = size(a, "d")
            if (cb > 0 && cb <= d) throw Bad("cbore must be bigger than d (or 0 for none)")
            Call.CornerHole(body(a), d, corner, size(a, "ex"), size(a, "ey"), num(a, "depth", 0.0, MAX_MM, 0.0), cb,
                if (cb > 0) size(a, "cdepth") else num(a, "cdepth", 0.0, MAX_MM, 0.0))
        }
        "holeCircle" -> {
            val n = num(a, "n", 1.0, 64.0).toInt()
            Call.HoleCircle(body(a), n, size(a, "d"), size(a, "pcd"), pos(a, "x"), pos(a, "y"), num(a, "angle", -360.0, 360.0, 0.0),
                num(a, "depth", 0.0, MAX_MM, 0.0))
        }
        "keyway" -> Call.Keyway(body(a), size(a, "b"), size(a, "t1"), size(a, "length"), pos(a, "z"))
        "subtractKeep" -> {
            val t = body(a, "target"); val u = body(a, "with")
            if (t.equals(u, ignoreCase = true)) throw Bad("target and with must be two different bodies")
            Call.SubtractKeep(t, u)
        }
        "revolve" -> {
            val pr = pairs(a, "profile", 2)
            if (pr.size < 6) throw Bad("\"profile\" needs at least 3 points [r,z]")
            if ((0 until pr.size / 2).any { pr[2 * it] < -1e-9 }) throw Bad("r must not be negative (the axis is r = 0)")
            Call.Revolve(pr, num(a, "deg", 1.0, 360.0, 360.0), pos(a, "x"), pos(a, "y"))
        }
        "loft" -> {
            val j = a.optJSONArray("sections") ?: throw Bad("\"sections\" is missing")
            if (j.length() < 2) throw Bad("a loft needs at least 2 sections")
            val sec = (0 until j.length()).map { i -> val e = j.optJSONArray(i) ?: throw Bad("section ${i + 1} must be [z,d] or [z,x1,y1,...]")
                DoubleArray(e.length()) { q -> e.optDouble(q, Double.NaN).also { v -> if (v.isNaN() || Math.abs(v) > MAX_POS) throw Bad("section ${i + 1} has a bad number") } }
                    .also { if (it.size != 2 && (it.size < 7 || it.size % 2 == 0)) throw Bad("section ${i + 1} must be [z,d] or [z,x1,y1,x2,y2,x3,y3,...]")
                        if (it.size == 2 && it[1] < MIN_MM) throw Bad("section ${i + 1}: d must be > 0") } }
            if ((1 until sec.size).any { sec[it][0] <= sec[it - 1][0] }) throw Bad("the sections must go up: each z higher than the one before")
            Call.Loft(sec, pos(a, "x"), pos(a, "y"), a.optBoolean("smooth", false))
        }
        "sweep" -> {
            val path = pairs(a, "path", 3); if (path.size < 6) throw Bad("\"path\" needs at least 2 points [x,y,z]")
            val pr = if (a.has("profile")) pairs(a, "profile", 2) else DoubleArray(0)
            val d = if (pr.isEmpty()) size(a, "d") else 0.0
            if (pr.isNotEmpty() && pr.size < 6) throw Bad("\"profile\" needs at least 3 points [u,v]")
            Call.Sweep(pr, d, path, num(a, "round", 0.0, MAX_MM, 0.0))
        }
        "fillet", "chamferEdges" -> {
            val e = a.optString("edges", "top").lowercase().let { if (it == "both") "all" else it }
            if (e !in listOf("top", "bottom", "vertical", "all")) throw Bad("\"edges\" must be top, bottom, vertical or all")
            if (tool == "fillet") Call.Fillet(body(a), size(a, "r"), e) else Call.Fillet(body(a), size(a, "c"), e, chamfer = true)
        }
        "mirror" -> {
            val pl = a.optString("plane", "").lowercase()
            if (pl !in listOf("x", "y", "z")) throw Bad("\"plane\" must be x, y or z")
            Call.Mirror(body(a), pl[0], pos(a, "at"))
        }
        "linearPattern" -> Call.LinearPattern(body(a), num(a, "n", 2.0, 100.0).toInt(), pos(a, "dx"), pos(a, "dy"), pos(a, "dz")).also {
            if (it.dx == 0.0 && it.dy == 0.0 && it.dz == 0.0) throw Bad("give the step: at least one of dx, dy, dz")
        }
        "circularPattern" -> Call.CircularPattern(body(a), num(a, "n", 2.0, 360.0).toInt(), pos(a, "x"), pos(a, "y"), num(a, "deg", 1.0, 360.0, 360.0))
        "hexBolt" -> Call.HexBolt(size(a, "d"), num(a, "pitch", 0.2, 10.0), size(a, "L"), num(a, "b", 0.0, MAX_MM), size(a, "s"),
            size(a, "k"), num(a, "endChamfer", 0.0, 50.0, 0.0), num(a, "headChamfer", 0.0, 60.0, 0.0), pos(a, "x"), pos(a, "y"), pos(a, "z")).also {
            if (it.s <= it.d) throw Bad("s (across flats) must be bigger than d")
            if (it.b > it.L) throw Bad("the thread length b must not be longer than L")
        }
        "hexNut" -> Call.HexNut(size(a, "d"), num(a, "pitch", 0.2, 10.0), size(a, "s"), size(a, "m"), size(a, "hole"),
            num(a, "chamfer", 0.0, 60.0, 0.0), pos(a, "x"), pos(a, "y"), pos(a, "z")).also {
            if (it.hole >= it.s) throw Bad("the hole must be smaller than s")
        }
        else -> throw Bad("unknown tool \"$tool\"; the tools are ${(TOOLS + SCENE_TOOLS).joinToString(", ") { it.name }}")
    }

    /** The CAD side: runs a valid call and returns the result text, or throws with the reason (sent back to the model). */
    interface Host {
        /** Called once before the first call that changes the model (the request's one undo step). */
        fun beginChange()
        fun exec(call: Call): String
    }

    data class Step(val call: Call, val result: String, val ok: Boolean)

    sealed class Outcome {
        abstract val steps: List<Step>
        data class Done(val answer: String, override val steps: List<Step>) : Outcome()
        data class Failed(val error: String, override val steps: List<Step>) : Outcome()
    }

    fun feedback(error: String) = "Tool error: $error. Answer with exactly one corrected line of JSON."

    /** The AgentLoop: ask, validate, run, send the result back, until the model answers, [TRIES] invalid answers in a row,
     *  or [MAX_STEPS] calls. */
    /** Each tool's keys in order (for the repairs of positional calls). */
    /** cornerHole's corner names: all, or one corner by the signs of its x and y. */
    val CORNERS = listOf("all", "+x+y", "+x-y", "-x+y", "-x-y")

    /** owner 2026-12-18 "هنعمل رقم ١" (the model kept flipping corner-hole signs): the hole centres of a cornerHole call in a
     *  body whose box is [bb] (x0 y0 z0 x1 y1 z1): x = x1 - ex for +x, x0 + ex for -x, the same for y; order -x-y, +x-y,
     *  +x+y, -x+y. A hole that would cut an edge, or holes that would run into each other, is an error. */
    fun cornerPoints(bb: DoubleArray, corner: String, ex: Double, ey: Double, d: Double): List<DoubleArray> {
        val w = bb[3] - bb[0]; val dd = bb[4] - bb[1]
        if (ex < d / 2 || ey < d / 2) throw IllegalArgumentException("ex and ey must be at least half of d (${AiCommands.f(d / 2)}): the hole would cut the edge")
        val fits = if (corner == "all") w - 2 * ex >= d && dd - 2 * ey >= d   // the two holes along each edge do not meet
                   else ex <= w - d / 2 && ey <= dd - d / 2
        if (!fits) throw IllegalArgumentException("ex ${AiCommands.f(ex)}, ey ${AiCommands.f(ey)} do not fit holes Ø${AiCommands.f(d)} in a body ${AiCommands.f(w)} x ${AiCommands.f(dd)} mm")
        val all = linkedMapOf("-x-y" to doubleArrayOf(bb[0] + ex, bb[1] + ey), "+x-y" to doubleArrayOf(bb[3] - ex, bb[1] + ey),
            "+x+y" to doubleArrayOf(bb[3] - ex, bb[4] - ey), "-x+y" to doubleArrayOf(bb[0] + ex, bb[4] - ey))
        return if (corner == "all") all.values.toList() else listOf(all[corner] ?: throw IllegalArgumentException("no corner \"$corner\""))
    }

    /** The Result text of a cornerHole call: the hole count, size and the centres the app worked out. */
    fun cornersWhat(c: Call.CornerHole, pts: List<DoubleArray>): String =
        (if (pts.size == 1) "hole" else "${pts.size} holes") + " Ø${AiCommands.f(c.d)} " + (if (c.depth > 0) "${AiCommands.f(c.depth)} deep" else "through") +
            (if (c.cbore > 0) ", counterbore Ø${AiCommands.f(c.cbore)} x ${AiCommands.f(c.cdepth)}" else "") +
            " at " + pts.joinToString(", ") { "x ${AiCommands.f(it[0])} y ${AiCommands.f(it[1])}" }

    val KEYS = mapOf("createBox" to listOf("w", "d", "h", "x", "y", "z"), "createCylinder" to listOf("d", "h", "x", "y", "z"),
        "createSphere" to listOf("d", "x", "y", "z"), "createBlock" to listOf("x0", "x1", "y0", "y1", "z0", "z1"), "move" to listOf("body", "dx", "dy", "dz"), "rotate" to listOf("body", "axis", "deg"),
        "combine" to listOf("op", "target", "with"), "shell" to listOf("body", "t"), "delete" to listOf("body"), "listBodies" to emptyList(), "calc" to listOf("expr"), "sketchExtrude" to listOf("origin", "u", "v", "lines", "circles", "arcs", "from", "to", "op", "target"),
        "createPrism" to listOf("sides", "af", "h", "x", "y", "z"), "chamfer" to listOf("body", "c", "edges", "deg"),
        "thread" to listOf("body", "d", "pitch", "length", "from", "hand"), "subtractKeep" to listOf("target", "with"),
        "hole" to listOf("body", "d", "axis", "x", "y", "z", "depth", "cbore", "cdepth"),
        "cornerHole" to listOf("body", "d", "corner", "ex", "ey", "depth", "cbore", "cdepth"),
        "holeCircle" to listOf("body", "n", "d", "pcd", "x", "y", "angle", "depth"), "keyway" to listOf("body", "b", "t1", "length", "z"),
        "hexBolt" to listOf("d", "pitch", "L", "b", "s", "k", "endChamfer", "headChamfer", "x", "y", "z"),
        "hexNut" to listOf("d", "pitch", "s", "m", "hole", "chamfer", "x", "y", "z"),
        "revolve" to listOf("profile", "deg", "x", "y"), "loft" to listOf("sections", "x", "y", "smooth"), "sweep" to listOf("d", "profile", "path", "round"),
        "fillet" to listOf("body", "r", "edges"), "chamferEdges" to listOf("body", "c", "edges"), "mirror" to listOf("body", "plane", "at"), "linearPattern" to listOf("body", "n", "dx", "dy", "dz"),
        "circularPattern" to listOf("body", "n", "x", "y", "deg"),
        "smooth" to listOf("body", "amount", "level"), "fieldLine" to listOf("points", "thickness", "threads", "spread", "arrow"),
        "groove" to listOf("body", "path", "width", "closed"), "ringGroove" to listOf("body", "axis", "at", "width"),
        "opening" to listOf("body", "outline", "depth", "slope"), "mountain" to listOf("body", "ridge", "width", "rough"),
        "material" to listOf("body", "mat"), "studioView" to listOf("on"), "lens" to listOf("kind"))

    /** Part C: the usual slips turned into the one JSON line, or null: createBox(20, 30, 40) / createBox(w=20, ...),
     *  ["createBox", 20, 30, 40], {"tool":"createBox","args":[20, 30, 40]} and code fences. Used once per bad answer. */
    fun repair(answer: String): String? {
        val t = answer.trim().removePrefix("```json").removePrefix("```").removeSuffix("```").trim()
        fun build(tool: String, vals: List<String>): String? {
            val keys = KEYS[tool] ?: return null
            val o = JSONObject().put("tool", tool)
            var i = 0
            for (v in vals.map { it.trim().trim('"', '\'') }.filter { it.isNotEmpty() }) {
                val kv = Regex("^([A-Za-z]+)\\s*[=:]\\s*(.+)$").find(v)
                val (k, x) = if (kv != null) kv.groupValues[1] to kv.groupValues[2].trim().trim('"', '\'') else (keys.getOrNull(i++) ?: return null) to v
                o.put(k, x.toDoubleOrNull() ?: x)
            }
            return o.toString()
        }
        Regex("^([A-Za-z]+)\\s*\\((.*)\\)\\s*;?$", RegexOption.DOT_MATCHES_ALL).find(t)?.let { m ->
            return build(m.groupValues[1], if (m.groupValues[2].isBlank()) emptyList() else m.groupValues[2].split(','))
        }
        if (t.startsWith("[")) return try {
            val a = org.json.JSONArray(t); build(a.getString(0), (1 until a.length()).map { a.get(it).toString() })
        } catch (e: Exception) { null }
        return try {
            val o = JSONObject(t.substring(t.indexOf('{'), t.lastIndexOf('}') + 1))
            val arr = o.optJSONArray("args") ?: o.optJSONArray("arguments") ?: return null
            build(o.optString("tool", o.optString("name")), (0 until arr.length()).map { arr.get(it).toString() })
        } catch (e: Exception) { null }
    }

    /** Part C: the biggest new size of a call (mm), for the 1000 mm question. */
    fun bigSize(c: Call): Double = when (c) {
        is Call.Box -> maxOf(c.w, c.d, c.h); is Call.Block -> c.box().let { maxOf(it.w, it.d, it.h) }; is Call.Cylinder -> maxOf(c.dia, c.h); is Call.Sphere -> c.dia
        is Call.Prism -> maxOf(c.af, c.h); is Call.HexBolt -> maxOf(c.L + c.k, c.s); is Call.HexNut -> maxOf(c.s, c.m)
        else -> 0.0
    }

    /** Part C: the body list sent before each request: "Bodies: "Box 1" 20 x ... [selected]; "Bolt 2" ... [last]". */
    fun bodyList(bodies: List<Pair<String, String>>, selected: String?): String =
        if (bodies.isEmpty()) "Bodies: none" else "Bodies: " + bodies.mapIndexed { i, (n, d) ->
            "\"$n\": $d" + (if (n == selected) " [selected]" else "") + (if (i == bodies.size - 1) " [last]" else "")
        }.joinToString("; ")

    /** Part C: the skills' context budget: what the context leaves after the base prompt and room for the turns. */
    fun skillsBudget(ctxTokens: Int): Int {
        val ctx = if (ctxTokens > 0) ctxTokens else 4096
        // owner's S25 Ultra 2026-12-08 (4,166 >= 4,096 on the NPU): system + skills leave RESERVE tokens for the body list,
        // the request, the tool turns and the answer
        return (ctx - RESERVE - AiTokens.count(SYSTEM_PROMPT)).coerceAtLeast(150)   // the rest: [fitSystem]
    }

    /** The Ø values of a drawing text. */
    fun diameters(text: String) = Regex("[ØΦ⌀]\\s*(\\d+(?:\\.\\d+)?)").findAll(text).mapNotNull { it.groupValues[1].toDoubleOrNull() }.toSet()

    /** Spot check error 7 (flange "Disc Ø60" made as a 60 x 60 box): the refusal when [c0] is a square box whose side is
     *  one of the drawing's [diameters]; null otherwise. */
    fun roundAsBox(c0: Call, diameters: Set<Double>): String? {
        val c = if (c0 is Call.Block) c0.box() else c0
        if (c !is Call.Box || Math.abs(c.w - c.d) > 1e-6 || c.w !in diameters) return null
        return "the drawing gives Ø${AiCommands.f(c.w)}: a round part is a cylinder, " +
            "{\"tool\":\"createCylinder\",\"d\":${AiCommands.f(c.w)},\"h\":${AiCommands.f(c.h)},\"x\":${AiCommands.f(c.x)},\"y\":${AiCommands.f(c.y)},\"z\":${AiCommands.f(c.z)}}, not a box"
    }

    // ---- QDC 100-question test, 2026-12-14 (owner 10:53 "عاوز أعرف أسباب الغلط ايه و نصلحها"): 24 of 100 failed. The training rows
    // (22,564 in solidsketch-ai-train-z2c and -v2) have no "cannot" answer, no createPrism call, no cm size and no question back to
    // the user, so the model invents what the request leaves out. These checks hold the first create of a one-request agent
    // (AiAgents) to what the request says; the model gets a Tool error and asks the user or answers "cannot" instead.

    /** The request text the model gets: Arabic-Indic digits as 0-9 (e19 "١٨" was read as 14), a letter O inside a number as 0
     *  (e29 "5O" was read as 5) and "N cm" / "a x b x c cm" as mm (e34, e35 used cm values as mm). */
    fun normTask(text: String): String {
        // stage 6 group 6 (n63 "٧٫٥" came out as "7٫5"): the Arabic decimal mark ٫ is a "."
        var t = buildString { for (c in text) append(when (c) { in '٠'..'٩' -> '0' + (c - '٠'); in '۰'..'۹' -> '0' + (c - '۰'); '٫' -> '.'; else -> c }) }
        t = Regex("(?<![\\p{L}\\d.])(?=[0-9oO.]*\\d)[0-9oO]+(?:\\.[0-9oO]+)?(?![\\p{L}\\d])").replace(t) { it.value.replace('o', '0').replace('O', '0') }
        val n = "\\d+(?:\\.\\d+)?"
        t = Regex("($n)((?:\\s*(?:x|×|\\*|by|في)\\s*$n)*)\\s*(?:cm|centimet(?:er|re)s?|سم)(?![\\p{L}])", RegexOption.IGNORE_CASE).replace(t) { m ->
            Regex(n).replace(m.groupValues[1] + m.groupValues[2]) { AiCommands.f(it.value.toDouble() * 10) } + " mm" }
        // stage 6 group 9 (b5_54 "2 inch", b5_100 "32 x 32 x 5 meters"): inch and m as mm too; not before a digit (m3) or a letter (mm)
        for ((unit, k) in listOf("inch(?:es)?|بوصة|بوصه|بوصات|انش|إنش" to 25.4, "m|meters?|metres?|متر|مترات|أمتار|امتار" to 1000.0))
            t = Regex("($n)((?:\\s*(?:x|×|\\*|by|في)\\s*$n)*)\\s*(?:$unit)(?![\\p{L}\\d²³])", RegexOption.IGNORE_CASE).replace(t) { m ->
                Regex(n).replace(m.groupValues[1] + m.groupValues[2]) { AiCommands.f(it.value.toDouble() * k) } + " mm" }
        return t
    }

    /** The number of sides a request names (triangle 3, pentagon 5, "12-sided" ...); null when it names none. */
    fun sidesNamed(text: String): Int? {
        val t = normTask(text).lowercase()
        Regex("(\\d+)\\s*-?\\s*(?:sided|sides|أضلاع|ضلع)").find(t)?.let { return it.groupValues[1].toIntOrNull() }
        for ((w, k) in listOf("triang" to 3, "مثلث" to 3, "square" to 4, "مربع" to 4, "pentagon" to 5, "خماسي" to 5, "hexagon" to 6, "hex" to 6,
                "سداسي" to 6, "heptagon" to 7, "سباعي" to 7, "octagon" to 8, "ثماني" to 8)) if (t.contains(w)) return k
        return null
    }

    private val PRISM = Regex("prism|منشور", RegexOption.IGNORE_CASE)
    private val RADIUS = Regex("radius|\\br\\s*=?\\s*\\d|نصف قطر|نصف القطر", RegexOption.IGNORE_CASE)

    /** "40 x 30 x 20" -> "40 ; 30 ; 20", so an x between two sizes is not read as an x position. */
    private fun unSep(t: String) = Regex("(\\d+(?:\\.\\d+)?)\\s*(?:x|×|\\*|by)\\s*(?=\\d)", RegexOption.IGNORE_CASE).replace(t) { it.groupValues[1] + " ; " }

    /** x / y / z the request gives ("at x 10 y -5", "x ٠", "at 0,0"). */
    fun axesGiven(text: String): Map<Char, Double> {
        val t = unSep(normTask(text)); val m = HashMap<Char, Double>()
        Regex("(?<![\\p{L}\\d.])([xyz])\\s*[=:]?\\s*(-?\\d+(?:\\.\\d+)?)", RegexOption.IGNORE_CASE).findAll(t).forEach { m[it.groupValues[1].lowercase()[0]] = it.groupValues[2].toDouble() }
        if (m.isEmpty()) Regex("\\bat\\s*(-?\\d+(?:\\.\\d+)?)\\s*,\\s*(-?\\d+(?:\\.\\d+)?)(?:\\s*,\\s*(-?\\d+(?:\\.\\d+)?))?", RegexOption.IGNORE_CASE).find(t)?.let { g ->
            m['x'] = g.groupValues[1].toDouble(); m['y'] = g.groupValues[2].toDouble(); g.groupValues[3].toDoubleOrNull()?.let { m['z'] = it } }
        return m
    }

    /** Every x / y / z value the request gives, in order (a request for two bodies gives two x's). */
    fun axesAll(text: String): Map<Char, List<Double>> {
        val t = unSep(normTask(text)); val m = HashMap<Char, MutableList<Double>>()
        Regex("(?<![\\p{L}\\d.])([xyz])\\s*[=:]?\\s*(-?\\d+(?:\\.\\d+)?)", RegexOption.IGNORE_CASE).findAll(t).forEach {
            m.getOrPut(it.groupValues[1].lowercase()[0]) { ArrayList() } += it.groupValues[2].toDouble() }
        axesGiven(text).forEach { (a, v) -> if (m[a]?.contains(v) != true) m.getOrPut(a) { ArrayList() } += v }
        return m
    }

    private val SHAPE = Regex("(?i)\\b(?:box|cube|cylinder|sphere|ball|prism|plate|disc|disk|block)\\b|صندوق|مكعب|اسطوان|أسطوان|كرة|كره|منشور|لوح")
    private val SHAPES = Regex("(?i)\\b(?:boxes|cubes|cylinders|spheres|balls|prisms|plates|discs|disks|blocks)\\b|صندوقين|صناديق|مكعبين|مكعبات|اسطوانتين|أسطوانتين|اسطوانات|أسطوانات|كرتين|كرات")
    /** Stage 6 group 7 (b5_60 two cubes at x 0 and x 84, b5_66 a box at z 0 and a cylinder at z 10): the request names more than one body. */
    fun multiBody(text: String): Boolean = SHAPES.containsMatchIn(text) || SHAPE.findAll(text).count() >= 2

    private val HOLE = Regex("(?i)\\bholes?\\b|ثقب|ثقوب|خرم|خروم")
    /** Coordinator 2026-12-18 (stage-6 rows: "plate 100 x 64 x 5, centred on the origin, with 8 mm holes at x -25 y 0 and x 25 y 0"):
     *  the text without its hole clauses (a hole word up to the next body word), so a hole's x / y is not read as the body's place. */
    fun withoutHoles(text: String): String {
        var t = text
        while (true) {
            val h = HOLE.find(t) ?: return t
            val end = SHAPE.find(t, h.range.last + 1)?.range?.first ?: t.length
            t = t.substring(0, h.range.first) + " " + t.substring(end)
        }
    }

    /** Owner 2026-12-14 (e40): an Arabic request gets the question back in Arabic. */
    private fun arabic(s: String) = s.any { it in '\u0600'..'\u06FF' }
    private val AR = mapOf("width" to "العرض", "depth" to "العمق", "height" to "الارتفاع", "diameter" to "القطر", "across-flats size" to "العرض بين الوجهين",
        "box" to "الصندوق", "cylinder" to "الأسطوانة", "sphere" to "الكرة", "prism" to "المنشور")

    /** The refusal when [request] asks for a prism of 3, 5, 7, 12 ... sides; null otherwise. */
    fun unsupportedPrism(request: String): String? {
        val t = normTask(request); val n = sidesNamed(t) ?: return null
        return if (n !in listOf(4, 6, 8) && PRISM.containsMatchIn(t))
            "the request asks for a $n-sided prism and createPrism makes 4, 6 or 8 sides only. Answer {\"cannot\":\"${if (arabic(request)) "المنشور بيتعمل بـ 4 أو 6 أو 8 أضلاع بس" else "createPrism makes 4, 6 or 8 sides only"}\"}" else null
    }

    /** The refusal when the first create of [c] uses a size, a position or a number of sides that [request] does not give; null
     *  otherwise. Sizes come from the request's numbers other than its x / y / z, each used once (a cube's one size for all three). */
    fun notInRequest(c: Call, request: String): String? {
        val t = normTask(request)
        val what = when (c) { is Call.Box, is Call.Block -> "box"; is Call.Cylinder -> "cylinder"; is Call.Sphere -> "sphere"; is Call.Prism -> "prism"; else -> return null }
        val n = sidesNamed(t)
        unsupportedPrism(t)?.let { return it }
        if (c is Call.Prism) {
            if (n == null) return "the request names no number of sides. Answer {\"answer\":\"${if (arabic(request)) "المنشور عدد أضلاعه كام: 4 ولا 6 ولا 8؟" else "How many sides should the prism have: 4, 6 or 8?"}\"}"
            if (n != c.sides) return "the request asks for $n sides: use \"sides\":$n"
        }
        val b = if (c is Call.Block) c.box() else c
        val sizes = when (b) {
            is Call.Box -> listOf("width" to b.w, "depth" to b.d, "height" to b.h)
            is Call.Cylinder -> listOf("diameter" to b.dia, "height" to b.h)
            is Call.Sphere -> listOf("diameter" to b.dia)
            is Call.Prism -> listOf("across-flats size" to b.af, "height" to b.h)
            else -> return null
        }
        val pool = Regex("(?<![\\p{L}\\d.])[xyz]\\s*[=:]?\\s*-?\\d+(?:\\.\\d+)?|\\bat\\s*-?\\d+(?:\\.\\d+)?\\s*,\\s*-?\\d+(?:\\.\\d+)?(?:\\s*,\\s*-?\\d+(?:\\.\\d+)?)?", RegexOption.IGNORE_CASE)
            .replace(unSep(t), " ").let { r -> Regex("\\d+(?:\\.\\d+)?").findAll(r).map { it.value.toDouble() }.toMutableList() }
        // coordinator 2026-12-18: a cube in a request for two bodies ("a cube 36 mm at x 0 and a cylinder ...") keeps its one size
        val cubeCall = b is Call.Box && b.w == b.d && b.d == b.h
        val cube = Regex("cube|مكعب", RegexOption.IGNORE_CASE).containsMatchIn(t) && (pool.size == 1 || cubeCall); val radius = RADIUS.containsMatchIn(t)
        for ((k, v) in sizes) {
            val i = pool.indexOfFirst { Math.abs(it - v) < 1e-6 || (radius && Math.abs(2 * it - v) < 1e-6) }
            if (i < 0) return "the request gives no $k ${AiCommands.f(v)} for the $what: never invent a size. Answer {\"answer\":\"${if (arabic(request)) "${AR[what]}: كام ${AR[k]} المطلوب؟" else "What $k should the $what be?"}\"}"
            if (!cube) pool.removeAt(i)
        }
        val tb = withoutHoles(t); val ax = axesGiven(tb)
        val pos = when (b) { is Call.Box -> Triple(b.x, b.y, b.z); is Call.Cylinder -> Triple(b.x, b.y, b.z); is Call.Sphere -> Triple(b.x, b.y, b.z); is Call.Prism -> Triple(b.x, b.y, b.z); else -> null }
        // stage 6 group 7: in a request for more than one body a place is right when it is 0 or any value the request gives on that axis
        val many = if (multiBody(t)) axesAll(tb) else null
        if (pos != null) for ((a, v) in listOf('x' to pos.first, 'y' to pos.second, 'z' to pos.third)) {
            if (many != null) {
                val ok = listOf(0.0) + (many[a] ?: emptyList())
                if (ok.none { Math.abs(it - v) <= 1e-6 }) return "the request gives $a ${ok.distinct().joinToString(" or ") { AiCommands.f(it) }}, not ${AiCommands.f(v)}"
                continue
            }
            val g = ax[a] ?: 0.0
            if (Math.abs(g - v) > 1e-6) return "the request gives $a ${AiCommands.f(g)}, not ${AiCommands.f(v)}: use \"$a\":${AiCommands.f(g)}"
        }
        return null
    }

    /** One done turn of the request, as [unloadMessage] sends it again: the model's line and the app's reply ([skill]: the
     *  skill a load_skill turn loaded). */
    class Turn(val said: String, val reply: String, val skill: String? = null)

    /** Stage 6 (owner 2026-12-17): after {"unload_skill":"NAME"} the model's session is opened again with the same system prompt
     *  (the KV cache cannot drop the skill's text from the middle) and gets ONE message: the request's first message, the turns
     *  done so far without the unloaded skill's load turn, then "unloaded: NAME". */
    fun unloadMessage(user: String, done: List<Turn>, reply: String): String = buildString {
        append(user)
        if (done.isNotEmpty()) { append("\nDone so far:\n"); for (d in done) append(d.said).append('\n').append(d.reply).append('\n') } else append('\n')
        append(reply)
    }

    /** [reopen]: closes the model's session and opens it again with the same system prompt; given by the app (AiAgents), it makes
     *  unload_skill take the skill's text out of the context; without it the reply "unloaded: NAME" goes on in the same session. */
    fun run(user: String, llm: (String) -> String, host: Host, maxSteps: Int = MAX_STEPS, request: String? = null, reopen: (() -> Unit)? = null): Outcome {
        val steps = ArrayList<Step>()
        // stage 6: the turns done (invalid and failed ones left out) and the skills loaded now, for unload_skill
        val done = ArrayList<Turn>()
        var msg = user
        var bad = 0
        var lastError = ""
        var begun = false
        // tool layer (ladder 06, 08): bodies used up by a combine, and the bodies this request made and still has
        val usedUp = HashMap<String, String>(); val made = LinkedHashSet<String>()
        // spot check 2026-12-04 (l_bracket-039 made the same box, shell and hole again and again): an exact repeat of an
        // earlier create is refused; it names the body it made
        val created = HashMap<Call, String>()
        val diameters = diameters(user)
        while (true) {
            val said = llm(msg)
            var p0 = validate(said)
            if (p0 is Parsed.Invalid || (p0 is Parsed.Answer && KEYS.keys.any { said.trimStart('`', ' ', '[', '"').startsWith(it) }))
                repair(said)?.let { r -> validate(r).let { if (it is Parsed.Tool) p0 = it } }
            // QDC 2026-12-14: before the size check, so an invented 2000 mm cube is refused, not asked about
            // e10 / e54 (sides 3, 12): the validator's "sides must be 4, 6 or 8" made the model pick 4; it should say cannot
            if (request != null && p0 is Parsed.Invalid && said.contains("createPrism")) unsupportedPrism(request)?.let { p0 = Parsed.Invalid(it) }
            if (request != null && steps.none { it.ok && it.call.changes })
                (p0 as? Parsed.Tool)?.call?.let { c -> notInRequest(c, request)?.let { p0 = Parsed.Invalid(it) } }
            val big = (p0 as? Parsed.Tool)?.call?.let(::bigSize) ?: 0.0
            if (big > ASK_MM && !confirmed(user)) p0 = Parsed.Invalid("${big.toInt()} mm is above $ASK_MM mm: ask the user first with " +
                "{\"answer\":\"That is ${big.toInt()} mm - sure?\"} and build only after the yes")
            (p0 as? Parsed.Tool)?.call?.let { c -> if (c is Call.Delete) {
                val n = c.body.trim()
                val gone = usedUp.entries.firstOrNull { it.key.equals(n, true) }
                if (gone != null) p0 = Parsed.Invalid("\"${gone.key}\" was already used up: it is part of \"${gone.value}\" now; nothing to delete. If the part is finished, answer")
                else if (made.size == 1 && (n.equals("last", true) || made.first().equals(n, true)))
                    p0 = Parsed.Invalid("\"${made.first()}\" is the part you are building; deleting it leaves nothing. If it is finished, answer")
            } }
            // spot check error 7 (flange "Disc Ø60" made as a 60 x 60 box): a square box whose side is a diameter of the text
            (p0 as? Parsed.Tool)?.call?.let { c -> roundAsBox(c, diameters)?.let { p0 = Parsed.Invalid(it) } }
            (p0 as? Parsed.Tool)?.call?.let { c -> if (c is Call.UnloadSkill) {
                val k = done.firstOrNull { it.skill != null && it.skill.equals(c.skill.trim(), true) }
                p0 = if (k == null) Parsed.Invalid("\"${c.skill.trim()}\" is not loaded" + done.mapNotNull { it.skill }.let { l -> if (l.isEmpty()) "; no skill is loaded" else "; loaded: " + l.joinToString(", ") })
                    else Parsed.Tool(Call.UnloadSkill(k.skill!!, reopen != null))
            } }
            (p0 as? Parsed.Tool)?.call?.let { c -> created[c]?.let { was ->
                p0 = Parsed.Invalid("this is the same call that already made \"$was\"; that feature is built. Build the NEXT feature " +
                    "the drawing names, or answer if every feature is made") } }
            when (val p = p0) {
                is Parsed.Answer -> return Outcome.Done(p.text, steps)
                is Parsed.Cannot -> return Outcome.Failed(p.text, steps)
                is Parsed.Invalid -> {
                    bad++; lastError = p.error
                    if (bad >= TRIES) return Outcome.Failed("$TRIES invalid answers in a row; last: $lastError", steps)
                    msg = feedback(p.error)
                }
                is Parsed.Tool -> {
                    if (steps.size >= 2 * maxSteps || (p.call.changes && steps.count { it.call.changes } >= maxSteps)) return Outcome.Failed("stopped after $maxSteps tool calls", steps)
                    if (p.call.changes && !begun) { host.beginChange(); begun = true }
                    msg = try {
                        val r = host.exec(p.call)
                        steps.add(Step(p.call, r, true)); bad = 0
                        Regex("created \"([^\"]+)\"").find(r)?.let { made += it.groupValues[1] }
                        if (p.call is Call.Box || p.call is Call.Block || p.call is Call.Cylinder || p.call is Call.Sphere || p.call is Call.Prism)
                            Regex("created \"?([A-Za-z]+ \\d+)").find(r)?.let { created[p.call] = it.groupValues[1] }
                        val pc = p.call
                        if (pc is Call.Combine) { usedUp[pc.with.trim()] = pc.target.trim(); made.removeAll { it.equals(pc.with.trim(), true) } }
                        if (pc is Call.Delete) made.removeAll { it.equals(pc.body.trim(), true) }
                        if (pc is Call.UnloadSkill) {
                            done.removeAll { it.skill.equals(pc.skill, true) }
                            if (reopen != null) { reopen(); unloadMessage(user, done, r) } else r
                        } else {
                            done += Turn(said.trim(), "Result: $r", if (pc is Call.LoadSkill) AiSkills.loadedName(r) else null)
                            "Result: $r"
                        }
                    } catch (e: Exception) {
                        val err = e.message ?: e.toString()
                        steps.add(Step(p.call, err, false)); bad++; lastError = err
                        if (bad >= TRIES) return Outcome.Failed("$TRIES failed answers in a row; last: $err", steps)
                        feedback(err)
                    }
                }
            }
        }
    }
}
