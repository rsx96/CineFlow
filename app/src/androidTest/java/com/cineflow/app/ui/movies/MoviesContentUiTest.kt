package com.cineflow.app.ui.movies

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.cineflow.app.domain.model.Genre
import com.cineflow.app.domain.model.Movie
import com.cineflow.app.ui.presentation.MoviesUiState
import com.cineflow.app.ui.presentation.PresentationError
import com.cineflow.app.ui.theme.CineFlowTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class MoviesContentUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun render(
        state: MoviesUiState,
        onSelectGenre: (Int?) -> Unit = {},
        onRetry: () -> Unit = {},
        onLoadMore: () -> Unit = {},
        onRetryAppend: () -> Unit = {},
        onMovieClick: (Int) -> Unit = {},
    ) {
        composeRule.setContent {
            CineFlowTheme {
                MoviesContent(
                    uiState = state,
                    onSelectGenre = onSelectGenre,
                    onRetry = onRetry,
                    onLoadMore = onLoadMore,
                    onRetryAppend = onRetryAppend,
                    onMovieClick = onMovieClick,
                )
            }
        }
        composeRule.waitForIdle()
    }

    @Test
    fun initialLoading_showsLoadingState() {
        render(MoviesUiState(isInitialLoading = true))

        composeRule.onNodeWithText("Loading").assertIsDisplayed()
        composeRule.onNodeWithText("Movies").assertIsDisplayed()
    }

    @Test
    fun success_showsItemsAndInvokesMovieClick() {
        val clicks = mutableListOf<Int>()
        render(
            state = MoviesUiState(
                items = listOf(Movie(id = 7, title = "Inception")),
            ),
            onMovieClick = { clicks += it },
        )

        composeRule.onNodeWithText("Inception").assertIsDisplayed().performClick()
        assertEquals(listOf(7), clicks)
    }

    @Test
    fun errorState_showsRetryAndInvokesCallback() {
        var retries = 0
        render(
            state = MoviesUiState(error = PresentationError.Network),
            onRetry = { retries++ },
        )

        composeRule.onNodeWithText("Something went wrong").assertIsDisplayed()
        composeRule.onNodeWithText("Retry").assertIsDisplayed().performClick()
        assertEquals(1, retries)
    }

    @Test
    fun emptyState_showsEmptyMessage() {
        render(MoviesUiState(isEmpty = true))

        composeRule.onNodeWithText("Nothing to show").assertIsDisplayed()
        composeRule.onNodeWithText("No movies found for this selection.").assertIsDisplayed()
    }

    @Test
    fun genreSelection_andLoadMoreCallbacks_areInvoked() {
        val genres = mutableListOf<Int?>()
        var loadMore = 0
        render(
            state = MoviesUiState(
                genres = listOf(Genre(id = 28, name = "Action")),
                items = listOf(Movie(id = 1, title = "Action Movie")),
                currentPage = 1,
                totalPages = 2,
            ),
            onSelectGenre = { genres += it },
            onLoadMore = { loadMore++ },
        )

        composeRule.onNodeWithText("All Movies").assertIsDisplayed().performClick()
        composeRule.onNodeWithText("Action").assertIsDisplayed().performClick()
        composeRule.onNodeWithText("Load more").assertIsDisplayed().performClick()

        assertEquals(listOf<Int?>(null, 28), genres)
        assertEquals(1, loadMore)
    }

    @Test
    fun appendError_showsRetryAppendCallback() {
        var retryAppend = 0
        render(
            state = MoviesUiState(
                items = listOf(Movie(id = 1, title = "Action Movie")),
                appendError = PresentationError.Network,
                currentPage = 1,
                totalPages = 2,
            ),
            onRetryAppend = { retryAppend++ },
        )

        composeRule.onNodeWithText("Retry").assertIsDisplayed().performClick()
        assertEquals(1, retryAppend)
    }
}
