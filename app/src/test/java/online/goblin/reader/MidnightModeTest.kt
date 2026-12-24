package online.goblin.reader

import org.junit.Assert.*
import org.junit.Test

class MidnightModeTest {
    @Test fun overnightScheduleCrossesMidnight() {
        assertFalse(MidnightMode.scheduled(21 * 60 + 59, 1320, 420))
        assertTrue(MidnightMode.scheduled(1320, 1320, 420))
        assertTrue(MidnightMode.scheduled(1439, 1320, 420))
        assertTrue(MidnightMode.scheduled(0, 1320, 420))
        assertTrue(MidnightMode.scheduled(419, 1320, 420))
        assertFalse(MidnightMode.scheduled(420, 1320, 420))
    }

    @Test fun sameDayAndInvalidSchedules() {
        assertTrue(MidnightMode.scheduled(600, 540, 660))
        assertFalse(MidnightMode.scheduled(660, 540, 660))
        assertFalse(MidnightMode.scheduled(0, 540, 660))
        assertFalse(MidnightMode.scheduled(600, 600, 600))
        assertFalse(MidnightMode.scheduled(-1, 1320, 420))
        assertFalse(MidnightMode.scheduled(0, 1440, 420))
    }

    @Test fun manualModesOverrideSchedule() {
        assertFalse(MidnightMode.active(MidnightPolicy.OFF, 0, 1320, 420))
        assertTrue(MidnightMode.active(MidnightPolicy.ON, 720, 1320, 420))
        assertTrue(MidnightMode.active(MidnightPolicy.AUTOMATIC, 0, 1320, 420))
        assertFalse(MidnightMode.active(MidnightPolicy.AUTOMATIC, 720, 1320, 420))
        assertEquals(MidnightPolicy.OFF, MidnightMode.policy("unknown"))
        assertEquals("00:05", MidnightMode.minuteLabel(5))
        assertEquals("22:00", MidnightMode.minuteLabel(1320))
    }

    @Test fun midnightUsesPureBlackAndBoundedWarmInk() {
        val theme = MidnightMode.theme(0, 75, 15)
        assertEquals(0xFF000000.toInt(), theme.pageColor)
        assertEquals(theme.pageColor, theme.chromeBackgroundColor)
        assertEquals(theme.textColor, theme.chromeForegroundColor)
        assertTrue(theme.darkChrome)
        assertEquals(0, MidnightMode.overlay(-10))
        assertEquals(MidnightMode.overlay(MidnightMode.MAX_DIM), MidnightMode.overlay(1000))
        assertEquals(0.03f, MidnightMode.brightness(0), .00001f)
        assertEquals(1f, MidnightMode.brightness(1000), .00001f)
        assertEquals(MidnightMode.ink(0, 45), MidnightMode.ink(-1, 0))
        assertTrue(MidnightMode.ink(0, 100) != MidnightMode.ink(1, 100))
        assertEquals("Night Ink", ReaderThemes[9].label)
    }
}
