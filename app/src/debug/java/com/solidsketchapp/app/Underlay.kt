package com.solidsketchapp.app

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.opengl.GLES30
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max

/**
 * A drawing laid on Plan, Front or Side to shape a body on (docs/CLAY.md): up to [MAX] at once, each with its own scale and
 * place. One is never changed: a change makes a new one, so an undo step keeps the list as it was. Kept in the .ss file in
 * the document's "underlays".
 *
 * [size]: how many mm of the model the picture's width covers. ([du], [dv]): the picture's middle on the plane. [off]: how far
 * the picture stands from the plane along its normal (seen square on it makes no difference). [lines]: a line drawing on
 * white paper, only its ink is drawn (over the bodies when seen square on).
 */
class Underlay(val pic: Pic, val plane: Int, val size: Double, val du: Double = 0.0, val dv: Double = 0.0, val off: Double = 0.0,
               val opacity: Double = 0.85, val hidden: Boolean = false, val lines: Boolean = true) {
    /** The picture as its PNG / JPEG file; shared by every copy of an underlay. [paperMm]: a PDF page's width on paper, else 0. */
    class Pic(val file: ByteArray, val w: Int, val h: Int, val paperMm: Double, val name: String) {
        private var ink: Ink? = null
        /** Its lines, for Snap; on a worker the first time. */
        @Synchronized fun ink(): Ink = ink ?: run {
            val bm = BitmapFactory.decodeByteArray(file, 0, file.size) ?: error("The drawing could not be read")
            val px = IntArray(bm.width * bm.height)
            bm.getPixels(px, 0, bm.width, 0, 0, bm.width, bm.height)
            Ink.of(px, bm.width, bm.height).also { bm.recycle(); ink = it }
        }
    }

    fun with(plane: Int = this.plane, size: Double = this.size, du: Double = this.du, dv: Double = this.dv, off: Double = this.off,
             opacity: Double = this.opacity, hidden: Boolean = this.hidden, lines: Boolean = this.lines) =
        Underlay(pic, plane, size, du, dv, off, opacity, hidden, lines)

    val height get() = size * pic.h / pic.w
    /** 1 : this, for a PDF page (0: a picture has no paper size). */
    val scale get() = if (pic.paperMm > 0) size / pic.paperMm else 0.0

    /** The four corners in the plane, in strip order: bottom left, bottom right, top left, top right. */
    fun corners(): DoubleArray {
        val a = size / 2; val b = height / 2
        return doubleArrayOf(du - a, dv - b, du + a, dv - b, du - a, dv + b, du + a, dv + b)
    }

    /** The picture point now at (u, v) becomes the plane's origin. */
    fun originAt(u: Double, v: Double) = with(du = du - u, dv = dv - v)

    /** The two picture points now at (u0, v0) and (u1, v1) become [mm] apart; the first stays where it is. Null: the points are one. */
    fun realSize(u0: Double, v0: Double, u1: Double, v1: Double, mm: Double): Underlay? {
        val d = hypot(u1 - u0, v1 - v0)
        if (d < 1e-6 || mm <= 0) return null
        val k = mm / d
        return with(size = size * k, du = u0 + (du - u0) * k, dv = v0 + (dv - v0) * k)
    }

    /** Scaled about the plane's origin, so a set origin stays. */
    fun sized(mm: Double) = with(size = mm, du = du * mm / size, dv = dv * mm / size)

    fun json(): JSONObject = JSONObject().put("name", pic.name).put("w", pic.w).put("h", pic.h).put("paper", pic.paperMm)
        .put("plane", plane).put("size", size).put("du", du).put("dv", dv).put("off", off).put("opacity", opacity)
        .put("hidden", hidden).put("lines", lines).put("data", Base64.encodeToString(pic.file, Base64.NO_WRAP))

    companion object {
        const val MAX = 8
        const val KEY = "underlays"
        val NAMES = listOf("Plan", "Front", "Side")
        const val PX = 4096

        fun write(l: List<Underlay>) = JSONArray().apply { for (u in l) put(u.json()) }

        /** From the document's own field; a broken entry is left out. */
        fun read(a: JSONArray?): List<Underlay> {
            val out = ArrayList<Underlay>()
            for (i in 0 until (a?.length() ?: 0)) runCatching {
                val o = a!!.getJSONObject(i)
                val u = Underlay(Pic(Base64.decode(o.getString("data"), Base64.DEFAULT), o.getInt("w"), o.getInt("h"), o.optDouble("paper", 0.0), o.optString("name", "")),
                    o.getInt("plane"), o.getDouble("size"), o.optDouble("du", 0.0), o.optDouble("dv", 0.0), o.optDouble("off", 0.0),
                    o.optDouble("opacity", 0.85), o.optBoolean("hidden", false), o.optBoolean("lines", true))
                if (u.plane in 0..2 && u.pic.w > 0 && u.pic.h > 0 && u.size > 0) out.add(u)
            }
            return out
        }

        /** On a worker: a picture file as it is (its size read), or one page of a PDF drawn [PX] pixels on its long side. */
        fun picture(bytes: ByteArray, name: String): Pic {
            val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, o)
            if (o.outWidth <= 0) error("not an image")
            if (max(o.outWidth, o.outHeight) <= PX) return Pic(bytes, o.outWidth, o.outHeight, 0.0, name)
            val bm = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: error("not an image")
            val k = PX.toDouble() / max(bm.width, bm.height)
            return png(Bitmap.createScaledBitmap(bm, (bm.width * k).toInt(), (bm.height * k).toInt(), true), 0.0, name)
        }

        fun page(file: java.io.File, page: Int, name: String): Pic =
            android.os.ParcelFileDescriptor.open(file, android.os.ParcelFileDescriptor.MODE_READ_ONLY).use { fd ->
                android.graphics.pdf.PdfRenderer(fd).use { d ->
                    d.openPage(page.coerceIn(0, d.pageCount - 1)).use { pg ->
                        // PdfRenderer gives the page's size in whole points: the pixels keep that ratio, so nothing is stretched
                        val s = PX.toDouble() / max(pg.width, pg.height)
                        val bm = Bitmap.createBitmap((pg.width * s).toInt(), (pg.height * s).toInt(), Bitmap.Config.ARGB_8888)
                        bm.eraseColor(android.graphics.Color.WHITE)
                        pg.render(bm, null, null, android.graphics.pdf.PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                        png(bm, RefImageRules.paperMm(pg.width), "$name · ${page + 1}")
                    }
                }
            }
        fun pages(file: java.io.File): Int =
            android.os.ParcelFileDescriptor.open(file, android.os.ParcelFileDescriptor.MODE_READ_ONLY).use { fd -> android.graphics.pdf.PdfRenderer(fd).use { it.pageCount } }

        private fun png(bm: Bitmap, paper: Double, name: String): Pic {
            val out = java.io.ByteArrayOutputStream()
            bm.compress(Bitmap.CompressFormat.PNG, 100, out)
            val p = Pic(out.toByteArray(), bm.width, bm.height, paper, name)
            bm.recycle()
            return p
        }
    }
}

/** Draws the underlays, on the drawing thread: one texture per picture, made when it is first shown. */
class UnderlayGl {
    private val tex = HashMap<Underlay.Pic, Int>()   // ink only (one byte a pixel) or the picture's colours
    private val inkOf = HashMap<Underlay.Pic, Boolean>()
    private var program = 0
    private val uv = floats(floatArrayOf(0f, 1f, 1f, 1f, 0f, 0f, 1f, 0f))

    /** The surface was made anew: the old textures are gone with it. */
    fun reset(program: Int) { this.program = program; tex.clear(); inkOf.clear() }

    /** [front]: only the ones seen square on, over everything; else the rest, hidden behind bodies like any solid thing. */
    fun draw(list: List<Underlay>, viewProj: FloatArray, dir: DoubleArray, front: Boolean) {
        val used = list.map { it.pic }.toSet()
        for (p in tex.keys.filter { it !in used }) { GLES30.glDeleteTextures(1, intArrayOf(tex.remove(p)!!), 0); inkOf.remove(p) }
        val now = list.filter { u -> !u.hidden && (front || !SsFold.onlyFacing) && (u.lines && facing(u.plane, dir)) == front }
        if (now.isEmpty()) return
        GLES30.glUseProgram(program)
        GLES30.glUniformMatrix4fv(GLES30.glGetUniformLocation(program, "uViewProj"), 1, false, viewProj, 0)
        GLES30.glUniform1i(GLES30.glGetUniformLocation(program, "uTex"), 0)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
        GLES30.glEnable(GLES30.GL_BLEND)
        GLES30.glBlendFunc(GLES30.GL_SRC_ALPHA, GLES30.GL_ONE_MINUS_SRC_ALPHA)
        GLES30.glDisable(GLES30.GL_CULL_FACE)
        if (front) GLES30.glDisable(GLES30.GL_DEPTH_TEST)
        GLES30.glDepthMask(false)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, 0)
        for (u in now) {
            if (inkOf[u.pic] != u.lines) load(u)
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, tex[u.pic] ?: continue)
            GLES30.glUniform1f(GLES30.glGetUniformLocation(program, "uOpacity"), u.opacity.toFloat())
            GLES30.glUniform1f(GLES30.glGetUniformLocation(program, "uInk"), if (u.lines) 1f else 0f)
            val b = SsView.planeBasis(u.plane)
            val c = u.corners()
            val p = FloatArray(12) { i -> val k = i / 3; val d = i % 3; (b[d] + b[3 + d] * c[2 * k] + b[6 + d] * c[2 * k + 1] + b[9 + d] * u.off).toFloat() }
            GLES30.glEnableVertexAttribArray(0)
            GLES30.glVertexAttribPointer(0, 3, GLES30.GL_FLOAT, false, 0, floats(p))
            GLES30.glEnableVertexAttribArray(1)
            GLES30.glVertexAttribPointer(1, 2, GLES30.GL_FLOAT, false, 0, uv)
            GLES30.glDrawArrays(GLES30.GL_TRIANGLE_STRIP, 0, 4)
            GLES30.glDisableVertexAttribArray(1)
        }
        GLES30.glDepthMask(true)
        GLES30.glEnable(GLES30.GL_DEPTH_TEST)
        // culling stays off, as without a drawing: the cage's lines and the gizmo's arrows, drawn next, are bands seen from either side
    }

    private fun load(u: Underlay) {
        val bm = BitmapFactory.decodeByteArray(u.pic.file, 0, u.pic.file.size) ?: return
        val t = tex[u.pic] ?: IntArray(1).also { GLES30.glGenTextures(1, it, 0) }[0]
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, t)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR_MIPMAP_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)
        if (u.lines) {  // how dark each pixel is: a quarter of the memory of its colours
            val row = IntArray(bm.width)
            val ink = ByteBuffer.allocateDirect(bm.width * bm.height)
            for (y in 0 until bm.height) {
                bm.getPixels(row, 0, bm.width, 0, y, bm.width, 1)
                for (c in row) {
                    val light = ((c shr 16 and 255) * 77 + (c shr 8 and 255) * 150 + (c and 255) * 29) shr 8
                    ink.put(((255 - light) * (c ushr 24) / 255).toByte())
                }
            }
            ink.position(0)
            GLES30.glPixelStorei(GLES30.GL_UNPACK_ALIGNMENT, 1)
            GLES30.glTexImage2D(GLES30.GL_TEXTURE_2D, 0, GLES30.GL_R8, bm.width, bm.height, 0, GLES30.GL_RED, GLES30.GL_UNSIGNED_BYTE, ink)
            GLES30.glPixelStorei(GLES30.GL_UNPACK_ALIGNMENT, 4)
        } else android.opengl.GLUtils.texImage2D(GLES30.GL_TEXTURE_2D, 0, bm, 0)
        GLES30.glGenerateMipmap(GLES30.GL_TEXTURE_2D)
        bm.recycle()
        tex[u.pic] = t
        inkOf[u.pic] = u.lines
    }

    companion object {
        /** Seen square on (within about 6 degrees), from either side: the view a drawing is read in. */
        fun facing(plane: Int, dir: DoubleArray): Boolean {
            val b = SsView.planeBasis(plane)
            val n = max(1e-12, hypot(hypot(dir[0], dir[1]), dir[2]))
            return abs(b[9] * dir[0] + b[10] * dir[1] + b[11] * dir[2]) / n > 0.995
        }
        private fun floats(a: FloatArray) = ByteBuffer.allocateDirect(a.size * 4).order(ByteOrder.nativeOrder()).asFloatBuffer().apply { put(a); position(0) }
        const val FS = """#version 300 es
precision mediump float;
uniform sampler2D uTex;
uniform float uOpacity;
uniform float uInk;
in vec2 vUv;
out vec4 frag;
void main() {
    vec4 c = texture(uTex, vUv);
    frag = uInk > 0.5 ? vec4(0.90, 0.10, 0.45, min(1.0, c.r * 1.8) * uOpacity) : vec4(c.rgb, c.a * uOpacity);
}
"""
    }
}
