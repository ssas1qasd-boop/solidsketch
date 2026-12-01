package com.solidsketchapp.app.sky

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.Locale
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * M10 K3 emulator checks (agent A): each video's gesture (tools/sky-golden/v_box.py: 02 spin, 03 bulge + bend, 05 neck +
 * belly, 06 bend from a point, 07 taper, 08 stretch, 19 wave) replayed with two or three real fingers (MotionEvents through
 * [SkyController.replay]) on the last body, from its own axis on screen (HTML __ss.P(t), __ss.W()). [done] gets the ops
 * the body has after it.
 */
class SkyK3Tests(private val c: SkyController, private val h: SkyTests.Host) {
    private fun f3(x: Double) = String.format(Locale.US, "%.3f", x)
    private class Trace { val ev = JSONArray(); var t = 0L; var ids = 0
        fun e(type: String, id: Int, x: Double, y: Double) { ev.put(JSONObject().put("t", t).put("type", type).put("id", id).put("x", x).put("y", y)) }
        fun down(x: Double, y: Double): Int { val i = ++ids; e("down", i, x, y); return i }
        fun up(i: Int) = e("up", i, 0.0, 0.0)
        fun pause(ms: Long) { t += ms }
        fun move(i: Int, pts: List<DoubleArray>, dt: Long) { for (p in pts) { e("move", i, p[0], p[1]); t += dt } }
        /** fs: (id, from, to), all moved together in [steps] steps. */
        fun multi(fs: List<Triple<Int, DoubleArray, DoubleArray>>, steps: Int, dt: Long) {
            for (k in 1..steps) { for ((i, a, b) in fs) e("move", i, a[0] + (b[0] - a[0]) * k / steps, a[1] + (b[1] - a[1]) * k / steps); t += dt }
        }
    }
    private fun lerp(a: DoubleArray, b: DoubleArray, n: Int) = List(n + 1) { k -> doubleArrayOf(a[0] + (b[0] - a[0]) * k / n, a[1] + (b[1] - a[1]) * k / n) }
    private fun xy(x: Double, y: Double) = doubleArrayOf(x, y)

    fun run(case: String, files: File, done: (Boolean, String) -> Unit) {
        val b = h.twist.bodies().lastOrNull { !it.hidden } ?: return done(false, "no body")
        val P = { t: Double -> c.shape.axisScreen(b, t) ?: doubleArrayOf(0.0, 0.0) }
        val w = c.shape.bodyPx(b) / 2  // HTML __ss.W(): half the body's width on screen
        val tr = Trace()
        when (case) {
            "spin" -> {
                val box = c.shape.screenBox() ?: return done(false, "no box")
                val a = tr.down(60.0, c.viewH() - 100); tr.pause(500)
                val r = box[2] * 1.25
                val pts = List(49) { k -> val q = PI * 0.6 + 2 * PI * k / 48; xy(box[0] + r * cos(q), box[1] + r * sin(q)) }
                val i = tr.down(pts[0][0], pts[0][1]); tr.move(i, pts.drop(1), 22); tr.pause(300); tr.up(i); tr.pause(1300); tr.up(a)
            }
            "bulge" -> {
                val p0 = P(0.0); val p1 = P(1.0); val pm = P(0.5)
                val a = tr.down(p0[0], p0[1] - 6); val bb = tr.down(p1[0], p1[1] + 6); tr.pause(400)
                val cc = tr.down(pm[0] + w * 0.6, pm[1]); tr.pause(200)
                tr.move(cc, lerp(xy(pm[0] + w * 0.6, pm[1]), xy(pm[0] + w * 0.6 + 90, pm[1]), 30), 25); tr.pause(400)
                tr.up(cc); tr.up(bb); tr.up(a); tr.pause(1500)
            }
            "bend" -> {  // video 03 part 2: one end pinned, the side dragged
                val p0 = P(0.0); val pm = P(0.6)
                val a = tr.down(p0[0], p0[1] - 6); tr.pause(300)
                val cc = tr.down(pm[0], pm[1]); tr.move(cc, lerp(pm, xy(pm[0] - 80, pm[1]), 25), 25); tr.pause(300); tr.up(cc); tr.up(a); tr.pause(1500)
            }
            "neck", "belly" -> {
                val pm = P(if (case == "neck") 0.5 else 0.75); val d = if (case == "neck") 10.0 else -30.0
                val a = tr.down(pm[0] - w * 0.7, pm[1]); val bb = tr.down(pm[0] + w * 0.7, pm[1]); tr.pause(300)
                tr.multi(listOf(Triple(a, xy(pm[0] - w * 0.7, pm[1]), xy(pm[0] - w * 0.7 + d, pm[1])), Triple(bb, xy(pm[0] + w * 0.7, pm[1]), xy(pm[0] + w * 0.7 - d, pm[1]))), 20, 30)
                tr.pause(300); tr.up(a); tr.up(bb); tr.pause(1500)
            }
            "bendpt" -> {
                val p = P(0.35); val top = P(1.0)
                val a = tr.down(p[0], p[1]); tr.pause(500)
                val bb = tr.down(top[0], top[1] + 5); tr.pause(150)
                tr.move(bb, lerp(xy(top[0], top[1] + 5), xy(top[0] + 120, top[1] + 40), 35), 25); tr.pause(400); tr.up(bb); tr.up(a); tr.pause(1500)
            }
            "taper" -> {
                val p = P(0.3); val top = P(1.0)
                val a = tr.down(p[0], p[1]); tr.pause(500)
                val bb = tr.down(top[0] - 7, top[1]); val cc = tr.down(top[0] + 7, top[1] + 2); tr.pause(200)
                tr.multi(listOf(Triple(bb, xy(top[0] - 7, top[1]), xy(top[0] - 2, top[1])), Triple(cc, xy(top[0] + 7, top[1] + 2), xy(top[0] + 2, top[1] + 2))), 20, 30)
                tr.pause(400); tr.up(bb); tr.up(cc); tr.up(a); tr.pause(1500)
            }
            "stretch" -> {
                val p0 = P(0.0); val p1 = P(1.0)
                val a = tr.down(p0[0], p0[1] - 5); val bb = tr.down(p1[0], p1[1] + 5); tr.pause(300)
                tr.multi(listOf(Triple(bb, xy(p1[0], p1[1] + 5), xy(p1[0], p1[1] - 90))), 30, 25)
                tr.pause(400); tr.up(bb); tr.up(a); tr.pause(1500)
            }
            "wave" -> {  // after V (typed by the plan): the zigzag of video 19
                val pts = ArrayList<DoubleArray>()
                for (k in 0 until 7) pts += lerp(xy(320.0 + (if (k % 2 == 1) 22 else -22), 260.0 + k * 45), xy(320.0 + (if (k % 2 == 1) -22 else 22), 260.0 + (k + 1) * 45), 6).dropLast(1)
                val sx = c.viewW() / 412.0; val sy = c.viewH() / 860.0
                val q = pts.map { xy(it[0] * sx, it[1] * sy) }
                val i = tr.down(q[0][0], q[0][1]); tr.pause(60); tr.move(i, q.drop(1), 18); tr.pause(60); tr.up(i); tr.pause(1500)
            }
            // ---- K5 (agent A): body commands (v_box.py videos 11-13, 15, 16, 20, 21); the letters are typed by the plan ----
            "copy" -> {  // after C: touch the body, drag the copy out (video 13)
                val pm = P(0.5)
                tr.move(tr.down(pm[0], pm[1]).also { tr.pause(160) }, lerp(pm, xy(pm[0] + 85, pm[1] + 30), 30), 25); tr.pause(60); tr.up(tr.ids); tr.pause(1500)
            }
            "array" -> {  // three fingers on empty space swipe together (video 11)
                val sx = c.viewW() / 412.0; val sy = c.viewH() / 860.0
                val st = listOf(xy(60 * sx, 680 * sy), xy(100 * sx, 700 * sy), xy(140 * sx, 690 * sy))
                val ids = st.map { tr.down(it[0], it[1]) }; tr.pause(150)
                tr.multi(ids.zip(st).map { (i, q) -> Triple(i, q, xy(q[0] + 200, q[1] - 40)) }, 30, 25)
                tr.pause(300); ids.forEach { tr.up(it) }; tr.pause(1500)
            }
            "mirror" -> {  // after M, R: a line on the ground beside the body (video 15)
                val p0 = P(0.0)
                val i = tr.down(p0[0] + 75, p0[1] + 70); tr.pause(60); tr.move(i, lerp(xy(p0[0] + 75, p0[1] + 70), xy(p0[0] + 45, p0[1] - 40), 30), 25); tr.pause(60); tr.up(i); tr.pause(1500)
            }
            "polar" -> {  // after A: hold the centre on the ground, sweep a full circle round it (video 16)
                val p0 = P(0.0); val cx = p0[0] + 45; val cy = p0[1] + 25
                val a = tr.down(cx, cy); tr.pause(400)
                val pts = List(49) { k -> val q = PI * 0.8 + 2 * PI * k / 48; xy(cx + 100 * cos(q), cy + 100 * sin(q)) }
                val i = tr.down(pts[0][0], pts[0][1]); tr.move(i, pts.drop(1), 25); tr.pause(300); tr.up(i); tr.up(a); tr.pause(1500)
            }
            "polarfar" -> {  // guide picture: as "polar", the centre well away from the body, so the copies stand apart
                val p0 = P(0.0); val cx = p0[0] + c.viewW() * 0.30; val cy = p0[1] + c.viewH() * 0.04
                val a = tr.down(cx, cy); tr.pause(400)
                val pts = List(49) { k -> val q = PI * 1.6 + 2 * PI * k / 48; xy(cx + 110 * cos(q), cy + 110 * sin(q)) }
                val i = tr.down(pts[0][0], pts[0][1]); tr.move(i, pts.drop(1), 25); tr.pause(300); tr.up(i); tr.up(a); tr.pause(1500)
            }
            "slice" -> {  // a fast straight swipe from empty space across the body to empty space (video 12)
                val pm = P(0.55)
                val pts = lerp(xy(pm[0] - 130, pm[1] + 30), xy(pm[0] + 130, pm[1] - 30), 4)
                val i = tr.down(pts[0][0], pts[0][1]); tr.move(i, pts.drop(1), 10); tr.up(i); tr.pause(1500)
            }
            "measure" -> {  // after D: two taps (video 20): on the ground beside the body, then on the body's side
                val p0 = P(0.0); val pm = P(0.5)
                for (q in listOf(xy(p0[0] - 90, p0[1] + 40), xy(pm[0] + w * 0.5, pm[1]))) { val i = tr.down(q[0], q[1]); tr.pause(90); tr.up(i); tr.pause(500) }
                tr.pause(800)
            }
            "undo2" -> {  // a two-finger tap (video 21)
                val y0 = c.viewH() - 140
                val a = tr.down(120.0, y0); val bb = tr.down(260.0, y0); tr.pause(90); tr.up(a); tr.up(bb); tr.pause(1300)
            }
            "redo3" -> {  // a three-finger tap
                val y0 = c.viewH() - 140
                val ids = listOf(xy(110.0, y0), xy(200.0, y0 + 20), xy(290.0, y0)).map { tr.down(it[0], it[1]) }; tr.pause(90); ids.forEach { tr.up(it) }; tr.pause(1300)
            }
            else -> return done(false, "unknown case $case")
        }
        val file = File(files, "sky-k3-$case.json")
        file.writeText(JSONObject().put("w", c.viewW()).put("h", c.viewH()).put("events", tr.ev).toString())
        c.replay(file) { flashes ->
            c.view().postDelayed({
                val nb = h.twist.bodies().firstOrNull { it.id == b.id }
                val ops = nb?.sky ?: emptyList()
                val k5 = case in setOf("copy", "array", "mirror", "polar", "polarfar", "slice", "measure", "undo2", "redo3")
                // the last op must be the gesture's own effect (run k3 46386602073: bendpt made a Twist and still passed)
                val want = mapOf("spin" to "spin", "bulge" to "push", "bend" to "push", "neck" to "neck", "belly" to "neck",
                    "bendpt" to "bend", "taper" to "taper", "stretch" to "stretch", "wave" to "wave", "mirror" to "mirror")[case]  // mirror: a live twin on the original
                val right = want == null || ops.lastOrNull()?.name == want
                done((!k5 && ops.isNotEmpty() || k5 && flashes.isNotEmpty()) && right, "$case:${if (right) "" else " WRONG OP (want $want)"} bodies=${h.twist.bodies().count { !it.hidden }} · w=${f3(w)} dp · flashes=$flashes · ops ${ops.joinToString("; ") { o ->
                    "${o.name} r ${o.region.take(2).joinToString(",") { f3(it) }} p ${o.p.take(3).joinToString(",") { f3(it) }}" }}")
            }, 1500)
        }
    }

}
