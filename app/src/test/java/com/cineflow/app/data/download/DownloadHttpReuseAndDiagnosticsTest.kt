package com.cineflow.app.data.download

import com.cineflow.app.data.playlist.OkHttpHlsPlaylistRetriever
import com.cineflow.app.domain.download.DownloadRequestKind
import com.cineflow.app.domain.download.SegmentRequest
import com.cineflow.app.domain.playlist.PlaylistTextRequest
import java.io.IOException
import java.net.URI
import java.util.concurrent.TimeUnit
import okhttp3.EventListener
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.SocketPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class DownloadHttpReuseAndDiagnosticsTest {

    private class RecordingDiagnostics : DownloadHttpDiagnostics {
        val events = mutableListOf<DownloadHttpEvent>()
        override fun onEvent(event: DownloadHttpEvent) { events += event }
    }

    private fun segmentRequest(server: MockWebServer, range: Boolean = false) = SegmentRequest(
        uri = URI(server.url("/seg.m4s").toString()),
        referer = "https://vidcore.example.test/movie/1",
        byteRange = if (range) com.cineflow.app.domain.hls.ByteRange(100, 0, false) else null,
        connectTimeoutMs = 2_000,
        readTimeoutMs = 2_000,
    )

    @Test
    fun `production composition injects the same client into playlist and segment retrievers`() {
        val playlist = DefaultDownloadComponents.playlistRetriever() as OkHttpHlsPlaylistRetriever
        val segment = DefaultDownloadComponents.segmentRetriever() as OkHttpSegmentRetriever
        assertSame(playlist.httpClient, segment.httpClient)
    }

    @Test
    fun `shared client preserves timeout redirect and retry configuration`() {
        val client = (DefaultDownloadComponents.segmentRetriever() as OkHttpSegmentRetriever).httpClient
        assertEquals(10_000, client.connectTimeoutMillis)
        assertEquals(15_000, client.readTimeoutMillis)
        assertTrue(client.followRedirects)
        assertTrue(client.followSslRedirects)
        assertFalse(client.retryOnConnectionFailure)
        assertEquals(0, client.callTimeoutMillis)
    }

    @Test
    fun `playlist and segment requests keep headers and only send range when requested`() {
        val server = MockWebServer()
        val client = DownloadHttpClients.create()
        val diagnostics = RecordingDiagnostics()
        val playlistRetriever = OkHttpHlsPlaylistRetriever(client, diagnostics)
        val segmentRetriever = OkHttpSegmentRetriever(client, diagnostics)
        server.enqueue(MockResponse().setHeader("Content-Type", "application/vnd.apple.mpegurl")
            .setBody("#EXTM3U\n#EXT-X-ENDLIST\n"))
        server.enqueue(MockResponse().setBody("SEG"))
        server.enqueue(MockResponse().setBody("RANGED"))

        val playlistResult = playlistRetriever.newCall(PlaylistTextRequest(
            uri = URI(server.url("/index.m3u8").toString()),
            referer = "https://vidcore.example.test/movie/1",
            connectTimeoutMs = 2_000,
            readTimeoutMs = 2_000,
        )).execute()
        segmentRetriever.newCall(segmentRequest(server)).execute()
        segmentRetriever.newCall(segmentRequest(server, range = true)).execute()

        assertTrue(playlistResult is com.cineflow.app.domain.playlist.PlaylistTextResult.Success)
        val playlistHeaders = server.takeRequest().headers
        val segmentHeaders = server.takeRequest().headers
        val rangedHeaders = server.takeRequest().headers
        assertEquals("https://vidcore.example.test/movie/1", playlistHeaders["Referer"])
        assertTrue(playlistHeaders["Accept"]!!.contains("mpegurl"))
        assertEquals("https://vidcore.example.test/movie/1", segmentHeaders["Referer"])
        assertTrue(segmentHeaders["Accept"]!!.contains("video/mp2t"))
        assertEquals(null, segmentHeaders["Range"])
        assertEquals("bytes=0-99", rangedHeaders["Range"])
        listOf(playlistHeaders, segmentHeaders, rangedHeaders).forEach {
            assertFalse("unexpected User-Agent: ${it["User-Agent"]}",
                (it["User-Agent"] ?: "").contains("Mozilla"))
        }
        server.shutdown()
    }

    @Test
    fun `two sequential requests on one shared client reuse a single connection`() {
        val server = MockWebServer()
        val connections = mutableSetOf<String>()
        val listener = object : EventListener() {
            override fun connectionAcquired(call: okhttp3.Call, connection: okhttp3.Connection) {
                connections += System.identityHashCode(connection).toString()
            }
        }
        val factory = EventListener.Factory { listener }
        val client = OkHttpClient.Builder()
            .eventListenerFactory(factory)
            .connectTimeout(2, TimeUnit.SECONDS)
            .readTimeout(2, TimeUnit.SECONDS)
            .build()
        server.enqueue(MockResponse().setBody("A"))
        server.enqueue(MockResponse().setBody("B"))
        val retriever = OkHttpSegmentRetriever(client, RecordingDiagnostics())
        retriever.newCall(segmentRequest(server)).execute()
        retriever.newCall(segmentRequest(server)).execute()
        assertEquals(1, connections.size)
        server.shutdown()
    }

    @Test
    fun `diagnostics classify success http error timeout and cancellation`() {
        val server = MockWebServer()
        val diagnostics = RecordingDiagnostics()
        val client = OkHttpClient.Builder().connectTimeout(2, TimeUnit.SECONDS)
            .readTimeout(150, TimeUnit.MILLISECONDS).build()
        val retriever = OkHttpSegmentRetriever(client, diagnostics)
        val short = segmentRequest(server).copy(readTimeoutMs = 150)

        server.enqueue(MockResponse().setBody("OK"))
        retriever.newCall(short).execute()
        server.enqueue(MockResponse().setResponseCode(503).setBody("no"))
        retriever.newCall(short).execute()
        server.enqueue(MockResponse().setHeadersDelay(500, TimeUnit.MILLISECONDS).setBody("late"))
        retriever.newCall(short).execute()
        val cancelled = retriever.newCall(short)
        cancelled.cancel()
        cancelled.execute()

        val stages = diagnostics.events.map { it.stage }
        assertTrue(stages.contains(DownloadHttpStage.SUCCESS))
        assertTrue(stages.contains(DownloadHttpStage.HTTP_ERROR))
        assertTrue(stages.contains(DownloadHttpStage.UNKNOWN_TIMEOUT))
        assertTrue(stages.contains(DownloadHttpStage.CANCELLED))
        assertTrue(diagnostics.events.any { it.statusCode == 503 })
        server.shutdown()
    }

    @Test
    fun `diagnostic formatting never contains url token or referer values`() {
        val event = DownloadHttpEvent(
            kind = DownloadRequestKind.MEDIA_SEGMENT,

            stage = DownloadHttpStage.CONNECTION_OR_HEADERS_FAILURE,
            exceptionClass = IllegalStateException("https://host.invalid/seg?token=SECRET").javaClass.simpleName,
            statusCode = null,
            elapsedMs = 12,
            bytes = null,
        )
        val text = LogcatDownloadHttpDiagnostics.format(event)
        assertFalse(text.contains("http"))
        assertFalse(text.contains("token"))
        assertFalse(text.contains("SECRET"))
        assertTrue(text.contains("CONNECTION_OR_HEADERS_FAILURE"))
    }
}
