package com.cineflow.app.ui.home

import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.cineflow.app.ui.theme.CineFlowTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class HomeSearchEntryUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun render(onClick: () -> Unit = {}) {
        composeRule.setContent {
            CineFlowTheme {
                HomeSearchEntry(onClick = onClick)
            }
        }
        composeRule.waitForIdle()
    }

    @Test
    fun searchEntry_showsPlaceholderAndIconSemantics() {
        render()

        composeRule.onNodeWithText("Search movies & TV shows").assertIsDisplayed()
        // Leading icon is decorative; the merged surface exposes the action description.
        composeRule.onNodeWithContentDescription("Search movies & TV shows")
            .assertIsDisplayed()
            .assertHasClickAction()
    }

    @Test
    fun searchEntry_fullSurfaceClick_invokesCallback() {
        var clicks = 0
        render(onClick = { clicks++ })

        composeRule.onNodeWithContentDescription("Search movies & TV shows").performClick()
        composeRule.waitForIdle()

        assertEquals(1, clicks)
    }

    @Test
    fun searchEntry_meetsMinimumTouchTargetHeight() {
        render()

        composeRule.onNodeWithContentDescription("Search movies & TV shows")
            .assertHeightIsAtLeast(48.dp)
    }
}
