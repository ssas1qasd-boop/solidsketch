package com.solidsketchapp.app.ai

import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File

/** Spot check 2026-12-04: each factory family's drawing loads its own recipe skill and no other recipe; the bolt (it has
 *  hexBolt / hexNut) loads none. The request is what the chat sends: AiDrawing.request over the drawing's text. */
class AiRecipeChoiceTest {
    private val root = File(System.getProperty("ss.root") ?: "..")
    private val skills = AiSkills.fromDir(File(root, "app/src/debug/assets/ai/skills"))
    private val want = mapOf("plate" to "recipe-plate", "flange" to "recipe-flange", "stepped_shaft" to "recipe-stepped-shaft",
        "bushing" to "recipe-bushing", "l_bracket" to "recipe-l-bracket", "crank_shaft" to "recipe-crank-shaft", "bolt_nut" to null)

    @Test fun eachFamilyLoadsItsRecipe() {
        val bad = ArrayList<String>()
        for ((fam, recipe) in want) for (n in 0 until 30) {
            val s = AiFactory.sample(fam, n)
            val text = (listOf(s.title) + s.notes + listOf("Parts list") + s.parts).joinToString("\n")
            val req = AiDrawing.request("Model the part in the attached drawing.", text)
            val c = AiSkills.choose(skills, req, listOf("application/pdf", "image/jpeg"), AiAgent.skillsBudget(8192))
            val recipes = c.skills.map { it.name }.filter { it.startsWith("recipe-") }
            if (recipes != listOfNotNull(recipe)) bad += "$fam $n: ${c.note}"
        }
        assertEquals(bad.take(5).joinToString("\n"), 0, bad.size)
    }
}
