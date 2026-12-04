package com.solidsketchapp.app.ai

import org.json.JSONArray
import org.json.JSONObject

/** Owner 2026-12-04 (docs/ai/ID-FRAMES.md): the frame of a map id. Origin [at] in the parent's frame, then a turn of
 *  [deg] about [axis] through that origin. Numbers in a call are local; the code composes frames into world positions so
 *  the model never adds or turns numbers. Matrices are 4 x 4 column-major, as SsMove.transform takes them. */
data class AiFrame(val parent: String, val at: DoubleArray, val axis: DoubleArray, val deg: Double) {
    /** Local → parent. */
    fun local(): DoubleArray = mul(translation(at), rotation(axis, deg))

    fun json(): JSONObject = JSONObject().put("in", parent).put("at", JSONArray(at.toList())).put("axis", JSONArray(axis.toList())).put("deg", deg)

    override fun equals(other: Any?) = other is AiFrame && parent == other.parent && at.contentEquals(other.at) && axis.contentEquals(other.axis) && deg == other.deg
    override fun hashCode() = parent.hashCode() * 31 + at.contentHashCode()

    companion object {
        val WORLD = AiFrame("", doubleArrayOf(0.0, 0.0, 0.0), doubleArrayOf(0.0, 0.0, 1.0), 0.0)

        /** {"in":"G1","at":[x,y,z],"axis":[ax,ay,az],"deg":a}; missing fields take the world's values. */
        fun parse(o: JSONObject?): AiFrame {
            if (o == null) return WORLD
            fun v(k: String, d: DoubleArray) = o.optJSONArray(k)?.let { a -> require(a.length() == 3) { "\"$k\" needs 3 numbers" }; DoubleArray(3) { a.getDouble(it) } } ?: d
            var ax = v("axis", WORLD.axis); val deg = o.optDouble("deg", 0.0)
            // loop map-9 (flange-001 wrote "axis":[0,0,0],"deg":0 three times): no turn needs no axis
            if (Math.sqrt(ax[0] * ax[0] + ax[1] * ax[1] + ax[2] * ax[2]) < 1e-9) {
                require(Math.abs(deg) < 1e-9) { "\"axis\" must not be [0,0,0] when \"deg\" turns" }
                ax = WORLD.axis
            }
            return AiFrame(o.optString("in", ""), v("at", WORLD.at), ax, deg)
        }

        fun translation(t: DoubleArray) = doubleArrayOf(1.0, 0.0, 0.0, 0.0, 0.0, 1.0, 0.0, 0.0, 0.0, 0.0, 1.0, 0.0, t[0], t[1], t[2], 1.0)

        /** A turn of [deg] about the unit [axis] (Rodrigues); exact for quarter turns. */
        fun rotation(axis: DoubleArray, deg: Double): DoubleArray {
            val n = Math.sqrt(axis[0] * axis[0] + axis[1] * axis[1] + axis[2] * axis[2])
            val x = axis[0] / n; val y = axis[1] / n; val z = axis[2] / n
            val q = Math.round(deg / 90.0)
            val (c, s) = if (Math.abs(deg - q * 90.0) < 1e-9) when (Math.floorMod(q, 4L).toInt()) {
                0 -> 1.0 to 0.0; 1 -> 0.0 to 1.0; 2 -> -1.0 to 0.0; else -> 0.0 to -1.0
            } else Math.cos(Math.toRadians(deg)) to Math.sin(Math.toRadians(deg))
            val t = 1 - c
            // r[row][col], stored column-major
            val r = arrayOf(doubleArrayOf(t * x * x + c, t * x * y - s * z, t * x * z + s * y),
                doubleArrayOf(t * x * y + s * z, t * y * y + c, t * y * z - s * x),
                doubleArrayOf(t * x * z - s * y, t * y * z + s * x, t * z * z + c))
            return doubleArrayOf(r[0][0], r[1][0], r[2][0], 0.0, r[0][1], r[1][1], r[2][1], 0.0, r[0][2], r[1][2], r[2][2], 0.0, 0.0, 0.0, 0.0, 1.0)
        }

        /** a · b. */
        fun mul(a: DoubleArray, b: DoubleArray) = DoubleArray(16) { i -> val col = i / 4; val row = i % 4; (0 until 4).sumOf { k -> a[k * 4 + row] * b[col * 4 + k] } }

        /** The inverse of a rigid matrix (turn + move). */
        fun inverse(m: DoubleArray): DoubleArray {
            val r = DoubleArray(16); for (i in 0 until 3) for (j in 0 until 3) r[j * 4 + i] = m[i * 4 + j]
            r[15] = 1.0
            for (i in 0 until 3) r[12 + i] = -(r[i] * m[12] + r[4 + i] * m[13] + r[8 + i] * m[14])
            return r
        }

        fun point(m: DoubleArray, p: DoubleArray) = DoubleArray(3) { m[it] * p[0] + m[4 + it] * p[1] + m[8 + it] * p[2] + m[12 + it] }
        fun vector(m: DoubleArray, v: DoubleArray) = DoubleArray(3) { m[it] * v[0] + m[4 + it] * v[1] + m[8 + it] * v[2] }

        /** Local → world for [id], walking up the parents in [frames]; a missing or looping parent is an error. */
        fun world(id: String, frames: Map<String, AiFrame>): DoubleArray {
            var m = translation(WORLD.at); var cur: String? = id; val seen = HashSet<String>()
            val chain = ArrayList<AiFrame>()
            while (!cur.isNullOrEmpty()) {
                require(seen.add(cur)) { "frame loop at $cur" }
                val f = frames[cur] ?: throw IllegalArgumentException("\"$cur\" has no frame")
                chain += f; cur = f.parent
            }
            for (f in chain.asReversed()) m = mul(m, f.local())
            return m
        }
    }
}
