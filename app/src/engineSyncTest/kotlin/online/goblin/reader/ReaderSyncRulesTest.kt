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

    @Test fun recoveryPreviewReportsArchiveCountsWithoutExposingPrivateText() {
        val entityId = "550e8400-e29b-41d4-a716-446655440010"
        val entity = CodexNote(entityId, entityId, "Private name", PersonalCodexRules.ENTITY,
            "Private name", null, true, created = 1, modified = 1, label = "Character")
        val note = CodexNote("550e8400-e29b-41d4-a716-446655440011", entityId, entity.entityName,
            PersonalCodexRules.NOTE, "Private text", null, true, created = 1, modified = 1)
        val values = JSONObject().put(key, locator)
            .put("codexNotes:$id", PersonalCodexRules.encode(listOf(entity, note)))
        val planned = BackupPreferences.plan(emptyMap<String, Any>(), values)
        val preview = ReaderSyncRules.previewDescription(values, planned, 2, 0)
        assertTrue(preview.contains("1 saved reading positions"))
        assertTrue(preview.contains("1 permanent Codex entries"))
        assertTrue(preview.contains("1 personal Codex records"))
        assertTrue(preview.contains("2 reading sessions"))
        assertFalse(preview.contains("Private name"))
        assertFalse(preview.contains("Private text"))
    }

    @Test fun snapshotParserRejectsWrongFormatAndNonIntegerVersion() {
        val root = JSONObject().put("format", "GoblinReader sync metadata").put("version", 1)
        assertEquals(1, ReaderSyncRules.parseSnapshot(root.toString().toByteArray()).getInt("version"))
        assertThrows(IllegalArgumentException::class.java) {
            ReaderSyncRules.parseSnapshot(root.put("version", 1.5).toString().toByteArray())
        }
        assertThrows(IllegalArgumentException::class.java) {
            ReaderSyncRules.parseSnapshot(root.put("version", 1).put("format", "Other app").toString().toByteArray())
        }
    }

    @Test fun versionTwoRequiresValidatedComicHistoryAndVersionOnePreservesAbsence() {
        val root = JSONObject().put("format", "GoblinReader sync metadata").put("version", 1)
        assertNull(ComicHistoryRecovery.decode(ReaderSyncRules.parseSnapshot(root.toString().toByteArray())))
        root.put("version", 2)
        assertThrows(IllegalArgumentException::class.java) {
            ReaderSyncRules.parseSnapshot(root.toString().toByteArray())
        }
        val empty = ComicHistorySnapshot(emptyList(), emptyList(), emptyList())
        root.put(ComicHistoryRecovery.KEY, JSONObject(ComicHistoryBackup.encode(empty)))
        assertEquals(empty, ComicHistoryRecovery.decode(ReaderSyncRules.parseSnapshot(root.toString().toByteArray())))
        root.put(ComicHistoryRecovery.KEY, JSONObject().put("version", 99))
        assertThrows(IllegalArgumentException::class.java) {
            ReaderSyncRules.parseSnapshot(root.toString().toByteArray())
        }
        val duplicate = """{"format":"GoblinReader sync metadata","version":1,"version":2}"""
        assertTrue(runCatching { ReaderSyncRules.parseSnapshot(duplicate.toByteArray()) }.isFailure)
    }

    @Test fun versionThreeRequiresRunDataAndOlderSnapshotsPreserveAbsence() {
        val root = JSONObject().put("format", "GoblinReader sync metadata").put("version", 2)
            .put(ComicHistoryRecovery.KEY, JSONObject(ComicHistoryBackup.encode(
                ComicHistorySnapshot(emptyList(), emptyList(), emptyList()))))
        assertNull(ComicRunRecovery.decode(ReaderSyncRules.parseSnapshot(root.toString().toByteArray())))
        root.put("version", 3)
        assertThrows(IllegalArgumentException::class.java) {
            ReaderSyncRules.parseSnapshot(root.toString().toByteArray())
        }
        val runs = ComicRunRules.create(ComicRunState(), "Event")
        root.put(ComicRunRecovery.KEY, JSONObject(ComicRunRules.encode(runs)))
        assertEquals(runs, ComicRunRecovery.decode(ReaderSyncRules.parseSnapshot(root.toString().toByteArray())))
        root.put(ComicRunRecovery.KEY, JSONObject().put("version", 99))
        assertTrue(runCatching { ReaderSyncRules.parseSnapshot(root.toString().toByteArray()) }.isFailure)
        root.put("version", 1)
        assertTrue(runCatching { ReaderSyncRules.parseSnapshot(root.toString().toByteArray()) }.isFailure)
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
