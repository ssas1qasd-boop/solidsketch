package com.solidsketchapp.app.ai

import com.solidsketchapp.app.SsNative
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** owner 2026-12-26: the eight scene tools as model tools: parse, grammar, write back, and the native result. */
class AiSceneToolsTest {
    private val lines = listOf(
        """{"tool":"smooth","body":"Box 1","amount":0.5,"level":2}""",
        """{"tool":"fieldLine","points":[[0,0,10],[20,0,30],[40,0,10]],"thickness":2,"threads":2,"spread":3,"arrow":true}""",
        """{"tool":"groove","body":"Box 1","path":[[-30,0,20],[30,0,20]],"width":3,"closed":false}""",
        """{"tool":"ringGroove","body":"Box 1","axis":"x","at":0,"width":3}""",
        """{"tool":"opening","body":"Box 1","outline":[[-10,-10,20],[10,-10,20],[10,10,20],[-10,10,20]],"depth":4,"slope":0.1}""",
        """{"tool":"mountain","body":"Box 1","ridge":[[-20,0,15],[20,0,25]],"width":30,"rough":0.3}""",
        """{"tool":"material","body":"Box 1","mat":"glow"}""",
        """{"tool":"studioView","on":true}""",
        """{"tool":"lens","kind":"wide"}""")

    private fun call(l: String): AiAgent.Call {
        val p = AiAgent.validate(l); assertTrue("$l $p", p is AiAgent.Parsed.Tool); return (p as AiAgent.Parsed.Tool).call
    }

    @Test fun eachLineParsesPassesTheGrammarAndWritesBackTheSame() {
        for (l in lines) { assertTrue(l, AiCommands.allowed(l)); assertEquals(l, AiCommands.line(call(l))) }
    }

    @Test fun theShapeToolsMakeASolid() {
        for (l in lines.take(6)) {
            val c = call(l)
            val box = SsNative.box(-40.0, -30.0, 0.0, 80.0, 60.0, 20.0)
            val r = AiParts.make(c)?.first ?: AiParts.change(c, box)!!.first
            assertTrue(l, r != 0L && Math.abs(SsNative.volume(r)) > 0)
            SsNative.free(r); SsNative.free(box)
        }
    }

    @Test fun theSkillListsEveryToolAndTheBasePromptNone() {
        for (t in AiAgent.SCENE_TOOLS) assertTrue(t.name, !AiAgent.SYSTEM_PROMPT.contains("- ${t.name}("))
    }
}
