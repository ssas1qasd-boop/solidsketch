package com.solidsketchapp.app.sky

import com.solidsketchapp.app.Extruder
import com.solidsketchapp.app.SsMove
import com.solidsketchapp.app.SsNative
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.Locale

/**
 * M10 K2 emulator checks (debug builds, `sky ...` test commands): the video 04 Twist gesture with two real fingers, and
 * the K2 report's model test (20 mixed Sky and normal steps undone and redone, an early Sky op changed after a later
 * fillet, save and reload compared).
 */
class SkyTests(private val c: SkyController, private val h: Host) {
    interface Host {
        val twist: SkyTwistTool.Host
        fun undo(): Boolean
        fun redo(): Boolean
        /** A normal SolidSketch edit: the body gets a new base (its Sky ops carried, MAPPING section 2). */
        fun normalEdit(old: Extruder.Body, nb: Extruder.Body)
        /** A new body (one step). */
        fun add(mesh: Long, name: String): Extruder.Body
        fun save(name: String, done: () -> Unit)
        fun open(name: String, done: () -> Unit)
        fun emptyAt(x: Double, y: Double): Boolean
        fun density(): Double
    }

    private fun f3(x: Double) = String.format(Locale.US, "%.3f", x)

    /** Base and shown volume and triangles, and the ops: what must come back the same after undo / redo / reload. */
    /** Owner 2026-12-01 bug 3: a Sky body draws its shown mesh (not the base) when its ops evaluate. */
    fun drawsShown(b: Extruder.Body): Boolean = b.sky.isEmpty() || (SkyCache.with(b.mesh, b.sky) { SsNative.triangleCount(it.shown) } ?: -1) == b.tris.size / 18
    fun signature(b: Extruder.Body): String {
        val shown = if (b.sky.isEmpty()) b.mesh to true else (SkyCache.with(b.mesh, b.sky) { it.shown to true } ?: (0L to false))
        val sv = if (shown.second && shown.first != 0L) SsNative.volume(shown.first) else Double.NaN
        val st = if (shown.second && shown.first != 0L) SsNative.triangleCount(shown.first) else -1
        return "base ${f3(SsNative.volume(b.mesh))}/${SsNative.triangleCount(b.mesh)} shown ${f3(sv)}/$st drawn ${b.tris.size / 18} ops ${b.sky.joinToString(";") { "${it.name} ${f3(it.region[0])} ${f3(it.p[0])}" }}"
    }

    /** Overlays (item 3, marker C): one finger held still on [b] at [s] of its axis for [ms], then lifted. */
    fun holdGesture(b: Extruder.Body, s: Double, ms: Long, files: File, done: (Boolean, String) -> Unit) {
        val f = SsSky.frameDir(b.mesh, c.twist.axisDir(b)) ?: return done(false, "no frame")
        val p = h.twist.project(DoubleArray(3) { f[it] + s * f[12] * f[3 + it] }) ?: return done(false, "behind the camera")
        val ev = JSONArray()
        ev.put(JSONObject().put("t", 0).put("type", "down").put("id", 1).put("x", p[0]).put("y", p[1]))
        ev.put(JSONObject().put("t", ms).put("type", "up").put("id", 1).put("x", p[0]).put("y", p[1]))
        val file = File(files, "sky-hold.json")
        file.writeText(JSONObject().put("w", c.viewW()).put("h", c.viewH()).put("events", ev).toString())
        c.replay(file) { done(true, "held at ${"%.2f".format(s)} for $ms ms") }
    }

    /** The video 04 gesture on the last body: hold at 0.3 of its axis, then circles around the top end ([turns]; minus =
     *  the other way) with a second finger that starts on empty space. [done]: ok and what happened. */
    fun twistGesture(b: Extruder.Body, turns: Double, files: File, done: (Boolean, String) -> Unit, holdUpMs: Long = 300, onTop: Boolean = false) {
        val f = SsSky.frameDir(b.mesh, c.twist.axisDir(b)) ?: return done(false, "no frame")
        fun axisPt(s: Double) = DoubleArray(3) { f[it] + s * f[12] * f[3 + it] }
        val p = h.twist.project(axisPt(0.3)) ?: return done(false, "hold point behind the camera")
        val top = h.twist.project(axisPt(1.0)) ?: return done(false, "top behind the camera")
        // the circle must start on empty space (run k2: 75 dp started on the column itself, so it became a second hold)
        // and stay small: the HTML reads a first stroke as a Twist only if it turns 0.5 rad within 90 dp (run 46403152784:
        // a 275 dp circle round a big body read as Follow path, as the HTML would), so try every side of the top first
        var r = 75.0; var a0 = 0.0
        search@ while (r < 400) {
            for (s0 in doubleArrayOf(0.0, -Math.PI / 2, Math.PI, Math.PI / 2))
                if (h.emptyAt(top[0] + r * kotlin.math.cos(s0), top[1] + r * kotlin.math.sin(s0))) { a0 = s0; break@search }
            r += 25
        }
        // bug 3 (rec2): the circling finger starts on the body's top face (the K3 path, HTML topPend) after the hold was
        // still for 0.65 s (a body in contact: Push to cut waits 0.45 s)
        if (onTop) { r = 0.55 * c.shape.bodyPx(b) / 2; a0 = 0.0 }
        val hold = c.twist.holdAt(p[0], p[1])
        val n = (48 * kotlin.math.abs(turns)).toInt().coerceAtLeast(2)
        val ev = JSONArray()
        fun e(t: Long, type: String, id: Int, x: Double, y: Double) = ev.put(JSONObject().put("t", t).put("type", type).put("id", id).put("x", x).put("y", y))
        e(0, "down", 1, p[0], p[1])
        var t = if (onTop) 300L else 500L  // onTop: the second finger within the 0.45 s Push-to-cut wait (in rec2 the Twist did start)
        for (k in 0..n) { val a = a0 + 2 * Math.PI * turns * k / n; e(t, if (k == 0) "down" else "move", 2, top[0] + r * kotlin.math.cos(a), top[1] + r * kotlin.math.sin(a)); t += 18 }
        e(t, "up", 2, 0.0, 0.0); e(t + holdUpMs, "up", 1, 0.0, 0.0)  // bug 3 (rec2): the hold finger can lift after the result is shown
        val d = h.density()
        val file = File(files, "sky-twist.json")
        file.writeText(JSONObject().put("w", c.viewW()).put("h", c.viewH()).put("events", ev).toString())
        c.replay(file) { flashes ->
            c.view().postDelayed({  // the checked eval on release runs on the worker
                val nb = h.twist.bodies().firstOrNull { it.id == b.id }
                val tw = nb?.sky?.firstOrNull { it.type == SkyOp.TWIST }
                done(tw != null, "hold=${hold?.let { f3(it.s) }} circle r=${r.toInt()} dp · flashes=$flashes · twist t0=${tw?.region?.get(0)?.let(::f3)} " +
                    "th=${tw?.p?.get(0)?.let { f3(it * 180 / Math.PI) }} deg · ${nb?.let(::signature)} · density ${f3(d)}")
            }, 1500)
        }
    }

    /**
     * The K2 model test on a new column: 20 mixed steps (Sky twists and normal edits: notches cut into the base and a
     * fillet), the signature after each; 19 undos must give them back in reverse, 19 redos forward; then the first Sky op
     * changed after the later fillet (shown = eval(base after the fillet, new op)), then save, reload, compare.
     */
    fun stress(files: File, done: (Boolean, String) -> Unit) {
        val log = StringBuilder()
        var ok = true
        fun check(cond: Boolean, what: String) { if (!cond) { ok = false; log.append("FAIL ").append(what).append("; ") } }
        var b = h.add(SsNative.box(300.0, 0.0, 0.0, 12.0, 12.0, 36.0), "Sky test")
        val sig = ArrayList<String>()
        sig.add(signature(b))
        val axis = SsSky.frameDir(b.mesh, doubleArrayOf(0.0, 0.0, 1.0))!!
        fun cur() = h.twist.bodies().first { it.id == b.id }
        fun sky(th: Double) {
            b = cur()
            val op = (b.sky.firstOrNull() ?: SkyOp(SkyOp.TWIST, axis).withRegion(0, 0.2).withRegion(1, 1.0)).withP(0, th)
            check(SkyCache.get(b.mesh, listOf(op)) != null, "twist ${f3(th)} evaluates")
            h.twist.record("Sky: Twist")
            h.twist.show(b.withSky(listOf(op)))
        }
        fun notch(z: Double) {
            b = cur()
            val cut = SsNative.box(306.0, -1.0, z, 8.0, 3.0, 2.0)
            val m = SsNative.booleanOp(b.mesh, cut, SsNative.SUBTRACT)
            SsNative.free(cut)
            check(m != 0L, "notch at $z")
            if (m != 0L) h.normalEdit(b, Extruder.Body(b.id, b.name, b.color, m))
        }
        fun fillet() {
            b = cur()
            val k = b.chains.indices.firstOrNull { b.chains[it][2] == 0.0 } ?: 0
            val r = SsMove.filletEdges(b.mesh, intArrayOf(k), false, 1.0, 0.0, 0.0, 0.0, false)
            check(r[0] != 0L, "fillet")
            if (r[0] != 0L) h.normalEdit(b, Extruder.Body(b.id, b.name, b.color, r[0]))
        }
        val steps = listOf<() -> Unit>({ sky(0.5) }, { notch(4.0) }, { sky(1.0) }, { fillet() }, { sky(-0.8) }, { notch(10.0) }, { sky(1.6) },
            { notch(16.0) }, { sky(0.3) }, { notch(22.0) }, { sky(2.2) }, { notch(28.0) }, { sky(-1.2) }, { notch(31.0) }, { sky(0.9) },
            { notch(7.0) }, { sky(1.4) }, { notch(13.0) }, { sky(-0.4) })
        for (s in steps) { s(); sig.add(signature(cur())) }  // the box + 19 steps = 20 states
        for (i in sig.size - 2 downTo 0) { check(h.undo(), "undo $i"); check(signature(cur()) == sig[i], "undo to state $i: ${signature(cur())} vs ${sig[i]}") }
        for (i in 1 until sig.size) { check(h.redo(), "redo $i"); check(signature(cur()) == sig[i], "redo to state $i") }
        // the early Sky op (made at step 1) changed after the later fillet (step 4): shown = eval(base now, new op)
        val before = cur()
        sky(3.0)
        val after = cur()
        check(after.mesh == before.mesh, "a Sky change keeps the base")
        val fresh = SsSky.eval(after.mesh, SkyOp.pack(after.sky), false, SkyCache.TOL)
        val sv = SkyCache.with(after.mesh, after.sky) { SsNative.volume(it.shown) } ?: Double.NaN
        check(fresh != 0L && kotlin.math.abs(SsNative.volume(fresh) - sv) < 1e-9, "shown = eval(base after the fillet, changed op)")
        if (fresh != 0L) SsNative.free(fresh)
        val want = signature(after)
        log.append("20 states, undo 19 + redo 19 checked; early op changed: ").append(want).append("; ")
        h.save("sky-stress.ss") {
            h.open("sky-stress.ss") {
                val back = h.twist.bodies().firstOrNull { it.name == "Sky test" }
                // the base comes back through the .ss reader's clean-up (same shape, maybe other triangles): volumes and ops
                val sb = back?.let { x -> SkyCache.with(x.mesh, x.sky) { SsNative.volume(it.shown) } }
                check(back != null && back.sky.size == after.sky.size && back.sky.indices.all { back.sky[it].same(after.sky[it]) },
                    "reload keeps the ops")
                check(back != null && kotlin.math.abs(SsNative.volume(back.mesh) - SsNative.volume(after.mesh)) < 1e-6 * SsNative.volume(after.mesh), "reload keeps the base")
                check(sb != null && kotlin.math.abs(sb - sv) < 1e-4 * sv, "reload keeps the shown body: ${sb?.let(::f3)} vs ${f3(sv)}")
                done(ok, log.toString() + "reloaded: ${back?.let(::signature)}")
            }
        }
    }
}
