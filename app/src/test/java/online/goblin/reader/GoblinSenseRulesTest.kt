package online.goblin.reader

import org.junit.Assert.*
import org.junit.Test

class GoblinSenseRulesTest {
    private val now = 100L
    private val night = SensePeriod.NIGHT
    private fun sample(day: Long, value: Int, setting: SenseSetting = SenseSetting.BRIGHTNESS, period: SensePeriod = night) =
        SenseSample(setting, period, day, value)

    @Test fun daypartsHaveStableBoundaries() {
        assertEquals(night, SensePeriod.at(0))
        assertEquals(night, SensePeriod.at(5))
        assertEquals(SensePeriod.MORNING, SensePeriod.at(6))
        assertEquals(SensePeriod.AFTERNOON, SensePeriod.at(12))
        assertEquals(SensePeriod.EVENING, SensePeriod.at(18))
    }
    @Test fun repeatedSameDayDoesNotManufactureConfidence() {
        val samples = listOf(sample(now, 8), sample(now, 9), sample(now, 8))
        assertTrue(GoblinSenseRules.suggestions(samples, night, now).isEmpty())
    }
    @Test fun latestManualChoiceWinsForEachDay() {
        val rows = listOf(sample(98, 50), sample(98, 8), sample(99, 9), sample(100, 8))
        val result = GoblinSenseRules.suggestions(rows, night, now).single()
        assertEquals(8, result.value)
        assertEquals(3, result.agreeingDays)
    }
    @Test fun inconsistentOrOtherPeriodSamplesDoNotTrigger() {
        val rows = listOf(sample(98, 8), sample(99, 40), sample(100, 80),
            sample(97, 8, period = SensePeriod.MORNING))
        assertTrue(GoblinSenseRules.suggestions(rows, night, now).isEmpty())
    }
    @Test fun confidenceIsRobustToOneOutlier() {
        val rows = listOf(sample(97, 8), sample(98, 9), sample(99, 8), sample(100, 80))
        val result = GoblinSenseRules.suggestions(rows, night, now).single()
        assertEquals(3, result.agreeingDays)
        assertEquals(4, result.observedDays)
        assertEquals(9, result.value)
    }
    @Test fun oldFutureAndInvalidSamplesAreExcluded() {
        val rows = listOf(sample(70, 8), sample(101, 8), sample(99, -1), sample(100, 8))
        assertEquals(listOf(sample(100, 8)), GoblinSenseRules.samples(rows, now))
    }
    @Test fun categoricalFontsAreNotAveraged() {
        val rows = listOf(0, 2, 2, 2).mapIndexed { i, value -> sample(97L + i, value, SenseSetting.FONT) }
        assertEquals(2, GoblinSenseRules.suggestions(rows, night, now).single().value)
    }
    @Test fun sessionHistoryIsBoundedAndRejectsShortOrStaleIntervals() {
        val good = List(130) { SenseSession(now, night, 120L) }
        val invalid = listOf(SenseSession(now, night, 59L), SenseSession(70, night, 120L), SenseSession(101, night, 120L))
        assertEquals(120, GoblinSenseRules.sessions(good + invalid, now).size)
        assertTrue(GoblinSenseRules.sessions(invalid, now).isEmpty())
    }
}
