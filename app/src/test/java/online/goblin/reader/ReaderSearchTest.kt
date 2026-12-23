package online.goblin.reader

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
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

    private fun singleElement(text: String, role: String = "body") = listOf(
        IndexedTextElement(
            ordinal = 0,
            resourceIndex = 0,
            href = "OEBPS/Text/chapter1.xhtml",
            chapter = "Chapter One",
            text = text,
            progression = 0.0,
            totalProgression = 0.01,
            cssSelector = "#p1",
            role = role,
        ),
    )

    @Test
    fun ingenVariantsMatchWithoutWholeBookOptIn() {
        val variants = listOf(
            "InGen built the park.",
            "INGEN built the park.",
            "InGen's park opened.",
            "In-Gen built the park.",
            "In Gen built the park.",
            "In\u00ADGen built the park.",
            "In\u200BGen built the park.",
        )
        variants.forEach { text ->
            val local = singleElement(text)
            val outcome = ReaderSearch.search(
                local, "ingen", ReadingCutoff(0, text.length), wholeBook = false,
            )
            assertTrue(text, outcome.totalCount == 1)
        }
        val possessive = ReaderSearch.search(
            singleElement("InGen's park opened."), "ingen",
            ReadingCutoff(0, 21), wholeBook = false,
        )
        assertEquals("InGen's", possessive.occurrences.single().snippetMatch)
    }

    @Test
    fun partialAndFuzzyRecoveryAreLabelled() {
        val partialText = "InGenCorp built the park."
        val partial = ReaderSearch.context(
            singleElement(partialText), "ingen", ReadingCutoff(0, partialText.length),
        )
        assertEquals(1, partial.totalCount)
        assertEquals(MatchKind.PARTIAL, partial.first?.matchKind)

        val fuzzyText = "Ingem built the park."
        val fuzzy = ReaderSearch.context(
            singleElement(fuzzyText), "ingen", ReadingCutoff(0, fuzzyText.length),
        )
        assertEquals(1, fuzzy.totalCount)
        assertEquals(MatchKind.FUZZY, fuzzy.first?.matchKind)
    }

    @Test
    fun premiseMetadataAndAliasGiveContextAtBookStart() {
        val local = singleElement("The helicopter crossed the island.")
        val premise = listOf(
            PremiseSource(
                PremiseSourceType.METADATA_DESCRIPTION,
                "Book description / blurb metadata",
                "International Genetic Technologies (InGen), a bioengineering company, " +
                    "has created a dinosaur park.",
            ),
        )
        val summary = ReaderSearch.context(
            local, "ingen", ReadingCutoff(0, local[0].text.length), premiseSources = premise,
        )
        assertEquals(0, summary.totalCount)
        assertEquals(1, summary.premiseEvidence.size)
        assertTrue(summary.premiseEvidence.single().sentence.contains("bioengineering company"))
        assertEquals("a bioengineering company", summary.premiseEvidence.single().identityHint)
        assertTrue(summary.aliases.contains("International Genetic Technologies"))
    }

    @Test
    fun aliasLearnedFromShieldedTextFindsExpandedForm() {
        val text = "International Genetic Technologies (InGen) built it. " +
            "International Genetic Technologies hired her."
        val local = singleElement(text)
        val outcome = ReaderSearch.search(
            local, "ingen", ReadingCutoff(0, text.length), wholeBook = false,
        )
        assertEquals(3, outcome.totalCount)
        assertTrue(outcome.occurrences.any { it.matchKind == MatchKind.ALIAS })
    }

    @Test
    fun visiblePageEndIncludesLaterBlockOnSamePage() {
        val local = listOf(
            IndexedTextElement(0, 0, "chapter1.xhtml", "Chapter One", "First block.", 0.0, 0.01, "#p1"),
            IndexedTextElement(1, 0, "chapter1.xhtml", "Chapter One", "InGen appears lower on the page.", 0.1, 0.02, "#p2"),
            IndexedTextElement(2, 0, "chapter1.xhtml", "Chapter One", "Future block.", 0.2, 0.03, "#p3"),
        )
        val cutoff = ReaderSearch.resolveCutoff(
            elements = local,
            href = "/OEBPS/Text/chapter1.xhtml#start",
            progression = 0.0,
            totalProgression = 0.01,
            cssSelector = "#p1",
            visibleEndCssSelector = "#p2",
        )
        assertEquals(1, cutoff?.elementOrdinal)
        assertEquals("end of visible page/spread", cutoff?.diagnostic)
        assertEquals(1, ReaderSearch.search(local, "ingen", cutoff, wholeBook = false).totalCount)
    }

    @Test
    fun hrefCanonicalisationHandlesCommonEpubForms() {
        val expected = "oebps/text/chapter 1.xhtml"
        assertEquals(expected, ReaderSearch.hrefKey("OEBPS/Text/Chapter%201.xhtml#start"))
        assertEquals(expected, ReaderSearch.hrefKey("/OEBPS/Text/Chapter 1.xhtml?x=1"))
        assertTrue(ReaderSearch.hrefMatches("https://example.invalid/book/OEBPS/Text/Chapter%201.xhtml", expected))
        assertEquals(expected, ReaderSearch.hrefKey("OEBPS/Other/../Text/Chapter%201.xhtml"))
        assertTrue(ReaderSearch.hrefMatches("Text/chapter1.xhtml", "/OEBPS/Text/chapter1.xhtml"))
    }

    @Test
    fun unresolvedCutoffDoesNotCollapseToFirstElement() {
        val cutoff = ReaderSearch.resolveCutoff(
            elements = elements,
            href = "missing.xhtml",
            progression = null,
            totalProgression = null,
            cssSelector = null,
        )
        assertNull(cutoff)
        assertEquals(
            0,
            ReaderSearch.search(elements, "Maia", cutoff, wholeBook = false).totalCount,
        )
    }

    @Test
    fun broaderExtractionRolesRemainSearchableAndLabelled() {
        val local = listOf(
            IndexedTextElement(0, 0, "chapter1.xhtml", "Chapter One", "InGen logo", role = "image caption / accessibility text"),
            IndexedTextElement(1, 0, "chapter1.xhtml", "Chapter One", "InGen | Island", role = "table"),
            IndexedTextElement(2, 0, "chapter1.xhtml", "Chapter One", "InGen note", role = "footnote"),
        )
        val outcome = ReaderSearch.search(
            local, "ingen", ReadingCutoff(2, local[2].text.length), wholeBook = false,
        )
        assertEquals(3, outcome.totalCount)
        assertEquals(
            listOf("image caption / accessibility text", "table", "footnote"),
            outcome.occurrences.map { it.element.role },
        )
    }

    @Test
    fun premiseClassificationAcceptsFrontReferenceAndRejectsBackMatter() {
        val resources = listOf(
            ResourceDescriptor(0, "cover.xhtml", "Cover", setOf("cover")),
            ResourceDescriptor(1, "cast.xhtml", "Dramatis Personae"),
            ResourceDescriptor(2, "glossary.xhtml", "Glossary"),
            ResourceDescriptor(3, "intro.xhtml", "Introduction"),
            ResourceDescriptor(4, "chapter1.xhtml", "Chapter 1"),
            ResourceDescriptor(5, "glossary-back.xhtml", "Glossary"),
            ResourceDescriptor(6, "appendix.xhtml", "Appendix"),
        )
        assertEquals(setOf(0, 1, 2), ReaderSearch.classifyPremiseResources(resources))
    }

    @Test
    fun zeroRecoveryDoesNotLeakFuturePartialOrFuzzyMatches() {
        val local = listOf(
            IndexedTextElement(0, 0, "chapter1.xhtml", "Chapter One", "The island was quiet."),
            IndexedTextElement(1, 0, "chapter1.xhtml", "Chapter One", "InGenCorp and Ingem were revealed later."),
        )
        val cutoff = ReadingCutoff(0, local[0].text.length)
        val shielded = ReaderSearch.context(local, "ingen", cutoff)
        assertEquals(0, shielded.totalCount)
        assertTrue(shielded.passages.isEmpty())
        val whole = ReaderSearch.context(local, "ingen", cutoff, wholeBook = true)
        assertTrue(whole.totalCount >= 1)
        assertTrue(whole.wholeBook)
    }

    @Test
    fun selectedHeadingOnlyIsUnknownYetNotAReport() {
        // RobinV's alpha.26 screenshot: selected chapter heading at 1%,
        // no premise mention, the heading itself as the only "evidence".
        val heading = "“The InGen Incident"
        val local = listOf(
            IndexedTextElement(
                ordinal = 0,
                resourceIndex = 0,
                href = "chapter1.xhtml",
                chapter = "Jurassic Park",
                text = heading,
                progression = 0.0,
                totalProgression = 0.01,
                role = "body",
            ),
        )
        val summary = ReaderSearch.context(
            local,
            "The InGen Incident",
            ReadingCutoff(0, heading.length, chapter = "Jurassic Park", totalProgression = 0.01),
            queryWasSelected = true,
        )
        assertEquals(ContextKnowledge.UNKNOWN_YET, summary.knowledge)
        assertEquals(0, summary.informativeMentionCount)
        assertEquals("InGen", summary.narrowerQuerySuggestion)
        assertTrue(summary.possibleShorterForms.isEmpty())
        assertTrue(summary.displayPassages.isEmpty())
        assertTrue(summary.coOccurringTerms.isEmpty())
        assertEquals(1, summary.cutoffPercent)
        assertTrue(summary.queryWasSelected)
    }

    @Test
    fun zeroMentionsAndTitleOnlyPremiseAreUnknownYet() {
        val local = singleElement("The helicopter crossed the island.")
        val premise = listOf(
            PremiseSource(
                PremiseSourceType.METADATA_TITLE_AUTHOR,
                "Title / author metadata",
                "The InGen Incident",
            ),
        )
        val summary = ReaderSearch.context(
            local, "The InGen Incident", ReadingCutoff(0, local[0].text.length),
            premiseSources = premise,
        )
        assertEquals(ContextKnowledge.UNKNOWN_YET, summary.knowledge)
        assertEquals("InGen", summary.narrowerQuerySuggestion)
    }

    @Test
    fun explanatoryEvidenceStaysKnownAndDetailed() {
        val text = "InGen, a bioengineering company, built the park on the island. " +
            "InGen hired Grant to inspect it."
        val local = singleElement(text)
        val premise = listOf(
            PremiseSource(
                PremiseSourceType.METADATA_DESCRIPTION,
                "Book description / blurb metadata",
                "International Genetic Technologies (InGen), a bioengineering company, " +
                    "has created a dinosaur park.",
            ),
        )
        val summary = ReaderSearch.context(
            local, "ingen", ReadingCutoff(0, text.length), premiseSources = premise,
        )
        assertEquals(ContextKnowledge.KNOWN, summary.knowledge)
        assertTrue(summary.informativeMentionCount >= 1)
        assertTrue(summary.premiseEvidence.isNotEmpty())
    }

    @Test
    fun shorterFormsExcludeStopwordsAndPhraseInternalTokens() {
        val text = "The InGen Incident began. The island slept. The boats waited. " +
            "The rain fell over the harbour."
        val local = singleElement(text)
        val summary = ReaderSearch.context(
            local, "The InGen Incident", ReadingCutoff(0, text.length),
        )
        assertTrue(summary.possibleShorterForms.none { it.first == "The" })
        // InGen and Incident only occur inside the phrase itself here.
        assertTrue(summary.possibleShorterForms.isEmpty())
    }

    @Test
    fun shorterFormCountsOnlyIndependentAppearances() {
        val text = "Maia Drazhar arrived at court. Maia smiled. Maia left early."
        val local = singleElement(text)
        val summary = ReaderSearch.context(
            local, "Maia Drazhar", ReadingCutoff(0, text.length),
        )
        assertEquals(listOf("Maia" to 2), summary.possibleShorterForms)
    }

    @Test
    fun displayPassagesDoNotRepeatFirstAndLatest() {
        val singleText = "InGen built the park on the island."
        val single = ReaderSearch.context(
            singleElement(singleText), "ingen", ReadingCutoff(0, singleText.length),
        )
        assertEquals(1, single.passages.size)
        assertTrue(single.displayPassages.isEmpty())

        val many = ReaderSearch.context(
            elements, "Maia",
            ReadingCutoff(elementOrdinal = 1, charLimit = elements[1].text.length),
        )
        assertTrue(many.displayPassages.none { it == many.first || it == many.latest })
    }

    @Test
    fun narrowerSuggestionNeedsDistinctiveToken() {
        assertEquals("InGen", ReaderSearch.narrowerQuerySuggestion("The InGen Incident"))
        assertEquals("NASA", ReaderSearch.narrowerQuerySuggestion("The NASA Files"))
        assertNull(ReaderSearch.narrowerQuerySuggestion("The Incident"))
        assertNull(ReaderSearch.narrowerQuerySuggestion("Maia Drazhar"))
        assertNull(ReaderSearch.narrowerQuerySuggestion("InGen"))
    }

    @Test
    fun exactMatchesRankAheadOfFuzzyInBreakdown() {
        val text = "Ingem was a typo. InGen was the company."
        val local = singleElement(text)
        val outcome = ReaderSearch.search(
            local,
            "ingen",
            ReadingCutoff(0, text.length),
            wholeBook = false,
            options = SearchOptions(includePartial = true, includeFuzzy = true, recoveryOnlyWhenNoStrongMatch = false),
        )
        assertEquals(2, outcome.totalCount)
        assertEquals(MatchKind.VARIANT, outcome.matchBreakdown.first().first)
        assertEquals(MatchKind.FUZZY, outcome.matchBreakdown.last().first)
    }
}
