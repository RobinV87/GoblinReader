package online.goblin.reader

internal enum class MidnightPolicy { OFF, AUTOMATIC, ON }

internal object MidnightMode {
    const val DEFAULT_START = 22 * 60
    const val DEFAULT_END = 7 * 60
    const val DEFAULT_BRIGHTNESS = 10
    const val DEFAULT_INK = 75
    const val DEFAULT_DIM = 15
    const val MAX_DIM = 55
    const val MIN_BRIGHTNESS = 3
    val inks = listOf("Amber", "Soft amber", "Copper")
    private val colors = listOf(0xFFFFC078.toInt(), 0xFFFFD6A0.toInt(), 0xFFFF9966.toInt())

    fun scheduled(minute: Int, start: Int, end: Int): Boolean {
        if (minute !in 0..1439 || start !in 0..1439 || end !in 0..1439 || start == end) return false
        return if (start < end) minute in start until end else minute >= start || minute < end
    }

    fun active(policy: MidnightPolicy, minute: Int, start: Int, end: Int): Boolean = when (policy) {
        MidnightPolicy.OFF -> false
        MidnightPolicy.ON -> true
        MidnightPolicy.AUTOMATIC -> scheduled(minute, start, end)
    }

    fun policy(value: String?) = MidnightPolicy.entries.firstOrNull { it.name == value } ?: MidnightPolicy.OFF
    fun minuteLabel(minute: Int): String = "%02d:%02d".format(java.util.Locale.ROOT, minute.coerceIn(0, 1439) / 60, minute.coerceIn(0, 1439) % 60)
    fun brightness(percent: Int): Float = percent.coerceIn(MIN_BRIGHTNESS, 100) / 100f
    fun overlay(percent: Int): Int = ((percent.coerceIn(0, MAX_DIM) * 255 / 100) shl 24)
    fun ink(color: Int, intensity: Int): Int {
        val base = colors[color.coerceIn(colors.indices)]
        val level = intensity.coerceIn(45, 100)
        fun channel(shift: Int) = ((base ushr shift) and 255) * level / 100
        return (0xff shl 24) or (channel(16) shl 16) or (channel(8) shl 8) or channel(0)
    }
    fun theme(color: Int, intensity: Int, dim: Int): ReaderThemeOption {
        val ink = ink(color, intensity)
        return ReaderThemeOption("Midnight", ReaderThemeKind.DARK, 0xFF000000.toInt(), ink,
            overlay(dim), pageColor = 0xFF000000.toInt(), textColor = ink, darkChrome = true)
    }
}
