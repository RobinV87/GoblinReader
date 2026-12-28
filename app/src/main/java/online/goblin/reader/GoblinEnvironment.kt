package online.goblin.reader

import kotlin.math.abs

internal enum class LightBand(val label: String) {
    DARK("Dark room"), DIM("Dim room"), INDOOR("Indoor light"), BRIGHT("Bright surroundings");

    companion object {
        fun classify(lux: Float, stable: LightBand? = null): LightBand? {
            if (!lux.isFinite() || lux < 0f) return null
            // Hysteresis keeps a reading near a threshold from bouncing between bands.
            if (stable != null) {
                val retain = when (stable) {
                    DARK -> lux < 8f
                    DIM -> lux >= 3f && lux < 65f
                    INDOOR -> lux >= 40f && lux < 650f
                    BRIGHT -> lux >= 400f
                }
                if (retain) return stable
            }
            return when {
                lux < 5f -> DARK
                lux < 50f -> DIM
                lux < 500f -> INDOOR
                else -> BRIGHT
            }
        }
    }
}

/** Light sensors are on-change sensors. A candidate may mature without new events. */
internal class LightStability {
    private var stable: LightBand? = null
    private var candidate: LightBand? = null
    private var since = 0L
    private var covered = false
    fun reset() { stable = null; candidate = null; since = 0L; covered = false }
    fun proximity(near: Boolean) {
        if (near != covered) { stable = null; candidate = null; since = 0L }
        covered = near
    }
    fun accept(lux: Float, now: Long) {
        if (covered) return
        val next = LightBand.classify(lux, stable)
        if (next != candidate) { candidate = next; since = now }
        if (next == null) stable = null
    }
    // A transitioning or covered sensor must not train a profile or initiate a change.
    fun current(now: Long): LightBand? {
        val next = candidate ?: return null
        if (covered) return null
        if (next == stable) return stable
        val hold = if (next == LightBand.DARK) 12000L else 6000L
        if (now - since < hold) return null
        stable = next
        return stable
    }
}

internal enum class EnvironmentSetting(val key: String, val label: String, val min: Int, val max: Int, val tolerance: Int) {
    BRIGHTNESS("paperBrightness", "Normal brightness %", 1, 100, 5),
    MIDNIGHT_BRIGHTNESS("midnightBrightness", "Midnight brightness %", MidnightMode.MIN_BRIGHTNESS, 100, 5),
    PAPER("theme", "Paper palette", 0, ReaderThemes.labels.lastIndex, 0),
    MIDNIGHT_INK("midnightInkColor", "Midnight ink color", 0, MidnightMode.inks.lastIndex, 0);
    val automatic: Boolean get() = this == BRIGHTNESS || this == MIDNIGHT_BRIGHTNESS
    fun display(value: Int): String = when (this) {
        PAPER -> ReaderThemes.labels[value.coerceIn(0, max)]
        MIDNIGHT_INK -> MidnightMode.inks[value.coerceIn(0, max)]
        else -> "$value%"
    }
}

internal data class EnvironmentSample(val setting: EnvironmentSetting, val band: LightBand, val period: SensePeriod, val day: Long, val value: Int)
internal data class EnvironmentSuggestion(val setting: EnvironmentSetting, val band: LightBand, val period: SensePeriod, val value: Int, val days: Int, val confidence: Int)

internal object EnvironmentRules {
    fun valid(rows: List<EnvironmentSample>, day: Long): List<EnvironmentSample> =
        rows.filter { it.day in (day - 29)..day && it.value in it.setting.min..it.setting.max }
            .associateBy { listOf(it.setting, it.band, it.period, it.day) }.values.toList()

    fun suggestions(rows: List<EnvironmentSample>, band: LightBand, period: SensePeriod, day: Long): List<EnvironmentSuggestion> =
        EnvironmentSetting.entries.mapNotNull { setting ->
            val values = valid(rows, day).filter { it.setting == setting && it.band == band && it.period == period }
                .sortedBy { it.value }
            if (values.size < 3) return@mapNotNull null
            fun weight(row: EnvironmentSample) = when (day - row.day) {
                in 0L..6L -> 3
                in 7L..13L -> 2
                else -> 1
            }
            val total = values.sumOf { weight(it) }
            val candidate = if (setting.tolerance == 0) {
                values.groupBy { it.value }.maxByOrNull { (_, rows) -> rows.sumOf { weight(it) } }!!.key
            } else {
                var cumulative = 0
                values.first { cumulative += weight(it); cumulative * 2 > total }.value
            }
            val agree = values.filter { abs(it.value - candidate) <= setting.tolerance }
            val weighted = agree.sumOf { weight(it) }
            if (agree.size < 3 || agree.size * 4 < values.size * 3 || weighted * 4 < total * 3) null
            else EnvironmentSuggestion(setting, band, period, candidate, agree.size, weighted * 100 / total)
        }

    fun target(mode: SenseMode, paused: Boolean, manual: Boolean, midnight: Boolean,
               proposals: List<EnvironmentSuggestion>, approval: Int?): Int? {
        if (mode != SenseMode.ADAPT || paused || manual || approval == null) return null
        val setting = if (midnight) EnvironmentSetting.MIDNIGHT_BRIGHTNESS else EnvironmentSetting.BRIGHTNESS
        return proposals.singleOrNull { it.setting == setting && it.value == approval && it.value in setting.min..setting.max }?.value
    }

    /** At most 4 percentage points per one-second tick; no animation or reflow. */
    fun step(current: Float, target: Int): Float {
        val bounded = target.coerceIn(1, 100) / 100f
        return if (!current.isFinite() || current !in 0f..1f) bounded
        else current + (bounded - current).coerceIn(-0.04f, 0.04f)
    }
}
