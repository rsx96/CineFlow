package com.cineflow.app.ui.search

import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.hasImeAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.cineflow.app.domain.model.Movie
import com.cineflow.app.domain.model.TvShow
import com.cineflow.app.ui.presentation.PresentationError
import com.cineflow.app.ui.presentation.SearchCategory
import com.cineflow.app.ui.presentation.SearchUiState
import com.cineflow.app.ui.theme.CineFlowTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SearchScreenUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun render(
        state: SearchUiState,
        onQueryChange: (String) -> Unit = {},
        onSelectCategory: (SearchCategory) -> Unit = {},
        onRetry: () -> Unit = {},
        onMovieClick: (Int) -> Unit = {},
        onTvClick: (Int) -> Unit = {},
    ) {
        composeRule.setContent {
            CineFlowTheme {
                SearchContent(
                    uiState = state,
                    onQueryChange = onQueryChange,
                    onSelectCategory = onSelectCategory,
                    onRetry = onRetry,
                    onMovieClick = onMovieClick,
                    onTvClick = onTvClick,
                )
            }
        }
        composeRule.waitForIdle()
    }

    @Test
    fun preSearch_blankQuery_showsSearchAffordanceAndPreSearchState() {
        render(SearchUiState())

        composeRule.onNodeWithText("Search").assertIsDisplayed()
        composeRule.onNodeWithText("Find movies and TV shows by title.").assertIsDisplayed()
        composeRule.onNodeWithText("Search by title").assertIsDisplayed()
        composeRule.onNodeWithText("Search movies and TV shows").assertIsDisplayed()
        composeRule.onNodeWithText("Enter a title above to see results.").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Clear search text").assertDoesNotExist()
        // Leading search icon is decorative; title text exists but no redundant "Search" content description node.
        composeRule.onNodeWithContentDescription("Search").assertDoesNotExist()
    }

    @Test
    fun queryEntry_andClearAction_exposeExpectedSemanticsAndCallbacks() {
        val queries = mutableListOf<String>()
        render(
            state = SearchUiState(query = "batman"),
            onQueryChange = { queries += it },
        )

        composeRule.onNode(hasSetTextAction()).performTextInput(" returns")
        assertTrue(queries.isNotEmpty())

        composeRule.onNodeWithContentDescription("Clear search text")
            .assertIsDisplayed()
            .assertHeightIsAtLeast(48.dp)
            .assertWidthIsAtLeast(48.dp)
            .performClick()

        assertTrue(queries.contains(""))
    }

    @Test
    fun searchField_exposesImeSearchAction() {
        render(SearchUiState(query = "batman"))

        composeRule.onNode(hasSetTextAction() and hasImeAction(ImeAction.Search))
            .assertIsDisplayed()
            .performImeAction()
    }

    @Test
    fun loadingState_showsLoadingContent() {
        render(SearchUiState(query = "batman", isLoading = true, hasSearched = false))

        composeRule.onNodeWithText("Loading").assertIsDisplayed()
        composeRule.onNodeWithText("Search movies and TV shows").assertIsNotDisplayed()
    }

    @Test
    fun noResultsState_showsCompletedEmptySearchContent() {
        render(
            SearchUiState(
                query = "zzzz",
                hasSearched = true,
                isLoading = false,
                movieResults = emptyList(),
                tvResults = emptyList(),
                error = null,
            ),
        )

        composeRule.onNodeWithText("No results found").assertIsDisplayed()
        composeRule.onNodeWithText("Try another title or switch categories.").assertIsDisplayed()
    }

    @Test
    fun errorState_showsRetryAndInvokesCallbackWhenRetryable() {
        var retries = 0
        render(
            state = SearchUiState(
                query = "batman",
                hasSearched = true,
                error = PresentationError.Network,
            ),
            onRetry = { retries++ },
        )

        composeRule.onNodeWithText("Something went wrong").assertIsDisplayed()
        composeRule.onNodeWithText("Check your connection and try again.").assertIsDisplayed()
        composeRule.onNodeWithText("Retry").assertIsDisplayed().performClick()
        assertEquals(1, retries)
    }

    @Test
    fun errorState_hidesRetryWhenNotRetryable() {
        render(
            SearchUiState(
                query = "batman",
                hasSearched = true,
                error = PresentationError.MissingConfiguration,
            ),
        )

        composeRule.onNodeWithText("TMDB configuration required").assertIsDisplayed()
        composeRule.onNodeWithText("Add a TMDB read access token to search.").assertIsDisplayed()
        composeRule.onNodeWithText("Retry").assertDoesNotExist()
    }

    @Test
    fun movieResults_renderAndInvokeMovieCallback() {
        val clicked = mutableListOf<Int>()
        render(
            state = SearchUiState(
                query = "batman",
                hasSearched = true,
                category = SearchCategory.Movies,
                movieResults = listOf(Movie(id = 7, title = "Batman")),
            ),
            onMovieClick = { clicked += it },
        )

        composeRule.onNodeWithText("Batman").assertIsDisplayed().performClick()
        assertEquals(listOf(7), clicked)
    }

    @Test
    fun tvResults_renderInTvCategoryAndInvokeCallback() {
        val selectedCategories = mutableListOf<SearchCategory>()
        val clicked = mutableListOf<Int>()
        render(
            state = SearchUiState(
                query = "dark",
                hasSearched = true,
                category = SearchCategory.TvShows,
                tvResults = listOf(TvShow(id = 9, name = "Dark")),
            ),
            onSelectCategory = { selectedCategories += it },
            onTvClick = { clicked += it },
        )

        composeRule.onNodeWithText("TV Shows").assertIsDisplayed().performClick()
        composeRule.onNodeWithText("Dark").assertIsDisplayed().performClick()
        assertEquals(listOf(SearchCategory.TvShows), selectedCategories)
        assertEquals(listOf(9), clicked)
    }

    @Test
    fun categoryChips_exposeSelectedSemantics() {
        render(SearchUiState(category = SearchCategory.Movies))

        composeRule.onNodeWithText("Movies").assertIsDisplayed().assert(
            androidx.compose.ui.test.hasClickAction()
        )
        composeRule.onNodeWithText("Movies").assert(
            androidx.compose.ui.test.isSelected()
        )
        composeRule.onNodeWithText("TV Shows").assert(
            androidx.compose.ui.test.isNotSelected()
        )
    }
}
