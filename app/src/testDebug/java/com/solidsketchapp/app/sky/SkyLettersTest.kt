package com.solidsketchapp.app.sky

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File

/**
 * M10 K1: the native recogniser gives the HTML prototype's answer on every golden case (tests/sky/golden/letters.json,
 * made by tools/sky-golden/g_letters.py from __ink.recognise): 26 letters x 20 noisy tries (t_rec.py's set) + 200 scribbles.
 */
class SkyLettersTest {
    private fun strokes(a: JSONArray) = List(a.length()) { i ->
        val st = a.getJSONArray(i); List(st.length()) { j -> st.getJSONArray(j).let { doubleArrayOf(it.getDouble(0), it.getDouble(1)) } }
    }

    @Test fun sameAnswerAsTheHtml() {
        val f = listOf(File("../tests/sky/golden/letters.json"), File("tests/sky/golden/letters.json")).first { it.exists() }
        val cases = JSONObject(f.readText()).getJSONArray("cases")
        val bad = mutableListOf<String>()
        val perLetter = sortedMapOf<String, Int>()
        for (i in 0 until cases.length()) {
            val c = cases.getJSONObject(i)
            val html = if (c.isNull("html")) null else c.getString("html")
            val want = if (c.isNull("want")) null else c.getString("want")
            val got = SkyLetters.recognise(strokes(c.getJSONArray("strokes")))
            if (got != html) bad.add("case $i want=$want html=$html native=$got")
            if (want != null && got == want) perLetter[want] = (perLetter[want] ?: 0) + 1
        }
        println("SKY letters native: " + perLetter.entries.joinToString(" ") { "${it.key}=${it.value}/20" })
        assertEquals("differs from the HTML:\n" + bad.take(20).joinToString("\n"), 0, bad.size)
        for (k in SkyLetters.NAMES.keys) if (k != "X") assertEquals("letter $k", 20, perLetter[k] ?: 0)
    }
}
