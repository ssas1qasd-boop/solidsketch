package com.solidsketchapp.app.ai

import org.json.JSONArray
import org.json.JSONObject

/** Owner 2026-12-06 11:45 Cairo (#2): the debug score screen's metrics, the same as tools/train/metrics.py (test:
 *  AiScoreTest = test_metrics.py's cases). valid: parses as the kind's line; tool: valid and the same tool; ids: right tool and
 *  every non-number leaf the same; nums: every number within 0.01, none missing or extra; exact: same JSON (Python's
 *  json.loads ==, where true == 1) times ids times nums. howto has no tool / ids / nums (null). Strict JSON (as Python). */
object AiScore {
    const val TOL = 0.01
    class Check(val valid: Int, val tool: Int?, val ids: Int?, val nums: Int?, val exact: Int)
    class Row(val kind: String, val sample: String, val got: String, val want: String, val seconds: Double)
    private object JNull

    // ---- strict JSON (objects keep their keys; numbers as Double) ----
    private class P(val s: String) {
        var i = 0
        fun ws() { while (i < s.length && s[i] in " \t\n\r") i++ }
        fun value(): Any {
            ws(); if (i >= s.length) error("end")
            return when (val c = s[i]) {
                '{' -> { i++; val m = LinkedHashMap<String, Any>(); ws()
                    if (s.getOrNull(i) == '}') { i++; return m }
                    while (true) { ws(); if (s.getOrNull(i) != '"') error("key"); val k = str(); ws(); if (s.getOrNull(i) != ':') error(":"); i++
                        m[k] = value(); ws(); when (s.getOrNull(i)) {
                            ',' -> i++
                            '}' -> { i++; return m }
                            else -> error(",")
                        } } }
                '[' -> { i++; val l = ArrayList<Any>(); ws()
                    if (s.getOrNull(i) == ']') { i++; return l }
                    while (true) { l.add(value()); ws(); when (s.getOrNull(i)) {
                            ',' -> i++
                            ']' -> { i++; return l }
                            else -> error(",")
                        } } }
                '"' -> str()
                't' -> lit("true", true)
                'f' -> lit("false", false)
                'n' -> lit("null", JNull)
                else -> if (c == '-' || c.isDigit()) num() else error("char $c")
            }
        }
        fun lit(w: String, v: Any): Any { if (!s.startsWith(w, i)) error(w); i += w.length; return v }
        fun num(): Double {
            val m = Regex("-?(0|[1-9][0-9]*)(\\.[0-9]+)?([eE][+-]?[0-9]+)?").matchAt(s, i) ?: error("number")
            i += m.value.length; return m.value.toDouble()
        }
        fun str(): String {
            val b = StringBuilder(); i++
            while (true) {
                if (i >= s.length) error("string")
                val c = s[i++]
                when {
                    c == '"' -> return b.toString()
                    c == '\\' -> { val e = s.getOrNull(i++) ?: error("esc"); when (e) {
                        '"', '\\', '/' -> b.append(e)
                        'b' -> b.append('\b')
                        'f' -> b.append('\u000c')
                        'n' -> b.append('\n')
                        'r' -> b.append('\r')
                        't' -> b.append('\t')
                        'u' -> { b.append(s.substring(i, i + 4).toInt(16).toChar()); i += 4 }
                        else -> error("esc") } }
                    c < ' ' -> error("control")
                    else -> b.append(c)
                }
            }
        }
    }

    fun parse(s: String): Any? = try { val p = P(s); val v = p.value(); p.ws(); if (p.i != s.length) null else v } catch (e: Exception) { null }

    private fun num(v: Any?): Double? = when (v) { is Double -> v; true -> 1.0; false -> 0.0; else -> null }
    /** Python ==: true == 1, 1 == 1.0, dicts by keys, lists by order. */
    private fun eq(a: Any?, b: Any?): Boolean = when {
        a is Map<*, *> && b is Map<*, *> -> a.keys == b.keys && a.keys.all { eq(a[it], b[it]) }
        a is List<*> && b is List<*> -> a.size == b.size && a.indices.all { eq(a[it], b[it]) }
        (a is Double || a is Boolean) && (b is Double || b is Boolean) -> num(a) == num(b)
        else -> a == b
    }

    private fun shape(kind: String, s: String): Map<*, *>? {
        val o = parse(s) as? Map<*, *> ?: return null
        return when (kind) {
            "howto" -> o.takeIf { it["answer"] is String }
            "task" -> o.takeIf { it["tool"] is String }
            else -> o.takeIf { it["name"] is String && (it["call"] as? Map<*, *>)?.get("tool") is String }
        }
    }

    private fun leaves(x: Any?, path: List<Any> = emptyList(), out: MutableMap<List<Any>, Any?> = LinkedHashMap()): Map<List<Any>, Any?> {
        when (x) {
            is Map<*, *> -> for ((k, v) in x) leaves(v, path + (k as Any), out)
            is List<*> -> for ((i, v) in x.withIndex()) leaves(v, path + i, out)
            else -> out[path] = x
        }
        return out
    }

    fun check(kindFull: String, got: String, want: String): Check {
        val k = kindFull.substringBefore(':')
        val g = shape(k, got); val w = shape(k, want)
        val pg = parse(got); val pw = parse(want)
        val exact = if (pg != null && pw != null) (if (eq(pg, pw)) 1 else 0) else if (got.trim() == want.trim()) 1 else 0
        if (k == "howto") return Check(if (g != null) 1 else 0, null, null, null, exact)
        if (g == null || w == null) return Check(0, 0, 0, 0, exact)
        fun tool(o: Map<*, *>) = if (k == "task") o["tool"] else (o["call"] as Map<*, *>)["tool"]
        val lg = leaves(g); val lw = leaves(w)
        val idg = lg.filterValues { it !is Double }; val idw = lw.filterValues { it !is Double }
        val ng = lg.filterValues { it is Double }; val nw = lw.filterValues { it is Double }
        val rightTool = if (tool(g) == tool(w)) 1 else 0
        val ids = if (rightTool == 1 && idg.keys == idw.keys && idg.keys.all { idg[it] == idw[it] }) 1 else 0
        val nums = if (ng.keys == nw.keys && nw.keys.all { Math.abs((ng[it] as Double) - (nw[it] as Double)) <= TOL }) 1 else 0
        return Check(1, rightTool, ids, nums, exact * ids * nums)
    }

    /** {kind: {n, valid, tool, ids, nums, exact}} (null where the kind has no such metric). */
    fun table(rows: List<Triple<String, String, String>>): Map<String, Map<String, Int?>> {
        val out = LinkedHashMap<String, LinkedHashMap<String, Int?>>()
        for ((kind, got, want) in rows) {
            val k = kind.substringBefore(':'); val c = check(k, got, want)
            val m = mapOf("valid" to c.valid, "tool" to c.tool, "ids" to c.ids, "nums" to c.nums, "exact" to c.exact)
            val t = out.getOrPut(k) { LinkedHashMap<String, Int?>().apply { put("n", 0); for ((n, v) in m) put(n, if (v == null) null else 0) } }
            t["n"] = t["n"]!! + 1
            for ((n, v) in m) if (v != null) t[n] = (t[n] ?: 0) + v
        }
        return out
    }

    /** score-export.json of the phone run. */
    fun export(rows: List<Row>, backend: String, tps: Double, model: String): String {
        val t = table(rows.map { Triple(it.kind, it.got, it.want) })
        val byKind = JSONObject()
        for ((k, m) in t) byKind.put(k, JSONObject().apply { for ((n, v) in m) put(n, v ?: JSONObject.NULL) })
        return JSONObject().apply {
            put("n", rows.size); put("exact", rows.count { check(it.kind, it.got, it.want).exact == 1 })
            put("backend", backend); put("tokens_per_s", tps); put("model", model); put("by_kind", byKind)
            put("rows", JSONArray().apply { for (r in rows) put(JSONObject().apply {
                put("kind", r.kind); put("sample", r.sample); put("got", r.got); put("want", r.want); put("seconds", r.seconds)
                put("exact", check(r.kind, r.got, r.want).exact) }) })
        }.toString(1)
    }
}
