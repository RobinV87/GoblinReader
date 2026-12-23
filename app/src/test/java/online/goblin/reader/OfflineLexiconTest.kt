package online.goblin.reader

import org.junit.Assert.*
import org.junit.Test
import org.junit.Rule
import org.junit.rules.TemporaryFolder
import java.io.File

class OfflineLexiconTest {
    @get:Rule val temporary = TemporaryFolder()

    @Test fun normalizesSelectedWordsAndPhrases() {
        assertEquals("squirming", WordNetFormat.key(" “Squirming,” "))
        assertEquals("ice_cream", WordNetFormat.key("Ice cream"))
        assertTrue("squirm" in WordNetFormat.candidates("squirming", "verb"))
        assertTrue("cat" in WordNetFormat.candidates("cats", "noun"))
    }

    @Test fun readsSynsetOffsetsRatherThanPointerSymbols() {
        assertEquals(listOf(123L, 456L), WordNetFormat.offsets("cat n 2 2 @ ~ 2 1 00000123 00000456"))
        assertTrue(WordNetFormat.offsets("invalid").isEmpty())
        assertEquals("a small animal", WordNetFormat.gloss("00000000 05 n 01 cat 0 000 | a small animal"))
    }

    @Test fun usesOnlyInstalledDataAndSupportsExceptions() {
        val root = temporary.newFolder()
        val lexicon = OfflineLexicon(root)
        assertFalse(lexicon.installed())
        val pack = File(root, "wordnet-en-3.0").apply { mkdirs() }
        for (part in listOf("noun", "verb", "adj", "adv")) {
            File(pack, "index.$part").writeText("")
            File(pack, "data.$part").writeText("")
            File(pack, "$part.exc").writeText("")
        }
        File(pack, "LICENSE").writeText("Test fixture")
        File(pack, "index.noun").writeText("mouse n 1 0 1 1 00000000\n")
        File(pack, "data.noun").writeText("00000000 05 n 01 mouse 0 000 | a small rodent\n")
        File(pack, "noun.exc").writeText("mice mouse\n")
        assertTrue(lexicon.installed())
        val result = lexicon.lookup("Mice!")
        assertEquals(listOf(LexiconDefinition("mouse", "noun", "a small rodent")), result)
        assertTrue(lexicon.lookup("not-a-word").isEmpty())
        lexicon.remove()
        assertFalse(lexicon.installed())
    }
}
