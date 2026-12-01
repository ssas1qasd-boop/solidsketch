package com.solidsketchapp.app.sky

import com.solidsketchapp.app.SsNative
import org.json.JSONArray
import org.json.JSONObject

/**
 * Sky mode (M10 K2, MAPPING.md section 2, frozen interface 4): one Sky op on a body. A body = base mesh + skyOps; the ops
 * are evaluated last, on top of the base (no bake). [axis] is a frame (only its direction t, [3..5], is data: the rest is
 * made again from the base at each evaluation); [region] and [p] by [type]:
 *   TWIST: region[0] = t0 (start on the axis, 0..0.95), region[1] = 1; p[0] = th (total angle, rad).
 *   K7 (agent D) flag ops, no geometry (skycore skips them): LOCK (nothing used); GROUP: p[0] = the group's id.
 * K3 (sscore_sky.h has the formulas):
 *   TAPER: region[0] = t (start, 0..0.95); p[0] = k (the top's scale, 0.15..3).
 *   NECK: region[0] = tc (middle); p[0] = k (0.15..3: under 1 a waist, over 1 a belly).
 *   WAVE: p[0] = n (waves), p[1] = a (depth 0.03..0.45).
 *   PUSH (Bulge / Bend): region[0] = t (0.08..0.92), region[1] = pins (0 none, 1 bottom, 2 top, 3 both); p[0], p[1] =
 *     the push in mm on the frame's u, v.
 *   BEND (from a point): region[0] = t (the held point, 0..0.9); p[0] = th (rad); p[1], p[2] = the direction on u, v.
 *   STRETCH: p[0] = k (0.35..3).
 *   SPIN: axis t (axis[3..5]) = the turn's axis (the view direction); region[0..2] = the body axis (its middle is the
 *     centre); p[0] = angle (rad). Spins are applied last.
 * K4 (agent B) slicer ops (sscore_sky.h; no inverse; parent -1 = a face only in their result, not pickable):
 *   ROUND: region[1] = 1; p[0] = rr (0..1, HTML round). SHELL: p[0] = wall mm. HOLE: p[0] = radius mm.
 *   EMBOSS: region[0] = points (2..4), region[2] = width mm, region[3] = height mm; p = (a, b) mm per point on the top end.
 */
class SkyOp(val type: Int, val axis: DoubleArray, val region: DoubleArray = DoubleArray(4), val p: DoubleArray = DoubleArray(8)) {
    val name get() = NAMES[type] ?: "op $type"

    fun withP(i: Int, v: Double) = SkyOp(type, axis, region, p.copyOf().also { it[i] = v })
    fun withRegion(i: Int, v: Double) = SkyOp(type, axis, region.copyOf().also { it[i] = v }, p)
    fun withAxis(a: DoubleArray) = SkyOp(type, a, region, p)

    fun json(): JSONObject = JSONObject().put("type", NAMES[type] ?: type.toString())
        .put("axis", JSONArray().apply { for (x in axis) put(x) })
        .put("region", JSONArray().apply { for (x in region) put(x) })
        .put("p", JSONArray().apply { for (x in p) put(x) })

    /** Same type and numbers (the cache key and "nothing changed"). */
    fun same(o: SkyOp) = type == o.type && axis.contentEquals(o.axis) && region.contentEquals(o.region) && p.contentEquals(o.p)

    companion object {
        const val TWIST = 1
        // K3 (agent A)
        const val TAPER = 2
        const val NECK = 3
        const val WAVE = 4
        const val PUSH = 5
        const val BEND = 6
        const val STRETCH = 7
        const val SPIN = 8
        const val LOCK = 90   // K7 (agent D)
        const val GROUP = 91  // K7 (agent D)
        const val MIRROR = 92 // owner 2026-12-01: a live twin (axis 0..2 a point of the plane, 3..5 its normal)
        // ---- K4 (agent B): the slicer ops ----
        const val ROUND = 40
        const val SHELL = 41
        const val HOLE = 42
        const val EMBOSS = 43
        private val K4_NAMES = mapOf(ROUND to "round", SHELL to "shell", HOLE to "hole", EMBOSS to "emboss")  // before NAMES (init order)
        // ---- end K4 ----
        val NAMES = mapOf(TWIST to "twist", TAPER to "taper", NECK to "neck", WAVE to "wave", PUSH to "push", BEND to "bend",
            STRETCH to "stretch", SPIN to "spin", LOCK to "lock", GROUP to "group", MIRROR to "mirror") + K4_NAMES
        /** K7: a flag op (lock, group) carries no geometry. */
        fun flag(type: Int) = type == LOCK || type == GROUP || type == MIRROR
        const val SIZE = 26  // type, axis 13, region 4, p 8

        fun pack(ops: List<SkyOp>): DoubleArray {
            val out = DoubleArray(ops.size * SIZE)
            ops.forEachIndexed { i, o ->
                val b = i * SIZE
                out[b] = o.type.toDouble()
                o.axis.copyInto(out, b + 1, 0, minOf(13, o.axis.size)); o.region.copyInto(out, b + 14, 0, minOf(4, o.region.size)); o.p.copyInto(out, b + 18, 0, minOf(8, o.p.size))
            }
            return out
        }

        /** An op from its .ss JSON; null for a type this app does not know (kept as JSON text by the caller). */
        fun of(o: JSONObject): SkyOp? {
            val type = NAMES.entries.firstOrNull { it.value == o.optString("type") }?.key ?: return null
            fun arr(k: String, n: Int): DoubleArray { val a = o.optJSONArray(k); return DoubleArray(n) { a?.optDouble(it, 0.0) ?: 0.0 } }
            return SkyOp(type, arr("axis", 13), arr("region", 4), arr("p", 8))
        }

        fun key(ops: List<SkyOp>) = pack(ops).joinToString(",")
    }
}

/**
 * The shown meshes of Sky bodies (MAPPING section 3: one shown mesh per Sky step, shared, never copied into snapshots).
 * Key = the base handle + the ops; an entry holds the base (so its handle cannot be reused while cached), the shown
 * mesh and its parent map. Least recently used entries go past [MAX]; a body whose entry went is evaluated again.
 */
object SkyCache {
    class Entry(val base: Long, val shown: Long, val parent: IntArray)
    private const val MAX = 48
    private val map = object : LinkedHashMap<String, Entry>(16, 0.75f, true) {
        override fun removeEldestEntry(e: MutableMap.MutableEntry<String, Entry>): Boolean {
            if (size <= MAX) return false
            SsNative.free(e.value.shown); SsNative.free(e.value.base); return true
        }
    }
    const val TOL = 0.01  // mm: a straight edge between two slices stays this close to the deformed surface

    /** The checked shown mesh of [base] + [ops]; null if it is not a closed solid (SsNative.lastError says why). */
    @Synchronized fun get(base: Long, ops: List<SkyOp>): Entry? {
        val k = "$base|${SkyOp.key(ops)}"
        map[k]?.let { return it }
        val m = SsSky.eval(base, SkyOp.pack(ops), false, TOL)
        if (m == 0L) return null
        val e = Entry(SsNative.retain(base), m, SsSky.lastParent())
        map[k] = e
        return e
    }

    /** [f] on the entry while no other call can drop it (picking on the shown mesh). */
    @Synchronized fun <T> with(base: Long, ops: List<SkyOp>, f: (Entry) -> T): T? = get(base, ops)?.let(f)

    /** A live (unchecked) shown mesh for a preview frame; the caller frees it. */
    fun live(base: Long, ops: List<SkyOp>): Long = SsSky.eval(base, SkyOp.pack(ops), true, TOL)
}
