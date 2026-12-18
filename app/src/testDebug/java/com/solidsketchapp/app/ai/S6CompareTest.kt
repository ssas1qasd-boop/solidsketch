package com.solidsketchapp.app.ai

import org.json.JSONObject
import org.junit.Test
import java.io.File

/** Temporary: does real-token counting change any stage 6 row? Rows can differ only where the question (guide) prompt differs. */
class S6CompareTest {
    @Test fun compare() {
        val root = File(System.getProperty("ss.root") ?: "..")
        val all = AiSkills.fromDir(File(root, "app/src/debug/assets/ai/skills"))
        val ctx = 8192
        fun sys(task: String): String {
            val block = AiSkills.promptBlock(AiSkills.choose(all, task, emptyList(), AiAgent.skillsBudget(ctx)))
            val q = AiAgent.questionSystem(block)?.takeIf { AiTokens.count(it) + AiAgent.RESERVE <= ctx }
            val names = AiSkills.choose(all, task, emptyList(), AiAgent.skillsBudget(ctx)).skills.joinToString(",") { it.name }
            return "q=${q != null} skills=$names fit=" + AiAgent.fitSystem(task, ctx, "", "\nYou are Agent 1 of 1.\n" + AiAgent.skillIndex(all)).kind + "\n" + (q ?: "")
        }
        val ex = StringBuilder(); var n = 0; var diff = 0; var guides = 0; var choiceDiff = 0; var qDiff = 0
        for (line in File(root, "tools/tmp_s6cmp/specs.jsonl").readLines()) {
            if (line.isBlank()) continue
            val s = JSONObject(line); val task = s.getString("task")
            if (AiPlan.wantsAgents(task)) continue
            n++
            val old = AiTokens.withoutTable { sys(task) }
            val new = sys(task)
            if (new.substringAfter("q=").startsWith("true") || old.substringAfter("q=").startsWith("true")) guides++
            if (old.lineSequence().first() != new.lineSequence().first()) choiceDiff++
            if (old.substringAfter("\n") != new.substringAfter("\n") || old.substringBefore(" ") != new.substringBefore(" ")) qDiff++
            if (old != new) { diff++; if (diff <= 15) ex.append("S6DIFF ${s.getString("id")}\n  old ${old.lineSequence().first()}\n  new ${new.lineSequence().first()}\n") }
        }
        org.junit.Assert.fail("S6CMP specs $n, guide prompts $guides, skill-choice lines differ $choiceDiff, lines differ $diff, QUESTION PROMPTS DIFFER $qDiff, budget old ${AiTokens.withoutTable { AiAgent.skillsBudget(ctx) }} new ${AiAgent.skillsBudget(ctx)}\n$ex")
    }
}
