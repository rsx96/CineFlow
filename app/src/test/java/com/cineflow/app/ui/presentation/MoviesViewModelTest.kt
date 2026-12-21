package com.cineflow.app.ui.presentation

import com.cineflow.app.data.tmdb.api.TmdbError
import com.cineflow.app.data.tmdb.api.TmdbResult
import com.cineflow.app.domain.model.Genre
import com.cineflow.app.domain.model.Movie
import com.cineflow.app.domain.model.PaginatedResult
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class MoviesViewModelTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private fun movie(id: Int) = Movie(id = id, title = "Movie $id")

    @Test
    fun `initial state loads genres and first page`() = runTest(mainDispatcherRule.dispatcher) {
        val repo = FakeTmdbRepository().apply {
            movieGenresResult = TmdbResult.Success(listOf(Genre(28, "Action")))
            discoverMoviesHandler = { page, genreId ->
                assertEquals(1, page)
                assertNull(genreId)
                TmdbResult.Success(PaginatedResult(1, listOf(movie(1)), 2, 20))
            }
        }
        val vm = MoviesViewModel(repo)
        advanceUntilIdle()

        val state = vm.uiState.value
        assertEquals(listOf(Genre(28, "Action")), state.genres)
        assertEquals(listOf(movie(1)), state.items)
        assertEquals(1, state.currentPage)
        assertEquals(2, state.totalPages)
        assertFalse(state.isInitialLoading)
        assertFalse(state.isEmpty)
        assertNull(state.error)
    }

    @Test
    fun `empty results produce empty state`() = runTest(mainDispatcherRule.dispatcher) {
        val repo = FakeTmdbRepository().apply {
            discoverMoviesHandler = { _, _ -> TmdbResult.Success(PaginatedResult(1, emptyList(), 1, 0)) }
        }
        val vm = MoviesViewModel(repo)
        advanceUntilIdle()

        assertTrue(vm.uiState.value.isEmpty)
        assertTrue(vm.uiState.value.items.isEmpty())
        assertNull(vm.uiState.value.error)
    }

    @Test
    fun `missing configuration maps to presentation error not empty state`() = runTest(mainDispatcherRule.dispatcher) {
        val repo = FakeTmdbRepository().apply {
            discoverMoviesHandler = { _, _ -> TmdbResult.Failure(TmdbError.MissingConfiguration) }
        }
        val vm = MoviesViewModel(repo)
        advanceUntilIdle()

        assertEquals(PresentationError.MissingConfiguration, vm.uiState.value.error)
        assertFalse(vm.uiState.value.isEmpty)
    }

    @Test
    fun `retry reloads content`() = runTest(mainDispatcherRule.dispatcher) {
        val repo = FakeTmdbRepository().apply {
            discoverMoviesHandler = { _, _ -> TmdbResult.Failure(TmdbError.Network()) }
        }
        val vm = MoviesViewModel(repo)
        advanceUntilIdle()
        assertEquals(PresentationError.Network, vm.uiState.value.error)
        assertEquals(1, repo.discoverMoviesCalls.size)

        repo.discoverMoviesHandler = { _, _ -> TmdbResult.Success(PaginatedResult(1, listOf(movie(2)), 1, 1)) }
        vm.retry()
        advanceUntilIdle()

        assertEquals(2, repo.discoverMoviesCalls.size)
        assertNull(vm.uiState.value.error)
        assertEquals(listOf(movie(2)), vm.uiState.value.items)
    }

    @Test
    fun `genre selection changes filter and ignores stale previous response`() = runTest(mainDispatcherRule.dispatcher) {
        val firstRequest = CompletableDeferred<TmdbResult<PaginatedResult<Movie>>>()
        val repo = FakeTmdbRepository().apply {
            discoverMoviesHandler = handler@{ page, genreId ->
                when {
                    page == 1 && genreId == null -> TmdbResult.Success(PaginatedResult(1, listOf(movie(1)), 3, 30))
                    page == 1 && genreId == 28 -> firstRequest.await()
                    page == 1 && genreId == 35 -> TmdbResult.Success(PaginatedResult(1, listOf(movie(99)), 1, 1))
                    else -> TmdbResult.Success(PaginatedResult(page, emptyList(), 1, 0))
                }
            }
        }
        val vm = MoviesViewModel(repo)
        advanceUntilIdle()
        assertEquals(listOf(movie(1)), vm.uiState.value.items)

        vm.selectGenre(28) // starts slow request for genre 28
        vm.selectGenre(35) // newer request should win
        advanceUntilIdle()
        assertEquals(35, vm.uiState.value.selectedGenreId)
        assertEquals(listOf(movie(99)), vm.uiState.value.items)

        // complete stale genre 28 response; state must remain genre 35 result
        firstRequest.complete(TmdbResult.Success(PaginatedResult(1, listOf(movie(28)), 1, 1)))
        advanceUntilIdle()
        assertEquals(35, vm.uiState.value.selectedGenreId)
        assertEquals(listOf(movie(99)), vm.uiState.value.items)
    }

    @Test
    fun `pagination loads next page and prevents duplicate load more`() = runTest(mainDispatcherRule.dispatcher) {
        val page2Gate = CompletableDeferred<TmdbResult<PaginatedResult<Movie>>>()
        val repo = FakeTmdbRepository().apply {
            discoverMoviesHandler = { page, _ ->
                when (page) {
                    1 -> TmdbResult.Success(PaginatedResult(1, listOf(movie(1)), 3, 30))
                    2 -> page2Gate.await()
                    else -> TmdbResult.Success(PaginatedResult(page, listOf(movie(page)), 3, 30))
                }
            }
        }
        val vm = MoviesViewModel(repo)
        advanceUntilIdle()

        vm.loadNextPage()
        testScheduler.runCurrent() // start page 2 request and hit gate
        vm.loadNextPage() // duplicate while page 2 in flight
        assertEquals(1, repo.discoverMoviesCalls.count { it.first == 2 })

        page2Gate.complete(TmdbResult.Success(PaginatedResult(2, listOf(movie(2)), 3, 30)))
        advanceUntilIdle()

        assertEquals(listOf(movie(1), movie(2)), vm.uiState.value.items)
        assertEquals(2, vm.uiState.value.currentPage)
        assertFalse(vm.uiState.value.isLoadingMore)
        assertNull(vm.uiState.value.appendError)
    }

    @Test
    fun `append failure preserves previously loaded results`() = runTest(mainDispatcherRule.dispatcher) {
        val repo = FakeTmdbRepository().apply {
            discoverMoviesHandler = { page, _ ->
                when (page) {
                    1 -> TmdbResult.Success(PaginatedResult(1, listOf(movie(1)), 2, 20))
                    2 -> TmdbResult.Failure(TmdbError.Network())
                    else -> TmdbResult.Failure(TmdbError.NotFound)
                }
            }
        }
        val vm = MoviesViewModel(repo)
        advanceUntilIdle()

        vm.loadNextPage()
        advanceUntilIdle()

        val state = vm.uiState.value
        assertEquals(listOf(movie(1)), state.items)
        assertEquals(1, state.currentPage)
        assertFalse(state.isLoadingMore)
        assertEquals(PresentationError.Network, state.appendError)
        assertNull(state.error)

        // retry append
        repo.discoverMoviesHandler = { page, _ ->
            when (page) {
                1 -> TmdbResult.Success(PaginatedResult(1, listOf(movie(1)), 2, 20))
                2 -> TmdbResult.Success(PaginatedResult(2, listOf(movie(2)), 2, 20))
                else -> TmdbResult.Success(PaginatedResult(page, emptyList(), 2, 20))
            }
        }
        vm.retryAppend()
        advanceUntilIdle()
        assertEquals(listOf(movie(1), movie(2)), vm.uiState.value.items)
        assertNull(vm.uiState.value.appendError)
    }

    @Test
    fun `genre failure keeps catalogue usable and is recoverable via retry`() = runTest(mainDispatcherRule.dispatcher) {
        val repo = FakeTmdbRepository().apply {
            movieGenresResult = TmdbResult.Failure(TmdbError.Network())
            discoverMoviesHandler = { page, _ ->
                TmdbResult.Success(PaginatedResult(page, listOf(movie(page)), 2, 20))
            }
        }
        val vm = MoviesViewModel(repo)
        advanceUntilIdle()

        // Content loaded despite genre failure; no full-screen error replaces it.
        val state = vm.uiState.value
        assertEquals(listOf(movie(1)), state.items)
        assertNull(state.error)
        assertEquals(PresentationError.Network, state.genreError)
        assertTrue(state.genres.isEmpty())

        // Catalogue and pagination remain usable without genre filters.
        vm.loadNextPage()
        advanceUntilIdle()
        assertEquals(listOf(movie(1), movie(2)), vm.uiState.value.items)
        assertNull(vm.uiState.value.appendError)

        // The existing retry path clears the notice and restores genres.
        repo.movieGenresResult = TmdbResult.Success(listOf(Genre(28, "Action")))
        vm.retry()
        advanceUntilIdle()
        assertEquals(listOf(Genre(28, "Action")), vm.uiState.value.genres)
        assertNull(vm.uiState.value.genreError)
    }
}
