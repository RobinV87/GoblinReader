package online.goblin.reader

import kotlin.math.floor

internal object ReaderPageProgress {
    const val AUTO = 0
    const val DIGITAL = 1
    const val MINIMAL = 2
    const val MAX_EDITION_PAGES = 100000

    data class Count(val current: Int, val total: Int) {
        val remaining: Int get() = total - current
        fun label(): String = "$current / $total"
    }

    fun validFraction(value: Double?): Double? =
        value?.takeIf { it.isFinite() && it in 0.0..1.0 }

    fun validEditionCount(count: Int): Boolean = count in 1..MAX_EDITION_PAGES

    // Display the estimated current physical page, not the number of completed pages.
    fun estimatedPage(fraction: Double?, total: Int): Count? {
        val progress = validFraction(fraction) ?: return null
        if (!validEditionCount(total)) return null
        return Count((floor(progress * total).toInt() + 1).coerceIn(1, total), total)
    }

    fun screenPage(index: Int, total: Int): Count? =
        if (total > 0 && index in 0 until total) Count(index + 1, total) else null

    fun digitalLocation(position: Int?, total: Int): Count? =
        position?.takeIf { total > 0 && it in 1..total }?.let { Count(it, total) }

    fun percent(fraction: Double?): Int? =
        validFraction(fraction)?.let { floor(it * 100).toInt().coerceIn(0, 100) }

    // Only show a publisher numeric total when the full map is explicitly contiguous.
    fun contiguousPublisherTotal(labels: List<String>): Int? {
        if (labels.isEmpty()) return null
        return labels.size.takeIf { labels.withIndex().all { (i, label) -> label.toIntOrNull() == i + 1 } }
    }

    fun bookLine(mode: Int, fraction: Double?, publisherLabel: String?, publisherTotal: Int?,
                 physicalCount: Int, position: Int?, digitalTotal: Int): String? {
        if (mode == MINIMAL) return null
        if (mode != DIGITAL) {
            if (!publisherLabel.isNullOrBlank()) {
                val n = publisherLabel.toIntOrNull()
                return if (publisherTotal != null && n != null && n in 1..publisherTotal)
                    "Print p. $n / $publisherTotal · ${publisherTotal - n} left"
                else "Publisher p. $publisherLabel"
            }
            estimatedPage(fraction, physicalCount)?.let { return "Print ~p. ${it.label()} · ~${it.remaining} left" }
        }
        return digitalLocation(position, digitalTotal)?.let { "EPUB loc. ${it.label()} · ${it.remaining} left" }
    }

    const val SHOW_CHAPTER = 1
    const val SHOW_BOOK = 2
    const val SHOW_PERCENT = 4
    const val DEFAULT_FIELDS = SHOW_CHAPTER or SHOW_BOOK

    fun fields(saved: Int?, legacyMode: Int): Int =
        saved?.takeIf { it in 0..7 } ?: if (legacyMode == MINIMAL) SHOW_PERCENT else DEFAULT_FIELDS

    fun compactCount(label: String, count: Count, remaining: Boolean, estimated: Boolean = false,
                     unit: String = "pages"): String {
        val approx = if (estimated) "~" else ""
        val singular = if (unit == "pages") "page" else "location"
        return if (remaining) "$label: $approx${count.remaining} ${if (count.remaining == 1) singular else unit} left"
            else "$label: $approx${count.label()}"
    }

    fun compactBook(mode: Int, fraction: Double?, publisherLabel: String?, publisherTotal: Int?,
                    physicalCount: Int, position: Int?, digitalTotal: Int, remaining: Boolean): String? {
        if (mode != DIGITAL) {
            val page = publisherLabel?.toIntOrNull()
            if (page != null && publisherTotal != null && page in 1..publisherTotal)
                return compactCount("Book", Count(page, publisherTotal), remaining)
            if (page != null && validEditionCount(physicalCount) && page in 1..physicalCount)
                return compactCount("Book", Count(page, physicalCount), remaining)
            estimatedPage(fraction, physicalCount)?.let { return compactCount("Book", it, remaining, true) }
            if (!publisherLabel.isNullOrBlank() && !remaining) return "Book: p. $publisherLabel"
        }
        return digitalLocation(position, digitalTotal)?.let {
            compactCount("Book", it, remaining, unit = "locations")
        }
    }

}
