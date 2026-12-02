package com.solidsketchapp.app.ai

/** AI agents: each agent's own conversation as text (system prompt + turns). LiteRT-LM keeps one conversation per agent on
 *  the one engine when it can (AiService "native" sessions); when a second conversation cannot be made, AiService works in
 *  "swap" mode: one conversation at a time, re-made from this book's history of the agent whose turn it is, so an agent
 *  only ever sees its own turns. Plain Kotlin for the JVM tests. */
class AiSessionBook {
    class Turn(val user: Boolean, val text: String)
    class Session(val system: String) { val turns = ArrayList<Turn>() }

    private val map = LinkedHashMap<String, Session>()

    @Synchronized fun open(id: String, system: String) { map[id] = Session(system) }
    @Synchronized fun close(id: String) { map.remove(id) }
    @Synchronized fun has(id: String) = map.containsKey(id)
    @Synchronized fun system(id: String): String = map[id]?.system ?: error("no session $id")
    /** The turns so far (a copy). */
    @Synchronized fun history(id: String): List<Turn> = map[id]?.turns?.toList() ?: error("no session $id")
    @Synchronized fun add(id: String, user: Boolean, text: String) { (map[id] ?: error("no session $id")).turns.add(Turn(user, text)) }
    @Synchronized fun ids(): List<String> = map.keys.toList()
    /** Characters held for [id] (the context a swap must rebuild). */
    @Synchronized fun chars(id: String): Int = map[id]?.let { s -> s.system.length + s.turns.sumOf { it.text.length } } ?: 0
}
