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

    /** Room for commands (2,001) + drawing-reading (962) + the biggest recipe (1,348): this test is about WHICH recipe loads, not the
     *  window. The real windows (2026-12-08, tokens at 0.55 per ASCII character): 8192 leaves skillsBudget = ~3,100, enough for
     *  commands + drawing-reading but not for a recipe on top; 4096 leaves ~0. */
    private val RECIPE_ROOM = 9000

    @Test fun eachFamilyLoadsItsRecipe() {
        val bad = ArrayList<String>()
        for ((fam, recipe) in want) for (n in 0 until 30) {
            val s = AiFactory.sample(fam, n)
            val text = (listOf(s.title) + s.notes + listOf("Parts list") + s.parts).joinToString("\n")
            val req = AiDrawing.request("Model the part in the attached drawing.", text)
            val c = AiSkills.choose(skills, req, listOf("application/pdf", "image/jpeg"), RECIPE_ROOM)
            val recipes = c.skills.map { it.name }.filter { it.startsWith("recipe-") }
            if (recipes != listOfNotNull(recipe)) bad += "$fam $n: ${c.note}"
        }
        assertEquals(bad.take(5).joinToString("\n"), 0, bad.size)
    }

    /** A DeepCAD sheet (numbered sketches + extrudes) loads recipe-sketch-extrude and no family recipe. */
    @Test fun deepcadLoadsTheSketchRecipe() {
        val text = "DeepCAD model 0023-00239323\n1. Sketch 1 on the plane through (0, 0, 0), x axis u (1, 0, 0), y axis v (0, 0, 1), normal (0, -1, 0): " +
            "outline: line (10, -15) to (10, 15), arc (10, 15) to (-10, 15), centre (0, 15), sweep 180°; circle centre (0, -15) r 2 (Ø4).\n" +
            "   Extrude 0 to 3 along the normal: new body.\nOne body. Source: DeepCAD (MIT), public Onshape model 0023-00239323.\nParts list\nPart 0023-00239323: 1 sketch extrude"
        val req = AiDrawing.request("Model the part in the attached drawing.", text)
        val c = AiSkills.choose(skills, req, listOf("application/pdf"), RECIPE_ROOM)
        assertEquals(c.note, listOf("recipe-sketch-extrude"), c.skills.map { it.name }.filter { it.startsWith("recipe-") })
    }
}
