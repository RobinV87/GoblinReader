package online.goblin.reader

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ComicRunRecoveryStoreTest {
    @Test fun callbackFailureRestoresPriorRunStateAndStalePlanIsRejected() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val prefs = context.getSharedPreferences("comic_runs", android.content.Context.MODE_PRIVATE)
        val original = prefs.getString("state", null)
        try {
            assertTrue(prefs.edit().remove("state").commit())
            val store = ComicRunStore(context)
            val empty = store.read()
            val one = ComicRunRules.create(empty, "First")
            assertEquals(one, store.save(empty, one))
            val two = ComicRunRules.create(one, "Second")
            assertTrue(runCatching { store.recover(one, two) { error("Simulated recovery callback failure") } }.isFailure)
            assertEquals(one, store.read())
            store.recover(one, two) {}
            assertEquals(two, store.read())
            assertTrue(runCatching { store.recover(one, one) { error("Must not execute stale callback") } }.isFailure)
            assertEquals(two, store.read())
        } finally {
            val edit = prefs.edit()
            if (original == null) edit.remove("state") else edit.putString("state", original)
            assertTrue(edit.commit())
        }
    }
}
