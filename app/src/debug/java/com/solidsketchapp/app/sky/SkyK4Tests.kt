package com.solidsketchapp.app.sky

import com.solidsketchapp.app.Extruder
import com.solidsketchapp.app.SsFaces
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.Locale
import kotlin.math.PI
import kotlin.math.hypot
import kotlin.math.sin

/**
 * M10 K4 (agent B) emulator checks, `sky k4 <what>` (debug builds): the gestures of videos 09 (Round), 10 (Shell),
 * 17 (Hole, Q) and 18 (Emboss, I) replayed as real touches on the last body, as tools/sky-golden/v_box.py drives the
 * HTML (same timings and distances, dp = the prototype's CSS px); `pick` checks that a face only in a slicer result is
 * refused and an outside face still maps to the base; `state` prints the body.
 */
class SkyK4Tests(private val c: SkyController, private val h: SkyTests.Host) {
    private fun f3(x: Double) = String.format(Locale.US, "%.3f", x)
    private fun body(): Extruder.Body? = h.twist.bodies().lastOrNull { !it.hidden }

    private fun sig(b: Extruder.Body?): String {
        if (b == null) return "no body"
        val e = if (b.sky.isEmpty()) null else SkyCache.with(b.mesh, b.sky) { it }
        val vol = com.solidsketchapp.app.SsNative.volume(e?.shown ?: b.mesh)
        val neg = e?.parent?.count { it < 0 } ?: 0
        return "shown vol ${f3(vol)} · ${e?.parent?.size ?: com.solidsketchapp.app.SsNative.triangleCount(b.mesh)} tris ($neg only in the result) · ops " +
            b.sky.joinToString(";") { "${it.name} ${f3(it.p[0])}" }
    }

    fun run(args: List<String>, files: File, done: (Boolean, String) -> Unit) {
        val b = body() ?: return done(false, "no body")
        val f = SsSky.frameDir(b.mesh, c.twist.axisDir(b)) ?: return done(false, "no frame")
        fun P(s: Double) = h.twist.project(DoubleArray(3) { f[it] + s * f[12] * f[3 + it] })!!
        // the body's width on screen at the middle (HTML Wd(): the section's width in px)
        val mid = P(0.5)
        var hx = 0.0
        val tr = b.tris
        var k0 = 0
        while (k0 + 2 < tr.size) { val d = DoubleArray(3) { tr[k0 + it] - f[it] }; hx = maxOf(hx, kotlin.math.abs(d[0] * f[6] + d[1] * f[7] + d[2] * f[8])); k0 += 6 }
        val side = h.twist.project(DoubleArray(3) { f[it] + 0.5 * f[12] * f[3 + it] + hx * f[6 + it] })!!
        val wd = 2 * hypot(side[0] - mid[0], side[1] - mid[1])
        val ev = JSONArray()
        var t = 0L
        fun e(type: String, id: Int, x: Double, y: Double) = ev.put(JSONObject().put("t", t).put("type", type).put("id", id).put("x", x).put("y", y))
        fun drag(id: Int, pts: List<DoubleArray>, dt: Long) { e("down", id, pts[0][0], pts[0][1]); for (p in pts.drop(1)) { t += dt; e("move", id, p[0], p[1]) }; t += dt; e("up", id, pts.last()[0], pts.last()[1]) }
        fun lerp(a: DoubleArray, b2: DoubleArray, n: Int) = (0..n).map { k -> doubleArrayOf(a[0] + (b2[0] - a[0]) * k / n, a[1] + (b2[1] - a[1]) * k / n) }
        fun doubleTapDrag(x: Double, y: Double, to: DoubleArray, n: Int) {
            e("down", 1, x, y); t += 70; e("up", 1, x, y); t += 120
            e("down", 1, x, y); t += 100
            for (p in lerp(doubleArrayOf(x, y), to, n).drop(1)) { t += 25; e("move", 1, p[0], p[1]) }
            t += 300; e("up", 1, to[0], to[1])
        }
        when (args.getOrNull(0)) {
            "state" -> return done(true, sig(b))
            "round" -> { val x = mid[0] + wd * 0.5; val y = mid[1]; doubleTapDrag(x, y, doubleArrayOf(x + (args.getOrNull(1)?.toDouble() ?: 130.0), y), 35) }
            "shell" -> { val tp = P(1.0); val x = tp[0]; val y = tp[1] + 4; doubleTapDrag(x, y, doubleArrayOf(x, y + (args.getOrNull(1)?.toDouble() ?: 60.0)), 25) }
            "hole" -> {
                c.ink.key('Q', c.viewW() / 2, c.viewH() / 2)
                val p = P(0.6)
                drag(1, lerp(doubleArrayOf(p[0] + 120, p[1] - 80), doubleArrayOf(p[0] + 120, p[1] + 90), 40), 25)
            }
            "emboss" -> {
                c.ink.key('I', c.viewW() / 2, c.viewH() / 2)
                val tp = P(1.0)
                val w = args.getOrNull(1)?.toDouble() ?: wd
                drag(1, (0..40).map { k -> doubleArrayOf(tp[0] - w * 0.47 + w * 0.94 * k / 40, tp[1] + w * 0.3 * sin(k / 40.0 * 2 * PI)) }, 30)  // starts and ends on the top face (HTML topHit; after Shell and Hole only its rim is left)
            }
            "pick" -> return pick(b, f, done)
            else -> return done(false, "sky k4 state|round|shell|hole|emboss|pick")
        }
        val file = File(files, "sky-k4.json")
        file.writeText(JSONObject().put("w", c.viewW()).put("h", c.viewH()).put("events", ev).toString())
        val before = b.sky
        c.replay(file) { flashes ->
            c.view().postDelayed({
                if (args[0] == "emboss") c.ink.key('F', c.viewW() / 2, c.viewH() / 2)  // HTML: any letter finishes Emboss (F = Fit: no side effect)
                val nb = h.twist.bodies().firstOrNull { it.id == b.id }
                val want = when (args[0]) { "round" -> SkyOp.ROUND; "shell" -> SkyOp.SHELL; "hole" -> SkyOp.HOLE; else -> SkyOp.EMBOSS }
                // strict: this gesture made or changed an op of exactly this type, and every other op is as before
                val ok = nb != null && changedOnly(before, nb.sky, want)
                done(ok, "wd=${f3(wd)} dp · flashes=$flashes · ${sig(nb)}")
            }, 2500)
        }
    }

    /** A ray along the axis down the middle (hits a Shell's floor / passes a Hole) and one from the side at mid height:
     *  a face only in the slicer result must be refused (null + the flash), an outside face picks its base triangle. */
    private fun pick(b: Extruder.Body, f: DoubleArray, done: (Boolean, String) -> Unit) {
        val before = SkyPick.refusedCount
        val top = DoubleArray(3) { f[it] + (f[12] + 50) * f[3 + it] }
        val down = SkyPick.hit(b, top + DoubleArray(3) { -f[3 + it] }) { m, r -> SsFaces.pick(m, r) }
        val refusedDown = SkyPick.refusedCount - before
        // from inside the hole / cavity, sideways: the inner wall
        val inMid = DoubleArray(3) { f[it] + 0.5 * f[12] * f[3 + it] }
        val inner = SkyPick.hit(b, inMid + DoubleArray(3) { f[6 + it] }) { m, r -> SsFaces.pick(m, r) }
        val refusedInner = SkyPick.refusedCount - before - refusedDown
        // from outside at mid height towards the axis: an outside face, mapped to a base triangle
        val out = DoubleArray(3) { f[it] + 0.5 * f[12] * f[3 + it] + 100 * f[6 + it] }
        val outer = SkyPick.hit(b, out + DoubleArray(3) { -f[6 + it] }) { m, r -> SsFaces.pick(m, r) }
        val n = com.solidsketchapp.app.SsNative.triangleCount(b.mesh)
        val ok = outer != null && outer[0].toInt() in 0 until n && inner == null && refusedInner > 0
        done(ok, "down: ${down?.let { "base tri ${it[0].toInt()}" } ?: "none"} (refused $refusedDown) · inner wall: ${inner?.let { "tri ${it[0].toInt()}" } ?: "refused"} ($refusedInner) · " +
            "outside: ${outer?.let { "base tri ${it[0].toInt()} of $n" } ?: "none"} · flash \"${SkyPick.REFUSED}\"")
    }

    private fun changedOnly(a: List<SkyOp>, b: List<SkyOp>, type: Int): Boolean {
        val oa = a.filter { it.type != type }; val ob = b.filter { it.type != type }
        if (oa.size != ob.size || oa.indices.any { !oa[it].same(ob[it]) }) return false
        val ta = a.filter { it.type == type }; val tb = b.filter { it.type == type }
        if (tb.isEmpty()) return false
        return ta.size != tb.size || ta.indices.any { !ta[it].same(tb[it]) }
    }

    private operator fun DoubleArray.plus(o: DoubleArray) = DoubleArray(size + o.size) { if (it < size) this[it] else o[it - size] }
}
