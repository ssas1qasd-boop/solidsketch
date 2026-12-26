package com.solidsketchapp.app.ai

import com.solidsketchapp.app.SsMove
import com.solidsketchapp.app.SsNative
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt

/** docs/SCENE-TOOLS.md as model tools (owner 2026-12-26): the same native calls the finger tools make, from numbers. */
object AiScene {
    private const val CELLS = 110.0  // SceneTool.CELLS: the longer side of a mountain's ground

    private fun ok(h: Long, what: String): Long { if (h == 0L) error("$what failed: ${SsNative.lastError()}"); return h }

    fun make(c: AiAgent.Call): Triple<Long, String, String>? = when (c) {
        is AiAgent.Call.FieldLine -> Triple(ok(SsMove.fieldLine(c.points, c.thickness / 2, c.threads, c.spread, DoubleArray(0),
            if (c.arrow) doubleArrayOf(0.5) else DoubleArray(0)), "field line"), "Field line",
            "${c.points.size / 3} points, thickness ${AiCommands.f(c.thickness)} mm")
        else -> null
    }

    fun changedBody(c: AiAgent.Call): String = when (c) {
        is AiAgent.Call.Smooth -> c.body; is AiAgent.Call.Groove -> c.body; is AiAgent.Call.RingGroove -> c.body
        is AiAgent.Call.Opening -> c.body; is AiAgent.Call.Mountain -> c.body
        else -> error("not a changing call")
    }

    /** [m] (kept) changed: a new mesh and what was done. */
    fun change(c: AiAgent.Call, m: Long): Pair<Long, String>? = when (c) {
        is AiAgent.Call.Smooth -> ok(SsMove.smooth(m, c.amount, c.level), "smooth") to "smoothed ${(c.amount * 100).roundToInt()} %"
        is AiAgent.Call.Groove -> ok(SsMove.groove(m, c.path, c.closed, c.width), "groove") to "groove ${AiCommands.f(c.width)} mm wide"
        is AiAgent.Call.RingGroove -> {
            val n = DoubleArray(3) { if ("xyz"[it] == c.axis) 1.0 else 0.0 }
            ok(SsMove.ringGroove(m, n, c.at, c.width), "ring groove") to "groove round it at ${c.axis} = ${AiCommands.f(c.at)}"
        }
        is AiAgent.Call.Opening -> ok(SsMove.opening(m, c.outline, c.depth, c.slope), "opening") to
            (if (c.depth > 0) "opening sunk ${AiCommands.f(c.depth)} mm" else "pad raised ${AiCommands.f(-c.depth)} mm")
        is AiAgent.Call.Mountain -> mountain(c, m) to "mountain on its top face"
        else -> null
    }

    private fun mountain(c: AiAgent.Call.Mountain, m: Long): Long {
        val b = SsMove.bounds(m) ?: error("the body has no bounds")
        val u = b[3] - b[0]; val v = b[4] - b[1]; val thick = b[5] - b[2]
        if (abs(abs(SsNative.volume(m)) - u * v * thick) > 1e-3 * u * v * thick) error("a mountain needs a plain box as its ground")
        val n = c.ridge.size / 3
        val pts = DoubleArray(n * 3) { i -> if (i % 3 == 2) b[5] + c.ridge[i] else c.ridge[i] }
        for (i in 0 until n) if (c.ridge[3 * i + 2] < 0) error("a ridge height must be 0 or more")
        val cells = CELLS / max(u, v)
        val frame = doubleArrayOf(b[0], b[1], b[5], u, 0.0, 0.0, 0.0, v, 0.0)
        return ok(SsMove.terrain(frame, (u * cells).roundToInt().coerceAtLeast(4), (v * cells).roundToInt().coerceAtLeast(4), thick,
            pts, intArrayOf(n), doubleArrayOf(c.width), c.rough, 7), "mountain")
    }
}
