package com.solidsketchapp.app.ai

import java.util.Collections
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/** ⋮ > Developer > Agents benchmark (owner 2026-12-03, debug only): the same request with 1, 4, 8, 16, 32 and 50 agents, all
 *  at once on the one model (each its own sequence, same decode steps). Each agent opens its conversation with the agents'
 *  system prompt and answers [REQUEST] once (the model only; geometry is not timed). Per size: agents that answered,
 *  tokens out, wall time, tokens/s per agent (mean of each agent's tokens / its own time) and in total (all tokens / wall
 *  time), mean time to the first token, the :ai process's memory after the size (java heap, native heap, PSS), the
 *  Hexagon buffers llama.cpp reported (model + KV, from its log), and the device it ran on. */
class AiBench(private val e: Engine) {
    class Turn(val tokens: Int, val ms: Long, val firstMs: Long)
    class Memory(val javaKb: Long, val nativeKb: Long, val pssKb: Long, val device: String, val log: String)
    interface Engine { fun open(id: String, system: String); fun turn(id: String, text: String): Turn; fun close(id: String); fun memory(): Memory }
    class Row(val agents: Int, val ok: Int, val tokens: Int, val wallMs: Long, val perAgentTps: Double, val totalTps: Double, val firstMs: Long,
              val javaMb: Double, val nativeMb: Double, val pssMb: Double, val npuMb: Double?, val device: String, val error: String?)

    fun run(sizes: List<Int>, progress: (String) -> Unit = {}): List<Row> {
        val rows = ArrayList<Row>()
        for ((k, n) in sizes.withIndex()) {
            progress("${k + 1}/${sizes.size}: $n agent${if (n == 1) "" else "s"} at once…")
            val turns = Collections.synchronizedList(ArrayList<Turn>())
            val errors = Collections.synchronizedList(ArrayList<String>())
            val pool = Executors.newFixedThreadPool(n)
            val t0 = System.nanoTime()
            for (i in 1..n) pool.execute {
                val id = "bench$n-$i"
                try { e.open(id, AiAgent.SYSTEM_PROMPT); turns.add(e.turn(id, REQUEST)) }
                catch (t: Throwable) { errors.add(t.message ?: t.toString()) }
                finally { try { e.close(id) } catch (t: Throwable) { } }
            }
            pool.shutdown(); pool.awaitTermination(30, TimeUnit.MINUTES)
            val wall = (System.nanoTime() - t0) / 1_000_000
            val m = try { e.memory() } catch (t: Throwable) { Memory(0, 0, 0, "?", "") }
            val tok = turns.sumOf { it.tokens }
            rows.add(Row(n, turns.size, tok, wall,
                turns.filter { it.ms > 0 }.map { it.tokens * 1000.0 / it.ms }.average().let { if (it.isNaN()) 0.0 else it },
                if (wall > 0) tok * 1000.0 / wall else 0.0,
                if (turns.isEmpty()) 0 else turns.sumOf { it.firstMs } / turns.size,
                m.javaKb / 1024.0, m.nativeKb / 1024.0, m.pssKb / 1024.0, npuMb(m.log), m.device, errors.firstOrNull()))
        }
        progress("done")
        return rows
    }

    companion object {
        const val REQUEST = "Make a box 40 mm wide, 30 mm deep and 20 mm high, then a cylinder 12 mm across and 20 mm high on top of it."
        val SIZES = listOf(1, 4, 8, 16, 32, 50)

        /** The results for a screenshot (monospace). */
        fun table(rows: List<Row>): String = buildString {
            fun f(v: Double, d: Int = 1) = "%.${d}f".format(Locale.US, v)
            val head = listOf("agents", "ok", "tokens", "time s", "tok/s/agent", "tok/s total", "1st tok ms", "java MB", "native MB", "PSS MB", "NPU MB", "device")
            val body = rows.map { r -> listOf("${r.agents}", "${r.ok}", "${r.tokens}", f(r.wallMs / 1000.0), f(r.perAgentTps), f(r.totalTps),
                "${r.firstMs}", f(r.javaMb, 0), f(r.nativeMb, 0), f(r.pssMb, 0), r.npuMb?.let { f(it, 0) } ?: "n/a", r.device) }
            val w = head.indices.map { c -> (body.map { it[c].length } + head[c].length).max() }
            fun line(cells: List<String>) = cells.mapIndexed { c, s -> s.padStart(w[c]) }.joinToString(" ")
            append(line(head)).append('\n').append(w.joinToString(" ") { "-".repeat(it) }).append('\n')
            for (b in body) append(line(b)).append('\n')
            for (r in rows) if (r.error != null) append("${r.agents} agents: ${r.agents - r.ok} failed: ${r.error}\n")
        }

        /** The Hexagon buffers (model weights + KV cache) llama.cpp reported, MB; null when it used none. */
        fun npuMb(log: String): Double? {
            val v = Regex("""\b(HTP\w*)\S*\s+.*?buffer size\s*=\s*([\d.]+)\s*MiB""").findAll(log).map { it.groupValues[2].toDouble() }.toList()
            return if (v.isEmpty()) null else v.sum()
        }
    }
}
