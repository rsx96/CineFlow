package com.cineflow.app.data.playlist

import com.cineflow.app.domain.playlist.PlaylistRetrievalError
import com.cineflow.app.domain.playlist.PlaylistTextRequest
import com.cineflow.app.domain.playlist.PlaylistTextResult
import java.net.URI
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class OkHttpHlsPlaylistRetrieverTest {

    private lateinit var server: MockWebServer
    private val retriever = OkHttpHlsPlaylistRetriever()
    private val referer = "https://vidcore.example.test/movie/1263337"

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    private fun request(path: String, maxBytes: Int = 1_000_000) = PlaylistTextRequest(
        uri = URI.create(server.url(path).toString()),
        referer = referer,
        connectTimeoutMs = 2_000,
        readTimeoutMs = 1_000,
        maxBytes = maxBytes,
    )

    private fun playlistResponse() = MockResponse()
        .setHeader("Content-Type", "application/vnd.apple.mpegurl")
        .setBody(MASTER)

    @Test
    fun `successful master retrieval returns playlist text`() {
        server.enqueue(playlistResponse())

        val result = retriever.newCall(request("/master.m3u8")).execute()

        assertTrue(result is PlaylistTextResult.Success)
        assertTrue((result as PlaylistTextResult.Success).text.trimStart().startsWith("#EXTM3U"))
        assertEquals("application/vnd.apple.mpegurl", result.contentType)
        assertEquals("GET", server.takeRequest().method)
    }

    @Test
    fun `http error response is typed with status`() {
        server.enqueue(MockResponse().setResponseCode(404).setBody("missing"))

        val result = retriever.newCall(request("/missing.m3u8")).execute()

        val failure = (result as PlaylistTextResult.Failure).failure
        assertEquals(PlaylistRetrievalError.HTTP_ERROR, failure.error)
        assertEquals(404, failure.status)
    }

    @Test
    fun `ordinary redirects are followed safely`() {
        server.enqueue(
            MockResponse()
                .setResponseCode(302)
                .setHeader("Location", server.url("/final.m3u8").toString()),
        )
        server.enqueue(playlistResponse())

        val result = retriever.newCall(request("/redirect.m3u8")).execute()

        assertTrue(result is PlaylistTextResult.Success)
        assertEquals("/redirect.m3u8", server.takeRequest().path)
        assertEquals("/final.m3u8", server.takeRequest().path)
    }

    @Test
    fun `read timeout produces typed timeout error`() {
        server.enqueue(
            MockResponse()
                .setHeader("Content-Type", "application/vnd.apple.mpegurl")
                .setBody(MASTER)
                .setBodyDelay(1_500, TimeUnit.MILLISECONDS),
        )

        val result = retriever.newCall(request("/slow.m3u8")).execute()

        assertEquals(
            PlaylistRetrievalError.TIMEOUT,
            (result as PlaylistTextResult.Failure).failure.error,
        )
    }

    @Test
    fun `cancellation produces typed cancelled error`() {
        server.enqueue(
            MockResponse()
                .setHeader("Content-Type", "application/vnd.apple.mpegurl")
                .setBody(MASTER)
                .setBodyDelay(1_500, TimeUnit.MILLISECONDS),
        )
        val call = retriever.newCall(request("/slow.m3u8"))
        val latch = CountDownLatch(1)
        var result: PlaylistTextResult? = null
        val thread = Thread {
            result = call.execute()
            latch.countDown()
        }
        thread.start()
        Thread.sleep(200)
        call.cancel()

        assertTrue(latch.await(5, TimeUnit.SECONDS))
        assertEquals(
            PlaylistRetrievalError.CANCELLED,
            (result as PlaylistTextResult.Failure).failure.error,
        )
    }

    @Test
    fun `oversized response is rejected`() {
        server.enqueue(
            MockResponse()
                .setHeader("Content-Type", "text/plain")
                .setBody("#EXTM3U\n".repeat(100)),
        )

        val result = retriever.newCall(request("/huge.m3u8", maxBytes = 32)).execute()

        assertEquals(
            PlaylistRetrievalError.RESPONSE_TOO_LARGE,
            (result as PlaylistTextResult.Failure).failure.error,
        )
    }

    @Test
    fun `invalid playlist content is rejected`() {
        server.enqueue(MockResponse().setHeader("Content-Type", "text/plain").setBody("not a playlist"))

        val result = retriever.newCall(request("/bad.m3u8")).execute()

        assertEquals(
            PlaylistRetrievalError.MALFORMED_RESPONSE,
            (result as PlaylistTextResult.Failure).failure.error,
        )
    }

    @Test
    fun `unsupported content type is rejected`() {
        server.enqueue(MockResponse().setHeader("Content-Type", "application/json").setBody(MASTER))

        val result = retriever.newCall(request("/wrong.m3u8")).execute()

        assertEquals(
            PlaylistRetrievalError.UNSUPPORTED_CONTENT_TYPE,
            (result as PlaylistTextResult.Failure).failure.error,
        )
    }

    private companion object {
        const val MASTER = """
            #EXTM3U
            #EXT-X-STREAM-INF:BANDWIDTH=800000,RESOLUTION=640x360
            low/index.m3u8
            #EXT-X-STREAM-INF:BANDWIDTH=2400000,AVERAGE-BANDWIDTH=2100000,RESOLUTION=1280x720,FRAME-RATE=30.0,CODECS="avc1.4d401f,mp4a.40.2"
            mid/index.m3u8
        """
    }
}
