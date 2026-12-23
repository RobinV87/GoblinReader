package online.goblin.reader

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ReaderSearchTest {
    private val elements = listOf(
        IndexedTextElement(
            ordinal = 0,
            resourceIndex = 0,
            href = "chapter1.xhtml",
            chapter = "Chapter One",
            text = "Maia met Csevet in the palace. Maia was afraid.",
            progression = 0.0,
            totalProgression = 0.0,
            cssSelector = "#p1",
        ),
        IndexedTextElement(
            ordinal = 1,
            resourceIndex = 0,
            href = "chapter1.xhtml",
            chapter = "Chapter One",
            text = "Later, Maia trusted Csevet. The secret heir arrived.",
            progression = 0.5,
            totalProgression = 0.1,
            cssSelector = "#p2",
        ),
        IndexedTextElement(
            ordinal = 2,
            resourceIndex = 1,
            href = "chapter2.xhtml",
            chapter = "Chapter Two",
            text = "Maia learned that Csevet was the secret heir all along.",
            progression = 0.0,
            totalProgression = 0.5,
            cssSelector = "#p1",
        ),
    )

    @Test
    fun shieldedSearchDoesNotLeakFutureCountOrSnippet() {
        val cutoff = ReadingCutoff(elementOrdinal = 0, charLimit = elements[0].text.length)
        val outcome = ReaderSearch.search(
            elements = elements,
            query = "secret heir",
            cutoff = cutoff,
            wholeBook = false,
        )

        assertEquals(0, outcome.totalCount)
        assertTrue(outcome.occurrences.isEmpty())
    }

    @Test
    fun wholeBookSearchIsSeparateAndFindsFutureResults() {
        val cutoff = ReadingCutoff(elementOrdinal = 0, charLimit = elements[0].text.length)
        val outcome = ReaderSearch.search(
            elements = elements,
            query = "secret heir",
            cutoff = cutoff,
            wholeBook = true,
        )

        assertEquals(2, outcome.totalCount)
        assertEquals(listOf(1, 2), outcome.occurrences.map { it.element.ordinal })
    }

    @Test
    fun cutoffInsideElementTruncatesSnippetAfterText() {
        val text = "Maia entered. The hidden crown was behind the door."
        val local = listOf(
            IndexedTextElement(0, 0, "chapter1.xhtml", "Chapter One", text),
        )
        val cutoff = ReadingCutoff(0, "Maia entered.".length)
        val outcome = ReaderSearch.search(local, "Maia", cutoff, wholeBook = false)

        assertEquals(1, outcome.totalCount)
        assertFalse(outcome.occurrences.single().snippet.contains("hidden crown"))
    }

    @Test
    fun contextUsesOnlyEvidenceAtOrBeforeCutoff() {
        val cutoff = ReadingCutoff(elementOrdinal = 1, charLimit = elements[1].text.length)
        val summary = ReaderSearch.context(elements, "Maia", cutoff)

        assertEquals(3, summary.totalCount)
        assertEquals(0, summary.first?.element?.ordinal)
        assertEquals(1, summary.latest?.element?.ordinal)
        assertEquals(listOf("Chapter One" to 3), summary.chapterCounts)
        assertTrue(summary.passages.none { it.snippet.contains("all along") })
        assertTrue(summary.coOccurringTerms.any { it.first == "Csevet" })
    }

    @Test
    fun selectedOccurrenceAnchorsCutoffBeforeLaterSameResourceText() {
        val cutoff = ReaderSearch.resolveCutoff(
            elements = elements,
            href = "chapter1.xhtml",
            progression = 0.0,
            totalProgression = 0.0,
            cssSelector = "#p1",
            selectedText = "Csevet",
        )

        assertEquals(0, cutoff?.elementOrdinal)
        val summary = ReaderSearch.context(elements, "Csevet", cutoff)
        assertEquals(1, summary.totalCount)
        assertFalse(summary.passages.single().snippet.contains("trusted"))
    }

    @Test
    fun searchIsCaseAndDiacriticInsensitiveAndWholeWordAware() {
        val local = listOf(
            IndexedTextElement(
                ordinal = 0,
                resourceIndex = 0,
                href = "chapter1.xhtml",
                chapter = "Chapter One",
                text = "Élodie's friend Elodie arrived. Elodiesque is not a name.",
            ),
        )
        val outcome = ReaderSearch.search(
            elements = local,
            query = "elodie",
            cutoff = ReadingCutoff(0, local[0].text.length),
            wholeBook = false,
            wholeWord = true,
        )

        assertEquals(2, outcome.totalCount)
        assertEquals("Élodie's", outcome.occurrences.first().snippetMatch)
    }

    @Test
    fun hrefKeysIgnoreFragmentsAndCase() {
        assertEquals(
            ReaderSearch.hrefKey("Text/Chapter1.xhtml#start"),
            ReaderSearch.hrefKey("text/chapter1.xhtml"),
        )
    }
}
