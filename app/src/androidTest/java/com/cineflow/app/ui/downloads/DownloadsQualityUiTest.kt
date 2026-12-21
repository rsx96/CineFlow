package com.cineflow.app.ui.downloads

import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.cineflow.app.ui.presentation.DownloadsEntry
import com.cineflow.app.ui.presentation.DownloadsUiState
import com.cineflow.app.ui.presentation.RecoveryPresentation
import com.cineflow.app.ui.theme.CineFlowTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class DownloadsQualityUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun entry(id: String = "movie-101", available: Boolean = true) = DownloadsEntry(
        id = id,
        title = "Movie 101",
        designation = "Movie",
        posterPath = null,
        sizeLabel = "4.0 KB",
        sizeBytes = 4_096L,
        completedAtMillis = 1_000L,
        fileName = "movie-101.mp4",
        available = available,
    )

    private fun loadedState(recovery: RecoveryPresentation = RecoveryPresentation.Idle) = DownloadsUiState(
        isLoading = false,
        entries = listOf(entry()),
        recovery = recovery,
    )

    private fun render(
        state: DownloadsUiState,
        onOpen: (String) -> Unit = {},
        onDelete: (String) -> Unit = {},
        onDeleteSelected: (Set<String>) -> Unit = {},
        onClearDeletion: () -> Unit = {},
        onDismissRecoveryBanner: () -> Unit = {},
        onRecover: () -> Unit = {},
    ) {
        composeRule.setContent {
            CineFlowTheme {
                DownloadsContent(
                    uiState = state,
                    isOffline = false,
                    onRetry = {},
                    onRecover = onRecover,
                    onDismissRecoveryBanner = onDismissRecoveryBanner,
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

    @Test
    fun availableCardTapOpensPlaybackExactlyOnce() {
        val opened = mutableListOf<String>()
        render(loadedState(), onOpen = { opened += it })
        composeRule.onNodeWithText("Movie 101").performClick()
        assertEquals(listOf("movie-101"), opened)
    }

    @Test
    fun cardPlaybackInteractionNeverInvokesDeletion() {
        val opened = mutableListOf<String>()
        val deleted = mutableListOf<String>()
        render(loadedState(), onOpen = { opened += it }, onDelete = { deleted += it })
        composeRule.onNodeWithText("Movie 101").performClick()
        assertEquals(listOf("movie-101"), opened)
        assertEquals(emptyList<String>(), deleted)
    }

    @Test
    fun deleteInvokesConfirmationPathAndDoesNotOpenPlayback() {
        val opened = mutableListOf<String>()
        val deleted = mutableListOf<String>()
        render(loadedState(), onOpen = { opened += it }, onDelete = { deleted += it })
        composeRule.onNodeWithContentDescription("Delete").performClick()
        composeRule.onNodeWithText("Delete download?").assertIsDisplayed()
        composeRule.onNodeWithText("Cancel").performClick()
        assertEquals(emptyList<String>(), opened)
        assertEquals(emptyList<String>(), deleted)
    }

    @Test
    fun deleteExposesLocalizedContentDescriptionAndMinimumTouchTarget() {
        render(loadedState())
        composeRule.onNodeWithContentDescription("Delete")
            .assertIsDisplayed()
            .assertWidthIsAtLeast(48.dp)
            .assertHeightIsAtLeast(48.dp)
    }

    @Test
    fun deleteIsDisabledWhileDeletionIsBusy() {
        render(
            loadedState().copy(
                deletion = com.cineflow.app.ui.presentation.DeletionPresentation.Running("movie-101"),
            ),
        )
        composeRule.onNodeWithContentDescription("Delete").assertIsNotEnabled()
    }

    @Test
    fun unavailableEntryCannotOpenPlayback() {
        val opened = mutableListOf<String>()
        render(
            DownloadsUiState(
                isLoading = false,
                entries = listOf(entry(available = false)),
            ),
            onOpen = { opened += it },
        )
        composeRule.onNodeWithText("Movie 101").performClick()
        assertEquals(emptyList<String>(), opened)
    }

    @Test
    fun idleRecoveryRetainsExplicitAction() {
        render(loadedState(RecoveryPresentation.Idle))
        composeRule.onNodeWithText("Looking for older downloads?").assertIsDisplayed()
        composeRule.onNodeWithText("Recover").assertIsDisplayed()
    }

    @Test
    fun failedRecoveryRetainsExplicitAction() {
        render(loadedState(RecoveryPresentation.Failed("Recovery failed")))
        composeRule.onNodeWithText("Recover older downloads").assertIsDisplayed()
        composeRule.onNodeWithText("Recovery failed").assertIsDisplayed()
    }

    @Test
    fun runningRecoveryRemainsNonActionable() {
        render(loadedState(RecoveryPresentation.Running))
        composeRule.onNodeWithText("Recover older downloads").assertDoesNotExist()
        composeRule.onNodeWithText("Recover").assertDoesNotExist()
    }

    @Test
    fun alreadyCompletedRecoveryShowsNoRecoverButton() {
        render(loadedState(RecoveryPresentation.AlreadyCompleted))
        composeRule.onNodeWithText("Older downloads have already been checked.").assertIsDisplayed()
        composeRule.onNodeWithText("Recover older downloads").assertDoesNotExist()
    }

    @Test
    fun completedRecoveryShowsNoRecoverButton() {
        render(loadedState(RecoveryPresentation.Completed(2, 2, 0, 0)))
        composeRule.onNodeWithText("Found 2", substring = true).assertIsDisplayed()
        composeRule.onNodeWithText("Recover older downloads").assertDoesNotExist()
        composeRule.onNodeWithText("Dismiss").assertIsDisplayed()
    }
}
