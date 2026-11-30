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
        if (k == "PL" || pend == "P" && k == "L") { pend = null; act.cancel(pendT); return act.notYet("PL") }
        if (k == "P") { waitFor("P", 2000) { act.flash("P", act.stl()) }; return "STL in 2 s · write L now for Polyline" }
        if (k == "Z") { waitFor("Z", 1500) { act.flash("Z", act.reset()) }; return "Reset in 1.5 s · write A now to change the axis" }
        if (pend == "Z" && k == "A") { pend = null; act.cancel(pendT); return act.nextAxis() }
        if (k == "M") { act.cancel(pendT); pend = "mirror"; return "M · write R to mirror (plane) or V to move" }
        if (pend == "mirror" && (k == "R" || k == "L")) { pend = null; return if (k == "L") "A solid mirrors about a plane: write M, then R" else act.notYet("MR") }
        if (pend == "mirror" && k == "V") { pend = null; return act.notYet("MV") }
        if (k == "W") { act.cancel(pendT); pend = "sweep"; return "Sweep · now write L and draw the path" }
        if (pend == "sweep" && k == "L") { pend = null; return act.notYet("WL") }
        act.cancel(pendT); pend = null
        return when (k) {
            "F" -> act.fit()
            "T" -> act.topView()
            "H" -> act.help()
            "Q" -> act.hole()    // K4
            "I" -> act.emboss()  // K4
            else -> act.notYet(k)
        }
    }

    companion object {
        /** Which milestone brings each command (plan: feature map). */
        val MILESTONE = mapOf("A" to "K5", "C" to "K5", "D" to "K5", "MR" to "K5", "Q" to "K4", "I" to "K4", "V" to "K3",
            "MV" to "K7", "X" to "K7", "R" to "K6", "O" to "K6", "4" to "K6", "6" to "K6", "PL" to "K6", "L" to "K6",
            "Ex" to "K6", "WL" to "K6", "Y" to "K6", "S" to "K6", "G" to "K6", "P" to "K6", "B" to "K6", "N" to "K6",
            "Z" to "K5", "ZA" to "K2")
    }
}
