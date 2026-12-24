package online.goblin.reader

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.security.MessageDigest
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class RestoreCommitTest {
    @Test fun failedFinalCommitRollsBackNewFilesAndTouchedPreferences() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val testId = UUID.randomUUID().toString()
        val prefs = context.getSharedPreferences("restore-test-$testId", 0)
        val sessions = context.getSharedPreferences("restore-sessions-$testId", 0)
        val root = File(context.cacheDir, "restore-test-$testId").apply { mkdirs() }
        val library = File(root, "library").apply { mkdirs() }
        val staging = File(root, "staging").apply { mkdirs() }
        fun publication(text: String): File {
            val bytes = text.toByteArray()
            val id = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it.toInt() and 255) }
            return File(staging, "$id.epub").apply { writeBytes(bytes) }
        }
        try {
            val old = publication("existing")
            old.copyTo(File(library, old.name))
            val new = publication("new")
            prefs.edit().putString("theme", "old").putString("untouched", "keep").commit()
            sessions.edit().putString("history", "old").commit()
            assertThrows(IllegalStateException::class.java) {
                RestoreCommit.apply(library, listOf(old, new), prefs, mapOf("theme" to "new", "added" to true),
                    sessions, mapOf("history" to "new")) { error("injected final commit failure") }
            }
            assertEquals("existing", File(library, old.name).readText())
            assertFalse(File(library, new.name).exists())
            assertEquals("old", prefs.getString("theme", null))
            assertEquals("keep", prefs.getString("untouched", null))
            assertFalse(prefs.contains("added"))
            assertEquals("old", sessions.getString("history", null))
        } finally {
            root.deleteRecursively()
            context.deleteSharedPreferences("restore-test-$testId")
            context.deleteSharedPreferences("restore-sessions-$testId")
        }
    }
}
