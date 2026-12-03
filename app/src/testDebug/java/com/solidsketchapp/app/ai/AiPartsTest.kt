package com.solidsketchapp.app.ai

import com.solidsketchapp.app.SsMove
import com.solidsketchapp.app.SsNative
import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import java.io.File

/** The composite tools on the APK's own sscore (build/host/jni/libsscore_jni.so from scripts/host_jni.sh; skipped without
 *  it). Answers: the owner's tests/ai/bolt/bolt-m12.ss (bolt 10,789.5 mm³, nut 1,464.6 mm³, ± 0.5 %). */
class AiPartsTest {
    @Before fun lib() = assumeTrue("run scripts/host_jni.sh", hostLib())

    companion object {
        /** libsscore_jni.so on the test's library path (AGP adds its own entries). */
        fun hostLib() = (System.getProperty("java.library.path") ?: "").split(File.pathSeparator).any { File(it, "libsscore_jni.so").isFile }
    }

    private fun vol(m: Long) = Math.abs(SsNative.volume(m))
    private fun near(want: Double, got: Double, pc: Double = 0.5) =
        assertEquals("want $want got $got", want, got, want * pc / 100)

    @Test fun hexPrismIsExact() {
        val m = AiParts.hexPrism(19.0, 8.0, 0.0, 0.0, -8.0)
        near(Math.sqrt(3.0) / 2 * 19 * 19 * 8, vol(m), 0.01)
        val bb = SsMove.bounds(m)!!
        assertEquals(21.94, bb[3] - bb[0], 0.01); assertEquals(19.0, bb[4] - bb[1], 1e-6); assertEquals(-8.0, bb[2], 1e-9)
        SsNative.free(m)
    }

    /** The ladder's independent truth (formulas / numeric integration in gen_ladder.py) for the chamfer tools. */
    @Test fun chamfersMatchTheLadderTruth() {
        val head = AiParts.chamfer(AiParts.hexPrism(19.0, 8.0), true, 19.0, 30.0)
        near(2493.64, vol(head))  // 08_head_chamfer
        val c = AiAgent.Call.Chamfer("x", 1.5, "top", 45.0)
        val cyl = SsNative.cylinder(0.0, 0.0, 0.0, 6.0, 80.0, 64)
        val (sh, _) = AiParts.change(c, cyl)!!
        near(Math.PI * 36 * 80 - 38.88, vol(sh))  // 07_shank_chamfer
        SsNative.free(head); SsNative.free(cyl); SsNative.free(sh)
    }

    @Test fun boltAndNutMatchTheOwnersFile() {
        val bolt = AiParts.hexBolt(12.0, 1.75, 80.0, 60.0, 19.0, 8.0, 1.5, 30.0)
        val nut = AiParts.hexNut(12.0, 1.75, 19.0, 7.0, 10.1, 30.0, 40.0, bolt = bolt)
        val nut2 = AiParts.hexNut(12.0, 1.75, 19.0, 7.0, 10.1, 30.0, 40.0)
        println("bolt ${AiParts.describe(bolt)}\nnut ${AiParts.describe(nut)}\nnut blank ${AiParts.describe(nut2)}")
        val bb = SsMove.bounds(bolt)!!
        assertEquals(88.0, bb[5] - bb[2], 0.01)
        near(10789.5, vol(bolt)); near(1464.6, vol(nut))
        near(1612.7, vol(nut2))  // the blank before tapping (tests/ai/ladder/09_nut_blank.json, numeric integration)
        SsNative.free(bolt); SsNative.free(nut); SsNative.free(nut2)
    }
}
