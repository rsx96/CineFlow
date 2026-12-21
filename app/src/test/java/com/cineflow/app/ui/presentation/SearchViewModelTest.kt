package com.cineflow.app.ui.presentation

import com.cineflow.app.data.tmdb.api.TmdbError
import com.cineflow.app.data.tmdb.api.TmdbResult
import com.cineflow.app.domain.model.Movie
import com.cineflow.app.domain.model.PaginatedResult
import com.cineflow.app.domain.model.TvShow
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SearchViewModelTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private fun movie(id: Int) = Movie(id = id, title = "Movie $id")
    private fun show(id: Int) = TvShow(id = id, name = "Show $id")

    @Test
    fun `initial state is empty and makes no request`() = runTest(mainDispatcherRule.dispatcher) {
        val repo = FakeTmdbRepository()
        val vm = SearchViewModel(repo)
        advanceUntilIdle()

        val state = vm.uiState.value
        assertEquals("", state.query)
        assertEquals(SearchCategory.Movies, state.category)
        assertTrue(state.movieResults.isEmpty())
        assertTrue(state.tvResults.isEmpty())
        assertFalse(state.isLoading)
        assertFalse(state.hasSearched)
        assertFalse(state.isEmpty)
        assertNull(state.error)
        assertTrue(repo.searchMovieCalls.isEmpty())
        assertTrue(repo.searchTvCalls.isEmpty())
    }

    @Test
    fun `query update is reflected before debounce elapses`() = runTest(mainDispatcherRule.dispatcher) {
        val repo = FakeTmdbRepository()
        val vm = SearchViewModel(repo)

        vm.onQueryChange("batman")
        assertEquals("batman", vm.uiState.value.query)
        assertTrue(repo.searchMovieCalls.isEmpty())

        advanceTimeBy(SEARCH_DEBOUNCE_MS - 1L)
        assertTrue(repo.searchMovieCalls.isEmpty())
    }

    @Test
    fun `blank and whitespace queries never reach repository`() = runTest(mainDispatcherRule.dispatcher) {
        val repo = FakeTmdbRepository()
        val vm = SearchViewModel(repo)

        vm.onQueryChange("   ")
        advanceUntilIdle()

        assertTrue(repo.searchMovieCalls.isEmpty())
        assertTrue(repo.searchTvCalls.isEmpty())
        assertTrue(vm.uiState.value.movieResults.isEmpty())
        assertFalse(vm.uiState.value.isLoading)
        assertFalse(vm.uiState.value.hasSearched)
        assertNull(vm.uiState.value.error)
    }

    @Test
    fun `movie search success populates results and pagination metadata`() = runTest(mainDispatcherRule.dispatcher) {
        val repo = FakeTmdbRepository().apply {
            searchMoviesHandler = { _, _ ->
                TmdbResult.Success(PaginatedResult(1, listOf(movie(1), movie(2)), 4, 40))
            }
        }
        val vm = SearchViewModel(repo)

        vm.onQueryChange("batman")
        advanceUntilIdle()

        val state = vm.uiState.value
        assertEquals(listOf(movie(1), movie(2)), state.movieResults)
        assertEquals(1, state.movieCurrentPage)
        assertEquals(4, state.movieTotalPages)
        assertTrue(state.hasSearched)
        assertFalse(state.isEmpty)
        assertFalse(state.isLoading)
        assertNull(state.error)
        assertEquals(listOf("batman" to 1), repo.searchMovieCalls)
        assertTrue(repo.searchTvCalls.isEmpty())
    }

    @Test
    fun `tv search success populates tv results only`() = runTest(mainDispatcherRule.dispatcher) {
        val repo = FakeTmdbRepository().apply {
            searchTvHandler = { _, _ ->
                TmdbResult.Success(PaginatedResult(1, listOf(show(7)), 2, 12))
            }
        }
        val vm = SearchViewModel(repo)

        vm.selectCategory(SearchCategory.TvShows)
        vm.onQueryChange("show")
        advanceUntilIdle()

        val state = vm.uiState.value
        assertEquals(SearchCategory.TvShows, state.category)
        assertEquals(listOf(show(7)), state.tvResults)
        assertTrue(state.movieResults.isEmpty())
        assertEquals(2, state.tvTotalPages)
        assertTrue(state.hasSearched)
        assertFalse(state.isLoading)
        assertEquals(listOf("show" to 1), repo.searchTvCalls)
        assertTrue(repo.searchMovieCalls.isEmpty())
    }

    @Test
    fun `successful empty response produces no-results state`() = runTest(mainDispatcherRule.dispatcher) {
        val repo = FakeTmdbRepository().apply {
            searchMoviesHandler = { _, _ -> TmdbResult.Success(PaginatedResult(1, emptyList(), 0, 0)) }
        }
        val vm = SearchViewModel(repo)

        vm.onQueryChange("nothing")
        advanceUntilIdle()

        assertTrue(vm.uiState.value.isEmpty)
        assertTrue(vm.uiState.value.hasSearched)
        assertFalse(vm.uiState.value.isLoading)
        assertNull(vm.uiState.value.error)
    }

    @Test
    fun `failure preserves repository error semantics`() = runTest(mainDispatcherRule.dispatcher) {
        val repo = FakeTmdbRepository().apply {
            searchMoviesHandler = { _, _ -> TmdbResult.Failure(TmdbError.Network("offline")) }
        }
        val vm = SearchViewModel(repo)

        vm.onQueryChange("batman")
        advanceUntilIdle()

        assertEquals(PresentationError.Network, vm.uiState.value.error)
        assertTrue(vm.uiState.value.movieResults.isEmpty())
        assertFalse(vm.uiState.value.isLoading)
        assertFalse(vm.uiState.value.isEmpty)
    }

    @Test
    fun `debounce cancels obsolete queries`() = runTest(mainDispatcherRule.dispatcher) {
        val repo = FakeTmdbRepository().apply {
            searchMoviesHandler = { query, _ ->
                TmdbResult.Success(PaginatedResult(1, listOf(movie(query.length)), 1, 1))
            }
        }
        val vm = SearchViewModel(repo)

        vm.onQueryChange("a")
        advanceTimeBy(100L)
        vm.onQueryChange("batman")
        advanceUntilIdle()

        assertEquals(listOf("batman" to 1), repo.searchMovieCalls)
        assertEquals(listOf(movie(6)), vm.uiState.value.movieResults)
    }

    @Test
    fun `obsolete in-flight search does not replace newer results`() = runTest(mainDispatcherRule.dispatcher) {
        val firstGate = CompletableDeferred<TmdbResult<PaginatedResult<Movie>>>()
        val repo = FakeTmdbRepository().apply {
            searchMoviesHandler = { query, _ ->
                if (query == "first") {
                    firstGate.await()
                } else {
                    TmdbResult.Success(PaginatedResult(1, listOf(movie(2)), 1, 1))
                }
            }
        }
        val vm = SearchViewModel(repo)

        vm.onQueryChange("first")
        advanceTimeBy(SEARCH_DEBOUNCE_MS)
        runCurrent()
        vm.onQueryChange("second")
        advanceUntilIdle()

        assertEquals(listOf(movie(2)), vm.uiState.value.movieResults)
        firstGate.cancel()
    }

    @Test
    fun `cancellation ignoring repository cannot publish stale response`() = runTest(mainDispatcherRule.dispatcher) {
        val firstGate = CompletableDeferred<TmdbResult<PaginatedResult<Movie>>>()
        val repo = FakeTmdbRepository().apply {
            searchMoviesHandler = { query, _ ->
                if (query == "old") {
                    withContext(NonCancellable) { firstGate.await() }
                } else {
                    TmdbResult.Success(PaginatedResult(1, listOf(movie(2)), 1, 1))
                }
            }
        }
        val vm = SearchViewModel(repo)

        vm.onQueryChange("old")
        advanceTimeBy(SEARCH_DEBOUNCE_MS)
        runCurrent()
        vm.onQueryChange("new")
        advanceUntilIdle()

        firstGate.complete(TmdbResult.Success(PaginatedResult(1, listOf(movie(1)), 1, 1)))
        advanceUntilIdle()

        assertEquals(listOf(movie(2)), vm.uiState.value.movieResults)
        assertEquals("new", vm.uiState.value.query)
    }

    @Test
    fun `category switch is preserved and searches the new category`() = runTest(mainDispatcherRule.dispatcher) {
        val repo = FakeTmdbRepository().apply {
            searchMoviesHandler = { _, _ -> TmdbResult.Success(PaginatedResult(1, listOf(movie(1)), 1, 1)) }
            searchTvHandler = { _, _ -> TmdbResult.Success(PaginatedResult(1, listOf(show(2)), 1, 1)) }
        }
        val vm = SearchViewModel(repo)

        vm.onQueryChange("query")
        advanceUntilIdle()
        assertEquals(SearchCategory.Movies, vm.uiState.value.category)

        vm.selectCategory(SearchCategory.TvShows)
        advanceUntilIdle()
        assertEquals(SearchCategory.TvShows, vm.uiState.value.category)
        assertEquals(listOf(show(2)), vm.uiState.value.tvResults)
        assertTrue(vm.uiState.value.movieResults.isEmpty())

        vm.selectCategory(SearchCategory.TvShows) // same category is a no-op
        assertEquals(listOf("query" to 1), repo.searchTvCalls)
    }

    @Test
    fun `query change clears obsolete results before new results arrive`() = runTest(mainDispatcherRule.dispatcher) {
        val gate = CompletableDeferred<TmdbResult<PaginatedResult<Movie>>>()
        var call = 0
        val repo = FakeTmdbRepository().apply {
            searchMoviesHandler = { query, _ ->
                call++
                if (call == 1) {
                    TmdbResult.Success(PaginatedResult(1, listOf(movie(1)), 1, 1))
                } else {
                    assertEquals("second", query)
                    gate.await()
                }
            }
        }
        val vm = SearchViewModel(repo)

        vm.onQueryChange("first")
        advanceUntilIdle()
        assertEquals(listOf(movie(1)), vm.uiState.value.movieResults)

        vm.onQueryChange("second")
        advanceTimeBy(SEARCH_DEBOUNCE_MS)
        runCurrent()
        assertTrue(vm.uiState.value.movieResults.isEmpty())
        assertFalse(vm.uiState.value.hasSearched)

        gate.complete(TmdbResult.Success(PaginatedResult(1, listOf(movie(2)), 1, 1)))
        advanceUntilIdle()
        assertEquals(listOf(movie(2)), vm.uiState.value.movieResults)
    }

    @Test
    fun `CancellationException is not converted to a displayed error`() = runTest(mainDispatcherRule.dispatcher) {
        val repo = FakeTmdbRepository().apply {
            searchMoviesHandler = { _, _ -> throw CancellationException("cancelled") }
        }
        val vm = SearchViewModel(repo)

        vm.onQueryChange("batman")
        advanceUntilIdle()

        assertNull(vm.uiState.value.error)
        assertTrue(vm.uiState.value.movieResults.isEmpty())
        assertFalse(vm.uiState.value.isLoading)
    }
}
