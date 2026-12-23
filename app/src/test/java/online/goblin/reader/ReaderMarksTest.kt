package online.goblin.reader

import org.junit.Assert.*
import org.junit.Test
import org.json.JSONObject

class ReaderMarksTest {
    private val id = "550e8400-e29b-41d4-a716-446655440000"
    private val locator = """{"href":"chapter.xhtml","type":"application/xhtml+xml","locations":{"progression":0.2},"text":{"highlight":"the moon"}}"""
    private fun note(text: String = "Remember this", updated: Long = 1L) =
        ReaderMark(id, MarkRules.NOTE, locator, "Moon", text, "silver light", 1L, updated)

    @Test fun preservesLongMultilineUnicodeNotes() {
        val text = "First line\nSecond line: café 🟢\n" + "x".repeat(15000)
        val rows = listOf(note(text))
        val decoded = ReaderMarks.decode(ReaderMarks.encode(rows))
        assertEquals(text, decoded.single().note)
        assertEquals("the moon", JSONObject(decoded.single().locator).getJSONObject("text").getString("highlight"))
        assertEquals(rows.single().id, decoded.single().id)
    }

    @Test fun readsLegacyBookmarkAndNote() {
        val raw = """[{"id":"$id","locator":$locator,"note":"Old note"}]"""
        val entry = ReaderMarks.decode(raw).single()
        assertEquals(MarkRules.NOTE, entry.kind)
        assertEquals("Old note", entry.note)
        assertEquals(0L, entry.created)
        assertFalse(entry.deleted)
    }

    @Test fun searchUsesTitleBodyExcerptAndFilters() {
        val rows = listOf(note(), note("Other text").copy(
            id = "550e8400-e29b-41d4-a716-446655440001", kind = MarkRules.BOOKMARK, modified = 2L),
            note().copy(id = "550e8400-e29b-41d4-a716-446655440002", deleted = true))
        assertEquals(1, MarkRules.search(rows, "MOON remember SILVER", null).size)
        assertEquals(1, MarkRules.search(rows, "silver", MarkRules.BOOKMARK).size)
        assertEquals(2, MarkRules.search(rows, "", null).size)
        assertTrue(MarkRules.search(rows, "absent", null).isEmpty())
    }

    @Test fun conflictingNotesArePreservedWithoutDuplicateCopies() {
        val old = note("Old draft")
        val edited = note("New draft", 2L)
        val merged = MarkRules.merge(listOf(edited), listOf(old))
        assertEquals(setOf("Old draft", "New draft"), merged.map { it.note }.toSet())
        assertEquals("New draft", merged.first { it.id == id }.note)
        assertEquals(merged, MarkRules.merge(merged, listOf(old)))
        assertEquals(2, ReaderMarks.decode(ReaderMarks.mergedBackup(
            ReaderMarks.encode(listOf(edited)), ReaderMarks.encode(listOf(old)))).size)
    }

    @Test fun deletedNotesAreNotResurrectedByOlderBackup() {
        val old = note()
        val deleted = old.copy(note = "", title = "", excerpt = "", modified = 3L, deleted = true)
        val merged = MarkRules.merge(listOf(deleted), listOf(old))
        assertTrue(merged.single().deleted)
        assertTrue(MarkRules.search(merged, "", null).isEmpty())
        assertTrue(MarkRules.merge(listOf(old), listOf(deleted)).single().deleted)
    }

    @Test fun rejectsOversizedAndMalformedRecordsWithoutTruncation() {
        assertThrows(IllegalArgumentException::class.java) {
            ReaderMarks.encode(listOf(note("x".repeat(MarkRules.MAX_NOTE + 1))))
        }
        assertThrows(IllegalArgumentException::class.java) {
            ReaderMarks.encode(listOf(note().copy(id = "not-a-uuid")))
        }
        assertThrows(IllegalArgumentException::class.java) {
            ReaderMarks.encode(listOf(note(), note()))
        }
        assertTrue(ReaderMarks.isKey("marks:" + "a".repeat(64)))
        assertFalse(ReaderMarks.isKey("marks:../invalid"))
    }

    @Test fun highlightColorAndRangeSurviveBackupAndLegacyNotes() {
        val highlight = note().copy(kind = MarkRules.HIGHLIGHT, color = "purple")
        val saved = ReaderMarks.decode(ReaderMarks.encode(listOf(highlight))).single()
        assertEquals("purple", saved.color)
        assertEquals(MarkRules.HIGHLIGHT, saved.kind)
        assertEquals("the moon", JSONObject(saved.locator).getJSONObject("text").getString("highlight"))
        val legacy = ReaderMarks.decode("""[{"id":"$id","locator":$locator,"note":"Old note"}]""").single()
        assertEquals(MarkRules.NOTE, legacy.kind)
        assertEquals("yellow", legacy.color)
        assertEquals(listOf(saved), MarkRules.search(listOf(saved), "silver", MarkRules.HIGHLIGHT))
    }

    @Test fun highlightColorEditsAreNotLostInBackupConflicts() {
        val old = note().copy(kind = MarkRules.HIGHLIGHT, color = "yellow")
        val changed = old.copy(color = "green", modified = 2L)
        val result = MarkRules.merge(listOf(old), listOf(changed))
        assertEquals("green", result.first { it.id == id }.color)
        assertEquals(setOf("green", "yellow"), result.map { it.color }.toSet())
        val removed = changed.copy(deleted = true, modified = 3L, excerpt = "", note = "", title = "")
        assertTrue(MarkRules.merge(listOf(removed), listOf(old)).single().deleted)
    }

    @Test fun highlightsRequireRangeAndKnownColor() {
        val mark = note().copy(kind = MarkRules.HIGHLIGHT)
        assertThrows(IllegalArgumentException::class.java) {
            ReaderMarks.encode(listOf(mark.copy(color = "unknown")))
        }
        assertThrows(IllegalArgumentException::class.java) {
            ReaderMarks.encode(listOf(mark.copy(locator = """{"href":"chapter.xhtml","type":"application/xhtml+xml"}""")))
        }
        assertEquals(6, HighlightPalette.choices.map { it.id }.distinct().size)
        assertTrue(HighlightPalette.choices.all { it.light != it.dark })
    }


    @Test fun removingHighlightPreservesAttachedNoteAndDoesNotRestoreColorFromBackup() {
        val original = note("Keep this thought").copy(kind = MarkRules.HIGHLIGHT, color = "purple")
        val removed = MarkRules.unhighlight(original, 10L)
        assertEquals(MarkRules.NOTE, removed.kind)
        assertEquals(original.id, removed.id)
        assertEquals(original.note, removed.note)
        assertEquals(original.locator, removed.locator)
        assertFalse(removed.deleted)
        assertEquals(listOf(removed), MarkRules.merge(listOf(removed), listOf(original)))
        assertEquals(listOf(removed), MarkRules.merge(listOf(original), listOf(removed)))
        val empty = original.copy(title = "", note = "")
        val tombstone = MarkRules.unhighlight(empty, 10L)
        assertTrue(tombstone.deleted)
        assertTrue(MarkRules.merge(listOf(tombstone), listOf(empty)).single().deleted)
    }

    @Test fun unhighlightMatchesSelectedSubphraseButNotSameWordsElsewhere() {
        fun range(href: String, before: String, quote: String, after: String): JSONObject =
            JSONObject().put("href", href).put("type", "application/xhtml+xml").put("text",
                JSONObject().put("before", before).put("highlight", quote).put("after", after))
        val exact = range("chapter.xhtml", "Carl looked at ", "the moon", " and sighed.")
        val other = range("chapter.xhtml", "She pointed at ", "the moon", " and laughed.")
        val saved = note().copy(kind = MarkRules.HIGHLIGHT, locator = exact.toString())
        val repeated = saved.copy(id = "550e8400-e29b-41d4-a716-446655440001", locator = other.toString())
        assertEquals(listOf(saved), MarkRules.matchingHighlights(listOf(saved, repeated), exact))
        assertEquals(listOf(saved), MarkRules.matchingHighlights(listOf(saved, repeated),
            range("chapter.xhtml", "Carl looked at the ", "moon", " and sighed.")))
        assertTrue(MarkRules.matchingHighlights(listOf(saved), range("other.xhtml", "Carl looked at ", "the moon", " and sighed.")).isEmpty())
        assertTrue(MarkRules.matchingHighlights(listOf(saved), other).isEmpty())
    }

}
