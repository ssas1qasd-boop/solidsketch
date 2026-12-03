package com.solidsketchapp.app.ai

import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs

/** Owner 2026-12-03 (F): after the agent sizes, the Agents benchmark runs three real requests through the chat's own path
 *  (planner, agents, tools, bodies) and the app checks the bodies: right or wrong, with the reason. Plain Kotlin (JVM tests). */
object AiBenchExtras {
    /** The owner's crankshaft request, word for word. */
    const val CRANK = "3 agents: journals: three cylinders d 50 h 40 at x -100, 0 and 100, y 0, z 40, then rotate each about y by 90; " +
        "webs: four boxes w 20 d 60 h 100 at x -70, -30, 30 and 70, y 0, z 30; pins: two cylinders d 40 h 20 at x -50 and 50, y 0, z 90, " +
        "then rotate each about y by 90"
    /** Asked after the crankshaft, on its bodies: nothing may change, and the answer must give the right count. */
    const val QUESTION = "How many bodies are there now, and which one is the biggest?"
    /** Sent with the built-in drawing ([PLATE]): a plate 100 x 60, 10 thick, two holes 15 across, 25 from each end. */
    const val PICTURE = "make this part"
    val PLATE = doubleArrayOf(100.0, 60.0, 10.0, 15.0, 25.0)  // length, width, thickness, hole diameter, hole from the end

    class Body(val name: String, val bounds: DoubleArray, val volume: Double) {
        val dx get() = bounds[3] - bounds[0]; val dy get() = bounds[4] - bounds[1]; val dz get() = bounds[5] - bounds[2]
        val cx get() = (bounds[0] + bounds[3]) / 2
    }
    class Check(val right: Boolean, val why: String)

    private fun near(a: Double, b: Double, tol: Double = 0.03) = abs(a - b) <= maxOf(1.0, abs(b) * tol)

    /** 3 journals (x 40, y 50, z 50 after the turn) at x -100, 0, 100; 4 webs 20 x 60 x 100 at x -70, -30, 30, 70; 2 pins
     *  (x 20, y 40, z 40) at x -50, 50. A cylinder's mesh is a polygon, so 3 % tolerance. */
    fun crank(bodies: List<Body>): Check {
        fun want(what: String, dx: Double, dy: Double, dz: Double, xs: List<Double>): String? {
            val found = xs.filter { x -> bodies.any { near(it.dx, dx) && near(it.dy, dy) && near(it.dz, dz) && near(it.cx, x) } }
            return if (found.size == xs.size) null else "$what ${found.size}/${xs.size}"
        }
        val miss = listOfNotNull(
            want("journals", 40.0, 50.0, 50.0, listOf(-100.0, 0.0, 100.0)),
            want("webs", 20.0, 60.0, 100.0, listOf(-70.0, -30.0, 30.0, 70.0)),
            want("pins", 20.0, 40.0, 40.0, listOf(-50.0, 50.0)))
        return if (miss.isEmpty() && bodies.size == 9) Check(true, "9 bodies, sizes and places right")
        else Check(false, (if (bodies.size != 9) "${bodies.size} bodies (9 wanted)" else "") +
            (if (miss.isEmpty()) "" else (if (bodies.size != 9) "; " else "") + "missing or wrong: " + miss.joinToString(", ")))
    }

    /** One plate 100 x 60 (either way round), 10 thick, with the two holes cut (volume below the solid plate's by at least
     *  80 % of the holes'). */
    fun plate(bodies: List<Body>): Check {
        val (l, w, t, d, _) = PLATE.toList()
        val p = bodies.firstOrNull { b ->
            val s = listOf(b.dx, b.dy, b.dz).sorted()
            near(s[2], l) && near(s[1], w) && near(s[0], t, 0.1)
        } ?: return Check(false, if (bodies.isEmpty()) "no body made" else
            "no 100 x 60 x 10 plate (made: ${bodies.joinToString { "%.0f x %.0f x %.0f".format(Locale.US, it.dx, it.dy, it.dz) }})")
        val holes = 2 * PI * d * d / 4 * t
        val solid = l * w * t
        return if (p.volume > 0 && p.volume < solid - 0.8 * holes) Check(true, "plate 100 x 60 x 10 with the holes")
        else Check(false, "plate 100 x 60 x 10 but no holes (volume %.0f of %.0f mm³)".format(Locale.US, p.volume, solid))
    }

    /** Nothing changed, and the answer has the right number of bodies (in digits or words, English or Arabic). */
    fun question(before: List<Body>, after: List<Body>, answer: String): Check {
        val same = before.size == after.size && before.zip(after).all { (a, b) -> a.name == b.name && a.bounds.contentEquals(b.bounds) }
        if (!same) return Check(false, "the bodies changed (${before.size} -> ${after.size}): a question must not change the model")
        val n = before.size
        val words = mapOf(9 to listOf("nine", "تسع", "تسعة"), 1 to listOf("one", "واحد"), 2 to listOf("two", "اتنين", "اثنين"))
        val a = AiCommands.norm(answer)
        val says = Regex("(?<![\\d.])$n(?![\\d.])").containsMatchIn(a) || (words[n] ?: emptyList()).any { a.contains(it) }
        return if (says) Check(true, "answered from the bodies, $n, nothing changed") else Check(false, "nothing changed, but the answer does not say $n: ${AiFormats.short(answer)}")
    }

    class Row(val name: String, val check: Check, val firstMs: Long, val perAgentTps: Double, val totalTps: Double, val wallMs: Long,
              val agents: Int, val pssMb: Double, val device: String)

    fun table(rows: List<Row>): String = buildString {
        fun f(v: Double, d: Int = 1) = "%.${d}f".format(Locale.US, v)
        val head = listOf("request", "right", "agents", "1st word s", "tok/s/agent", "tok/s total", "time s", "PSS MB", "device")
        val body = rows.map { r -> listOf(r.name, if (r.check.right) "✓" else "✗", "${r.agents}", f(r.firstMs / 1000.0), f(r.perAgentTps),
            f(r.totalTps), f(r.wallMs / 1000.0), f(r.pssMb, 0), r.device) }
        val w = head.indices.map { c -> (body.map { it[c].length } + head[c].length).max() }
        fun line(cells: List<String>) = cells.mapIndexed { c, s -> s.padStart(w[c]) }.joinToString(" ")
        append(line(head)).append('\n').append(w.joinToString(" ") { "-".repeat(it) }).append('\n')
        for (b in body) append(line(b)).append('\n')
        for (r in rows) append("${r.name}: ${r.check.why}\n")
    }
}
