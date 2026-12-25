package online.goblin.reader

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class PersonalCodexTest {
    private val id = "550e8400-e29b-41d4-a716-446655440000"
    private val bookId = "a".repeat(64)
    private val elements = listOf(
        IndexedTextElement(0, 0, "chapter1.xhtml", "Chapter 1", "Carl meets Donut.", cssSelector = "#p1"),
        IndexedTextElement(1, 0, "chapter1.xhtml", "Chapter 1", "Donut has a secret.", cssSelector = "#p2"),
        IndexedTextElement(2, 1, "chapter2.xhtml", "Chapter 2", "The secret is revealed.", cssSelector = "#p1"),
    )
    private fun scope(ordinal: Int, offset: Int = elements[ordinal].text.length) =
        ReadingCutoff(ordinal, offset, elements[ordinal].chapter)

    private fun note(cutoff: ReadingCutoff = scope(1)) = CodexNote(
        id, "donut", "Donut", PersonalCodexRules.THEORY, "My own theory",
        PersonalCodexRules.boundary(elements, cutoff), false, created = 1, modified = 1,
    )

    private fun locator(href: String, quote: String, before: String = "", after: String = "") =
        JSONObject().put("href", href).put("type", "application/xhtml+xml")
            .put("text", JSONObject().put("highlight", quote).put("before", before).put("after", after)).toString()

    @Test fun laterNotesStayHiddenDuringBacktrackingIncludingSameParagraph() {
        val row = note()
        assertFalse(PersonalCodexRules.visible(row, elements, scope(0), false))
        assertFalse(PersonalCodexRules.visible(row, elements, scope(1, 5), false))
        assertTrue(PersonalCodexRules.visible(row, elements, scope(1), false))
        assertTrue(PersonalCodexRules.visible(row, elements, scope(2), false))
        assertFalse(PersonalCodexRules.visible(row, elements, null, false))
    }

    @Test fun wholeBookNotesRequireExplicitReveal() {
        val row = note().copy(wholeBookOnly = true, boundary = null)
        assertFalse(PersonalCodexRules.visible(row, elements, scope(2), false))
        assertTrue(PersonalCodexRules.visible(row, elements, null, true))
        assertFalse(PersonalCodexRules.visible(row.copy(deleted = true), elements, null, true))
    }

    @Test fun reindexResolvesVerifiedTextAndSelectorRatherThanBlindOrdinal() {
        val row = note()
        val shifted = elements.map { it.copy(ordinal = it.ordinal + 10) }
        assertFalse(PersonalCodexRules.visible(row, shifted, ReadingCutoff(10, 100), false))
        assertTrue(PersonalCodexRules.visible(row, shifted, ReadingCutoff(11, 100), false))
        val changed = elements.map { if (it.ordinal == 1) it.copy(text = "Different paragraph") else it }
        assertFalse(PersonalCodexRules.visible(row, changed, scope(2), false))
        val ambiguous = elements + elements[1].copy(ordinal = 3)
        assertNull(PersonalCodexRules.resolve(row.boundary, ambiguous))
    }

    @Test fun attachedPassageCannotBypassTheNoteBoundary() {
        val source = locator("chapter2.xhtml", "secret is revealed")
        val row = note().copy(sourceLocator = source, excerpt = "secret is revealed")
        assertFalse(PersonalCodexRules.visible(row, elements, scope(1), false))
        assertTrue(PersonalCodexRules.visible(row, elements, scope(2), false))
        assertFalse(PersonalCodexRules.passageVisible(source, elements, scope(2, 8)))
        assertNull(PersonalCodexRules.passageBoundary(locator("chapter1.xhtml", "Donut"), elements))
        assertNotNull(PersonalCodexRules.passageBoundary(locator("chapter1.xhtml", "Donut", "Carl meets ", "."), elements))
    }

    @Test fun reassignmentNeverMovesSpoilerBoundaryBackward() {
        val original = note()
        val earlier = PersonalCodexRules.moveScope(original, "princessdonut",
            PersonalCodexRules.boundary(elements, scope(0)), false, elements)
        assertEquals(original.boundary, earlier.boundary)
        assertEquals("Donut", earlier.entityName)
        assertTrue(PersonalCodexRules.belongs(earlier, "princessdonut"))
        assertFalse(PersonalCodexRules.belongs(earlier, "donut"))
        val later = PersonalCodexRules.moveScope(original, "princessdonut",
            PersonalCodexRules.boundary(elements, scope(2)), false, elements)
        assertFalse(PersonalCodexRules.visible(later, elements, scope(1), false))
        assertTrue(PersonalCodexRules.visible(later, elements, scope(2), false))
        assertTrue(PersonalCodexRules.moveScope(original, "other", null, true, elements).wholeBookOnly)
    }

    @Test fun backupRoundTripKeepsTheoryAndSourceAndRespectsDeletion() {
        val row = note().copy(sourceLocator = locator("chapter1.xhtml", "Carl meets Donut"),
            excerpt = "Carl meets Donut")
        assertEquals(row, PersonalCodexRules.decode(PersonalCodexRules.encode(listOf(row))).single())
        val edited = row.copy(text = "Updated theory", modified = 2)
        assertEquals(listOf(edited), PersonalCodexRules.merge(listOf(row), listOf(edited)))
        val tombstone = edited.copy(text = "", excerpt = "", sourceLocator = "", deleted = true, modified = 3)
        assertEquals(listOf(tombstone), PersonalCodexRules.decode(PersonalCodexRules.mergeBackup(
            PersonalCodexRules.encode(listOf(tombstone)), PersonalCodexRules.encode(listOf(row)))))
        val conflicting = edited.copy(text = "Another thought")
        val merged = PersonalCodexRules.merge(listOf(edited), listOf(conflicting))
        assertEquals(2, merged.size)
        assertEquals(merged, PersonalCodexRules.merge(merged, listOf(conflicting)))
    }

    @Test fun profileEntriesRoundTripAndRespectTheSameSpoilerAndBackupRules() {
        val attr = note().copy(kind = PersonalCodexRules.ATTRIBUTE, label = "Occupation", text = "Pilot")
        val desc = note().copy(id = "550e8400-e29b-41d4-a716-446655440001", kind = PersonalCodexRules.DESCRIPTION, text = "My description")
        val rows = listOf(attr, desc)
        assertEquals(rows, PersonalCodexRules.decode(PersonalCodexRules.encode(rows)))
        assertEquals(rows, PersonalCodexRules.decode(PersonalCodexRules.mergeBackup("[]", PersonalCodexRules.encode(rows))))
        assertTrue(rows.none { PersonalCodexRules.visible(it, elements, scope(0), false) })
        assertTrue(rows.all { PersonalCodexRules.visible(it, elements, scope(1), false) })
        assertThrows(IllegalArgumentException::class.java) {
            PersonalCodexRules.encode(listOf(attr.copy(label = "")))
        }
        assertThrows(IllegalArgumentException::class.java) {
            PersonalCodexRules.encode(listOf(attr.copy(text = "")))
        }
    }

    private val entityId = "550e8400-e29b-41d4-a716-446655440010"
    private fun entity(cutoff: ReadingCutoff = scope(1), origin: String = "") = CodexNote(
        entityId, entityId, "Donut", PersonalCodexRules.ENTITY, "Donut",
        PersonalCodexRules.boundary(elements, cutoff), false, created = 2, modified = 2,
        label = "Character", originId = origin
    )

    @Test fun manualEntitySurvivesReindexAndBackupWithoutGeneratedIdentity() {
        val saved = entity()
        val rows = listOf(saved, note().copy(entityId = saved.id))
        val key = "codexNotes:$bookId"
        val backup = BackupPreferences.export(mapOf(key to PersonalCodexRules.encode(rows)))
        val restored = BackupPreferences.plan(emptyMap<String, Any>(), backup)[key] as String
        assertEquals(rows, PersonalCodexRules.decode(restored))
        val shifted = elements.map { it.copy(ordinal = it.ordinal + 10) }
        assertEquals(listOf(saved), PersonalCodexRules.visibleEntities(rows, shifted, ReadingCutoff(11, 100), false))
        assertTrue(PersonalCodexRules.visibleEntities(rows, shifted, ReadingCutoff(10, 100), false).isEmpty())
        assertFalse(PersonalCodexRules.belongs(saved, saved.id))
    }

    @Test fun adoptionMovesExactNotesAtomicallyAndPreservesScope() {
        val original = note(scope(0))
        val future = note(scope(2)).copy(id = "550e8400-e29b-41d4-a716-446655440011")
        val unrelated = note().copy(id = "550e8400-e29b-41d4-a716-446655440012", entityId = "other")
        val saved = entity(origin = "donut")
        val rows = PersonalCodexRules.createEntityRows(listOf(original, future, unrelated), saved, null, elements)
        val moved = rows.single { it.id == original.id }
        val later = rows.single { it.id == future.id }
        assertEquals(saved.id, moved.entityId)
        assertEquals(saved.id, later.entityId)
        assertEquals(unrelated, rows.single { it.id == unrelated.id })
        assertFalse(PersonalCodexRules.visible(moved, elements, scope(0), false))
        assertTrue(PersonalCodexRules.visible(moved, elements, scope(1), false))
        assertFalse(PersonalCodexRules.visible(later, elements, scope(1), false))
        assertTrue(PersonalCodexRules.visible(later, elements, scope(2), false))
        assertNull(PersonalCodexRules.adoptedEntity(PersonalCodexRules.visibleEntities(rows, elements, scope(0), false), "donut"))
        assertEquals(saved, PersonalCodexRules.adoptedEntity(PersonalCodexRules.visibleEntities(rows, elements, scope(1), false), "donut"))
        assertNull(PersonalCodexRules.adoptedEntity(listOf(saved), "other"))
        assertThrows(IllegalArgumentException::class.java) {
            PersonalCodexRules.createEntityRows(rows, saved.copy(id = "550e8400-e29b-41d4-a716-446655440099",
                entityId = "550e8400-e29b-41d4-a716-446655440099"), null, elements)
        }
    }

    @Test fun renameAndCustomCategoryKeepIdButDoNotRevealNewLabelWhenBacktracking() {
        val saved = entity()
        val originalNote = note().copy(entityId = saved.id)
        val updated = PersonalCodexRules.editEntityRows(listOf(saved, originalNote), saved.id,
            "Princess Donut", "Royal companion", PersonalCodexRules.boundary(elements, scope(2)), false, elements, 4)
        val renamed = updated.single { it.kind == PersonalCodexRules.ENTITY }
        assertEquals(saved.id, renamed.id)
        assertEquals(saved.id, renamed.entityId)
        assertEquals("Royal companion", renamed.label)
        assertEquals(originalNote, updated.single { it.id == originalNote.id })
        assertTrue(PersonalCodexRules.visibleEntities(updated, elements, scope(1), false).isEmpty())
        assertEquals(listOf(renamed), PersonalCodexRules.visibleEntities(updated, elements, scope(2), false))
        assertEquals(updated, PersonalCodexRules.decode(PersonalCodexRules.encode(updated)))
    }

    @Test fun entityConflictsKeepValidSeparateIdentityWithoutDuplicatingAdoption() {
        val saved = entity(origin = "donut")
        val concurrent = saved.copy(entityName = "Other name", text = "Other name")
        val merged = PersonalCodexRules.merge(listOf(saved), listOf(concurrent))
        assertEquals(2, merged.size)
        assertEquals(2, merged.map { it.entityId }.distinct().size)
        assertEquals(1, merged.count { it.originId == "donut" })
        assertEquals(merged, PersonalCodexRules.decode(PersonalCodexRules.encode(merged)))
        assertEquals(merged, PersonalCodexRules.merge(merged, listOf(concurrent)))
    }

    @Test fun invalidNotesCannotBeImported() {
        assertTrue(PersonalCodexRules.isKey("codexNotes:$bookId"))
        assertFalse(PersonalCodexRules.isKey("codexNotes:bad"))
        assertThrows(IllegalArgumentException::class.java) {
            PersonalCodexRules.encode(listOf(note().copy(boundary = null)))
        }
        assertThrows(IllegalArgumentException::class.java) {
            PersonalCodexRules.encode(listOf(note().copy(sourceLocator = locator("chapter1.xhtml", "Donut"), excerpt = "Other")))
        }
        assertThrows(IllegalArgumentException::class.java) {
            PersonalCodexRules.encode(listOf(note().copy(text = "x".repeat(PersonalCodexRules.MAX_TEXT + 1))))
        }
    }
}
