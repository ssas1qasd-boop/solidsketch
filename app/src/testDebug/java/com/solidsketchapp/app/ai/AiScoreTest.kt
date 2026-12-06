package com.solidsketchapp.app.ai

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Owner 2026-12-06 11:45 Cairo (#2): the debug score screen scores like tools/train/metrics.py (the same cases as
 *  tools/train/tests/test_metrics.py): valid / tool / ids / numbers ±0.01 / exact, per kind. */
class AiScoreTest {
    private val bolt = """{"name":"hex bolt","call":{"tool":"hexBolt","d":8,"pitch":1.25,"L":60,"x":0,"y":0,"z":0}}"""
    private val cut = """{"tool":"combine","op":"subtract","target":"Box 1","with":"Cylinder 2"}"""
    private val how = """{"answer":"1. Tap Circle."}"""
    private val cases = listOf(
        Triple("right", bolt, bolt) to listOf(1, 1, 1, 1, 1),
        Triple("right", bolt.replace("\"L\":60", "\"L\":60.004"), bolt) to listOf(1, 1, 1, 1, 0),
        Triple("right", bolt.replace("\"L\":60", "\"L\":61"), bolt) to listOf(1, 1, 1, 0, 0),
        Triple("right", bolt.replace("hex bolt", "bolt"), bolt) to listOf(1, 1, 0, 1, 0),
        Triple("right", bolt.replace("hexBolt", "hexNut"), bolt) to listOf(1, 0, 0, 1, 0),
        Triple("right", bolt.replace(",\"z\":0", ""), bolt) to listOf(1, 1, 1, 0, 0),
        Triple("fix", "```json\n$bolt\n```", bolt) to listOf(0, 0, 0, 0, 0),
        Triple("right", """{"tool":"hexBolt","d":8}""", bolt) to listOf(0, 0, 0, 0, 0),
        Triple("task", cut, cut) to listOf(1, 1, 1, 1, 1),
        Triple("task", cut.replace("Cylinder 2", "Cylinder 3"), cut) to listOf(1, 1, 0, 1, 0),
        Triple("task", cut.replace("subtract", "union"), cut) to listOf(1, 1, 0, 1, 0),
        Triple("task", "not json", cut) to listOf(0, 0, 0, 0, 0),
        Triple("task", """{"tool":"createBox","w":1,"d":2,"h":true}""", """{"tool":"createBox","w":1,"d":2,"h":1}""") to listOf(1, 1, 0, 0, 0),
        Triple("howto", how, how) to listOf(1, null, null, null, 1),
        Triple("howto", """{"answer":"Tap Line."}""", how) to listOf(1, null, null, null, 0),
        Triple("howto", "Tap Circle.", how) to listOf(0, null, null, null, 0),
    )

    @Test fun sameAsMetricsPy() {
        for ((c, exp) in cases) {
            val r = AiScore.check(c.first, c.second, c.third)
            assertEquals("${c.first} ${c.second}", exp, listOf(r.valid, r.tool, r.ids, r.nums, r.exact))
        }
    }

    @Test fun kindSuffixAndTable() {
        assertEquals(1, AiScore.check("fix:unknown part", bolt, bolt).exact)
        val t = AiScore.table(cases.map { it.first })
        assertEquals(mapOf("n" to 7, "valid" to 6, "tool" to 5, "ids" to 4, "nums" to 4, "exact" to 1), t["right"])
        assertNull(t["howto"]!!["tool"]); assertEquals(2, t["howto"]!!["valid"])
    }

    @Test fun strictJson() {
        assertEquals(0, AiScore.check("task", "{tool:'createBox'}", cut).valid)   // org.json would take it; Python does not
        assertEquals(1, AiScore.check("task", " $cut \n", cut).exact)
    }

    @Test fun exportJson() {
        val rows = listOf(AiScore.Row("task", "s1", cut, cut, 1.5), AiScore.Row("howto", "s2", "x", how, 2.0))
        val j = JSONObject(AiScore.export(rows, "NPU", 12.5, "model.litertlm"))
        assertEquals(2, j.getInt("n")); assertEquals(1, j.getInt("exact")); assertEquals("NPU", j.getString("backend"))
        assertEquals(12.5, j.getDouble("tokens_per_s"), 0.0)
        assertEquals(1, j.getJSONObject("by_kind").getJSONObject("task").getInt("exact"))
        assertEquals(cut, j.getJSONArray("rows").getJSONObject(0).getString("got"))
    }
}
