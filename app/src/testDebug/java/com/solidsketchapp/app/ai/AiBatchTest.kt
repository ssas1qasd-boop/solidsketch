package com.solidsketchapp.app.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CyclicBarrier

/** The engine's scheduler (owner 2026-12-03): one model, many agents decoded in the same steps, each in its own sequence. */
class AiBatchTest {
    /** A fake model: a token is one character; every sequence's text is kept and every position is checked. The answer of a
     *  sequence is "A<k>.<turn>" (k from its system text "agent <k>", turn = how many user turns it has seen). */
    class Fake(private val stepMs: Long = 0, private val longAnswer: Boolean = false, private val cells: Int = Int.MAX_VALUE) : AiBatch.Backend {
        val grammars = java.util.Collections.synchronizedList(ArrayList<String>())
        @Volatile var decodedRows = 0
        val text = HashMap<Int, StringBuilder>()
        private val gen = HashMap<Int, Int>()
        private var lastSeq = IntArray(0)
        @Volatile var maxRows = 0
        val errors = java.util.Collections.synchronizedList(ArrayList<String>())
        override fun tokenize(text: String) = text.map { it.code }.toIntArray()
        override fun decode(tok: IntArray, pos: IntArray, seq: IntArray, want: BooleanArray): Int {
            if (stepMs > 0) Thread.sleep(stepMs)
            // the shared pool: copied cells count once (a copy only adds a sequence id to them)
            if (text.values.sumOf { it.length } - copied + tok.size > cells) return 1
            maxRows = maxOf(maxRows, tok.size); decodedRows += tok.size
            for (i in tok.indices) {
                val t = text.getOrPut(seq[i]) { StringBuilder() }
                if (pos[i] != t.length) errors.add("seq ${seq[i]}: pos ${pos[i]} but ${t.length} tokens held")
                t.append(tok[i].toChar())
                if (t.endsWith("<|im_start|>assistant\n")) gen[seq[i]] = 0
            }
            lastSeq = seq.copyOf()
            return 0
        }
        private fun answer(s: Int): String {
            val t = text[s].toString()
            val k = Regex("agent (\\d+)").find(t)?.groupValues?.get(1) ?: "?"
            val turn = Regex("<\\|im_start\\|>user").findAll(t).count()
            return if (longAnswer) "x".repeat(100000) else "A$k.$turn"
        }
        private var copied = 0
        private var imageSeq = -1
        override fun seqCp(src: Int, dst: Int) { val t = text[src].toString(); text[dst] = StringBuilder(t); copied += t.length }
        override fun grammar(seq: Int, gbnf: String): Boolean { if (gbnf.isNotEmpty()) grammars.add("$seq:$gbnf"); return true }
        override fun image(seq: Int, pos: Int, text: String, rgb: ByteArray, nx: Int, ny: Int): Int {
            val t = this.text.getOrPut(seq) { StringBuilder() }
            if (pos != t.length) errors.add("image: pos $pos but ${t.length}")
            t.append(text.replace(marker, "[picture ${nx}x$ny]")); gen[seq] = 0; imageSeq = seq
            return t.length
        }
        override fun sample(row: Int, seq: Int): Int {
            val s = if (row < 0) imageSeq else lastSeq[row]
            if (row >= 0 && s != seq) errors.add("row $row is seq $s, not $seq")
            val a = answer(s); val i = gen[s] ?: 0
            gen[s] = i + 1
            return if (i < a.length) a[i].code else 0
        }
        override fun isEog(t: Int) = t == 0
        override fun piece(t: Int) = t.toChar().toString().toByteArray()
        override fun seqRm(seq: Int, p0: Int): Boolean { text[seq]?.setLength(p0); return true }
    }

    @Test fun manyAgentsWriteInTheSameStepsEachInItsOwnSequence() {
        val fake = Fake(stepMs = 3)
        val e = AiBatch(fake, nSeq = 8, nCtx = 4096, nBatch = 512)
        val k = 6
        val gate = CyclicBarrier(k)
        val answers = arrayOfNulls<String>(k)
        val ts = (1..k).map { n -> Thread {
            e.open("s$n", "You are agent $n"); gate.await()
            answers[n - 1] = e.send("s$n", "go").text
        }.also { it.start() } }
        ts.forEach { it.join(10000) }
        for (n in 1..k) assertEquals("A$n.1", answers[n - 1])
        assertTrue(fake.errors.toString(), fake.errors.isEmpty())
        assertTrue("all $k agents wrote in the same steps (${e.stats.maxWriting})", e.stats.maxWriting >= k - 1)
        e.shutdown()
    }

    @Test fun aSecondTurnFeedsOnlyTheNewTextAndKeepsTheFirst() {
        val fake = Fake()
        val e = AiBatch(fake, nSeq = 2, nCtx = 4096, nBatch = 64)
        e.open("a", "You are agent 7")
        assertEquals("A7.1", e.send("a", "first").text)
        assertEquals("A7.2", e.send("a", "second").text)
        val t = fake.text.values.single().toString()
        assertEquals(1, Regex("<\\|im_start\\|>system").findAll(t).count())
        assertTrue(t, t.contains("<|im_start|>assistant\nA7.1<|im_end|>\n<|im_start|>user\nsecond<|im_end|>\n<|im_start|>assistant\n"))
        assertTrue(fake.errors.toString(), fake.errors.isEmpty())
        e.shutdown()
    }

    @Test fun closingFreesTheSequenceForTheNextAgent() {
        val fake = Fake()
        val e = AiBatch(fake, nSeq = 1, nCtx = 4096, nBatch = 64)
        e.open("a", "agent 1"); e.send("a", "x")
        val opened = java.util.concurrent.CountDownLatch(1)
        Thread { e.open("b", "agent 2"); opened.countDown() }.start()
        assertTrue("b waits while the only sequence is taken", !opened.await(200, java.util.concurrent.TimeUnit.MILLISECONDS))
        e.close("a")
        assertTrue(opened.await(2, java.util.concurrent.TimeUnit.SECONDS))
        assertEquals("A2.1", e.send("b", "y").text)
        assertTrue(fake.text.values.single().startsWith("<|im_start|>system\nagent 2"))
        e.shutdown()
    }

    @Test fun cancelEndsAnAnswerWithItsTextSoFar() {
        val e = AiBatch(Fake(stepMs = 2, longAnswer = true), nSeq = 2, nCtx = 1 shl 20, nBatch = 64, maxNewDefault = 1 shl 19)
        e.open("a", "agent 1")
        Thread { Thread.sleep(150); e.cancel("a") }.start()
        val a = e.send("a", "go")
        assertEquals("cancelled", a.error)
        assertTrue(a.text.isNotEmpty() && a.text.all { it == 'x' })
        e.shutdown()
    }

    @Test fun aLongPromptIsFedInChunksOfTheBatchSize() {
        val fake = Fake()
        val e = AiBatch(fake, nSeq = 2, nCtx = 4096, nBatch = 16)
        e.open("a", "agent 3 " + "y".repeat(200))
        assertEquals("A3.1", e.send("a", "z".repeat(100)).text)
        assertTrue(fake.maxRows <= 16)
        assertTrue(fake.errors.toString(), fake.errors.isEmpty())
        e.shutdown()
    }

    @Test fun aFullContextFailsThatAgentOnly() {
        val e = AiBatch(Fake(), nSeq = 2, nCtx = 160, nBatch = 64)
        e.open("a", "agent 1 " + "y".repeat(100))
        val a = e.send("a", "go")
        assertTrue(a.error!!.contains("context is full"))
        e.open("b", "agent 2")
        assertEquals("A2.1", e.send("b", "go").text)
        e.shutdown()
    }

    @Test fun theSharedSystemPromptIsComputedOnceAndCopiedToEachAgent() {
        val fake = Fake()
        val shared = "RULES " + "r".repeat(300)
        val e = AiBatch(fake, nSeq = 4, nCtx = 1 shl 16, nBatch = 64, shared = shared)
        val ts = (1..4).map { n -> Thread { e.open("s$n", "$shared\nYou are agent $n"); assertEquals("A$n.1", e.send("s$n", "go").text) }.also { it.start() } }
        ts.forEach { it.join(10000) }
        assertEquals(1, e.stats.prefixTokens.let { if (it > 0) 1 else 0 })
        assertEquals(4, e.stats.prefixCopies)
        // the 300-character rules were decoded once (in sequence 4), not four times
        assertTrue("${fake.decodedRows}", fake.decodedRows < 2 * (shared.length + 40) + 4 * 60)
        for (n in 0 until 4) assertTrue(fake.text[n].toString(), fake.text[n].toString().startsWith("<|im_start|>system\n$shared\nYou are agent"))
        assertTrue(fake.errors.toString(), fake.errors.isEmpty())
        e.shutdown()
    }

    @Test fun aFullPoolEndsTheBiggestAgentAndTheOthersGoOn() {
        val fake = Fake(cells = 420)
        val e = AiBatch(fake, nSeq = 3, nCtx = 1 shl 16, nBatch = 512)
        e.open("big", "agent 1 " + "y".repeat(250)); e.open("a", "agent 2"); e.open("b", "agent 3")
        val out = arrayOfNulls<AiBatch.Answer>(3)
        val ts = listOf("big", "a", "b").mapIndexed { i, id -> Thread { out[i] = e.send(id, "go") }.also { it.start() } }
        ts.forEach { it.join(10000) }
        assertEquals(AiBatch.OUT_OF_ROOM, out[0]!!.error)
        assertEquals("A2.1", out[1]!!.text); assertEquals("A3.1", out[2]!!.text)
        assertTrue(e.stats.outOfRoom >= 1)
        e.shutdown()
    }

    @Test fun eachAnswerGetsItsGrammarAndAPictureGoesOnlyIntoItsSequence() {
        val fake = Fake()
        val e = AiBatch(fake, nSeq = 2, nCtx = 4096, nBatch = 64)
        e.open("a", "agent 1"); e.open("b", "agent 2")
        val t = Thread { assertEquals("A2.1", e.send("b", "plain", grammar = "root ::= \"x\"").text) }.also { it.start() }
        assertEquals("A1.1", e.send("a", "make this part", image = AiBatch.Image(ByteArray(12), 2, 2)).text)
        t.join(5000)
        assertTrue(fake.grammars.toString(), fake.grammars.single().endsWith("root ::= \"x\""))
        val withPic = fake.text.values.filter { it.contains("[picture 2x2]") }
        assertEquals(1, withPic.size)
        assertTrue(withPic[0].toString(), withPic[0].contains("<|im_start|>user\n[picture 2x2]\nmake this part<|im_end|>\n<|im_start|>assistant\nA1.1"))
        assertEquals(1, e.stats.images)
        assertTrue(fake.errors.toString(), fake.errors.isEmpty())
        e.shutdown()
    }

    @Test fun theTemplateMustBeChatMl() {
        assertTrue(AiBatch.isChatMl("{%- for message in messages %}<|im_start|>{{ message.role }}\n{{ message.content }}<|im_end|>"))
        assertTrue(!AiBatch.isChatMl("<start_of_turn>user"))
    }
}
