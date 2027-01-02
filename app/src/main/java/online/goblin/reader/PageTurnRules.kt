package online.goblin.reader

internal data class ComicPageTurn(val page: Int, val direction: Int)

internal object PageTurnRules {
    const val COMIC_DURATION_MS = 180
    private const val GESTURE_WINDOW_MS = 1500L

    fun recentTouch(gestureAt: Long, now: Long): Boolean =
        gestureAt > 0L && now >= gestureAt && now - gestureAt <= GESTURE_WINDOW_MS

    // Forward enters from the right in LTR and from the left in RTL.
    // The short travel is capped to avoid long motion on tablets.
    fun comicOffset(direction: Int, rtl: Boolean, width: Float, cap: Float): Float {
        if (direction == 0 || !width.isFinite() || !cap.isFinite() || width <= 0f || cap <= 0f) return 0f
        val sign = if ((direction > 0) != rtl) 1f else -1f
        return sign * minOf(width * .12f, cap)
    }
}
