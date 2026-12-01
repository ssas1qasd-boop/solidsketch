package com.solidsketchapp.app.sky

/**
 * Sky mode (M10 K1): the letter commands (HTML run(k), block 4) with the prototype's two-letter rules:
 * P alone = STL after 2 s (the wait restarts while another letter is being written), P then L (or PL) = Polyline;
 * M then R = Mirror, M then V = Move; W then L = Sweep path; Z alone = Reset after a short wait, Z then A = Axis
 * (owner decision, not in the prototype). Each command calls [Actions]; what is not built yet says which K brings it.
 */
class SkyCommands(private val act: Actions) {
    interface Actions {
        fun later(ms: Long, r: () -> Unit): Any
        fun cancel(handle: Any?)
        /** A letter is being written right now (a finger is down for it, or strokes wait to be read). */
        fun writing(): Boolean
        /** A delayed command finished on its own (P → STL, Z → Reset): flash its message. */
        fun flash(k: String, msg: String)
        fun undo(): String
        fun fit(): String
        fun topView(): String
        fun help(): String
        /** Built in a later milestone: the message to show. */
        fun notYet(k: String): String
        /** Z then A: the selected body's axis moves to the next direction (K2). */
        fun nextAxis(): String
        fun reset(): String
        fun stl(): String
        /** K7 (agent D): M then V arms the Move tool. */
        fun move(): String = notYet("MV")
        /** K3: V = Wave: the next stroke is a zigzag. */
        fun wave(): String = notYet("V")
        // K5 (agent A)
        fun copy(): String = notYet("C")
        fun mirror(): String = notYet("MR")
        fun polar(): String = notYet("A")
        fun measure(): String = notYet("D")
        // ---- K6 (agent C): the sketch commands (R, O, 4, 6, PL, L, Ex, WL, Y, C and M-L in a sketch, S, G, N, B); null = not here ----
        fun k6(k: String): String? = null
        // ---- K4 (agent B) ----
        /** Q: the next finger drags down a hole through the body. */
        fun hole(): String = notYet("Q")
        /** I: the next fingers draw raised lines on the top face. */
        fun emboss(): String = notYet("I")
        // ---- end K4 ----
    }

    private var pend: String? = null
    private var pendT: Any? = null

    private fun waitFor(letter: String, ms: Long, done: () -> Unit) {
        act.cancel(pendT); pend = letter
        fun tick() { if (pend != letter) return; if (act.writing()) { pendT = act.later(400) { tick() }; return }; pend = null; done() }
        pendT = act.later(ms) { tick() }
    }

    fun run(k: String): String {
        if (k == "U") { pend = null; return act.undo() }
        if (k == "PL" || pend == "P" && k == "L") { pend = null; act.cancel(pendT); return act.k6("PL") ?: act.notYet("PL") }
        if (k == "P") { waitFor("P", 2000) { act.flash("P", act.stl()) }; return "STL in 2 s · write L now for Polyline" }
        if (k == "Z") { waitFor("Z", 1500) { act.flash("Z", act.reset()) }; return "Reset in 1.5 s · write A now to change the axis" }
        if (pend == "Z" && k == "A") { pend = null; act.cancel(pendT); return act.nextAxis() }
        if (k == "M") { act.cancel(pendT); pend = "mirror"; return "M · write R to mirror (plane) or V to move" }
        if (pend == "mirror" && (k == "R" || k == "L")) { pend = null; act.k6("M$k")?.let { return it }; return if (k == "L") "A solid mirrors about a plane: write M, then R" else act.mirror() }
        if (pend == "mirror" && k == "V") { pend = null; act.k6("MV")?.let { return it }; return act.move() }  // v3: a sketch first; else K7 (agent D)
        if (k == "W") { act.cancel(pendT); pend = "sweep"; return "Sweep · now write L and draw the path" }
        if (pend == "sweep" && k == "L") { pend = null; return act.k6("WL") ?: act.notYet("WL") }
        act.cancel(pendT); pend = null
        act.k6(k)?.let { return it }  // K6
        return when (k) {
            "X" -> "Delete: hold the body with one finger, write X with another"  // K7 (agent D)
            "F" -> act.fit()
            "T" -> act.topView()
            "H" -> act.help()
            "V" -> act.wave()  // K3
            "C" -> act.copy()  // K5
            "A" -> act.polar()
            "D" -> act.measure()
            "Q" -> act.hole()    // K4
            "I" -> act.emboss()  // K4
            else -> act.notYet(k)
        }
    }

    companion object {
        /** Which milestone brings each command (plan: feature map). */
        val MILESTONE = mapOf("Q" to "K4", "I" to "K4", 
            "MV" to "K7", "X" to "K7", "R" to "K6", "O" to "K6", "4" to "K6", "6" to "K6", "PL" to "K6", "L" to "K6",
            "Ex" to "K6", "WL" to "K6", "Y" to "K6", "S" to "K6", "G" to "K6", "P" to "K6", "B" to "K6", "N" to "K6",
            "ZA" to "K2")
    }
}
