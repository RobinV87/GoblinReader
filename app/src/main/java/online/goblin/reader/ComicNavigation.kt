package online.goblin.reader

/** Viewport navigation, independent of Compose and archive format.
 * Positive translation reveals the start of an image. RTL mirrors horizontal
 * reading order only; vertical reading remains top to bottom.
 */
internal object ComicNavigation {
    data class Position(val x: Float, val y: Float)
    private const val EDGE = 0.5f
    private const val STEP = 0.85f

    fun atHorizontalEdge(x: Float, limitX: Float, direction: Int, rtl: Boolean): Boolean {
        val logical = if (rtl) -x else x
        val limit = limitX.coerceAtLeast(0f)
        return when {
            direction > 0 -> logical <= -limit + EDGE
            direction < 0 -> logical >= limit - EDGE
            else -> false
        }
    }

    /** Next/previous viewport in row-major reading order, with overlap.
     * Null means the image boundary has been reached and page navigation may proceed.
     */
    fun step(
        x: Float, y: Float, limitX: Float, limitY: Float,
        viewWidth: Float, viewHeight: Float, direction: Int, rtl: Boolean
    ): Position? {
        if (direction == 0 || viewWidth <= 0f || viewHeight <= 0f) return null
        val lx = limitX.coerceAtLeast(0f)
        val ly = limitY.coerceAtLeast(0f)
        val logicalX = (if (rtl) -x else x).coerceIn(-lx, lx)
        val currentY = y.coerceIn(-ly, ly)
        val dx = (viewWidth * STEP).coerceAtLeast(1f)
        val dy = (viewHeight * STEP).coerceAtLeast(1f)
        fun position(a: Float, b: Float) = Position(if (rtl) -a else a, b)
        return if (direction > 0) {
            when {
                logicalX > -lx + EDGE -> position((logicalX - dx).coerceAtLeast(-lx), currentY)
                currentY > -ly + EDGE -> position(lx, (currentY - dy).coerceAtLeast(-ly))
                else -> null
            }
        } else {
            when {
                logicalX < lx - EDGE -> position((logicalX + dx).coerceAtMost(lx), currentY)
                currentY < ly - EDGE -> position(-lx, (currentY + dy).coerceAtMost(ly))
                else -> null
            }
        }
    }
}
