package com.solidsketchapp.app

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * A sketch plane of the native Editor: Top, Front or Side (step 5.1), a flat face of a body or an offset plane
 * (step 5.7; web: S.plane with origin, u, v, n, bodyId, faceId, loops). [basis] is origin, u, v, n (12 doubles, sscore's
 * ss_plane). On a face, [bodyId] is the body and [loops] its outline and holes in plane coordinates
 * (ss_mesh_flat_face's layout: count, then per loop n and n x, y pairs).
 */
class SketchPlane(val basis: DoubleArray, val name: String, val principal: Int? = null, val bodyId: Int? = null,
                  val loops: DoubleArray? = null,
                  /** Step 7.2 (owner's M7 answer 5): the keys of a plane read from a .ss file that this app does not
                   *  use (a web face plane's faceId, fields newer web builds add), as JSON text, written back as they
                   *  were. A plane made here has none. */
                  val extra: String? = null) {
    val onFace get() = bodyId != null
    val normal get() = doubleArrayOf(basis[9], basis[10], basis[11])
    /** A plane the Move/Rotate tool carried a sketch to (step 6.5; web: key 'moved'). */
    val moved get() = bodyId == null && name == MOVED_NAME

    /** Plane (u, v), lifted [offset] along the normal, to world xyz. */
    fun toWorld(u: Double, v: Double, offset: Double = 0.0) = DoubleArray(3) { k ->
        basis[k] + basis[3 + k] * u + basis[6 + k] * v + basis[9 + k] * offset
    }

    /** World xyz to plane (u, v, distance along the normal). */
    fun toPlane(w: DoubleArray): DoubleArray {
        val d = DoubleArray(3) { w[it] - basis[it] }
        return DoubleArray(3) { k -> d[0] * basis[3 + 3 * k] + d[1] * basis[4 + 3 * k] + d[2] * basis[5 + 3 * k] }
    }

    /** Where the world origin lies on this plane, or null if it is not on it (web: planeSnapExtras, on([0, 0, 0])). */
    fun originUv(): DoubleArray? {
        val q = toPlane(doubleArrayOf(0.0, 0.0, 0.0))
        val far = max(1.0, abs(basis[0]) + abs(basis[1]) + abs(basis[2]))
        return if (abs(q[2]) <= 1e-6 * far) doubleArrayOf(q[0], q[1]) else null
    }

    /** The loops as point lists (x, y pairs). */
    fun loopList(): List<DoubleArray> {
        val l = loops ?: return emptyList()
        val out = ArrayList<DoubleArray>()
        var at = 1
        repeat(l[0].toInt()) {
            val n = l[at].toInt()
            out.add(l.copyOfRange(at + 1, at + 1 + 2 * n))
            at += 1 + 2 * n
        }
        return out
    }

    /** u0, v0, u1, v1 around the face's outline, or null off a face. */
    fun faceExtent(): DoubleArray? {
        val ls = loopList()
        if (ls.isEmpty()) return null
        val e = doubleArrayOf(Double.MAX_VALUE, Double.MAX_VALUE, -Double.MAX_VALUE, -Double.MAX_VALUE)
        for (l in ls) for (i in 0 until l.size / 2) {
            e[0] = min(e[0], l[2 * i]); e[1] = min(e[1], l[2 * i + 1])
            e[2] = max(e[2], l[2 * i]); e[3] = max(e[3], l[2 * i + 1])
        }
        return e
    }

    /** The same plane facing the other way (u kept, v and n turned), for looking at it from its back. */
    fun flipped() = SketchPlane(DoubleArray(12) { if (it < 6) basis[it] else -basis[it] }, name, principal, bodyId, loops, extra)

    companion object {
        val PRINCIPAL_NAMES = arrayOf("Top (horizontal)", "Front (elevation)", "Side (elevation)")
        const val MOVED_NAME = "Moved sketch plane"

        /** [src] carried by the column-major 4x4 [m] (web: applySketchMove): origin moved, u, v, n turned. */
        fun moved(src: SketchPlane, m: DoubleArray): SketchPlane {
            val b = src.basis
            val o = SsMove.apply(m, b.copyOfRange(0, 3))
            fun dir(k: Int): DoubleArray {
                val q = SsMove.apply(m, DoubleArray(3) { b[it] + b[k + it] })
                return Mover.norm(DoubleArray(3) { q[it] - o[it] })
            }
            return SketchPlane(o + dir(3) + dir(6) + dir(9), MOVED_NAME)
        }

        fun principal(which: Int) = SketchPlane(SsView.planeBasis(which), PRINCIPAL_NAMES[which], principal = which)

        /** The flat face of [body] that triangle [tri] lies in, or null if it is curved (ss_mesh_flat_face). */
        fun face(body: Extruder.Body, tri: Int): SketchPlane? {
            val d = SsSketch.flatFace(body.mesh, tri) ?: return null
            return SketchPlane(d.copyOfRange(0, 12), "Face of ${body.name}", bodyId = body.id, loops = d.copyOfRange(12, d.size))
        }

        /** A plane parallel to [base] (origin, u, v, n) at [d] mm along its normal (web: opFrame, opSketch). */
        fun offset(base: DoubleArray, d: Double) = SketchPlane(
            DoubleArray(12) { if (it < 3) base[it] + base[9 + it] * d else base[it] },
            "Offset plane (${SketchTools.fmtNum(d)} mm)")

        /** The offset plane leaning by [tilt] degrees about its u, then turned by [turn] degrees about its new v (scene tools). */
        fun tilted(base: DoubleArray, d: Double, tilt: Double, turn: Double): SketchPlane {
            if (tilt == 0.0 && turn == 0.0) return offset(base, d)
            val a = Math.toRadians(tilt); val b = Math.toRadians(turn)
            val o = DoubleArray(3) { base[it] + base[9 + it] * d }
            val v = DoubleArray(3) { base[6 + it] * Math.cos(a) + base[9 + it] * Math.sin(a) }
            val n = DoubleArray(3) { base[9 + it] * Math.cos(a) - base[6 + it] * Math.sin(a) }
            val u = DoubleArray(3) { base[3 + it] * Math.cos(b) - n[it] * Math.sin(b) }
            val m = DoubleArray(3) { n[it] * Math.cos(b) + base[3 + it] * Math.sin(b) }
            return SketchPlane(o + u + v + m, "Offset plane (${SketchTools.fmtNum(d)} mm, tilt ${SketchTools.fmtNum(tilt)}°, turn ${SketchTools.fmtNum(turn)}°)")
        }
    }
}
