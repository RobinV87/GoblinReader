package online.goblin.reader

internal object ComicReadingRules {
    val layouts = listOf("Auto", "Single", "Spread", "Scroll")
    val papers = listOf("Original", "Carta", "Kaleido")
    const val MAX_PIXELS = 6_000_000L
    const val MAX_SIDE = 3072
    const val MAX_SOURCE_SIDE = 100_000

    /** Fixed reading groups make next/previous reversible. The cover is always separate
     * by default; optional declared double pages are also kept intact. */
    fun groups(count: Int, spread: Boolean, separateCover: Boolean, singlePages: Set<Int> = emptySet()): List<List<Int>> {
        if (count <= 0) return emptyList()
        val out = ArrayList<List<Int>>(count)
        var page = 0
        while (page < count) {
            val pair = spread && !(separateCover && page == 0) &&
                page !in singlePages && page + 1 < count && page + 1 !in singlePages
            out.add(if (pair) listOf(page, page + 1) else listOf(page))
            page += if (pair) 2 else 1
        }
        return out
    }

    fun groupIndex(groups: List<List<Int>>, page: Int): Int {
        if (groups.isEmpty()) return 0
        val p = page.coerceIn(0, groups.last().last())
        // Groups are ordered, contiguous, non-overlapping reading ranges.
        var low = 0
        var high = groups.lastIndex
        while (low < high) {
            val mid = (low + high) ushr 1
            if (groups[mid].last() < p) low = mid + 1 else high = mid
        }
        return low
    }

    fun target(groups: List<List<Int>>, page: Int, direction: Int): Int {
        if (groups.isEmpty()) return 0
        val current = groupIndex(groups, page)
        val next = (current + direction.coerceIn(-1, 1)).coerceIn(groups.indices)
        return if (next == current) page.coerceIn(0, groups.last().last()) else groups[next].first()
    }

    fun visualPages(group: List<Int>, rtl: Boolean): List<Int> = if (rtl) group.reversed() else group
    fun tapDirection(fraction: Float, rtl: Boolean): Int =
        if (fraction in 0.30f..0.70f) 0 else if ((fraction > 0.70f) != rtl) 1 else -1

    fun sample(width: Int, height: Int, maxSide: Int): Int {
        require(width in 1..MAX_SOURCE_SIDE && height in 1..MAX_SOURCE_SIDE) { "Invalid comic image dimensions" }
        val side = maxSide.coerceIn(64, MAX_SIDE)
        var sample = 1
        fun scaled(value: Int): Long = (value.toLong() + sample - 1) / sample
        while (maxOf(scaled(width), scaled(height)) > side || scaled(width) * scaled(height) > MAX_PIXELS) sample *= 2
        return sample
    }

    fun fittedSize(viewWidth: Float, viewHeight: Float, ratio: Float, widthFit: Boolean): Pair<Float, Float> {
        if (viewWidth <= 0 || viewHeight <= 0 || !ratio.isFinite() || ratio <= 0) return 0f to 0f
        val width = if (widthFit) viewWidth else minOf(viewWidth, viewHeight * ratio)
        return width to width / ratio
    }

    fun panLimit(content: Float, viewport: Float, zoom: Float): Float =
        ((content * zoom.coerceIn(1f, 5f) - viewport) / 2f).coerceAtLeast(0f)
}
