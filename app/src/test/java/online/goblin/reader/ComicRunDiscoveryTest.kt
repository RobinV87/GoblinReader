package online.goblin.reader

import org.junit.Assert.*
import org.junit.Test

class ComicRunDiscoveryTest {
    @Test fun characterAliasesAndPublisherSearch() {
        assertTrue(ComicRunDiscovery.search("Tony Stark").any { it.title == "Iron Man: Extremis" })
        assertTrue(ComicRunDiscovery.search("Doctor Doom").any { it.title == "Secret Wars (2015)" })
        assertTrue(ComicRunDiscovery.search("DC Batman").isNotEmpty())
        assertTrue(ComicRunDiscovery.search("DC Batman").all { it.publisher == "DC" })
        assertTrue(ComicRunDiscovery.search("unknown character").isEmpty())
    }

    @Test fun importKeepsOrderAndOnlyExplicitAssignments() {
        val guide = ComicRunDiscovery.search("Extremis").single()
        val id = "a".repeat(64)
        val state = ComicRunDiscovery.importGuide(ComicRunState(), guide, mapOf(guide.issues.first() to id))
        val run = state.runs.single()
        assertEquals(guide.issues, run.slots.map { it.label })
        assertEquals(id, run.slots.first().localId)
        assertTrue(run.slots.drop(1).none { it.assigned })
        assertEquals(state, ComicRunRules.decode(ComicRunRules.encode(state)))
        assertTrue(runCatching { ComicRunDiscovery.importGuide(state, guide) }.isFailure)
        assertTrue(runCatching { ComicRunDiscovery.importGuide(ComicRunState(), guide,
            mapOf(guide.issues[0] to id, guide.issues[1] to id)) }.isFailure)
    }

    @Test fun catalogueLabelsParseAndCrossoversStayOrdered() {
        assertTrue(ComicRunDiscovery.guides.flatMap { it.issues }.all { ComicShelfRules.infer(it) != null })
        val kraven = ComicRunDiscovery.search("Kraven").single()
        assertEquals(listOf(31.0, 293.0, 131.0, 32.0, 294.0, 132.0),
            kraven.issues.map { ComicShelfRules.infer(it)?.number })
    }

    @Test fun onlineReferencesRejectInvalidAndDeduplicate() {
        val raw = """{"query":{"search":[{"pageid":1,"title":"Extremis"},{"pageid":1,"title":"Duplicate"},{"pageid":0,"title":"Invalid"}]}}"""
        assertEquals(listOf(ComicRunReference(1, "Extremis")), ComicRunOnline.decode(raw))
        assertTrue(runCatching { ComicRunOnline.decode("{}") }.isFailure)
        assertTrue(runCatching { ComicRunOnline.decode("x".repeat(140000)) }.isFailure)
    }
}
