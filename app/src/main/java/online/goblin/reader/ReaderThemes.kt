package online.goblin.reader

/**
 * Reader appearance options in persisted-preference order.
 *
 * Indices 0-6 are the themes shipped before Paper Mode and must not be
 * reordered: existing installs and backups store the selected index.
 * Paper Mode themes are appended so those saved choices keep their meaning.
 */
internal enum class ReaderThemeKind { LIGHT, DARK, SEPIA }

internal data class ReaderThemeOption(
    val label: String,
    val kind: ReaderThemeKind,
    val chromeBackgroundColor: Int,
    val chromeForegroundColor: Int,
    val overlayColor: Int,
    val pageColor: Int? = null,
    val textColor: Int? = null,
    val darkChrome: Boolean = false,
)

internal object ReaderThemes {
    val options: List<ReaderThemeOption> = listOf(
        ReaderThemeOption(
            label = "Light",
            kind = ReaderThemeKind.LIGHT,
            chromeBackgroundColor = 0xFFFAFAF8.toInt(),
            chromeForegroundColor = 0xFF252525.toInt(),
            overlayColor = 0x00000000,
        ),
        ReaderThemeOption(
            label = "Dark",
            kind = ReaderThemeKind.DARK,
            chromeBackgroundColor = 0xFF171717.toInt(),
            chromeForegroundColor = 0xFFE8E8E8.toInt(),
            overlayColor = 0x00000000,
            darkChrome = true,
        ),
        ReaderThemeOption(
            label = "Sepia",
            kind = ReaderThemeKind.SEPIA,
            chromeBackgroundColor = 0xFFF4ECD8.toInt(),
            chromeForegroundColor = 0xFF403322.toInt(),
            overlayColor = 0x00000000,
        ),
        ReaderThemeOption(
            label = "E Ink Carta",
            kind = ReaderThemeKind.LIGHT,
            chromeBackgroundColor = 0xFFFAFAF8.toInt(),
            chromeForegroundColor = 0xFF252525.toInt(),
            overlayColor = 0x20A0A095,
        ),
        ReaderThemeOption(
            label = "Warm Paper",
            kind = ReaderThemeKind.SEPIA,
            chromeBackgroundColor = 0xFFF4ECD8.toInt(),
            chromeForegroundColor = 0xFF403322.toInt(),
            overlayColor = 0x18B99B65,
        ),
        ReaderThemeOption(
            label = "E Ink Night",
            kind = ReaderThemeKind.DARK,
            chromeBackgroundColor = 0xFF171717.toInt(),
            chromeForegroundColor = 0xFFE8E8E8.toInt(),
            overlayColor = 0x126E7869,
            darkChrome = true,
        ),
        ReaderThemeOption(
            label = "Classic Paperback",
            kind = ReaderThemeKind.SEPIA,
            chromeBackgroundColor = 0xFFF4ECD8.toInt(),
            chromeForegroundColor = 0xFF403322.toInt(),
            overlayColor = 0x10C3A06B,
        ),
        ReaderThemeOption(
            label = "Paper",
            kind = ReaderThemeKind.LIGHT,
            chromeBackgroundColor = 0xFFF3EEE3.toInt(),
            chromeForegroundColor = 0xFF24221E.toInt(),
            overlayColor = 0x00000000,
            pageColor = 0xFFF3EEE3.toInt(),
            textColor = 0xFF24221E.toInt(),
        ),
        ReaderThemeOption(
            label = "Old Paper",
            kind = ReaderThemeKind.SEPIA,
            chromeBackgroundColor = 0xFFEAD9B8.toInt(),
            chromeForegroundColor = 0xFF332719.toInt(),
            overlayColor = 0x00000000,
            pageColor = 0xFFEAD9B8.toInt(),
            textColor = 0xFF332719.toInt(),
        ),
        ReaderThemeOption(
            label = "Night Ink",
            kind = ReaderThemeKind.DARK,
            chromeBackgroundColor = 0xFF191817.toInt(),
            chromeForegroundColor = 0xFFD8D0C2.toInt(),
            overlayColor = 0x00000000,
            pageColor = 0xFF191817.toInt(),
            textColor = 0xFFD8D0C2.toInt(),
            darkChrome = true,
        ),
    )

    val labels: List<String> = options.map { it.label }

    operator fun get(index: Int): ReaderThemeOption =
        options[index.coerceIn(options.indices)]
}
