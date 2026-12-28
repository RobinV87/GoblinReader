package online.goblin.reader

import kotlin.math.ceil
import kotlin.math.roundToInt

internal data class PaceAnchor(val fraction: Double, val words: Int)
internal data class PacePosition(val resource: Int, val words: Int, val sectionEnd: Int, val bookEnd: Int)
internal data class PaceSection(val resource: Int, val href: String, val offset: Int, val words: Int, val anchors: List<PaceAnchor>)

/** Approximate word offsets from actual indexed text and resource progression anchors. */
internal class PaceIndex private constructor(private val sections: List<PaceSection>, private val total: Int) {
    fun position(href: String, fraction: Double?): PacePosition? {
        if (fraction == null || !fraction.isFinite() || fraction !in 0.0..1.0) return null
        val section = sections.filter { ReaderSearch.hrefMatches(it.href, href) }.singleOrNull() ?: return null
        if (section.anchors.size < 2 || section.words == 0) return null
        val lower = section.anchors.lastOrNull { it.fraction <= fraction } ?: section.anchors.first()
        val upper = section.anchors.firstOrNull { it.fraction >= fraction } ?: section.anchors.last()
        val local = if (upper.fraction == lower.fraction) lower.words else
            (lower.words + (upper.words - lower.words) * (fraction - lower.fraction) / (upper.fraction - lower.fraction)).roundToInt()
        return PacePosition(section.resource, section.offset + local.coerceIn(0, section.words), section.offset + section.words, total)
    }
    companion object {
        private val word = Regex("[\\p{L}\\p{N}]+(?:['’\\-][\\p{L}\\p{N}]+)*")
        fun build(elements: List<IndexedTextElement>, descriptors: List<ResourceDescriptor>): PaceIndex {
            val groups = elements.groupBy { it.resourceIndex }
            var offset = 0
            val sections = descriptors.sortedBy { it.index }.map { resource ->
                var count = 0
                val anchors = mutableListOf<PaceAnchor>()
                groups[resource.index].orEmpty().sortedBy { it.ordinal }.forEach { element ->
                    val fraction = element.progression
                    if (fraction != null && fraction.isFinite() && fraction in 0.0..1.0)
                        anchors += PaceAnchor(fraction, count)
                    if (!element.role.contains("accessibility", ignoreCase = true))
                        count += word.findAll(element.text).count()
                }
                val unique = anchors.distinctBy { it.fraction }
                val usable = unique.size >= 2 && unique.last().fraction - unique.first().fraction >= 0.20 &&
                    unique.zipWithNext().all { (a, b) -> b.fraction > a.fraction && b.words >= a.words }
                val calibrated = if (usable) (listOf(PaceAnchor(0.0, 0)) +
                    unique.filter { it.fraction > 0.0 && it.fraction < 1.0 } + PaceAnchor(1.0, count)) else emptyList()
                PaceSection(resource.index, resource.href, offset, count, calibrated).also { offset += count }
            }
            return PaceIndex(sections, offset)
        }
    }
}

internal data class PaceInterval(val words: Int, val millis: Long)
internal data class PaceSample(val book: String, val day: Long, val words: Int, val millis: Long)
internal data class PaceRate(val wpm: Int, val samples: Int, val words: Int, val bookSpecific: Boolean) {
    val confidence: String get() = if (samples >= 20 && words >= 2000) "Established" else "Learning"
}

internal object PaceRules {
    fun interval(previous: PacePosition, next: PacePosition, millis: Long, pageGesture: Boolean): PaceInterval? {
        if (!pageGesture || previous.resource != next.resource || millis !in 5000L..180000L) return null
        val words = next.words - previous.words
        if (words !in 20..900) return null
        val wpm = words * 60000.0 / millis
        return if (wpm in 60.0..650.0) PaceInterval(words, millis) else null
    }
    fun valid(rows: List<PaceSample>, today: Long): List<PaceSample> = rows.filter {
        it.book.matches(Regex("[a-f0-9]{64}")) && it.day in (today - 29)..today &&
            it.words in 20..900 && it.millis in 5000L..180000L &&
            it.words * 60000.0 / it.millis in 60.0..650.0
    }.takeLast(240)
    fun rate(rows: List<PaceSample>, book: String, today: Long): PaceRate? {
        val valid = valid(rows, today)
        fun calculate(samples: List<PaceSample>, specific: Boolean): PaceRate? {
            val words = samples.sumOf { it.words }
            val millis = samples.sumOf { it.millis }
            if (samples.size < 5 || words < 400 || millis < 90000) return null
            return PaceRate((words * 60000.0 / millis).roundToInt(), samples.size, words, specific)
        }
        return calculate(valid.filter { it.book == book }, true) ?: calculate(valid, false)
    }
    fun minutes(words: Int, rate: PaceRate): Int = if (words <= 0) 0 else ceil(words.toDouble() / rate.wpm).toInt()
    fun label(minutes: Int): String = when {
        minutes == 0 -> "0 min"
        minutes < 60 -> "$minutes min"
        else -> (minutes / 60).toString() + "h " + (minutes % 60) + "m"
    }
}

/** Foreground-only monotonic timer. Non-gesture navigation resets the baseline. */
internal class PaceTracker {
    private var previous: PacePosition? = null
    private var at = 0L
    fun reset() { previous = null; at = 0L }
    fun advance(position: PacePosition?, now: Long, pageGesture: Boolean): PaceInterval? {
        if (position == null) { reset(); return null }
        val prior = previous
        if (prior == position) return null
        val elapsed = now - at
        previous = position
        at = now
        return prior?.let { PaceRules.interval(it, position, elapsed, pageGesture) }
    }
}
