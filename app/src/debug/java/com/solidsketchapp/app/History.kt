package com.solidsketchapp.app

/**
 * Undo / Redo of the native Editor (milestone 6, step 6.1), as in the web build (reference/solidsketch_v27.html: record,
 * step, settleHistory, undo, redo): before a command changes the model, [record] keeps a snapshot of it (the bodies,
 * the sketch, its plane, the kept sketches, the line chain's start); the camera, the selection and the tool are not
 * part of it. A command that changed nothing is dropped again at the next [record], [undo] or [redo]
 * ([settle], web settleHistory), and the redo steps it had put aside come back.
 *
 * Memory (owner decision E1): up to [maxSteps] steps, and the meshes only the history holds stay under about
 * [maxBytes]; the oldest steps go first. A snapshot holds its meshes (SsNative.retain) and a copy of the sketch
 * (SsSketch.clone) until it is dropped. No undo after the app closes (E2).
 */
class History(private val model: Model, private val maxSteps: Int = 200, private val maxBytes: Long = 300L shl 20) {
    /** What the Editor gives and takes back. */
    interface Model {
        val bodies: List<Extruder.Body>
        val sketch: Long
        val plane: SketchPlane?
        val kept: List<KeptSketch>
        val lineStart: DoubleArray?
        /** Step 7.2: what an opened .ss file had that this app does not use (written back on Save); compared by identity. */
        val doc: Any?
        /** Owner 2026-12-01 bug 2: the Sky sketch as text (SkySketch.snapshot), or null. */
        val sky: String? get() = null
        fun restore(s: Snap)
    }

    class Snap internal constructor(val label: String, val bodies: List<Extruder.Body>, val sketch: Long,
                                    val plane: SketchPlane?, val kept: List<KeptSketch>, val lineStart: DoubleArray?,
                                    val doc: Any?, val sky: String? = null)

    private val past = ArrayDeque<Snap>()
    private var future = ArrayDeque<Snap>()
    private var aside: ArrayDeque<Snap>? = null  // the redo steps a new step put aside (web: pendingFuture)
    /** Set once the memory or step limit dropped old steps (the Editor tells the user once). */
    var trimmed = false
        private set

    val canUndo get() = past.isNotEmpty() && !(past.size == 1 && unchanged(past.last()))
    val canRedo get() = future.isNotEmpty() || aside != null && past.isNotEmpty() && unchanged(past.last())
    val size get() = past.size

    /** A snapshot of the model as it is now, holding its meshes and a copy of the sketch. */
    private fun capture(label: String): Snap {
        val bodies = model.bodies.toList()
        for (b in bodies) SsNative.retain(b.mesh)
        return Snap(label, bodies, SsSketch.clone(model.sketch), model.plane, model.kept,
            model.lineStart?.copyOf(), model.doc, model.sky)
    }

    private fun drop(s: Snap) {
        for (b in s.bodies) SsNative.free(b.mesh)
        SsSketch.free(s.sketch)
    }

    private fun unchanged(s: Snap): Boolean {
        val bodies = model.bodies
        val ls = model.lineStart
        return s.bodies.size == bodies.size && s.bodies.indices.all { s.bodies[it] === bodies[it] } &&
            SsSketch.same(s.sketch, model.sketch) && s.plane === model.plane && s.kept == model.kept && s.doc === model.doc && s.sky == model.sky &&
            (s.lineStart == null && ls == null || s.lineStart != null && ls != null && s.lineStart.contentEquals(ls))
    }

    /** web settleHistory: the last step changed nothing, so it goes and the redo steps it put aside come back. */
    private fun settle() {
        val a = aside
        aside = null
        if (past.isNotEmpty() && unchanged(past.last())) {
            drop(past.removeLast())
            if (a != null) { for (s in future) drop(s); future = a }
        } else a?.forEach { drop(it) }
    }

    /** Before a command changes the model (web: record / step). [label] names the step ("Line", "Extrude"). */
    fun record(label: String) {
        settle()
        past.addLast(capture(label))
        if (future.isNotEmpty()) { aside = future; future = ArrayDeque() }
        trim()
    }

    /** AI agents: a step whose "before" is [before] (not the model now): an agent that finished while others still work
     *  records the model without its own changes and without the changes of the agents still working. */
    fun recordBodies(label: String, before: List<Extruder.Body>) {
        settle()
        for (b in before) SsNative.retain(b.mesh)
        past.addLast(Snap(label, before.toList(), SsSketch.clone(model.sketch), model.plane, model.kept,
            model.lineStart?.copyOf(), model.doc, model.sky))
        if (future.isNotEmpty()) { aside = future; future = ArrayDeque() }
        trim()
    }

    /** Back one step; returns its name, or null if there was none. */
    fun undo(): String? {
        settle()
        val back = past.removeLastOrNull() ?: return null
        future.addLast(capture(back.label))
        model.restore(back)
        drop(back)
        return back.label
    }

    /** Forward one step; returns its name, or null if there was none. */
    fun redo(): String? {
        settle()
        val fwd = future.removeLastOrNull() ?: return null
        past.addLast(capture(fwd.label))
        model.restore(fwd)
        drop(fwd)
        return fwd.label
    }

    /** web historySteps: every step's name, the done ones first; [doneCount] of them are done (web H.past.length). */
    fun steps(): List<String> = past.map { it.label } + future.reversed().map { it.label }
    val doneCount get() = past.size

    fun clear() {
        for (s in past) drop(s)
        for (s in future) drop(s)
        aside?.forEach { drop(it) }
        past.clear()
        future.clear()
        aside = null
    }

    /** Owner decision E1: at most [maxSteps] steps, and the meshes only the history holds under [maxBytes]. */
    private fun trim() {
        while (past.size > maxSteps) { drop(past.removeFirst()); trimmed = true }
        while (past.size > 1 && heldBytes() > maxBytes) { drop(past.removeFirst()); trimmed = true }
    }

    /** About how much memory the meshes cost that only the history holds: per triangle the exact mesh in sscore and
     *  the drawn copy in Kotlin (about 700 bytes). */
    private fun heldBytes(): Long {
        val live = model.bodies.map { it.mesh }.toHashSet()
        val seen = HashSet<Long>()
        var bytes = 0L
        for (list in sequenceOf(past, future, aside ?: ArrayDeque())) for (s in list) for (b in s.bodies)
            if (b.mesh !in live && seen.add(b.mesh)) bytes += (b.tris.size / 18).toLong() * BYTES_PER_TRIANGLE
        return bytes
    }

    private companion object {
        const val BYTES_PER_TRIANGLE = 700L
    }
}
