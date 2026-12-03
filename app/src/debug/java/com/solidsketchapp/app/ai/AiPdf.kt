package com.solidsketchapp.app.ai

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.Build
import android.os.ParcelFileDescriptor

/** PDF attachments for the AI chat (owner 2026-12-03): the chat's "+" accepts application/pdf.
 *  Android's own PdfRenderer (no new dependency) draws each page as a picture for the model; on Android 15+ (API 35)
 *  it also gives the page's real text with its position, so the model gets the numbers as text and never reads them
 *  from pixels. Big pages are also cut into [TILES] x [TILES] overlapping crops, because a whole sheet loses small text. */
object AiPdf {
    const val MAX_PAGES = 12
    const val PAGE_PX = 1024      // longest side of the whole-page picture
    const val TILES = 2           // 2 x 2 crops per page at double resolution

    data class TextItem(val text: String, val x: Float, val y: Float, val w: Float, val h: Float)
    data class Page(val index: Int, val picture: Bitmap, val crops: List<Bitmap>, val text: List<TextItem>)

    fun read(ctx: Context, uri: Uri): List<Page> {
        val pfd: ParcelFileDescriptor = ctx.contentResolver.openFileDescriptor(uri, "r") ?: return emptyList()
        pfd.use { fd ->
            PdfRenderer(fd).use { pdf ->
                val out = ArrayList<Page>()
                for (i in 0 until minOf(pdf.pageCount, MAX_PAGES)) {
                    pdf.openPage(i).use { p ->
                        val whole = render(p, PAGE_PX)
                        val big = render(p, PAGE_PX * TILES)
                        val crops = ArrayList<Bitmap>()
                        val cw = big.width / TILES; val ch = big.height / TILES
                        val ox = cw / 8; val oy = ch / 8  // a little overlap so no text is cut in half
                        for (r in 0 until TILES) for (c in 0 until TILES) {
                            val x = maxOf(0, c * cw - ox); val y = maxOf(0, r * ch - oy)
                            crops += Bitmap.createBitmap(big, x, y, minOf(cw + 2 * ox, big.width - x), minOf(ch + 2 * oy, big.height - y))
                        }
                        big.recycle()
                        out += Page(i, whole, crops, text(p))
                    }
                }
                return out
            }
        }
    }

    private fun render(p: PdfRenderer.Page, longest: Int): Bitmap {
        val s = longest.toFloat() / maxOf(p.width, p.height)
        val bmp = Bitmap.createBitmap((p.width * s).toInt().coerceAtLeast(1), (p.height * s).toInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888)
        bmp.eraseColor(Color.WHITE)
        p.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
        return bmp
    }

    /** The page text with positions (PDF points, origin top-left). Empty before Android 15. */
    private fun text(p: PdfRenderer.Page): List<TextItem> {
        if (Build.VERSION.SDK_INT < 35) return emptyList()
        return try {
            p.textContents.flatMap { c ->
                val b = c.bounds
                if (b.isEmpty()) listOf(TextItem(c.text, 0f, 0f, 0f, 0f))
                else listOf(TextItem(c.text, b[0].left, b[0].top, b[0].width(), b[0].height()))
            }
        } catch (e: Throwable) { emptyList() }
    }

    /** The text list as the model reads it: one line per item, "p<page> (x,y): text". */
    fun textBlock(pages: List<Page>): String = buildString {
        for (pg in pages) for (t in pg.text) if (t.text.isNotBlank())
            append("p").append(pg.index + 1).append(" (").append(t.x.toInt()).append(',').append(t.y.toInt()).append("): ")
                .append(t.text.replace('\n', ' ').trim()).append('\n')
    }
}
