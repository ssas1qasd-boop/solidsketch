package com.solidsketchapp.app

import kotlin.math.abs

/** M9 item 19: History · Edit a step + Rebuild (web S.feats, featEditable, featSummary) without Android, for the JVM tests.
 *  A body is compared by a key (id, mesh handle, colour): the same key = the same body in the same state. */
object FeatRules {
    data class Key(val id: Int, val mesh: Long, val color: Int)

    /** web sameBodies: the same bodies (in any order), each in the same state. */
    fun same(a: List<Key>, b: List<Key>) = a.size == b.size && a.all { it in b }

    /** web featEditable: step [i] can be edited when every later step started from what the step before it left, and the
     *  last step left what the model is now (nothing that cannot be replayed came in between). */
    fun editable(i: Int, pre: List<List<Key>>, post: List<List<Key>>, now: List<Key>): Boolean {
        if (i !in pre.indices) return false
        for (j in i + 1 until pre.size) if (!same(pre[j], post[j - 1])) return false
        return same(post.last(), now)
    }

    /** web featSummary. */
    fun shellSummary(t: Double) = "wall ${fmt(t)}"
    fun filletSummary(edges: Int, r: Double) = "$edges edge${if (edges == 1) "" else "s"} · ${fmt(r)}"
    fun xfSummary(kind: Int, count: Int, gap: Double, angle: Double, at: Double) = when (kind) {
        XfRules.PATTERN -> "$count × ${fmt(gap)}"
        XfRules.ROTATE -> "${Math.round(angle)}°"
        else -> "at ${Math.round(at * 100)}%"
    }
    /** +x.toFixed(2): up to two decimals, no trailing zeros. */
    fun fmt(v: Double): String {
        val r = Math.round(v * 100) / 100.0
        return if (abs(r - Math.round(r)) < 1e-9) Math.round(r).toString() else r.toBigDecimal().stripTrailingZeros().toPlainString()
    }
    const val LOCKED = "A later step cannot be replayed yet (sketch, extrude, boolean…) — edit the steps after it first"
}
