package online.goblin.reader

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.readium.r2.navigator.preferences.Theme

class ReaderThemesTest {
    @Test
    fun existingThemeIndicesKeepTheirMeaning() {
        assertEquals(
            listOf(
                "Light",
                "Dark",
                "Sepia",
                "E Ink Carta",
                "Warm Paper",
                "E Ink Night",
                "Classic Paperback",
            ),
            ReaderThemes.labels.take(7),
        )
    }

    @Test
    fun paperModeThemesUseSpecifiedPageAndInkColours() {
        val paper = ReaderThemes[7]
        assertEquals("Paper", paper.label)
        assertEquals(Theme.LIGHT, paper.readiumTheme)
        assertEquals(0xFFF3EEE3.toInt(), paper.pageColor)
        assertEquals(0xFF24221E.toInt(), paper.textColor)
        assertFalse(paper.darkChrome)

        val oldPaper = ReaderThemes[8]
        assertEquals("Old Paper", oldPaper.label)
        assertEquals(Theme.SEPIA, oldPaper.readiumTheme)
        assertEquals(0xFFEAD9B8.toInt(), oldPaper.pageColor)
        assertEquals(0xFF332719.toInt(), oldPaper.textColor)
        assertFalse(oldPaper.darkChrome)

        val nightInk = ReaderThemes[9]
        assertEquals("Night Ink", nightInk.label)
        assertEquals(Theme.DARK, nightInk.readiumTheme)
        assertEquals(0xFF191817.toInt(), nightInk.pageColor)
        assertEquals(0xFFD8D0C2.toInt(), nightInk.textColor)
        assertTrue(nightInk.darkChrome)
    }

    @Test
    fun paperModeChromeMatchesPageAndInk() {
        ReaderThemes.options.takeLast(3).forEach { theme ->
            assertEquals(theme.pageColor, theme.chromeBackgroundColor)
            assertEquals(theme.textColor, theme.chromeForegroundColor)
            assertEquals(0x00000000, theme.overlayColor)
        }
    }

    @Test
    fun outOfRangeThemeIndexIsClamped() {
        assertEquals(ReaderThemes.options.first(), ReaderThemes[-1])
        assertEquals(ReaderThemes.options.last(), ReaderThemes[999])
    }
}
