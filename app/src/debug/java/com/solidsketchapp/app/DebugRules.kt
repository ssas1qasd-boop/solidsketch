package com.solidsketchapp.app

import java.util.Locale

/** M9-C: the debug overlay's text (debug builds only). */
object DebugRules {
    fun text(drawMs: Double, gapMs: Double, javaMb: Double, nativeMb: Double, freeMb: Double, lastTiming: String): String {
        val fps = if (gapMs in 1.0..1000.0) " (%.0f fps)".format(Locale.US, 1000 / gapMs) else ""
        return "frame %.1f ms · gap %.1f ms%s\nmem java %.0f MB · native %.0f MB · free %.0f MB".format(Locale.US, drawMs, gapMs, fps, javaMb, nativeMb, freeMb) +
            if (lastTiming.isNotEmpty()) "\nlast: $lastTiming" else ""
    }
}
