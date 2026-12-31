package online.goblin.reader

import android.os.SystemClock
import android.graphics.Rect
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry
import androidx.test.runner.lifecycle.Stage
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SyncSettingsNavigationTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()
    private val instrumentation = InstrumentationRegistry.getInstrumentation()

    private fun visibleBackupButton(view: View): Boolean {
        if (view is Button && view.text.toString() == "Local backup" && view.isEnabled &&
            view.isShown && view.windowVisibility == View.VISIBLE && view.getGlobalVisibleRect(Rect())) return true
        if (view is ViewGroup) {
            for (i in 0 until view.childCount) {
                if (visibleBackupButton(view.getChildAt(i))) return true
            }
        }
        return false
    }

    @Test fun groupedSettingsKeepCoreActionsDiscoverable() {
        compose.onNodeWithTag("reader-tab-2").assertIsDisplayed().performClick()
        compose.onNodeWithTag("settings-reading").performScrollTo().performClick()
        compose.onNodeWithTag("sanctuary-toggle").performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("open-sense-settings").performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("settings-back").performClick()
        compose.onNodeWithTag("settings-language").performScrollTo().performClick()
        compose.onNodeWithText("My vocabulary").performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("settings-back").performClick()
        compose.onNodeWithTag("settings-storage").performScrollTo().performClick()
        compose.onNodeWithText("Restore ZIP backup").performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("settings-back").performClick()
        compose.onNodeWithTag("settings-updates").performScrollTo().performClick()
        compose.onNodeWithText("Check for updates").performScrollTo().assertIsDisplayed()
    }

    @Test fun settingsExposeVaultOrExplainStandaloneBuild() {
        // Compose semantics are the authoritative selectors for the library
        // screen; accessibility text can be merged with icon/selection state.
        compose.onNodeWithTag("reader-tab-2").assertIsDisplayed().performClick()
        compose.onNodeWithTag("settings-storage").performScrollTo().performClick()
        if (readerSyncAvailable()) {
            compose.onNodeWithTag("open-goblinsync").performScrollTo().assertIsDisplayed().performClick()
            // The engine renders native views. Inspect the actual resumed activity,
            // not the global accessibility window (which can belong to System UI).
            // Still require a visible, enabled Local backup button in the real screen.
            var diagnostic = "No resumed activity"
            try {
                val deadline = SystemClock.uptimeMillis() + 45000L
                while (SystemClock.uptimeMillis() < deadline) {
                    var found = false
                    instrumentation.runOnMainSync {
                        val activities = ActivityLifecycleMonitorRegistry.getInstance()
                            .getActivitiesInStage(Stage.RESUMED)
                        diagnostic = activities.joinToString { it.javaClass.name }
                        val sync = activities.singleOrNull {
                            it.javaClass.name == "com.goblinengine.android.sync.SyncSettingsActivity"
                        }
                        if (sync != null) {
                            val root = sync.window.decorView
                            found = visibleBackupButton(root)
                            diagnostic += "; window visibility=${root.windowVisibility}; focus=${root.hasWindowFocus()}"
                        }
                    }
                    if (found) return
                    SystemClock.sleep(200)
                }
                val root = instrumentation.uiAutomation.rootInActiveWindow
                throw AssertionError("GoblinSync local backup control not visible; resumed: " +
                    diagnostic + "; active package: " + root?.packageName)
            } finally {
                instrumentation.runOnMainSync {
                    ActivityLifecycleMonitorRegistry.getInstance().getActivitiesInStage(Stage.RESUMED)
                        .filter { it.javaClass.name == "com.goblinengine.android.sync.SyncSettingsActivity" }
                        .forEach { it.finish() }
                }
            }
        } else {
            compose.onNodeWithText("Scheduled folder backups and vaults require the engine-enabled release.", substring = true)
                .performScrollTo().assertIsDisplayed()
        }
    }
}
