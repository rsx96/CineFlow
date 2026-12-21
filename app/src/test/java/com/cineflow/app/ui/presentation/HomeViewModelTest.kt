package com.cineflow.app.ui.presentation

import com.cineflow.app.data.tmdb.api.TmdbError
import com.cineflow.app.data.tmdb.api.TmdbResult
import com.cineflow.app.domain.model.Movie
import com.cineflow.app.domain.model.PaginatedResult
import com.cineflow.app.domain.model.TvShow
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class HomeViewModelTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private fun movie(id: Int) = Movie(id = id, title = "Movie $id")
    private fun show(id: Int) = TvShow(id = id, name = "Show $id")

    @Test
    fun `initial state is loading for all sections`() = runTest(mainDispatcherRule.dispatcher) {
        val repo = FakeTmdbRepository().apply {
            gateTrendingMovies = true
            trendingMoviesResult = TmdbResult.Success(PaginatedResult(1, listOf(movie(1)), 1, 1))
            popularMoviesResult = TmdbResult.Success(PaginatedResult(1, listOf(movie(2)), 1, 1))
            trendingTvResult = TmdbResult.Success(PaginatedResult(1, listOf(show(1)), 1, 1))
            popularTvResult = TmdbResult.Success(PaginatedResult(1, listOf(show(2)), 1, 1))
        }
        val vm = HomeViewModel(repo)
        val state = vm.uiState.value
        assertEquals(HomeSectionUiState.Loading, state.trendingMovies)
        assertEquals(HomeSectionUiState.Loading, state.popularMovies)
        assertEquals(HomeSectionUiState.Loading, state.trendingTv)
        assertEquals(HomeSectionUiState.Loading, state.popularTv)
        repo.trendingMoviesGate.complete(Unit)
        advanceUntilIdle()
    }

    @Test
    fun `successful home section loading`() = runTest(mainDispatcherRule.dispatcher) {
        val repo = FakeTmdbRepository().apply {
            trendingMoviesResult = TmdbResult.Success(PaginatedResult(1, listOf(movie(1)), 1, 1))
            popularMoviesResult = TmdbResult.Success(PaginatedResult(1, listOf(movie(2), movie(3)), 1, 2))
            trendingTvResult = TmdbResult.Success(PaginatedResult(1, listOf(show(10)), 1, 1))
            popularTvResult = TmdbResult.Success(PaginatedResult(1, listOf(show(20)), 1, 1))
        }
        val vm = HomeViewModel(repo)
        advanceUntilIdle()

        val state = vm.uiState.value
        assertEquals(HomeSectionUiState.Success(listOf(movie(1))), state.trendingMovies)
        assertEquals(HomeSectionUiState.Success(listOf(movie(2), movie(3))), state.popularMovies)
        assertEquals(HomeSectionUiState.Success(listOf(show(10))), state.trendingTv)
        assertEquals(HomeSectionUiState.Success(listOf(show(20))), state.popularTv)
    }

    @Test
    fun `independent home section failure and partial success`() = runTest(mainDispatcherRule.dispatcher) {
        val repo = FakeTmdbRepository().apply {
            trendingMoviesResult = TmdbResult.Success(PaginatedResult(1, listOf(movie(1)), 1, 1))
            popularMoviesResult = TmdbResult.Failure(TmdbError.Network())
            trendingTvResult = TmdbResult.Success(PaginatedResult(1, emptyList(), 0, 0))
            popularTvResult = TmdbResult.Failure(TmdbError.Http(500))
        }
        val vm = HomeViewModel(repo)
        advanceUntilIdle()

        val state = vm.uiState.value
        assertEquals(HomeSectionUiState.Success(listOf(movie(1))), state.trendingMovies)
        assertEquals(HomeSectionUiState.Error(PresentationError.Network), state.popularMovies)
        assertEquals(HomeSectionUiState.Empty, state.trendingTv)
        assertEquals(HomeSectionUiState.Error(PresentationError.Http(500)), state.popularTv)
    }

    @Test
    fun `missing configuration mapping is distinct`() = runTest(mainDispatcherRule.dispatcher) {
        val repo = FakeTmdbRepository().apply {
            trendingMoviesResult = TmdbResult.Failure(TmdbError.MissingConfiguration)
            popularMoviesResult = TmdbResult.Failure(TmdbError.RateLimited(42))
        }
        val vm = HomeViewModel(repo)
        advanceUntilIdle()

        assertEquals(
            HomeSectionUiState.Error(PresentationError.MissingConfiguration),
            vm.uiState.value.trendingMovies,
        )
        assertEquals(
            HomeSectionUiState.Error(PresentationError.RateLimited(42)),
            vm.uiState.value.popularMovies,
        )
    }

    @Test
    fun `retry reloads home sections`() = runTest(mainDispatcherRule.dispatcher) {
        val repo = FakeTmdbRepository().apply {
            trendingMoviesResult = TmdbResult.Failure(TmdbError.Network())
            popularMoviesResult = TmdbResult.Failure(TmdbError.Network())
            trendingTvResult = TmdbResult.Failure(TmdbError.Network())
            popularTvResult = TmdbResult.Failure(TmdbError.Network())
        }
        val vm = HomeViewModel(repo)
        advanceUntilIdle()
        assertEquals(1, repo.trendingMoviesCalls)

        repo.trendingMoviesResult = TmdbResult.Success(PaginatedResult(1, listOf(movie(9)), 1, 1))
        repo.popularMoviesResult = TmdbResult.Success(PaginatedResult(1, listOf(movie(8)), 1, 1))
        repo.trendingTvResult = TmdbResult.Success(PaginatedResult(1, listOf(show(7)), 1, 1))
        repo.popularTvResult = TmdbResult.Success(PaginatedResult(1, listOf(show(6)), 1, 1))

        vm.retry()
        advanceUntilIdle()

        assertEquals(2, repo.trendingMoviesCalls)
        assertEquals(HomeSectionUiState.Success(listOf(movie(9))), vm.uiState.value.trendingMovies)
        assertTrue(vm.uiState.value.popularMovies is HomeSectionUiState.Success)
    }

    @Test
    fun `refresh prevents duplicate concurrent load`() = runTest(mainDispatcherRule.dispatcher) {
        val repo = FakeTmdbRepository().apply {
            gateTrendingMovies = true
            trendingMoviesResult = TmdbResult.Success(PaginatedResult(1, listOf(movie(1)), 1, 1))
        }
        val vm = HomeViewModel(repo)
        // init triggered first refresh; let child coroutines start and hit the gate
        testScheduler.runCurrent()
        vm.refresh()
        vm.refresh()
        assertEquals(1, repo.trendingMoviesCalls)
        repo.trendingMoviesGate.complete(Unit)
        advanceUntilIdle()
        assertEquals(1, repo.trendingMoviesCalls)
    }
}
