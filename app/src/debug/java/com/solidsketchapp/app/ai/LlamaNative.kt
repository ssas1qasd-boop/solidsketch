package com.solidsketchapp.app.ai

/** The JNI side of the AI engine (app/src/debug/cpp/ai/ss_ai.cpp): llama.cpp from GenieX's libraries, opened at run time.
 *  Context 0 holds the agents (one sequence each, one shared cache pool), context 1 the planner (one long sequence); both share ONE model copy. */
object LlamaNative {
    /** "" when libss_ai.so loaded, else why not. */
    val loadError: String = try { System.loadLibrary("ss_ai"); "" } catch (t: Throwable) { "libss_ai.so: ${t.message}" }

    @JvmStatic external fun openLibs(): String
    @JvmStatic external fun devices(): String
    @JvmStatic external fun load(path: String, mmproj: String, nSeq: Int, nCtx: Int, nBatch: Int, nThreads: Int, device: String, planCtx: Int): String
    @JvmStatic external fun chatTemplate(): String
    @JvmStatic external fun vision(): String
    @JvmStatic external fun marker(): String
    @JvmStatic external fun seqCp(c: Int, src: Int, dst: Int)
    @JvmStatic external fun grammar(c: Int, seq: Int, gbnf: String): Boolean
    @JvmStatic external fun sample(c: Int, row: Int, seq: Int): Int
    @JvmStatic external fun image(c: Int, seq: Int, pos: Int, text: String, rgb: ByteArray, nx: Int, ny: Int): Int
    @JvmStatic external fun info(): String
    @JvmStatic external fun tokenize(text: String): IntArray
    @JvmStatic external fun decode(c: Int, tok: IntArray, pos: IntArray, seq: IntArray, want: BooleanArray): Int
    @JvmStatic external fun isEog(t: Int): Boolean
    @JvmStatic external fun piece(t: Int): ByteArray
    @JvmStatic external fun seqRm(c: Int, seq: Int, p0: Int): Boolean
    @JvmStatic external fun log(): String
    @JvmStatic external fun free()

    /** One of the two contexts as an [AiBatch.Backend]. */
    class Ctx(private val c: Int) : AiBatch.Backend {
        override fun tokenize(text: String) = LlamaNative.tokenize(text)
        override fun decode(tok: IntArray, pos: IntArray, seq: IntArray, want: BooleanArray) = LlamaNative.decode(c, tok, pos, seq, want)
        override fun sample(row: Int, seq: Int) = LlamaNative.sample(c, row, seq)
        override fun grammar(seq: Int, gbnf: String) = LlamaNative.grammar(c, seq, gbnf)
        override fun seqCp(src: Int, dst: Int) = LlamaNative.seqCp(c, src, dst)
        override fun image(seq: Int, pos: Int, text: String, rgb: ByteArray, nx: Int, ny: Int) = LlamaNative.image(c, seq, pos, text, rgb, nx, ny)
        override val marker: String get() = LlamaNative.marker()
        override fun isEog(t: Int) = LlamaNative.isEog(t)
        override fun piece(t: Int) = LlamaNative.piece(t)
        override fun seqRm(seq: Int, p0: Int) = LlamaNative.seqRm(c, seq, p0)
    }
}
