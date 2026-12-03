package com.solidsketchapp.app.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CyclicBarrier

/** The engine's scheduler (owner 2026-12-03): one model, many agents decoded in the same steps, each in its own sequence. */
class AiBatchTest {
    /** A fake model: a token is one character; every sequence's text is kept and every position is checked. The answer of a
     *  sequence is "A<k>.<turn>" (k from its system text "agent <k>", turn = how many user turns it has seen). */
    class Fake(private val stepMs: Long = 0, private val longAnswer: Boolean = false) : AiBatch.Backend {
        val text = HashMap<Int, StringBuilder>()
        private val gen = HashMap<Int, Int>()
        private var lastSeq = IntArray(0)
        @Volatile var maxRows = 0
        val errors = java.util.Collections.synchronizedList(ArrayList<String>())
        override fun tokenize(text: String) = text.map { it.code }.toIntArray()
        override fun decode(tok: IntArray, pos: IntArray, seq: IntArray, want: BooleanArray): Int {
            if (stepMs > 0) Thread.sleep(stepMs)
            maxRows = maxOf(maxRows, tok.size)
            for (i in tok.indices) {
                val t = text.getOrPut(seq[i]) { StringBuilder() }
                if (pos[i] != t.length) errors.add("seq ${seq[i]}: pos ${pos[i]} but ${t.length} tokens held")
                t.append(tok[i].toChar())
                if (t.endsWith("<channel|>")) gen[seq[i]] = 0
            }
            lastSeq = seq.copyOf()
            return 0
        }
        private fun answer(s: Int): String {
            val t = text[s].toString()
            val k = Regex("agent (\\d+)").find(t)?.groupValues?.get(1) ?: "?"
            val turn = Regex("<\\|turn>user").findAll(t).count()
            return if (longAnswer) "x".repeat(100000) else "A$k.$turn"
        }
        override fun argmax(row: Int): Int {
            val s = lastSeq[row]; val a = answer(s); val i = gen[s] ?: 0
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
        assertEquals(1, Regex("<bos>").findAll(t).count())
        assertTrue(t, t.contains("<channel|>A7.1<turn|>\n<|turn>user\nsecond<turn|>"))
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
        assertTrue(fake.text.values.single().startsWith("<bos><|turn>system\nagent 2"))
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
}
