package online.goblin.reader

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.goblinengine.codex.CodexCacheKey
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PrefixCachePersistenceTest {
    @Test fun exactPrefixSurvivesReopeningDatabaseAndNeverSubstitutesAnotherBoundary() {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        val id = "c".repeat(64)
        val hash = "d".repeat(64)
        val elements = listOf(IndexedTextElement(0, 0, "a", "Chapter", "Alice walked into the room."))
        val key = CodexCacheKey(hash, BookBrain.INDEX_VERSION, 0, true)
        val graph = BookBrain.build(id, hash, elements, emptyList(), emptyList(), journalOnly = true)
        BookBrainStore(ctx).withOpenStore { store ->
            store.clearPrefixes(id)
            store.save(key, graph)
        }
        BookBrainStore(ctx).withOpenStore { store ->
            try {
                val hit = requireNotNull(store.load(id, key, elements))
                assertEquals(graph.entities.toSet(), hit.entities.toSet())
                assertEquals(graph.mentions.toSet(), hit.mentions.toSet())
                assertEquals(id, hit.bookKey)
                assertNull(store.load(id, key.copy(indexVersion = key.indexVersion + 1), elements))
                assertNull(store.load(id, key.copy(lastCompleteOrdinal = 1), elements))
                assertNull(store.load(id, key.copy(fileHash = "e".repeat(64)), elements))
            } finally { store.clearPrefixes(id) }
        }
    }
}
