package online.goblin.reader

import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class GoblinGuardIntegrationTest {
    @Test fun nonCompanionCannotReadProgressOrSessions() {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        for (method in listOf("progress.v1", "sessions.v1")) {
            val result = runCatching {
                ctx.contentResolver.call(Uri.parse("content://online.goblin.reader.progress"),
                    method, "a".repeat(64), null)
            }
            assertTrue("Unauthorized $method must fail", result.exceptionOrNull() is SecurityException)
        }
    }
}
