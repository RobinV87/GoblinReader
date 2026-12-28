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

    @Test fun recentChoicesHaveMoreInfluenceWithinConsistentRange() {
        val rows = listOf(sample(80, 8), sample(81, 8), sample(82, 8), sample(99, 12), sample(100, 12))
        val result = GoblinSenseRules.suggestions(rows, night, now).single()
        assertEquals(12, result.value)
        assertEquals(100, result.confidence)
    }
    @Test fun recentContradictionPreventsStaleConfidence() {
        val rows = listOf(sample(80, 8), sample(81, 8), sample(82, 8), sample(100, 80))
        assertTrue(GoblinSenseRules.suggestions(rows, night, now).isEmpty())
    }
    @Test fun adaptRequiresModeExactApprovalAndUnlockedState() {
        val proposal = SenseSuggestion(SenseSetting.BRIGHTNESS, 8, 3, 3, 100)
        val proposals = listOf(proposal)
        val approved = mapOf(SenseSetting.BRIGHTNESS to 8)
        assertEquals(mapOf("paperBrightness" to 8), GoblinSenseRules.adaptiveValues(SenseMode.ADAPT, false, proposals, approved))
        assertTrue(GoblinSenseRules.adaptiveValues(SenseMode.SUGGEST, false, proposals, approved).isEmpty())
        assertTrue(GoblinSenseRules.adaptiveValues(SenseMode.OBSERVE, false, proposals, approved).isEmpty())
        assertTrue(GoblinSenseRules.adaptiveValues(SenseMode.ADAPT, true, proposals, approved).isEmpty())
        assertTrue(GoblinSenseRules.adaptiveValues(SenseMode.ADAPT, false, proposals, emptyMap()).isEmpty())
        assertTrue(GoblinSenseRules.adaptiveValues(SenseMode.ADAPT, false, proposals, mapOf(SenseSetting.BRIGHTNESS to 9)).isEmpty())
        assertTrue(GoblinSenseRules.adaptiveValues(SenseMode.ADAPT, false, emptyList(), approved).isEmpty())
    }
    @Test fun midnightAndNormalPreferencesAreIndependent() {
        val rows = (98L..100L).flatMap { day ->
            listOf(sample(day, 25), sample(day, 5, SenseSetting.MIDNIGHT_BRIGHTNESS),
                sample(day, 60, SenseSetting.MIDNIGHT_INK), sample(day, 20, SenseSetting.MIDNIGHT_DIM))
        }
        val proposals = GoblinSenseRules.suggestions(rows, night, now)
        assertEquals(4, proposals.size)
        val approved = mapOf(SenseSetting.MIDNIGHT_BRIGHTNESS to 5, SenseSetting.MIDNIGHT_INK to 60)
        assertEquals(mapOf("midnightBrightness" to 5, "midnightInk" to 60),
            GoblinSenseRules.adaptiveValues(SenseMode.ADAPT, false, proposals, approved))
        assertTrue(GoblinSenseRules.suggestions(rows, SensePeriod.MORNING, now).isEmpty())
    }
    @Test fun invalidMidnightValuesCannotBeLearnedOrApplied() {
        val rows = (98L..100L).flatMap { day ->
            listOf(sample(day, 1, SenseSetting.MIDNIGHT_BRIGHTNESS), sample(day, 101, SenseSetting.MIDNIGHT_INK),
                sample(day, 56, SenseSetting.MIDNIGHT_DIM))
        }
        assertTrue(GoblinSenseRules.suggestions(rows, night, now).isEmpty())
        val proposal = SenseSuggestion(SenseSetting.MIDNIGHT_DIM, 56, 3, 3, 100)
        assertTrue(GoblinSenseRules.adaptiveValues(SenseMode.ADAPT, false, listOf(proposal), mapOf(SenseSetting.MIDNIGHT_DIM to 56)).isEmpty())
    }
}
