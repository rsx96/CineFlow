package com.cineflow.app.data.download

import com.cineflow.app.domain.hls.ByteRange
import com.cineflow.app.domain.download.SegmentFetchError
import com.cineflow.app.domain.download.SegmentFetchResult
import com.cineflow.app.domain.download.SegmentRequest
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

class OkHttpSegmentRetrieverTest {

    private lateinit var server: MockWebServer
    private val retriever = OkHttpSegmentRetriever()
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

    private fun request(path: String, range: ByteRange? = null, maxBytes: Int = 1_000) = SegmentRequest(
        uri = URI.create(server.url(path).toString()),
        referer = referer,
        byteRange = range,
        connectTimeoutMs = 2_000,
        readTimeoutMs = 1_000,
        maxBytes = maxBytes,
    )

    @Test
    fun `simple segment with declared content length is accepted`() {
        server.enqueue(
            MockResponse()
                .setHeader("Content-Length", "4")
                .setBody("AAAA"),
        )

        val result = retriever.newCall(request("/seg.ts")).execute()

        assertTrue(result is SegmentFetchResult.Success)
        assertEquals(4L, (result as SegmentFetchResult.Success).expectedLength)
        assertEquals("GET", server.takeRequest().method)
    }

    @Test
    fun `http failure is typed with status`() {
        server.enqueue(MockResponse().setResponseCode(403).setBody("denied"))

        val result = retriever.newCall(request("/seg.ts")).execute()

        val failure = (result as SegmentFetchResult.Failure).failure
        assertEquals(SegmentFetchError.HTTP_ERROR, failure.error)
        assertEquals(403, failure.status)
    }

    @Test
    fun `byte range request validates content range`() {
        server.enqueue(
            MockResponse()
                .setResponseCode(206)
                .setHeader("Content-Range", "bytes 10-13/100")
                .setHeader("Content-Length", "4")
                .setBody("BBBB"),
        )

        val result = retriever.newCall(request("/seg.m4s", ByteRange(4, 10, false))).execute()

        assertTrue(result is SegmentFetchResult.Success)
        assertEquals("bytes=10-13", server.takeRequest().getHeader("Range"))
    }

    @Test
    fun `mismatched content range is rejected`() {
        server.enqueue(
            MockResponse()
                .setResponseCode(206)
                .setHeader("Content-Range", "bytes 20-23/100")
                .setHeader("Content-Length", "4")
                .setBody("BBBB"),
        )

        val result = retriever.newCall(request("/seg.m4s", ByteRange(4, 10, false))).execute()

        assertEquals(
            SegmentFetchError.CONTENT_RANGE_MISMATCH,
            (result as SegmentFetchResult.Failure).failure.error,
        )
    }

    @Test
    fun `content range with asterisk total is rejected`() {
        server.enqueue(
            MockResponse()
                .setResponseCode(206)
                .setHeader("Content-Range", "bytes 10-13/*")
                .setHeader("Content-Length", "4")
                .setBody("BBBB"),
        )

        val result = retriever.newCall(request("/seg.m4s", ByteRange(4, 10, false))).execute()

        assertEquals(
            SegmentFetchError.CONTENT_RANGE_MISMATCH,
            (result as SegmentFetchResult.Failure).failure.error,
        )
    }

    @Test
    fun `content range with invalid total is rejected`() {
        server.enqueue(
            MockResponse()
                .setResponseCode(206)
                .setHeader("Content-Range", "bytes 10-13/13")
                .setHeader("Content-Length", "4")
                .setBody("BBBB"),
        )

        val result = retriever.newCall(request("/seg.m4s", ByteRange(4, 10, false))).execute()

        assertEquals(
            SegmentFetchError.CONTENT_RANGE_MISMATCH,
            (result as SegmentFetchResult.Failure).failure.error,
        )
    }

    @Test
    fun `overflowing and negative ranges are rejected before a request`() {
        val overflow = retriever.newCall(
            request("/seg.m4s", ByteRange(2L, Long.MAX_VALUE, false)),
        ).execute()
        val negative = retriever.newCall(
            request("/seg.m4s", ByteRange(2L, -1L, false)),
        ).execute()

        assertEquals(SegmentFetchError.INVALID_RANGE, (overflow as SegmentFetchResult.Failure).failure.error)
        assertEquals(SegmentFetchError.INVALID_RANGE, (negative as SegmentFetchResult.Failure).failure.error)
        assertEquals(0, server.requestCount)
    }

    @Test
    fun `unexpected 206 for a non range request is rejected`() {
        server.enqueue(
            MockResponse()
                .setResponseCode(206)
                .setHeader("Content-Range", "bytes 0-3/100")
                .setHeader("Content-Length", "4")
                .setBody("AAAA"),
        )

        val result = retriever.newCall(request("/seg.ts")).execute()

        assertEquals(
            SegmentFetchError.CONTENT_RANGE_MISMATCH,
            (result as SegmentFetchResult.Failure).failure.error,
        )
    }

    @Test
    fun `read timeout is typed`() {
        server.enqueue(MockResponse().setBody("AAAA").setBodyDelay(1_500, TimeUnit.MILLISECONDS))

        val result = retriever.newCall(request("/slow.ts")).execute()

        assertEquals(
            SegmentFetchError.TIMEOUT,
            (result as SegmentFetchResult.Failure).failure.error,
        )
    }

    @Test
    fun `cancellation is typed`() {
        server.enqueue(MockResponse().setBody("AAAA").setBodyDelay(1_500, TimeUnit.MILLISECONDS))
        val call = retriever.newCall(request("/slow.ts"))
        val latch = CountDownLatch(1)
        var result: SegmentFetchResult? = null
        Thread {
            result = call.execute()
            latch.countDown()
        }.start()
        Thread.sleep(200)
        call.cancel()

        assertTrue(latch.await(5, TimeUnit.SECONDS))
        assertEquals(
            SegmentFetchError.CANCELLED,
            (result as SegmentFetchResult.Failure).failure.error,
        )
    }

    @Test
    fun `oversized response is rejected`() {
        server.enqueue(MockResponse().setBody("A".repeat(200)))

        val result = retriever.newCall(request("/huge.ts", maxBytes = 64)).execute()

        assertEquals(
            SegmentFetchError.RESPONSE_TOO_LARGE,
            (result as SegmentFetchResult.Failure).failure.error,
        )
    }
}
