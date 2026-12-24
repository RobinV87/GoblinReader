package online.goblin.reader

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class ReaderSyncRulesTest {
    private val id = "a".repeat(64)
    private val key = "locator:$id"
    private val locator = """{"href":"chapter.xhtml","type":"application/xhtml+xml","locations":{"position":3,"progression":0.2}}"""

    @Test fun cleanDeviceCanAdoptPositionAndEquivalentJsonDoesNotConflict() {
        val remote = JSONObject().put(key, locator)
        ReaderSyncRules.requireCompatiblePositions(emptyMap<String, Any>(), remote)
        val reordered = """{"locations":{"progression":0.2,"position":3},"type":"application/xhtml+xml","href":"chapter.xhtml"}"""
        ReaderSyncRules.requireCompatiblePositions(mapOf(key to reordered), remote)
        assertEquals(locator, BackupPreferences.plan(emptyMap<String, Any>(), remote)[key])
    }

    @Test fun divergentEpubAndComicPositionsStopRecovery() {
        assertThrows(IllegalArgumentException::class.java) {
            ReaderSyncRules.requireCompatiblePositions(mapOf(key to locator.replace("0.2", "0.5")), JSONObject().put(key, locator))
        }
        assertThrows(IllegalArgumentException::class.java) {
            ReaderSyncRules.requireCompatiblePositions(mapOf("comicPage:$id" to 8), JSONObject().put("comicPage:$id", 2))
        }
    }

    @Test fun onlyWhitelistedPreferencesAndSortedBookmarkSetsAreExported() {
        val marks = "comicOptions:$id:marks"
        val values = BackupPreferences.export(mapOf("theme" to 1, "privateServerToken" to "secret", marks to setOf("7", "3")))
        val allowed = BackupPreferences.plan(emptyMap<String, Any>(), values)
        val out = ReaderSyncRules.sortedPreferences(allowed)
        assertFalse(out.has("privateServerToken"))
        assertEquals(1, out.getInt("theme"))
        assertEquals("3", out.getJSONArray(marks).getString(0))
        assertEquals("7", out.getJSONArray(marks).getString(1))
    }
}
