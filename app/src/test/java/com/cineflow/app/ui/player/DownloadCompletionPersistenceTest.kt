package com.cineflow.app.ui.player

import com.cineflow.app.ui.download.*
import com.cineflow.app.data.download.DefaultDownloadRepository
import com.cineflow.app.data.download.DownloadRepository
import com.cineflow.app.data.download.DownloadResult
import com.cineflow.app.data.download.DownloadStorage
import com.cineflow.app.domain.download.DownloadCoordinator
import com.cineflow.app.domain.download.DownloadEngine
import com.cineflow.app.domain.download.DownloadFailure
import com.cineflow.app.domain.download.DownloadMediaType
import com.cineflow.app.domain.download.DownloadProgress
import com.cineflow.app.domain.download.DownloadStage
import com.cineflow.app.domain.download.DownloadStatus
import com.cineflow.app.domain.download.EngineFactory
import com.cineflow.app.domain.download.OutputFormat
import com.cineflow.app.domain.download.SegmentDownloadResult
import com.cineflow.app.domain.hls.MediaPlaylist
import com.cineflow.app.domain.playlist.MediaPlaylistView
import com.cineflow.app.domain.playlist.PlaylistCall
import com.cineflow.app.domain.playlist.PlaylistRetriever
import com.cineflow.app.domain.playlist.PlaylistTextRequest
import com.cineflow.app.domain.playlist.PlaylistTextResult
import com.cineflow.app.playback.model.MoviePlaybackRequest
import com.cineflow.app.playback.model.PlaybackRequest
import com.cineflow.app.playback.model.SelectedEpisode
import java.io.File
import java.net.URI
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class DownloadCompletionPersistenceTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private val sourceUri = URI("https://hls.example.test/source/index.m3u8")

    private class FakeStorage : DownloadStorage {
        var raw: String? = null
        var marker: String? = null
        var failWrites = false
        override fun readRaw(): String? = raw
        override fun writeRaw(json: String) {
            if (failWrites) throw IllegalStateException("storage unavailable")
            raw = json
        }
        override fun readMarker(): String? = marker
        override suspend fun commitWithMarker(json: String, markerValue: String) {
            if (failWrites) throw IllegalStateException("storage unavailable")
            raw = json
            marker = markerValue
        }
    }

    private class FakePlaylistRetriever : PlaylistRetriever {
        override fun newCall(request: PlaylistTextRequest): PlaylistCall = object : PlaylistCall {
            override fun execute(): PlaylistTextResult = PlaylistTextResult.Success(
                """
                    #EXTM3U
                    #EXT-X-PLAYLIST-TYPE:VOD
                    #EXT-X-MAP:URI="init.mp4"
                    #EXTINF:4.0,
                    seg0.m4s
                    #EXT-X-ENDLIST
                """.trimIndent(),
                "application/vnd.apple.mpegurl",
            )
            override fun cancel() = Unit
        }
    }

    private class FakeEngine(private val result: SegmentDownloadResult) : DownloadEngine {
        override fun progress() = DownloadProgress(0, 1, 0L, null, DownloadStage.PREFLIGHT, DownloadStatus.RUNNING)
        override fun setProgressListener(listener: (DownloadProgress) -> Unit) = Unit
        override fun cancel() = Unit
        override fun download(
            playlist: MediaPlaylist,
            view: MediaPlaylistView,
            referer: String,
        ): SegmentDownloadResult = result
    }

    private fun success(baseName: String, bytes: Long = 1_234L) = SegmentDownloadResult.Success(
        File(tempFolder.root, "$baseName.mp4"), OutputFormat.FMP4, bytes, 1,
    )

    private fun harness(
        request: PlaybackRequest,
        result: SegmentDownloadResult,
        onCompleted: (SegmentDownloadResult.Success, DownloadRepository) -> Unit = { _, _ -> },
    ): Pair<DownloadUiController, DownloadRepository> {
        val storage = FakeStorage()
        val repository = DefaultDownloadRepository(storage, ioDispatcher = Dispatchers.IO)
        val controller = DownloadUiController(
            scope = CoroutineScope(SupervisorJob()),
            coordinatorFactory = { uri ->
                DownloadCoordinator(
                    sourceUri = uri,
                    referer = "https://vidcore.example.test/source",
                    outputDirectory = tempFolder.root,
                    baseName = "movie-101",
                    playlistRetriever = FakePlaylistRetriever(),
                    segmentRetriever = newCallFake(),
                    ioDispatcher = Dispatchers.IO,
                    engineFactory = EngineFactory { _, _, _ -> FakeEngine(result) },
                )
            },
            onCompleted = { finalized -> onCompleted(finalized, repository) },
        )
        return controller to repository
    }

    private fun newCallFake() = object : com.cineflow.app.domain.download.SegmentRetriever {
        override fun newCall(request: com.cineflow.app.domain.download.SegmentRequest) =
            object : com.cineflow.app.domain.download.SegmentCall {
                override fun execute() = com.cineflow.app.domain.download.SegmentFetchResult.Success(
                    ByteArray(4), 4L,
                )
                override fun cancel() = Unit
            }
    }

    private fun movieRequest() = PlaybackRequest.Movie(
        MoviePlaybackRequest(101, "Sample Movie", "2020-01-01", null, "/poster.jpg", null, 90),
    )

    private fun episodeRequest() = PlaybackRequest.TvEpisode(
        SelectedEpisode(202, 2, 3, 4, "Sample Show", null, "Episode Three", null, null, null, null),
    )

    private suspend fun waitUntil(condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + 5_000L
        while (!condition() && System.currentTimeMillis() < deadline) delay(10L)
        assertTrue("condition was not met before timeout", condition())
    }

    @Test
    fun `successful movie download creates one accurate record`() = runBlocking {
        val request = movieRequest()
        val result = success("movie-101", 1_234L)
        val recorded = mutableListOf<com.cineflow.app.domain.download.DownloadedItem>()
        val (controller, _) = harness(request, result) { finalized, repository ->
            completedDownloadItem(request, finalized, 555L)?.let { item ->
                runBlocking { repository.add(item) }
                recorded += item
            }
        }

        controller.start(sourceUri)
        waitUntil { controller.state.value is DownloadUiPresentation.DirectMedia }
        controller.confirmDirectMedia()
        waitUntil { controller.state.value is DownloadUiPresentation.Completed }

        assertEquals(1, recorded.size)
        val record = recorded.single()
        assertEquals(DownloadMediaType.MOVIE, record.mediaType)
        assertEquals(101, record.contentId)
        assertEquals("movie-101", record.fileName)
        assertEquals("FMP4", record.format)
        assertEquals(1_234L, record.sizeBytes)
        assertEquals(555L, record.completedAtMillis)
        assertEquals("Sample Movie", record.title)
        assertEquals("/poster.jpg", record.posterPath)
        assertNull(record.qualityIndex)
        assertNull(record.seasonNumber)
        assertNull(record.episodeNumber)
        assertEquals(result.outputFile.nameWithoutExtension, record.fileName)
        assertEquals(result.bytesWritten, record.sizeBytes)
        controller.dispose()
    }

    @Test
    fun `successful tv episode download creates one record with season and episode`() = runBlocking {
        val request = episodeRequest()
        val recorded = mutableListOf<com.cineflow.app.domain.download.DownloadedItem>()
        val (controller, _) = harness(request, success("tv-202-s2-e3")) { finalized, _ ->
            completedDownloadItem(request, finalized, 777L)?.let { recorded += it }
        }

        controller.start(sourceUri)
        waitUntil { controller.state.value is DownloadUiPresentation.DirectMedia }
        controller.confirmDirectMedia()
        waitUntil { controller.state.value is DownloadUiPresentation.Completed }

        val record = recorded.single()
        assertEquals(DownloadMediaType.TV_EPISODE, record.mediaType)
        assertEquals(202, record.contentId)
        assertEquals(2, record.seasonNumber)
        assertEquals(3, record.episodeNumber)
        assertEquals("tv-202-s2-e3", record.id)
        controller.dispose()
    }

    @Test
    fun `no record is created before completion or on cancellation and failure`() = runBlocking {
        val calls = AtomicInteger()
        val request = movieRequest()
        val cancelled = harness(request, success("movie-101")) { _, _ -> calls.incrementAndGet() }
        cancelled.first.start(sourceUri)
        waitUntil { cancelled.first.state.value is DownloadUiPresentation.DirectMedia }
        assertEquals(0, calls.get())
        cancelled.first.cancel()
        waitUntil { cancelled.first.state.value is DownloadUiPresentation.Cancelled }
        assertEquals(0, calls.get())

        val failure = SegmentDownloadResult.Failure(
            DownloadFailure.DESTINATION_COLLISION,
            DownloadProgress(0, 1, 0L, null, DownloadStage.PREFLIGHT, DownloadStatus.FAILED),
        )
        val failed = harness(request, failure) { _, _ -> calls.incrementAndGet() }
        failed.first.start(sourceUri)
        waitUntil { failed.first.state.value is DownloadUiPresentation.DirectMedia }
        failed.first.confirmDirectMedia()
        waitUntil { failed.first.state.value is DownloadUiPresentation.Failed }
        assertEquals(0, calls.get())
        cancelled.first.dispose()
        failed.first.dispose()
    }

    @Test
    fun `repository failure does not invalidate a successful download`() = runBlocking {
        val storage = FakeStorage().apply { failWrites = true }
        val repository = DefaultDownloadRepository(storage, ioDispatcher = Dispatchers.IO)
        val request = movieRequest()
        var persisted: DownloadResult<Unit>? = null
        val controller = DownloadUiController(
            scope = CoroutineScope(SupervisorJob()),
            coordinatorFactory = { uri ->
                DownloadCoordinator(
                    sourceUri = uri,
                    referer = "https://vidcore.example.test/source",
                    outputDirectory = tempFolder.root,
                    baseName = "movie-101",
                    playlistRetriever = FakePlaylistRetriever(),
                    segmentRetriever = newCallFake(),
                    ioDispatcher = Dispatchers.IO,
                    engineFactory = EngineFactory { _, _, _ -> FakeEngine(success("movie-101")) },
                )
            },
            onCompleted = { finalized ->
                val item = completedDownloadItem(request, finalized, 1L)!!
                persisted = runBlocking { repository.add(item) }
            },
        )

        controller.start(sourceUri)
        waitUntil { controller.state.value is DownloadUiPresentation.DirectMedia }
        controller.confirmDirectMedia()
        waitUntil { controller.state.value is DownloadUiPresentation.Completed }

        assertTrue(persisted is DownloadResult.Failure)
        assertTrue(controller.state.value is DownloadUiPresentation.Completed)
        controller.dispose()
    }

    @Test
    fun `completion callback fires once and repeated completion is idempotent`() = runBlocking {
        val calls = AtomicInteger()
        val request = movieRequest()
        val (controller, _) = harness(request, success("movie-101")) { _, _ -> calls.incrementAndGet() }

        controller.start(sourceUri)
        waitUntil { controller.state.value is DownloadUiPresentation.DirectMedia }
        controller.confirmDirectMedia()
        waitUntil { calls.get() == 1 }
        delay(50L)

        assertEquals(1, calls.get())
        assertTrue(controller.state.value is DownloadUiPresentation.Completed)
        controller.dispose()
    }

    @Test
    fun `callback exceptions do not alter completion presentation`() = runBlocking {
        val request = movieRequest()
        val controller = DownloadUiController(
            scope = CoroutineScope(SupervisorJob()),
            coordinatorFactory = { uri ->
                DownloadCoordinator(
                    sourceUri = uri,
                    referer = "https://vidcore.example.test/source",
                    outputDirectory = tempFolder.root,
                    baseName = "movie-101",
                    playlistRetriever = FakePlaylistRetriever(),
                    segmentRetriever = newCallFake(),
                    ioDispatcher = Dispatchers.IO,
                    engineFactory = EngineFactory { _, _, _ -> FakeEngine(success("movie-101")) },
                )
            },
            onCompleted = { throw IllegalStateException("catalog unavailable") },
        )

        controller.start(sourceUri)
        waitUntil { controller.state.value is DownloadUiPresentation.DirectMedia }
        controller.confirmDirectMedia()
        waitUntil { controller.state.value is DownloadUiPresentation.Completed }
        assertTrue(controller.state.value is DownloadUiPresentation.Completed)
        controller.dispose()
    }

    @Test
    fun `completedDownloadItem keeps optional metadata null when unavailable`() {
        val request = PlaybackRequest.Movie(
            MoviePlaybackRequest(303, "No Poster", null, null, null, null, null),
        )
        val item = completedDownloadItem(request, success("movie-303"), 9L)

        assertNull(item!!.posterPath)
        assertNull(item.qualityIndex)
        assertEquals("No Poster", item.title)
    }

    @Test
    fun `completedDownloadItem rejects a filename that does not match content identity`() {
        val item = completedDownloadItem(movieRequest(), success("tv-999-s1-e1"), 9L)
        assertNull(item)
    }

    @Test
    fun `collision failure leaves the catalog empty`() = runBlocking {
        val storage = FakeStorage()
        val repository = DefaultDownloadRepository(storage, ioDispatcher = Dispatchers.IO)
        val failure = SegmentDownloadResult.Failure(
            DownloadFailure.DESTINATION_COLLISION,
            DownloadProgress(0, 1, 0L, null, DownloadStage.PREFLIGHT, DownloadStatus.FAILED),
        )
        val (controller, _) = harness(movieRequest(), failure)
        controller.start(sourceUri)
        waitUntil { controller.state.value is DownloadUiPresentation.DirectMedia }
        controller.confirmDirectMedia()
        waitUntil { controller.state.value is DownloadUiPresentation.Failed }

        repository.load()
        assertTrue(repository.items.value.isEmpty())
        assertFalse(storage.raw != null)
        controller.dispose()
    }
}
