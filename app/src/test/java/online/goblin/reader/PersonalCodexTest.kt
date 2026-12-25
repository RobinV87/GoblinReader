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

    private val targetId = "550e8400-e29b-41d4-a716-446655440020"
    private val linkId = "550e8400-e29b-41d4-a716-446655440021"
    private fun endpoints(): List<CodexNote> = listOf(
        entity(scope(0)),
        entity(scope(1)).copy(id = targetId, entityId = targetId, entityName = "Carl", text = "Carl")
    )

    @Test fun linkIsDirectedAndBothProfilesSeeTheSameRecord() {
        val rows = PersonalCodexRules.saveLinkRows(endpoints(), linkId, entityId, targetId,
            "is friend of", "", elements, scope(1), false, 10)
        val link = PersonalCodexRules.visibleLinks(rows, elements, scope(1), false).single()
        assertEquals(entityId, link.source.id)
        assertEquals(targetId, link.target.id)
        assertEquals("is friend of", link.record.label)
        assertEquals(listOf(link), PersonalCodexRules.visibleLinks(rows, elements, scope(1), false, entityId))
        assertEquals(listOf(link), PersonalCodexRules.visibleLinks(rows, elements, scope(1), false, targetId))
        assertTrue(PersonalCodexRules.visibleLinks(rows, elements, scope(0), false).isEmpty())
        assertFalse(PersonalCodexRules.belongs(link.record, entityId))
        assertEquals(rows, PersonalCodexRules.decode(PersonalCodexRules.encode(rows)))
    }

    @Test fun hiddenMissingOrRenamedEndpointCannotRevealLink() {
        val rows = PersonalCodexRules.saveLinkRows(endpoints(), linkId, entityId, targetId,
            "is ally of", "My observation", elements, scope(1), false, 10)
        val renamed = PersonalCodexRules.editEntityRows(rows, targetId, "New name", "Character",
            PersonalCodexRules.boundary(elements, scope(2)), false, elements, 11)
        assertTrue(PersonalCodexRules.visibleLinks(renamed, elements, scope(1), false).isEmpty())
        assertEquals("New name", PersonalCodexRules.visibleLinks(renamed, elements, scope(2), false).single().target.entityName)
        assertTrue(PersonalCodexRules.visibleLinks(rows.filterNot { it.id == targetId }, elements, scope(2), false).isEmpty())
        val hidden = rows.map { if (it.id == targetId) it.copy(wholeBookOnly = true) else it }
        assertTrue(PersonalCodexRules.visibleLinks(hidden, elements, scope(2), false).isEmpty())
        assertEquals(1, PersonalCodexRules.visibleLinks(hidden, elements, null, true).size)
    }

    @Test fun editedLinkAdvancesBoundaryAndCannotChangeEndpoints() {
        val rows = PersonalCodexRules.saveLinkRows(endpoints(), linkId, entityId, targetId,
            "knows", "", elements, scope(1), false, 10)
        val edited = PersonalCodexRules.saveLinkRows(rows, linkId, entityId, targetId,
            "is mentor of", "A later discovery", elements, scope(2), false, 11)
        assertTrue(PersonalCodexRules.visibleLinks(edited, elements, scope(1), false).isEmpty())
        assertEquals("is mentor of", PersonalCodexRules.visibleLinks(edited, elements, scope(2), false).single().record.label)
        assertThrows(IllegalArgumentException::class.java) {
            PersonalCodexRules.saveLinkRows(rows, linkId, targetId, entityId, "knows", "", elements, scope(2), false, 12)
        }
        assertThrows(IllegalArgumentException::class.java) {
            PersonalCodexRules.saveLinkRows(endpoints(), linkId, entityId, targetId, "knows", "", elements, scope(0), false, 10)
        }
        assertThrows(IllegalArgumentException::class.java) {
            PersonalCodexRules.saveLinkRows(endpoints(), linkId, entityId, entityId, "knows", "", elements, scope(1), false, 10)
        }
    }

    @Test fun backupRoundTripAndDeletionRetainEndpointsAndPreventOldLinkResurrection() {
        val rows = PersonalCodexRules.saveLinkRows(endpoints(), linkId, entityId, targetId,
            "serves", "", elements, scope(1), false, 10)
        val key = "codexNotes:$bookId"
        val backup = BackupPreferences.export(mapOf(key to PersonalCodexRules.encode(rows)))
        val restored = BackupPreferences.plan(emptyMap<String, Any>(), backup)[key] as String
        assertEquals(rows, PersonalCodexRules.decode(restored))
        val deleted = PersonalCodexRules.deleteLinkRows(rows, linkId, elements, scope(2), false, 11)
        val merged = PersonalCodexRules.decode(PersonalCodexRules.mergeBackup(PersonalCodexRules.encode(deleted), restored))
        assertTrue(merged.single { it.id == linkId }.deleted)
        assertTrue(PersonalCodexRules.visibleLinks(merged, elements, scope(2), false).isEmpty())
        assertEquals(endpoints(), merged.filter { it.kind == PersonalCodexRules.ENTITY })
        assertEquals(merged, PersonalCodexRules.merge(merged, rows))
    }

    @Test fun wholeBookLinksAndMalformedRecordsStayOutOfShieldedViews() {
        val rows = PersonalCodexRules.saveLinkRows(endpoints(), linkId, entityId, targetId,
            "is enemy of", "", elements, null, true, 10)
        assertTrue(PersonalCodexRules.visibleLinks(rows, elements, scope(2), false).isEmpty())
        val link = PersonalCodexRules.visibleLinks(rows, elements, null, true).single().record
        assertThrows(IllegalArgumentException::class.java) {
            PersonalCodexRules.encode(listOf(link.copy(targetId = entityId)))
        }
        assertThrows(IllegalArgumentException::class.java) {
            PersonalCodexRules.encode(listOf(link.copy(label = "")))
        }
        assertThrows(IllegalArgumentException::class.java) {
            PersonalCodexRules.merge(listOf(link), listOf(link.copy(targetId = "550e8400-e29b-41d4-a716-446655440099")))
        }
    }

    @Test fun wikiSnapshotCountsCategoriesAndSearchOnlyVisibleContent() {
        val early = entity(scope(0))
        val late = entity(scope(2)).copy(id = targetId, entityId = targetId,
            entityName = "Secret city", text = "Secret city", label = "Location", modified = 4)
        val earlyNote = note(scope(0)).copy(entityId = early.id, text = "Trusted companion")
        val laterNote = note(scope(2)).copy(id = "550e8400-e29b-41d4-a716-446655440030",
            entityId = late.id, entityName = late.entityName, text = "Hidden discovery", modified = 5)
        val rows = PersonalCodexRules.saveLinkRows(listOf(early, late, earlyNote, laterNote),
            linkId, early.id, late.id, "visits", "Secret route", elements, scope(2), false, 10)
        val safe = PersonalCodexRules.wikiSnapshot(rows, elements, scope(1), false)
        assertEquals(listOf(early), safe.entries)
        assertEquals(listOf("Character" to 1), safe.categories)
        assertEquals(listOf(earlyNote), safe.notes)
        assertTrue(safe.links.isEmpty())
        assertEquals(1, safe.noteCount(early.id))
        assertEquals(0, safe.linkCount(early.id))
        assertTrue(safe.findEntries("secret").isEmpty())
        assertTrue(safe.findLinks("secret").isEmpty())
        assertTrue(safe.findNotes("hidden").isEmpty())
        val full = PersonalCodexRules.wikiSnapshot(rows, elements, scope(2), false)
        assertEquals(listOf("Character" to 1, "Location" to 1), full.categories)
        assertEquals(listOf(late), full.findEntries("SECRET", "location"))
        assertEquals(1, full.findLinks("route").size)
        assertEquals(listOf(laterNote), full.findNotes("discovery"))
        assertEquals(1, full.linkCount(early.id))
        assertEquals(late, full.recentEntries().first())
    }

    @Test fun wikiKeepsLegacyNotesButHidesKnownFutureOwnersAndDeletedRows() {
        val saved = entity(scope(2))
        val ownerNote = note(scope(0)).copy(entityId = saved.id, text = "Earlier note")
        val legacy = note(scope(0)).copy(id = "550e8400-e29b-41d4-a716-446655440031",
            entityId = "legacy", entityName = "Unconfirmed entry", text = "Recoverable note")
        val deleted = legacy.copy(id = "550e8400-e29b-41d4-a716-446655440032",
            deleted = true, text = "")
        val rows = listOf(saved, ownerNote, legacy, deleted)
        val early = PersonalCodexRules.wikiSnapshot(rows, elements, scope(0), false)
        assertTrue(early.entries.isEmpty())
        assertEquals(listOf(legacy), early.notes)
        assertTrue(early.findNotes("Earlier").isEmpty())
        val whole = PersonalCodexRules.wikiSnapshot(rows, elements, null, true)
        assertEquals(2, whole.notes.size)
        assertEquals("Donut", whole.ownerName(ownerNote))
        assertEquals("Unconfirmed entry", whole.ownerName(legacy))
        assertTrue(PersonalCodexRules.wikiSnapshot(rows, elements, null, false).notes.isEmpty())
    }

    @Test fun wikiGroupsCustomCategoriesCaseInsensitivelyAndSearchesVisibleText() {
        val first = entity(scope(0)).copy(label = "Royal Court")
        val second = entity(scope(0)).copy(id = targetId, entityId = targetId,
            entityName = "Carl", text = "Carl", label = "royal court")
        val attribute = note(scope(0)).copy(entityId = first.id, kind = PersonalCodexRules.ATTRIBUTE,
            label = "Occupation", text = "Archivist")
        val snapshot = PersonalCodexRules.wikiSnapshot(listOf(first, second, attribute), elements, scope(0), false)
        assertEquals(1, snapshot.categories.size)
        assertEquals(2, snapshot.categories.single().second)
        assertEquals(2, snapshot.findEntries("", "ROYAL COURT").size)
        assertEquals(listOf(first), snapshot.findEntries("DONUT", "royal court"))
        assertEquals(listOf(attribute), snapshot.findNotes("occupation"))
        assertEquals(listOf(attribute), snapshot.findNotes("ARCHIVIST"))
    }

    @Test fun backupAuditRejectsWrongKindEndpointButPreservesMissingEndpoint() {
        val rows = PersonalCodexRules.saveLinkRows(endpoints(), linkId, entityId, targetId,
            "visits", "", elements, scope(1), false, 10)
        val audit = PersonalCodexRules.auditBackup(rows)
        assertEquals(2, audit.entities)
        assertEquals(1, audit.links)
        assertEquals(0, audit.danglingLinks)
        val partial = rows.filterNot { it.id == targetId }
        val restored = PersonalCodexRules.decode(PersonalCodexRules.mergeBackup("[]", PersonalCodexRules.encode(partial)))
        assertEquals(1, PersonalCodexRules.auditBackup(restored).danglingLinks)
        assertTrue(PersonalCodexRules.visibleLinks(restored, elements, scope(2), false).isEmpty())
        val repaired = PersonalCodexRules.decode(PersonalCodexRules.mergeBackup(
            PersonalCodexRules.encode(restored), PersonalCodexRules.encode(listOf(rows.single { it.id == targetId }))))
        assertEquals(0, PersonalCodexRules.auditBackup(repaired).danglingLinks)
        val wrongKind = note().copy(id = targetId)
        assertThrows(IllegalArgumentException::class.java) {
            PersonalCodexRules.mergeBackup("[]", PersonalCodexRules.encode(partial + wrongKind))
        }
    }

    @Test fun backupAuditCountsDuplicateOriginsWithoutSilentlyMergingEntities() {
        val first = entity(origin = "same")
        val second = first.copy(id = targetId, entityId = targetId)
        val rows = listOf(first, second)
        val decoded = PersonalCodexRules.decode(PersonalCodexRules.mergeBackup("[]", PersonalCodexRules.encode(rows)))
        assertEquals(2, decoded.size)
        assertEquals(1, PersonalCodexRules.auditBackup(decoded).duplicateOrigins)
    }

    // Freeze alpha.64's exact field order and optional-field behavior. Compare
    // using the same JSON implementation to preserve historical conflict IDs.
    private fun alpha64Encode(rows: List<CodexNote>): String {
        val array = org.json.JSONArray()
        rows.forEach { row ->
            val b = row.boundary
            array.put(JSONObject().put("id", row.id).put("entityId", row.entityId).put("entityName", row.entityName)
                .put("kind", row.kind).put("text", row.text).put("wholeBookOnly", row.wholeBookOnly)
                .put("boundary", if (b == null) JSONObject.NULL else JSONObject().put("ordinal", b.ordinal)
                    .put("offset", b.offset).put("href", b.href).put("hash", b.textHash).put("chapter", b.chapter)
                    .put("selector", b.selector ?: JSONObject.NULL))
                .put("sourceLocator", row.sourceLocator).put("excerpt", row.excerpt)
                .put("created", row.created).put("modified", row.modified).put("deleted", row.deleted)
                .apply { if (row.label.isNotBlank()) put("label", row.label); if (row.originId.isNotBlank()) put("originId", row.originId); if (row.targetId.isNotBlank()) put("targetId", row.targetId) })
        }
        return array.toString()
    }


    @Test fun sharedJournalPreservesAlpha64BytesAndConflictIds() {
        val entity = entity(origin = "donut")
        val target = entity.copy(id = targetId, entityId = targetId,
            entityName = "Carl", text = "Carl", originId = "")
        val original = note().copy(entityId = entity.id, sourceLocator = locator("chapter1.xhtml", "Carl meets Donut"),
            excerpt = "Carl meets Donut")
        val attribute = original.copy(id = "550e8400-e29b-41d4-a716-446655440030",
            kind = PersonalCodexRules.ATTRIBUTE, label = "Occupation", text = "Pilot")
        val description = original.copy(id = "550e8400-e29b-41d4-a716-446655440031",
            kind = PersonalCodexRules.DESCRIPTION, text = "My description", wholeBookOnly = true, boundary = null)
        val rows = PersonalCodexRules.saveLinkRows(listOf(entity, target, original, attribute, description),
            linkId, entity.id, target.id, "knows", "", elements, scope(2), false, 10)
        val legacy = alpha64Encode(rows)
        assertEquals(legacy, PersonalCodexRules.encode(rows))
        assertEquals(rows, PersonalCodexRules.decode(legacy))
        assertEquals(legacy, PersonalCodexRules.mergeBackup("[]", legacy))
        val incoming = original.copy(text = "Concurrent revision")
        val copyId = java.util.UUID.nameUUIDFromBytes(alpha64Encode(listOf(incoming)).toByteArray(Charsets.UTF_8)).toString()
        val merged = PersonalCodexRules.merge(listOf(original), listOf(incoming))
        assertEquals(incoming.copy(id = copyId), merged.last())
        assertEquals(merged, PersonalCodexRules.merge(merged, listOf(incoming)))
        val deleted = original.copy(deleted = true, text = "", excerpt = "", sourceLocator = "", modified = 2)
        assertEquals(listOf(deleted), PersonalCodexRules.decode(
            PersonalCodexRules.mergeBackup(alpha64Encode(listOf(deleted)), alpha64Encode(listOf(original)))))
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
