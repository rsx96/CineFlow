package com.cineflow.app.ui.downloads

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.cineflow.app.ui.presentation.DeletionFailure
import com.cineflow.app.ui.presentation.DeletionPresentation
import com.cineflow.app.ui.presentation.DownloadsEntry
import com.cineflow.app.ui.presentation.DownloadsSort
import com.cineflow.app.ui.presentation.DownloadsUiState
import com.cineflow.app.ui.theme.CineFlowTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class DownloadsDeletionUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun entry(id: String = "movie-101") = DownloadsEntry(
        id = id,
        title = "Movie 101",
        designation = "Movie",
        posterPath = null,
        sizeLabel = "4.0 KB",
        sizeBytes = 4_096L,
        completedAtMillis = 1_000L,
        fileName = "movie-101.mp4",
        available = true,
    )

    private fun render(
        state: DownloadsUiState,
        onDelete: (String) -> Unit = {},
        onDeleteSelected: (Set<String>) -> Unit = {},
        onOpen: (String) -> Unit = {},
        onClearDeletion: () -> Unit = {},
    ) {
        composeRule.setContent {
            CineFlowTheme {
                DownloadsContent(
                    uiState = state,
                    isOffline = false,
                    onRetry = {},
                    onRecover = {},
                    onDismissRecoveryBanner = {},
                    onOpen = onOpen,
                    onDelete = onDelete,
                    onDeleteSelected = onDeleteSelected,
                    onClearDeletion = onClearDeletion,
                    onSetSort = {},
                    onBrowseMovies = {},
                )
            }
        }
    }

    private fun loadedState(deletion: DeletionPresentation = DeletionPresentation.Idle) = DownloadsUiState(
        isLoading = false,
        entries = listOf(entry()),
        deletion = deletion,
    )

    @Test
    fun confirmationAppearsAndCancelPerformsNoDeletion() {
        val deleted = mutableListOf<String>()
        render(loadedState(), onDelete = { deleted += it })
        composeRule.onNodeWithContentDescription("Delete").performClick()
        composeRule.onNodeWithText("Delete download?").assertIsDisplayed()
        composeRule.onNodeWithText("Cancel").performClick()
        assertEquals(emptyList<String>(), deleted)
    }

    @Test
    fun confirmTriggersExactlyOneDeletion() {
        val deleted = mutableListOf<String>()
        render(loadedState(), onDelete = { deleted += it })
        composeRule.onNodeWithContentDescription("Delete").performClick()
        composeRule.onNodeWithText("Delete").performClick()
        assertEquals(listOf("movie-101"), deleted)
    }

    @Test
    fun successAndFailureFeedbackAreDisplayedSafely() {
        render(loadedState(DeletionPresentation.Success("movie-101")))
        composeRule.onNodeWithText("Download deleted.").assertIsDisplayed()

        render(loadedState(DeletionPresentation.Failed("movie-101", DeletionFailure.ACTIVE_DOWNLOAD)))
        composeRule.onNodeWithText("This download is still running. Cancel it first.").assertIsDisplayed()
    }

    @Test
    fun cardOpeningBehaviorRemainsIntact() {
        val opened = mutableListOf<String>()
        render(loadedState(), onOpen = { opened += it })
        composeRule.onNodeWithText("Movie 101").performClick()
        assertEquals(listOf("movie-101"), opened)
    }
}
