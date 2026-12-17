package com.solidsketchapp.app.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** docs/ai/IN-APP-AGENTS.md: the team's planner split (dictionary + team phrases, model JSON), opt-in and chat controls. */
class AiTeamPlanTest {
    @Test fun optInOnlyWhenAsked() {
        assertEquals("extrude a 40x20 rectangle 10 mm", AiTeamPlan.optIn("team: extrude a 40x20 rectangle 10 mm"))
        assertEquals("مستطيل 40x20 وطلعه 10", AiTeamPlan.optIn("فريق: مستطيل 40x20 وطلعه 10"))
        assertEquals("اعمل فلانشة", AiTeamPlan.optIn("اشتغل بفريق: اعمل فلانشة"))
        assertEquals("اعمل فلانشة", AiTeamPlan.optIn("قسّم الشغل على عمال: اعمل فلانشة"))
        assertEquals("make a flange", AiTeamPlan.optIn("work as a team: make a flange"))
        // a normal request, however long or with many steps, is never the team (no auto switching)
        assertNull(AiTeamPlan.optIn("extrude a 40x20 rectangle 10 mm, then copy it twice"))
        assertNull(AiTeamPlan.optIn("box 10 x 10 x 10; box 20 x 20 x 20; box 30 x 30 x 30; sphere d 30; cylinder d 10 h 20"))
        assertNull(AiTeamPlan.optIn("3 agents: a plate; three spheres; hollow the cube"))
        assertNull(AiTeamPlan.optIn("the team said hello"))
    }

    @Test fun extrudeThenCopyTwiceSplitsWithoutTheModel() {
        val steps = AiTeamPlan.split("extrude a 40x20 rectangle 10 mm, then copy it twice")!!
        assertEquals(2, steps.size)
        val e = steps[0].ops.single() as AiTeamPlan.Op.Tool
        val c = e.call as AiAgent.Call.SketchExtrude
        assertEquals("new", c.op); assertEquals(0.0, c.from, 1e-9); assertEquals(10.0, c.to, 1e-9)
        assertEquals(800.0 * 10, AiTeamPlan.addedVolume(steps[0].ops)!!, 1e-6)
        assertEquals(1, steps[0].expect!!.bodies)
        val cp = steps[1].ops.single() as AiTeamPlan.Op.Copy
        assertEquals("last", cp.body); assertEquals(2, cp.n); assertEquals('x', cp.axis)
        assertEquals(2, steps[1].expect!!.bodies)
    }

    @Test fun arabicPhrases() {
        val steps = AiTeamPlan.split("مستطيل ٤٠x٢٠ وطلعه ١٠ ثم انسخه ٣ مرات على y")!!
        assertEquals(2, steps.size)
        assertEquals(8000.0, AiTeamPlan.addedVolume(steps[0].ops)!!, 1e-6)
        val cp = steps[1].ops.single() as AiTeamPlan.Op.Copy
        assertEquals(3, cp.n); assertEquals('y', cp.axis)
        assertEquals(2, (AiTeamPlan.phrase("انسخه مرتين") as AiTeamPlan.Op.Copy).n)
        assertEquals(1, (AiTeamPlan.phrase("copy Box 1") as AiTeamPlan.Op.Copy).n)
        assertEquals("last", (AiTeamPlan.phrase("انسخها مرة واحدة") as AiTeamPlan.Op.Copy).body)
        assertEquals(1, (AiTeamPlan.phrase("copy it once") as AiTeamPlan.Op.Copy).n)
        val ar = AiTeamPlan.mixed("اعمل فلانشة قطرها 80 مم وسمكها 10 مم فيها 4 خروم قطر 8 مم على دايرة 60 مم، وبعدين انسخها مرة واحدة")!!
        assertEquals(2, ar.size); assertTrue(ar[0].ops.isEmpty()); assertEquals(1, (ar[1].ops.single() as AiTeamPlan.Op.Copy).n)
        assertEquals("Box 1", (AiTeamPlan.phrase("copy Box 1 3 times gap 5") as AiTeamPlan.Op.Copy).body)
        assertEquals(5.0, (AiTeamPlan.phrase("copy Box 1 3 times gap 5") as AiTeamPlan.Op.Copy).gap, 1e-9)
    }

    @Test fun circleExtrudeAndDictionaryPieces() {
        val steps = AiTeamPlan.split("extrude a circle d 30 by 10; box 40 x 30 x 10 then move last by x 50")!!
        assertEquals(3, steps.size)
        val v = AiTeamPlan.addedVolume(steps[0].ops)!!
        assertEquals(Math.PI * 15 * 15 * 10, v, v * 0.02)
        assertTrue((steps[1].ops.single() as AiTeamPlan.Op.Tool).call is AiAgent.Call.Box)
        assertEquals(0, steps[2].expect!!.bodies)
    }

    @Test fun anythingUnknownMeansTheModelPlans() {
        assertNull(AiTeamPlan.split("make a flange with 6 holes, then loft to a tube and copy it 3 times"))
        assertNull(AiTeamPlan.split("hello"))
    }

    @Test fun mixedPiecesRunExactOnesDirectlyAndTheRestAsModelSteps() {
        val steps = AiTeamPlan.mixed("make a flange with 6 holes, then loft to a tube and copy it 3 times")!!
        assertEquals(listOf("make a flange with 6 holes", "loft to a tube and copy it 3 times"), steps.map { it.text })
        val s2 = AiTeamPlan.mixed("box 30 x 30 x 10, then draw a rose")!!
        assertTrue(s2[0].ops.isNotEmpty()); assertTrue(s2[1].ops.isEmpty())
        assertNull(AiTeamPlan.mixed("make a plate and three more like it"))  // one piece: the liaison's model plans it
    }

    /** Run 47719623858: the worker built an 80 x 80 x 48 "flange" (an extra hub) and the model reviewer only said "missing
     *  parts". The size the step names is checked by code. */
    @Test fun theSizeAStepNamesIsExpected() {
        fun size(t: String) = AiTeamPlan.sizeOf(t)?.toList()
        assertEquals(listOf(80.0, 80.0, 10.0), size("make a flange 80 mm diameter 10 mm thick with 4 holes of 8 mm on a 60 mm circle"))
        assertEquals(listOf(80.0, 80.0, 10.0), size("اعمل فلانشة قطرها 80 مم وسمكها 10 مم فيها 4 خروم قطر 8 مم على دايرة 60 مم"))
        assertEquals(listOf(50.0, 50.0, 12.0), size("a disc d 50 h 12 with 3 holes d 5"))
        assertNull(size("make a flange with 6 holes"))
        assertNull(size("loft to a tube"))
        val st = AiTeamPlan.mixed("make a flange 80 mm diameter 10 mm thick with 4 holes of 8 mm on a 60 mm circle, then copy it once")!!
        assertEquals(listOf(80.0, 80.0, 10.0), st[0].expect!!.size!!.toList())
        assertNull(st[0].expect!!.bodies)
    }

    private fun repoFile(rel: String) = listOf(java.io.File("../$rel"), java.io.File(rel)).first { it.exists() }

    /** Stage 5: the size check must never ask for a wrong size on the training / test requests (null = not checked is safe). */
    @Test fun theSizeCheckNeverAsksForAWrongSizeOnTheStage5Requests() {
        var named = 0
        for (l in repoFile("tools/train/stage5/size_fixture.jsonl").readLines().filter { it.isNotBlank() }) {
            val o = org.json.JSONObject(l); val text = o.getString("text")
            assertEquals("a part request must be one piece (no separator): $text", 1, AiTeamPlan.pieces(text).size)
            val got = AiTeamPlan.sizeOf(text) ?: continue
            named++
            val want = o.getJSONArray("size")
            for (i in 0..2) assertEquals(text, want.getDouble(i), got[i], 0.01)
        }
        assertTrue("only $named requests had a size", named > 100)
    }

    /** Stage 5: the grammar the data builder checks every gold line against is the app's own. */
    // stage 6 (2026-12-17): the app adds unload_skill and the Dec 14 prompt rules, so its grammar and prompt are tools/train/stage6/*
    @Test fun theStage6GrammarIsTheAppsGrammar() {
        assertEquals(AiCommands.REGEX, repoFile("tools/train/stage6/grammar.txt").readText())
        // the worker study uses the coordinator's own tool definitions
        assertEquals(AiAgent.SYSTEM_PROMPT, repoFile("tools/train/stage6/worker_system.txt").readText())
        val per = org.json.JSONObject(repoFile("tools/train/stage6/worker_systems.json").readText())
        for (k in per.keys()) assertEquals(k, AiAgent.systemFor(setOf(k)), per.getString(k))
    }

    @Test fun modelPlanParsedAndChecked() {
        val ans = """{"steps":[{"title":"Flange","do":"make a flange d 80 t 10 with 6 holes d 8"},""" +
            """{"title":"Copy","do":"copy it 3 times","call":{"tool":"copy","body":"last","n":3}},""" +
            """{"title":"Box","do":"a box","call":{"tool":"createBox","w":10,"d":10,"h":10},"expect":{"bodies":1}}]}"""
        val r = AiTeamPlan.parse(ans) as AiTeamPlan.Parsed.Steps
        assertEquals(3, r.steps.size)
        assertTrue(r.steps[0].ops.isEmpty())  // a model step for the worker
        assertEquals(listOf(80.0, 80.0, 10.0), r.steps[0].expect!!.size!!.toList())  // its size is checked by code
        assertEquals(3, (r.steps[1].ops.single() as AiTeamPlan.Op.Copy).n)
        assertTrue((r.steps[2].ops.single() as AiTeamPlan.Op.Tool).call is AiAgent.Call.Box)
        assertTrue(AiTeamPlan.parse("no json") is AiTeamPlan.Parsed.Invalid)
        assertTrue(AiTeamPlan.parse("""{"steps":[]}""") is AiTeamPlan.Parsed.Invalid)
        val many = (1..9).joinToString(",", """{"steps":[""", "]}") { """{"title":"s$it","do":"box 1 x 1 x 1"}""" }
        assertTrue(AiTeamPlan.parse(many) is AiTeamPlan.Parsed.Invalid)
        assertTrue(AiTeamPlan.parse("""{"steps":[{"title":"x","do":"y","call":{"tool":"explode"}}]}""") is AiTeamPlan.Parsed.Invalid)
        // the prompt names the user's language and the step limit
        val p = AiTeamPlan.prompt("اعمل فلانشة", "none")
        assertTrue(p.contains("Arabic")); assertTrue(p.contains("${AiTeamPlan.MAX_STEPS}"))
    }

    @Test fun chatControls() {
        assertEquals(AiTeamPlan.Control.Status, AiTeamPlan.control("فين وصلنا"))
        assertEquals(AiTeamPlan.Control.Status, AiTeamPlan.control("where are we?"))
        assertEquals(AiTeamPlan.Control.Pause, AiTeamPlan.control("pause"))
        assertEquals(AiTeamPlan.Control.Pause, AiTeamPlan.control("استنى"))
        assertEquals(AiTeamPlan.Control.Resume, AiTeamPlan.control("كمل"))
        assertEquals(AiTeamPlan.Control.Cancel, AiTeamPlan.control("الغي"))
        assertEquals(AiTeamPlan.Control.Cancel, AiTeamPlan.control("cancel"))
        assertEquals(AiTeamPlan.Control.Skip, AiTeamPlan.control("skip"))
        assertEquals(AiTeamPlan.Control.Retry, AiTeamPlan.control("حاول تاني"))
        assertEquals(AiTeamPlan.Control.Interval(5), AiTeamPlan.control("تقرير كل 5 دقايق"))
        assertEquals(AiTeamPlan.Control.Interval(15), AiTeamPlan.control("كل ربع ساعة"))
        assertEquals(AiTeamPlan.Control.Interval(10), AiTeamPlan.control("status every 10 minutes"))
        assertEquals(AiTeamPlan.Control.Interval(0), AiTeamPlan.control("stop the reports"))
        assertEquals(AiTeamPlan.Control.Change(3, "copy it 4 times"), AiTeamPlan.control("change step 3: copy it 4 times"))
        assertEquals(AiTeamPlan.Control.Change(2, "انسخه مرتين"), AiTeamPlan.control("غير الخطوة ٢: انسخه مرتين"))
        assertEquals(AiTeamPlan.Control.Add("copy it once"), AiTeamPlan.control("add: copy it once"))
        assertNull(AiTeamPlan.control("box 10 x 10 x 10"))
        assertNotNull(AiTeamPlan.control("status"))
    }
}
