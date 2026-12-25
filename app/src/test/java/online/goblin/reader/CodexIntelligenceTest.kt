package online.goblin.reader

import org.junit.Assert.*
import org.junit.Test

class CodexIntelligenceTest {
    private val names = listOf("Mara Vale", "Niko Reed", "Silver Guild", "Orin Pike", "Old Harbor")
        .sortedByDescending { it.length }.joinToString("|") { Regex.escape(it) }
    private val rules = CodexIntelligence(names)

    @Test
    fun explicitRelationsAreReciprocalAndRetainTheClaim() {
        val fact = rules.extract("Mara Vale was Niko Reed's sister.").single { it.kind == BrainFactKind.RELATIONSHIP }
        assertEquals("Mara Vale", fact.subject)
        assertEquals("Niko Reed", fact.target)
        assertEquals("sister", fact.detail)
        assertTrue(fact.reciprocal)
        val reverse = rules.extract("Niko Reed's sister was Mara Vale.").single { it.kind == BrainFactKind.RELATIONSHIP }
        assertEquals(fact.subject, reverse.subject)
        assertEquals(fact.target, reverse.target)
        assertTrue(rules.extract("Mara Vale met Niko Reed.").none { it.kind == BrainFactKind.RELATIONSHIP })
    }

    @Test
    fun rejectsRumorsNegationQuestionsAndDialogue() {
        listOf(
            "Perhaps Mara Vale killed Niko Reed.",
            "Mara Vale never joined Silver Guild.",
            "If Mara Vale joined Silver Guild.",
            "Mara Vale was not Niko Reed's sister.",
            "Orin Pike thought Mara Vale killed Niko Reed.",
            "\"Mara Vale killed Niko Reed.\"",
            "Mara Vale killed Niko Reed?",
            "Mara Vale's friend Niko Reed died."
        ).forEach { sentence ->
            val extracted = rules.extract(sentence)
            if (sentence.startsWith("Mara Vale's friend")) {
                assertFalse(extracted.any { it.subject == "Mara Vale" && it.kind == BrainFactKind.EVENT })
            } else assertTrue(sentence, extracted.isEmpty())
        }
    }

    @Test
    fun capturesOnlyDirectlySupportedTraitsAndEvents() {
        assertTrue(rules.extract("Mara Vale had dark curly hair.").any {
            it.kind == BrainFactKind.DESCRIPTION && it.detail == "dark curly hair"
        })
        assertTrue(rules.extract("Mara Vale joined Silver Guild.").any {
            it.kind == BrainFactKind.EVENT && it.target == "Silver Guild"
        })
        assertTrue(rules.extract("Mara Vale left Silver Guild.").any {
            it.kind == BrainFactKind.MEMBERSHIP && it.statement.contains("left")
        })
        assertTrue(rules.extract("Mara Vale returned to Old Harbor.").any {
            it.kind == BrainFactKind.EVENT && it.target == "Old Harbor"
        })
        assertTrue(rules.extract("Mara Vale was crowned queen.").any { it.kind == BrainFactKind.EVENT })
    }

    @Test
    fun acceptsNarrativeAgeAppositionAndEyewearButNotSpeculation() {
        assertTrue(rules.extract("Mara Vale, eleven years old, opened the door.").any {
            it.kind == BrainFactKind.DESCRIPTION && it.detail == "eleven years old"
        })
        assertTrue(rules.extract("Mara Vale wore round glasses.").any {
            it.kind == BrainFactKind.DESCRIPTION && it.detail == "round glasses"
        })
        assertTrue(rules.extract("Perhaps Mara Vale wore round glasses.").isEmpty())
        assertTrue(rules.extract("Mara Vale never wore round glasses.").isEmpty())
        assertTrue(rules.extract("Niko Reed wore glasses.").none { it.subject == "Mara Vale" })
    }

    @Test
    fun keepsIndependentNarrativeClauseWithoutPromotingRumour() {
        val sentence = "Mara Vale had dark curly hair; Orin Pike thought Mara Vale killed Niko Reed."
        val facts = CodexIntelligence.narrativeClauses(sentence).flatMap { rules.extract(it) }
        assertTrue(facts.any { it.detail == "dark curly hair" })
        assertFalse(facts.any { it.kind == BrainFactKind.EVENT })
        assertTrue(CodexIntelligence.narrativeClauses("If Mara Vale joined Silver Guild; Niko Reed died.").isEmpty())
        assertTrue(CodexIntelligence.narrativeClauses("\"Mara Vale had dark curly hair; Niko Reed died.\"").isEmpty())
        assertTrue(CodexIntelligence.narrativeClauses("Orin Pike thought Mara Vale killed Niko Reed; Mara Vale died.").isEmpty())
    }

    @Test
    fun namedMilitaryRegaliaSurvivesAttributionButNotUncertainty() {
        val military = CodexIntelligence(Regex.escape("Ashen Guard"))
        val text = "Two enormous warriors appeared, wearing (Orin Pike told him in a hasty whisper) the full ceremonial regalia of the Ashen Guard."
        val assertion = military.regaliaEvidence(text).single()
        assertEquals("Ashen Guard", assertion.subject)
        assertTrue(assertion.statement.contains("identified by Orin Pike"))
        assertTrue(military.regaliaEvidence("Two warriors were not wearing the ceremonial regalia of the Ashen Guard.").isEmpty())
        assertTrue(military.regaliaEvidence("Perhaps two warriors were wearing the ceremonial regalia of the Ashen Guard.").isEmpty())
        assertTrue(military.regaliaEvidence("\"Two warriors were wearing the ceremonial regalia of the Ashen Guard.\"").isEmpty())
        assertTrue(military.regaliaEvidence("Two warriors were wearing (Orin Pike thought they might have stolen) the ceremonial regalia of the Ashen Guard.").isEmpty())
        assertTrue(military.regaliaEvidence("Two warriors wore the ceremonial regalia of the Ashen Guard.").isNotEmpty())
    }

    @Test
    fun militaryProfileUsesOnlyReadableEvidenceAndRetainsAttribution() {
        val first = element(0, "Two enormous warriors appeared, wearing (Orin Pike told him in a hasty whisper) the full ceremonial regalia of the Ashen Guard.")
        val later = element(1, "The Ashen Guard was a secret rebellion.")
        val full = BookBrain.build("b", "h", listOf(first, later), emptyList(), emptyList())
        val prefix = BookBrain.build("b", "h", listOf(first), emptyList(), emptyList())
        val cutoff = ReadingCutoff(0, first.text.length)
        val card = BookBrain.card(full, "Ashen Guard", cutoff)
        assertEquals(BookBrain.card(prefix, "Ashen Guard", cutoff), card)
        assertEquals(BrainEntityType.ORGANISATION, card.entity?.type)
        assertTrue(card.factBullets.any { it.first.statement.contains("ceremonial regalia") && it.first.statement.contains("identified by Orin Pike") })
        assertFalse(card.factBullets.any { it.first.statement.contains("secret rebellion") })
        assertTrue(BookBrain.card(full, "Ashen Guard", ReadingCutoff(0, first.text.length - 1)).factBullets.isEmpty())
        assertTrue(BookBrain.card(full, "Ashen Guard", ReadingCutoff(1, later.text.length)).factBullets.any { it.first.statement.contains("secret rebellion") })
        assertEquals(card, BookBrain.card(full, "Ashen Guard", cutoff))
    }

    @Test
    fun factsCaptureKinshipAndOfficeWithoutAttributingAnotherPersonsRole() {
        assertTrue(rules.extract("Mara Vale was the fourth daughter of Niko Reed.").any {
            it.kind == BrainFactKind.RELATIONSHIP && it.subject == "Mara Vale" && it.target == "Niko Reed"
        })
        assertTrue(rules.extract("Mara Vale's father was the emperor.").any {
            it.kind == BrainFactKind.RELATIONSHIP && it.subject == "Mara Vale"
        })
        assertFalse(rules.extract("Mara Vale's father was the emperor.").any {
            it.kind == BrainFactKind.ROLE && it.subject == "Mara Vale"
        })
        assertTrue(rules.extract("Mara Vale succeeded Niko Reed as emperor.").any {
            it.kind == BrainFactKind.EVENT && it.subject == "Mara Vale"
        })
        assertTrue(rules.extract("Mara Vale was born in Old Harbor.").any {
            it.kind == BrainFactKind.LOCATION && it.target == "Old Harbor"
        })
        assertTrue(rules.extract("Mara Vale's mother, Niko Reed, opened the door.").any {
            it.kind == BrainFactKind.RELATIONSHIP && it.target == "Niko Reed"
        })
        assertTrue(rules.extract("Mara Vale might be the daughter of Niko Reed.").isEmpty())
        assertTrue(rules.extract("Mara Vale was not the emperor.").isEmpty())
    }

    @Test
    fun journalContainsSourcedFactsBeyondTheOldSummaryAndNeverUnreadFacts() {
        val early = listOf(
            element(0, "Mara Vale was the fourth daughter of Niko Reed."),
            element(1, "Mara Vale was born in Old Harbor."),
            element(2, "Mara Vale wore round glasses."),
            element(3, "Mara Vale had dark curly hair."),
            element(4, "Mara Vale joined Silver Guild."),
            element(5, "Mara Vale was a doctor."),
            element(6, "Mara Vale succeeded Niko Reed as emperor."),
            element(7, "Mara Vale returned to Old Harbor."),
            element(8, "Mara Vale met Orin Pike.")
        )
        val later = element(9, "Mara Vale was killed.")
        val prefix = BookBrain.build("b", "h", early, emptyList(), emptyList())
        val full = BookBrain.build("b", "h", early + later, emptyList(), emptyList())
        val cutoff = ReadingCutoff(8, early.last().text.length)
        fun entries(data: BookBrainData, boundary: ReadingCutoff) =
            requireNotNull(LivingCodex.profile(BookBrain.card(data, "Mara Vale", boundary)))
                .factGroups.flatMap { it.entries }
        val visible = entries(full, cutoff)
        assertEquals(entries(prefix, cutoff), visible)
        assertTrue(visible.size > 6)
        assertTrue(visible.all { it.evidence.elementOrdinal != null && it.evidence.elementOrdinal!! <= 8 })
        assertTrue(visible.any { it.title.contains("fourth daughter") })
        assertTrue(visible.any { it.title.contains("succeeded") })
        assertTrue(visible.none { it.title.contains("killed") })
        assertTrue(entries(full, ReadingCutoff(9, later.text.length)).any { it.title.contains("killed") })
        assertEquals(visible, entries(full, cutoff))
    }

    private fun element(ordinal: Int, text: String) = IndexedTextElement(
        ordinal = ordinal, resourceIndex = 0, href = "chapter.xhtml", chapter = "Chapter One", text = text
    )

    @Test
    fun integratedProfilesKeepLaterRelationshipsAndEventsOutsideReadableScope() {
        val early = listOf(
            element(0, "Mara Vale had dark curly hair. Niko Reed was a doctor."),
            element(1, "Mara Vale was Niko Reed's sister."),
            element(2, "Mara Vale and Orin Pike watched the road.")
        )
        val later = listOf(
            element(3, "Mara Vale joined Silver Guild."),
            element(4, "Mara Vale left Silver Guild."),
            element(5, "Mara Vale rescued Niko Reed.")
        )
        val prefix = BookBrain.build("b", "h", early, emptyList(), emptyList())
        val full = BookBrain.build("b", "h", early + later, emptyList(), emptyList())
        val cutoff = ReadingCutoff(2, early.last().text.length)
        val before = BookBrain.card(full, "Mara Vale", cutoff)
        assertEquals(BookBrain.card(prefix, "Mara Vale", cutoff), before)
        assertTrue(before.factBullets.any { it.first.kind == BrainFactKind.DESCRIPTION })
        assertTrue(before.relationships.any { !it.heuristic && it.label.contains("sister") })
        assertTrue(before.discoveries.none { it.first.statement.contains("Silver Guild") })
        assertTrue(before.relationships.none { it.name == "Silver Guild" })
        val partial = BookBrain.card(full, "Mara Vale", ReadingCutoff(3, 5))
        assertEquals(before, partial)
        val after = BookBrain.card(full, "Mara Vale", ReadingCutoff(5, 10_000))
        assertTrue(after.discoveries.any { it.first.kind == BrainFactKind.EVENT && it.first.statement.contains("joined") })
        assertTrue(after.discoveries.any { it.first.kind == BrainFactKind.EVENT && it.first.statement.contains("left") })
        assertTrue(after.relationships.any { !it.heuristic && it.label.contains("left Silver Guild") })
        assertTrue(after.latestDevelopment?.text?.contains("rescued Niko Reed") == true)
        val profile = requireNotNull(LivingCodex.profile(after))
        assertTrue(profile.discoveries.zipWithNext().all { (a, b) ->
            (a.evidence.elementOrdinal ?: -1) <= (b.evidence.elementOrdinal ?: -1)
        })
        assertEquals(before, BookBrain.card(full, "Mara Vale", cutoff))
    }

    @Test
    fun anInterveningNameIsNotAssignedAnotherPersonsEmployer() {
        val lines = listOf(
            element(0, "Mara Vale is a doctor. Niko Reed is a soldier. Silver Guild is a company."),
            element(1, "Mara Vale met Niko Reed who works for Silver Guild.")
        )
        val data = BookBrain.build("b", "h", lines, emptyList(), emptyList())
        val mara = BookBrain.card(data, "Mara Vale", ReadingCutoff(1, 10_000))
        assertTrue(mara.relationships.none { !it.heuristic && it.name == "Silver Guild" })
    }
}
