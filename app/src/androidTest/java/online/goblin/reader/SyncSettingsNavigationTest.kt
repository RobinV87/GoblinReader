package online.goblin.reader

import android.content.Intent
import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SyncSettingsNavigationTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()

    private fun findText(label: String): AccessibilityNodeInfo {
        val deadline = SystemClock.uptimeMillis() + 15000L
        while (SystemClock.uptimeMillis() < deadline) {
            val root = instrumentation.uiAutomation.rootInActiveWindow
            val node = root?.findAccessibilityNodeInfosByText(label)
                ?.firstOrNull { it.text?.toString()?.contains(label) == true || it.contentDescription?.toString()?.contains(label) == true }
            if (node != null && node.isVisibleToUser) return node
            SystemClock.sleep(200)
        }
        throw AssertionError("Missing visible UI: $label")
    }

    private fun click(label: String) {
        var node: AccessibilityNodeInfo? = findText(label)
        while (node != null) {
            if (node.isClickable && node.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return
            node = node.parent
        }
        throw AssertionError("Not clickable: $label")
    }

    @Test fun settingsExposeVaultOrExplainStandaloneBuild() {
        val context = instrumentation.targetContext
        val activity = instrumentation.startActivitySync(
            Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        )
        try {
            click("Settings")
            if (readerSyncAvailable()) {
                click("Open GoblinSync vault")
                assertTrue(findText("Local backup").isVisibleToUser)
            } else {
                assertTrue(findText("Scheduled folder backups and vaults require the engine-enabled release").isVisibleToUser)
            }
        } finally {
            instrumentation.runOnMainSync { if (!activity.isFinishing) activity.finish() }
            // The test does not authorize an account or modify vault data.
            // Return from the shared settings screen when it was opened.
            if (readerSyncAvailable()) instrumentation.uiAutomation.performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_BACK)
        }
    }
}
