package com.solidsketchapp.app.sky

import com.solidsketchapp.app.Extruder
import com.solidsketchapp.app.SsMove

/**
 * M10 K7 (agent D, K2-REPORT known limit "Move / Rotate of a Sky body: the op axis is not rotated yet"; MAPPING section 2:
 * "Rigid edits move the base and transform each op's stored axis the same way"). A rigid move [m] (column-major 4 x 4,
 * SsMove) turns each op's axis frame (t, u, v; the origin and length are made again from the base) and the Extrude
 * direction with the body.
 */
object SkyRigid {
    private fun dir(m: DoubleArray, d: DoubleArray, at: Int) = DoubleArray(3) { m[it] * d[at] + m[4 + it] * d[at + 1] + m[8 + it] * d[at + 2] }

    fun op(o: SkyOp, m: DoubleArray): SkyOp {
        if (SkyOp.flag(o.type)) return o
        val a = o.axis.copyOf()
        val p = SsMove.apply(m, o.axis)
        p.copyInto(a, 0)
        for (at in intArrayOf(3, 6, 9)) dir(m, o.axis, at).copyInto(a, at)
        return o.withAxis(a)
    }

    fun ops(list: List<SkyOp>, m: DoubleArray) = list.map { op(it, m) }

    /** The body [b] moved rigidly by [m] onto its new base [mesh] (the caller made it with SsMove.transform). */
    fun moved(b: Extruder.Body, mesh: Long, m: DoubleArray): Extruder.Body =
        Extruder.Body(b.id, b.name, b.color, mesh, ops(b.sky, m), b.extrudeDir?.let { dir(m, it, 0) })
}
