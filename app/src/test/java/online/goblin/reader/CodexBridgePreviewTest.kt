package online.goblin.reader

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class CodexBridgePreviewTest {
    private val elements = listOf(
        IndexedTextElement(0, 0, "one.xhtml", "One", "First discovery.", cssSelector = "#p1"),
        IndexedTextElement(1, 1, "two.xhtml", "Two", "Later discovery.", cssSelector = "#p2"),
    )
    private val cutoff = ReadingCutoff(0, elements[0].text.length, "One")
    private fun note(i: Int, text: String, ordinal: Int = 0, whole: Boolean = false): CodexNote {
        val boundary = PersonalCodexRules.boundary(elements, ReadingCutoff(ordinal, elements[ordinal].text.length, elements[ordinal].chapter))
        return CodexNote("550e8400-e29b-41d4-a716-44665544000$i", "legacy", "Character",
            PersonalCodexRules.NOTE, text, boundary, whole, created = 1, modified = 1)
    }
    @Test fun previewContainsOnlyShieldedVisibleProjection() {
        val visible = note(1, "Known")
        val future = note(2, "Future secret", 1)
        val whole = note(3, "Whole book secret", whole = true)
        val deleted = note(4, "Deleted secret").copy(deleted = true)
        val wiki = PersonalCodexRules.wikiSnapshot(listOf(visible, future, whole, deleted), elements, cutoff, false)
        val raw = CodexBridgePreview.encode(wiki)
        val json = JSONObject(raw)
        assertEquals(1, json.getJSONArray("notes").length())
        assertEquals("Known", json.getJSONArray("notes").getJSONObject(0).getString("text"))
        listOf("Future secret", "Whole book secret", "Deleted secret", "sourceLocator", "boundary", "excerpt").forEach {
            assertFalse(raw.contains(it))
        }
        assertEquals(0, JSONObject(CodexBridgePreview.encode(PersonalCodexRules.wikiSnapshot(
            listOf(visible), elements, null, false))).getJSONArray("notes").length())
    }

    @Test fun rejectsEstimatedCutoff() {
        assertFalse(CodexBridgePreview.verifiedScope(null))
        assertFalse(CodexBridgePreview.verifiedScope(cutoff.copy(diagnostic = "resource matched by book progression")))
        assertFalse(CodexBridgePreview.verifiedScope(cutoff.copy(diagnostic = "first visible block (page-end unavailable)")))
        assertTrue(CodexBridgePreview.verifiedScope(cutoff.copy(diagnostic = "end of visible page/spread")))
    }

    @Test fun rejectsOversizedProjectionAndInvalidNonce() {
        val rows = List(25) { note(1, "x".repeat(12000)) }
        assertThrows(IllegalArgumentException::class.java) {
            CodexBridgePreview.encode(CodexWikiSnapshot(emptyList(), emptyList(), rows))
        }
        assertFalse(CodexBridgePreview.validNonce("not-a-nonce"))
        assertTrue(CodexBridgePreview.validNonce("550e8400-e29b-41d4-a716-446655440001"))
    }
}
