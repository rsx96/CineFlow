package com.cineflow.app.data.download

import com.cineflow.app.domain.download.DownloadFailure
import com.cineflow.app.domain.download.SegmentCall
import com.cineflow.app.domain.download.SegmentDownloadResult
import com.cineflow.app.domain.download.SegmentFetchError
import com.cineflow.app.domain.download.SegmentFetchFailure
import com.cineflow.app.domain.download.SegmentFetchResult
import com.cineflow.app.domain.download.SegmentRequest
import com.cineflow.app.domain.download.SegmentRetriever
import com.cineflow.app.domain.hls.HlsMediaPlaylistParser
import com.cineflow.app.domain.hls.MediaPlaylist
import com.cineflow.app.domain.playlist.HlsPlaylistSession
import com.cineflow.app.domain.playlist.MediaPlaylistView
import com.cineflow.app.domain.playlist.PlaylistCall
import com.cineflow.app.domain.playlist.PlaylistLoadResult
import com.cineflow.app.domain.playlist.PlaylistRetriever
import com.cineflow.app.domain.playlist.PlaylistTextRequest
import com.cineflow.app.domain.playlist.PlaylistTextResult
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

class HlsDownloadSafetyTest {

    private lateinit var directory: File
    private val uri = URI("https://cdn.example.test/hls/index.m3u8")
    private val referer = "https://vidcore.example.test/movie/1263337"

    @Before
    fun setUp() {
        directory = Files.createTempDirectory("hls-safety-test-").toFile()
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
        return parsed to (result as PlaylistLoadResult.DirectMedia).view
    }

    private class FakeRetriever(
        private val blockingUri: String? = null,
        private val blockInNewCall: Boolean = false,
    ) : SegmentRetriever {
        val handlers = linkedMapOf<String, (SegmentRequest) -> SegmentFetchResult>()
        @Volatile var maxActive = 0
        @Volatile var active = 0
        @Volatile var executed = 0
        @Volatile var created = 0
        val newCallLatch = CountDownLatch(1)
        private val releaseLatch = CountDownLatch(1)

        fun release() = releaseLatch.countDown()

        override fun newCall(request: SegmentRequest): SegmentCall {
            created++
            if (blockInNewCall) {
                newCallLatch.countDown()
                releaseLatch.await(10, TimeUnit.SECONDS)
            }
            return object : SegmentCall {
                @Volatile var cancelled = false
                override fun cancel() {
                    cancelled = true
                    releaseLatch.countDown()
                }
                override fun execute(): SegmentFetchResult {
                    if (cancelled) return SegmentFetchResult.Failure(SegmentFetchFailure(SegmentFetchError.CANCELLED))
                    executed++
                    synchronized(this@FakeRetriever) {
                        active++
                        maxActive = maxOf(maxActive, active)
                    }
                    try {
                        if (request.uri.toString() == blockingUri) releaseLatch.await(10, TimeUnit.SECONDS)
                        return handlers[request.uri.toString()]?.invoke(request)
                            ?: SegmentFetchResult.Failure(SegmentFetchFailure(SegmentFetchError.NETWORK_ERROR))
                    } finally {
                        synchronized(this@FakeRetriever) { active-- }
                    }
                }
            }
        }
    }

    private fun ok(text: String) = SegmentFetchResult.Success(text.toByteArray(), text.length.toLong())

    private fun fail(error: SegmentFetchError) = SegmentFetchResult.Failure(SegmentFetchFailure(error))

    private fun tsFixture(vararg tags: String) = buildString {
        append("#EXTM3U\n#EXT-X-PLAYLIST-TYPE:VOD\n")
        tags.forEach { append(it).append('\n') }
        append("#EXT-X-ENDLIST\n")
    }

    private fun segment(url: String) = "#EXTINF:4.0,\n$url\n"

    @Test
    fun `fully unencrypted playlist is accepted`() {
        val (playlist, view) = parseAndView(tsFixture(segment("https://cdn.example.test/a.ts")))
        val fake = FakeRetriever().apply { handlers["https://cdn.example.test/a.ts"] = { ok("AAA") } }

        val result = HlsSegmentDownloadEngine(fake, directory, "plain").download(playlist, view, referer)

        assertTrue(result is SegmentDownloadResult.Success)
    }

    @Test
    fun `active aes 128 on all segments is rejected`() {
        val text = tsFixture(
            "#EXT-X-KEY:METHOD=AES-128,URI=\"https://cdn.example.test/key.bin\"",
            segment("https://cdn.example.test/a.ts"),
        )
        val (playlist, view) = parseAndView(text)
        val fake = FakeRetriever()

        val result = HlsSegmentDownloadEngine(fake, directory, "aes").download(playlist, view, referer)

        assertEquals(DownloadFailure.PREFLIGHT_REJECTED, (result as SegmentDownloadResult.Failure).failure)
        assertEquals(0, fake.created)
    }

    @Test
    fun `aes 128 followed by method none is still rejected`() {
        val text = tsFixture(
            "#EXT-X-KEY:METHOD=AES-128,URI=\"https://cdn.example.test/key.bin\"",
            segment("https://cdn.example.test/a.ts"),
            "#EXT-X-KEY:METHOD=NONE",
            segment("https://cdn.example.test/b.ts"),
        )
        val (playlist, view) = parseAndView(text)

        val result = HlsSegmentDownloadEngine(FakeRetriever(), directory, "reset").download(playlist, view, referer)

        assertEquals(DownloadFailure.PREFLIGHT_REJECTED, (result as SegmentDownloadResult.Failure).failure)
    }

    @Test
    fun `key rotation where a later segment becomes encrypted is rejected`() {
        val text = tsFixture(
            segment("https://cdn.example.test/a.ts"),
            "#EXT-X-KEY:METHOD=AES-128,URI=\"https://cdn.example.test/key.bin\"",
            segment("https://cdn.example.test/b.ts"),
        )
        val (playlist, view) = parseAndView(text)

        val result = HlsSegmentDownloadEngine(FakeRetriever(), directory, "rotate").download(playlist, view, referer)

        assertEquals(DownloadFailure.PREFLIGHT_REJECTED, (result as SegmentDownloadResult.Failure).failure)
    }

    @Test
    fun `unsupported key format is rejected`() {
        val text = tsFixture(
            "#EXT-X-KEY:METHOD=AES-128,URI=\"https://cdn.example.test/key.bin\",KEYFORMAT=\"com.example.drm\"",
            segment("https://cdn.example.test/a.ts"),
        )
        val (playlist, view) = parseAndView(text)

        val result = HlsSegmentDownloadEngine(FakeRetriever(), directory, "format").download(playlist, view, referer)

        assertEquals(DownloadFailure.PREFLIGHT_REJECTED, (result as SegmentDownloadResult.Failure).failure)
    }

    @Test
    fun `invalid concurrency and window values fail promptly`() {
        val (playlist, view) = parseAndView(tsFixture(segment("https://cdn.example.test/a.ts")))
        val fake = FakeRetriever().apply { handlers["https://cdn.example.test/a.ts"] = { ok("AAA") } }

        val zeroWindow = HlsSegmentDownloadEngine(fake, directory, "a", concurrency = 4, windowSize = 0)
            .download(playlist, view, referer)
        val zeroConcurrency = HlsSegmentDownloadEngine(fake, directory, "b", concurrency = 0, windowSize = 4)
            .download(playlist, view, referer)
        val oversized = HlsSegmentDownloadEngine(fake, directory, "c", concurrency = 99, windowSize = 99)
            .download(playlist, view, referer)

        assertEquals(
            DownloadFailure.INVALID_CONFIGURATION,
            (zeroWindow as SegmentDownloadResult.Failure).failure,
        )
        assertEquals(
            DownloadFailure.INVALID_CONFIGURATION,
            (zeroConcurrency as SegmentDownloadResult.Failure).failure,
        )
        assertEquals(
            DownloadFailure.INVALID_CONFIGURATION,
            (oversized as SegmentDownloadResult.Failure).failure,
        )
        assertEquals(0, fake.created)
    }

    @Test
    fun `overflowing and invalid byte ranges are rejected before requests`() {
        val overflow = tsFixture(
            "#EXT-X-BYTERANGE:9223372036854775807@9223372036854775807",
            segment("https://cdn.example.test/a.ts"),
        )
        val negative = tsFixture(
            "#EXT-X-BYTERANGE:4@-1",
            segment("https://cdn.example.test/a.ts"),
        )
        val fake = FakeRetriever()

        val a = parseAndView(overflow)
        val b = parseAndView(negative)
        assertEquals(
            DownloadFailure.PREFLIGHT_REJECTED,
            (HlsSegmentDownloadEngine(fake, directory, "overflow").download(a.first, a.second, referer)
                as SegmentDownloadResult.Failure).failure,
        )
        assertEquals(
            DownloadFailure.PREFLIGHT_REJECTED,
            (HlsSegmentDownloadEngine(fake, directory, "negative").download(b.first, b.second, referer)
                as SegmentDownloadResult.Failure).failure,
        )
        assertEquals(0, fake.created)
    }

    @Test
    fun `initialization map with unresolved byte range is rejected`() {
        val text = """
            #EXTM3U
            #EXT-X-PLAYLIST-TYPE:VOD
            #EXT-X-MAP:URI="https://cdn.example.test/init.mp4",BYTERANGE="4"
            #EXTINF:4.0,
            https://cdn.example.test/a.m4s
            #EXT-X-ENDLIST
        """.trimIndent()
        val (playlist, view) = parseAndView(text)

        val result = HlsSegmentDownloadEngine(FakeRetriever(), directory, "map-range").download(playlist, view, referer)

        assertEquals(DownloadFailure.PREFLIGHT_REJECTED, (result as SegmentDownloadResult.Failure).failure)
    }

    @Test
    fun `existing destination is preserved on success collision failure and cancellation`() {
        val destination = File(directory, "a.ts")
        destination.writeText("ORIGINAL")
        val (playlist, view) = parseAndView(tsFixture(segment("https://cdn.example.test/a.ts")))
        val fake = FakeRetriever().apply { handlers["https://cdn.example.test/a.ts"] = { ok("NEW") } }

        val collision = HlsSegmentDownloadEngine(fake, directory, "a").download(playlist, view, referer)
        assertEquals(
            DownloadFailure.DESTINATION_COLLISION,
            (collision as SegmentDownloadResult.Failure).failure,
        )
        assertEquals("ORIGINAL", destination.readText())

        val failing = FakeRetriever().apply { handlers["https://cdn.example.test/a.ts"] = { fail(SegmentFetchError.HTTP_ERROR) } }
        val failureResult = HlsSegmentDownloadEngine(failing, directory, "failure").download(playlist, view, referer)
        assertEquals(
            DownloadFailure.HTTP_ERROR,
            (failureResult as SegmentDownloadResult.Failure).failure,
        )
        assertEquals("ORIGINAL", destination.readText())

        val blocking = FakeRetriever(blockingUri = "https://cdn.example.test/a.ts").apply {
            handlers["https://cdn.example.test/a.ts"] = { ok("NEW") }
        }
        val engine = HlsSegmentDownloadEngine(blocking, directory, "cancel")
        val latch = CountDownLatch(1)
        var cancelled: SegmentDownloadResult? = null
        Thread {
            cancelled = engine.download(playlist, view, referer)
            latch.countDown()
        }.start()
        Thread.sleep(150)
        engine.cancel()
        assertTrue(latch.await(10, TimeUnit.SECONDS))
        assertEquals(
            DownloadFailure.CANCELLED,
            (cancelled as SegmentDownloadResult.Failure).failure,
        )
        assertEquals("ORIGINAL", destination.readText())
        assertEquals(listOf("a.ts"), directory.listFiles()?.map { it.name }?.sorted())
    }

    @Test
    fun `no request starts after cancellation is accepted`() {
        val (playlist, view) = parseAndView(tsFixture(segment("https://cdn.example.test/a.ts")))
        val fake = FakeRetriever(blockInNewCall = true).apply {
            handlers["https://cdn.example.test/a.ts"] = { ok("AAA") }
        }
        val engine = HlsSegmentDownloadEngine(fake, directory, "race")
        val latch = CountDownLatch(1)
        var result: SegmentDownloadResult? = null
        Thread {
            result = engine.download(playlist, view, referer)
            latch.countDown()
        }.start()
        assertTrue(fake.newCallLatch.await(5, TimeUnit.SECONDS))
        engine.cancel()
        fake.release()
        assertTrue(latch.await(10, TimeUnit.SECONDS))
        assertEquals(1, fake.created)
        assertEquals(0, fake.executed)
        assertEquals(
            DownloadFailure.CANCELLED,
            (result as SegmentDownloadResult.Failure).failure,
        )
        assertFalse(directory.listFiles()?.any { it.name.endsWith(".part") } == true)
    }

    @Test
    fun `bounded workers and slot window remain correct`() {
        val segments = (0..9).joinToString("\n") { segment("https://cdn.example.test/s$it.ts") }
        val (playlist, view) = parseAndView(tsFixture(segments))
        val fake = FakeRetriever().apply {
            (0..9).forEach { i -> handlers["https://cdn.example.test/s$i.ts"] = { ok("S$i") } }
        }

        val result = HlsSegmentDownloadEngine(
            fake, directory, "bounded", concurrency = HlsSegmentDownloadEngine.MAX_CONCURRENCY,
            windowSize = HlsSegmentDownloadEngine.MAX_WINDOW_SIZE,
        ).download(playlist, view, referer)

        assertTrue(result is SegmentDownloadResult.Success)
        assertTrue("maxActive=${fake.maxActive}", fake.maxActive <= HlsSegmentDownloadEngine.MAX_CONCURRENCY)
        assertTrue("executed=${fake.executed}", fake.executed <= 10)
    }
}
