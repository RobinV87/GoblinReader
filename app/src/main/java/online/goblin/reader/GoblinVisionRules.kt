package online.goblin.reader

import kotlin.math.ceil
import kotlin.math.min

internal data class VisionPanel(val left: Float, val top: Float, val right: Float, val bottom: Float)
internal data class VisionFocus(val zoom: Float, val x: Float, val y: Float)

/** Conservative recursive full-gutter splitting on a bounded grayscale raster.
 * Not a semantic panel detector: ambiguous and borderless pages stay whole.
 */
internal object GoblinVisionRules {
    private data class Rect(val l: Int, val t: Int, val r: Int, val b: Int) {
        val w get() = r - l
        val h get() = b - t
    }
    private data class Cut(val start: Int, val end: Int)

    fun detect(width: Int, height: Int, gray: IntArray, rtl: Boolean): List<VisionPanel> {
        require(width in 1..384 && height in 1..384 && gray.size == width * height)
        if (width < 32 || height < 32) return emptyList()
        fun uniform(rect: Rect, horizontal: Boolean, line: Int): Int {
            val from = if (horizontal) rect.l else rect.t
            val until = if (horizontal) rect.r else rect.b
            var light = 0
            var dark = 0
            for (p in from until until) {
                val v = if (horizontal) gray[line * width + p] else gray[p * width + line]
                if (v >= 245) light++
                if (v <= 10) dark++
            }
            val count = until - from
            return when {
                light * 100 >= count * 97 -> 1
                dark * 100 >= count * 97 -> -1
                else -> 0
            }
        }
        fun cuts(rect: Rect, horizontal: Boolean): List<Cut> {
            val start = if (horizontal) rect.t else rect.l
            val end = if (horizontal) rect.b else rect.r
            val span = end - start
            val minimum = maxOf(2, ceil(span * .009).toInt())
            val margin = maxOf(8, ceil(span * .09).toInt())
            val out = mutableListOf<Cut>()
            var i = start
            while (i < end) {
                val tone = uniform(rect, horizontal, i)
                if (tone == 0) { i++; continue }
                val first = i
                while (i < end && uniform(rect, horizontal, i) == tone) i++
                if (i - first >= minimum && i - first <= span * .15 &&
                    first - start >= margin && end - i >= margin) out += Cut(first, i)
            }
            return out
        }
        // Strip exterior blank margins first so a white frame does not mask dark gutters.
        fun trim(rect: Rect): Rect {
            var l = rect.l; var r = rect.r; var t = rect.t; var b = rect.b
            while (t < b - 1 && uniform(rect, true, t) != 0 && t - rect.t < rect.h / 8) t++
            while (b > t + 1 && uniform(rect, true, b - 1) != 0 && rect.b - b < rect.h / 8) b--
            val vertical = Rect(l,t,r,b)
            while (l < r - 1 && uniform(vertical, false, l) != 0 && l - rect.l < rect.w / 8) l++
            while (r > l + 1 && uniform(vertical, false, r - 1) != 0 && rect.r - r < rect.w / 8) r--
            return Rect(l,t,r,b)
        }
        val root = trim(Rect(0,0,width,height))
        val found = mutableListOf<Rect>()
        fun split(rect: Rect, depth: Int) {
            if (depth >= 5 || found.size >= 24) { found += rect; return }
            // Prefer horizontal rows; only then split columns in reading direction.
            val horizontal = cuts(rect, true)
            val vertical = if (horizontal.isEmpty()) cuts(rect, false) else emptyList()
            val chosen = horizontal.ifEmpty { vertical }
            if (chosen.isEmpty()) { found += rect; return }
            val rows = horizontal.isNotEmpty()
            val children = mutableListOf<Rect>()
            var cursor = if (rows) rect.t else rect.l
            for (cut in chosen) {
                children += if (rows) Rect(rect.l,cursor,rect.r,cut.start) else Rect(cursor,rect.t,cut.start,rect.b)
                cursor = cut.end
            }
            children += if (rows) Rect(rect.l,cursor,rect.r,rect.b) else Rect(cursor,rect.t,rect.r,rect.b)
            if (children.any { it.w < maxOf(8, ceil(width * .07).toInt()) || it.h < maxOf(8, ceil(height * .07).toInt()) }) { found += rect; return }
            (if (!rows && rtl) children.reversed() else children).forEach { split(it, depth + 1) }
        }
        split(root,0)
        if (found.size !in 2..24) return emptyList()
        // Reject mostly blank leaves and implausibly tiny panels rather than skipping artwork.
        if (found.any { rect ->
            var ink = 0
            for (y in rect.t until rect.b) for (x in rect.l until rect.r) {
                val v = gray[y*width+x]
                if (v in 11..244) ink++
            }
            ink < rect.w * rect.h * .04
        }) return emptyList()
        return found.map { VisionPanel(it.l.toFloat()/width,it.t.toFloat()/height,it.r.toFloat()/width,it.b.toFloat()/height) }
    }

    fun focus(panel: VisionPanel, width: Float, height: Float, viewWidth: Float, viewHeight: Float): VisionFocus {
        val w = ((panel.right - panel.left) * width).coerceAtLeast(1f)
        val h = ((panel.bottom - panel.top) * height).coerceAtLeast(1f)
        val zoom = min(viewWidth / (w * 1.08f), viewHeight / (h * 1.08f)).coerceIn(1f, 5f)
        val x = (.5f - (panel.left + panel.right)/2f) * width * zoom
        val y = (.5f - (panel.top + panel.bottom)/2f) * height * zoom
        return VisionFocus(zoom,x,y)
    }
}
