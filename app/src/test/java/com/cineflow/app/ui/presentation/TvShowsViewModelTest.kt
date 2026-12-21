package com.cineflow.app.ui.presentation

import com.cineflow.app.data.tmdb.api.TmdbError
import com.cineflow.app.data.tmdb.api.TmdbResult
import com.cineflow.app.domain.model.Genre
import com.cineflow.app.domain.model.PaginatedResult
import com.cineflow.app.domain.model.TvShow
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
class TvShowsViewModelTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private fun show(id: Int) = TvShow(id = id, name = "Show $id")

    @Test
    fun `initial state loads genres and first page`() = runTest(mainDispatcherRule.dispatcher) {
        val repo = FakeTmdbRepository().apply {
            tvGenresResult = TmdbResult.Success(listOf(Genre(18, "Drama")))
            discoverTvHandler = { page, genreId ->
                assertEquals(1, page)
                assertNull(genreId)
                TmdbResult.Success(PaginatedResult(1, listOf(show(1)), 2, 20))
            }
        }
        val vm = TvShowsViewModel(repo)
        advanceUntilIdle()

        val state = vm.uiState.value
        assertEquals(listOf(Genre(18, "Drama")), state.genres)
        assertEquals(listOf(show(1)), state.items)
        assertEquals(1, state.currentPage)
        assertEquals(2, state.totalPages)
        assertFalse(state.isInitialLoading)
        assertNull(state.error)
    }

    @Test
    fun `genre selection and stale request handling`() = runTest(mainDispatcherRule.dispatcher) {
        val firstRequest = CompletableDeferred<TmdbResult<PaginatedResult<TvShow>>>()
        val repo = FakeTmdbRepository().apply {
            discoverTvHandler = handler@{ page, genreId ->
                when {
                    page == 1 && genreId == null -> TmdbResult.Success(PaginatedResult(1, listOf(show(1)), 3, 30))
                    page == 1 && genreId == 18 -> firstRequest.await()
                    page == 1 && genreId == 35 -> TmdbResult.Success(PaginatedResult(1, listOf(show(99)), 1, 1))
                    else -> TmdbResult.Success(PaginatedResult(page, emptyList(), 1, 0))
                }
            }
        }
        val vm = TvShowsViewModel(repo)
        advanceUntilIdle()

        vm.selectGenre(18)
        vm.selectGenre(35)
        advanceUntilIdle()
        assertEquals(listOf(show(99)), vm.uiState.value.items)

        firstRequest.complete(TmdbResult.Success(PaginatedResult(1, listOf(show(18)), 1, 1)))
        advanceUntilIdle()
        assertEquals(35, vm.uiState.value.selectedGenreId)
        assertEquals(listOf(show(99)), vm.uiState.value.items)
    }

    @Test
    fun `pagination duplicate load more prevention and append failure preserves results`() = runTest(mainDispatcherRule.dispatcher) {
        val page2Gate = CompletableDeferred<TmdbResult<PaginatedResult<TvShow>>>()
        val repo = FakeTmdbRepository().apply {
            discoverTvHandler = { page, _ ->
                when (page) {
                    1 -> TmdbResult.Success(PaginatedResult(1, listOf(show(1)), 3, 30))
                    2 -> page2Gate.await()
                    3 -> TmdbResult.Failure(TmdbError.RateLimited(10))
                    else -> TmdbResult.Success(PaginatedResult(page, listOf(show(page)), 3, 30))
                }
            }
        }
        val vm = TvShowsViewModel(repo)
        advanceUntilIdle()

        vm.loadNextPage()
        testScheduler.runCurrent() // start page 2 request and hit gate
        vm.loadNextPage()
        assertEquals(1, repo.discoverTvCalls.count { it.first == 2 })
        page2Gate.complete(TmdbResult.Success(PaginatedResult(2, listOf(show(2)), 3, 30)))
        advanceUntilIdle()
        assertEquals(listOf(show(1), show(2)), vm.uiState.value.items)

        vm.loadNextPage()
        advanceUntilIdle()
        assertEquals(listOf(show(1), show(2)), vm.uiState.value.items)
        assertEquals(PresentationError.RateLimited(10), vm.uiState.value.appendError)
        assertFalse(vm.uiState.value.isLoadingMore)
    }

    @Test
    fun `retry and missing configuration mapping`() = runTest(mainDispatcherRule.dispatcher) {
        val repo = FakeTmdbRepository().apply {
            discoverTvHandler = { _, _ -> TmdbResult.Failure(TmdbError.MissingConfiguration) }
        }
        val vm = TvShowsViewModel(repo)
        advanceUntilIdle()
        assertEquals(PresentationError.MissingConfiguration, vm.uiState.value.error)

        repo.discoverTvHandler = { _, _ -> TmdbResult.Success(PaginatedResult(1, listOf(show(5)), 1, 1)) }
        vm.retry()
        advanceUntilIdle()
        assertNull(vm.uiState.value.error)
        assertEquals(listOf(show(5)), vm.uiState.value.items)
    }

    @Test
    fun `genre failure keeps catalogue usable and is recoverable via retry`() = runTest(mainDispatcherRule.dispatcher) {
        val repo = FakeTmdbRepository().apply {
            tvGenresResult = TmdbResult.Failure(TmdbError.Network())
            discoverTvHandler = { page, _ ->
                TmdbResult.Success(PaginatedResult(page, listOf(show(page)), 2, 20))
            }
        }
        val vm = TvShowsViewModel(repo)
        advanceUntilIdle()

        val state = vm.uiState.value
        assertEquals(listOf(show(1)), state.items)
        assertNull(state.error)
        assertEquals(PresentationError.Network, state.genreError)
        assertTrue(state.genres.isEmpty())

        vm.loadNextPage()
        advanceUntilIdle()
        assertEquals(listOf(show(1), show(2)), vm.uiState.value.items)
        assertNull(vm.uiState.value.appendError)

        repo.tvGenresResult = TmdbResult.Success(listOf(Genre(18, "Drama")))
        vm.retry()
        advanceUntilIdle()
        assertEquals(listOf(Genre(18, "Drama")), vm.uiState.value.genres)
        assertNull(vm.uiState.value.genreError)
    }
}
