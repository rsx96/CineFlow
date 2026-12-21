package com.cineflow.app.ui.tv

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.cineflow.app.domain.model.Genre
import com.cineflow.app.domain.model.TvShow
import com.cineflow.app.ui.presentation.PresentationError
import com.cineflow.app.ui.presentation.TvShowsUiState
import com.cineflow.app.ui.theme.CineFlowTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class TvShowsContentUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun render(
        state: TvShowsUiState,
        onSelectGenre: (Int?) -> Unit = {},
        onRetry: () -> Unit = {},
        onLoadMore: () -> Unit = {},
        onRetryAppend: () -> Unit = {},
        onTvClick: ((Int) -> Unit)? = {},
    ) {
        composeRule.setContent {
            CineFlowTheme {
                TvShowsContent(
                    uiState = state,
                    onSelectGenre = onSelectGenre,
                    onRetry = onRetry,
                    onLoadMore = onLoadMore,
                    onRetryAppend = onRetryAppend,
                    onTvClick = onTvClick,
                )
            }
        }
        composeRule.waitForIdle()
    }

    @Test
    fun initialLoading_showsLoadingState() {
        render(TvShowsUiState(isInitialLoading = true))

        composeRule.onNodeWithText("Loading").assertIsDisplayed()
        composeRule.onNodeWithText("TV Shows").assertIsDisplayed()
    }

    @Test
    fun success_showsItemsAndInvokesTvClick() {
        val clicks = mutableListOf<Int>()
        render(
            state = TvShowsUiState(items = listOf(TvShow(id = 9, name = "Dark"))),
            onTvClick = { clicks += it },
        )

        composeRule.onNodeWithText("Dark").assertIsDisplayed().performClick()
        assertEquals(listOf(9), clicks)
    }

    @Test
    fun errorState_showsRetryAndInvokesCallback() {
        var retries = 0
        render(
            state = TvShowsUiState(error = PresentationError.Network),
            onRetry = { retries++ },
        )

        composeRule.onNodeWithText("Something went wrong").assertIsDisplayed()
        composeRule.onNodeWithText("Retry").assertIsDisplayed().performClick()
        assertEquals(1, retries)
    }

    @Test
    fun emptyState_showsEmptyMessage() {
        render(TvShowsUiState(isEmpty = true))

        composeRule.onNodeWithText("Nothing to show").assertIsDisplayed()
        composeRule.onNodeWithText("No TV shows found for this selection.").assertIsDisplayed()
    }

    @Test
    fun genreSelection_andLoadMoreCallbacks_areInvoked() {
        val genres = mutableListOf<Int?>()
        var loadMore = 0
        render(
            state = TvShowsUiState(
                genres = listOf(Genre(id = 18, name = "Drama")),
                items = listOf(TvShow(id = 1, name = "Drama Show")),
                currentPage = 1,
                totalPages = 2,
            ),
            onSelectGenre = { genres += it },
            onLoadMore = { loadMore++ },
        )

        composeRule.onNodeWithText("All TV Shows").assertIsDisplayed().performClick()
        composeRule.onNodeWithText("Drama").assertIsDisplayed().performClick()
        composeRule.onNodeWithText("Load more").assertIsDisplayed().performClick()

        assertEquals(listOf<Int?>(null, 18), genres)
        assertEquals(1, loadMore)
    }

    @Test
    fun appendError_showsRetryAppendCallback() {
        var retryAppend = 0
        render(
            state = TvShowsUiState(
                items = listOf(TvShow(id = 1, name = "Drama Show")),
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
