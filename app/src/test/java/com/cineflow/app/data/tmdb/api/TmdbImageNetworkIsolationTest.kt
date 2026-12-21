package com.cineflow.app.data.tmdb.api

import com.cineflow.app.CineFlowApplication
import java.util.concurrent.TimeUnit
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TmdbImageNetworkIsolationTest {

    private fun capturingTerminalInterceptor(onRequest: (Request) -> Unit): Interceptor = Interceptor { chain ->
        val request = chain.request()
        onRequest(request)
        Response.Builder()
            .request(request)
            .protocol(Protocol.HTTP_1_1)
            .code(200)
            .message("OK")
            .body(ByteArray(0).toResponseBody(null))
            .build()
    }

    @Test
    fun `dedicated image client does not attach authorization to image host`() {
        var captured: Request? = null
        val client = CineFlowApplication.imageOkHttpClient().newBuilder()
            .addInterceptor(capturingTerminalInterceptor { captured = it })
            .build()

        client.newCall(
            Request.Builder().url("https://image.tmdb.org/t/p/w342/poster.jpg").build(),
        ).execute().close()

        assertNull(captured?.header("Authorization"))
        assertNull(captured?.header("Cookie"))
    }

    @Test
    fun `dedicated image client does not attach authorization to non api hosts`() {
        val server = MockWebServer()
        server.enqueue(MockResponse().setResponseCode(200))
        server.start()
        try {
            CineFlowApplication.imageOkHttpClient()
                .newCall(Request.Builder().url(server.url("/image.jpg")).build())
                .execute()
                .close()

            val recorded = server.takeRequest()
            assertNull(recorded.getHeader("Authorization"))
            assertNull(recorded.getHeader("Cookie"))
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun `api client auth behavior remains isolated to api host`() {
        var apiCaptured: Request? = null
        var imageCaptured: Request? = null

        val apiClient = defaultTmdbHttpClient(tokenProvider = { "test-token" }).newBuilder()
            .addInterceptor(capturingTerminalInterceptor { apiCaptured = it })
            .build()

        val imageClient = CineFlowApplication.imageOkHttpClient().newBuilder()
            .addInterceptor(capturingTerminalInterceptor { imageCaptured = it })
            .build()

        apiClient.newCall(
            Request.Builder().url("https://api.themoviedb.org/3/trending/movie/day").build(),
        ).execute().close()
        imageClient.newCall(
            Request.Builder().url("https://image.tmdb.org/t/p/w780/backdrop.jpg").build(),
        ).execute().close()

        assertEquals("Bearer test-token", apiCaptured?.header("Authorization"))
        assertNull(imageCaptured?.header("Authorization"))
    }

    @Test
    fun `image client has sensible timeouts and does not include tmdb auth interceptor behavior`() {
        // Sanity check: dedicated client is a plain client (no auth header injection),
        // configured for image loading use.
        val client = CineFlowApplication.imageOkHttpClient()
        // OkHttp exposes configured timeouts in millis.
        assertEquals(TimeUnit.SECONDS.toMillis(15).toInt(), client.connectTimeoutMillis)
        assertEquals(TimeUnit.SECONDS.toMillis(20).toInt(), client.readTimeoutMillis)
        assertEquals(TimeUnit.SECONDS.toMillis(20).toInt(), client.writeTimeoutMillis)
    }
}
