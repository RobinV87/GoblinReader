package online.goblin.reader

import org.junit.Assert.*
import org.junit.Test

class StorySparkRulesTest {
    private val descriptors = listOf(ResourceDescriptor(0, "one.xhtml"), ResourceDescriptor(1, "two.xhtml"),
        ResourceDescriptor(2, "three.xhtml"))
    private fun row(ordinal: Int, resource: Int, text: String, selector: String, role: String = "body") =
        IndexedTextElement(ordinal, resource, descriptors[resource].href, "Chapter", text, cssSelector = selector, role = role)
    private val rows = listOf(
        row(0, 0, "Mara entered the old library and looked for the missing map.", "#a"),
        row(1, 1, "Mara returned to the library with Elias and placed the map on the table.", "#b"),
        row(2, 1, "UNREAD_ANCHOR must never appear in a story reminder or refresher.", "#c"),
        row(3, 1, "UNREAD_LATER must never appear in a story reminder or refresher.", "#d"),
        row(4, 2, "UNREAD_FINAL must never appear in a story reminder or refresher.", "#e")
    )

    @Test fun exactAnchorExcludesCurrentParagraphAndFutureResources() {
        val result = StorySparkRules.passages(rows, descriptors, "two.xhtml", "#c")
        assertEquals(listOf(1, 0), result.map { it.ordinal })
        assertFalse(result.toString().contains("UNREAD"))
    }

    @Test fun missingOrAmbiguousSelectorUsesOnlyEarlierResources() {
        assertEquals(listOf(0), StorySparkRules.passages(rows, descriptors, "two.xhtml", null).map { it.ordinal })
        val ambiguous = rows.map { if (it.ordinal == 3) it.copy(cssSelector = "#c") else it }
        assertEquals(listOf(0), StorySparkRules.passages(ambiguous, descriptors, "two.xhtml", "#c").map { it.ordinal })
        assertTrue(StorySparkRules.passages(rows, descriptors, "unknown.xhtml", "#c").isEmpty())
        assertTrue(StorySparkRules.passages(rows, descriptors, "one.xhtml", "#a").isEmpty())
    }

    @Test fun onlyUniqueProseAndBoundedExcerptCountAndLength() {
        val prose = "The traveller opened the door and stepped into the room. ".repeat(20)
        val input = listOf(
            row(0, 0, "A long heading containing information that should not be shown.", "#h", "heading"),
            row(1, 0, prose, "#1"),
            row(2, 0, prose, "#2"),
            row(3, 0, "A different passage with at least forty characters in it.", "#3"),
            row(4, 0, "Another different passage with at least forty characters.", "#4"),
            row(5, 1, "UNREAD text that is not eligible for display at all.", "#a"))
        val result = StorySparkRules.passages(input, descriptors, "two.xhtml", "#a")
        assertEquals(listOf(4, 3, 2), result.map { it.ordinal })
        assertTrue(result.all { it.text.length <= 240 })
        assertTrue(result.last().text.endsWith("…"))
        assertFalse(result.toString().contains("UNREAD"))
    }
}
