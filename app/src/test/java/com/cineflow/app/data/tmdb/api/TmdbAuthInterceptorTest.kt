package com.cineflow.app.data.tmdb.api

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

class TmdbAuthInterceptorTest {

    private fun capturingTerminalInterceptor(capture: (Request) -> Unit): Interceptor = Interceptor { chain ->
        val request = chain.request()
        capture(request)
        Response.Builder()
            .request(request)
            .protocol(Protocol.HTTP_1_1)
            .code(200)
            .message("OK")
            .body("{}".toResponseBody(null))
            .build()
    }

    @Test
    fun `attaches bearer token for exact api host`() {
        var captured: Request? = null
        val client = OkHttpClient.Builder()
            .addInterceptor(TmdbAuthInterceptor { "secret-token" })
            .addInterceptor(capturingTerminalInterceptor { captured = it })
            .build()

        client.newCall(
            Request.Builder().url("https://api.themoviedb.org/3/movie/popular").build(),
        ).execute().close()

        assertEquals("Bearer secret-token", captured?.header("Authorization"))
        assertEquals("application/json", captured?.header("Accept"))
    }

    @Test
    fun `does not attach token to image host`() {
        var captured: Request? = null
        val client = OkHttpClient.Builder()
            .addInterceptor(TmdbAuthInterceptor { "secret-token" })
            .addInterceptor(capturingTerminalInterceptor { captured = it })
            .build()

        client.newCall(
            Request.Builder().url("https://image.tmdb.org/t/p/w342/test.jpg").build(),
        ).execute().close()

        assertNull(captured?.header("Authorization"))
    }

    @Test
    fun `does not attach token to vidcore host`() {
        var captured: Request? = null
        val client = OkHttpClient.Builder()
            .addInterceptor(TmdbAuthInterceptor { "secret-token" })
            .addInterceptor(capturingTerminalInterceptor { captured = it })
            .build()

        client.newCall(
            Request.Builder().url("https://vidcore.io/embed/test").build(),
        ).execute().close()

        assertNull(captured?.header("Authorization"))
    }

    @Test
    fun `does not attach token to other hosts`() {
        val server = MockWebServer()
        server.enqueue(MockResponse().setResponseCode(200).setBody("{}"))
        server.start()
        try {
            val client = OkHttpClient.Builder()
                .addInterceptor(TmdbAuthInterceptor { "secret-token" })
                .build()
            client.newCall(Request.Builder().url(server.url("/3/movie/popular")).build()).execute().close()
            val recorded = server.takeRequest()
            assertNull(recorded.getHeader("Authorization"))
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun `blank token does not add authorization header on api host`() {
        var captured: Request? = null
        val client = OkHttpClient.Builder()
            .addInterceptor(TmdbAuthInterceptor { "   " })
            .addInterceptor(capturingTerminalInterceptor { captured = it })
            .build()

        client.newCall(
            Request.Builder().url("https://api.themoviedb.org/3/movie/popular").build(),
        ).execute().close()

        assertNull(captured?.header("Authorization"))
    }
}
