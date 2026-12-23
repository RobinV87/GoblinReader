package online.goblin.reader

import org.junit.Assert.*
import org.junit.Test
import org.json.JSONObject

class VocabularyRulesTest {
    private val id = "550e8400-e29b-41d4-a716-446655440000"
    private val other = "550e8400-e29b-41d4-a716-446655440001"
    private val locator = """{"href":"chapter.xhtml","type":"application/xhtml+xml","title":"Chapter 1","text":{"before":"She showed ","highlight":"tenacity","after":" in battle."}}"""
    private fun entry() = VocabularyEntry(id, "tenacity", "en", definition = "Persistence", bookId = "a".repeat(64),
        bookTitle = "Example book", locator = locator, created = 1, modified = 1)

    @Test fun roundTripPreservesUnicodeContextAndTranslations() {
        val row = entry().copy(target = "nl", translation = "Volharding", note = "café 🟢\nSecond line")
        val restored = VocabularyRules.decode(VocabularyRules.encode(listOf(row))).single()
        assertEquals(row.note, restored.note)
        assertEquals(row.translation, restored.translation)
        assertEquals("tenacity", JSONObject(restored.locator).getJSONObject("text").getString("highlight"))
    }

    @Test fun samePassageMergesDefinitionsAndTranslationWithoutDuplicates() {
        val base = entry()
        val incoming = base.copy(id = other, definition = "", target = "nl", translation = "Volharding", modified = 2)
        val (rows, saved) = VocabularyRules.record(listOf(base), incoming)
        assertEquals(1, rows.size)
        assertEquals(id, saved.id)
        assertEquals("Persistence", saved.definition)
        assertEquals("Volharding", saved.translation)
        val repeated = VocabularyRules.record(rows, base.copy(modified = 3)).second
        assertEquals("Persistence", repeated.definition)
        val otherContext = incoming.copy(locator = locator.replace("She showed ", "His great "))
        assertEquals(2, VocabularyRules.record(rows, otherContext).first.size)
        assertEquals(2, VocabularyRules.record(rows, incoming.copy(target = "de")).first.size)
    }

    @Test fun searchAcrossBooksAndLanguages() {
        val base = entry()
        val translated = base.copy(id = other, source = "nl", bookId = "b".repeat(64), bookTitle = "Other novel", modified = 2)
        assertEquals(listOf(base), VocabularyRules.search(listOf(base, translated), "TENACITY persistence", "en"))
        assertEquals(listOf(translated), VocabularyRules.search(listOf(base, translated), "", book = translated.bookId))
        assertTrue(VocabularyRules.search(listOf(base.copy(deleted = true)), "").isEmpty())
    }

    @Test fun backupPreservesConflictingEditsAndDeletion() {
        val base = entry()
        val edited = base.copy(note = "My note", modified = 2)
        val merged = VocabularyRules.merge(listOf(edited), listOf(base))
        assertEquals(2, merged.size)
        assertEquals("My note", merged.first { it.id == id }.note)
        assertEquals(merged, VocabularyRules.merge(merged, listOf(base)))
        val tombstone = base.copy(deleted = true, term = "", modified = 3)
        assertTrue(VocabularyRules.merge(listOf(tombstone), listOf(base)).single().deleted)
        assertTrue(VocabularyRules.decode(VocabularyRules.mergeBackup(VocabularyRules.encode(listOf(base)), VocabularyRules.encode(listOf(tombstone)))).single().deleted)
    }

    @Test fun csvEscapesQuotesAndFormulaPrefixesAndOmitsDeleted() {
        val row = entry().copy(term = "=danger", note = "a \"quote\"")
        val csv = VocabularyRules.csv(listOf(row, row.copy(id = other, deleted = true)))
        assertTrue(csv.contains("\"'=danger\""))
        assertTrue(csv.contains("\"a \"\"quote\"\"\""))
        assertEquals(2, csv.lineSequence().filter { it.isNotBlank() }.count())
    }

    @Test fun validationRejectsInvalidOrOversizedEntries() {
        assertThrows(IllegalArgumentException::class.java) { VocabularyRules.encode(listOf(entry().copy(bookId = "bad"))) }
        assertThrows(IllegalArgumentException::class.java) { VocabularyRules.encode(listOf(entry().copy(note = "x".repeat(4001)))) }
        assertThrows(IllegalArgumentException::class.java) { VocabularyRules.encode(listOf(entry(), entry())) }
    }

    @Test fun importedDictionaryAttributionSurvivesVocabularyBackup() {
        val row = entry().copy(dictionaryAttribution = "Imported dictionary: My glossary", dictionarySource = "My own notes")
        val restored = VocabularyRules.decode(VocabularyRules.encode(listOf(row))).single()
        assertEquals("Imported dictionary: My glossary", VocabularyRules.attribution(restored))
        assertEquals("My own notes", VocabularyRules.definitionSource(restored))
        assertTrue(VocabularyRules.csv(listOf(restored)).contains("My glossary"))
        val merged = VocabularyRules.record(listOf(restored), entry().copy(id = other, definition = "Another sense", modified = 2)).second
        assertTrue(merged.dictionaryAttribution.contains("My glossary"))
        assertTrue(merged.dictionaryAttribution.contains("WordNet"))
    }

}
