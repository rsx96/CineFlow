package com.cineflow.app.ui.download

import com.cineflow.app.data.download.DownloadRepository
import com.cineflow.app.data.download.DownloadResult
import com.cineflow.app.data.download.RecoveryResult
import com.cineflow.app.domain.download.DownloadedItem
import com.cineflow.app.domain.download.OutputFormat
import com.cineflow.app.domain.download.SegmentDownloadResult
import com.cineflow.app.playback.model.MoviePlaybackRequest
import com.cineflow.app.playback.model.PlaybackRequest
import com.cineflow.app.playback.model.SelectedEpisode
import com.cineflow.app.playback.source.PlaybackResolutionError
import com.cineflow.app.playback.source.PlaybackSourceResolutionResult
import com.cineflow.app.playback.source.PlaybackSourceResolver
import java.io.File
import java.net.URI
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** D5.0.18-C: deterministic fake-driven tests for app-scoped download ownership. */
class DownloadLaunchCoordinatorTest {

    private class FakeResolver(var result: PlaybackSourceResolutionResult) : PlaybackSourceResolver {
        var calls = 0
        var lastRequest: PlaybackRequest? = null
        override suspend fun resolve(request: PlaybackRequest): PlaybackSourceResolutionResult {
            calls++
            lastRequest = request
            return result
        }
    }

    private class FakeController : DownloadOperationController {
        private val _state = MutableStateFlow<DownloadUiPresentation>(DownloadUiPresentation.Unavailable)
        override val state: StateFlow<DownloadUiPresentation> = _state.asStateFlow()
        var startedWith: URI? = null
        var startCalls = 0
        var cancels = 0
        var releases = 0
        val variants = mutableListOf<Int>()
        var confirmCalls = 0

        override fun start(uri: URI): Boolean {
            startCalls++
            startedWith = uri
            _state.value = DownloadUiPresentation.Loading
            return true
        }

        override fun selectVariant(index: Int) { variants += index }
        override fun confirmDirectMedia() { confirmCalls++ }
        override fun cancel() { cancels++ }
        override fun release() { releases++ }

        fun emit(presentation: DownloadUiPresentation) { _state.value = presentation }
    }

    private class FakeRepository : DownloadRepository {
        override val items: StateFlow<List<DownloadedItem>> =
            MutableStateFlow<List<DownloadedItem>>(emptyList()).asStateFlow()
        override suspend fun load(): DownloadResult<Unit> = DownloadResult.Success(Unit)
        override suspend fun add(item: DownloadedItem): DownloadResult<Unit> = DownloadResult.Success(Unit)
        override suspend fun remove(id: String): DownloadResult<Unit> = DownloadResult.Success(Unit)
        override suspend fun recoverLegacy(
            directory: File,
            validate: (File, String, String?) -> File?,
        ): RecoveryResult = RecoveryResult.AlreadyCompleted
    }

    private val sourceUri = URI.create("https://hls.example.test/catalog/master.m3u8?sig=SYNTHETIC")
    private val resolved = PlaybackSourceResolutionResult.Resolved(sourceUri)

    private fun movieRequest(id: Int = 1480665) = PlaybackRequest.Movie(
        MoviePlaybackRequest(id, "A Movie", null, null, null, null, null),
    )

    private fun episodeRequest(season: Int = 1, episode: Int = 1) = PlaybackRequest.TvEpisode(
        SelectedEpisode(
            tvShowId = 42009,
            seasonNumber = season,
            episodeNumber = episode,
            episodeId = 1,
            tvShowName = "Black Mirror",
            seasonDisplayName = null,
            episodeTitle = "An Episode",
            episodeOverview = null,
            episodeStillPath = null,
            episodeRuntimeMinutes = null,
            episodeAirDate = null,
        ),
    )

    private fun harness(
        resolverResult: PlaybackSourceResolutionResult = resolved,
        scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined),
    ): Triple<DownloadLaunchCoordinator, FakeResolver, MutableList<FakeController>> {
        val resolver = FakeResolver(resolverResult)
        val controllers = mutableListOf<FakeController>()
        val owner = DownloadLaunchCoordinator(
            scope = scope,
            resolver = resolver,
            directory = File("downloads"),
            repository = FakeRepository(),
            controllerFactory = { _, _, _ ->
                FakeController().also { controllers += it }
            },
        )
        return Triple(owner, resolver, controllers)
    }

    @Test
    fun `movie details launches resolution with the exact movie identity`() = runBlocking {
        val (owner, resolver, _) = harness()
        assertTrue(owner.start(movieRequest(1480665)))
        assertEquals(movieRequest(1480665), resolver.lastRequest)
    }

    @Test
    fun `TV details launches resolution with exact show season and episode`() = runBlocking {
        val (owner, resolver, _) = harness()
        assertTrue(owner.start(episodeRequest(2, 3)))
        val request = resolver.lastRequest as PlaybackRequest.TvEpisode
        assertEquals(42009, request.episode.tvShowId)
        assertEquals(2, request.episode.seasonNumber)
        assertEquals(3, request.episode.episodeNumber)
    }

    @Test
    fun `failed resolution never starts a download controller`() = runBlocking {
        val (owner, _, controllers) = harness(
            PlaybackSourceResolutionResult.Failed(PlaybackResolutionError.Timeout),
        )
        assertTrue(owner.start(movieRequest()))
        assertTrue(controllers.isEmpty())
        assertTrue(owner.presentations.value["movie-1480665"] is DownloadUiPresentation.Failed)
        assertEquals(0, owner.activeOperationCount)
    }

    @Test
    fun `resolved source is passed unchanged into the existing download flow`() = runBlocking {
        val (owner, _, controllers) = harness()
        assertTrue(owner.start(movieRequest()))
        assertEquals(1, controllers.size)
        assertEquals(sourceUri, controllers.single().startedWith)
    }

    @Test
    fun `cancelling a screen scope does not cancel an app-scoped download`() = runBlocking {
        val screenScope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val (owner, _, controllers) = harness()
        assertTrue(owner.start(movieRequest()))
        screenScope.cancel()
        assertEquals(0, controllers.single().cancels)
        assertEquals(1, controllers.single().startCalls)
    }

    @Test
    fun `duplicate request for the same identity is rejected`() = runBlocking {
        val (owner, resolver, controllers) = harness()
        assertTrue(owner.start(movieRequest()))
        assertFalse(owner.start(movieRequest()))
        assertEquals(1, resolver.calls)
        assertEquals(1, controllers.size)
    }

    @Test
    fun `different episodes remain distinct download identities`() = runBlocking {
        val (owner, _, controllers) = harness()
        assertTrue(owner.start(episodeRequest(1, 1)))
        assertTrue(owner.start(episodeRequest(2, 3)))
        assertEquals(2, owner.activeOperationCount)
        assertEquals(2, controllers.size)
        assertNotNull(owner.presentations.value["tv-42009-s1-e1"])
        assertNotNull(owner.presentations.value["tv-42009-s2-e3"])
    }

    @Test
    fun `terminal presentations release active registrations`() = runBlocking {
        val (owner, _, controllers) = harness()
        assertTrue(owner.start(movieRequest()))
        controllers.single().emit(DownloadUiPresentation.Completed(OutputFormat.FMP4, 100L))
        assertEquals(0, owner.activeOperationCount)
        assertEquals(1, controllers.single().releases)
        assertTrue(owner.presentations.value["movie-1480665"] is DownloadUiPresentation.Completed)
    }

    @Test
    fun `explicit cancellation works without screen disposal`() = runBlocking {
        val (owner, _, controllers) = harness()
        assertTrue(owner.start(movieRequest()))
        owner.cancel("movie-1480665")
        assertEquals(1, controllers.single().cancels)
        assertEquals(0, owner.activeOperationCount)
        assertEquals(DownloadUiPresentation.Cancelled, owner.presentations.value["movie-1480665"])
    }
}
