package com.solidsketchapp.app.sky

import com.solidsketchapp.app.SsMove
import com.solidsketchapp.app.SsNative
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin

/**
 * M10 K6 emulator checks (debug builds, `sky k6 ...`): the gestures of videos 22-34 made with real fingers (MotionEvents
 * through the 3D view, SkyController.replay), placed with the Editor's camera on chosen ground points (mm); the sketch
 * state and the bodies after each; and `golden`: the HTML's own solids (tests/sky/golden/k6, pushed to files/) rebuilt
 * natively from the HTML's state and compared (volume, box).
 */
class SkyK6Tests(private val c: SkyController, private val t: SkySketchTool, private val h: SkyTests.Host) {
    private fun f3(x: Double) = String.format(Locale.US, "%.3f", x)
    private val s get() = t.sketch

    private var vol0: Double get() = keptVol; set(v) { keptVol = v }  // a new SkyK6Tests per command: kept outside
    private fun screen(x: Double, y: Double, z: Double = 0.0): DoubleArray? = h.twist.project(doubleArrayOf(x, y, z))

    /** One finger trace of screen points (dp) as a replay file; [hold] ms still before it moves. */
    private class Trace { val ev = JSONArray(); var t = 0L
        fun e(type: String, id: Int, p: DoubleArray) { ev.put(JSONObject().put("t", t).put("type", type).put("id", id).put("x", p[0]).put("y", p[1])) }
        fun drag(id: Int, pts: List<DoubleArray>, hold: Long = 80, dt: Long = 16) { e("down", id, pts[0]); t += hold; for (p in pts.drop(1)) { e("move", id, p); t += dt }; t += 60; e("up", id, pts.last()); t += 200 }
    }
    private fun play(tr: Trace, files: File, then: (String) -> Unit) {
        val f = File(files, "sky-k6.json")
        f.writeText(JSONObject().put("w", c.viewW()).put("h", c.viewH()).put("events", tr.ev).toString())
        c.replay(f) { fl -> c.view().postDelayed({ then(fl) }, 900) }  // the result is built on the worker
    }
    private fun line(a: DoubleArray, b: DoubleArray, n: Int = 24) = List(n + 1) { k -> doubleArrayOf(a[0] + (b[0] - a[0]) * k / n, a[1] + (b[1] - a[1]) * k / n) }

    fun bodies(): String = h.twist.bodies().filter { !it.hidden }.joinToString("; ") { b ->
        val bb = SsMove.bounds(b.mesh)
        "${b.name}: vol ${f3(SsNative.volume(b.mesh))} box ${bb?.joinToString(",") { f3(it) }} dir ${b.extrudeDir?.joinToString(",") { f3(it) } ?: "-"}"
    }
    fun state(): String = "active=${s.active} mode=${s.mode} ${s.state()} · status: ${s.status()} · bodies: ${bodies()}"

    fun run(a: List<String>, files: File, done: (Boolean, String) -> Unit) {
        val d = a.drop(1).map { it.toDoubleOrNull() ?: Double.NaN }
        fun g(i: Int): DoubleArray? = screen(d[i], d[i + 1])
        fun after(fl: String, ok: () -> Boolean) = done(ok(), "flashes=$fl · ${state()}")
        when (a.getOrNull(0)) {
            "state" -> done(true, state())
            // a drag between two ground points (rectangle corners, circle centre -> radius, copy from -> to, axis / mirror line)
            "drag" -> { val p = g(0) ?: return done(false, "behind the camera"); val q = g(2) ?: return done(false, "behind the camera"); val tr = Trace(); tr.drag(1, line(p, q)); play(tr, files) { after(it) { true } } }
            // a drag on the screen from the view's lower middle, [dy] dp up (Extrude, Loft)
            "lift" -> { val x = c.viewW() / 2; val y0 = c.viewH() * 0.72; val tr = Trace(); tr.drag(1, line(doubleArrayOf(x, y0), doubleArrayOf(x, y0 - d[0]), 30)); play(tr, files) { after(it) { true } } }
            // taps on ground points (Polyline): x y x y ...; the last pair again closes it
            "taps" -> { val tr = Trace(); for (i in 0 until d.size / 2) { val p = screen(d[2 * i], d[2 * i + 1]) ?: return done(false, "behind"); tr.e("down", 1, p); tr.t += 60; tr.e("up", 1, p); tr.t += 450 }; play(tr, files) { after(it) { true } } }
            // a stroke through ground points (sweep path): x y x y ...
            "path" -> { val pts = (0 until d.size / 2).mapNotNull { screen(d[2 * it], d[2 * it + 1]) }; val tr = Trace(); tr.drag(1, pts.zipWithNext { p, q -> line(p, q, 4).dropLast(1) }.flatten() + listOf(pts.last()), dt = 20); play(tr, files) { after(it) { true } } }
            // the Revolve gesture: a finger held on the axis at [s] (mm along it), a second finger circling [turns] around the
            // axis centre on empty space; [slide] mm: the pin slides along the axis meanwhile (Helical)
            "revolve" -> {
                val ax = s.axis ?: return done(false, "no axis")
                val sAt = d[0]; val turns = d[1]; val slide = d.getOrElse(2) { 0.0 }.let { if (it.isNaN()) 0.0 else it }
                val pin = screen(ax.a[0] + ax.d[0] * sAt, ax.a[1] + ax.d[1] * sAt) ?: return done(false, "pin behind")
                val pinEnd = screen(ax.a[0] + ax.d[0] * (sAt + slide), ax.a[1] + ax.d[1] * (sAt + slide)) ?: pin
                val cen = s.centre() ?: return done(false, "no centre")
                var r = 110.0
                while (r < 400 && !h.emptyAt(cen[0] + r, cen[1])) r += 20
                val n = max(24, (48 * abs(turns)).toInt())
                val tr = Trace()
                tr.e("down", 1, pin); tr.t += 300
                tr.e("down", 2, doubleArrayOf(cen[0] + r, cen[1])); tr.t += 40
                for (k in 1..n) {
                    val an = 2 * PI * turns * k / n
                    tr.e("move", 2, doubleArrayOf(cen[0] + r * cos(an), cen[1] + r * sin(an)))
                    if (slide != 0.0) tr.e("move", 1, doubleArrayOf(pin[0] + (pinEnd[0] - pin[0]) * k / n, pin[1] + (pinEnd[1] - pin[1]) * k / n))
                    tr.t += 18
                }
                tr.e("up", 2, doubleArrayOf(cen[0] + r * cos(2 * PI * turns), cen[1] + r * sin(2 * PI * turns))); tr.t += 150
                tr.e("up", 1, pinEnd)
                play(tr, files) { after(it) { s.solid() is SkySketch.Solid.Revolve } }
            }
            "golden" -> done(true, golden(files))
            // v3 Move a sketch: a drag from section [i]'s centre (all sections: main first) to the screen point of the centre
            // x y z (mm); "free": through a point beside the line, as video 48, so it is not read as an axis
            "skmv" -> {
                val L = s.allProfs(); val i = d[0].toInt(); val pr = L.getOrNull(i) ?: return done(false, "no section $i")
                val c = SkySketch.pcen(pr.p)
                // grab where only this section is under the finger (the top-most section under it is the one moved: HTML)
                fun scrPoly(q: SkySketch.Prof) = q.p.mapNotNull { h.twist.project(doubleArrayOf(it[0], it[1], q.z)) }
                val others = L.drop(i + 1).map(::scrPoly)
                val off = (listOf(doubleArrayOf(0.0, 0.0)) + pr.p.map { doubleArrayOf((it[0] - c[0]) * 0.85, (it[1] - c[1]) * 0.85) }).firstOrNull { o ->
                    val q = h.twist.project(doubleArrayOf(c[0] + o[0], c[1] + o[1], pr.z)); q != null && others.none { P -> P.size > 2 && SkySketch.inPoly(P, q[0], q[1]) }
                } ?: doubleArrayOf(0.0, 0.0)
                val p0 = h.twist.project(doubleArrayOf(c[0] + off[0], c[1] + off[1], pr.z)) ?: return done(false, "behind")
                val p1 = h.twist.project(doubleArrayOf(d[1] + off[0], d[2] + off[1], d[3])) ?: return done(false, "behind")
                val free = a.getOrNull(5) == "free"
                val pts = if (free) { val mid = doubleArrayOf((p0[0] + p1[0]) / 2 + 25, (p0[1] + p1[1]) / 2 - 35); line(p0, mid, 12) + line(mid, p1, 12).drop(1) } else line(p0, p1, 39)
                val tr = Trace(); tr.drag(1, pts, hold = 120, dt = 40); play(tr, files) { after(it) { true } }
            }
            // L3: a rail stroke from the bottom section's edge to the top one's on the plane through the loft axis facing the
            // camera, bulging out by [b] mm in the middle (as a finger would draw it beside the sections)
            "rail" -> {
                val L = s.allProfs().sortedBy { it.z }; if (L.size < 2) return done(false, "no sections")
                fun cen(pr: SkySketch.Prof) = SkySketch.pcen(pr.p).let { doubleArrayOf(it[0], it[1], pr.z) }
                val A = cen(L.first()); val B = cen(L.last()); val ax = DoubleArray(3) { B[it] - A[it] }; val len = Math.sqrt(ax.sumOf { it * it })
                for (k in 0..2) ax[k] /= len
                val f = h.twist.viewDir(); val fa = (0..2).sumOf { f[it] * ax[it] }; val n = DoubleArray(3) { f[it] - fa * ax[it] }
                val rd = doubleArrayOf(ax[1] * n[2] - ax[2] * n[1], ax[2] * n[0] - ax[0] * n[2], ax[0] * n[1] - ax[1] * n[0]).let { v -> val l = Math.sqrt(v.sumOf { it * it }); DoubleArray(3) { v[it] / l } }
                fun rad(pr: SkySketch.Prof, c: DoubleArray) = pr.p.maxOf { (it[0] - c[0]) * rd[0] + (it[1] - c[1]) * rd[1] }
                val r0 = rad(L.first(), A); val r1 = rad(L.last(), B)
                val pts = (0..40).mapNotNull { k -> val t = k / 40.0; val r = r0 + (r1 - r0) * t + d[0] * sin(PI * t)
                    h.twist.project(DoubleArray(3) { A[it] + ax[it] * len * t + rd[it] * r }) }
                val tr = Trace(); tr.drag(1, pts, hold = 60, dt = 30); play(tr, files) { after(it) { s.rail != null } }
            }
            // C (video 46): one finger holds the top's left-most edge 1.3 s (the hinge), a second drags the far edge [dy] dp up
            "tilt" -> {
                val T = s.topRaw().map { h.twist.project(it) ?: return done(false, "behind the camera") }; val K = T.size
                if (K < 3) return done(false, "no straight loft (C, Y)")
                val mids = List(K) { k -> doubleArrayOf((T[k][0] + T[(k + 1) % K][0]) / 2, (T[k][1] + T[(k + 1) % K][1]) / 2) }
                val hi = mids.indices.minByOrNull { mids[it][0] }!!; val o = mids[(hi + 2) % K]; val a0 = mids[hi]
                val tr = Trace(); tr.e("down", 1, a0); tr.t += 1300; tr.e("down", 2, o); tr.t += 200
                val n = 48; for (k in 1..n) { tr.e("move", 2, doubleArrayOf(o[0], o[1] - d[0] * k / n)); tr.t += 40 }
                tr.t += 600; tr.e("up", 2, doubleArrayOf(o[0], o[1] - d[0])); tr.t += 200; tr.e("up", 1, a0); tr.t += 300
                play(tr, files) { after(it) { true } }
            }
            // D / E: a drag on the straight loft's top face from its centre out to [r] mm in the face's plane (O first)
            "facecirc" -> {
                val t = s.topPts(); if (t.size < 3) return done(false, "no straight loft")
                val c0 = DoubleArray(3) { k -> t.sumOf { it[k] } / t.size }
                val u = DoubleArray(3) { t[1][it] - t[0][it] }.let { v -> val l = Math.sqrt(v.sumOf { it * it }); DoubleArray(3) { v[it] / l } }
                val p0 = h.twist.project(c0) ?: return done(false, "behind"); val p1 = h.twist.project(DoubleArray(3) { c0[it] + u[it] * d[0] }) ?: return done(false, "behind")
                val tr = Trace(); tr.drag(1, line(p0, p1, 27), hold = 150, dt = 45); play(tr, files) { after(it) { true } }
            }
            // F (video 50): the anchor held bottom-left, a double tap on the front [side|top] face (side: the right-most)
            "fsel" -> {
                val e = h.twist.ray(c.viewW() / 2, c.viewH() / 2)
                val F = s.fbFaces(s.fb ?: s.previewFb()).filter { f -> f.kind == a[1] && e != null && (0..2).sumOf { f.n[it] * (e[it] - f.c[it]) } > 0 }
                    .mapNotNull { f -> h.twist.project(f.c)?.let { f to it } }.sortedBy { -it.second[0] }
                val p = F.firstOrNull()?.second ?: return done(false, "no front ${a[1]} face")
                val an = doubleArrayOf(60.0, c.viewH() * 0.84); val tr = Trace()
                tr.e("down", 1, an); tr.t += 500
                repeat(2) { tr.e("down", 2, p); tr.t += 60; tr.e("up", 2, p); tr.t += 120 }
                tr.t += 700; tr.e("up", 1, an); tr.t += 500
                play(tr, files) { after(it) { s.fsel?.first == a[1] } }
            }
            // F: a drag on the selected face from its centre, [dx] [dy] dp (M V: it slides in its plane)
            "facedrag" -> {
                val f = s.selF() ?: return done(false, "no face selected"); val p = h.twist.project(f.c) ?: return done(false, "behind")
                val tr = Trace(); tr.drag(1, line(p, doubleArrayOf(p[0] + d[0], p[1] + d[1]), 29), hold = 100, dt = 45); play(tr, files) { after(it) { true } }
            }
            // F: the sketch body's volume against "vol": more / less / same (0.1 %)
            "volis" -> {
                val v = h.twist.bodies().lastOrNull { !it.hidden }?.let { SsNative.volume(it.mesh) } ?: -1.0
                val trend = if (abs(v - vol0) < 1e-3 * vol0) "same" else if (v > vol0) "more" else "less"
                done(trend == a[1], "volume ${f3(v)} ($trend than ${f3(vol0)}) · face ${s.fsel} · ${s.status()}")
            }
            // D / E: the sketch body's volume kept for "neckis"
            "vol" -> { vol0 = h.twist.bodies().lastOrNull { !it.hidden }?.let { SsNative.volume(it.mesh) } ?: -1.0; done(vol0 > 0, "volume ${f3(vol0)}") }
            // D / E: the neck now is [kind] (circle / neck / boss / hole) and the body's volume against "vol" (more / less / same)
            "neckis" -> {
                val nk = s.neck; val kind = when { nk == null -> "none"; nk.h > 0.01 -> "neck"; nk.e > 0.01 -> "boss"; nk.e < -0.01 -> "hole"; else -> "circle" }
                val v = h.twist.bodies().lastOrNull { !it.hidden }?.let { SsNative.volume(it.mesh) } ?: -1.0
                val trend = if (abs(v - vol0) < 1e-3 * vol0) "same" else if (v > vol0) "more" else "less"
                done(kind == a[1] && (a.getOrNull(2) == null || trend == a[2]), "$nk -> $kind · volume ${f3(v)} ($trend than ${f3(vol0)}) · ${bodies()}")
            }
            // C: the top's tilt against [deg] (within 0.5), and a loft body
            "tiltis" -> done(abs(s.tilt * 180 / Math.PI - d[0]) < 0.5 && s.hasBody(), "tilt ${f3(s.tilt * 180 / Math.PI)} deg on edge ${s.tiltE} · body ${s.hasBody()} · ${bodies()}")
            // L4: a tap on world point x y z ("top" = the lowest body top: the box's face), then [dy] dp dragged up from it (0 = tap only)
            "facetap" -> {
                val z = if (d[2].isNaN()) h.twist.bodies().filter { !it.hidden }.mapNotNull { com.solidsketchapp.app.SsMove.bounds(it.mesh)?.get(5) }.minOrNull() ?: 0.0 else d[2]  // "top": the lowest body top (the box, not the loft on it)
                val q = h.twist.project(doubleArrayOf(d[0], d[1], z)) ?: return done(false, "behind the camera")
                val dy = d.getOrNull(3)?.takeIf { !it.isNaN() } ?: 0.0
                val tr = Trace(); tr.drag(1, if (dy == 0.0) listOf(q, q) else line(q, doubleArrayOf(q[0], q[1] - dy), 20), hold = 60, dt = 30)
                play(tr, files) { after(it) { true } }
            }
            // L4: the Loft from a face: [n] sections, a face among them, the tangent weight [w], the status
            "faceloft" -> {
                val f = s.allProfs().count { it.face }
                done(s.allProfs().size == d[0].toInt() && f == 1 && abs(s.tangentW - d[1]) < 0.051 && s.hasBody(),
                    "${s.allProfs().size} sections, $f face · tangent ${f3(s.tangentW)} (want ${d[1]}) · body ${s.hasBody()} · ${s.status()}")
            }
            // bug 2: [b] visible bodies and [n] sketch sections now
            "count" -> {
                val nb = h.twist.bodies().count { !it.hidden }; val ns = s.allProfs().size
                done(nb == d[0].toInt() && ns == d[1].toInt(), "$nb bodies, $ns sections (want ${d[0].toInt()}, ${d[1].toInt()}) · active=${s.active}")
            }
            // section [i]'s centre and level against x y z (within 0.05 mm)
            "sec" -> {
                val pr = s.allProfs().getOrNull(d[0].toInt()) ?: return done(false, "no section ${d[0].toInt()}")
                val c = SkySketch.pcen(pr.p)
                val ok = abs(c[0] - d[1]) < 0.05 && abs(c[1] - d[2]) < 0.05 && abs(pr.z - d[3]) < 0.05
                done(ok, "section ${d[0].toInt()}: centre ${f3(c[0])}, ${f3(c[1])} level ${f3(pr.z)} (want ${d[1]}, ${d[2]}, ${d[3]}) · ${s.allProfs().size} sections")
            }
            // the view centred on ground point x, y (optional) and zoomed (pinch) until the HTML's camera distance is [d] mm (snap d / 90)
            "zoomdist" -> { if (d.size >= 3) repeat(2) { screen(d[1], d[2])?.let { q -> c.panBy(c.viewW() / 2 - q[0], c.viewH() / 2 - q[1], doubleArrayOf(d[1], d[2], 0.0)) } }; repeat(3) { c.zoomBy(d[0] / s.dist()) }; c.view().postDelayed({ done(abs(s.dist() - d[0]) < d[0] * 0.03, "dist ${f3(s.dist())} snap ${f3(s.snapStep())}") }, 300) }
            // a drag up from the view's lower middle that lifts the Extrude / Loft by [mm] (the HTML's own lift scale)
            "liftmm" -> {
                val k = s.liftMmPerDp(d[0]); val x = c.viewW() / 2; val y0 = c.viewH() * 0.72
                val tr = Trace(); tr.drag(1, line(doubleArrayOf(x, y0), doubleArrayOf(x, y0 - d[0] / k), 30)); play(tr, files) { after(it) { true } }
            }
            // the body the fingers made against the HTML video's own last solid (files/k6_<video>.json): volume within
            // [tol] % (default 2) and box within [boxTol] mm (default 0.5): the gesture made the same thing as the video
            "like" -> likeVideo(a[1], d.getOrNull(1)?.takeIf { !it.isNaN() } ?: 2.0, d.getOrNull(2)?.takeIf { !it.isNaN() } ?: 0.5, files).let { done(it.first, it.second) }
            // video 30 without the system pickers: the same .ss writer / reader and STL bytes the S / G / P commands use
            "save" -> h.save(a[1]) { done(File(files, a[1]).length() > 100, "saved ${File(files, a[1]).length()} bytes · ${bodies()}") }
            "open" -> h.open(a[1]) { done(h.twist.bodies().isNotEmpty(), "opened · ${bodies()}") }
            "stl" -> {
                val b = h.twist.bodies().filter { !it.hidden }
                val bytes = com.solidsketchapp.app.SsFile.stl(LongArray(b.size) { b[it].mesh })
                if (bytes == null) done(false, "no STL") else { File(files, "sky-k6.stl").writeBytes(bytes); done(true, "STL ${bytes.size} bytes, ${(bytes.size - 84) / 50} triangles, ${b.size} bodies") }
            }
            else -> done(false, "k6: unknown ${a.getOrNull(0)}")
        }
    }

    /** (ok, detail): the last sketch result body against the last solid of the HTML video [name] (e.g. v29_loft). */
    fun likeVideo(name: String, tol: Double, boxTol: Double, files: File): Pair<Boolean, String> {
        val f = File(files, "k6_$name.json"); if (!f.exists()) return false to "no $f"
        val marks = JSONObject(f.readText()).getJSONArray("marks")
        val sol = (marks.length() - 1 downTo 0).map { marks.getJSONObject(it).getJSONObject("solid") }.firstOrNull { it.getInt("faces") > 0 }
            ?: return false to "$name: no HTML solid"
        val id = t.resultIds().lastOrNull() ?: return false to "no result body"
        val b = h.twist.bodies().firstOrNull { it.id == id } ?: return false to "result body gone"
        val v = SsNative.volume(b.mesh); val bb = SsMove.bounds(b.mesh) ?: return false to "no box"
        val hv = sol.getDouble("volume"); val lo = sol.getJSONArray("min"); val hi = sol.getJSONArray("max")
        var dBox = 0.0
        for (k in 0..2) { dBox = max(dBox, abs(bb[k] - lo.getDouble(k))); dBox = max(dBox, abs(bb[3 + k] - hi.getDouble(k))) }
        val dv = (v - hv) / hv * 100
        val ok = abs(dv) <= tol && dBox <= boxTol
        return ok to "$name: ${b.name} vol html ${f3(hv)} fingers ${f3(v)} (${String.format(Locale.US, "%+.2f", dv)} %, max $tol) box diff ${f3(dBox)} mm (max $boxTol) · ${if (ok) "like the video" else "NOT like the video"}"
    }

    /**
     * The HTML's solids of every golden mark (files/k6_*.json) built natively from the HTML's state: volume and box
     * compared. Extrude of polygons, Loft and the axis-wise box of Revolve must agree within 0.1 mm / 1e-6; a circle is a
     * 48-gon in the HTML and a true circle here; Revolve / Sweep are tessellated differently (reported).
     */
    fun golden(files: File): String {
        val out = StringBuilder()
        val was = s.active
        for (f in files.listFiles { x -> x.name.startsWith("k6_") && x.name.endsWith(".json") }!!.sortedBy { it.name }) {
            val o = JSONObject(f.readText()); val marks = o.getJSONArray("marks")
            for (i in 0 until marks.length()) {
                val m = marks.getJSONObject(i); val sol = m.getJSONObject("solid")
                if (sol.getInt("faces") == 0) continue
                s.setHtmlState(m.getJSONObject("state"))
                val solid = s.solid() ?: run { out.append("${f.name}/${m.getString("what")}: no native solid; "); return@run null } ?: continue
                val b = t.build(solid, s.ptype == "circle")
                val mesh = b.meshes.firstOrNull()
                if (mesh == null) { out.append("${f.name}/${m.getString("what")}: refused ${b.error}; "); continue }
                val v = SsNative.volume(mesh); val bb = SsMove.bounds(mesh)!!
                val hv = sol.getDouble("volume"); val lo = sol.getJSONArray("min"); val hi = sol.getJSONArray("max")
                var dBox = 0.0
                for (k in 0..2) { dBox = max(dBox, abs(bb[k] - lo.getDouble(k))); dBox = max(dBox, abs(bb[3 + k] - hi.getDouble(k))) }
                out.append("${f.name.removePrefix("k6_").removeSuffix(".json")}/${m.getString("what")}: ${b.name} vol html ${f3(hv)} native ${f3(v)} " +
                    "(${String.format(Locale.US, "%+.3f", (v - hv) / hv * 100)} %) box diff ${f3(dBox)} mm; ")
                b.meshes.forEach { SsNative.free(it) }
            }
        }
        s.reset(); s.active = was
        return out.toString()
    }
}

/** "vol" kept between test commands. */
private var keptVol = -1.0
