package online.goblin.reader

import org.junit.Assert.*
import org.junit.Test

class ReaderChromeTest {
    @Test fun phoneUsesFullWidthAndTabletCentersSinglePage() {
        assertEquals(0, ReaderChromeLayout.pageInset(360, false))
        assertEquals(0, ReaderChromeLayout.pageInset(760, false))
        assertEquals(20, ReaderChromeLayout.pageInset(800, false))
        assertEquals(260, ReaderChromeLayout.pageInset(1280, false))
        assertEquals(0, ReaderChromeLayout.pageInset(1280, true))
        assertEquals(80, ReaderChromeLayout.pageInset(1600, true))
    }
    @Test fun toolbarFitsPhoneAndCentersOnTablet() {
        assertEquals(0, ReaderChromeLayout.toolbarInset(360))
        assertEquals(60, ReaderChromeLayout.toolbarInset(800))
        assertEquals(300, ReaderChromeLayout.toolbarInset(1280))
        assertTrue(ReaderChromeLayout.showToolLabels(360, 1f))
        assertFalse(ReaderChromeLayout.showToolLabels(320, 2f))
        assertFalse(ReaderChromeLayout.showToolLabels(240, 1f))
        assertTrue(ReaderChromeLayout.showToolLabels(800, 1.5f))
        assertTrue(ReaderTool.entries.all { it.accessibilityLabel.isNotBlank() })
    }
    @Test fun senseShortcutIsOptInAndDoesNotCrowdNarrowToolbars() {
        assertFalse(ReaderChromeLayout.showSenseShortcut(800, false))
        assertFalse(ReaderChromeLayout.showSenseShortcut(320, true))
        assertFalse(ReaderChromeLayout.showSenseShortcut(359, true))
        assertTrue(ReaderChromeLayout.showSenseShortcut(360, true))
        assertTrue(ReaderChromeLayout.showSenseShortcut(800, true))
        assertEquals("GoblinSense", ReaderTool.SENSE.accessibilityLabel)
    }
    @Test fun progressUsesValidLocatorPercentOnly() {
        assertEquals(0, ReaderChromeLayout.progressPercent(0.0))
        assertEquals(35, ReaderChromeLayout.progressPercent(0.35))
        assertEquals(100, ReaderChromeLayout.progressPercent(1.0))
        assertNull(ReaderChromeLayout.progressPercent(null))
        assertNull(ReaderChromeLayout.progressPercent(Double.NaN))
        assertNull(ReaderChromeLayout.progressPercent(1.1))
    }
}
