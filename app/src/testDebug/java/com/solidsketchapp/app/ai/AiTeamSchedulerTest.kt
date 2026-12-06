package com.solidsketchapp.app.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** One model shared by the roles: one call at a time, liaison > reviewer > worker, FIFO within a role, cancel. */
class AiTeamSchedulerTest {
    private class Gate : AiAgents.Model {
        val entered = CountDownLatch(1); val release = CountDownLatch(1)
        @Volatile var inside = 0; @Volatile var maxInside = 0
        val ids = java.util.Collections.synchronizedList(ArrayList<String>())
        var cancelled = ArrayList<String>()
        override fun open(id: String, system: String) {}
        override fun close(id: String) {}
        override fun cancel(id: String) { cancelled.add(id) }
        override fun send(id: String, text: String): String {
            synchronized(this) { inside++; maxInside = maxOf(maxInside, inside) }
            ids.add(id)
            if (id == "first") { entered.countDown(); release.await(5, TimeUnit.SECONDS) } else Thread.sleep(5)
            synchronized(this) { inside-- }
            return "ok $id"
        }
    }

    @Test fun priorityThenFifoAndOneAtATime() {
        val m = Gate(); val s = AiTeamScheduler(m)
        val t0 = Thread { s.send(AiTeamScheduler.Role.WORKER, "first", "x") }; t0.start()
        assertTrue(m.entered.await(5, TimeUnit.SECONDS))
        val ts = ArrayList<Thread>()
        // queued while the model is busy: two workers, a reviewer, a liaison (in this order)
        for ((role, id) in listOf(AiTeamScheduler.Role.WORKER to "w1", AiTeamScheduler.Role.WORKER to "w2",
                AiTeamScheduler.Role.REVIEWER to "r1", AiTeamScheduler.Role.LIAISON to "l1")) {
            ts += Thread { s.send(role, id, "x") }.also { it.start() }
            val want = ts.size
            val end = System.currentTimeMillis() + 2000
            while (s.waiting() < want && System.currentTimeMillis() < end) Thread.sleep(2)
        }
        m.release.countDown()
        t0.join(5000); ts.forEach { it.join(5000) }
        assertEquals(listOf("first", "l1", "r1", "w1", "w2"), m.ids.toList())
        assertEquals(1, m.maxInside)
        assertEquals(listOf(AiTeamScheduler.Role.WORKER, AiTeamScheduler.Role.LIAISON, AiTeamScheduler.Role.REVIEWER,
            AiTeamScheduler.Role.WORKER, AiTeamScheduler.Role.WORKER), s.order.toList())
    }

    @Test fun cancelDropsWaitingCallsAndStopsTheCurrentOne() {
        val m = Gate(); val s = AiTeamScheduler(m)
        val t0 = Thread { try { s.send(AiTeamScheduler.Role.WORKER, "first", "x") } catch (e: AiTeamScheduler.Cancelled) { } }; t0.start()
        assertTrue(m.entered.await(5, TimeUnit.SECONDS))
        var dropped = false
        val t1 = Thread { try { s.send(AiTeamScheduler.Role.WORKER, "w1", "x") } catch (e: AiTeamScheduler.Cancelled) { dropped = true } }
        t1.start()
        val end = System.currentTimeMillis() + 2000
        while (s.waiting() < 1 && System.currentTimeMillis() < end) Thread.sleep(2)
        s.cancelAll()
        assertEquals(listOf("first"), m.cancelled)
        m.release.countDown(); t0.join(5000); t1.join(5000)
        assertTrue(dropped)
        assertEquals(listOf("first"), m.ids.toList())
        try { s.send(AiTeamScheduler.Role.LIAISON, "late", "x"); fail("a cancelled scheduler takes no calls") } catch (e: AiTeamScheduler.Cancelled) { }
    }
}
