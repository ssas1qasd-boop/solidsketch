package com.solidsketchapp.app

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** Step 7.3: the autosaved model (Autosave) as the owner's M7 answer 8 says: the full .ss, no size limit, after the
 *  same changes as the web build. */
class AutosaveTest {
    @get:Rule val tmp = TemporaryFolder()

    private val vp = doubleArrayOf(0.0, 0.0, 0.0, 10.0, 0.0, 0.0, 0.0, 10.0, 0.0, 0.0, 0.0, 10.0)
    private val tv = intArrayOf(0, 2, 1, 0, 1, 3, 1, 2, 3, 0, 3, 2)

    private fun doc(points: DoubleArray = vp): SsDoc.Doc {
        val top = SketchPlane(doubleArrayOf(0.0, 0.0, 0.0, 1.0, 0.0, 0.0, 0.0, 1.0, 0.0, 0.0, 0.0, 1.0), "Top (horizontal)", principal = 0)
        val kept = listOf(SsDoc.Kept(top, false, SsDoc.Sketch(doubleArrayOf(0.0, 0.0, 1.0, 1.0), intArrayOf(0), doubleArrayOf(2.0, 2.0, 1.0, 1.0))))
        return SsDoc.Doc(3, 2, SsDoc.Sketch(doubleArrayOf(0.0, 0.0, 5.0, 0.0), intArrayOf(0), DoubleArray(0)), top, kept,
            listOf(SsDoc.Body(2, "Extrusion 2", 0xf28c4c, false, points, tv)), """{"profiles":[{"id":1}]}""")
    }

    @Test
    fun storedCopyBackAsItWas() {
        val a = Autosave(tmp.root)
        assertNull("nothing stored yet", a.read())
        assertTrue(a.write(SsDoc.encode("model", "t", doc())))
        val f = a.read()!!
        val d = f.doc
        assertEquals(1, d.bodies.size)
        assertEquals("Extrusion 2", d.bodies[0].name)
        assertArrayEquals(vp, d.bodies[0].vp, 0.0)
        assertEquals(1, d.kept.size)  // answer 8a: the full .ss, kept sketches too
        assertEquals(1, d.kept[0].sketch.circleCount)
        assertEquals(1, d.sketch.lineCount)
        assertEquals(3, d.nextId)
        assertEquals(1, d.webOnly[0])
        assertTrue("gzipped", a.file.readBytes()[0] == 0x1f.toByte())
        assertFalse("no part file left", File(tmp.root, "autosave.ss.part").exists())
    }

    @Test
    fun aStoppedWriteOrABadCopyLeavesNoHarm() {
        val a = Autosave(tmp.root)
        a.write(SsDoc.encode("model", "t", doc()))
        // a write stopped half-way: only the .part file has it; the last good copy is still read
        File(tmp.root, "autosave.ss.part").writeBytes(byteArrayOf(0x1f, 0x8b.toByte(), 1))
        assertEquals(1, a.read()!!.doc.bodies.size)
        // the next write replaces both
        assertTrue(a.write(SsDoc.encode("model", "t", doc(vp.map { it * 2 }.toDoubleArray()))))
        assertEquals(20.0, a.read()!!.doc.bodies[0].vp[3], 0.0)
        // a stored copy that cannot be read is ignored (web: corrupt or empty)
        a.file.writeBytes("not a model".toByteArray())
        assertNull(a.read())
        // a write that cannot be made is ignored too
        assertFalse(Autosave(File(tmp.root, "missing/dir")).write(byteArrayOf(1)))
    }

    @Test
    fun noSizeLimit() {
        // answer 8c: no limit (the web build drops a copy of 4,000,000 characters or more)
        val big = DoubleArray(3 * 200_000) { it * 0.123456789 }
        val a = Autosave(tmp.root)
        assertTrue(a.write(SsDoc.encode("model", "t", doc(big))))
        assertArrayEquals(big, a.read()!!.doc.bodies[0].vp, 0.0)
    }

    @Test
    fun restoredMessageAsTheWebBuild() {
        assertNull(Autosave.restoredText(0, 0))
        assertEquals("Restored 1 body from your last session", Autosave.restoredText(1, 0))
        assertEquals("Restored 2 bodies from your last session", Autosave.restoredText(2, 0))
        assertEquals("Restored 0 bodies and 1 profile from your last session", Autosave.restoredText(0, 1))
        assertEquals("Restored 3 bodies and 2 profiles from your last session", Autosave.restoredText(3, 2))
    }

    @Test
    fun savedAfterTheSameChangesAsTheWebBuild() {
        val box = Any()
        val cyl = Any()
        val doc = Any()
        val saved = listOf(box)
        // nothing changed, or only sketch lines: no save
        assertFalse(Autosave.due(false, false, listOf(box), doc, saved, doc))
        // a body added, deleted, moved (a new record), hidden (a new record): saved
        assertTrue(Autosave.due(false, false, listOf(box, cyl), doc, saved, doc))
        assertTrue(Autosave.due(false, false, emptyList(), doc, saved, doc))
        assertTrue(Autosave.due(false, false, listOf(cyl), doc, saved, doc))
        // a file opened (what it brought for the web build changed)
        assertTrue(Autosave.due(false, false, listOf(box), Any(), saved, doc))
        // Undo / Redo: always
        assertTrue(Autosave.due(true, false, listOf(box), doc, saved, doc))
        // never while a drag, an extrusion or a worker is still going
        assertFalse(Autosave.due(true, true, listOf(box, cyl), doc, saved, doc))
        // not before the start's restore is done
        assertFalse(Autosave.due(false, false, listOf(box), doc, null, null))
    }
}
