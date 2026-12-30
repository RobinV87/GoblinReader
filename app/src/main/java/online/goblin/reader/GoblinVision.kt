package online.goblin.reader

import android.graphics.Bitmap
import kotlin.math.roundToInt

internal object GoblinVision {
    fun scan(bitmap: Bitmap, rtl: Boolean): List<VisionPanel> {
        val scale = (384f / maxOf(bitmap.width, bitmap.height)).coerceAtMost(1f)
        val width = (bitmap.width * scale).roundToInt().coerceAtLeast(1)
        val height = (bitmap.height * scale).roundToInt().coerceAtLeast(1)
        val sample = Bitmap.createScaledBitmap(bitmap, width, height, true)
        try {
            val pixels = IntArray(width * height)
            sample.getPixels(pixels, 0, width, 0, 0, width, height)
            for (i in pixels.indices) {
                val color = pixels[i]
                val a = color ushr 24
                val r = color ushr 16 and 255
                val g = color ushr 8 and 255
                val b = color and 255
                val luma = (r*77 + g*150 + b*29) ushr 8
                pixels[i] = (luma*a + 255*(255-a))/255
            }
            return GoblinVisionRules.detect(width,height,pixels,rtl)
        } finally {
            if (sample !== bitmap) sample.recycle()
        }
    }
}
