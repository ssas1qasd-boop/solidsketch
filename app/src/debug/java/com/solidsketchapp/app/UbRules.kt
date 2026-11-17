package com.solidsketchapp.app

/**
 * The web multi-body Union / Subtract / Intersect session (v27 startUB / xtUBTap / xtUBDone / the UB panel), without the
 * geometry: which bodies are in, Keep Originals, Select all, the texts and what Done does with the bodies.
 * [ids] are the kept (blue) bodies, [tools] the bodies cut away by Subtract (red). Ids are body ids.
 */
class UbRules(val op: Int, first: Int?) {
    var ids: List<Int> = listOfNotNull(first)
    var tools: List<Int> = emptyList()
    var keep = false

    val name get() = NAMES[op]

    /** web xtUBTap. */
    fun tap(id: Int) {
        if (op == SUBTRACT) {
            if (id in ids) { if (ids.size > 1) ids = ids - id }
            else tools = if (id in tools) tools - id else tools + id
            if (ids.isEmpty()) ids = listOf(id)
        } else ids = if (id in ids) ids - id else ids + id
    }

    /** web Select all: every visible body. */
    fun selectAll(visible: List<Int>) {
        if (op == SUBTRACT) tools = visible.filter { it !in ids } else ids = visible
    }

    /** Drops bodies that went away (an Undo). */
    fun keepOnly(alive: Collection<Int>) { ids = ids.filter { it in alive }; tools = tools.filter { it in alive } }

    /** 0 kept (blue), 1 cut away (red), -1 not in the operation. */
    fun role(id: Int) = when (id) { in tools -> 1; in ids -> 0; else -> -1 }

    /** web: null when Done can run, else the toast. */
    fun refusal(): String? = if (op == SUBTRACT) { if (ids.isNotEmpty() && tools.isNotEmpty()) null else "Tap at least one body to subtract" }
        else if (ids.size >= 2) null else "Tap at least two bodies"

    val count get() = ids.size + tools.size

    /** web label / toast: "Subtract 2 bodies (keep originals)". */
    fun label() = "$name $count bodies${if (keep) " (keep originals)" else ""}"

    /** web hint line above the panel. */
    fun hint() = if (op == SUBTRACT) "Subtract · ${if (tools.isNotEmpty()) "tap more bodies to subtract, or Done" else "tap the bodies to subtract (they turn red)"}"
        else "$name · select intersecting bodies to ${if (op == UNION) "unite" else "intersect"} (${ids.size})"

    /** web note in the panel. */
    fun note() = if (op == SUBTRACT) "Blue: kept body · Red: ${tools.size} bod${if (tools.size == 1) "y" else "ies"} to cut away"
        else "${ids.size} bod${if (ids.size == 1) "y" else "ies"} selected — tap a body to add or remove it"

    /** web xtBusy text for more than 3 bodies. */
    fun busy() = "${if (op == UNION) "Uniting" else if (op == SUBTRACT) "Subtracting" else "Intersecting"} $count bodies…"

    /**
     * What Done does with the body list (web xtUBDone): the ids removed, the id whose mesh becomes the result (or null
     * when the result is a new body named [name]).
     */
    data class Outcome(val removed: Set<Int>, val replaced: Int?)

    fun outcome(): Outcome = when {
        keep && op == SUBTRACT -> Outcome(emptySet(), ids.first())       // the tools stay; the target becomes the result
        keep -> Outcome(emptySet(), null)                                 // originals stay; the result is a new body
        else -> Outcome((ids.drop(1) + tools).toSet(), ids.first())
    }

    companion object {
        const val UNION = 0
        const val SUBTRACT = 1
        const val INTERSECT = 2
        val NAMES = listOf("Union", "Subtract", "Intersect")
        const val KEPT_BLUE = 0x38bdf0
        const val CUT_RED = 0xf0566a
        fun startToast(op: Int) = when (op) {
            UNION -> "Union · tap the intersecting bodies to unite, then Done"
            SUBTRACT -> "Subtract · tap the bodies to subtract from this one, then Done"
            else -> "Intersect · tap the bodies to intersect, then Done"
        }
    }
}

/** The geometry of Done (web xtUBDone + Manifold_batch): handles in, a new handle out (0 on failure). Worker thread. */
object UbGeom {
    /** Balanced pairwise union (web Manifold_batch), each step on Manifold with the CGAL fallback. */
    private fun unite(list: List<Long>): Long {
        var a = list.map { SsNative.retain(it) }
        while (a.size > 1) {
            val nx = ArrayList<Long>()
            var i = 0
            while (i < a.size) {
                if (i + 1 < a.size) {
                    val r = SsNative.booleanOp(a[i], a[i + 1], UbRules.UNION)
                    SsNative.free(a[i]); SsNative.free(a[i + 1])
                    if (r == 0L) { nx.forEach { SsNative.free(it) }; a.drop(i + 2).forEach { SsNative.free(it) }; return 0L }
                    nx.add(r)
                } else nx.add(a[i])
                i += 2
            }
            a = nx
        }
        return a.firstOrNull() ?: 0L
    }

    fun run(op: Int, bodies: List<Long>, tools: List<Long>): Long = when (op) {
        UbRules.UNION -> unite(bodies)
        UbRules.INTERSECT -> {
            var r = SsNative.retain(bodies[0])
            for (b in bodies.drop(1)) { if (r == 0L) break; val n = SsNative.booleanOp(r, b, UbRules.INTERSECT); SsNative.free(r); r = n }
            r
        }
        else -> {
            if (bodies.size != 1) 0L else {
                val tool = unite(tools)
                if (tool == 0L) 0L else { val r = SsNative.booleanOp(bodies[0], tool, UbRules.SUBTRACT); SsNative.free(tool); r }
            }
        }
    }
}
