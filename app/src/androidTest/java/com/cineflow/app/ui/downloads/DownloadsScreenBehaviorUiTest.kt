package com.cineflow.app.ui.downloads

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.cineflow.app.ui.presentation.DownloadsEntry
import com.cineflow.app.ui.presentation.DownloadsUiState
import com.cineflow.app.ui.presentation.RecoveryPresentation
import com.cineflow.app.ui.theme.CineFlowTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class DownloadsScreenBehaviorUiTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private fun entry(id: String, title: String = id, sizeBytes: Long? = 4_096L) = DownloadsEntry(
        id = id,
        title = title,
        designation = "Movie",
        posterPath = null,
        sizeLabel = sizeBytes?.let { "4.0 KB" },
        sizeBytes = sizeBytes,
        completedAtMillis = 1_000L,
        fileName = "$id.mp4",
        available = true,
    )

    private fun render(
        state: DownloadsUiState,
        onDelete: (String) -> Unit = {},
        onDeleteSelected: (Set<String>) -> Unit = {},
        onOpen: (String) -> Unit = {},
        onRecover: () -> Unit = {},
        onDismissRecoveryBanner: () -> Unit = {},
        onDismissRecoverySummary: () -> Unit = {},
        onBrowseMovies: () -> Unit = {},
    ) {
        composeRule.setContent {
            CineFlowTheme {
                DownloadsContent(
                    uiState = state,
                    isOffline = false,
                    onRetry = {},
                    onRecover = onRecover,
                    onDismissRecoveryBanner = onDismissRecoveryBanner,
                    onDismissRecoverySummary = onDismissRecoverySummary,
                    onOpen = onOpen,
                    onDelete = onDelete,
                    onDeleteSelected = onDeleteSelected,
                    onClearDeletion = {},
                    onSetSort = {},
                    onBrowseMovies = onBrowseMovies,
                )
            }
        }
    }

    @Test
    fun longPressEntersSelectionAndTogglesItems() {
        val opened = mutableListOf<String>()
        render(
            DownloadsUiState(isLoading = false, entries = listOf(entry("movie-1", "One"), entry("movie-2", "Two"))),
            onOpen = { opened += it },
        )

        composeRule.onNodeWithText("One").performTouchInput { longClick() }
        composeRule.onNodeWithText("1 selected").assertIsDisplayed()

        composeRule.onNodeWithText("Two").performClick()
        composeRule.onNodeWithText("2 selected").assertIsDisplayed()

        composeRule.onNodeWithText("Two").performClick()
        composeRule.onNodeWithText("1 selected").assertIsDisplayed()
        assertTrue(opened.isEmpty())
    }

    @Test
    fun selectAllAndCloseSelectionBehaveAsExpected() {
        render(
            DownloadsUiState(isLoading = false, entries = listOf(entry("movie-1", "One"), entry("movie-2", "Two"))),
        )

        composeRule.onNodeWithText("One").performTouchInput { longClick() }
        composeRule.onNodeWithText("Select all").performClick()
        composeRule.onNodeWithText("2 selected").assertIsDisplayed()

        composeRule.onNodeWithContentDescription("Close selection").performClick()
        composeRule.onNodeWithText("Select all").assertDoesNotExist()
        composeRule.onNodeWithText("One").assertIsDisplayed()
    }

    @Test
    fun backHandlerClosesSelectionMode() {
        render(
            DownloadsUiState(isLoading = false, entries = listOf(entry("movie-1", "One"), entry("movie-2", "Two"))),
        )
        composeRule.onNodeWithText("One").performTouchInput { longClick() }
        composeRule.onNodeWithText("1 selected").assertIsDisplayed()

        composeRule.activityRule.scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("1 selected").assertDoesNotExist()
    }

    @Test
    fun bulkDeleteConfirmCallsDeleteSelected() {
        val bulk = mutableListOf<Set<String>>()
        render(
            DownloadsUiState(isLoading = false, entries = listOf(entry("movie-1", "One"), entry("movie-2", "Two"))),
            onDeleteSelected = { bulk += it },
        )
        composeRule.onNodeWithText("One").performTouchInput { longClick() }
        composeRule.onNodeWithText("Two").performClick()
        composeRule.onNodeWithContentDescription("Delete").performClick()
        composeRule.onNodeWithText("Delete 2 downloads?", substring = true).assertIsDisplayed()
        composeRule.onNodeWithText("Delete").performClick()
        assertEquals(1, bulk.size)
        assertEquals(setOf("movie-1", "movie-2"), bulk.single())
        composeRule.onNodeWithText("2 selected").assertDoesNotExist()
        composeRule.onNodeWithContentDescription("Close selection").assertDoesNotExist()
        composeRule.onNodeWithText("One").assertIsDisplayed()
        composeRule.onNodeWithText("Two").assertIsDisplayed()
    }

    @Test
    fun bulkSuccessFeedbackShowsBulkSpecificMessage() {
        render(
            DownloadsUiState(
                isLoading = false,
                entries = emptyList(),
                deletion = com.cineflow.app.ui.presentation.DeletionPresentation.Summary(deleted = 2, failed = 0),
            ),
        )
        composeRule.onNodeWithText("Deleted 2 downloads").assertIsDisplayed()
        composeRule.onNodeWithText("Download deleted.").assertDoesNotExist()
    }

    @Test
    fun emptyStateBrowseActionInvokesCallback() {
        val browse = mutableListOf<Boolean>()
        render(
            DownloadsUiState(isLoading = false, entries = emptyList()),
            onBrowseMovies = { browse += true },
        )
        composeRule.onNodeWithText("Browse").performClick()
        assertEquals(listOf(true), browse)
    }

    @Test
    fun completedRecoverySummaryDismissInvokesSummaryCallback() {
        val bannerDismissed = mutableListOf<Boolean>()
        val summaryDismissed = mutableListOf<Boolean>()
        render(
            DownloadsUiState(
                isLoading = false,
                entries = listOf(entry("movie-1", "One")),
                recovery = RecoveryPresentation.Completed(1, 1, 0, 0),
            ),
            onDismissRecoveryBanner = { bannerDismissed += true },
            onDismissRecoverySummary = { summaryDismissed += true },
        )
        composeRule.onNodeWithText("Dismiss").performClick()
        assertEquals(emptyList<Boolean>(), bannerDismissed)
        assertEquals(listOf(true), summaryDismissed)
    }

    @Test
    fun completedSummaryDismissDoesNotHideIdleBannerWhenPreferenceNotDismissed() {
        render(
            DownloadsUiState(
                isLoading = false,
                entries = listOf(entry("movie-1", "One")),
                recovery = RecoveryPresentation.Idle,
                recoveryBannerDismissed = false,
                recoverySummaryDismissed = true,
            ),
        )
        composeRule.onNodeWithText("Looking for older downloads?").assertIsDisplayed()
        composeRule.onNodeWithText("Recover").assertIsDisplayed()
    }

    @Test
    fun selectionSemanticsAndActionLabelsAreExposed() {
        render(
            DownloadsUiState(isLoading = false, entries = listOf(entry("movie-1", "One"))),
        )
        composeRule.onNodeWithContentDescription("Delete").assertIsDisplayed()
        composeRule.onNodeWithText("One").performTouchInput { longClick() }
        composeRule.onNodeWithContentDescription("Close selection").assertIsDisplayed()
        composeRule.onNodeWithText("Select all").assertIsDisplayed()
    }

    @Test
    fun staleSelectedIdsArePrunedWhenEntriesChange() {
        val state = androidx.compose.runtime.mutableStateOf(
            DownloadsUiState(isLoading = false, entries = listOf(entry("movie-1", "One"), entry("movie-2", "Two"))),
        )
        composeRule.setContent {
            CineFlowTheme {
                DownloadsContent(
                    uiState = state.value,
                    isOffline = false,
                    onRetry = {},
                    onRecover = {},
                    onDismissRecoveryBanner = {},
                    onDismissRecoverySummary = {},
                    onOpen = {},
                    onDelete = {},
                    onDeleteSelected = {},
                    onClearDeletion = {},
                    onSetSort = {},
                    onBrowseMovies = {},
                )
            }
        }
        composeRule.onNodeWithText("One").performTouchInput { longClick() }
        composeRule.onNodeWithText("Two").performClick()
        composeRule.onNodeWithText("2 selected").assertIsDisplayed()

        state.value = state.value.copy(entries = listOf(entry("movie-1", "One")))
        composeRule.waitForIdle()

        composeRule.onNodeWithText("1 selected").assertIsDisplayed()
    }

    @Test
    fun selectedIdsAndSelectionModeSurviveConfigurationRecreation() {
        val entries = listOf(entry("movie-1", "One"), entry("movie-2", "Two"))
        fun setContent() {
            composeRule.setContent {
                CineFlowTheme {
                    DownloadsContent(
                        uiState = DownloadsUiState(isLoading = false, entries = entries),
                        isOffline = false,
                        onRetry = {},
                        onRecover = {},
                        onDismissRecoveryBanner = {},
                        onDismissRecoverySummary = {},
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

        setContent()
        composeRule.onNodeWithText("One").performTouchInput { longClick() }
        composeRule.onNodeWithText("Two").performClick()
        composeRule.onNodeWithText("2 selected").assertIsDisplayed()

        composeRule.activityRule.scenario.recreate()
        setContent()

        composeRule.onNodeWithText("2 selected").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Close selection").assertIsDisplayed()
    }

    @Test
    fun emptySelectionModeSurvivesConfigurationRecreation() {
        val entries = listOf(entry("movie-1", "One"))
        fun setContent() {
            composeRule.setContent {
                CineFlowTheme {
                    DownloadsContent(
                        uiState = DownloadsUiState(isLoading = false, entries = entries),
                        isOffline = false,
                        onRetry = {},
                        onRecover = {},
                        onDismissRecoveryBanner = {},
                        onDismissRecoverySummary = {},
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

        setContent()
        composeRule.onNodeWithText("Edit").performClick()
        composeRule.onNodeWithText("0 selected").assertIsDisplayed()

        composeRule.activityRule.scenario.recreate()
        setContent()

        composeRule.onNodeWithText("0 selected").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Close selection").assertIsDisplayed()
    }

    @Test
    fun closeAndBackClearSelectionWithoutReappearingAfterRecreation() {
        val entries = listOf(entry("movie-1", "One"), entry("movie-2", "Two"))
        fun setContent() {
            composeRule.setContent {
                CineFlowTheme {
                    DownloadsContent(
                        uiState = DownloadsUiState(isLoading = false, entries = entries),
                        isOffline = false,
                        onRetry = {},
                        onRecover = {},
                        onDismissRecoveryBanner = {},
                        onDismissRecoverySummary = {},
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

        setContent()
        composeRule.onNodeWithText("One").performTouchInput { longClick() }
        composeRule.onNodeWithContentDescription("Close selection").performClick()
        composeRule.onNodeWithText("1 selected").assertDoesNotExist()
        composeRule.activityRule.scenario.recreate()
        setContent()
        composeRule.onNodeWithText("1 selected").assertDoesNotExist()
        composeRule.onNodeWithText("Edit").assertIsDisplayed()

        composeRule.onNodeWithText("One").performTouchInput { longClick() }
        composeRule.onNodeWithText("1 selected").assertIsDisplayed()
        composeRule.activityRule.scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("1 selected").assertDoesNotExist()
        composeRule.activityRule.scenario.recreate()
        setContent()
        composeRule.onNodeWithText("1 selected").assertDoesNotExist()
        composeRule.onNodeWithText("Edit").assertIsDisplayed()
    }

    @Test
    fun bulkConfirmationClearsSelectionWithoutReappearingAfterRecreation() {
        val entries = listOf(entry("movie-1", "One"), entry("movie-2", "Two"))
        val bulk = mutableListOf<Set<String>>()
        fun setContent() {
            composeRule.setContent {
                CineFlowTheme {
                    DownloadsContent(
                        uiState = DownloadsUiState(isLoading = false, entries = entries),
                        isOffline = false,
                        onRetry = {},
                        onRecover = {},
                        onDismissRecoveryBanner = {},
                        onDismissRecoverySummary = {},
                        onOpen = {},
                        onDelete = {},
                        onDeleteSelected = { bulk += it },
                        onClearDeletion = {},
                        onSetSort = {},
                        onBrowseMovies = {},
                    )
                }
            }
        }

        setContent()
        composeRule.onNodeWithText("One").performTouchInput { longClick() }
        composeRule.onNodeWithText("Two").performClick()
        composeRule.onNodeWithContentDescription("Delete").performClick()
        composeRule.onNodeWithText("Delete").performClick()
        composeRule.onNodeWithText("2 selected").assertDoesNotExist()

        composeRule.activityRule.scenario.recreate()
        setContent()

        composeRule.onNodeWithText("2 selected").assertDoesNotExist()
        composeRule.onNodeWithText("Edit").assertIsDisplayed()
        assertEquals(1, bulk.size)
    }
}
