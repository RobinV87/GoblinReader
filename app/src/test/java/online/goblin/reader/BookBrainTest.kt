package online.goblin.reader

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BookBrainTest {
    private fun element(
        ordinal: Int,
        text: String,
        chapter: String = "Chapter One",
        role: String = "body",
        resourceIndex: Int = 0,
    ) = IndexedTextElement(
        ordinal = ordinal,
        resourceIndex = resourceIndex,
        href = "chapter${resourceIndex + 1}.xhtml",
        chapter = chapter,
        text = text,
        totalProgression = ordinal / 10.0,
        role = role,
    )

    private val elements = listOf(
        element(0, "Chapter One", role = "heading"),
        element(
            1,
            "International Genetic Technologies (InGen), a bioengineering company, built Jurassic Park. " +
                "Dr Alan Grant works for InGen. Alan smiled at Ellie Sattler.",
        ),
        element(
            2,
            "Jurassic Park is a controlled dinosaur park on Isla Nublar. " +
                "The velociraptors were dangerous dinosaurs. Grant said the fences were failing.",
        ),
        element(3, "WARNING: COMMAND EXECUTION ABORTED", chapter = "WARNING: COMMAND EXECUTION ABORTED", role = "heading"),
        element(
            4,
            "Later, InGen hired Dennis Nedry. Nedry was Grant's assistant. " +
                "Jurassic Park was operated by InGen.",
            chapter = "Chapter Two",
            resourceIndex = 1,
        ),
        element(
            5,
            "The secret heir was Maia Drazhar. Maia ruled the Goblin Court.",
            chapter = "Chapter Three",
            resourceIndex = 2,
        ),
    )

    private val premise = listOf(
        PremiseSource(
            PremiseSourceType.METADATA_DESCRIPTION,
            "Book description / blurb metadata",
            "InGen, a bioengineering company, has created a dinosaur park.",
        ),
        PremiseSource(
            PremiseSourceType.METADATA_TITLE_AUTHOR,
            "Title / author metadata",
            "Jurassic Park by Michael Crichton",
        ),
        PremiseSource(
            PremiseSourceType.DRAMATIS_PERSONAE,
            "Dramatis personae (front matter)",
            "Alan Grant — a palaeontologist.",
        ),
    )

    private fun brain() = BookBrain.build(
        bookKey = "book",
        fileHash = "hash",
        elements = elements,
        descriptors = listOf(
            ResourceDescriptor(0, "chapter1.xhtml", "Chapter One", chapter = "Chapter One"),
            ResourceDescriptor(1, "chapter2.xhtml", "Chapter Two", chapter = "Chapter Two"),
            ResourceDescriptor(2, "chapter3.xhtml", "Chapter Three", chapter = "Chapter Three"),
        ),
        premiseSources = premise,
    )

    @Test
    fun titledScientistIsNotClassifiedAsSpeciesFromNearbyWords() {
        val passages = listOf(
            element(0, "Professor Grant studied dinosaur species and animal predators."),
            element(1, "Grant watched the dinosaurs. Grant looked at the fossil."),
            element(2, "Grant worked as a paleontologist."),
            element(3, "Grant asked about the island's dinosaurs."),
            element(4, "Grant was the secret emperor."),
        )
        val data = BookBrain.build("grant-test", "hash", passages, emptyList(), emptyList())
        val cutoff = ReadingCutoff(3, passages[3].text.length)
        val card = BookBrain.card(data, "Grant", cutoff)
        assertEquals(BrainEntityType.CHARACTER, card.entity?.type)
        assertTrue(card.factBullets.any { it.first.statement.contains("paleontologist", ignoreCase = true) })
        assertTrue(card.factBullets.none { it.first.statement.contains("emperor", ignoreCase = true) })
    }

    @Test
    fun missingStructuredFactsStillProvideScopedSourceExcerpts() {
        val passages = listOf(
            element(0, "Professor Grant watched the dinosaurs from the observation window."),
            element(1, "Grant looked at the fossil and turned toward the door."),
            element(2, "Grant was the secret emperor."),
        )
        val data = BookBrain.build("grant-evidence", "hash", passages, emptyList(), emptyList())
        val cutoff = ReadingCutoff(1, passages[1].text.length)
        val profile = LivingCodex.profile(BookBrain.card(data, "Grant", cutoff))!!
        assertTrue(profile.overview.isEmpty())
        assertTrue(profile.overviewEvidence.isNotEmpty())
        assertTrue(profile.overviewEvidence.all { it.elementOrdinal != null && it.elementOrdinal!! <= 1 })
        assertTrue(profile.overviewEvidence.none { it.text.contains("emperor", ignoreCase = true) })
    }

    @Test
    fun extractsEntitiesAliasesTypesAndFacts() {
        val data = brain()
        val ingen = BookBrain.resolveEntity(data, "ingen", ReadingCutoff(4, 10_000), false)
        assertNotNull(ingen)
        assertEquals(BrainEntityType.ORGANISATION, ingen!!.type)
        assertTrue(ingen.aliases.any { it.name.contains("International Genetic Technologies") })

        val grant = BookBrain.resolveEntity(data, "Grant", ReadingCutoff(4, 10_000), false)
        assertNotNull(grant)
        assertTrue(grant!!.name.contains("Alan Grant"))
        assertEquals(BrainEntityType.CHARACTER, grant.type)

        val park = BookBrain.resolveEntity(data, "Jurassic Park", ReadingCutoff(4, 10_000), false)
        assertEquals(BrainEntityType.PLACE, park!!.type)
        assertTrue(park.aliases.none { it.name == "Park" || it.name == "Jurassic" })

        val card = BookBrain.card(data, "InGen", ReadingCutoff(4, 10_000))
        assertEquals(ContextKnowledge.KNOWN, card.knowledge)
        assertTrue(card.factBullets.any { it.first.statement.contains("bioengineering company") })
        assertTrue(card.factBullets.any { it.first.statement.contains("built Jurassic Park") })
        assertTrue(card.relationships.any { it.name == "Jurassic Park" && !it.heuristic })
    }

    @Test
    fun spoilerCutoffFiltersEntitiesFactsCountsAndBrowser() {
        val data = brain()
        val early = ReadingCutoff(2, elements[2].text.length, chapter = "Chapter One", totalProgression = 0.2)
        assertNull(BookBrain.resolveEntity(data, "Dennis Nedry", early, false))
        assertNull(BookBrain.resolveEntity(data, "Maia Drazhar", early, false))
        val card = BookBrain.card(data, "InGen", early)
        assertTrue(card.factBullets.none { it.first.statement.contains("Nedry") })
        assertTrue(card.evidencePassages.none { it.text.contains("Nedry") })
        val browser = BookBrain.browser(data, early)
        assertTrue(browser.none { it.entity.name.contains("Nedry") })
        assertTrue(browser.none { it.entity.name.contains("Maia") })
        assertTrue(browser.any { it.entity.name.contains("InGen") })
    }

    @Test
    fun unreadSuffixCannotChangeSafeCardOrBrowser() {
        val prefix = listOf(element(0, "Maia met Alan Grant. Alan Grant works for InGen."))
        val future = prefix + element(1, "Alan Grant was the secret heir. Maia met Alan Grant again.")
        val early = ReadingCutoff(0, prefix[0].text.length)
        val a = BookBrain.build("b", "h", prefix, emptyList(), emptyList())
        val b = BookBrain.build("b", "h", future, emptyList(), emptyList())
        assertEquals(BookBrain.card(a, "Alan Grant", early), BookBrain.card(b, "Alan Grant", early))
        assertEquals(BookBrain.browser(a, early), BookBrain.browser(b, early))
        val partial = ReadingCutoff(0, 5)
        assertTrue(BookBrain.browser(b, partial).isEmpty())
        assertNull(BookBrain.resolveEntity(b, "Alan Grant", partial, false))
    }

    @Test
    fun safePrefixCacheReusesOnlyTheSameReadableBoundaryAndSource() {
        val data = brain()
        val early = ReadingCutoff(2, elements[2].text.length)
        val safe = BookBrain.readablePrefix(data, early)
        org.junit.Assert.assertSame(safe, BookBrain.readablePrefix(data, early.copy(charLimit = 10_000)))
        val later = BookBrain.readablePrefix(data, ReadingCutoff(4, 10_000))
        org.junit.Assert.assertNotSame(safe, later)
        val back = BookBrain.readablePrefix(data, early)
        assertEquals(safe, back)
        assertTrue(back.entities.none { it.name.contains("Nedry") })
        val changed = BookBrain.build("book", "hash", listOf(element(0, "Maia Drazhar met Alan Grant.")), emptyList(), emptyList())
        val changedSafe = BookBrain.readablePrefix(changed, early)
        org.junit.Assert.assertNotSame(back, changedSafe)
        assertTrue(changedSafe.elements.none { it.text.contains("InGen") })
    }

    @Test
    fun documentHeadingDoesNotBecomeChapter() {
        val data = brain()
        val warning = data.elements.first { it.text.startsWith("WARNING") }
        assertEquals(HeadingKind.DOCUMENT.name, warning.headingKind)
        assertEquals("Chapter One", warning.chapter)
        assertTrue(BookBrain.isDocumentHeading("ERROR: Search Params: 3000 Animals"))
        assertTrue(BookBrain.isStructuralHeading("Chapter Two"))
    }

    @Test
    fun titleMetadataIsNotPremiseEvidence() {
        val data = brain()
        assertTrue(data.premiseSources.none {
            it.type == PremiseSourceType.METADATA_TITLE_AUTHOR
        })
        val card = BookBrain.card(data, "Jurassic Park", ReadingCutoff(0, 0))
        assertTrue(card.premiseFacts.none { it.first.evidence.contains("Michael Crichton") })
    }

    @Test
    fun explanatoryEvidenceRanksAboveMereMentions() {
        val local = listOf(
            element(0, "Jurassic Park"),
            element(1, "Jurassic Park is a controlled dinosaur park built by InGen."),
            element(2, "They saw Jurassic Park again."),
        )
        val data = BookBrain.build("b", "h", local, emptyList(), emptyList())
        val card = BookBrain.card(data, "Jurassic Park", ReadingCutoff(2, 10_000))
        assertTrue(card.evidencePassages.first().text.contains("controlled dinosaur park"))
        assertTrue(card.factBullets.first().first.statement.contains("controlled dinosaur park"))
    }

    @Test
    fun unknownStateForHeadingOnly() {
        val local = listOf(element(0, "The InGen Incident", chapter = "Jurassic Park"))
        val data = BookBrain.build("b", "h", local, emptyList(), emptyList())
        val card = BookBrain.card(
            data, "The InGen Incident",
            ReadingCutoff(0, local[0].text.length, chapter = "Jurassic Park", totalProgression = 0.01),
        )
        assertEquals(ContextKnowledge.UNKNOWN_YET, card.knowledge)
        assertEquals("InGen", card.narrowerQuerySuggestion)
    }

    @Test
    fun overridesRenameHideMergeAndSplit() {
        val data = brain()
        val cutoff = ReadingCutoff(4, 10_000)
        val ingen = BookBrain.resolveEntity(data, "InGen", cutoff, false)!!
        val renamed = BookBrain.card(
            data, "InGen", cutoff,
            overrides = listOf(BrainOverride("rename", ingen.id, value = "InGen Corporation")),
        )
        assertEquals("InGen Corporation", renamed.entity!!.name)

        val hidden = BookBrain.browser(
            data, cutoff,
            overrides = listOf(BrainOverride("hide", ingen.id)),
        )
        assertTrue(hidden.none { it.entity.id == ingen.id })

        val grant = BookBrain.resolveEntity(data, "Alan Grant", cutoff, false)!!
        val split = BookBrain.resolveEntity(
            data, "Grant", cutoff, false,
            overrides = listOf(BrainOverride("split", grant.id, value = "Grant")),
        )
        assertEquals("Grant", split!!.name)
        assertFalse(split.id == grant.id)
    }

    @Test
    fun persistenceInvalidationUsesHashVersionAndStatus() {
        assertFalse(BookBrainInvalidation.needsRebuild("hash", BookBrain.INDEX_VERSION, "ready", "hash"))
        assertFalse(BookBrainInvalidation.needsRebuild("hash", BookBrain.INDEX_VERSION, "extracted", "hash"))
        assertTrue(BookBrainInvalidation.needsRebuild("old", 1, "ready", "hash"))
        assertTrue(BookBrainInvalidation.needsRebuild("hash", 1, "ready", "hash"))
        assertTrue(BookBrainInvalidation.needsRebuild("hash", 1, "building", "hash"))
        assertTrue(BookBrainInvalidation.needsRebuild(null, null, null, "hash"))
    }

    @Test
    fun rejectsGrammarFragmentsAndRecognisesExplicitIdentity() {
        val lines = listOf(
            element(0, "I’d said it before. I’m ready. She’d said so. Like I said, I’d wait. Mrs. spoke."),
            element(1, "Let me tell you about Donut the cat. Donut watched Beatrice."),
            element(2, "A Syndicate observer watched the World Dungeon. The World Dungeon opened."),
            element(3, "The Syndicate issued a warning. Donut slept."),
            element(4, "Donut was a secret monarch."),
        )
        val graph = BookBrain.build("test", "hash", lines, emptyList(), emptyList())
        val cutoff = ReadingCutoff(3, 10_000)
        val entries = BookBrain.browser(graph, cutoff)
        val names = entries.map { BookBrain.normalize(it.entity.name) }
        assertTrue(names.none { it in setOf("i d", "i m", "she d", "like i", "mrs", "a syndicate", "the syndicate") })
        assertEquals(1, names.count { it == "syndicate" })
        val card = BookBrain.card(graph, "Donut", cutoff)
        assertEquals(BrainEntityType.CHARACTER, card.entity!!.type)
        assertTrue(card.factBullets.any { it.first.statement.contains("the cat") })
        assertTrue(card.factBullets.none { it.first.statement.contains("monarch") })
        assertTrue(card.relationships.none { it.heuristic && it.name == "Beatrice" })
        assertEquals(1, card.firstIntroduced!!.elementOrdinal)
        assertNull(card.latestDevelopment)
        assertEquals(BrainEntityType.PLACE, BookBrain.resolveEntity(graph, "World Dungeon", cutoff, false)!!.type)
    }


    @Test
    fun codexDistinguishesAFullNameFromAJobAndMergesIdentityEvidence() {
        val lines = listOf(
            element(0, "I held a cat named Princess Donut the Queen Anne Chonk."),
            element(1, "My friend called her Princess Donut for short."),
            element(2, "Let me tell you about Donut the cat. Donut watched me."),
            element(3, "Donut slept."),
            element(4, "Donut was a secret monarch."),
        )
        val graph = BookBrain.build("codex", "hash", lines, emptyList(), emptyList())
        val cutoff = ReadingCutoff(3, 10_000)
        val card = BookBrain.card(graph, "Donut", cutoff)
        val profile = requireNotNull(LivingCodex.profile(card))
        assertTrue(profile.names.contains("Princess Donut the Queen Anne Chonk"))
        assertTrue(profile.names.contains("Princess Donut"))
        assertTrue(profile.category.contains("Cat"))
        assertEquals(1, profile.overview.count { it.endsWith("a cat.") })
        assertTrue(profile.overview.none { it.contains("is the Queen", ignoreCase = true) })
        assertTrue(profile.overview.none { it.contains("monarch") })
        assertTrue(profile.discoveries.none { it.title.contains("monarch") })
        assertTrue(profile.sources.none { it.text.contains("monarch") })
        assertTrue(profile.discoveries.zipWithNext().all { (a, b) ->
            (a.evidence.elementOrdinal ?: -1) <= (b.evidence.elementOrdinal ?: -1)
        })
        assertEquals(profile.sources.size, profile.sources.distinctBy {
            Triple(it.elementOrdinal, it.chapter, BookBrain.normalize(it.text))
        }.size)
    }

    @Test
    fun codexNeverUsesLaterNameOrFactForEarlierProfile() {
        val prefix = listOf(
            element(0, "Donut the cat waited. Donut watched me."),
            element(1, "Donut slept."),
        )
        val suffix = element(2, "I held a cat named Princess Donut the Queen Anne Chonk. Princess Donut was a monarch.")
        val early = ReadingCutoff(1, 10_000)
        val a = BookBrain.build("a", "hash", prefix, emptyList(), emptyList())
        val b = BookBrain.build("b", "hash", prefix + suffix, emptyList(), emptyList())
        val first = LivingCodex.profile(BookBrain.card(a, "Donut", early))
        val second = LivingCodex.profile(BookBrain.card(b, "Donut", early))
        assertNotNull(first)
        assertEquals(first, second)
        assertTrue(first!!.names.none { it.contains("Princess") })
        assertTrue(first.sources.none { it.text.contains("monarch") })
    }

}
