package com.cineflow.app.ui.presentation

import com.cineflow.app.data.tmdb.api.TmdbError
import com.cineflow.app.data.tmdb.api.TmdbResult
import com.cineflow.app.domain.model.MovieDetails
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class MovieDetailsViewModelTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private fun details(id: Int, title: String = "Movie $id"): MovieDetails = MovieDetails(
        id = id,
        title = title,
        overview = "Overview $id",
    )

    @Test
    fun `valid movie id loads details successfully`() = runTest(mainDispatcherRule.dispatcher) {
        val repo = FakeTmdbRepository().apply {
            movieDetailsHandler = { movieId ->
                assertEquals(42, movieId)
                TmdbResult.Success(details(movieId, "Loaded Title"))
            }
        }

        val vm = MovieDetailsViewModel(repository = repo, movieId = 42)
        advanceUntilIdle()

        val state = vm.uiState.value
        assertTrue(state is MovieDetailsUiState.Success)
        state as MovieDetailsUiState.Success
        assertEquals(42, state.movieId)
        assertEquals(42, state.details.id)
        assertEquals("Loaded Title", state.details.title)
    }

    @Test
    fun `requested id is passed unchanged to the repository`() = runTest(mainDispatcherRule.dispatcher) {
        val repo = FakeTmdbRepository().apply {
            movieDetailsHandler = { id -> TmdbResult.Success(details(id)) }
        }

        MovieDetailsViewModel(repository = repo, movieId = 98765)
        advanceUntilIdle()

        assertEquals(listOf(98765), repo.movieDetailsCalls)
    }

    @Test
    fun `loading state is observable`() = runTest(mainDispatcherRule.dispatcher) {
        val gate = CompletableDeferred<TmdbResult<MovieDetails>>()
        val repo = FakeTmdbRepository().apply {
            movieDetailsHandler = { gate.await() }
        }

        val vm = MovieDetailsViewModel(repository = repo, movieId = 7)
        runCurrent()

        assertEquals(MovieDetailsUiState.Loading(movieId = 7), vm.uiState.value)

        gate.complete(TmdbResult.Success(details(7)))
        advanceUntilIdle()
        assertTrue(vm.uiState.value is MovieDetailsUiState.Success)
    }

    @Test
    fun `not-found result produces the explicit not-found state`() = runTest(mainDispatcherRule.dispatcher) {
        val repo = FakeTmdbRepository().apply {
            movieDetailsHandler = { TmdbResult.Failure(TmdbError.NotFound) }
        }

        val vm = MovieDetailsViewModel(repository = repo, movieId = 404)
        advanceUntilIdle()

        assertEquals(MovieDetailsUiState.NotFound(movieId = 404), vm.uiState.value)
    }

    @Test
    fun `network error maps correctly`() = runTest(mainDispatcherRule.dispatcher) {
        val repo = FakeTmdbRepository().apply {
            movieDetailsHandler = { TmdbResult.Failure(TmdbError.Network("offline")) }
        }

        val vm = MovieDetailsViewModel(repository = repo, movieId = 1)
        advanceUntilIdle()

        assertEquals(
            MovieDetailsUiState.Error(movieId = 1, error = PresentationError.Network),
            vm.uiState.value,
        )
    }

    @Test
    fun `missing TMDB configuration maps correctly`() = runTest(mainDispatcherRule.dispatcher) {
        val repo = FakeTmdbRepository().apply {
            movieDetailsHandler = { TmdbResult.Failure(TmdbError.MissingConfiguration) }
        }

        val vm = MovieDetailsViewModel(repository = repo, movieId = 2)
        advanceUntilIdle()

        assertEquals(
            MovieDetailsUiState.Error(movieId = 2, error = PresentationError.MissingConfiguration),
            vm.uiState.value,
        )
    }

    @Test
    fun `rate-limit error preserves its relevant information`() = runTest(mainDispatcherRule.dispatcher) {
        val repo = FakeTmdbRepository().apply {
            movieDetailsHandler = { TmdbResult.Failure(TmdbError.RateLimited(retryAfterSeconds = 30)) }
        }

        val vm = MovieDetailsViewModel(repository = repo, movieId = 3)
        advanceUntilIdle()

        assertEquals(
            MovieDetailsUiState.Error(movieId = 3, error = PresentationError.RateLimited(30)),
            vm.uiState.value,
        )
    }

    @Test
    fun `other HTTP and parsing errors map correctly`() = runTest(mainDispatcherRule.dispatcher) {
        val httpRepo = FakeTmdbRepository().apply {
            movieDetailsHandler = { TmdbResult.Failure(TmdbError.Http(code = 500, message = "server")) }
        }
        val httpVm = MovieDetailsViewModel(repository = httpRepo, movieId = 4)
        advanceUntilIdle()
        assertEquals(
            MovieDetailsUiState.Error(movieId = 4, error = PresentationError.Http(500)),
            httpVm.uiState.value,
        )

        val parsingRepo = FakeTmdbRepository().apply {
            movieDetailsHandler = { TmdbResult.Failure(TmdbError.Parsing("bad json")) }
        }
        val parsingVm = MovieDetailsViewModel(repository = parsingRepo, movieId = 5)
        advanceUntilIdle()
        assertEquals(
            MovieDetailsUiState.Error(movieId = 5, error = PresentationError.Parsing),
            parsingVm.uiState.value,
        )
    }

    @Test
    fun `retry succeeds after an initial failure`() = runTest(mainDispatcherRule.dispatcher) {
        var calls = 0
        val repo = FakeTmdbRepository().apply {
            movieDetailsHandler = { id ->
                calls++
                if (calls == 1) TmdbResult.Failure(TmdbError.Network())
                else TmdbResult.Success(details(id, "Recovered"))
            }
        }

        val vm = MovieDetailsViewModel(repository = repo, movieId = 8)
        advanceUntilIdle()
        assertEquals(
            MovieDetailsUiState.Error(movieId = 8, error = PresentationError.Network),
            vm.uiState.value,
        )
        assertEquals(1, repo.movieDetailsCalls.size)

        vm.retry()
        advanceUntilIdle()

        assertEquals(listOf(8, 8), repo.movieDetailsCalls)
        val state = vm.uiState.value
        assertTrue(state is MovieDetailsUiState.Success)
        assertEquals("Recovered", (state as MovieDetailsUiState.Success).details.title)
    }

    @Test
    fun `invalid ids do not trigger repository requests`() = runTest(mainDispatcherRule.dispatcher) {
        val zeroRepo = FakeTmdbRepository()
        val zeroVm = MovieDetailsViewModel(repository = zeroRepo, movieId = 0)
        advanceUntilIdle()
        assertEquals(MovieDetailsUiState.NotFound(movieId = 0), zeroVm.uiState.value)
        assertTrue(zeroRepo.movieDetailsCalls.isEmpty())
        zeroVm.retry()
        advanceUntilIdle()
        assertTrue(zeroRepo.movieDetailsCalls.isEmpty())

        val negativeRepo = FakeTmdbRepository()
        val negativeVm = MovieDetailsViewModel(repository = negativeRepo, movieId = -5)
        advanceUntilIdle()
        assertEquals(MovieDetailsUiState.NotFound(movieId = -5), negativeVm.uiState.value)
        assertTrue(negativeRepo.movieDetailsCalls.isEmpty())
    }

    @Test
    fun `duplicate retry calls do not cause concurrent duplicate requests`() = runTest(mainDispatcherRule.dispatcher) {
        val gate = CompletableDeferred<TmdbResult<MovieDetails>>()
        val repo = FakeTmdbRepository().apply {
            movieDetailsHandler = { gate.await() }
        }

        val vm = MovieDetailsViewModel(repository = repo, movieId = 11)
        runCurrent()
        assertEquals(1, repo.movieDetailsCalls.size)
        assertEquals(MovieDetailsUiState.Loading(movieId = 11), vm.uiState.value)

        vm.retry()
        vm.retry()
        runCurrent()
        assertEquals(1, repo.movieDetailsCalls.size)

        gate.complete(TmdbResult.Success(details(11)))
        advanceUntilIdle()
        assertTrue(vm.uiState.value is MovieDetailsUiState.Success)
        assertEquals(1, repo.movieDetailsCalls.size)
    }

    @Test
    fun `coroutine cancellation is not converted into a normal error`() = runTest(mainDispatcherRule.dispatcher) {
        val repo = FakeTmdbRepository().apply {
            movieDetailsHandler = { _ -> throw CancellationException("cancelled") }
        }

        val vm = MovieDetailsViewModel(repository = repo, movieId = 12)
        advanceUntilIdle()

        assertEquals(MovieDetailsUiState.Loading(movieId = 12), vm.uiState.value)
    }

    @Test
    fun `repeated initialization does not trigger duplicate requests`() = runTest(mainDispatcherRule.dispatcher) {
        val gate = CompletableDeferred<TmdbResult<MovieDetails>>()
        val repo = FakeTmdbRepository().apply {
            movieDetailsHandler = { gate.await() }
        }

        val vm = MovieDetailsViewModel(repository = repo, movieId = 13)
        runCurrent()
        assertEquals(1, repo.movieDetailsCalls.size)

        // A second load attempt while active must not create another request.
        vm.retry()
        runCurrent()
        assertEquals(1, repo.movieDetailsCalls.size)

        gate.complete(TmdbResult.Success(details(13)))
        advanceUntilIdle()
        assertTrue(vm.uiState.value is MovieDetailsUiState.Success)
    }
}
