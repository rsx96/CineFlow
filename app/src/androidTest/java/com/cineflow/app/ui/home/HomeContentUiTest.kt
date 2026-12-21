package com.cineflow.app.ui.home

import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.cineflow.app.domain.model.Movie
import com.cineflow.app.domain.model.TvShow
import com.cineflow.app.ui.presentation.HomeSectionUiState
import com.cineflow.app.ui.presentation.HomeUiState
import com.cineflow.app.ui.presentation.PresentationError
import com.cineflow.app.ui.theme.CineFlowTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class HomeContentUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun movie(id: Int, title: String = "Movie $id") = Movie(id = id, title = title)
    private fun show(id: Int, name: String = "Show $id") = TvShow(id = id, name = name)

    private fun render(
        state: HomeUiState,
        onRetry: () -> Unit = {},
        onMovieClick: (Int) -> Unit = {},
        onTvClick: ((Int) -> Unit)? = {},
    ) {
        composeRule.setContent {
            CineFlowTheme {
                HomeContent(
                    uiState = state,
                    onRetry = onRetry,
                    onMovieClick = onMovieClick,
                    onTvClick = onTvClick,
                )
            }
        }
        composeRule.waitForIdle()
    }

    @Test
    fun loadingSections_showLoadingState() {
        render(HomeUiState())

        composeRule.onAllNodesWithText("Loading").assertCountEquals(4)
    }

    @Test
    fun successSections_showHeroItemsAndCallbacks() {
        val movieClicks = mutableListOf<Int>()
        val tvClicks = mutableListOf<Int>()
        render(
            state = HomeUiState(
                trendingMovies = HomeSectionUiState.Success(listOf(movie(1, "Trending Movie"))),
                popularMovies = HomeSectionUiState.Success(listOf(movie(2, "Popular Movie"))),
                trendingTv = HomeSectionUiState.Success(listOf(show(10, "Trending TV"))),
                popularTv = HomeSectionUiState.Success(listOf(show(20, "Popular TV"))),
            ),
            onMovieClick = { movieClicks += it },
            onTvClick = { tvClicks += it },
        )

        composeRule.onNodeWithText("Trending Movies").assertIsDisplayed()
        composeRule.onNodeWithText("Popular Movies").assertIsDisplayed()
        composeRule.onNodeWithText("Trending TV").assertIsDisplayed()
        composeRule.onNodeWithText("Popular TV").assertIsDisplayed()

        composeRule.onNodeWithText("Trending Movie").performClick()
        composeRule.onNodeWithText("Popular TV").performClick()

        assertEquals(listOf(1), movieClicks)
        assertEquals(listOf(20), tvClicks)
    }

    @Test
    fun errorSection_showsRetryAndPreservesOtherSections() {
        var retries = 0
        render(
            state = HomeUiState(
                trendingMovies = HomeSectionUiState.Success(listOf(movie(1, "Trending Movie"))),
                popularMovies = HomeSectionUiState.Error(PresentationError.Network),
                trendingTv = HomeSectionUiState.Empty,
                popularTv = HomeSectionUiState.Success(listOf(show(20, "Popular TV"))),
            ),
            onRetry = { retries++ },
        )

        composeRule.onNodeWithText("Trending Movie").assertIsDisplayed()
        composeRule.onNodeWithText("Popular TV").assertIsDisplayed()
        composeRule.onNodeWithText("No titles available right now.").assertIsDisplayed()
        composeRule.onNodeWithText("Retry").assertIsDisplayed().performClick()
        assertEquals(1, retries)
    }

    @Test
    fun emptySection_showsEmptyMessage() {
        render(
            state = HomeUiState(
                trendingMovies = HomeSectionUiState.Empty,
                popularMovies = HomeSectionUiState.Empty,
                trendingTv = HomeSectionUiState.Empty,
                popularTv = HomeSectionUiState.Empty,
            ),
        )

        composeRule.onAllNodesWithText("No titles available right now.").assertCountEquals(4)
    }

    @Test
    fun tvClicks_areNullSafeWhenCallbackMissing() {
        render(
            state = HomeUiState(
                trendingTv = HomeSectionUiState.Success(listOf(show(10, "Trending TV"))),
                popularTv = HomeSectionUiState.Success(listOf(show(20, "Popular TV"))),
                trendingMovies = HomeSectionUiState.Empty,
                popularMovies = HomeSectionUiState.Empty,
            ),
            onTvClick = null,
        )

        composeRule.onNodeWithText("Trending TV").assertIsDisplayed().performClick()
        composeRule.onNodeWithText("Popular TV").assertIsDisplayed()
    }
}
