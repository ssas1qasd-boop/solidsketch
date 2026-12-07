package com.solidsketchapp.app.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Stage 5 LoRA per role in the app: the team's conversations go to the role adapter of their role, the liaison stays on
 *  the coordinator; every turn is the whole conversation in the model's chat format (fake native, no model). */
class AiLlamaTest {
    class FakeNative : AiLlama.Native {
        val calls = ArrayList<Pair<Int, String>>()
        override fun format(roles: Array<String>, contents: Array<String>) = roles.indices.joinToString("") { "<${roles[it]}>${contents[it]}" } + "<assistant>"
        override fun generate(prompt: String, adapter: Int, maxTokens: Int): String { calls.add(adapter to prompt); return """{"answer":"ok $adapter"}""" }
    }

    @Test fun roleOfATeamConversation() {
        assertEquals(AiLlama.Role.WORKER, AiLlama.roleOf("team3-worker-1-1"))
        assertEquals(AiLlama.Role.RETRY, AiLlama.roleOf("team3-worker-2-2"))
        assertEquals(AiLlama.Role.RETRY, AiLlama.roleOf("team3-worker-1-3"))
        assertEquals(AiLlama.Role.JUDGE, AiLlama.roleOf("team3-review-1-1"))
        assertEquals(AiLlama.Role.PLAN, AiLlama.roleOf("team3-liaison"))
        assertEquals(null, AiLlama.roleOf("r1-agent-1"))
    }

    @Test fun eachRoleHasItsAdapterAndTheConversationIsKept() {
        val n = FakeNative(); val m = AiLlama(n, listOf(AiLlama.Role.WORKER, AiLlama.Role.RETRY, AiLlama.Role.JUDGE, AiLlama.Role.PLAN), template = "native")
        m.open("t-worker-1-1", "SYS")
        assertEquals("""{"answer":"ok 0"}""", m.send("t-worker-1-1", "Task: a disc"))
        m.send("t-worker-1-1", "Result: created")
        m.open("t-review-1-1", "CHECK"); m.send("t-review-1-1", "Step: ...")
        m.open("t-worker-1-2", "SYS"); m.send("t-worker-1-2", "Task: again")
        assertEquals(listOf(0, 0, 2, 1), n.calls.map { it.first })
        assertEquals("<system>SYS<user>Task: a disc<assistant>{\"answer\":\"ok 0\"}<user>Result: created<assistant>", n.calls[1].second)
        assertEquals(listOf(AiLlama.Role.WORKER, AiLlama.Role.WORKER, AiLlama.Role.JUDGE, AiLlama.Role.RETRY), m.log.map { it.role })
    }

    @Test fun withoutTheRolesAdapterTheBaseAnswersAndGemma3GetsNoSystemTurn() {
        val n = FakeNative(); val m = AiLlama(n, listOf(AiLlama.Role.WORKER), systemTurn = false, template = "native")
        m.open("t-review-1-1", "CHECK"); m.send("t-review-1-1", "Step")
        assertEquals(-1, n.calls[0].first)
        assertEquals("<user>CHECK\n\nStep<assistant>", n.calls[0].second)
    }

    @Test fun gemmaChatFormatsWrittenHere() {
        val msgs = listOf("system" to "SYS", "user" to "Task: x", "assistant" to "{\"tool\":\"listBodies\"}", "user" to "Result: none")
        assertEquals("<|turn>system\nSYS<turn|>\n<|turn>user\nTask: x<turn|>\n<|turn>model\n{\"tool\":\"listBodies\"}<turn|>\n<|turn>user\nResult: none<turn|>\n<|turn>model\n",
            AiLlama.chat("gemma4", msgs))
        assertEquals("<start_of_turn>user\nSYS\n\nTask: x<end_of_turn>\n<start_of_turn>model\n", AiLlama.chat("gemma3", listOf("user" to "SYS\n\nTask: x")))
        // the model gets a non-empty prompt in the app's own default (gemma4 / gemma3 by systemTurn)
        val n = FakeNative(); val m = AiLlama(n, listOf(AiLlama.Role.WORKER))
        m.open("t-worker-1-1", "SYS"); m.send("t-worker-1-1", "Task: a")
        assertTrue(n.calls[0].second.startsWith("<|turn>system\nSYS"))
    }

    @Test fun remoteRequestHasOnlyTheRolesAdapterOn() {
        val b = AiLlamaRemote("http://x").body("<p>", 2, 50)
        val l = b.getJSONArray("lora")
        assertEquals(listOf(0.0, 0.0, 1.0, 0.0), (0 until l.length()).map { l.getJSONObject(it).getDouble("scale") })
        assertEquals(50, b.getInt("n_predict")); assertTrue(b.getBoolean("cache_prompt"))
    }

    @Test fun routingKeepsTheLiaisonOnTheCoordinator() {
        val main = AiTeamTest.FakeModel { _, _ -> "main" }
        val n = FakeNative(); val llama = AiLlama(n, listOf(AiLlama.Role.WORKER))
        val r = AiLlama.Route(main, llama)
        r.open("t-liaison", "P"); assertEquals("main", r.send("t-liaison", "plan"))
        r.open("t-worker-1-1", "S"); assertTrue(r.send("t-worker-1-1", "Task").startsWith("{"))
        r.open("r1-agent-1", "S"); assertEquals("main", r.send("r1-agent-1", "x"))
        assertEquals(1, n.calls.size)
        // one model for the 4 seats: chat (liaison) = plan adapter, workers = worker / retry / judge adapters
        val all = AiLlama(n, listOf(AiLlama.Role.WORKER, AiLlama.Role.RETRY, AiLlama.Role.JUDGE, AiLlama.Role.PLAN))
        val r2 = AiLlama.Route(main, all, liaisonToo = true)
        r2.open("t-liaison", "P"); r2.send("t-liaison", "plan")
        assertEquals(3, n.calls.last().first)
    }
}
