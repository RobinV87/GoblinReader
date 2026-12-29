package online.goblin.reader

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.util.UUID

class BackupPreferencesTest {
    private val book = "a".repeat(64)
    private fun locator(progress: Double) = JSONObject().put("href", "chapter.xhtml").put("type", "application/xhtml+xml")
        .put("locations", JSONObject().put("progression", progress).put("position", 1)).toString()

    @Test fun keepsExistingLocationsAndRestoresMissingSettings() {
        val key = "locator:$book"
        val local = mapOf(key to locator(.25), "theme" to 3, "libraryRead:$book" to 500L, "libraryAdded:$book" to 300L)
        val incoming = JSONObject().put(key, locator(.9)).put("theme", 1).put("paperBrightness", 30)
            .put("libraryRead:$book", 100L).put("libraryAdded:$book", 100L).put("font", 999)
            .put("comicOptions:$book:marks", JSONArray(listOf("3", "7")))
        val plan = BackupPreferences.plan(local, incoming)
        assertFalse(plan.containsKey(key)); assertFalse(plan.containsKey("theme")); assertFalse(plan.containsKey("font"))
        assertEquals(30, plan["paperBrightness"])
        assertEquals(500L, plan["libraryRead:$book"])
        assertEquals(100L, plan["libraryAdded:$book"])
        assertEquals(setOf("3", "7"), plan["comicOptions:$book:marks"])
        assertEquals(locator(.9), BackupPreferences.plan(emptyMap<String, Any>(), incoming)[key])
    }

    @Test fun comicFitAndDetailPreferencesRoundTripAndValidate() {
        val fit = "comicOptions:$book:fitMode"
        val detail = "comicOptions:$book:enhancedDetail"
        val incoming = BackupPreferences.export(mapOf(fit to "Height", detail to false))
        val restored = BackupPreferences.plan(emptyMap<String, Any>(), incoming)
        assertEquals("Height", restored[fit])
        assertEquals(false, restored[detail])
        assertFalse(BackupPreferences.plan(mapOf(fit to "Page"), incoming).containsKey(fit))
        assertFalse(BackupPreferences.plan(emptyMap<String, Any>(), JSONObject().put(fit, "Invalid")).containsKey(fit))
    }

    @Test fun rejectsMalformedLocatorBeforeAnyWrites() {
        assertTrue(BackupPreferences.validLocator(locator(.5)))
        assertFalse(BackupPreferences.validLocator(locator(1.1)))
        assertFalse(BackupPreferences.validLocator("{}"))
        assertFalse(BackupPreferences.validLocator("""{"href":"a","type":"b","locations":{"position":1.5}}"""))
        assertThrows(IllegalArgumentException::class.java) {
            BackupPreferences.plan(emptyMap<String, Any>(), JSONObject().put("theme", 1).put("locator:$book", "{}"))
        }
    }

    @Test fun sessionMergeIsIdempotentAndRejectsBadDurations() {
        val row = JSONObject().put("id", UUID.randomUUID().toString()).put("started", 100L)
            .put("seconds", 10L).put("delta", .1)
        val rows = SessionBackup.validate(JSONObject().put(book, JSONArray().put(row)))
        val once = SessionBackup.plan(emptyMap<String, Any>(), rows)
        assertEquals(once, SessionBackup.plan(once, rows))
        row.put("seconds", 1.5)
        assertThrows(IllegalArgumentException::class.java) {
            SessionBackup.validate(JSONObject().put(book, JSONArray().put(row)))
        }
    }

    @Test fun codexOverrideOrderRetainedAndUnknownActionRejected() {
        fun row(action: String, value: String) = JSONObject().put("action", action).put("entityId", "alice")
            .put("targetId", "").put("value", value)
        val data = JSONObject().put(book, JSONArray().put(row("rename", "Alice A")).put(row("rename", "Alice B")).put(row("hide", "")))
        assertEquals(listOf("Alice A", "Alice B", ""), OverrideBackup.validate(data).getValue(book).map { it.value })
        data.getJSONArray(book).put(row("delete", ""))
        assertThrows(IllegalArgumentException::class.java) { OverrideBackup.validate(data) }
    }
}
