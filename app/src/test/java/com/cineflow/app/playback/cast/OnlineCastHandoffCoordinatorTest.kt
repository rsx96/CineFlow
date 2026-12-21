package com.cineflow.app.playback.cast

import android.content.Intent
import com.cineflow.app.playback.model.PlaybackRequest
import com.cineflow.app.playback.model.SelectedEpisode
import com.cineflow.app.playback.source.PlaybackResolutionError
import com.cineflow.app.playback.source.PlaybackSourceResolutionResult
import com.cineflow.app.playback.source.PlaybackSourceResolver
import java.net.URI
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class OnlineCastHandoffCoordinatorTest {

    private val movieRequest = PlaybackRequest.Movie(
        com.cineflow.app.playback.model.MoviePlaybackRequest(
            movieId = 550,
            movieTitle = "Fight Club",
            releaseDate = "1999-10-15",
            overview = null,
            posterPath = null,
            backdropPath = null,
            runtimeMinutes = 139,
        )
    )
    private val tvRequest = PlaybackRequest.TvEpisode(
        SelectedEpisode(
            tvShowId = 1396,
            seasonNumber = 1,
            episodeNumber = 1,
            episodeId = 62085,
            tvShowName = "Breaking Bad",
            seasonDisplayName = "Season 1",
            episodeTitle = "Pilot",
            episodeOverview = null,
            episodeStillPath = null,
            episodeRuntimeMinutes = 58,
            episodeAirDate = "2008-01-20",
        )
    )
    private val resolvedUri = URI.create("https://vidcore.example/stream/master.m3u8?sig=secret")

    @Test
    fun `disclosure is required before resolution and resolver is not called early`() = runTest {
        val resolver = CountingResolver(PlaybackSourceResolutionResult.Resolved(resolvedUri))
        val coordinator = OnlineCastHandoffCoordinator(resolver)

        assertEquals(OnlineCastHandoffState.Idle, coordinator.state.value)
        assertEquals(0, resolver.calls)

        coordinator.requestCast()
        assertEquals(OnlineCastHandoffState.AwaitingDisclosure, coordinator.state.value)
        assertEquals(0, resolver.calls)
    }

    @Test
    fun `confirm resolves and does not launch before second confirmation`() = runTest {
        val resolver = CountingResolver(PlaybackSourceResolutionResult.Resolved(resolvedUri))
        val coordinator = OnlineCastHandoffCoordinator(resolver)
        coordinator.primeResolvedSource(resolvedUri)

        coordinator.requestCast()
        coordinator.confirmAndResolve(movieRequest, "Fight Club")

        val state = coordinator.state.value
        assertTrue(state is OnlineCastHandoffState.ReadyToLaunch)
        assertEquals("Fight Club", (state as OnlineCastHandoffState.ReadyToLaunch).title)
        // D2: no fallback resolver capture.
        assertEquals(0, resolver.calls)
        // No launch yet.
        assertNotNull(coordinator.consumeLaunchIntent())
        // Consumed once.
        assertNull(coordinator.consumeLaunchIntent())
    }

    @Test
    fun `second confirmation is the only launch path`() = runTest {
        val resolver = CountingResolver(PlaybackSourceResolutionResult.Resolved(resolvedUri))
        val coordinator = OnlineCastHandoffCoordinator(resolver)
        coordinator.primeResolvedSource(resolvedUri)

        coordinator.requestCast()
        coordinator.confirmAndResolve(movieRequest, "Fight Club")

        val intent = coordinator.consumeLaunchIntent()
        assertNotNull(intent)
        coordinator.markLaunching()
        assertEquals(OnlineCastHandoffState.Launching, coordinator.state.value)
        coordinator.onLaunchSuccess()
        assertEquals(OnlineCastHandoffState.Launched, coordinator.state.value)
    }

    @Test
    fun `movie and tv requests are both supported for primed handoff`() = runTest {
        val resolver = CountingResolver(PlaybackSourceResolutionResult.Resolved(resolvedUri))
        val coordinator = OnlineCastHandoffCoordinator(resolver)
        coordinator.primeResolvedSource(resolvedUri)

        coordinator.requestCast()
        coordinator.confirmAndResolve(movieRequest, "Fight Club")
        assertTrue(coordinator.state.value is OnlineCastHandoffState.ReadyToLaunch)
        assertEquals(0, resolver.calls)

        coordinator.requestCast()
        coordinator.primeResolvedSource(resolvedUri)
        coordinator.confirmAndResolve(tvRequest, "Breaking Bad - S1E1 Pilot")
        val ready = coordinator.state.value as OnlineCastHandoffState.ReadyToLaunch
        assertEquals("Breaking Bad - S1E1 Pilot", ready.title)
        assertEquals(0, resolver.calls)
    }

    @Test
    fun `repeated confirmation is idempotent and produces one handoff`() = runTest {
        var buildCount = 0
        val coordinator = OnlineCastHandoffCoordinator(
            resolver = CountingResolver(PlaybackSourceResolutionResult.Resolved(resolvedUri)),
            intentBuilder = { _, _ -> buildCount++; Intent("test") },
        )
        coordinator.primeResolvedSource(resolvedUri)

        coordinator.requestCast()
        coordinator.confirmAndResolve(movieRequest, "Fight Club")
        coordinator.confirmAndResolve(movieRequest, "Fight Club")

        assertTrue(coordinator.state.value is OnlineCastHandoffState.ReadyToLaunch)
        assertEquals(1, buildCount)
        assertNotNull(coordinator.consumeLaunchIntent())
        assertNull(coordinator.consumeLaunchIntent())
    }

    @Test
    fun `resolver failure maps to redacted safe message`() = runTest {
        val reason = safeResolutionErrorText(PlaybackResolutionError.Timeout)
        assertTrue(reason.contains("took too long", ignoreCase = true))
        assertFalse(reason.contains("http", ignoreCase = true))
        assertFalse(reason.contains("vidcore.example"))
        assertFalse(reason.contains("sig="))

        val unavailable = safeResolutionErrorText(PlaybackResolutionError.CaptureUnavailable)
        assertTrue(unavailable.contains("temporarily unavailable", ignoreCase = true))
        assertFalse(unavailable.contains("http", ignoreCase = true))
    }

    @Test
    fun `missing wvc is reported as redacted state`() = runTest {
        val resolver = CountingResolver(PlaybackSourceResolutionResult.Resolved(resolvedUri))
        val coordinator = OnlineCastHandoffCoordinator(resolver)
        coordinator.primeResolvedSource(resolvedUri)

        coordinator.requestCast()
        coordinator.confirmAndResolve(movieRequest, "Fight Club")
        assertNotNull(coordinator.consumeLaunchIntent())
        coordinator.markLaunching()
        coordinator.onLaunchMissingApp()

        assertEquals(OnlineCastHandoffState.WvcNotInstalled, coordinator.state.value)
    }

    @Test
    fun `cancel clears transient pending intent`() = runTest {
        val resolver = CountingResolver(PlaybackSourceResolutionResult.Resolved(resolvedUri))
        val coordinator = OnlineCastHandoffCoordinator(resolver)
        coordinator.primeResolvedSource(resolvedUri)

        coordinator.requestCast()
        coordinator.confirmAndResolve(movieRequest, "Fight Club")
        assertTrue(coordinator.state.value is OnlineCastHandoffState.ReadyToLaunch)
        // Simulate cancel before second confirmation.
        coordinator.cancel()

        assertEquals(OnlineCastHandoffState.Cancelled, coordinator.state.value)
        assertNull(coordinator.consumeLaunchIntent())
    }

    @Test
    fun `clearTransientState clears pending intent without exposing url`() = runTest {
        val resolver = CountingResolver(PlaybackSourceResolutionResult.Resolved(resolvedUri))
        val coordinator = OnlineCastHandoffCoordinator(resolver)
        coordinator.primeResolvedSource(resolvedUri)

        coordinator.requestCast()
        coordinator.confirmAndResolve(movieRequest, "Fight Club")
        coordinator.clearTransientState()

        assertNull(coordinator.consumeLaunchIntent())
        // State remains as-is for caller, but no sensitive pending ref.
        // Primed source also cleared so stale handoff cannot be prepared.
        coordinator.requestCast()
        coordinator.confirmAndResolve(movieRequest, "Fight Club")
        assertTrue(coordinator.state.value is OnlineCastHandoffState.Failed)
    }

    @Test
    fun `primed source avoids second resolver call`() = runTest {
        val resolver = CountingResolver(PlaybackSourceResolutionResult.Resolved(URI.create("https://other.example/unused.m3u8")))
        val coordinator = OnlineCastHandoffCoordinator(resolver)
        val primed = URI.create("https://vidcore.example/already-resolved.m3u8?sig=secret")

        coordinator.primeResolvedSource(primed)
        coordinator.requestCast()
        coordinator.confirmAndResolve(movieRequest, "Fight Club")

        assertEquals(0, resolver.calls)
        val intent = coordinator.consumeLaunchIntent()
        assertNotNull(intent)
    }

    @Test
    fun `ui-facing state and failures never contain resolved url or headers`() = runTest {
        val leakingUri = URI.create("https://vidcore.example/secret/path.m3u8?token=topsecret&sig=abc")
        val resolver = CountingResolver(PlaybackSourceResolutionResult.Resolved(leakingUri))
        val coordinator = OnlineCastHandoffCoordinator(resolver)
        coordinator.primeResolvedSource(leakingUri)

        coordinator.requestCast()
        coordinator.confirmAndResolve(movieRequest, "Fight Club")

        val ready = coordinator.state.value as OnlineCastHandoffState.ReadyToLaunch
        val stateText = ready.toString()
        assertFalse(stateText.contains("topsecret"))
        assertFalse(stateText.contains("sig="))
        assertFalse(stateText.contains(leakingUri.toString()))
        assertFalse(stateText.contains("Referer"))
        assertFalse(stateText.contains("User-Agent"))

        coordinator.cancel()
        val cancelledText = coordinator.state.value.toString()
        assertFalse(cancelledText.contains("topsecret"))
    }

    @Test
    fun `d1 failed or cancelled playback attempt cannot leave reusable primed source`() = runTest {
        val resolver = CountingResolver(PlaybackSourceResolutionResult.Resolved(resolvedUri))
        val coordinator = OnlineCastHandoffCoordinator(resolver)
        coordinator.primeResolvedSource(resolvedUri)

        // Playback attempt failed/cancelled and invalidated.
        coordinator.invalidatePrimedSourceForPlaybackChange()

        coordinator.requestCast()
        coordinator.confirmAndResolve(movieRequest, "Fight Club")

        assertTrue(coordinator.state.value is OnlineCastHandoffState.Failed)
        assertNull(coordinator.consumeLaunchIntent())
        assertEquals(0, resolver.calls)
    }

    @Test
    fun `d1 new playback attempt cannot inherit previous primed source`() = runTest {
        val resolver = CountingResolver(PlaybackSourceResolutionResult.Resolved(resolvedUri))
        val coordinator = OnlineCastHandoffCoordinator(resolver)
        val oldSource = URI.create("https://vidcore.example/old.m3u8?sig=old")
        val newSource = URI.create("https://vidcore.example/new.m3u8?sig=new")
        var builtUri: String? = null
        val capturingCoordinator = OnlineCastHandoffCoordinator(
            resolver = resolver,
            intentBuilder = { uri, _ -> builtUri = uri.toString(); Intent("test") },
        )

        capturingCoordinator.primeResolvedSource(oldSource)
        capturingCoordinator.invalidatePrimedSourceForPlaybackChange() // new attempt started
        capturingCoordinator.primeResolvedSource(newSource)
        capturingCoordinator.requestCast()
        capturingCoordinator.confirmAndResolve(movieRequest, "Fight Club")

        assertTrue(capturingCoordinator.state.value is OnlineCastHandoffState.ReadyToLaunch)
        assertEquals(newSource.toString(), builtUri)
        assertFalse(builtUri!!.contains("sig=old"))
    }

    @Test
    fun `d2 cast cannot initiate duplicate capture when no primed source exists`() = runTest {
        val resolver = CountingResolver(PlaybackSourceResolutionResult.Resolved(resolvedUri))
        val coordinator = OnlineCastHandoffCoordinator(resolver)

        coordinator.requestCast()
        coordinator.confirmAndResolve(movieRequest, "Fight Club")

        val state = coordinator.state.value
        assertTrue(state is OnlineCastHandoffState.Failed)
        assertEquals(0, resolver.calls) // no fallback WebView capture
        assertNull(coordinator.consumeLaunchIntent())
    }

    @Test
    fun `d3 explicit cancellation remains effective`() = runTest {
        val resolver = CountingResolver(PlaybackSourceResolutionResult.Resolved(resolvedUri))
        val coordinator = OnlineCastHandoffCoordinator(resolver)
        coordinator.primeResolvedSource(resolvedUri)
        coordinator.requestCast()
        assertEquals(OnlineCastHandoffState.AwaitingDisclosure, coordinator.state.value)

        coordinator.cancel()
        assertEquals(OnlineCastHandoffState.Cancelled, coordinator.state.value)
        assertNull(coordinator.consumeLaunchIntent())
    }

    @Test
    fun `d6 late cancellation does not overwrite reset state`() = runTest {
        val resolver = CountingResolver(PlaybackSourceResolutionResult.Resolved(resolvedUri))
        val coordinator = OnlineCastHandoffCoordinator(resolver)
        coordinator.primeResolvedSource(resolvedUri)
        coordinator.requestCast()
        coordinator.confirmAndResolve(movieRequest, "Fight Club")
        assertTrue(coordinator.state.value is OnlineCastHandoffState.ReadyToLaunch)

        // Simulate stale completion after explicit reset.
        coordinator.reset()
        coordinator.onLaunchFailure() // would only matter in Launching; should not corrupt Idle

        assertEquals(OnlineCastHandoffState.Idle, coordinator.state.value)
        assertNull(coordinator.consumeLaunchIntent())
    }

    private class CountingResolver(
        private val result: PlaybackSourceResolutionResult,
    ) : PlaybackSourceResolver {
        var calls: Int = 0
        var lastRequest: PlaybackRequest? = null
        override suspend fun resolve(request: PlaybackRequest): PlaybackSourceResolutionResult {
            calls++
            lastRequest = request
            return result
        }
    }

    private class GateResolver(
        private val gate: CompletableDeferred<PlaybackSourceResolutionResult>,
    ) : PlaybackSourceResolver {
        var calls: Int = 0
        override suspend fun resolve(request: PlaybackRequest): PlaybackSourceResolutionResult {
            calls++
            return gate.await()
        }
    }
}
