package com.solidsketchapp.app.sky

import com.solidsketchapp.app.Extruder

/**
 * M10 K2 (MAPPING section 4): a pick on a Sky body runs on the shown mesh (what the finger touched) and comes back with
 * the base triangle it lies on (the parent map), so every command reads faces, edges and planes of the base.
 * [f] is the Editor's own ray test (mesh, ray) -> [triangle, distance, ...]. K4: faces that exist only in a slicer
 * op's result answer null here (the caller flashes "Edit this with Sky (or remove the op)").
 */
object SkyPick {
    fun hit(b: Extruder.Body, ray: DoubleArray, f: (Long, DoubleArray) -> DoubleArray?): DoubleArray? {
        if (b.skyParent == null) return f(b.mesh, ray)
        return SkyCache.with(b.mesh, b.sky) { e ->
            f(e.shown, ray)?.let { h ->
                val p = e.parent[h[0].toInt()]
                if (p < 0) { refuse(); null } else h.also { it[0] = p.toDouble() }  // K4: a face only in a slicer result
            }
        }
    }

    // ---- K4 (agent B): a tap on a face that exists only in a slicer result (MAPPING section 4, decision 1) ----
    const val REFUSED = "Edit this with Sky (or remove the op)"
    /** Shows [REFUSED] (set by the Sky controller; the Editor's toast). */
    @Volatile var onRefused: ((String) -> Unit)? = null
    /** How many picks were refused (the emulator check reads it). */
    @Volatile var refusedCount = 0
    private var lastFlash = 0L
    private fun refuse() {
        refusedCount++
        val now = System.currentTimeMillis()
        if (now - lastFlash > 1500) { lastFlash = now; onRefused?.invoke(REFUSED) }
    }
}
