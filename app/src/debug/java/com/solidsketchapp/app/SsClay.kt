package com.solidsketchapp.app

/** The native side of Clay and the lattice on a part (docs/CLAY.md; sscore ss_clay.h). A cage is one DoubleArray:
 *  points, faces, creases, x y z per point, count + points per face, a b sharpness per crease. Null / 0 when refused:
 *  [error] on the same thread. */
object SsClay {
    init { System.loadLibrary("sscore_jni") }
    const val BOX = 0; const val BALL = 1; const val CYLINDER = 2
    const val EXTRUDE = 0; const val INSET = 1; const val RING = 2; const val DIVIDE = 3; const val CREASE = 4
    @JvmStatic external fun error(): String
    @JvmStatic external fun make(kind: Int, a: DoubleArray): DoubleArray?
    @JvmStatic external fun fromMesh(mesh: Long): DoubleArray?
    @JvmStatic external fun edit(cage: DoubleArray, op: Int, ids: IntArray, v: Double): DoubleArray?
    @JvmStatic external fun mesh(cage: DoubleArray, level: Int): Long
    /** [mesh] cut finer only where the box (min, max) touches it ([capped]: not as fine as asked). */
    @JvmStatic external fun refinePart(mesh: Long, box: DoubleArray, maxEdge: Double, maxTris: Int): Long
    @JvmStatic external fun capped(): Boolean
    @JvmStatic external fun latticePart(mesh: Long, n: IntArray, frame: DoubleArray, rest: DoubleArray, moved: DoubleArray, box: DoubleArray,
                                        soft: Double, open: Int, tension: Double, continuity: Double): Long
    @JvmStatic external fun latticePoints(pts: DoubleArray, n: IntArray, frame: DoubleArray, rest: DoubleArray, moved: DoubleArray, box: DoubleArray,
                                          soft: Double, open: Int, tension: Double, continuity: Double): DoubleArray?
}
