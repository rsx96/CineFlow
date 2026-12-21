package com.cineflow.app.data.download

import com.cineflow.app.data.download.Fmp4IndexWriter
import com.cineflow.app.data.download.IndexOutcome
import com.cineflow.app.domain.download.DownloadFailure
import com.cineflow.app.domain.download.DownloadProgress
import com.cineflow.app.domain.download.DownloadStage
import com.cineflow.app.domain.download.DownloadStatus
import com.cineflow.app.domain.download.SegmentDownloadResult
import com.cineflow.app.domain.download.OutputFormat
import com.cineflow.app.domain.download.SegmentFetchError
import com.cineflow.app.domain.download.SegmentFetchFailure
import com.cineflow.app.domain.download.SegmentFetchResult
import com.cineflow.app.domain.download.SegmentRequest
import com.cineflow.app.domain.download.SegmentRetriever
import com.cineflow.app.domain.download.SegmentCall
import com.cineflow.app.domain.hls.HlsMediaPlaylistParser
import com.cineflow.app.domain.hls.IssueCode
import com.cineflow.app.domain.hls.MediaPlaylist
import com.cineflow.app.domain.playlist.HlsPlaylistSession
import com.cineflow.app.domain.playlist.MediaPlaylistView
import com.cineflow.app.domain.playlist.PlaylistLoadResult
import com.cineflow.app.domain.playlist.PlaylistRetriever
import com.cineflow.app.domain.playlist.PlaylistTextRequest
import com.cineflow.app.domain.playlist.PlaylistTextResult
import com.cineflow.app.domain.playlist.PlaylistCall
import java.io.File
import java.net.URI
import java.nio.file.Files
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class HlsSegmentDownloadEngineTest {

    private lateinit var directory: File
    private val uri = URI("https://cdn.example.test/hls/index.m3u8?sig=SYNTHETIC_TOKEN")
    private val referer = "https://vidcore.example.test/movie/1263337"

    @Before
    fun setUp() {
        directory = Files.createTempDirectory("hls-engine-test-").toFile()
    }

    @After
    fun tearDown() {
        directory.deleteRecursively()
    }

    private class TextRetriever(private val text: String) : PlaylistRetriever {
        override fun newCall(request: PlaylistTextRequest): PlaylistCall = object : PlaylistCall {
            override fun execute() = PlaylistTextResult.Success(text, "application/vnd.apple.mpegurl")
            override fun cancel() = Unit
        }
    }

    private fun parseAndView(text: String): Pair<MediaPlaylist, MediaPlaylistView> {
        val parsed = HlsMediaPlaylistParser.parse(text, uri)
        val result = HlsPlaylistSession(TextRetriever(text), referer).load(uri)
        val view = if (result is PlaylistLoadResult.DirectMedia) {
            result.view
        } else {
            MediaPlaylistView(
                sourceUri = uri,
                playlistType = parsed.playlistType,
                isLive = !parsed.hasEndList,
                segmentCount = parsed.segments.size,
                totalDurationSeconds = null,
                containerHints = emptySet(),
                hasInitializationMap = parsed.initializationMap != null,
                hasByteRanges = false,
                encryptionMethods = emptySet(),
                encryptionSupported = !parsed.issues.any {
                    it.code == IssueCode.UNSUPPORTED_KEY_METHOD || it.code == IssueCode.UNSUPPORTED_KEY_FORMAT
                },
                unsupportedFeatureCodes = parsed.issues.map { it.code },
            )
        }
        return parsed to view
    }

    private class SegmentFake(
        private val delays: Map<String, Long> = emptyMap(),
        private val blockingUri: String? = null,
    ) : SegmentRetriever {
        val handlers = linkedMapOf<String, (SegmentRequest) -> SegmentFetchResult>()
        val requests = mutableListOf<SegmentRequest>()
        @Volatile var active = 0
        @Volatile var maxActive = 0
        private val lock = Any()
        val blockingLatch = CountDownLatch(1)

        override fun newCall(request: SegmentRequest): SegmentCall = object : SegmentCall {
            @Volatile var cancelled = false
            override fun cancel() {
                cancelled = true
                blockingLatch.countDown()
            }

            override fun execute(): SegmentFetchResult {
                synchronized(lock) {
                    active++
                    maxActive = maxOf(maxActive, active)
                }
                requests += request
                try {
                    if (request.uri.toString() == blockingUri) blockingLatch.await(10, TimeUnit.SECONDS)
                    delays[request.uri.toString()]?.let { Thread.sleep(it) }
                    return handlers[request.uri.toString()]?.invoke(request)
                        ?: SegmentFetchResult.Failure(SegmentFetchFailure(SegmentFetchError.NETWORK_ERROR))
                } finally {
                    synchronized(lock) { active-- }
                }
            }
        }
    }

    private fun success(bytes: String, length: Long? = bytes.length.toLong()) =
        SegmentFetchResult.Success(bytes.toByteArray(), length)

    private fun failure(error: SegmentFetchError) =
        SegmentFetchResult.Failure(SegmentFetchFailure(error))

    @Test
    fun `fmp4 init map and ordered segments produce one mp4 file`() {
        val (playlist, view) = parseAndView(FMP4)
        val fake = SegmentFake(delays = mapOf("https://cdn.example.test/seg0.m4s" to 250L))
        fake.handlers["https://cdn.example.test/init.mp4"] = { success("INIT") }
        fake.handlers["https://cdn.example.test/seg0.m4s"] = { success("SEG0") }
        fake.handlers["https://cdn.example.test/seg1.m4s"] = { success("SEG1") }
        fake.handlers["https://cdn.example.test/seg2.m4s"] = { success("SEG2") }

        val engine = HlsSegmentDownloadEngine(fake, directory, "movie", concurrency = 3, windowSize = 4)
        val result = engine.download(playlist, view, referer)

        val ok = result as SegmentDownloadResult.Success
        assertEquals(OutputFormat.FMP4, ok.format)
        assertTrue(ok.outputFile.name.endsWith(".mp4"))
        assertEquals("INITSEG0SEG1SEG2", ok.outputFile.readText())
        assertEquals(3, ok.segmentCount)
        assertEquals(DownloadStatus.COMPLETED, engine.progress().status)
    }

    @Test
    fun `progress listener receives real totals then increasing segment progress`() {
        val (playlist, view) = parseAndView(FMP4)
        val fake = SegmentFake(delays = mapOf("https://cdn.example.test/seg0.m4s" to 40L))
        fake.handlers["https://cdn.example.test/init.mp4"] = { success("INIT") }
        fake.handlers["https://cdn.example.test/seg0.m4s"] = { success("SEG0") }
        fake.handlers["https://cdn.example.test/seg1.m4s"] = { success("SEG1") }
        fake.handlers["https://cdn.example.test/seg2.m4s"] = { success("SEG2") }
        val snapshots = java.util.Collections.synchronizedList(mutableListOf<DownloadProgress>())
        val engine = HlsSegmentDownloadEngine(
            fake, directory, "progress", concurrency = 1, windowSize = 1,
            onProgress = { snapshots += it },
        )

        val result = engine.download(playlist, view, referer)

        assertTrue(result is SegmentDownloadResult.Success)
        assertTrue(snapshots.size >= 4)
        assertEquals(DownloadProgress(0, 3, 0L, null, DownloadStage.INITIALIZATION_MAP, DownloadStatus.RUNNING), snapshots.first())
        snapshots.forEachIndexed { index, snapshot ->
            if (index > 0) {
                assertTrue(snapshot.completedSegments >= snapshots[index - 1].completedSegments)
                assertTrue(snapshot.downloadedBytes >= snapshots[index - 1].downloadedBytes)
                assertTrue("duplicate snapshot at $index", snapshot != snapshots[index - 1])
            }
        }
        val last = snapshots.last()
        assertEquals(DownloadStatus.COMPLETED, last.status)
        assertEquals(3, last.completedSegments)
        assertEquals(3, last.totalSegments)
        assertEquals(16L, last.downloadedBytes)
        assertEquals(16L, last.expectedBytes)
    }

    @Test
    fun `mpeg ts segments are appended in order with ts extension`() {
        val (playlist, view) = parseAndView(TS)
        val fake = SegmentFake()
        fake.handlers["https://cdn.example.test/a.ts"] = { success("AAA") }
        fake.handlers["https://cdn.example.test/b.ts"] = { success("BBB") }
        fake.handlers["https://cdn.example.test/c.ts"] = { success("CCC") }

        val result = HlsSegmentDownloadEngine(fake, directory, "show").download(playlist, view, referer)

        val ok = result as SegmentDownloadResult.Success
        assertEquals(OutputFormat.MPEG_TS, ok.format)
        assertTrue(ok.outputFile.name.endsWith(".ts"))
        assertEquals("AAABBBCCC", ok.outputFile.readText())
        assertTrue(fake.maxActive <= 3)
    }

    @Test
    fun `bounded concurrency limits simultaneous requests`() {
        val (playlist, view) = parseAndView(SIX_TS)
        val fake = SegmentFake(delays = mapOf("https://cdn.example.test/s0.ts" to 200L))
        (0..5).forEach { i ->
            fake.handlers["https://cdn.example.test/s$i.ts"] = { success("S$i") }
        }

        val result = HlsSegmentDownloadEngine(fake, directory, "bounded", concurrency = 2, windowSize = 3)
            .download(playlist, view, referer)

        assertTrue(result is SegmentDownloadResult.Success)
        assertTrue("maxActive=${fake.maxActive}", fake.maxActive <= 2)
        assertEquals(6, fake.requests.size)
    }

    @Test
    fun `byte range requests carry ranges and assemble in order`() {
        val (playlist, view) = parseAndView(RANGES)
        val fake = SegmentFake()
        fake.handlers["https://cdn.example.test/r0.ts"] = { success("RRRR") }
        fake.handlers["https://cdn.example.test/r1.ts"] = { success("SSSS") }

        val result = HlsSegmentDownloadEngine(fake, directory, "ranges").download(playlist, view, referer)

        assertTrue(result is SegmentDownloadResult.Success)
        assertEquals("RRRRSSSS", (result as SegmentDownloadResult.Success).outputFile.readText())
        assertEquals(listOf(0L, 4L), fake.requests.map { it.byteRange?.offset })
    }

    @Test
    fun `http failure aborts and cleans temporary output`() {
        val (playlist, view) = parseAndView(TS)
        val fake = SegmentFake()
        fake.handlers["https://cdn.example.test/a.ts"] = { failure(SegmentFetchError.HTTP_ERROR) }
        fake.handlers["https://cdn.example.test/b.ts"] = { success("BBB") }
        fake.handlers["https://cdn.example.test/c.ts"] = { success("CCC") }

        val result = HlsSegmentDownloadEngine(fake, directory, "fail").download(playlist, view, referer)

        assertEquals(DownloadFailure.HTTP_ERROR, (result as SegmentDownloadResult.Failure).failure)
        assertEquals(0, directory.listFiles()?.size ?: 0)
    }

    @Test
    fun `truncated response is detected`() {
        val (playlist, view) = parseAndView(TS)
        val fake = SegmentFake()
        fake.handlers["https://cdn.example.test/a.ts"] = { success("AAAA", 8L) }
        fake.handlers["https://cdn.example.test/b.ts"] = { success("BBB") }
        fake.handlers["https://cdn.example.test/c.ts"] = { success("CCC") }

        val result = HlsSegmentDownloadEngine(fake, directory, "truncated").download(playlist, view, referer)

        assertEquals(DownloadFailure.TRUNCATED_RESPONSE, (result as SegmentDownloadResult.Failure).failure)
        assertEquals(0, directory.listFiles()?.size ?: 0)
    }

    @Test
    fun `unexpected content length is detected`() {
        val (playlist, view) = parseAndView(TS)
        val fake = SegmentFake()
        fake.handlers["https://cdn.example.test/a.ts"] = { success("AAAAAA", 3L) }
        fake.handlers["https://cdn.example.test/b.ts"] = { success("BBB") }
        fake.handlers["https://cdn.example.test/c.ts"] = { success("CCC") }

        val result = HlsSegmentDownloadEngine(fake, directory, "length").download(playlist, view, referer)

        assertEquals(
            DownloadFailure.UNEXPECTED_CONTENT_LENGTH,
            (result as SegmentDownloadResult.Failure).failure,
        )
        assertEquals(0, directory.listFiles()?.size ?: 0)
    }

    @Test
    fun `cancellation cleans output and reports cancelled status`() {
        val (playlist, view) = parseAndView(TS)
        val fake = SegmentFake(blockingUri = "https://cdn.example.test/a.ts")
        fake.handlers["https://cdn.example.test/a.ts"] = { success("AAA") }
        fake.handlers["https://cdn.example.test/b.ts"] = { success("BBB") }
        fake.handlers["https://cdn.example.test/c.ts"] = { success("CCC") }
        val engine = HlsSegmentDownloadEngine(fake, directory, "cancel")
        val latch = CountDownLatch(1)
        var result: SegmentDownloadResult? = null
        Thread {
            result = engine.download(playlist, view, referer)
            latch.countDown()
        }.start()
        Thread.sleep(200)
        engine.cancel()

        assertTrue(latch.await(10, TimeUnit.SECONDS))
        val failed = result as SegmentDownloadResult.Failure
        assertEquals(DownloadFailure.CANCELLED, failed.failure)
        assertEquals(DownloadStatus.CANCELLED, failed.progress.status)
        assertEquals(0, directory.listFiles()?.size ?: 0)
    }

    @Test
    fun `unsupported encryption live and empty playlists are rejected before download`() {
        val fake = SegmentFake()

        val encrypted = parseAndView(UNSUPPORTED_ENCRYPTION)
        val encryptedResult = HlsSegmentDownloadEngine(fake, directory, "enc").download(encrypted.first, encrypted.second, referer)
        assertEquals(
            DownloadFailure.PREFLIGHT_REJECTED,
            (encryptedResult as SegmentDownloadResult.Failure).failure,
        )

        val live = parseAndView(LIVE)
        val liveResult = HlsSegmentDownloadEngine(fake, directory, "live").download(live.first, live.second, referer)
        assertEquals(
            DownloadFailure.PREFLIGHT_REJECTED,
            (liveResult as SegmentDownloadResult.Failure).failure,
        )

        val empty = parseAndView("#EXTM3U")
        val emptyResult = HlsSegmentDownloadEngine(fake, directory, "empty").download(empty.first, empty.second, referer)
        assertEquals(
            DownloadFailure.PREFLIGHT_REJECTED,
            (emptyResult as SegmentDownloadResult.Failure).failure,
        )
        assertTrue(fake.requests.isEmpty())
        assertEquals(0, directory.listFiles()?.size ?: 0)
    }

    private class FakeIndexer(
        private val outcome: IndexOutcome,
        private val appendBytes: ByteArray? = null,
        private val onIndex: ((File, () -> Boolean) -> Unit)? = null,
    ) : Fmp4IndexWriter {
        var calls = 0
        var lastFile: File? = null
        override fun index(file: File, isCancelled: () -> Boolean): IndexOutcome {
            calls++
            lastFile = file
            onIndex?.invoke(file, isCancelled)
            if (appendBytes != null) file.appendBytes(appendBytes)
            return outcome
        }
    }

    private fun fmp4Fake(): SegmentFake {
        val fake = SegmentFake()
        fake.handlers["https://cdn.example.test/init.mp4"] = { success("INIT") }
        fake.handlers["https://cdn.example.test/seg0.m4s"] = { success("SEG0") }
        fake.handlers["https://cdn.example.test/seg1.m4s"] = { success("SEG1") }
        fake.handlers["https://cdn.example.test/seg2.m4s"] = { success("SEG2") }
        return fake
    }

    @Test
    fun `fmp4 indexer runs on temp file before final file is created`() {
        val (playlist, view) = parseAndView(FMP4)
        val indexer = FakeIndexer(IndexOutcome.Indexed(3, 4), appendBytes = "IDX!".toByteArray())
        var finalExistedDuringIndex = true
        val indexing = FakeIndexer(IndexOutcome.Indexed(3, 4), appendBytes = "IDX!".toByteArray()) { file, _ ->
            finalExistedDuringIndex = File(directory, "indexed.mp4").exists()
            assertTrue(file.name.startsWith("cineflow-hls-"))
        }
        val engine = HlsSegmentDownloadEngine(fmp4Fake(), directory, "indexed", indexer = indexing)
        val result = engine.download(playlist, view, referer)

        assertTrue(result is SegmentDownloadResult.Success)
        assertEquals("INITSEG0SEG1SEG2IDX!", (result as SegmentDownloadResult.Success).outputFile.readText())
        assertFalse(finalExistedDuringIndex)
        assertEquals(1, indexing.calls)
        assertEquals(0, indexer.calls)
    }

    @Test
    fun `mpeg ts never invokes indexer`() {
        val (playlist, view) = parseAndView(TS)
        val fake = SegmentFake()
        fake.handlers["https://cdn.example.test/a.ts"] = { success("AAA") }
        fake.handlers["https://cdn.example.test/b.ts"] = { success("BBB") }
        fake.handlers["https://cdn.example.test/c.ts"] = { success("CCC") }
        val indexer = FakeIndexer(IndexOutcome.Indexed(1, 4))
        val result = HlsSegmentDownloadEngine(fake, directory, "ts", indexer = indexer).download(playlist, view, referer)
        assertTrue(result is SegmentDownloadResult.Success)
        assertEquals(0, indexer.calls)
    }

    @Test
    fun `skipped index keeps completed media unindexed`() {
        val (playlist, view) = parseAndView(FMP4)
        val indexer = FakeIndexer(IndexOutcome.Skipped("no rap"))
        val result = HlsSegmentDownloadEngine(fmp4Fake(), directory, "skip", indexer = indexer).download(playlist, view, referer)
        assertTrue(result is SegmentDownloadResult.Success)
        assertEquals("INITSEG0SEG1SEG2", (result as SegmentDownloadResult.Success).outputFile.readText())
        assertEquals(1, indexer.calls)
    }

    @Test
    fun `index failure without restoration fails download and leaves no final file`() {
        val (playlist, view) = parseAndView(FMP4)
        val indexer = FakeIndexer(IndexOutcome.Failed(restored = false))
        val result = HlsSegmentDownloadEngine(fmp4Fake(), directory, "failed", indexer = indexer).download(playlist, view, referer)
        assertTrue(result is SegmentDownloadResult.Failure)
        assertEquals(DownloadFailure.WRITE_FAILED, (result as SegmentDownloadResult.Failure).failure)
        assertFalse(File(directory, "failed.mp4").exists())
    }

    @Test
    fun `cancelled indexing reports cancelled and leaves no final file`() {
        val (playlist, view) = parseAndView(FMP4)
        val indexer = FakeIndexer(IndexOutcome.Cancelled)
        val result = HlsSegmentDownloadEngine(fmp4Fake(), directory, "cancelled", indexer = indexer).download(playlist, view, referer)
        assertTrue(result is SegmentDownloadResult.Failure)
        assertEquals(DownloadFailure.CANCELLED, (result as SegmentDownloadResult.Failure).failure)
        assertFalse(File(directory, "cancelled.mp4").exists())
    }

    private companion object {
        const val FMP4 = """
            #EXTM3U
            #EXT-X-PLAYLIST-TYPE:VOD
            #EXT-X-MAP:URI="https://cdn.example.test/init.mp4"
            #EXTINF:4.0,
            https://cdn.example.test/seg0.m4s
            #EXTINF:4.0,
            https://cdn.example.test/seg1.m4s
            #EXTINF:4.0,
            https://cdn.example.test/seg2.m4s
            #EXT-X-ENDLIST
        """

        const val TS = """
            #EXTM3U
            #EXT-X-PLAYLIST-TYPE:VOD
            #EXTINF:4.0,
            https://cdn.example.test/a.ts
            #EXTINF:4.0,
            https://cdn.example.test/b.ts
            #EXTINF:4.0,
            https://cdn.example.test/c.ts
            #EXT-X-ENDLIST
        """

        const val SIX_TS = """
            #EXTM3U
            #EXT-X-PLAYLIST-TYPE:VOD
            #EXTINF:4.0,
            https://cdn.example.test/s0.ts
            #EXTINF:4.0,
            https://cdn.example.test/s1.ts
            #EXTINF:4.0,
            https://cdn.example.test/s2.ts
            #EXTINF:4.0,
            https://cdn.example.test/s3.ts
            #EXTINF:4.0,
            https://cdn.example.test/s4.ts
            #EXTINF:4.0,
            https://cdn.example.test/s5.ts
            #EXT-X-ENDLIST
        """

        const val RANGES = """
            #EXTM3U
            #EXT-X-PLAYLIST-TYPE:VOD
            #EXTINF:4.0,
            #EXT-X-BYTERANGE:4@0
            https://cdn.example.test/r0.ts
            #EXTINF:4.0,
            #EXT-X-BYTERANGE:4@4
            https://cdn.example.test/r1.ts
            #EXT-X-ENDLIST
        """

        const val UNSUPPORTED_ENCRYPTION = """
            #EXTM3U
            #EXT-X-PLAYLIST-TYPE:VOD
            #EXT-X-KEY:METHOD=SAMPLE-AES,URI="https://cdn.example.test/key.bin"
            #EXTINF:4.0,
            https://cdn.example.test/a.ts
            #EXT-X-ENDLIST
        """

        const val LIVE = """
            #EXTM3U
            #EXTINF:4.0,
            https://cdn.example.test/a.ts
        """
    }
}
