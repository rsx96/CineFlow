package com.cineflow.app.ui.player

import com.cineflow.app.ui.download.*
import com.cineflow.app.domain.download.DownloadCoordinator
import com.cineflow.app.domain.download.DownloadCoordinatorState
import com.cineflow.app.domain.download.DownloadEngine
import com.cineflow.app.domain.download.DownloadFailure
import com.cineflow.app.domain.download.DownloadProgress
import com.cineflow.app.domain.download.DownloadStage
import com.cineflow.app.domain.download.DownloadStatus
import com.cineflow.app.domain.download.EngineFactory
import com.cineflow.app.domain.download.OutputFormat
import com.cineflow.app.domain.download.SegmentCall
import com.cineflow.app.domain.download.SegmentDownloadResult
import com.cineflow.app.domain.download.SegmentFetchResult
import com.cineflow.app.domain.download.SegmentRequest
import com.cineflow.app.domain.download.SegmentRetriever
import com.cineflow.app.domain.hls.MediaPlaylist
import com.cineflow.app.domain.playlist.MediaPlaylistView
import com.cineflow.app.domain.playlist.PlaylistCall
import com.cineflow.app.domain.playlist.PlaylistRetriever
import com.cineflow.app.domain.playlist.PlaylistRetrievalError
import com.cineflow.app.domain.playlist.PlaylistRetrievalFailure
import com.cineflow.app.domain.playlist.PlaylistTextRequest
import com.cineflow.app.domain.playlist.PlaylistTextResult
import com.cineflow.app.playback.model.MoviePlaybackRequest
import com.cineflow.app.playback.model.PlaybackRequest
import com.cineflow.app.playback.model.SelectedEpisode
import java.io.File
import java.net.URI
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class DownloadUiControllerTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun `download is unavailable before a resolved capture URI exists`() {
        val controller = harness().controller

        assertEquals(DownloadUiPresentation.Unavailable, controller.state.value)
        controller.dispose()
    }

    @Test
    fun `exact resolved URI is passed unchanged to a fresh coordinator`() = runBlocking {
        val h = harness()
        val uri = URI("https://hls.example.test/catalog/master.m3u8?sig=SYNTHETIC")

        assertTrue(h.controller.start(uri))
        waitUntil { h.controller.state.value != DownloadUiPresentation.Loading }

        assertEquals(listOf(uri), h.created)
        h.controller.dispose()
    }

    @Test
    fun `master quality choices are shown in source order without automatic selection`() = runBlocking {
        val h = harness()
        h.fixtures.playlist.responses[MASTER_URI.toString()] = MASTER_TEXT

        assertTrue(h.controller.start(MASTER_URI))
        waitUntil { h.controller.state.value is DownloadUiPresentation.QualityOptions }

        val state = h.controller.state.value as DownloadUiPresentation.QualityOptions
        assertEquals(listOf(0, 1, 2), state.options.map { it.index })
        assertEquals(
            listOf(
                listOf("640x360", "800 kbps"),
                listOf("1280x720", "2400 kbps"),
                listOf("1920x1080", "5000 kbps"),
            ),
            state.options.map { it.displayLines },
        )
        assertTrue(h.fixtures.engineFactory.created.isEmpty())
        h.controller.dispose()
    }

    @Test
    fun `selecting one quality loads only that variant`() = runBlocking {
        val h = harness()
        h.fixtures.playlist.responses[MASTER_URI.toString()] = MASTER_TEXT
        h.fixtures.playlist.responses[MID_URI.toString()] = CLEAN_MEDIA_TEXT
        h.controller.start(MASTER_URI)
        waitUntil { h.controller.state.value is DownloadUiPresentation.QualityOptions }

        h.controller.selectVariant(1)
        waitUntil { h.controller.state.value is DownloadUiPresentation.Completed }

        assertEquals(
            listOf(MASTER_URI.toString(), MID_URI.toString()),
            h.fixtures.playlist.requested,
        )
        assertEquals(
            listOf(
                "https://hls.example.test/catalog/seg0.m4s",
                "https://hls.example.test/catalog/seg1.m4s",
            ),
            h.fixtures.engineFactory.created.single().requestedSegments,
        )
        h.controller.dispose()
    }

    @Test
    fun `direct media requires explicit confirmation before downloading`() = runBlocking {
        val h = harness()
        h.fixtures.playlist.responses[DIRECT_URI.toString()] = CLEAN_MEDIA_TEXT

        h.controller.start(DIRECT_URI)
        waitUntil { h.controller.state.value is DownloadUiPresentation.DirectMedia }

        val awaiting = h.controller.state.value as DownloadUiPresentation.DirectMedia
        assertEquals(2, awaiting.summary.segmentCount)
        assertTrue(h.fixtures.engineFactory.created.isEmpty())

        h.controller.confirmDirectMedia()
        waitUntil { h.controller.state.value is DownloadUiPresentation.Completed }
        assertEquals(1, h.fixtures.engineFactory.created.size)
        h.controller.dispose()
    }

    @Test
    fun `explicit cancellation produces a terminal cancelled presentation`() = runBlocking {
        val h = harness()
        h.fixtures.playlist.responses[DIRECT_URI.toString()] = CLEAN_MEDIA_TEXT
        h.fixtures.engineFactory.onProgress = { h.controller.cancel() }

        h.controller.start(DIRECT_URI)
        waitUntil { h.controller.state.value is DownloadUiPresentation.DirectMedia }
        h.controller.confirmDirectMedia()
        waitUntil { h.controller.state.value is DownloadUiPresentation.Cancelled }

        assertEquals(DownloadUiPresentation.Cancelled, h.controller.state.value)
        val engine = h.fixtures.engineFactory.created.single()
        assertTrue(engine.cancelled)
        assertEquals(0, engine.invocations)
        h.controller.dispose()
    }

    @Test
    fun `completed and typed failure states are presented accurately`() = runBlocking {
        val success = harness()
        success.fixtures.playlist.responses[DIRECT_URI.toString()] = CLEAN_MEDIA_TEXT
        success.controller.start(DIRECT_URI)
        waitUntil { success.controller.state.value is DownloadUiPresentation.DirectMedia }
        success.controller.confirmDirectMedia()
        waitUntil { success.controller.state.value is DownloadUiPresentation.Completed }
        val completed = success.controller.state.value as DownloadUiPresentation.Completed
        assertEquals(OutputFormat.FMP4, completed.format)
        assertEquals(8L, completed.bytesWritten)
        success.controller.dispose()

        val failure = harness()
        failure.fixtures.playlist.responses[DIRECT_URI.toString()] = CLEAN_MEDIA_TEXT
        failure.fixtures.engineFactory.result = SegmentDownloadResult.Failure(
            DownloadFailure.PREFLIGHT_REJECTED,
            DownloadProgress(0, 0, 0L, null, DownloadStage.PREFLIGHT, DownloadStatus.FAILED),
        )
        failure.controller.start(DIRECT_URI)
        waitUntil { failure.controller.state.value is DownloadUiPresentation.DirectMedia }
        failure.controller.confirmDirectMedia()
        waitUntil { failure.controller.state.value is DownloadUiPresentation.Failed }
        assertEquals(
            "This stream cannot be downloaded safely.",
            (failure.controller.state.value as DownloadUiPresentation.Failed).message,
        )
        failure.controller.dispose()
    }

    @Test
    fun `repeated taps cannot start duplicate operations`() = runBlocking {
        val h = harness()
        h.fixtures.playlist.responses[MASTER_URI.toString()] = MASTER_TEXT
        h.fixtures.playlist.responses[MID_URI.toString()] = CLEAN_MEDIA_TEXT

        assertTrue(h.controller.start(MASTER_URI))
        assertFalse(h.controller.start(MASTER_URI))
        waitUntil { h.controller.state.value is DownloadUiPresentation.QualityOptions }

        h.controller.selectVariant(1)
        h.controller.selectVariant(2)
        waitUntil { h.controller.state.value is DownloadUiPresentation.Completed }

        assertEquals(1, h.created.size)
        assertEquals(
            listOf(MASTER_URI.toString(), MID_URI.toString()),
            h.fixtures.playlist.requested,
        )
        h.controller.dispose()
    }

    @Test
    fun `disposal cancels an owned nonterminal operation`() = runBlocking {
        val h = harness()
        h.fixtures.playlist.onNewCall = { h.controller.dispose() }

        h.controller.start(MASTER_URI)
        waitUntil { h.fixtures.playlist.calls.firstOrNull()?.cancelled == true }

        assertTrue(h.fixtures.playlist.calls.single().cancelled)
        assertEquals(DownloadCoordinatorState.Cancelled, h.coordinators.single().state.value)
        assertTrue(h.fixtures.engineFactory.created.isEmpty())
    }

    @Test
    fun `download base name is deterministic and filesystem safe`() {
        val movie = PlaybackRequest.Movie(
            MoviePlaybackRequest(123, "A Title", null, null, null, null, null),
        )
        val episode = PlaybackRequest.TvEpisode(
            SelectedEpisode(45, 2, 3, 9, "Show", null, "Episode", null, null, null, null),
        )

        assertEquals("movie-123", downloadBaseName(movie))
        assertEquals("tv-45-s2-e3", downloadBaseName(episode))
    }

    @Test
    fun `retry after resolution drops the old URI and only a fresh owner accepts the new URI`() = runBlocking {
        val uriA = URI("https://hls.example.test/run-a/master.m3u8")
        val uriB = URI("https://hls.example.test/run-b/master.m3u8")
        val first = harness()
        first.fixtures.playlist.responses[uriA.toString()] = MASTER_TEXT
        assertTrue(first.controller.start(uriA))
        waitUntil { first.controller.state.value is DownloadUiPresentation.QualityOptions }
        assertEquals(listOf(uriA), first.created)

        first.controller.dispose()
        assertFalse(first.controller.start(uriB))
        assertEquals(DownloadUiPresentation.Cancelled, first.controller.state.value)

        val second = harness()
        second.fixtures.playlist.responses[uriB.toString()] = MASTER_TEXT
        assertTrue(second.controller.start(uriB))
        waitUntil { second.controller.state.value is DownloadUiPresentation.QualityOptions }
        assertEquals(listOf(uriB), second.created)
        assertFalse(uriA in second.created)
        second.controller.dispose()
    }

    @Test
    fun `retry after completed download uses a new owner and can finish again`() = runBlocking {
        val uriA = URI("https://hls.example.test/run-a/index.m3u8")
        val uriB = URI("https://hls.example.test/run-b/index.m3u8")
        val first = harness()
        first.fixtures.playlist.responses[uriA.toString()] = CLEAN_MEDIA_TEXT
        first.controller.start(uriA)
        waitUntil { first.controller.state.value is DownloadUiPresentation.DirectMedia }
        first.controller.confirmDirectMedia()
        waitUntil { first.controller.state.value is DownloadUiPresentation.Completed }

        first.controller.dispose()
        assertFalse(first.controller.start(uriB))

        val second = harness()
        second.fixtures.playlist.responses[uriB.toString()] = CLEAN_MEDIA_TEXT
        assertTrue(second.controller.start(uriB))
        waitUntil { second.controller.state.value is DownloadUiPresentation.DirectMedia }
        second.controller.confirmDirectMedia()
        waitUntil { second.controller.state.value is DownloadUiPresentation.Completed }
        assertEquals(listOf(uriB), second.created)
        assertTrue(second.coordinators.single().state.value is DownloadCoordinatorState.Completed)
        second.controller.dispose()
    }

    private class Harness(
        val controller: DownloadUiController,
        val created: MutableList<URI>,
        val coordinators: MutableList<DownloadCoordinator>,
        val fixtures: Fixtures,
    )

    private class Fixtures(
        val playlist: FakePlaylistRetriever,
        val engineFactory: FakeEngineFactory,
    )

    private fun harness(): Harness {
        val created = mutableListOf<URI>()
        val coordinators = mutableListOf<DownloadCoordinator>()
        val playlist = FakePlaylistRetriever()
        val engineFactory = FakeEngineFactory()
        val controller = DownloadUiController(
            scope = CoroutineScope(SupervisorJob()),
            coordinatorFactory = { uri ->
                created += uri
                val createdCoordinator = DownloadCoordinator(
                    sourceUri = uri,
                    referer = REFERER,
                    outputDirectory = tempFolder.root,
                    baseName = "synthetic-title",
                    playlistRetriever = playlist,
                    segmentRetriever = FakeSegmentRetriever(),
                    ioDispatcher = Dispatchers.IO,
                    engineFactory = engineFactory,
                )
                coordinators += createdCoordinator
                createdCoordinator
            },
        )
        return Harness(controller, created, coordinators, Fixtures(playlist, engineFactory))
    }

    private suspend fun waitUntil(condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + 5_000L
        while (!condition() && System.currentTimeMillis() < deadline) {
            delay(10L)
        }
        assertTrue("condition was not met before timeout", condition())
    }

    private class FakePlaylistRetriever : PlaylistRetriever {
        val responses = linkedMapOf<String, String>()
        val requested = mutableListOf<String>()
        val calls = mutableListOf<FakePlaylistCall>()
        var onNewCall: (() -> Unit)? = null

        override fun newCall(request: PlaylistTextRequest): PlaylistCall {
            val key = request.uri.toString()
            requested += key
            val text = responses[key]
            val call = FakePlaylistCall(
                if (text == null) {
                    PlaylistTextResult.Failure(PlaylistRetrievalFailure(PlaylistRetrievalError.HTTP_ERROR, 404))
                } else {
                    PlaylistTextResult.Success(text, "application/vnd.apple.mpegurl")
                },
            )
            calls += call
            onNewCall?.invoke()
            return call
        }
    }

    private class FakePlaylistCall(private val result: PlaylistTextResult) : PlaylistCall {
        var cancelled = false
        override fun execute(): PlaylistTextResult = result
        override fun cancel() {
            cancelled = true
        }
    }

    private class FakeSegmentRetriever : SegmentRetriever {
        override fun newCall(request: SegmentRequest): SegmentCall = object : SegmentCall {
            override fun execute(): SegmentFetchResult = SegmentFetchResult.Success(ByteArray(4), 4L)
            override fun cancel() = Unit
        }
    }

    private class FakeEngineFactory : EngineFactory {
        val created = mutableListOf<FakeEngine>()
        var result: SegmentDownloadResult = DEFAULT_SUCCESS
        var onProgress: (() -> Unit)? = null

        override fun create(
            retriever: SegmentRetriever,
            outputDirectory: File,
            baseName: String,
        ): DownloadEngine {
            val engine = FakeEngine(result, onProgress)
            created += engine
            return engine
        }
    }

    private class FakeEngine(
        private val result: SegmentDownloadResult,
        private val onProgress: (() -> Unit)?,
    ) : DownloadEngine {
        var cancelled = false
        var invocations = 0
        val requestedSegments = mutableListOf<String>()

        override fun progress(): DownloadProgress {
            onProgress?.invoke()
            return DownloadProgress(0, 2, 0L, null, DownloadStage.PREFLIGHT, DownloadStatus.RUNNING)
        }

        override fun cancel() {
            cancelled = true
        }

        override fun download(
            playlist: MediaPlaylist,
            view: MediaPlaylistView,
            referer: String,
        ): SegmentDownloadResult {
            invocations++
            requestedSegments += playlist.segments.map { it.uri.toString() }
            return result
        }
    }

    private companion object {
        const val REFERER = "https://vidcore.example.test/movie/1"
        val MASTER_URI = URI("https://hls.example.test/catalog/master.m3u8?sig=SYNTHETIC")
        val MID_URI = URI("https://hls.example.test/catalog/mid.m3u8")
        val DIRECT_URI = URI("https://hls.example.test/direct/index.m3u8")

        const val MASTER_TEXT = """
            #EXTM3U
            #EXT-X-STREAM-INF:BANDWIDTH=800000,RESOLUTION=640x360
            low.m3u8
            #EXT-X-STREAM-INF:BANDWIDTH=2400000,RESOLUTION=1280x720
            mid.m3u8
            #EXT-X-STREAM-INF:BANDWIDTH=5000000,RESOLUTION=1920x1080
            high.m3u8
        """

        const val CLEAN_MEDIA_TEXT = """
            #EXTM3U
            #EXT-X-PLAYLIST-TYPE:VOD
            #EXT-X-MAP:URI="init.mp4"
            #EXTINF:4.0,
            seg0.m4s
            #EXTINF:4.0,
            seg1.m4s
            #EXT-X-ENDLIST
        """

        val DEFAULT_SUCCESS: SegmentDownloadResult = SegmentDownloadResult.Success(
            File("unused.mp4"), OutputFormat.FMP4, 8L, 1,
        )
    }
}
