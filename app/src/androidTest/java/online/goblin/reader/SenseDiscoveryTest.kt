package online.goblin.reader

import android.content.Context
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SenseDiscoveryTest {
    @Test fun shortcutsAreIndependentAndOffByDefault() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val name = "sense_discovery_test_" + java.util.UUID.randomUUID()
        val prefs = context.getSharedPreferences(name, Context.MODE_PRIVATE)
        try {
            val store = SenseDiscovery(prefs)
            assertFalse(store.homeShortcut)
            assertFalse(store.readerShortcut)
            store.setShortcuts(true, false)
            assertTrue(SenseDiscovery(prefs).homeShortcut)
            assertFalse(store.readerShortcut)
            store.setShortcuts(false, true)
            assertFalse(store.homeShortcut)
            assertTrue(SenseDiscovery(prefs).readerShortcut)
            store.setShortcuts(false, false)
            assertFalse(store.homeShortcut)
            assertFalse(store.readerShortcut)
            assertEquals(setOf("homeShortcut", "readerShortcut"), prefs.all.keys)
        } finally {
            context.deleteSharedPreferences(name)
        }
    }
}
