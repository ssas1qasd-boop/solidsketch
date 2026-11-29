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
        return SkyCache.with(b.mesh, b.sky) { e -> f(e.shown, ray)?.also { h -> h[0] = e.parent[h[0].toInt()].toDouble() } }
    }
}
