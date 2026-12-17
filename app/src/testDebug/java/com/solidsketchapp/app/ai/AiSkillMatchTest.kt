package com.solidsketchapp.app.ai

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Owner 2026-12-17: the question -> skills link (AiSkillMatch, BM25F + Arabic glossary). Each request must pick the
 *  skill a person would pick; a greeting or a thank-you picks nothing. The cases were written by hand (not taken from
 *  the training or test data), so they check the method, not its score on real questions. */
class AiSkillMatchTest {
    private val root = File(System.getProperty("ss.root") ?: "..")
    private val all = AiSkills.forRequest(AiSkills.fromDir(File(root, "app/src/debug/assets/ai/skills")), emptySet())
    private fun picked(q: String) = AiSkills.choose(all, q, emptyList(), 100_000).skills.map { it.name }

    private val cases = listOf(
        "hello" to null,
        "شكرا" to null,
        "make a flange with 6 bolt holes" to "recipe-flange",
        "ارسم فلانشة فيها 6 خرم" to "recipe-flange",
        "how do I fillet an edge?" to "guide-c1-fillet",
        "ازاي اعمل fillet" to "guide-c1-fillet",
        "read this drawing and model it" to "drawing-reading",
        "how do I export STL?" to "guide-c1-export-step-and-stl",
        "ازاي اصدر STL" to "guide-c1-export-step-and-stl",
        "what can you do" to "guide-c1-what-it-can-do",
        "how do I make a loft" to "guide-c1-loft",
        "plate 100 x 60 x 5 with 4 holes" to "recipe-plate",
        "اعمل لوح 100 في 60 فيه 4 خرم" to "recipe-plate",
        "make an L bracket" to "recipe-l-bracket",
        "اعمل حامل على شكل L" to "recipe-l-bracket",
        "bushing with counterbore" to "recipe-bushing",
        "ازاي اعمل mirror" to "guide-c1-mirror",
        "ازاي اعمل مرآة للجسم" to "guide-c1-mirror",
        "how do I import a dxf?" to "guide-c1-import-dxf",
        "ازاي افتح ملف" to "guide-c1-open-a-model",
        "how do I undo?" to "guide-c1-undo-redo-and-history",
        "اعمل جلبة" to "recipe-bushing",
        "stepped shaft 3 diameters" to "recipe-stepped-shaft",
        "اعمل عمود متدرج" to "recipe-stepped-shaft",
        "ازاي اعمل shell" to "guide-c1-shell",
        "how do I measure a distance?" to "guide-c2-measure",
        "ازاي اقيس المسافة" to "guide-c2-measure",
    )

    @Test fun eachRequestPicksTheRightSkill() {
        val wrong = cases.mapNotNull { (q, want) ->
            val p = picked(q)
            val ok = if (want == null) p.isEmpty() else want in p
            if (ok) null else "$q -> $p (want ${want ?: "nothing"})"
        }
        assertEquals(emptyList<String>(), wrong)
    }

    @Test fun arabicIsNormalisedLikeTheSkills() {
        assertEquals(AiSkillMatch.tokens("فلانشة"), AiSkillMatch.tokens("الفلانشه"))
        assertTrue("flange" in AiSkillMatch.queryTokens("ارسم فلانشة"))
        assertTrue(AiSkillMatch.queryTokens("hello, how are you?").none { it == "how" })
    }
}
