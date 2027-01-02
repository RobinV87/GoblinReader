package online.goblin.reader

import org.junit.Assert.*
import org.junit.Test

class ComicEditionReviewTest {
    private val a = ComicEditionDescriptor("a".repeat(64), false, "issue-a", "Avengers #2", "Avengers",
        "002", 2013, 5, "Marvel", 24, true)
    private val b = a.copy(source = "b".repeat(64), issueId = "issue-b", title = "Avengers 002",
        number = "2.0", pages = 28, remote = true)
    @Test fun compatibleMetadataSuggestsButDoesNotIdentifyEdition() {
        assertEquals("Series and issue number", ComicEditionReview.reason(a,b))
        assertEquals("Exact title", ComicEditionReview.reason(a,b.copy(title = a.title)))
        assertNull(ComicEditionReview.reason(a,b.copy(issueId = a.issueId)))
        assertNull(ComicEditionReview.reason(a,a))
        assertNotNull(ComicEditionReview.reason(a,b.copy(year = null, volume = null, publisher = "")))
    }
    @Test fun explicitConflictsAndIssueSuffixesArePreserved() {
        assertNull(ComicEditionReview.reason(a,b.copy(year = 2018,title = a.title)))
        assertNull(ComicEditionReview.reason(a,b.copy(volume = 6,title = a.title)))
        assertNull(ComicEditionReview.reason(a,b.copy(publisher = "Other")))
        assertNull(ComicEditionReview.reason(a,b.copy(number = "2A",title = a.title)))
        assertNull(ComicEditionReview.reason(a,b.copy(number = "20")))
        assertNull(ComicEditionReview.reason(a,b.copy(series = "New Avengers")))
    }
}
