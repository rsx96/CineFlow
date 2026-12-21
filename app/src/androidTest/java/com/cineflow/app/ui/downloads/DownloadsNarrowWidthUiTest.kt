package com.cineflow.app.ui.downloads

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.cineflow.app.ui.presentation.DownloadsEntry
import com.cineflow.app.ui.presentation.DownloadsUiState
import com.cineflow.app.ui.theme.CineFlowTheme
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class DownloadsNarrowWidthUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun entry(id: String, title: String) = DownloadsEntry(
        id = id,
        title = title,
        designation = "S1 E1",
        posterPath = null,
        sizeLabel = "1.0 GB",
        sizeBytes = 1_073_741_824L,
        completedAtMillis = 1_000L,
        fileName = "$id.mp4",
        available = true,
    )

    @Test
    fun narrowWidthTwoColumnGridKeepsDeleteWithinCardBoundsAndAtLeast48dp() {
        val entries = listOf(
            entry("movie-1", "First Download"),
            entry("movie-2", "Second Download"),
        )

        composeRule.setContent {
            CineFlowTheme {
                Box(modifier = Modifier.width(360.dp)) {
                    DownloadsContent(
                        uiState = DownloadsUiState(
                            isLoading = false,
                            entries = entries,
                        ),
                        isOffline = false,
                        onRetry = {},
                        onRecover = {},
                        onDismissRecoveryBanner = {},
                        onOpen = {},
                        onDelete = {},
                        onDeleteSelected = {},
                        onClearDeletion = {},
                        onSetSort = {},
                        onBrowseMovies = {},
                    )
                }
            }
        }

        composeRule.onNodeWithText("First Download").assertExists()
        composeRule.onNodeWithText("Second Download").assertExists()

        val deleteNodes = composeRule.onAllNodesWithContentDescription("Delete")
        val deleteSemantics = deleteNodes.fetchSemanticsNodes()
        assertTrue("Expected two delete controls", deleteSemantics.size == 2)

        entries.forEach { item ->
            val cardBounds = composeRule.onNodeWithTag("download-card-${item.id}")
                .fetchSemanticsNode().boundsInRoot
            val matchingDelete = deleteSemantics.firstOrNull { node ->
                val b = node.boundsInRoot
                b.left >= cardBounds.left - 1f &&
                    b.top >= cardBounds.top - 1f &&
                    b.right <= cardBounds.right + 1f &&
                    b.bottom <= cardBounds.bottom + 1f
            }
            assertTrue("Expected a delete control within card bounds for ${item.id}", matchingDelete != null)
            val minTouchPx = with(composeRule.density) { 48.dp.toPx() }
            val deleteBounds = matchingDelete!!.boundsInRoot
            assertTrue("Delete width should be >= 48dp for ${item.id}", deleteBounds.width >= minTouchPx - 1f)
            assertTrue("Delete height should be >= 48dp for ${item.id}", deleteBounds.height >= minTouchPx - 1f)
        }
    }
}
