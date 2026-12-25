package online.goblin.reader

import org.junit.Assert.*
import org.junit.Test

class CodexProgressTest {
    private fun element(ordinal: Int, text: String) = IndexedTextElement(
        ordinal = ordinal, resourceIndex = 0, href = "chapter.xhtml",
        chapter = "Chapter", text = text, role = "body",
    )

    @Test fun stageRangesAndCountersAreMonotonicAndBounded() {
        assertEquals(8, CodexStage.entries.size)
        assertEquals(0, CodexStage.CHECK.start)
        assertEquals(100, CodexStage.RESULTS.end)
        CodexStage.entries.zipWithNext().forEach { (a, b) -> assertEquals(a.end, b.start) }
        for (stage in CodexStage.entries) {
            val values = (0..100).map { CodexProgress(stage, it, 100, "passages").percent }
            assertEquals(stage.start, values.first())
            assertEquals(stage.end, values.last())
            assertTrue(values.zipWithNext().all { (a,b) -> a <= b })
        }
        assertEquals(68, CodexProgress(CodexStage.FACTS).percent)
        assertEquals("Step 6/8 · Extracting facts and descriptions", CodexProgress(CodexStage.FACTS).label)
        assertEquals("12 / 20 passages", CodexProgress(CodexStage.FACTS, 12, 20, "passages").description)
    }

    @Test fun readablePrefixReportsRealWorkAndReusesCacheWithoutFutureContent() {
        val elements = listOf(
            element(0, "Alan Grant works for InGen. Alan Grant met Ellie Sattler."),
            element(1, "Ellie Sattler greeted Alan Grant."),
            element(2, "Unseen Villain is the secret heir."),
        )
        val data = BookBrain.build("book", "hash", elements, emptyList(), emptyList())
        val cutoff = ReadingCutoff(1, elements[1].text.length)
        val events = mutableListOf<CodexProgress>()
        val graph = BookBrain.readablePrefix(data, cutoff, events::add)
        assertEquals(2, graph.elements.size)
        assertTrue(events.any { it.stage == CodexStage.NAMES && it.total == 2 && it.completed == 2 })
        assertTrue(events.any { it.stage == CodexStage.FACTS })
        assertTrue(events.any { it.stage == CodexStage.CONNECTIONS })
        assertTrue(events.zipWithNext().all { (a,b) -> a.percent <= b.percent })
        assertTrue(events.none { it.description.contains("Unseen") || it.label.contains("Villain") })
        assertTrue(graph.entities.none { it.name.contains("Unseen") })
        events.clear()
        val cached = BookBrain.readablePrefix(data, cutoff, events::add)
        assertSame(graph, cached)
        assertEquals(CodexStage.RESULTS, events.single().stage)
        assertTrue(events.single().description.contains("Reusing"))
        assertEquals(BookBrain.browser(data, cutoff), BookBrain.browser(data, cutoff, onProgress = {}))
    }

    @Test fun journalOnlyIndexSkipsFactAndConnectionStagesAndKeepsScopedMentions() {
        val elements = listOf(
            element(0, "Alan Grant works for InGen. Alan Grant met Ellie Sattler."),
            element(1, "Ellie Sattler greeted Alan Grant."),
            element(2, "Alan Grant was the secret heir.")
        )
        val events = mutableListOf<CodexProgress>()
        val data = BookBrain.build("book", "hash", elements, emptyList(), emptyList(), onProgress = events::add, journalOnly = true)
        assertTrue(data.facts.isEmpty())
        assertTrue(data.edges.isEmpty())
        assertTrue(events.none { it.stage == CodexStage.FACTS || it.stage == CodexStage.CONNECTIONS })
        val cutoff = ReadingCutoff(1, elements[1].text.length)
        events.clear()
        val card = BookBrain.card(data, "Alan Grant", cutoff, onProgress = events::add)
        assertNotNull(card.entity)
        assertTrue(card.scopedFacts.isEmpty())
        assertTrue(card.mentionPassages.isNotEmpty())
        assertTrue(card.mentionPassages.none { it.text.contains("secret heir") })
        assertTrue(card.mentionPassages.all { it.elementOrdinal != null && it.elementOrdinal!! <= 1 })
        assertTrue(events.none { it.stage == CodexStage.FACTS || it.stage == CodexStage.CONNECTIONS })
        assertTrue(BookBrain.card(data, "Alan Grant", null, wholeBook = true).mentionPassages.any { it.text.contains("secret heir") })
    }

    @Test fun sampledWorkAlwaysIncludesCompletion() {
        val events = mutableListOf<CodexProgress>()
        for (i in 0..10001) reportCodexWork(events::add, CodexStage.FACTS, i, 10001, "passages")
        assertEquals(0, events.first().completed)
        assertEquals(10001, events.last().completed)
        assertTrue(events.size <= 203)
    }
}
