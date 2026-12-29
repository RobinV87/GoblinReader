package online.goblin.reader

import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.drawable.Drawable
import kotlin.math.roundToInt

internal object ReaderChromeLayout {
    fun pageInset(widthDp: Int, twoPages: Boolean): Int {
        val maxPageWidth = if (twoPages) 1440 else 760
        return ((widthDp - maxPageWidth) / 2).coerceAtLeast(0)
    }

    fun toolbarInset(widthDp: Int): Int = ((widthDp - 680) / 2).coerceAtLeast(0)
    // Seven controls need at least 7 × 48dp plus the existing 8dp padding.
    fun showSenseShortcut(widthDp: Int, requested: Boolean): Boolean = requested && widthDp >= 360
    fun toolbarTextSize(widthDp: Int): Float = if (widthDp < 360) 10f else 11f
    fun showToolLabels(widthDp: Int, fontScale: Float): Boolean =
        widthDp >= 280 && fontScale <= (if (widthDp < 360) 1.25f else if (widthDp < 480) 1.5f else 2f)
    fun progressPercent(progression: Double?): Int? =
        progression?.takeIf { it.isFinite() && it in 0.0..1.0 }?.let { (it * 100).roundToInt() }
}

internal enum class ReaderTool(val label: String, val accessibilityLabel: String) {
    LIBRARY("Library", "Back to library"),
    CONTENTS("Contents", "Table of contents"),
    SEARCH("Search", "Search in book"),
    CODEX("Codex", "Living Codex"),
    NOTES("Margins", "Bookmarks, highlights and notes"),
    SETTINGS("Aa", "Reading settings"),
    SENSE("Sense", "GoblinSense"),
}

/** Small density-independent outline icons, drawn locally without an asset dependency. */
internal class ReaderToolIcon(
    private val tool: ReaderTool,
    initialColor: Int,
    private val sizePx: Int,
) : Drawable() {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = initialColor
        style = Paint.Style.STROKE
        strokeWidth = 1.65f
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }

    override fun getIntrinsicWidth() = sizePx
    override fun getIntrinsicHeight() = sizePx
    override fun setAlpha(alpha: Int) { paint.alpha = alpha; invalidateSelf() }
    override fun setColorFilter(colorFilter: ColorFilter?) { paint.colorFilter = colorFilter; invalidateSelf() }
    @Suppress("DEPRECATION")
    override fun getOpacity() = PixelFormat.TRANSLUCENT

    override fun draw(canvas: Canvas) {
        canvas.save()
        canvas.translate(bounds.left.toFloat(), bounds.top.toFloat())
        canvas.scale(bounds.width() / 24f, bounds.height() / 24f)
        fun line(vararg xy: Float) {
            val path = Path().apply {
                moveTo(xy[0], xy[1])
                for (i in 2 until xy.size step 2) lineTo(xy[i], xy[i + 1])
            }
            canvas.drawPath(path, paint)
        }
        fun rect(l: Float, t: Float, r: Float, b: Float) =
            canvas.drawRoundRect(l, t, r, b, 1.2f, 1.2f, paint)
        when (tool) {
            ReaderTool.LIBRARY -> {
                rect(3f, 4f, 7f, 20f); rect(9f, 4f, 13f, 20f)
                line(16f, 5f, 19f, 4f, 22f, 19f, 18f, 20f, 16f, 5f)
            }
            ReaderTool.CONTENTS -> {
                for (y in listOf(5f, 12f, 19f)) {
                    canvas.drawCircle(4f, y, 0.7f, paint)
                    line(8f, y, 21f, y)
                }
            }
            ReaderTool.SEARCH -> {
                canvas.drawCircle(10f, 10f, 6f, paint)
                line(14.5f, 14.5f, 21f, 21f)
            }
            ReaderTool.CODEX -> {
                line(12f, 5f, 9f, 3f, 3f, 3f, 3f, 18f, 9f, 18f, 12f, 21f,
                    15f, 18f, 21f, 18f, 21f, 3f, 15f, 3f, 12f, 5f, 12f, 21f)
                line(6f, 8f, 9f, 8f); line(6f, 12f, 9f, 12f)
                line(15f, 8f, 18f, 8f); line(15f, 12f, 18f, 12f)
            }
            ReaderTool.NOTES -> {
                line(6f, 3f, 18f, 3f, 18f, 21f, 12f, 16f, 6f, 21f, 6f, 3f)
                line(9f, 8f, 15f, 8f); line(9f, 11f, 15f, 11f)
            }
            ReaderTool.SENSE -> {
                // Compact spark/brain motif; same local vector treatment as the other tools.
                line(12f, 3f, 9f, 7f, 5f, 8f, 3f, 12f, 5f, 16f, 9f, 17f, 12f, 21f,
                    15f, 17f, 19f, 16f, 21f, 12f, 19f, 8f, 15f, 7f, 12f, 3f)
                line(12f, 8f, 12f, 16f); line(8f, 12f, 16f, 12f)
            }
            ReaderTool.SETTINGS -> {
                line(3f, 6f, 21f, 6f); line(3f, 12f, 21f, 12f); line(3f, 18f, 21f, 18f)
                // Clear the track under each knob using an opaque fill is unnecessary:
                // the outlined squares remain distinct even on tinted paper themes.
                rect(6f, 3.8f, 10f, 8.2f); rect(14f, 9.8f, 18f, 14.2f)
                rect(8f, 15.8f, 12f, 20.2f)
            }
        }
        canvas.restore()
    }
}
