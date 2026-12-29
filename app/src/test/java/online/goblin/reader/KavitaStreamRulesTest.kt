package online.goblin.reader

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class KavitaStreamRulesTest {
    private fun info() = JSONObject().put("seriesFormat", 1).put("pages", 40)
        .put("volumeId", 2).put("seriesId", 3).put("libraryId", 4)
        .put("chapterTitle", "Doom").put("seriesName", "Doom")

    @Test fun onlyImageAndArchiveChaptersWithBoundedPagesCanStream() {
        assertEquals(40, KavitaChapter.parse(1, info()).pages)
        assertThrows(IllegalArgumentException::class.java) { KavitaChapter.parse(1, info().put("seriesFormat", 3)) }
        assertThrows(IllegalArgumentException::class.java) { KavitaChapter.parse(1, info().put("pages", 10001)) }
        assertThrows(IllegalArgumentException::class.java) { KavitaChapter.parse(1, info().put("seriesId", 0)) }
    }

    @Test fun identityIsStableAndScopedToServerCredentialAndChapter() {
        val id = KavitaStreamRules.identity("https://a", "key", 1)
        assertEquals(64, id.length)
        assertEquals(id, KavitaStreamRules.identity("https://a", "key", 1))
        assertNotEquals(id, KavitaStreamRules.identity("https://b", "key", 1))
        assertNotEquals(id, KavitaStreamRules.identity("https://a", "other", 1))
        assertNotEquals(id, KavitaStreamRules.identity("https://a", "key", 2))
    }

    @Test fun localPendingPositionWinsAndRemotePositionIsBounded() {
        assertEquals(5, KavitaStreamRules.initialPage(5, true, 12, 40))
        assertEquals(12, KavitaStreamRules.initialPage(5, false, 12, 40))
        assertEquals(5, KavitaStreamRules.initialPage(5, false, null, 40))
        assertEquals(39, KavitaStreamRules.initialPage(5, false, 40, 40))
    }

    @Test fun encodedCacheEvictsOldestUntilIncomingFits() {
        assertEquals(listOf(0, 1), KavitaStreamRules.evictions(listOf(0 to 20L, 1 to 25L, 2 to 10L), 30, 60))
        assertTrue(KavitaStreamRules.evictions(listOf(0 to 10L), 10, 60).isEmpty())
    }
}
