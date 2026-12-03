package com.solidsketchapp.app.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger

/** ⋮ > Developer > Agents benchmark (owner 2026-12-03): the same request with 1, 4, 8, 16, 32 and 50 agents. */
class AiBenchTest {
    private class Fake : AiBench.Engine {
        val open = AtomicInteger(); val maxOpen = AtomicInteger()
        override fun open(id: String, system: String) { maxOpen.accumulateAndGet(open.incrementAndGet()) { a, b -> maxOf(a, b) } }
        override fun turn(id: String, text: String): AiBench.Turn { Thread.sleep(20); return AiBench.Turn(40, 200, 50) }
        override fun close(id: String) { open.decrementAndGet() }
        override fun memory() = AiBench.Memory(10_240, 20_480, 400_000, "HTP0", "load_tensors: HTP0 model buffer size = 1200.50 MiB\nllama_kv_cache: HTP0 KV buffer size = 300.00 MiB")
    }

    @Test fun everySizeRunsAllItsAgentsAtOnce() {
        val f = Fake()
        val rows = AiBench(f).run(listOf(1, 4, 8, 16, 32, 50))
        assertEquals(listOf(1, 4, 8, 16, 32, 50), rows.map { it.agents })
        assertEquals(50, f.maxOpen.get())
        assertEquals(0, f.open.get())
        val r = rows.last()
        assertEquals(50, r.ok); assertEquals(2000, r.tokens)
        assertEquals(200.0, r.perAgentTps, 0.01)   // 40 tokens in 200 ms
        assertTrue(r.totalTps > 0)
        assertEquals("HTP0", r.device)
        assertEquals(1500.5, r.npuMb!!, 0.01)
    }

    @Test fun aFailedAgentIsCountedNotFatal() {
        val f = object : AiBench.Engine by Fake() {
            override fun turn(id: String, text: String): AiBench.Turn = if (id.endsWith("-3")) error("context full") else AiBench.Turn(10, 100, 20)
        }
        val r = AiBench(f).run(listOf(4)).single()
        assertEquals(3, r.ok); assertEquals("context full", r.error)
    }

    @Test fun theTableHasOneLinePerSize() {
        val t = AiBench.table(AiBench(Fake()).run(listOf(1, 4)))
        val lines = t.lines().filter { it.isNotBlank() }
        assertTrue(lines[0].contains("agents") && lines[0].contains("tok/s"))
        assertEquals(4, lines.size)  // head, rule, 2 rows
        assertTrue(lines[2].trimStart().startsWith("1 "))
    }

    @Test fun noNpuLinesMeansNoNpuMemory() {
        assertEquals(null, AiBench.npuMb("load_tensors: CPU_Mapped model buffer size = 3000 MiB"))
    }
}
