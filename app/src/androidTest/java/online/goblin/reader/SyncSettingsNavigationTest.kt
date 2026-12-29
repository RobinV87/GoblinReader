package online.goblin.reader

import android.os.SystemClock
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

    @Test fun groupedSettingsKeepCoreActionsDiscoverable() {
        compose.onNodeWithTag("reader-tab-2").assertIsDisplayed().performClick()
        compose.onNodeWithTag("open-sense-settings").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("My vocabulary").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Restore ZIP backup").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Check for updates").performScrollTo().assertIsDisplayed()
    }

    @Test fun settingsExposeVaultOrExplainStandaloneBuild() {
        // Compose semantics are the authoritative selectors for the library
        // screen; accessibility text can be merged with icon/selection state.
        compose.onNodeWithTag("reader-tab-2").assertIsDisplayed().performClick()
        if (readerSyncAvailable()) {
            compose.onNodeWithTag("open-goblinsync").performScrollTo().assertIsDisplayed().performClick()
            // The Engine settings activity is native Android, not Compose.
            // Verify a real visible control, not merely an emitted Intent.
            try {
                val deadline = SystemClock.uptimeMillis() + 30000L
                while (SystemClock.uptimeMillis() < deadline) {
                    val root = instrumentation.uiAutomation.rootInActiveWindow
                    val nodes = root?.findAccessibilityNodeInfosByText("Local backup").orEmpty()
                    if (nodes.any { it.isVisibleToUser && it.text?.toString() == "Local backup" && it.isEnabled }) return
                    SystemClock.sleep(200)
                }
                val root = instrumentation.uiAutomation.rootInActiveWindow
                throw AssertionError("GoblinSync local backup control not visible; active package: " + root?.packageName)
            } finally {
                instrumentation.uiAutomation.performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_BACK)
            }
        } else {
            compose.onNodeWithText("Scheduled folder backups and vaults require the engine-enabled release.", substring = true)
                .performScrollTo().assertIsDisplayed()
        }
    }
}
