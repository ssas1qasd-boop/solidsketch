package com.solidsketchapp.app.sky

/**
 * Sky mode (M10, docs/sky/MAPPING.md): the Sky engines in sscore (sscore/include/sscore_sky.h), debug builds.
 * Meshes are ss_mesh handles as in SsNative (a returned handle belongs to the caller: SsNative.free).
 */
object SsSky {
    init {
        System.loadLibrary("sscore_jni")
    }

    const val FRAME = 13
    const val OP_TWIST = 1.0

    /** "skycore <version> (<milestone>)". */
    @JvmStatic external fun version(): String
    /** The axis frame (origin 3, t 3, u 3, v 3, length): axis -1 = longest extent, 0 / 1 / 2 = X / Y / Z; null: no body. */
    @JvmStatic external fun frame(mesh: Long, axis: Int): DoubleArray?
    /** The slice spacing the deformer stack [ops] needs for [tol] mm (at most 1/64). */
    @JvmStatic external fun frac(mesh: Long, frame: DoubleArray, ops: DoubleArray, tol: Double): Double
    /** The body sliced across the axis every frac x length and at the stack's kinks; 0 on failure. */
    @JvmStatic external fun refine(mesh: Long, frame: DoubleArray, frac: Double, ops: DoubleArray): Long
    /** The (refined) body moved by the stack; live = no closed-solid check (preview); 0 on failure (SsNative.lastError). */
    @JvmStatic external fun apply(mesh: Long, frame: DoubleArray, ops: DoubleArray, live: Boolean): Long
    /** Points (x, y, z each) moved by the stack; null for a bad stack. */
    @JvmStatic external fun points(frame: DoubleArray, ops: DoubleArray, pts: DoubleArray): DoubleArray?

    // ---- the Sky layer (K2, MAPPING.md section 2): ops = SkyOp.pack (26 doubles each) ----
    /** The shown mesh of base + ops (live: no closed-solid check); 0 on failure (SsNative.lastError). */
    @JvmStatic external fun eval(base: Long, ops: DoubleArray, live: Boolean, tol: Double): Long
    /** Per shown triangle of this thread's last [eval], the base triangle it lies on. */
    @JvmStatic external fun lastParent(): IntArray
    /** The body's frame along [dir] (origin = bottom end, middle across). */
    @JvmStatic external fun frameDir(mesh: Long, dir: DoubleArray): DoubleArray?
    /** Base-space points moved by the ops (shown space). */
    @JvmStatic external fun forward(base: Long, ops: DoubleArray, pts: DoubleArray): DoubleArray
    /** Shown-space points taken back to the base (inverse of the deformers). */
    @JvmStatic external fun inverse(base: Long, ops: DoubleArray, pts: DoubleArray): DoubleArray

    // ---- K7 (agent D): the contact engine on meshes (sscore_sky.h) ----
    /** 1 if [b] moved by [off] and [a] overlap deeper than [tol] mm (flush faces and touching edges do not), 0 if not, -1 no body. */
    @JvmStatic external fun collide(a: Long, b: Long, off: DoubleArray?, tol: Double): Int
    /** How far [b] (moved by [off]) can travel along [dir] before it touches [a]; [max] if nothing within it, -1 no body. */
    @JvmStatic external fun gap(a: Long, b: Long, off: DoubleArray?, dir: DoubleArray, max: Double): Double
    /** K8: a tool mesh (shown space) taken into the base space of [base] + [ops] (sliced, then the inverse of the
     *  deformers); a new mesh (SsNative.free) or 0. */
    @JvmStatic external fun toBase(base: Long, ops: DoubleArray, tool: Long): Long
}
