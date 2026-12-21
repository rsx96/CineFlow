package com.cineflow.app.ui.watchlist

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.cineflow.app.data.watchlist.WatchlistError
import com.cineflow.app.domain.model.SavedContentType
import com.cineflow.app.domain.model.SavedItem
import com.cineflow.app.ui.presentation.WatchlistUiState
import com.cineflow.app.ui.theme.CineFlowTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.IOException

@RunWith(AndroidJUnit4::class)
class WatchlistContentTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun saved(
        type: SavedContentType,
        id: Int,
        title: String,
        addedAt: Long,
    ) = SavedItem(type, id, title, addedAt, posterPath = null, year = "2024", rating = 8.0)

    private fun render(
        state: WatchlistUiState,
        onItemClick: (SavedItem) -> Unit = {},
        onRetry: () -> Unit = {},
        onDismiss: () -> Unit = {},
    ) {
        composeRule.setContent {
            CineFlowTheme {
                WatchlistContent(
                    uiState = state,
                    onRetry = onRetry,
                    onItemClick = onItemClick,
                    onDismissOperationError = onDismiss,
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
        composeRule.waitForIdle()
    }

    @Test
    fun loading_state_is_visible() {
        render(WatchlistUiState(isLoading = true))
        composeRule.onNodeWithText("Loading").assertIsDisplayed()
    }

    @Test
    fun empty_state_explains_how_to_save() {
        render(WatchlistUiState(isLoading = false))
        composeRule.onNodeWithText("Nothing saved yet").assertIsDisplayed()
        composeRule.onNodeWithText(
            "Open a movie or TV show and save it from its details screen.",
        ).assertIsDisplayed()
    }

    @Test
    fun movie_only_content_shows_movie_section() {
        render(
            WatchlistUiState(
                isLoading = false,
                items = listOf(saved(SavedContentType.MOVIE, 1, "Alpha Movie", 100L)),
            ),
        )
        composeRule.onNodeWithText("Movies").assertIsDisplayed()
        composeRule.onNodeWithText("Alpha Movie").assertIsDisplayed()
        composeRule.onNodeWithText("TV Shows").assertIsNotDisplayed()
    }

    @Test
    fun tv_only_content_shows_tv_section() {
        render(
            WatchlistUiState(
                isLoading = false,
                items = listOf(saved(SavedContentType.TV, 2, "Beta Show", 200L)),
            ),
        )
        composeRule.onNodeWithText("TV Shows").assertIsDisplayed()
        composeRule.onNodeWithText("Beta Show").assertIsDisplayed()
        composeRule.onNodeWithText("Movies").assertIsNotDisplayed()
    }

    @Test
    fun mixed_content_shows_both_sections() {
        render(
            WatchlistUiState(
                isLoading = false,
                items = listOf(
                    saved(SavedContentType.MOVIE, 1, "Alpha Movie", 100L),
                    saved(SavedContentType.TV, 2, "Beta Show", 200L),
                ),
            ),
        )
        composeRule.onNodeWithText("Movies").assertIsDisplayed()
        composeRule.onNodeWithText("TV Shows").assertIsDisplayed()
        composeRule.onNodeWithText("Alpha Movie").assertIsDisplayed()
        composeRule.onNodeWithText("Beta Show").assertIsDisplayed()
    }

    @Test
    fun clicking_a_saved_item_reports_the_correct_composite_identity() {
        val clicked = mutableListOf<String>()
        val movie = saved(SavedContentType.MOVIE, 42, "Film 42", 100L)
        val show = saved(SavedContentType.TV, 42, "Series 42", 200L)
        render(
            WatchlistUiState(isLoading = false, items = listOf(movie, show)),
            onItemClick = { clicked += it.key },
        )

        composeRule.onNodeWithText("Film 42").performClick()
        composeRule.onNodeWithText("Series 42").performClick()

        assertEquals(listOf("movie:42", "tv:42"), clicked)
    }

    @Test
    fun removing_an_item_updates_the_screen() {
        val movie = saved(SavedContentType.MOVIE, 5, "Removed Title", 100L)
        render(WatchlistUiState(isLoading = false, items = listOf(movie)))
        composeRule.onNodeWithText("Removed Title").assertIsDisplayed()

        render(WatchlistUiState(isLoading = false, items = emptyList()))
        composeRule.onNodeWithText("Removed Title").assertIsNotDisplayed()
        composeRule.onNodeWithText("Nothing saved yet").assertIsDisplayed()
    }

    @Test
    fun storage_error_offers_retry_and_reports_clicks() {
        var retries = 0
        render(
            WatchlistUiState(
                isLoading = false,
                error = WatchlistError.Storage(IOException("disk")),
            ),
            onRetry = { retries++ },
        )
        composeRule.onNodeWithText("Couldn't load your Watchlist").assertIsDisplayed()
        composeRule.onNodeWithText("Retry").performClick()
        assertEquals(1, retries)
    }

    @Test
    fun invalid_input_error_does_not_offer_retry() {
        render(
            WatchlistUiState(
                isLoading = false,
                error = WatchlistError.InvalidInput("bad id"),
            ),
        )
        composeRule.onNodeWithText("Couldn't load your Watchlist").assertIsDisplayed()
        composeRule.onNodeWithText("Retry").assertIsNotDisplayed()
    }

    @Test
    fun operation_error_can_be_dismissed() {
        var dismissals = 0
        render(
            WatchlistUiState(
                isLoading = false,
                operationError = WatchlistError.Storage(IOException("disk")),
            ),
            onDismiss = { dismissals++ },
        )
        composeRule.onNodeWithText("Couldn't update your Watchlist.").assertIsDisplayed()
        composeRule.onNodeWithText("Dismiss").performClick()
        assertEquals(1, dismissals)
    }
}
