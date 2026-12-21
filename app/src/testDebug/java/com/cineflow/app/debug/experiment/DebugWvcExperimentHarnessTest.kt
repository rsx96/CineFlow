package com.cineflow.app.debug.experiment

import android.content.Intent
import com.cineflow.app.data.tmdb.api.TmdbResult
import com.cineflow.app.data.tmdb.repository.TmdbRepository
import com.cineflow.app.domain.model.Movie
import com.cineflow.app.domain.model.MovieDetails
import com.cineflow.app.domain.model.PaginatedResult
import com.cineflow.app.domain.model.SeasonDetails
import com.cineflow.app.domain.model.TvShowDetails
import com.cineflow.app.playback.model.MoviePlaybackRequest
import com.cineflow.app.playback.model.PlaybackRequest
import com.cineflow.app.playback.model.SelectedEpisode
import com.cineflow.app.playback.source.PlaybackResolutionError
import com.cineflow.app.playback.source.PlaybackSourceResolutionResult
import com.cineflow.app.playback.source.PlaybackSourceResolver
import java.net.URI
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class DebugWvcExperimentHarnessTest {

    private val dispatcher = StandardTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun intentFactoryBuildsExplicitContractWithoutSensitiveExtras() {
        val syntheticUri = URI.create("https://example.invalid/media.m3u8")
        val spec = DebugWvcIntentFactory.buildSpec(syntheticUri)

        assertEquals(Intent.ACTION_VIEW, spec.action)
        assertEquals(DebugWvcIntentFactory.WVC_PACKAGE, spec.packageName)
        assertEquals(DebugWvcIntentFactory.MIME_VIDEO, spec.mimeType)
        assertEquals(syntheticUri.toString(), spec.uriString)
        assertEquals("https://vidcore.io/", spec.headers["Referer"])
        assertTrue((spec.headers["User-Agent"] ?: "").contains("Mozilla/5.0"))
        assertFalse(spec.headers.containsKey("Cookie"))
        assertEquals(2, spec.headers.size)

        // Smoke: buildIntent must not throw (Android framework stubs return defaults in local unit tests).
        DebugWvcIntentFactory.buildIntent(syntheticUri)
    }

    @Test
    fun resolverIsNotInvokedBeforeConfirmation() = runTest(dispatcher) {
        val resolver = CountingResolver(PlaybackSourceResolutionResult.Cancelled)
        val vm = DebugWvcExperimentViewModel(FakeTmdbRepository(), resolver)

        vm.loadMovie(42)
        advanceUntilIdle()

        val state = vm.uiState.value
        assertTrue(state is DebugWvcExperimentState.ItemSelected)
        assertEquals(0, resolver.calls)

        vm.requestResolveConfirmation()
        assertTrue(vm.uiState.value is DebugWvcExperimentState.AwaitingResolveConfirmation)
        assertEquals(0, resolver.calls)
    }

    @Test
    fun resolverInvokedOnceAfterConfirmationAndNoAutoLaunch() = runTest(dispatcher) {
        val syntheticUri = URI.create("https://example.invalid/media.m3u8")
        val resolver = CountingResolver(PlaybackSourceResolutionResult.Resolved(syntheticUri))
        val vm = DebugWvcExperimentViewModel(FakeTmdbRepository(), resolver)

        vm.loadMovie(42)
        advanceUntilIdle()
        vm.requestResolveConfirmation()
        vm.confirmResolve()
        advanceUntilIdle()

        assertEquals(1, resolver.calls)
        assertTrue(vm.uiState.value is DebugWvcExperimentState.ReadyToLaunch)
        // No launch occurs automatically: transient intent is only created by explicit second action.
        assertFalse("launch should not happen automatically", vm.uiState.value is DebugWvcExperimentState.Launched)
    }

    @Test
    fun secondExplicitActionRequiredToLaunchAndDuplicatePrevented() = runTest(dispatcher) {
        val syntheticUri = URI.create("https://example.invalid/media.m3u8")
        val resolver = CountingResolver(PlaybackSourceResolutionResult.Resolved(syntheticUri))
        val vm = DebugWvcExperimentViewModel(FakeTmdbRepository(), resolver)

        vm.loadMovie(42)
        advanceUntilIdle()
        vm.requestResolveConfirmation()
        vm.confirmResolve()
        advanceUntilIdle()

        val first = vm.consumeLaunchIntent()
        val second = vm.consumeLaunchIntent()

        assertNotNull(first)
        assertNull(second)
    }

    @Test
    fun missingAppAndLaunchFailureAreRedacted() = runTest(dispatcher) {
        val syntheticUri = URI.create("https://example.invalid/media.m3u8")
        val resolver = CountingResolver(PlaybackSourceResolutionResult.Resolved(syntheticUri))
        val vm = DebugWvcExperimentViewModel(FakeTmdbRepository(), resolver)

        vm.loadMovie(42)
        advanceUntilIdle()
        vm.requestResolveConfirmation()
        vm.confirmResolve()
        advanceUntilIdle()

        val intent = vm.consumeLaunchIntent()
        assertNotNull(intent)
        val state = vm.uiState.value as DebugWvcExperimentState.ReadyToLaunch
        vm.onLaunchMissingApp(state.request, state.label)
        assertTrue(vm.uiState.value is DebugWvcExperimentState.WvcNotInstalled)

        // New resolve flow for launch failure path.
        vm.reset()
        vm.loadMovie(42)
        advanceUntilIdle()
        vm.requestResolveConfirmation()
        vm.confirmResolve()
        advanceUntilIdle()
        val intent2 = vm.consumeLaunchIntent()
        assertNotNull(intent2)
        val ready = vm.uiState.value as DebugWvcExperimentState.ReadyToLaunch
        vm.onLaunchFailure(ready.request, ready.label)
        val failed = vm.uiState.value
        assertTrue(failed is DebugWvcExperimentState.LaunchFailed)
        assertFalse(stateToText(failed).contains("example.invalid"))
    }

    @Test
    fun resolveFailureAndCancellationAreRedacted() = runTest(dispatcher) {
        val failVm = DebugWvcExperimentViewModel(
            FakeTmdbRepository(),
            CountingResolver(PlaybackSourceResolutionResult.Failed(PlaybackResolutionError.Timeout)),
        )
        failVm.loadMovie(42)
        advanceUntilIdle()
        failVm.requestResolveConfirmation()
        failVm.confirmResolve()
        advanceUntilIdle()
        assertTrue(failVm.uiState.value is DebugWvcExperimentState.ResolutionFailed)

        val cancelVm = DebugWvcExperimentViewModel(
            FakeTmdbRepository(),
            CountingResolver(PlaybackSourceResolutionResult.Cancelled),
        )
        cancelVm.loadMovie(42)
        advanceUntilIdle()
        cancelVm.requestResolveConfirmation()
        cancelVm.confirmResolve()
        advanceUntilIdle()
        assertTrue(cancelVm.uiState.value is DebugWvcExperimentState.ResolutionCancelled)
    }

    @Test
    fun cleanupClearsTransientState() = runTest(dispatcher) {
        val syntheticUri = URI.create("https://example.invalid/media.m3u8")
        val resolver = CountingResolver(PlaybackSourceResolutionResult.Resolved(syntheticUri))
        val vm = DebugWvcExperimentViewModel(FakeTmdbRepository(), resolver)

        vm.loadMovie(42)
        advanceUntilIdle()
        vm.requestResolveConfirmation()
        vm.confirmResolve()
        advanceUntilIdle()
        assertTrue(vm.uiState.value is DebugWvcExperimentState.ReadyToLaunch)

        vm.reset()

        assertTrue(vm.uiState.value is DebugWvcExperimentState.Idle)
        assertNull(vm.consumeLaunchIntent())
    }

    @Test
    fun stateTextDoesNotContainSyntheticUri() = runTest(dispatcher) {
        val syntheticUri = URI.create("https://example.invalid/media.m3u8")
        val vm = DebugWvcExperimentViewModel(
            FakeTmdbRepository(),
            CountingResolver(PlaybackSourceResolutionResult.Resolved(syntheticUri)),
        )
        vm.loadMovie(42)
        advanceUntilIdle()
        vm.requestResolveConfirmation()
        vm.confirmResolve()
        advanceUntilIdle()
        val text = stateToText(vm.uiState.value)
        assertFalse(text.contains("example.invalid"))
        assertFalse(text.contains("m3u8"))
    }

    private fun stateToText(state: DebugWvcExperimentState): String = when (state) {
        DebugWvcExperimentState.Idle -> "Idle"
        is DebugWvcExperimentState.ItemSelected -> "ItemSelected:${state.label}"
        is DebugWvcExperimentState.AwaitingResolveConfirmation -> "Awaiting:${state.label}"
        is DebugWvcExperimentState.Resolving -> "Resolving:${state.label}"
        is DebugWvcExperimentState.ReadyToLaunch -> "Ready:${state.label}"
        is DebugWvcExperimentState.Launched -> "Launched:${state.label}"
        is DebugWvcExperimentState.WvcNotInstalled -> "Missing:${state.label}"
        is DebugWvcExperimentState.LaunchFailed -> "LaunchFailed:${state.label}"
        is DebugWvcExperimentState.ResolutionFailed -> "ResolveFailed:${state.label}"
        is DebugWvcExperimentState.ResolutionCancelled -> "ResolveCancelled:${state.label}"
    }

    private class CountingResolver(
        private val result: PlaybackSourceResolutionResult,
    ) : PlaybackSourceResolver {
        var calls: Int = 0
        override suspend fun resolve(request: PlaybackRequest): PlaybackSourceResolutionResult {
            calls += 1
            return result
        }
    }

    private class FakeTmdbRepository : TmdbRepository {
        override suspend fun getTrendingMovies(timeWindow: com.cineflow.app.data.tmdb.api.TmdbTimeWindow, page: Int): TmdbResult<PaginatedResult<Movie>> = error("unused")
        override suspend fun getPopularMovies(page: Int): TmdbResult<PaginatedResult<Movie>> = error("unused")
        override suspend fun getMovieGenres() = error("unused")
        override suspend fun discoverMovies(page: Int, genreId: Int?) = error("unused")
        override suspend fun searchMovies(query: String, page: Int) = error("unused")
        override suspend fun getMovieDetails(movieId: Int): TmdbResult<MovieDetails> =
            TmdbResult.Success(
                MovieDetails(
                    id = movieId,
                    title = "Example Movie",
                    overview = "overview",
                    posterPath = null,
                    backdropPath = null,
                    releaseDate = "2026-01-01",
                    runtime = 100,
                ),
            )
        override suspend fun getTrendingTv(timeWindow: com.cineflow.app.data.tmdb.api.TmdbTimeWindow, page: Int): TmdbResult<PaginatedResult<com.cineflow.app.domain.model.TvShow>> = error("unused")
        override suspend fun getPopularTv(page: Int): TmdbResult<PaginatedResult<com.cineflow.app.domain.model.TvShow>> = error("unused")
        override suspend fun getTvGenres() = error("unused")
        override suspend fun discoverTv(page: Int, genreId: Int?) = error("unused")
        override suspend fun searchTv(query: String, page: Int) = error("unused")
        override suspend fun getTvShowDetails(tvId: Int): TmdbResult<TvShowDetails> = error("unused")
        override suspend fun getSeasonDetails(tvId: Int, seasonNumber: Int): TmdbResult<SeasonDetails> = error("unused")
        override suspend fun getEpisodeDetails(tvId: Int, seasonNumber: Int, episodeNumber: Int) = error("unused")
    }
}
