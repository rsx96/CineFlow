package com.cineflow.app.domain.download

import com.cineflow.app.data.download.HlsSegmentDownloadEngine
import com.cineflow.app.domain.hls.MediaPlaylist
import com.cineflow.app.domain.playlist.PlaylistCall
import com.cineflow.app.domain.playlist.PlaylistLoadFailure
import com.cineflow.app.domain.playlist.PlaylistLoadResult
import com.cineflow.app.domain.playlist.PlaylistRetriever
import com.cineflow.app.domain.playlist.PlaylistRetrievalError
import com.cineflow.app.domain.playlist.PlaylistRetrievalFailure
import com.cineflow.app.domain.playlist.PlaylistTextRequest
import com.cineflow.app.domain.playlist.PlaylistTextResult
import com.cineflow.app.domain.playlist.MediaPlaylistView
import java.io.File
import java.net.URI
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DownloadCoordinatorTest {

    @Test
    fun `master playlist exposes all quality options in source order`() = runBlocking {
        val retriever = FakePlaylistRetriever().apply {
            responses[MASTER_URI.toString()] = MASTER_TEXT
        }
        val coordinator = newCoordinator(playlistRetriever = retriever)

        val state = coordinator.load()

        val awaiting = state as DownloadCoordinatorState.AwaitingQuality
        assertEquals(listOf(0, 1, 2), awaiting.options.map { it.index })
        assertEquals(
            listOf(
                listOf("640x360", "800 kbps"),
                listOf("1280x720", "2400 kbps"),
                listOf("1920x1080", "5000 kbps"),
            ),
            awaiting.options.map { it.displayLines },
        )
    }

    @Test
    fun `master playlist does not automatically select or download anything`() = runBlocking {
        val retriever = FakePlaylistRetriever().apply {
            responses[MASTER_URI.toString()] = MASTER_TEXT
            responses[LOW_URI.toString()] = CLEAN_MEDIA_TEXT
            responses[MID_URI.toString()] = CLEAN_MEDIA_TEXT
        }
        val engineFactory = FakeEngineFactory()
        val coordinator = newCoordinator(playlistRetriever = retriever, engineFactory = engineFactory)

        val state = coordinator.load()

        assertTrue(state is DownloadCoordinatorState.AwaitingQuality)
        assertTrue(coordinator.state.value is DownloadCoordinatorState.AwaitingQuality)
        assertEquals(listOf(MASTER_URI.toString()), retriever.requested)
        assertTrue(engineFactory.created.isEmpty())
    }

    @Test
    fun `no download begins before explicit quality selection`() = runBlocking {
        val retriever = FakePlaylistRetriever().apply {
            responses[MASTER_URI.toString()] = MASTER_TEXT
            responses[MID_URI.toString()] = CLEAN_MEDIA_TEXT
        }
        val engineFactory = FakeEngineFactory()
        val coordinator = newCoordinator(playlistRetriever = retriever, engineFactory = engineFactory)

        coordinator.load()
        val stateAfterSecondLoad = coordinator.load()

        assertTrue(stateAfterSecondLoad is DownloadCoordinatorState.AwaitingQuality)
        assertTrue(engineFactory.created.isEmpty())
    }

    @Test
    fun `only the explicitly selected variant is loaded`() = runBlocking {
        val retriever = FakePlaylistRetriever().apply {
            responses[MASTER_URI.toString()] = MASTER_TEXT
            responses[LOW_URI.toString()] = CLEAN_MEDIA_TEXT
            responses[MID_URI.toString()] = CLEAN_MEDIA_TEXT
        }
        val engineFactory = FakeEngineFactory()
        val coordinator = newCoordinator(playlistRetriever = retriever, engineFactory = engineFactory)

        coordinator.load()
        val state = coordinator.selectVariant(1)

        assertTrue(state is DownloadCoordinatorState.Completed)
        assertEquals(
            listOf(MASTER_URI.toString(), MID_URI.toString()),
            retriever.requested,
        )
    }

    @Test
    fun `selected playlist and view are passed through unchanged`() = runBlocking {
        val retriever = FakePlaylistRetriever().apply {
            responses[MASTER_URI.toString()] = MASTER_TEXT
            responses[MID_URI.toString()] = CLEAN_MEDIA_TEXT
        }
        val engineFactory = FakeEngineFactory()
        val coordinator = newCoordinator(playlistRetriever = retriever, engineFactory = engineFactory)

        coordinator.load()
        coordinator.selectVariant(1)

        val engine = engineFactory.created.single()
        assertEquals(2, engine.playlist?.segments?.size)
        assertEquals(
            URI("https://hls.example.test/catalog/init.mp4"),
            engine.playlist?.initializationMap?.uri,
        )
        assertEquals(
            listOf(
                URI("https://hls.example.test/catalog/seg0.m4s"),
                URI("https://hls.example.test/catalog/seg1.m4s"),
            ),
            engine.playlist?.segments?.map { it.uri },
        )
        assertEquals(MID_URI, engine.view?.sourceUri)
        assertEquals(REFERER, engine.referer)
    }

    @Test
    fun `invalid selection produces the typed playlist failure without downloading`() = runBlocking {
        val retriever = FakePlaylistRetriever().apply {
            responses[MASTER_URI.toString()] = MASTER_TEXT
        }
        val engineFactory = FakeEngineFactory()
        val coordinator = newCoordinator(playlistRetriever = retriever, engineFactory = engineFactory)

        coordinator.load()
        val state = coordinator.selectVariant(99)

        val failure = (state as DownloadCoordinatorState.Failed).failure as CoordinatorFailure.Playlist
        assertTrue(failure.failure is PlaylistLoadFailure.InvalidSelection)
        assertTrue(engineFactory.created.isEmpty())
    }

    @Test
    fun `direct media playlist waits for explicit confirmation`() = runBlocking {
        val retriever = FakePlaylistRetriever().apply {
            responses[DIRECT_URI.toString()] = CLEAN_MEDIA_TEXT
        }
        val engineFactory = FakeEngineFactory()
        val coordinator = newCoordinator(
            sourceUri = DIRECT_URI,
            playlistRetriever = retriever,
            engineFactory = engineFactory,
        )

        val state = coordinator.load()

        val awaiting = state as DownloadCoordinatorState.AwaitingDirectMedia
        assertEquals(2, awaiting.summary.segmentCount)
        assertEquals(8.0, awaiting.summary.totalDurationSeconds ?: 0.0, 0.0001)
        assertTrue(engineFactory.created.isEmpty())
    }

    @Test
    fun `direct media confirmation uses the original parsed playlist and view`() = runBlocking {
        val retriever = FakePlaylistRetriever().apply {
            responses[DIRECT_URI.toString()] = CLEAN_MEDIA_TEXT
        }
        val engineFactory = FakeEngineFactory()
        val coordinator = newCoordinator(
            sourceUri = DIRECT_URI,
            playlistRetriever = retriever,
            engineFactory = engineFactory,
        )

        coordinator.load()
        val state = coordinator.confirmDirectMedia()

        assertTrue(state is DownloadCoordinatorState.Completed)
        val engine = engineFactory.created.single()
        assertEquals(
            URI("https://hls.example.test/direct/init.mp4"),
            engine.playlist?.initializationMap?.uri,
        )
        assertEquals(DIRECT_URI, engine.view?.sourceUri)
        assertEquals(REFERER, engine.referer)
    }

    @Test
    fun `playlist retrieval failure propagates as a typed terminal failure`() = runBlocking {
        val retriever = FakePlaylistRetriever()
        val engineFactory = FakeEngineFactory()
        val coordinator = newCoordinator(playlistRetriever = retriever, engineFactory = engineFactory)

        val state = coordinator.load()

        val failure = (state as DownloadCoordinatorState.Failed).failure as CoordinatorFailure.Playlist
        val retrieval = failure.failure as PlaylistLoadFailure.Retrieval
        assertEquals(PlaylistRetrievalError.HTTP_ERROR, retrieval.failure.error)
        assertEquals(404, retrieval.failure.status)
        assertTrue(engineFactory.created.isEmpty())
    }

    @Test
    fun `preflight rejection propagates from the real engine without writing files`() = runBlocking {
        val retriever = FakePlaylistRetriever().apply {
            responses[DIRECT_URI.toString()] = ENCRYPTED_MEDIA_TEXT
        }
        val segments = FakeSegmentRetriever()
        val coordinator = newRealEngineCoordinator(
            sourceUri = DIRECT_URI,
            playlistRetriever = retriever,
            segmentRetriever = segments,
        )

        coordinator.load()
        val state = coordinator.confirmDirectMedia()

        val failure = (state as DownloadCoordinatorState.Failed).failure as CoordinatorFailure.Download
        assertEquals(DownloadFailure.PREFLIGHT_REJECTED, failure.failure)
        assertTrue(segments.requested.isEmpty())
    }

    @Test
    fun `engine success produces the completed state`() = runBlocking {
        val retriever = FakePlaylistRetriever().apply {
            responses[DIRECT_URI.toString()] = CLEAN_MEDIA_TEXT
        }
        val coordinator = newCoordinator(
            sourceUri = DIRECT_URI,
            playlistRetriever = retriever,
        )

        coordinator.load()
        val state = coordinator.confirmDirectMedia()

        val completed = state as DownloadCoordinatorState.Completed
        assertEquals(DEFAULT_SUCCESS, completed.result)
        assertEquals(coordinator.state.value, state)
    }

    @Test
    fun `engine collision failure propagates without being misclassified`() = runBlocking {
        val collision = SegmentDownloadResult.Failure(
            DownloadFailure.DESTINATION_COLLISION,
            DownloadProgress(0, 2, 0L, null, DownloadStage.PREFLIGHT, DownloadStatus.FAILED),
        )
        val engineFactory = FakeEngineFactory().apply { result = collision }
        val retriever = FakePlaylistRetriever().apply {
            responses[DIRECT_URI.toString()] = CLEAN_MEDIA_TEXT
        }
        val coordinator = newCoordinator(
            sourceUri = DIRECT_URI,
            playlistRetriever = retriever,
            engineFactory = engineFactory,
        )

        coordinator.load()
        val state = coordinator.confirmDirectMedia()

        val failure = (state as DownloadCoordinatorState.Failed).failure as CoordinatorFailure.Download
        assertEquals(DownloadFailure.DESTINATION_COLLISION, failure.failure)
        assertEquals(1, engineFactory.created.single().calls)
    }

    @Test
    fun `cancellation during playlist retrieval propagates to the active session`() = runBlocking {
        val retriever = FakePlaylistRetriever().apply { blockingUri = MASTER_URI.toString() }
        val engineFactory = FakeEngineFactory()
        val coordinator = newCoordinator(playlistRetriever = retriever, engineFactory = engineFactory)
        val job = launch(Dispatchers.IO) { coordinator.load() }
        waitUntil { (retriever.calls.firstOrNull() as? BlockingPlaylistCall)?.started == true }

        coordinator.cancel()
        job.join()

        assertTrue((retriever.calls.single()).cancelled)
        assertEquals(DownloadCoordinatorState.Cancelled, coordinator.state.value)
        assertTrue(engineFactory.created.isEmpty())
    }

    @Test
    fun `coroutine cancellation propagates to the active session`() = runBlocking {
        val retriever = FakePlaylistRetriever().apply { blockingUri = MASTER_URI.toString() }
        val coordinator = newCoordinator(playlistRetriever = retriever)
        var rethrown: Throwable? = null
        val job = launch(Dispatchers.IO) {
            try {
                coordinator.load()
            } catch (e: CancellationException) {
                rethrown = e
                throw e
            }
        }
        waitUntil { (retriever.calls.firstOrNull() as? BlockingPlaylistCall)?.started == true }

        job.cancel()
        job.join()

        assertTrue(retriever.calls.single().cancelled)
        assertTrue(rethrown is CancellationException)
        assertEquals(DownloadCoordinatorState.Cancelled, coordinator.state.value)
    }

    @Test
    fun `cancellation during download propagates to the engine`() = runBlocking {
        val retriever = FakePlaylistRetriever().apply {
            responses[MASTER_URI.toString()] = MASTER_TEXT
            responses[MID_URI.toString()] = CLEAN_MEDIA_TEXT
        }
        val engineFactory = FakeEngineFactory().apply { blockDownload = true }
        val coordinator = newCoordinator(playlistRetriever = retriever, engineFactory = engineFactory)
        val job = launch(Dispatchers.IO) {
            coordinator.load()
            coordinator.selectVariant(1)
        }
        waitUntil { engineFactory.created.firstOrNull()?.started == true }

        coordinator.cancel()
        job.join()

        assertTrue(engineFactory.created.single().cancelled)
        assertEquals(DownloadCoordinatorState.Cancelled, coordinator.state.value)
    }

    @Test
    fun `a completed operation never reuses its session or engine`() = runBlocking {
        val retriever = FakePlaylistRetriever().apply {
            responses[MASTER_URI.toString()] = MASTER_TEXT
            responses[MID_URI.toString()] = CLEAN_MEDIA_TEXT
        }
        val engineFactory = FakeEngineFactory()
        val coordinator = newCoordinator(playlistRetriever = retriever, engineFactory = engineFactory)
        coordinator.load()
        coordinator.selectVariant(1)
        val firstEngine = engineFactory.created.single()
        val requestCount = retriever.requested.size

        val afterReload = coordinator.load()
        coordinator.confirmDirectMedia()
        coordinator.selectVariant(0)

        assertTrue(afterReload is DownloadCoordinatorState.Completed)
        assertTrue(coordinator.state.value is DownloadCoordinatorState.Completed)
        assertEquals(1, engineFactory.created.size)
        assertTrue(engineFactory.created.single() === firstEngine)
        assertEquals(requestCount, retriever.requested.size)
    }

    @Test
    fun `no automatic selection occurs on a failure path`() = runBlocking {
        val retriever = FakePlaylistRetriever()
        val engineFactory = FakeEngineFactory()
        val coordinator = newCoordinator(playlistRetriever = retriever, engineFactory = engineFactory)

        val failed = coordinator.load()
        val afterSelect = coordinator.selectVariant(0)
        val afterConfirm = coordinator.confirmDirectMedia()

        assertTrue(failed is DownloadCoordinatorState.Failed)
        assertEquals(failed, afterSelect)
        assertEquals(failed, afterConfirm)
        assertTrue(engineFactory.created.isEmpty())
    }

    @Test
    fun `cancellation before operation starts prevents any request`() = runBlocking {
        val retriever = FakePlaylistRetriever().apply {
            responses[MASTER_URI.toString()] = MASTER_TEXT
        }
        val engineFactory = FakeEngineFactory()
        val coordinator = newCoordinator(playlistRetriever = retriever, engineFactory = engineFactory)

        coordinator.cancel()
        val state = coordinator.load()

        assertEquals(DownloadCoordinatorState.Cancelled, state)
        assertTrue(retriever.calls.isEmpty())
        assertTrue(engineFactory.created.isEmpty())
    }

    @Test
    fun `cancellation during playlist call creation prevents any request from executing`() = runBlocking {
        val retriever = FakePlaylistRetriever().apply {
            responses[MASTER_URI.toString()] = MASTER_TEXT
        }
        lateinit var coordinator: DownloadCoordinator
        retriever.onNewCall = { coordinator.cancel() }
        coordinator = newCoordinator(playlistRetriever = retriever)

        val state = coordinator.load()

        assertEquals(DownloadCoordinatorState.Cancelled, state)
        val call = retriever.calls.single()
        assertTrue(call.cancelled)
        assertFalse(call.executed)
    }

    @Test
    fun `cancellation during engine creation prevents download from starting`() = runBlocking {
        val retriever = FakePlaylistRetriever().apply {
            responses[MASTER_URI.toString()] = MASTER_TEXT
            responses[MID_URI.toString()] = CLEAN_MEDIA_TEXT
        }
        val engineFactory = FakeEngineFactory()
        lateinit var coordinator: DownloadCoordinator
        engineFactory.onCreate = { coordinator.cancel() }
        coordinator = newCoordinator(playlistRetriever = retriever, engineFactory = engineFactory)

        coordinator.load()
        val state = coordinator.selectVariant(1)

        assertEquals(DownloadCoordinatorState.Cancelled, state)
        val engine = engineFactory.created.single()
        assertTrue(engine.cancelled)
        assertEquals(0, engine.invocations)
        assertEquals(0, engine.calls)
    }

    @Test
    fun `cancellation after engine assignment before download prevents work`() = runBlocking {
        val retriever = FakePlaylistRetriever().apply {
            responses[DIRECT_URI.toString()] = CLEAN_MEDIA_TEXT
        }
        val engineFactory = FakeEngineFactory()
        lateinit var coordinator: DownloadCoordinator
        engineFactory.onProgress = { coordinator.cancel() }
        coordinator = newCoordinator(
            sourceUri = DIRECT_URI,
            playlistRetriever = retriever,
            engineFactory = engineFactory,
        )

        coordinator.load()
        val state = coordinator.confirmDirectMedia()

        assertEquals(DownloadCoordinatorState.Cancelled, state)
        val engine = engineFactory.created.single()
        assertTrue(engine.cancelled)
        assertEquals(0, engine.invocations)
        assertEquals(0, engine.calls)
    }

    @Test
    fun `cancellation during variant retrieval reaches the active call`() = runBlocking {
        val retriever = FakePlaylistRetriever().apply {
            responses[MASTER_URI.toString()] = MASTER_TEXT
            responses[MID_URI.toString()] = CLEAN_MEDIA_TEXT
            blockingUri = MID_URI.toString()
        }
        val engineFactory = FakeEngineFactory()
        val coordinator = newCoordinator(playlistRetriever = retriever, engineFactory = engineFactory)
        val job = launch(Dispatchers.IO) {
            coordinator.load()
            coordinator.selectVariant(1)
        }
        waitUntil { (retriever.calls.lastOrNull() as? BlockingPlaylistCall)?.started == true }

        coordinator.cancel()
        job.join()

        assertTrue((retriever.calls.last()).cancelled)
        assertTrue(engineFactory.created.isEmpty())
        assertEquals(DownloadCoordinatorState.Cancelled, coordinator.state.value)
    }

    @Test
    fun `explicit cancellation after playlist completion blocks later selection`() = runBlocking {
        val retriever = FakePlaylistRetriever().apply {
            responses[MASTER_URI.toString()] = MASTER_TEXT
            responses[MID_URI.toString()] = CLEAN_MEDIA_TEXT
        }
        val engineFactory = FakeEngineFactory()
        val coordinator = newCoordinator(playlistRetriever = retriever, engineFactory = engineFactory)
        assertTrue(coordinator.load() is DownloadCoordinatorState.AwaitingQuality)

        coordinator.cancel()
        val state = coordinator.selectVariant(1)

        assertEquals(DownloadCoordinatorState.Cancelled, state)
        assertEquals(listOf(MASTER_URI.toString()), retriever.requested)
        assertTrue(engineFactory.created.isEmpty())
    }

    @Test
    fun `late playlist success cannot replace cancelled state`() = runBlocking {
        val retriever = FakePlaylistRetriever().apply {
            responses[MASTER_URI.toString()] = MASTER_TEXT
            blockingUri = MASTER_URI.toString()
            blockingReturns = PlaylistTextResult.Success(MASTER_TEXT, "application/vnd.apple.mpegurl")
        }
        val engineFactory = FakeEngineFactory()
        val coordinator = newCoordinator(playlistRetriever = retriever, engineFactory = engineFactory)
        val job = launch(Dispatchers.IO) { coordinator.load() }
        waitUntil { (retriever.calls.firstOrNull() as? BlockingPlaylistCall)?.started == true }

        coordinator.cancel()
        job.join()

        assertEquals(DownloadCoordinatorState.Cancelled, coordinator.state.value)
        assertTrue(engineFactory.created.isEmpty())
    }

    private suspend fun waitUntil(condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + 5_000L
        while (!condition() && System.currentTimeMillis() < deadline) {
            delay(10L)
        }
        assertTrue("condition was not met before timeout", condition())
    }

    private fun newRealEngineCoordinator(
        sourceUri: URI = DIRECT_URI,
        playlistRetriever: PlaylistRetriever,
        segmentRetriever: SegmentRetriever,
    ): DownloadCoordinator = DownloadCoordinator(
        sourceUri = sourceUri,
        referer = REFERER,
        outputDirectory = File("unused-output-directory"),
        baseName = "synthetic-title",
        playlistRetriever = playlistRetriever,
        segmentRetriever = segmentRetriever,
        engineFactory = EngineFactory { retriever, directory, name ->
            RealEngineAdapter(retriever, directory, name)
        },
    )

    @Test
    fun `progress callback updates downloading state and cannot regress completion`() = runBlocking {
        val retriever = FakePlaylistRetriever().apply {
            responses[DIRECT_URI.toString()] = CLEAN_MEDIA_TEXT
        }
        val engineFactory = FakeEngineFactory().apply { blockDownload = true }
        val coordinator = newCoordinator(
            sourceUri = DIRECT_URI,
            playlistRetriever = retriever,
            engineFactory = engineFactory,
        )
        val job = launch(Dispatchers.IO) { coordinator.confirmDirectMediaAfterLoad() }
        waitUntil { engineFactory.created.firstOrNull()?.started == true }
        val engine = engineFactory.created.single()
        val update = DownloadProgress(1, 2, 4L, 8L, DownloadStage.SEGMENTS, DownloadStatus.RUNNING)

        engine.emit(update)
        waitUntil { coordinator.state.value == DownloadCoordinatorState.Downloading(update) }
        engine.release()
        waitUntil { coordinator.state.value is DownloadCoordinatorState.Completed }

        engine.emit(update.copy(completedSegments = 0, status = DownloadStatus.RUNNING))
        assertTrue(coordinator.state.value is DownloadCoordinatorState.Completed)
        assertTrue(engine.registrations >= 2)
        job.join()
    }

    @Test
    fun `late progress cannot replace cancelled or failed terminal state`() = runBlocking {
        val cancelledRetriever = FakePlaylistRetriever().apply {
            responses[DIRECT_URI.toString()] = CLEAN_MEDIA_TEXT
        }
        val cancelledFactory = FakeEngineFactory().apply { blockDownload = true }
        val cancelledCoordinator = newCoordinator(
            sourceUri = DIRECT_URI,
            playlistRetriever = cancelledRetriever,
            engineFactory = cancelledFactory,
        )
        val cancelledJob = launch(Dispatchers.IO) { cancelledCoordinator.confirmDirectMediaAfterLoad() }
        waitUntil { cancelledFactory.created.firstOrNull()?.started == true }
        cancelledCoordinator.cancel()
        cancelledJob.join()
        val update = DownloadProgress(1, 2, 4L, 8L, DownloadStage.SEGMENTS, DownloadStatus.RUNNING)
        cancelledFactory.created.single().emit(update)
        assertEquals(DownloadCoordinatorState.Cancelled, cancelledCoordinator.state.value)

        val failedFactory = FakeEngineFactory().apply {
            blockDownload = true
            result = SegmentDownloadResult.Failure(
                DownloadFailure.HTTP_ERROR,
                DownloadProgress(0, 2, 0L, null, DownloadStage.SEGMENTS, DownloadStatus.FAILED),
            )
        }
        val failedRetriever = FakePlaylistRetriever().apply {
            responses[DIRECT_URI.toString()] = CLEAN_MEDIA_TEXT
        }
        val failedCoordinator = newCoordinator(
            sourceUri = DIRECT_URI,
            playlistRetriever = failedRetriever,
            engineFactory = failedFactory,
        )
        val failedJob = launch(Dispatchers.IO) { failedCoordinator.confirmDirectMediaAfterLoad() }
        waitUntil { failedFactory.created.firstOrNull()?.started == true }
        failedFactory.created.single().release()
        failedJob.join()
        assertTrue(failedCoordinator.state.value is DownloadCoordinatorState.Failed)
        failedFactory.created.single().emit(update)
        assertTrue(failedCoordinator.state.value is DownloadCoordinatorState.Failed)
    }

    private suspend fun DownloadCoordinator.confirmDirectMediaAfterLoad() {
        load()
        confirmDirectMedia()
    }

    private fun newCoordinator(
        sourceUri: URI = MASTER_URI,
        playlistRetriever: PlaylistRetriever = FakePlaylistRetriever(),
        engineFactory: EngineFactory = FakeEngineFactory(),
        referer: String = REFERER,
        outputDirectory: File = File("unused-output-directory"),
        baseName: String = "synthetic-title",
    ): DownloadCoordinator = DownloadCoordinator(
        sourceUri = sourceUri,
        referer = referer,
        outputDirectory = outputDirectory,
        baseName = baseName,
        playlistRetriever = playlistRetriever,
        segmentRetriever = FakeSegmentRetriever(),
        engineFactory = engineFactory,
    )

    private class FakePlaylistRetriever : PlaylistRetriever {
        val responses = linkedMapOf<String, String>()
        val requested = mutableListOf<String>()
        val calls = mutableListOf<FakePlaylistCall>()
        var blockingUri: String? = null
        var blockingReturns: PlaylistTextResult = PlaylistTextResult.Failure(
            PlaylistRetrievalFailure(PlaylistRetrievalError.CANCELLED),
        )
        var onNewCall: (() -> Unit)? = null

        override fun newCall(request: PlaylistTextRequest): PlaylistCall {
            onNewCall?.invoke()
            val key = request.uri.toString()
            requested += key
            val call = if (key == blockingUri) {
                BlockingPlaylistCall(blockingReturns)
            } else {
                val text = responses[key]
                if (text == null) {
                    FakePlaylistCall(
                        PlaylistTextResult.Failure(
                            PlaylistRetrievalFailure(PlaylistRetrievalError.HTTP_ERROR, 404),
                        ),
                    )
                } else {
                    FakePlaylistCall(PlaylistTextResult.Success(text, "application/vnd.apple.mpegurl"))
                }
            }
            calls += call
            return call
        }
    }

    private open class FakePlaylistCall(private val result: PlaylistTextResult) : PlaylistCall {
        var cancelled = false
        @Volatile var executed = false
        override fun execute(): PlaylistTextResult {
            executed = true
            return result
        }
        override fun cancel() {
            cancelled = true
        }
    }

    private class BlockingPlaylistCall(private val result: PlaylistTextResult) : FakePlaylistCall(result) {
        private val latch = CountDownLatch(1)
        @Volatile var started = false

        override fun execute(): PlaylistTextResult {
            started = true
            executed = true
            latch.await(10, TimeUnit.SECONDS)
            return result
        }

        override fun cancel() {
            super.cancel()
            latch.countDown()
        }
    }

    private class FakeSegmentRetriever : SegmentRetriever {
        val requested = mutableListOf<String>()
        override fun newCall(request: SegmentRequest): SegmentCall {
            requested += request.uri.toString()
            return object : SegmentCall {
                override fun execute() = SegmentFetchResult.Success(ByteArray(4), 4L)
                override fun cancel() = Unit
            }
        }
    }

    private class FakeEngineFactory : EngineFactory {
        val created = mutableListOf<FakeEngine>()
        var result: SegmentDownloadResult = DEFAULT_SUCCESS
        var blockDownload: Boolean = false
        var onCreate: (() -> Unit)? = null
        var onProgress: (() -> Unit)? = null

        override fun create(
            retriever: SegmentRetriever,
            outputDirectory: File,
            baseName: String,
        ): DownloadEngine {
            onCreate?.invoke()
            val engine = FakeEngine(result, blockDownload, onProgress)
            created += engine
            return engine
        }
    }

    private class RealEngineAdapter(
        retriever: SegmentRetriever,
        outputDirectory: File,
        baseName: String,
    ) : DownloadEngine {
        private val delegate = HlsSegmentDownloadEngine(retriever, outputDirectory, baseName)
        override fun progress(): DownloadProgress = delegate.progress()
        override fun cancel() = delegate.cancel()
        override fun download(
            playlist: MediaPlaylist,
            view: MediaPlaylistView,
            referer: String,
        ): SegmentDownloadResult = delegate.download(playlist, view, referer)
    }

    private class FakeEngine(
        private val result: SegmentDownloadResult,
        private val blockDownload: Boolean,
        private val onProgress: (() -> Unit)? = null,
    ) : DownloadEngine {
        var cancelled = false
        @Volatile var cancelAccepted = false
        var invocations = 0
        var calls = 0
        var playlist: MediaPlaylist? = null
        var view: MediaPlaylistView? = null
        var referer: String? = null
        @Volatile var started = false
        var listener: ((DownloadProgress) -> Unit)? = null
        var registrations = 0
        private val latch = CountDownLatch(1)

        override fun setProgressListener(listener: (DownloadProgress) -> Unit) {
            this.listener = listener
            registrations++
        }

        fun emit(progress: DownloadProgress) {
            listener?.invoke(progress)
        }

        fun release() {
            latch.countDown()
        }

        override fun progress(): DownloadProgress {
            onProgress?.invoke()
            return DownloadProgress(0, 2, 0L, null, DownloadStage.PREFLIGHT, DownloadStatus.RUNNING)
        }

        override fun cancel() {
            cancelled = true
            cancelAccepted = true
            latch.countDown()
        }

        override fun download(
            playlist: MediaPlaylist,
            view: MediaPlaylistView,
            referer: String,
        ): SegmentDownloadResult {
            invocations++
            if (cancelAccepted) return SegmentDownloadResult.Failure(
                DownloadFailure.CANCELLED,
                progress(),
            )
            calls++
            this.playlist = playlist
            this.view = view
            this.referer = referer
            if (blockDownload) {
                started = true
                latch.await(10, TimeUnit.SECONDS)
            }
            return result
        }
    }

    @Test
    fun `single option master downloads only that variant after explicit selection`() = runBlocking {
        val only = URI("https://hls.example.test/catalog/only.m3u8")
        val master = """
            #EXTM3U
            #EXT-X-STREAM-INF:BANDWIDTH=900000,RESOLUTION=640x360
            only.m3u8
        """.trimIndent()
        val retriever = FakePlaylistRetriever().apply {
            responses[MASTER_URI.toString()] = master
            responses[only.toString()] = CLEAN_MEDIA_TEXT
        }
        val engineFactory = FakeEngineFactory()
        val coordinator = newCoordinator(playlistRetriever = retriever, engineFactory = engineFactory)

        val awaiting = coordinator.load() as DownloadCoordinatorState.AwaitingQuality
        assertEquals(1, awaiting.options.size)
        assertTrue(engineFactory.created.isEmpty())

        val state = coordinator.selectVariant(0)

        assertTrue(state is DownloadCoordinatorState.Completed)
        assertEquals(listOf(MASTER_URI.toString(), only.toString()), retriever.requested)
        assertEquals(only, engineFactory.created.single().view?.sourceUri)
    }

    @Test
    fun `duplicate resolutions with different bandwidths download exactly one variant`() = runBlocking {
        val first = URI("https://hls.example.test/catalog/first.m3u8")
        val second = URI("https://hls.example.test/catalog/second.m3u8")
        val master = """
            #EXTM3U
            #EXT-X-STREAM-INF:BANDWIDTH=2400000,RESOLUTION=1280x720
            first.m3u8
            #EXT-X-STREAM-INF:BANDWIDTH=3074000,RESOLUTION=1280x720
            second.m3u8
        """.trimIndent()
        val retriever = FakePlaylistRetriever().apply {
            responses[MASTER_URI.toString()] = master
            responses[first.toString()] = CLEAN_MEDIA_TEXT
            responses[second.toString()] = CLEAN_MEDIA_TEXT
        }
        val engineFactory = FakeEngineFactory()
        val coordinator = newCoordinator(playlistRetriever = retriever, engineFactory = engineFactory)

        val awaiting = coordinator.load() as DownloadCoordinatorState.AwaitingQuality
        assertEquals(2, awaiting.options.size)
        assertTrue(awaiting.options[0].displayLines != awaiting.options[1].displayLines)

        val state = coordinator.selectVariant(1)

        assertTrue(state is DownloadCoordinatorState.Completed)
        assertEquals(listOf(MASTER_URI.toString(), second.toString()), retriever.requested)
        assertEquals(second, engineFactory.created.single().view?.sourceUri)
    }

    private companion object {
        const val REFERER = "https://vidcore.example.test/movie/1"
        val MASTER_URI = URI("https://hls.example.test/catalog/master.m3u8?sig=SYNTHETIC")
        val LOW_URI = URI("https://hls.example.test/catalog/low.m3u8")
        val MID_URI = URI("https://hls.example.test/catalog/mid.m3u8")
        val HIGH_URI = URI("https://hls.example.test/catalog/high.m3u8")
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
            #EXT-X-MEDIA-SEQUENCE:0
            #EXT-X-PLAYLIST-TYPE:VOD
            #EXT-X-MAP:URI="init.mp4"
            #EXTINF:4.0,
            seg0.m4s
            #EXTINF:4.0,
            seg1.m4s
            #EXT-X-ENDLIST
        """

        const val ENCRYPTED_MEDIA_TEXT = """
            #EXTM3U
            #EXT-X-PLAYLIST-TYPE:VOD
            #EXT-X-KEY:METHOD=AES-128,URI="key.bin"
            #EXT-X-MAP:URI="init.mp4"
            #EXTINF:4.0,
            seg0.m4s
            #EXT-X-ENDLIST
        """

        val DEFAULT_SUCCESS: SegmentDownloadResult = SegmentDownloadResult.Success(
            outputFile = File("unused-output-directory/synthetic-title.mp4"),
            format = OutputFormat.FMP4,
            bytesWritten = 8L,
            segmentCount = 2,
        )
    }
}
