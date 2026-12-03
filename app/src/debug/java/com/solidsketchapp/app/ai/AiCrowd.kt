package com.solidsketchapp.app.ai

import kotlin.math.hypot

/** The UI with up to 50 agents (owner 2026-12-03): markers only for agents on screen, grouped when they overlap; the camera
 *  follows only 1 to 4 working agents (more: it frames the whole work area); the strip's line "N of M agents working". */
object AiCrowd {
    /** Agents [agents] (their numbers) shown as one marker at [x], [y] (dp). */
    class Group(val agents: List<Int>, val x: Float, val y: Float)

    /** [points]: each agent's target on screen (dp), or null when unknown / behind the eye. Off-screen ones get no marker;
     *  a point within [near] of a group's centre joins that group (the centre moves to the mean). */
    fun groups(points: List<Pair<Int, FloatArray?>>, w: Float, h: Float, near: Float = 44f): List<Group> {
        class G(val agents: ArrayList<Int>, var x: Float, var y: Float)
        val gs = ArrayList<G>()
        for ((n, p) in points) {
            if (p == null || p[0] !in 0f..w || p[1] !in 0f..h) continue
            val g = gs.firstOrNull { hypot(it.x - p[0], it.y - p[1]) < near }
            if (g == null) gs.add(G(arrayListOf(n), p[0], p[1]))
            else { val k = g.agents.size; g.agents.add(n); g.x = (g.x * k + p[0]) / (k + 1); g.y = (g.y * k + p[1]) / (k + 1) }
        }
        return gs.map { Group(it.agents, it.x, it.y) }
    }

    /** The label under a marker: a group shows done / total (its badge has the count); a single agent its title, or only its
     *  number when more than 4 markers are on screen (the titles ran into each other, run 47119959137). */
    fun label(agents: List<Int>, done: Int, title: String, groups: Int): String =
        if (agents.size > 1) "$done/${agents.size}" else if (groups > 4) "${agents[0]}" else title

    /** The camera follows the agents' work only when 1 to 4 are working; otherwise it frames the whole work area. */
    fun follow(working: Int) = working in 1..4

    fun line(working: Int, total: Int, arabic: Boolean): String =
        if (arabic) (if (working > 0) "${ar(working)} من ${ar(total)} وكيل شغالين" else "${ar(total)} وكيل خلصوا")
        else if (working > 0) "$working of $total agents working" else "$total agents finished"

    private fun ar(n: Int) = n.toString().map { if (it in '0'..'9') '٠' + (it - '0') else it }.joinToString("")
}
