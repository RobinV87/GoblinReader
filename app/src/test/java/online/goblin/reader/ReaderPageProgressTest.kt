package online.goblin.reader

import org.junit.Assert.*
import org.junit.Test

class ReaderPageProgressTest {
    @Test fun physicalEstimateIsBoundedAndNeverInventsUnknownTotal() {
        assertEquals(ReaderPageProgress.Count(1, 400), ReaderPageProgress.estimatedPage(0.0, 400))
        assertEquals(ReaderPageProgress.Count(97, 400), ReaderPageProgress.estimatedPage(0.24, 400))
        assertEquals(ReaderPageProgress.Count(400, 400), ReaderPageProgress.estimatedPage(1.0, 400))
        assertNull(ReaderPageProgress.estimatedPage(null, 400))
        assertNull(ReaderPageProgress.estimatedPage(Double.NaN, 400))
        assertNull(ReaderPageProgress.estimatedPage(0.5, 0))
        assertNull(ReaderPageProgress.estimatedPage(0.5, 100001))
    }

    @Test fun screenIndicesAreZeroBasedAndLocationsOneBased() {
        assertEquals(ReaderPageProgress.Count(1, 12), ReaderPageProgress.screenPage(0, 12))
        assertEquals(0, ReaderPageProgress.screenPage(11, 12)?.remaining)
        assertNull(ReaderPageProgress.screenPage(12, 12))
        assertNull(ReaderPageProgress.screenPage(-1, 12))
        assertEquals(ReaderPageProgress.Count(24, 120), ReaderPageProgress.digitalLocation(24, 120))
        assertNull(ReaderPageProgress.digitalLocation(0, 120))
    }

    @Test fun progressDoesNotRoundUpToCompletion() {
        assertEquals(99, ReaderPageProgress.percent(0.999))
        assertEquals(100, ReaderPageProgress.percent(1.0))
        assertNull(ReaderPageProgress.percent(-0.2))
    }

    @Test fun mappingAndFallbackAreExplicit() {
        assertEquals(3, ReaderPageProgress.contiguousPublisherTotal(listOf("1", "2", "3")))
        assertNull(ReaderPageProgress.contiguousPublisherTotal(listOf("i", "1", "3")))
        assertNull(ReaderPageProgress.contiguousPublisherTotal(emptyList()))
        assertEquals("Print p. 2 / 3 · 1 left", ReaderPageProgress.bookLine(0, 0.4, "2", 3, 400, 12, 100))
        assertEquals("Publisher p. iv", ReaderPageProgress.bookLine(0, 0.4, "iv", null, 400, 12, 100))
        assertEquals("Print ~p. 161 / 400 · ~239 left", ReaderPageProgress.bookLine(0, 0.4, null, null, 400, 12, 100))
        assertEquals("EPUB loc. 12 / 100 · 88 left", ReaderPageProgress.bookLine(0, 0.4, null, null, 0, 12, 100))
        assertEquals("EPUB loc. 12 / 100 · 88 left", ReaderPageProgress.bookLine(1, 0.4, "2", 3, 400, 12, 100))
        assertNull(ReaderPageProgress.bookLine(2, 0.4, "2", 3, 400, 12, 100))
    }

    @Test fun compactDefaultsShowChapterAndBookWithoutPercentage() {
        assertEquals(3, ReaderPageProgress.fields(null, ReaderPageProgress.AUTO))
        assertEquals(4, ReaderPageProgress.fields(null, ReaderPageProgress.MINIMAL))
        assertEquals(0, ReaderPageProgress.fields(0, ReaderPageProgress.AUTO))
        assertEquals(7, ReaderPageProgress.fields(7, ReaderPageProgress.AUTO))
        assertEquals("Chapter: 9 pages left", ReaderPageProgress.compactCount("Chapter", ReaderPageProgress.Count(5, 14), true))
        assertEquals("Chapter: 1 page left", ReaderPageProgress.compactCount("Chapter", ReaderPageProgress.Count(13, 14), true))
        assertEquals("Chapter: 5 / 14", ReaderPageProgress.compactCount("Chapter", ReaderPageProgress.Count(5, 14), false))
    }

    @Test fun compactBookLabelsKeepPhysicalEstimatesAndLocationsDistinct() {
        assertEquals("Book: 436 pages left", ReaderPageProgress.compactBook(0, 0.01, "4", 440, 0, 12, 100, true))
        assertEquals("Book: ~239 pages left", ReaderPageProgress.compactBook(0, 0.4, null, null, 400, 12, 100, true))
        assertEquals("Book: 88 locations left", ReaderPageProgress.compactBook(1, 0.4, "2", 3, 400, 12, 100, true))
        assertEquals("Book: 2 / 3", ReaderPageProgress.compactBook(0, 0.4, "2", 3, 400, 12, 100, false))
    }

}
