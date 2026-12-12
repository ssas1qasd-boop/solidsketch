package com.solidsketchapp.app.ai

/** Stage 5, LoRA per role (owner 2026-12-07; docs/ai/STAGE5.md 12): the team's workers on ONE small base model (GGUF,
 *  llama.cpp via JNI: [SsLlama]) with one LoRA adapter per role, swapped per request; the coordinator (LiteRT-LM) is
 *  unchanged and keeps the liaison ([Route]). A role comes from the team's conversation id: "-worker-<step>-1" worker,
 *  "-worker-<step>-<try 2+>" retry, "-review-" judge, "-liaison" plan. Every turn sends the whole conversation in the
 *  model's own chat format (the native side keeps the KV cache of the common start). Debug builds only. */
class AiLlama(private val native: Native, adapters: List<Role>, private val systemTurn: Boolean = true,
              private val maxTokens: Int = 200, private val template: String = if (systemTurn) "gemma4" else "gemma3") : AiAgents.Model {
    enum class Role { WORKER, RETRY, JUDGE, PLAN }

    interface Native {
        fun format(roles: Array<String>, contents: Array<String>): String
        fun generate(prompt: String, adapter: Int, maxTokens: Int): String
    }

    class Turn(val id: String, val role: Role?, val adapter: Int, val ms: Long, val answer: String = "")

    private val index = adapters.withIndex().associate { it.value to it.index }
    private val convs = java.util.concurrent.ConcurrentHashMap<String, MutableList<Pair<String, String>>>()
    val log: MutableList<Turn> = java.util.Collections.synchronizedList(ArrayList())

    companion object {
        /** The chat in Gemma's own format, written here (run 47795353384: llama.cpp's built-in template parser returned
         *  nothing for the stage 2 GGUF's jinja template, so the model got an empty prompt). Gemma 4: <|turn>role ... <turn|>
         *  (as tools/train/app_format.py documents); Gemma 3: <start_of_turn>user|model ... <end_of_turn>, no system role.
         *  The tokenizer adds <bos>. Ends with the model turn's start. */
        fun chat(template: String, msgs: List<Pair<String, String>>): String = buildString {
            for ((r, c) in msgs) when (template) {
                "gemma4" -> append("<|turn>").append(if (r == "assistant") "model" else r).append('\n').append(c.trim()).append("<turn|>\n")
                else -> append("<start_of_turn>").append(if (r == "assistant") "model" else "user").append('\n').append(c.trim()).append("<end_of_turn>\n")
            }
            append(if (template == "gemma4") "<|turn>model\n" else "<start_of_turn>model\n")
        }

        /** The chat's model after a local load (owner 2026-12-12): with the coordinator [main] usable, the [Route]; with
         *  none (Genie bundle: LiteRT-LM not used, so its service is never connected) every seat, plain chat agents too,
         *  on [workers]. */
        fun team(main: AiAgents.Model?, workers: AiLlama, liaisonToo: Boolean, mainUsable: Boolean = main != null): AiAgents.Model =
            if (main != null && mainUsable) Route(main, workers, liaisonToo) else workers

        fun roleOf(id: String): Role? = when {
            id.endsWith("-liaison") -> Role.PLAN
            id.contains("-review-") -> Role.JUDGE
            id.contains("-worker-") -> if ((id.substringAfterLast('-').toIntOrNull() ?: 1) > 1) Role.RETRY else Role.WORKER
            else -> null
        }
    }

    override fun open(id: String, system: String) { convs[id] = mutableListOf("system" to system) }
    override fun close(id: String) { convs.remove(id) }

    override fun send(id: String, text: String): String {
        val c = convs.getOrPut(id) { mutableListOf() }
        c.add("user" to text)
        val msgs = if (systemTurn || c.firstOrNull()?.first != "system") c.toList() else {
            // Gemma 3: no system role; the system goes in front of the first user turn (as the stage 5 rows)
            val sys = c[0].second; val rest = c.drop(1)
            listOf("user" to (sys + "\n\n" + rest[0].second)) + rest.drop(1)
        }
        val role = roleOf(id); val a = role?.let { index[it] } ?: -1
        val t0 = System.currentTimeMillis()
        val prompt = if (template == "native") native.format(msgs.map { it.first }.toTypedArray(), msgs.map { it.second }.toTypedArray()) else chat(template, msgs)
        val out = native.generate(prompt, a, maxTokens).trim()
        log.add(Turn(id, role, a, System.currentTimeMillis() - t0, out.take(160)))
        c.add("assistant" to out)
        return out
    }

    /** The team's model: the role conversations (worker / retry / judge) to the small model, everything else (the
     *  liaison, normal chat agents) to the coordinator [main]. */
    class Route(private val main: AiAgents.Model, private val workers: AiLlama, private val liaisonToo: Boolean = false) : AiAgents.Model {
        /** [liaisonToo] (owner 2026-12-07, one model for all 4 seats): the chat seat (liaison) uses the plan adapter too. */
        private fun pick(id: String): AiAgents.Model = when (roleOf(id)) {
            Role.WORKER, Role.RETRY, Role.JUDGE -> workers; Role.PLAN -> if (liaisonToo) workers else main; else -> main }
        override fun open(id: String, system: String) = pick(id).open(id, system)
        override fun send(id: String, text: String) = pick(id).send(id, text)
        override fun close(id: String) = pick(id).close(id)
        override fun cancel(id: String) = pick(id).cancel(id)
    }
}
