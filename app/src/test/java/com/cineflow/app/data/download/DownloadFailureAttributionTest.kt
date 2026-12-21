package com.cineflow.app.data.download

import com.cineflow.app.domain.download.DownloadRequestKind
import com.cineflow.app.domain.download.SegmentFetchError
import com.cineflow.app.domain.download.SegmentFetchFailure
import com.cineflow.app.domain.download.SegmentFetchResult
import com.cineflow.app.domain.download.SegmentRequest
import com.cineflow.app.domain.download.SegmentRetriever
import com.cineflow.app.domain.hls.HlsMediaPlaylistParser
import com.cineflow.app.domain.playlist.HlsPlaylistSession
import com.cineflow.app.domain.playlist.PlaylistLoadResult
import java.io.File
import java.net.URI
import java.nio.file.Files
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLException
import javax.net.ssl.SSLHandshakeException
import javax.net.ssl.SSLProtocolException
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DownloadFailureAttributionTest {

    private class RecordingDiagnostics : DownloadHttpDiagnostics {
        val events = java.util.Collections.synchronizedList(mutableListOf<DownloadHttpEvent>())
        override fun onEvent(event: DownloadHttpEvent) { events += event }
    }

    @Test
    fun `ssl classification uses exception hierarchy and never emits messages`() {
        assertEquals(DownloadHttpStage.SSL_HANDSHAKE_EXCEPTION,
            classifySsl(SSLHandshakeException("https://host.invalid/token=SECRET")))
        assertEquals(DownloadHttpStage.SSL_PROTOCOL_EXCEPTION,
            classifySsl(SSLProtocolException("secret")))
        assertEquals(DownloadHttpStage.SSL_PEER_VERIFICATION_EXCEPTION,
            classifySsl(javax.net.ssl.SSLPeerUnverifiedException("secret")))
        assertEquals(DownloadHttpStage.SSL_OTHER_EXCEPTION,
            classifySsl(object : SSLException("secret") {}))
        assertEquals(DownloadHttpStage.SSL_EXCEPTION, classifySsl(SSLException("secret")))
        assertEquals(DownloadHttpStage.UNKNOWN_SSL_EXCEPTION, classifySsl(IllegalStateException("secret")))
        val text = LogcatDownloadHttpDiagnostics.format(DownloadHttpEvent(
            kind = DownloadRequestKind.MEDIA_SEGMENT,
            stage = DownloadHttpStage.SSL_EXCEPTION,
            exceptionClass = SSLException("https://host.invalid/token=SECRET").javaClass.simpleName,
            elapsedMs = 5,
        ))
        assertFalse(text.contains("http"))
        assertFalse(text.contains("SECRET"))
    }

    @Test
    fun `retriever events carry the supplied request index for started and terminal events`() {
        val server = MockWebServer()
        server.enqueue(MockResponse().setBody("DATA"))
        val diagnostics = RecordingDiagnostics()
        val retriever = OkHttpSegmentRetriever(diagnostics = diagnostics)
        val request = SegmentRequest(
            uri = URI(server.url("/s.m4s").toString()),
            referer = "https://vidcore.example.test/movie/1",
            kind = DownloadRequestKind.MEDIA_SEGMENT,
            index = 7,
        )
        retriever.newCall(request).execute()
        val media = diagnostics.events.filter { it.kind == DownloadRequestKind.MEDIA_SEGMENT }
        assertEquals(2, media.size)
        assertTrue(media.all { it.requestIndex == 7 })
        server.shutdown()
    }

    @Test
    fun `initialization requests remain distinguishable and have no media index`() {
        val server = MockWebServer()
        server.enqueue(MockResponse().setBody("INIT"))
        val diagnostics = RecordingDiagnostics()
        OkHttpSegmentRetriever(diagnostics = diagnostics).newCall(SegmentRequest(
            uri = URI(server.url("/init.mp4").toString()),
            referer = "https://vidcore.example.test/movie/1",
            kind = DownloadRequestKind.INITIALIZATION,
            index = null,
        )).execute()
        val events = diagnostics.events
        assertEquals(listOf(DownloadRequestKind.INITIALIZATION), events.map { it.kind }.distinct())
        assertTrue(events.all { it.requestIndex == null })
        server.shutdown()
    }

    private fun engineFixture(): Pair<com.cineflow.app.domain.hls.MediaPlaylist, com.cineflow.app.domain.playlist.MediaPlaylistView> {
        val text = """
            #EXTM3U
            #EXT-X-PLAYLIST-TYPE:VOD
            #EXT-X-MAP:URI="https://cdn.example.test/init.mp4"
            #EXTINF:4.0,
            https://cdn.example.test/s0.m4s
            #EXTINF:4.0,
            https://cdn.example.test/s1.m4s
            #EXTINF:4.0,
            https://cdn.example.test/s2.m4s
            #EXT-X-ENDLIST
        """.trimIndent()
        val result = HlsPlaylistSession(object : com.cineflow.app.domain.playlist.PlaylistRetriever {
            override fun newCall(request: com.cineflow.app.domain.playlist.PlaylistTextRequest) =
                object : com.cineflow.app.domain.playlist.PlaylistCall {
                    override fun execute() = com.cineflow.app.domain.playlist.PlaylistTextResult.Success(text, "application/vnd.apple.mpegurl")
                    override fun cancel() = Unit
                }
        }, "https://vidcore.example.test/movie/1").load(URI("https://cdn.example.test/index.m3u8"))
        val parsed = HlsMediaPlaylistParser.parse(text, URI("https://cdn.example.test/index.m3u8"))
        return parsed to (result as PlaylistLoadResult.DirectMedia).view
    }

    private class FakeRetriever : SegmentRetriever {
        val captured = java.util.Collections.synchronizedList(mutableListOf<SegmentRequest>())
        val handlers = linkedMapOf<String, (SegmentRequest) -> SegmentFetchResult>()
        override fun newCall(request: SegmentRequest) = object : com.cineflow.app.domain.download.SegmentCall {
            override fun cancel() = Unit
            override fun execute(): SegmentFetchResult {
                captured += request
                return handlers[request.uri.toString()]?.invoke(request)
                    ?: SegmentFetchResult.Failure(SegmentFetchFailure(SegmentFetchError.NETWORK_ERROR))
            }
        }
    }

    private fun ok(bytes: String) = SegmentFetchResult.Success(bytes.toByteArray(), bytes.length.toLong())
    private fun netFail() = SegmentFetchResult.Failure(SegmentFetchFailure(SegmentFetchError.NETWORK_ERROR))

    @Test
    fun `engine tags init and media requests with playlist order indices`() {
        val directory = Files.createTempDirectory("attribution-").toFile()
        val (playlist, view) = engineFixture()
        val fake = FakeRetriever()
        listOf("init.mp4", "s0.m4s", "s1.m4s", "s2.m4s").forEach { fake.handlers["https://cdn.example.test/$it"] = { ok("X") } }
        val result = HlsSegmentDownloadEngine(fake, directory, "ids", diagnostics = RecordingDiagnostics())
            .download(playlist, view, "https://vidcore.example.test/movie/1")
        assertTrue(result is com.cineflow.app.domain.download.SegmentDownloadResult.Success)
        assertEquals(4, fake.captured.size)
        val init = fake.captured.single { it.kind == DownloadRequestKind.INITIALIZATION }
        assertNull(init.index)
        assertEquals(listOf(0, 1, 2), fake.captured.filter { it.kind == DownloadRequestKind.MEDIA_SEGMENT }
            .mapNotNull { it.index }.sorted())
        directory.deleteRecursively()
    }

    @Test
    fun `first fatal transition is recorded once and keeps its index and category`() {
        val directory = Files.createTempDirectory("fatal-").toFile()
        val (playlist, view) = engineFixture()
        val fake = FakeRetriever()
        fake.handlers["https://cdn.example.test/init.mp4"] = { ok("I") }
        fake.handlers["https://cdn.example.test/s0.m4s"] = { ok("A") }
        fake.handlers["https://cdn.example.test/s1.m4s"] = { netFail() }
        fake.handlers["https://cdn.example.test/s2.m4s"] = { netFail() }
        val diagnostics = RecordingDiagnostics()
        val result = HlsSegmentDownloadEngine(fake, directory, "fatal", diagnostics = diagnostics)
            .download(playlist, view, "https://vidcore.example.test/movie/1")
        assertTrue(result is com.cineflow.app.domain.download.SegmentDownloadResult.Failure)
        val first = diagnostics.events.filter { it.stage == DownloadHttpStage.FIRST_FATAL_FAILURE }
        assertEquals(1, first.size)
        assertTrue("first fatal index was ${first[0].requestIndex}", first[0].requestIndex in listOf(1, 2))
        assertEquals("NETWORK_ERROR", first[0].category)
        val subsequent = diagnostics.events.filter { it.stage == DownloadHttpStage.SUBSEQUENT_FAILURE_AFTER_FATAL }
        assertEquals(1, subsequent.size)
        assertTrue(subsequent[0].requestIndex in listOf(1, 2))
        assertTrue(first[0].requestIndex != subsequent[0].requestIndex)
        directory.deleteRecursively()
    }

    @Test
    fun `terminal summary reports truthful started success flushed and bytes`() {
        val directory = Files.createTempDirectory("summary-").toFile()
        val (playlist, view) = engineFixture()
        val fake = FakeRetriever()
        fake.handlers["https://cdn.example.test/init.mp4"] = { ok("INIT") }
        fake.handlers["https://cdn.example.test/s0.m4s"] = { ok("AAAA") }
        fake.handlers["https://cdn.example.test/s1.m4s"] = { ok("BBBB") }
        fake.handlers["https://cdn.example.test/s2.m4s"] = { ok("CCCC") }
        val diagnostics = RecordingDiagnostics()
        val result = HlsSegmentDownloadEngine(fake, directory, "summary", diagnostics = diagnostics)
            .download(playlist, view, "https://vidcore.example.test/movie/1")
        assertTrue(result is com.cineflow.app.domain.download.SegmentDownloadResult.Success)
        val summary = diagnostics.events.single { it.stage == DownloadHttpStage.DOWNLOAD_SUMMARY }
        val data = summary.category!!
        assertTrue(data.contains("expected=3"))
        assertTrue(data.contains("started=3"))
        assertTrue(data.contains("success=3"))
        assertTrue(data.contains("flushed=3"))
        assertTrue(data.contains("bytes=16"))
        assertTrue(data.contains("init=1"))
        assertTrue(data.contains("closed=true"))
        directory.deleteRecursively()
    }
}
