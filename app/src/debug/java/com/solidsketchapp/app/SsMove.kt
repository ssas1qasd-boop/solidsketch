package com.solidsketchapp.app

/**
 * Debug-only Kotlin binding for moving and turning a body (sscore.h, milestone 6, step 6.3; native glue in
 * app/src/main/cpp/sscore_faces_jni.cpp, debug builds only). Matrices are DoubleArray(16), column-major (web: rotMat,
 * transMat, applyMat).
 */
object SsMove {
    init {
        System.loadLibrary("sscore_jni")
    }

    /** [mesh] moved and turned by [m]: a new mesh handle (release with SsNative.free), or 0 if not a valid body. */
    @JvmStatic external fun transform(mesh: Long, m: DoubleArray): Long
    /** Face [face] of [mesh] moved by [m] (step 6.6, web applyMove for a face; the faces round it follow): the new mesh
     *  handle (release with SsNative.free) or 0, the moved face's number in it (or -1), and the error code (6: the result
     *  would not be a valid body). [live]: while the finger still drags (the faces round it bend coarser and quicker). */
    @JvmStatic external fun moveFace(mesh: Long, face: Int, m: DoubleArray, live: Boolean): LongArray
    /** Owner 6.6g: flat face [face] turned by [deg] degrees about its own normal: a twist as the 3ds Max Twist modifier
     *  (angles above 360 do not wrap; the same face turned again adds to its twist). Same result layout as [moveFace]. */
    @JvmStatic external fun twistFace(mesh: Long, face: Int, deg: Double, live: Boolean): LongArray
    /** Owner 6.6h: the body's bend frame (sscore.h ss_mesh_bend_frame, 14 numbers), or null. */
    @JvmStatic external fun bendFrame(mesh: Long): DoubleArray?
    /** Owner 6.6h: the body bent (sscore.h ss_mesh_bend): [mesh (0 if refused), error code, the angle made (double bits)]. */
    @JvmStatic external fun bend(mesh: Long, o: DoubleArray, a: DoubleArray, b: DoubleArray, start: Double, r: Double,
                                 deg: Double, live: Boolean): LongArray
    /** M8 gap 4: [cancel] a token from SsNative.cancelNew (0: none); once requested the call returns 0 / "Cancelled".
     *  Step 8.2b: Fillet (chamfer = false) or Chamfer of edge chains [ids] (indexes into Body.chains), sscore.h ss_mesh_fillet_edges:
     *  [mesh (0 if refused), warn (1: adjoining edge not blended)]; the reason of a refusal: [filletError] on the same thread. */
    @JvmStatic external fun filletEdges(mesh: Long, ids: IntArray, chamfer: Boolean, r: Double, r2: Double, angle: Double, rho: Double,
                                        live: Boolean, cancel: Long = 0L): LongArray
    @JvmStatic external fun filletError(): String
    /** Step 8.4: Shell (sscore ss_mesh_shell): the body hollowed to [t], the face (normal [n], point [p]) open; null n / p: closed. 0 if refused ([shellError]). */
    @JvmStatic external fun shell(mesh: Long, t: Double, n: DoubleArray?, p: DoubleArray?, cancel: Long = 0L): Long
    @JvmStatic external fun shellError(): String
    /** Bolt task: Revolve (sscore ss_revolve): loop [r, z, ...] about the frame's N axis by [deg]; [h] != 0 a helix.
     *  frame = origin, U, V, N. 0 if refused ([revolveError]). */
    @JvmStatic external fun revolve(loop: DoubleArray, deg: Double, h: Double, frame: DoubleArray): Long
    @JvmStatic external fun revolveError(): String
    /** M9 items 9-10 (sscore sweep.cpp): Sweep a closed profile (x, y, z per point) along a path; [round] > 0 rounds the
     *  corners (web Round). Loft through the profiles in order (all points one after the other, [counts] per profile);
     *  [smooth] a curve through them, else ruled. 0 if refused ([sweepError], the web's words). */
    @JvmStatic external fun sweep(profile: DoubleArray, path: DoubleArray, round: Double): Long
    @JvmStatic fun loft(pts: DoubleArray, counts: IntArray, smooth: Boolean): Long = loftEnds(pts, counts, smooth, false)
    /** round: each end closes past its profile, smoothly, instead of flat (Loft > Round ends) */
    @JvmStatic external fun loftEnds(pts: DoubleArray, counts: IntArray, smooth: Boolean, round: Boolean): Long
    /** M10 Loft L3: [loft] with a guide rail (x, y, z points; empty = none). */
    @JvmStatic external fun loftRail(pts: DoubleArray, counts: IntArray, smooth: Boolean, rail: DoubleArray): Long
    /** L4: the loft with end directions (a body's face normal; empty = free) and their weights (0..3). */
    @JvmStatic external fun loftTangent(pts: DoubleArray, counts: IntArray, smooth: Boolean, rail: DoubleArray, t0: DoubleArray, w0: Double, t1: DoubleArray, w1: Double): Long
    @JvmStatic external fun sweepError(): String
    /** Scene tools (docs/SCENE-TOOLS.md; sscore scene.cpp). 0 if refused ([sweepError], on the same thread). [side] and
     *  [arrows] may be empty; [frame] = corner, side u, side v of the ground. */
    @JvmStatic external fun smooth(mesh: Long, amount: Double, level: Int): Long
    @JvmStatic external fun fieldLine(pts: DoubleArray, r: Double, companions: Int, spread: Double, side: DoubleArray, arrows: DoubleArray): Long
    @JvmStatic external fun terrain(frame: DoubleArray, nu: Int, nv: Int, thick: Double, pts: DoubleArray, counts: IntArray,
                                    slope: DoubleArray, rough: Double, seed: Int): Long
    @JvmStatic external fun groove(mesh: Long, path: DoubleArray, closed: Boolean, width: Double): Long
    /** An opening: the closed outline on the body, sunk by [depth] (below 0: raised), its wall leaning in by [slope] (0..0.9). */
    @JvmStatic external fun opening(mesh: Long, path: DoubleArray, depth: Double, slope: Double): Long
    /** Surface lines: the strokes [pts] ([counts] points each, below 0 = closed) laid on the body as one body of thin lines. */
    @JvmStatic external fun surfaceLines(mesh: Long, pts: DoubleArray, counts: IntArray, widths: DoubleArray): Long
    /** Clean lines: the mesh without the lines where its surface bends less than [angle] degrees. */
    @JvmStatic external fun clean(mesh: Long, angle: Double): Long
    @JvmStatic external fun ringGroove(mesh: Long, n: DoubleArray, d: Double, width: Double): Long
    /** M9 items 14-16: the body's box [min x, y, z, max x, y, z], or null. */
    @JvmStatic external fun bounds(mesh: Long): DoubleArray?
    /** Bolt task: Section View: the part of the body where n . x >= d (web trimByPlane). 0 on failure. */
    @JvmStatic external fun trimPlane(mesh: Long, n: DoubleArray, d: Double): Long
    /** Owner 2026-11-18 Lattice deform: [mesh] refined to edges up to [maxEdge] within [maxTris] ([latticeCapped]). */
    @JvmStatic external fun latticeRefine(mesh: Long, maxEdge: Double, maxTris: Int): Long
    @JvmStatic external fun latticeCapped(): Boolean
    /** sscore ss_mesh_lattice: kind 0 box, 1 cylinder; 0 if refused ([latticeError]). */
    @JvmStatic external fun lattice(mesh: Long, kind: Int, n: IntArray, frame: DoubleArray, rest: DoubleArray, moved: DoubleArray,
                                    flags: Int, tension: Double, continuity: Double): Long
    @JvmStatic external fun latticeError(): String
    /** Stretch body with a tilt (sscore ss_mesh_draft_matrix, web draftMatrix): the matrix for [moveFace], or null if the face is not flat. */
    @JvmStatic external fun draftMatrix(mesh: Long, face: Int, dist: Double, deg: Double): DoubleArray?
    /** Extrude face (sscore ss_mesh_extrude_face, web extrudeFaceBody): the new body handle, or 0. */
    @JvmStatic external fun extrudeFace(mesh: Long, face: Int, v: Double): Long
    /** Owner 6.6g: the twist already on [face] (degrees) and the body's length along its normal (mm), or null. */
    @JvmStatic external fun faceTwist(mesh: Long, face: Int): DoubleArray?
    /** Turn by [deg] degrees about [axis] through [c] (web: rotMat). */
    @JvmStatic external fun rotation(axis: DoubleArray, deg: Double, c: DoubleArray): DoubleArray

    /** Points a move snaps to (web scaleSnapPoints): corners and edge middles (every edge point and the middle of each
     *  piece), flat face centres, the middle of the body's box; x, y, z each. */
    @JvmStatic external fun snapPoints(mesh: Long): DoubleArray

    /** Mirror across the plane through [p] with normal [n] (step 6.5, the owner's Mirror panel). */
    @JvmStatic external fun mirror(p: DoubleArray, n: DoubleArray): DoubleArray
    /** The plane through the line a-b, perpendicular to the plane with normal [ref]: point, unit normal; or null. */
    @JvmStatic external fun planeLine(a: DoubleArray, b: DoubleArray, ref: DoubleArray): DoubleArray?
    /** The plane through edge [i], perpendicular to its face that faces [toward] more: point, unit normal; or null. */
    @JvmStatic external fun planeEdge(mesh: Long, i: Int, toward: DoubleArray): DoubleArray?
    /** The [index]-th side of the body's box, ordered by how much it faces [toward]: point, outward normal; or null. */
    @JvmStatic external fun planeSide(mesh: Long, toward: DoubleArray, index: Int): DoubleArray?

    /** A move by [t] (web: transMat). */
    fun translation(t: DoubleArray) = doubleArrayOf(1.0, 0.0, 0.0, 0.0, 0.0, 1.0, 0.0, 0.0, 0.0, 0.0, 1.0, 0.0, t[0], t[1], t[2], 1.0)

    /** M p (web: applyMat). */
    fun apply(m: DoubleArray, p: DoubleArray) = DoubleArray(3) { m[it] * p[0] + m[4 + it] * p[1] + m[8 + it] * p[2] + m[12 + it] }
}
