package online.goblin.reader

import org.junit.Assert.*
import org.junit.Test

class GoblinEnvironmentTest {
    private val today = 100L
    private val evening = SensePeriod.EVENING
    private val dim = LightBand.DIM
    private fun sample(day: Long, value: Int, setting: EnvironmentSetting = EnvironmentSetting.BRIGHTNESS,
                       band: LightBand = dim, period: SensePeriod = evening) =
        EnvironmentSample(setting, band, period, day, value)

    @Test fun classificationHasHysteresisAndRejectsBadReadings() {
        assertNull(LightBand.classify(Float.NaN))
        assertNull(LightBand.classify(-1f))
        assertEquals(LightBand.DARK, LightBand.classify(0f))
        assertEquals(LightBand.DIM, LightBand.classify(10f))
        assertEquals(LightBand.INDOOR, LightBand.classify(100f))
        assertEquals(LightBand.BRIGHT, LightBand.classify(800f))
        assertEquals(LightBand.DIM, LightBand.classify(55f, LightBand.DIM))
        assertEquals(LightBand.INDOOR, LightBand.classify(45f, LightBand.INDOOR))
    }

    @Test fun transitionsRequireStableLightAndDarknessLonger() {
        val tracker = LightStability()
        tracker.accept(100f, 1000L)
        assertNull(tracker.current(6999L))
        assertEquals(LightBand.INDOOR, tracker.current(7000L))
        tracker.accept(0f, 8000L)
        assertNull(tracker.current(19000L))
        tracker.accept(100f, 19500L)
        assertEquals(LightBand.INDOOR, tracker.current(19500L))
        tracker.accept(0f, 20000L)
        assertEquals(LightBand.DARK, tracker.current(32000L))
    }

    @Test fun proximityObstructionCannotTrainOrChangeLightBand() {
        val tracker = LightStability()
        tracker.accept(100f, 0)
        assertEquals(LightBand.INDOOR, tracker.current(6000))
        tracker.proximity(true)
        tracker.accept(0f, 7000)
        assertNull(tracker.current(50000))
        tracker.proximity(false)
        assertNull(tracker.current(50000))
        tracker.accept(20f, 51000)
        assertEquals(LightBand.DIM, tracker.current(57000))
        tracker.reset()
        assertNull(tracker.current(100000))
    }

    @Test fun sameDayAndUnrelatedContextsDoNotManufactureConfidence() {
        val rows = listOf(sample(100, 8), sample(100, 9), sample(99, 8),
            sample(98, 8, band = LightBand.DARK), sample(98, 8, period = SensePeriod.MORNING))
        assertTrue(EnvironmentRules.suggestions(rows, dim, evening, today).isEmpty())
    }

    @Test fun contextualPreferencesSeparateNormalMidnightAndPalette() {
        val rows = (98L..100L).flatMap { day -> listOf(sample(day, 25),
            sample(day, 5, EnvironmentSetting.MIDNIGHT_BRIGHTNESS),
            sample(day, 4, EnvironmentSetting.PAPER)) }
        val proposals = EnvironmentRules.suggestions(rows, dim, evening, today)
        assertEquals(3, proposals.size)
        assertEquals(25, EnvironmentRules.target(SenseMode.ADAPT, false, false, false, proposals, 25))
        assertEquals(5, EnvironmentRules.target(SenseMode.ADAPT, false, false, true, proposals, 5))
        assertNull(EnvironmentRules.target(SenseMode.ADAPT, false, false, false, proposals, 4))
        assertNull(EnvironmentRules.target(SenseMode.ADAPT, false, false, true, proposals, 25))
        assertTrue(EnvironmentRules.suggestions(rows, LightBand.BRIGHT, evening, today).isEmpty())
    }

    @Test fun adaptationRequiresExactApprovalAndNoManualLock() {
        val rows = (98L..100L).map { sample(it, 8) }
        val proposals = EnvironmentRules.suggestions(rows, dim, evening, today)
        assertEquals(8, EnvironmentRules.target(SenseMode.ADAPT, false, false, false, proposals, 8))
        assertNull(EnvironmentRules.target(SenseMode.SUGGEST, false, false, false, proposals, 8))
        assertNull(EnvironmentRules.target(SenseMode.OBSERVE, false, false, false, proposals, 8))
        assertNull(EnvironmentRules.target(SenseMode.ADAPT, true, false, false, proposals, 8))
        assertNull(EnvironmentRules.target(SenseMode.ADAPT, false, true, false, proposals, 8))
        assertNull(EnvironmentRules.target(SenseMode.ADAPT, false, false, false, proposals, null))
        assertNull(EnvironmentRules.target(SenseMode.ADAPT, false, false, false, proposals, 9))
    }

    @Test fun conflictingRecentChoiceAndInvalidDataPreventStaleConfidence() {
        val rows = listOf(sample(80, 8), sample(81, 8), sample(82, 8), sample(100, 80),
            sample(70, 8), sample(101, 8), sample(99, 0))
        assertEquals(4, EnvironmentRules.valid(rows, today).size)
        assertTrue(EnvironmentRules.suggestions(rows, dim, evening, today).isEmpty())
    }

    @Test fun brightnessStepsAreBoundedAndDoNotOvershoot() {
        assertEquals(0.54f, EnvironmentRules.step(0.50f, 90), 0.0001f)
        assertEquals(0.46f, EnvironmentRules.step(0.50f, 5), 0.0001f)
        assertEquals(0.49f, EnvironmentRules.step(0.50f, 49), 0.0001f)
        assertEquals(0.50f, EnvironmentRules.step(0.50f, 50), 0.0001f)
    }
}
