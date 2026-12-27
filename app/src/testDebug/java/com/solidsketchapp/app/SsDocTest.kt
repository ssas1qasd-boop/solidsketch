package com.solidsketchapp.app

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream

/** Step 7.2: the .ss document (SsDoc) both ways, as the web build v27 writes and reads it, with the owner's answers. */
class SsDocTest {
    // a tetrahedron's points and triangles (the bodies' vp / tv come from sscore in the app)
    private val vp = doubleArrayOf(0.0, 0.0, 0.0, 10.1, 0.0, 0.0, 0.0, 10.000000000000002, 0.0, 0.1, 0.2, 7.3)
    private val tv = intArrayOf(0, 2, 1, 0, 1, 3, 1, 2, 3, 0, 3, 2)
    // a face plane whose u / v are not along any axis (5.8b: the native face frame is not the web build's)
    private val faceBasis = doubleArrayOf(1.5, -2.25, 3.0, 0.6, 0.8, 0.0, -0.48, 0.36, 0.8, 0.64, -0.48, 0.6)
    private val faceLoops = doubleArrayOf(1.0, 4.0, 0.0, 0.0, 4.0, 0.0, 4.0, 3.0, 0.0, 3.0)

    /** Save writes the document piece by piece (JsonOut); it has to be the very text the document's own toString gives. */
    @Test
    fun writtenInPiecesIsTheSameText() {
        val head = JSONObject().put("doc", SsDoc.docJson(model())).put("name", "a \"b\" \\ / </x> \n é مركبة").put("no", JSONObject.NULL).put("yes", true)
            .put("n", JSONArray().put(1e-9).put(3.0).put(-7).put(12345678901L)).put("empty", JSONObject()).put("none", JSONArray())
        val w = java.io.StringWriter(); JsonOut.write(head, w)
        assertEquals(head.toString(), w.toString())
    }

    private fun sketch(lines: DoubleArray, shapes: IntArray, circles: DoubleArray) = SsDoc.Sketch(lines, shapes, circles)

    private fun model(): SsDoc.Doc {
        val active = sketch(doubleArrayOf(0.0, 0.0, 12.5, 0.0, 12.5, 0.0, 12.5, 1.0 / 3), intArrayOf(4, 4),
            doubleArrayOf(3.0, 4.0, 2.236, 7.0))
        val top = SketchPlane(doubleArrayOf(0.0, 0.0, 0.0, 1.0, 0.0, 0.0, 0.0, 1.0, 0.0, 0.0, 0.0, 1.0), "Top (horizontal)", principal = 0)
        val face = SketchPlane(faceBasis, "Face of Extrusion 1", bodyId = 1, loops = faceLoops)
        val off = SketchPlane(doubleArrayOf(0.0, 0.0, 5.0, 1.0, 0.0, 0.0, 0.0, 1.0, 0.0, 0.0, 0.0, 1.0), "Offset plane (5 mm)")
        val kept = listOf(
            SsDoc.Kept(face, true, sketch(doubleArrayOf(0.5, 0.5, 1.5, 0.5), intArrayOf(1), doubleArrayOf(2.0, 1.5, 0.75, 2.0))),
            SsDoc.Kept(off, false, sketch(doubleArrayOf(-1.0, -1.0, 1.0, 1.0), intArrayOf(0), DoubleArray(0))))
        val bodies = listOf(SsDoc.Body(1, "Extrusion 1", 0x5c9eed, false, vp, tv),
            SsDoc.Body(3, "Copy 3", 0xf28c4c, true, vp.map { it + 20 }.toDoubleArray(), tv))
        return SsDoc.Doc(4, 7, active, top, kept, bodies)
    }

    private fun assertPlane(a: SketchPlane, b: SketchPlane) {
        assertArrayEquals(a.basis, b.basis, 0.0)  // stored, never worked out again (owner, 2026-11-06)
        assertEquals(a.name, b.name)
        assertEquals(a.principal, b.principal)
        assertEquals(a.bodyId, b.bodyId)
        if (a.loops == null) assertNull(b.loops) else assertArrayEquals(a.loops, b.loops, 0.0)
    }

    private fun assertSketch(a: SsDoc.Sketch, b: SsDoc.Sketch) {
        assertArrayEquals(a.lines, b.lines, 0.0)
        assertArrayEquals(a.shapes, b.shapes)
        assertArrayEquals(a.circles, b.circles, 0.0)
    }

    private fun json(bytes: ByteArray) = JSONObject(String(GZIPInputStream(bytes.inputStream()).readBytes(), Charsets.UTF_8))

    @Test
    fun nativeModelBackAsItWas() {
        val m = model()
        val bytes = SsDoc.encode("part 1", "2026-11-10T12:00:00.000Z", m)
        assertTrue("gzipped", bytes[0] == 0x1f.toByte() && bytes[1] == 0x8b.toByte())
        val f = SsDoc.decode(bytes)
        assertEquals("part 1", f.name)
        assertEquals(SsDoc.APP, f.app)
        assertEquals("mm", f.unit)
        val d = f.doc
        assertEquals(4, d.nextId)
        assertEquals(7, d.colorIdx)
        assertEquals(2, d.bodies.size)
        for (i in 0..1) {
            val a = m.bodies[i]
            val b = d.bodies[i]
            assertEquals(a.id, b.id); assertEquals(a.name, b.name); assertEquals(a.color, b.color); assertEquals(a.hidden, b.hidden)
            assertArrayEquals(a.vp, b.vp, 0.0)  // full doubles (answer 2): 10.000000000000002 stays
            assertArrayEquals(a.tv, b.tv)
        }
        assertPlane(m.plane!!, d.plane!!)
        assertSketch(m.sketch, d.sketch)  // the exact circle back (answer 3)
        assertEquals(2, d.kept.size)
        for (i in 0..1) {
            assertPlane(m.kept[i].plane, d.kept[i].plane)
            assertEquals(m.kept[i].hidden, d.kept[i].hidden)
            assertSketch(m.kept[i].sketch, d.kept[i].sketch)
        }
    }

    @Test
    fun fileAsTheWebBuildReadsIt() {
        val o = json(SsDoc.encode("model", "t", model()))
        assertEquals("solidsketch", o.getString("format"))
        assertEquals(1, o.getInt("version"))
        assertEquals("SolidSketch Android", o.getString("app"))  // answer 10
        val d = o.getJSONObject("doc")
        // a circle is its 96 lines in the file (the web build draws and uses them), after the 2 lines
        assertEquals(2 + 96, d.getJSONArray("sketchLines").length())
        val pl = d.getJSONObject("sketchPlane")
        assertEquals("top", pl.getString("key"))
        assertEquals(1.0, pl.getJSONArray("n").getDouble(2), 0.0)
        // a kept face plane: bodyId and loops in the web layout, no faceId (answer 6)
        val fp = d.getJSONArray("kept").getJSONObject(0).getJSONObject("plane")
        assertEquals(1, fp.getInt("bodyId"))
        assertTrue(!fp.has("faceId"))
        assertEquals(4, fp.getJSONArray("loops").getJSONArray(0).length())
        assertEquals(4.0, fp.getJSONArray("loops").getJSONArray(0).getJSONArray(2).getDouble(0), 0.0)
        assertEquals(1 + 96, d.getJSONArray("kept").getJSONObject(0).getJSONArray("lines").length())
        // what the web build writes when it has none
        assertEquals(0, d.getJSONArray("paths").length())
        assertEquals(0, d.getJSONArray("profiles").length())
        assertEquals(1, d.getInt("nextPathId"))
        assertEquals(1, d.getInt("nextProfileId"))
        val b = d.getJSONArray("bodies").getJSONObject(1)
        assertEquals(3, b.getInt("id")); assertTrue(b.getBoolean("hidden"))
        assertEquals(12, b.getJSONObject("shape").getJSONArray("vp").length())
    }

    @Test
    fun faceSketchKeptOnItsFacePlane() {
        // answer 4: the active sketch on a face is written as one more kept sketch on that face plane
        val m = model()
        val face = m.kept[0].plane
        val d = SsDoc.decode(SsDoc.encode("f", "t", SsDoc.Doc(m.nextId, m.colorIdx, m.sketch, face, m.kept, m.bodies))).doc
        assertNull(d.plane)
        assertTrue(d.sketch.isEmpty)
        assertEquals(3, d.kept.size)
        assertPlane(face, d.kept[2].plane)
        assertSketch(m.sketch, d.kept[2].sketch)
        assertTrue(!d.kept[2].hidden)
    }

    @Test
    fun webCircleChangedComesBackAsLines() {
        val o = json(SsDoc.encode("m", "t", model()))
        val lines = o.getJSONObject("doc").getJSONArray("sketchLines")
        lines.getJSONArray(50).getJSONArray(0).put(0, 99.0)  // the web build moved one side of the circle
        val d = SsDoc.docOf(o.getJSONObject("doc"))
        assertEquals(0, d.sketch.circleCount)
        assertEquals(98, d.sketch.lineCount)
        assertEquals(98, d.sketch.shapes.toSet().size)  // each line on its own, as a web sketch
    }

    @Test
    fun unknownPartsWrittenBackUntouched() {
        // answer 5: profiles, paths and any field a newer web build adds; a web face plane's faceId
        val doc = JSONObject("""{"v":1,"nextId":2,"colorIdx":1,"sketchLines":[],"sketchPlane":null,
            "paths":[{"id":1,"pts":[[0,0,0],[1,2,3]]}],"nextPathId":2,
            "profiles":[{"id":1,"loops":[]},{"id":2,"loops":[]}],"nextProfileId":3,"futureField":{"a":[1,2]},
            "bodies":[{"id":1,"name":"Extrusion 1","color":6069997,"hidden":false,"material":"steel","shape":{"vp":[0,0,0,1,0,0,0,1,0,0,0,1],"tv":[0,2,1,0,1,3,1,2,3,0,3,2]}}],
            "kept":[{"plane":{"origin":[0,0,1],"u":[1,0,0],"v":[0,1,0],"n":[0,0,1],"bodyId":1,"faceId":7,"loops":[[[0,0],[1,0],[0,1]]],"tilt":0.5},
                     "hidden":false,"lines":[[[0,0],[1,0]]],"label":"x"}]}""")
        val d = SsDoc.docOf(doc)
        assertArrayEquals(intArrayOf(2, 1), d.webOnly)
        assertEquals("Face of Extrusion 1", d.kept[0].plane.name)  // a web face plane has no name
        val back = SsDoc.docJson(SsDoc.Doc(d.nextId, d.colorIdx, d.sketch, d.plane, d.kept, d.bodies, d.rest))
        for (k in listOf("paths", "profiles", "futureField")) assertEquals(doc.get(k).toString(), back.get(k).toString())
        assertEquals(2, back.getInt("nextPathId"))
        assertEquals(3, back.getInt("nextProfileId"))
        val kp = back.getJSONArray("kept").getJSONObject(0)
        assertEquals("x", kp.getString("label"))
        assertEquals(7, kp.getJSONObject("plane").getInt("faceId"))
        assertEquals(0.5, kp.getJSONObject("plane").getDouble("tilt"), 0.0)
        assertEquals("steel", back.getJSONArray("bodies").getJSONObject(0).getString("material"))
    }

    @Test
    fun plainJsonOpensAndErrorsAsTheWebBuild() {
        val text = String(GZIPInputStream(SsDoc.encode("m", "t", model()).inputStream()).readBytes(), Charsets.UTF_8)
        assertEquals(2, SsDoc.decode(text.toByteArray()).doc.bodies.size)  // plain JSON opens too
        fun fails(bytes: ByteArray, message: String) {
            try { SsDoc.decode(bytes); fail("opened") } catch (e: SsDoc.Error) { assertEquals(message, e.message) }
        }
        fails("hello".toByteArray(), SsDoc.NOT_SS)
        fails("""{"format":"dxf","doc":{}}""".toByteArray(), SsDoc.NOT_SS)
        fails("""{"format":"solidsketch"}""".toByteArray(), SsDoc.NOT_SS)
        fails(byteArrayOf(0x1f, 0x8b.toByte(), 1, 2, 3), SsDoc.NOT_SS)
        fails("""{"format":"solidsketch","version":2,"doc":{}}""".toByteArray(), SsDoc.NEWER)
        val gz = ByteArrayOutputStream()
        GZIPOutputStream(gz).use { it.write("""{"format":"solidsketch","doc":{"bodies":[]}}""".toByteArray()) }
        assertEquals(0, SsDoc.decode(gz.toByteArray()).doc.bodies.size)  // no version: 1
    }

    @Test
    fun fileNamesAsTheWebBuild() {
        assertEquals("model", SsDoc.base(null))
        assertEquals("model", SsDoc.base(""))
        assertEquals("model", SsDoc.base(" .ss"))
        assertEquals("crankshaft", SsDoc.base("crankshaft.SS"))
        assertEquals("my-part-1", SsDoc.base("my/part:1"))
        assertEquals("a-b", SsDoc.base("a<>|b"))
    }

    @Test
    fun webCrankshaftGoldenFile() {
        // golden file 3 (owner, M7 answer 12): saved by the web build v27
        val file = File("../tests/models/crankshaft.ss")
        assertTrue("tests/models/crankshaft.ss is there", file.exists())
        val t0 = System.nanoTime()
        val f = SsDoc.decode(file.readBytes())
        val readMs = (System.nanoTime() - t0) / 1e6
        assertEquals("crankshaft", f.name)
        assertEquals("SolidSketch Web", f.app)
        val d = f.doc
        assertEquals(1, d.bodies.size)
        val b = d.bodies[0]
        assertEquals(1, b.id); assertEquals("Extrusion 1", b.name); assertTrue(!b.hidden)
        assertEquals(3 * 129785, b.vp.size)
        assertEquals(3 * 259606, b.tv.size)
        assertEquals(1, d.kept.size)
        assertEquals(6, d.kept[0].sketch.lineCount)
        assertEquals(0, d.kept[0].sketch.circleCount)
        assertNull(d.plane)  // a sketch plane with no lines: not applied (web applyDoc)
        assertTrue(d.nextId >= 2)
        // written by this app and read back: the same body and kept sketch
        val t1 = System.nanoTime()
        val again = SsDoc.encode("crankshaft", "t", d)
        val writeMs = (System.nanoTime() - t1) / 1e6
        val d2 = SsDoc.decode(again).doc
        assertArrayEquals(b.vp, d2.bodies[0].vp, 0.0)
        assertArrayEquals(b.tv, d2.bodies[0].tv)
        assertPlane(d.kept[0].plane, d2.kept[0].plane)
        assertSketch(d.kept[0].sketch, d2.kept[0].sketch)
        println("crankshaft.ss: read ${"%.0f".format(readMs)} ms, written ${"%.0f".format(writeMs)} ms, ${again.size} bytes (web ${file.length()})")
    }
}
