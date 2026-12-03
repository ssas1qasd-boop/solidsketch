package com.solidsketchapp.app.ai

/** The JNI side of the AI engine (app/src/debug/cpp/ai/ss_ai.cpp): llama.cpp from GenieX's libraries, opened at run time.
 *  Context 0 holds the agents (one sequence each), context 1 the planner (one long sequence); both share ONE model copy. */
object LlamaNative {
    /** "" when libss_ai.so loaded, else why not. */
    val loadError: String = try { System.loadLibrary("ss_ai"); "" } catch (t: Throwable) { "libss_ai.so: ${t.message}" }

    @JvmStatic external fun openLibs(): String
    @JvmStatic external fun devices(): String
    @JvmStatic external fun load(path: String, nSeq: Int, nCtx: Int, nBatch: Int, nThreads: Int, device: String, planCtx: Int): String
    @JvmStatic external fun info(): String
    @JvmStatic external fun tokenize(text: String): IntArray
    @JvmStatic external fun decode(c: Int, tok: IntArray, pos: IntArray, seq: IntArray, want: BooleanArray): Int
    @JvmStatic external fun argmax(c: Int, row: Int): Int
    @JvmStatic external fun isEog(t: Int): Boolean
    @JvmStatic external fun piece(t: Int): ByteArray
    @JvmStatic external fun seqRm(c: Int, seq: Int, p0: Int): Boolean
    @JvmStatic external fun log(): String
    @JvmStatic external fun free()

    /** One of the two contexts as an [AiBatch.Backend]. */
    class Ctx(private val c: Int) : AiBatch.Backend {
        override fun tokenize(text: String) = LlamaNative.tokenize(text)
        override fun decode(tok: IntArray, pos: IntArray, seq: IntArray, want: BooleanArray) = LlamaNative.decode(c, tok, pos, seq, want)
        override fun argmax(row: Int) = LlamaNative.argmax(c, row)
        override fun isEog(t: Int) = LlamaNative.isEog(t)
        override fun piece(t: Int) = LlamaNative.piece(t)
        override fun seqRm(seq: Int, p0: Int) = LlamaNative.seqRm(c, seq, p0)
    }
}
