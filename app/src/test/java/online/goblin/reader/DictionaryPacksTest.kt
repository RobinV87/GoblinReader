package online.goblin.reader

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class DictionaryPacksTest {
    private fun manifest() = JSONObject().put("format", 1).put("language", "nl")
        .put("version", "a".repeat(20)).put("filename", "lexicon-nl-" + "a".repeat(20) + ".sqlite.gz")
        .put("sha256", "b".repeat(64)).put("bytes", 123L).put("databaseBytes", 8192L).put("entries", 1200L)

    @Test fun choosesBookLanguageUnlessManuallyOverridden() {
        assertEquals("nl", DictionaryCatalog.choose(null, listOf("nl-NL")))
        assertEquals("de", DictionaryCatalog.choose(null, listOf("DE-de")))
        assertEquals("fr", DictionaryCatalog.choose("fr", listOf("nl")))
        assertEquals("en", DictionaryCatalog.choose("invalid", listOf("ja")))
        assertEquals("es", DictionaryCatalog.choose(null, listOf("ja", "es-MX")))
        assertEquals("it", DictionaryCatalog.choose(null, listOf("it_IT")))
    }

    @Test fun preservesAccentsAndNormalizesWhitespace() {
        assertEquals("café", DictionaryCatalog.key(" Café! "))
        assertEquals("café", DictionaryCatalog.key("cafe\u0301"))
        assertEquals("über", DictionaryCatalog.key("Über"))
        assertEquals("buen día", DictionaryCatalog.key(" buen  día "))
    }

    @Test fun rejectsWrongLanguageUnsafeNamesAndUnboundedDownloads() {
        assertEquals(123L, PackManifest.parse(manifest(), "nl").bytes)
        assertThrows(IllegalArgumentException::class.java) { PackManifest.parse(manifest(), "de") }
        assertThrows(IllegalArgumentException::class.java) { PackManifest.parse(manifest().put("filename", "../evil"), "nl") }
        assertThrows(IllegalArgumentException::class.java) { PackManifest.parse(manifest().put("sha256", "invalid"), "nl") }
        assertThrows(IllegalArgumentException::class.java) { PackManifest.parse(manifest().put("bytes", PackManifest.MAX_DOWNLOAD + 1), "nl") }
        assertThrows(IllegalArgumentException::class.java) { PackManifest.parse(manifest().put("databaseBytes", 0), "nl") }
    }
}
