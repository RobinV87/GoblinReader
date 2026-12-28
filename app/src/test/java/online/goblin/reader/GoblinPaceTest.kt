package online.goblin.reader

import org.junit.Assert.*
import org.junit.Test

class GoblinPaceTest {
    private val book = "a".repeat(64)
    private val other = "b".repeat(64)
    private fun pos(words: Int, resource: Int = 0) = PacePosition(resource, words, 1000, 4000)
    private fun element(ordinal: Int, resource: Int, href: String, words: Int, fraction: Double?) =
        IndexedTextElement(ordinal, resource, href, "Chapter", List(words) { "word" }.joinToString(" "), progression = fraction)

    @Test fun unequalSectionsAndAnchorsUseIndexedWordCounts() {
        val sections = listOf(ResourceDescriptor(0, "a.xhtml"), ResourceDescriptor(1, "b.xhtml"))
        val index = PaceIndex.build(listOf(
            element(0, 0, "a.xhtml", 100, 0.0), element(1, 0, "a.xhtml", 300, 0.5),
            element(2, 1, "b.xhtml", 200, 0.0), element(3, 1, "b.xhtml", 800, 0.5)
        ), sections)
        assertEquals(PacePosition(0, 100, 400, 1400), index.position("a.xhtml", 0.5))
        assertEquals(PacePosition(0, 250, 400, 1400), index.position("a.xhtml", 0.75))
        assertEquals(PacePosition(1, 600, 1400, 1400), index.position("b.xhtml", 0.5))
    }

    @Test fun sparseReversedAndAmbiguousAnchorsDoNotInventPosition() {
        val index = PaceIndex.build(listOf(
            element(0, 0, "one/a.xhtml", 100, 0.5), element(1, 0, "one/a.xhtml", 100, 0.1),
            element(2, 1, "two/a.xhtml", 100, 0.0), element(3, 1, "two/a.xhtml", 100, null)
        ), listOf(ResourceDescriptor(0, "one/a.xhtml"), ResourceDescriptor(1, "two/a.xhtml")))
        assertNull(index.position("one/a.xhtml", 0.4))
        assertNull(index.position("two/a.xhtml", 0.4))
        assertNull(index.position("a.xhtml", 0.4))
        assertNull(index.position("missing.xhtml", 0.4))
        assertNull(index.position("one/a.xhtml", Double.NaN))
    }

    @Test fun wordIntervalsRejectJumpIdleBackwardAndImplausibleSpeed() {
        assertEquals(PaceInterval(100, 30000), PaceRules.interval(pos(100), pos(200), 30000, true))
        assertNull(PaceRules.interval(pos(100), pos(200), 30000, false))
        assertNull(PaceRules.interval(pos(100), pos(200), 1000, true))
        assertNull(PaceRules.interval(pos(100), pos(200), 181000, true))
        assertNull(PaceRules.interval(pos(200), pos(100), 30000, true))
        assertNull(PaceRules.interval(pos(100), pos(200, 1), 30000, true))
        assertNull(PaceRules.interval(pos(100), pos(500), 5000, true))
        assertNull(PaceRules.interval(pos(100), pos(130), 180000, true))
    }

    @Test fun trackerNeedsBaselineAndResetCannotCarryElapsedTime() {
        val tracker = PaceTracker()
        assertNull(tracker.advance(pos(100), 1000, false))
        assertNull(tracker.advance(pos(100), 5000, true))
        assertEquals(PaceInterval(100, 30000), tracker.advance(pos(200), 31000, true))
        tracker.reset()
        assertNull(tracker.advance(pos(300), 61000, true))
        assertNull(tracker.advance(pos(700), 91000, false))
        assertEquals(PaceInterval(100, 30000), tracker.advance(pos(800), 121000, true))
    }

    @Test fun rateRequiresEnoughWordsTimeAndTurnsThenPrefersBook() {
        val rows = List(5) { PaceSample(book, 100, 100, 30000) }
        assertNull(PaceRules.rate(rows.take(4), book, 100))
        val fallback = PaceRules.rate(rows, other, 100)!!
        assertFalse(fallback.bookSpecific)
        assertEquals(200, fallback.wpm)
        val mixed = rows + List(5) { PaceSample(other, 100, 100, 60000) }
        val rate = PaceRules.rate(mixed, other, 100)!!
        assertTrue(rate.bookSpecific)
        assertEquals(100, rate.wpm)
        assertEquals("Learning", rate.confidence)
        assertEquals(3, PaceRules.minutes(201, rate))
        assertEquals(0, PaceRules.minutes(0, rate))
    }

    @Test fun invalidFutureStaleSamplesAreExcludedAndHistoryBounded() {
        val good = PaceSample(book, 100, 100, 30000)
        val invalid = listOf(good.copy(day = 70), good.copy(day = 101), good.copy(book = "bad"),
            good.copy(millis = 100), good.copy(words = 0))
        assertEquals(emptyList<PaceSample>(), PaceRules.valid(invalid, 100))
        assertEquals(240, PaceRules.valid(List(250) { good }, 100).size)
        assertEquals("Established", PaceRules.rate(List(20) { good }, book, 100)!!.confidence)
    }
}
