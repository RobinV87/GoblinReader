package online.goblin.reader

import androidx.compose.foundation.layout.Box
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import org.junit.Rule
import org.junit.Test
import org.junit.Assert.assertEquals

class ComicChromeUiTest {
    @get:Rule val compose = createComposeRule()

    @Test fun topBarActionsHaveAccessibleNames() {
        var action = ""
        compose.setContent {
            ComicTopBar("Test comic", false, { action = "back" }, { action = "bookmark" },
                { action = "settings" }, { action = "hide" })
        }
        compose.onNodeWithContentDescription("Comic settings").performClick()
        compose.runOnIdle { assertEquals("settings", action) }
        compose.onNodeWithContentDescription("Hide comic controls").performClick()
        compose.runOnIdle { assertEquals("hide", action) }
    }

    @Test fun pageBrowserOpensOneBasedPageAndRejectsInvalidInput() {
        var opened = -1
        compose.setContent {
            ComicPagesDialog(20, 3, emptySet(), false, {}, { opened = it }, {}) { _, modifier -> Box(modifier) }
        }
        val field = compose.onNode(hasSetTextAction())
        field.performTextReplacement("21")
        compose.onNodeWithText("Go").assertIsNotEnabled()
        field.performTextReplacement("10")
        compose.onNodeWithText("Go").performClick()
        compose.runOnIdle { assertEquals(9, opened) }
    }
}
