package online.goblin.reader

/** Pure zoom geometry and conservative resolution policy. */
internal object ComicZoomRules {
    const val PAGE = "Page"
    const val WIDTH = "Width"
    const val HEIGHT = "Height"
    val fits = listOf(PAGE, WIDTH, HEIGHT)
    const val MIN_DETAIL_BUDGET_MIB = 32
    private const val MAX_CANVAS_AXIS = 8190f

    fun restoreFit(saved: String?, legacyWidth: Boolean): String =
        saved?.takeIf { it in fits } ?: if (legacyWidth) WIDTH else PAGE

    fun nextFit(current: String): String = fits[(fits.indexOf(current) + 1) % fits.size]

    fun fittedSize(viewWidth: Float, viewHeight: Float, ratio: Float, fit: String): Pair<Float, Float> {
        if (viewWidth <= 0f || viewHeight <= 0f || !ratio.isFinite() || ratio <= 0f) return 0f to 0f
        val width = when (fit) {
            WIDTH -> viewWidth
            HEIGHT -> viewHeight * ratio
            else -> minOf(viewWidth, viewHeight * ratio)
        }
        return width to width / ratio
    }

    // Compose layout constraints are packed integers. Bound the total unscaled
    // spread size, preserving proportions, rather than crashing on extreme strips.
    fun canvasScale(width: Float, height: Float): Float =
        (MAX_CANVAS_AXIS / maxOf(width, height, 1f)).coerceAtMost(1f)

    /** Focus is relative to viewport center, and offset is screen translation.
     * Preserve the source point beneath the focus when the scale changes.
     */
    fun anchoredOffset(offset: Float, focus: Float, oldScale: Float, newScale: Float): Float =
        focus + (offset - focus) * (newScale / oldScale)

    fun detailSide(baseSide: Int, pageCount: Int, zoom: Float, budgetMiB: Int): Int =
        if (pageCount == 1 && zoom >= 1.8f && budgetMiB >= MIN_DETAIL_BUDGET_MIB)
            maxOf(baseSide, 4096) else baseSide
}
