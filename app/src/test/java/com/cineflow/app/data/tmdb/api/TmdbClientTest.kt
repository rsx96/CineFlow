package com.cineflow.app.data.tmdb.api

import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class TmdbClientTest {

    private lateinit var server: MockWebServer

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    @Test
    fun `missing token returns configuration error without sending request`() = runBlocking {
        val transport = object : TmdbTransport {
            override suspend fun get(url: okhttp3.HttpUrl): TmdbHttpResponse {
                throw AssertionError("Transport must not be called when token is missing")
            }
        }
        val client = TmdbClient(
            tokenProvider = { "" },
            transport = transport,
            baseUrl = server.url("/3/"),
        )

        val result = client.popularMovies()
        assertTrue(result is TmdbResult.Failure)
        assertEquals(TmdbError.MissingConfiguration, (result as TmdbResult.Failure).error)
        assertEquals(0, server.requestCount)
    }

    @Test
    fun `http 404 maps to not found`() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(404).setBody("""{"status_message":"not found"}"""))
        val client = TmdbClient(tokenProvider = { "token" }, baseUrl = server.url("/3/"))

        val result = client.movieDetails(999)
        assertTrue(result is TmdbResult.Failure)
        assertEquals(TmdbError.NotFound, (result as TmdbResult.Failure).error)
    }

    @Test
    fun `http 429 maps to rate limited with retry after`() = runBlocking {
        server.enqueue(
            MockResponse()
                .setResponseCode(429)
                .setBody("{}")
                .addHeader("Retry-After", "7"),
        )
        val client = TmdbClient(tokenProvider = { "token" }, baseUrl = server.url("/3/"))

        val result = client.popularMovies()
        assertTrue(result is TmdbResult.Failure)
        val error = (result as TmdbResult.Failure).error
        assertTrue(error is TmdbError.RateLimited)
        assertEquals(7L, (error as TmdbError.RateLimited).retryAfterSeconds)
    }

    @Test
    fun `other http error maps to typed http failure`() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(500).setBody("oops"))
        val client = TmdbClient(tokenProvider = { "token" }, baseUrl = server.url("/3/"))

        val result = client.popularMovies()
        assertTrue(result is TmdbResult.Failure)
        val error = (result as TmdbResult.Failure).error
        assertTrue(error is TmdbError.Http)
        assertEquals(500, (error as TmdbError.Http).code)
    }

    @Test
    fun `network failure maps to typed network error`() = runBlocking {
        val transport = object : TmdbTransport {
            override suspend fun get(url: okhttp3.HttpUrl): TmdbHttpResponse {
                throw IOException("boom")
            }
        }
        val client = TmdbClient(
            tokenProvider = { "token" },
            transport = transport,
            baseUrl = "https://api.themoviedb.org/3/".toHttpUrl(),
        )

        val result = client.popularMovies()
        assertTrue(result is TmdbResult.Failure)
        assertTrue((result as TmdbResult.Failure).error is TmdbError.Network)
    }

    @Test
    fun `cancellation propagates instead of becoming a network failure`() = runBlocking {
        val cancelled = CancellationException("stop")
        val transport = object : TmdbTransport {
            override suspend fun get(url: okhttp3.HttpUrl): TmdbHttpResponse = throw cancelled
        }
        val client = TmdbClient(
            tokenProvider = { "token" },
            transport = transport,
            baseUrl = "https://api.themoviedb.org/3/".toHttpUrl(),
        )

        var thrown: Throwable? = null
        try {
            client.popularMovies()
        } catch (t: Throwable) {
            thrown = t
        }

        assertSame(cancelled, thrown)
    }

    @Test
    fun `invalid json maps to parsing error`() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(200).setBody("{not-json"))
        val client = TmdbClient(tokenProvider = { "token" }, baseUrl = server.url("/3/"))

        val result = client.movieDetails(1)
        assertTrue(result is TmdbResult.Failure)
        assertTrue((result as TmdbResult.Failure).error is TmdbError.Parsing)
    }

    @Test
    fun `pagination metadata is preserved in successful response`() = runBlocking {
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """{"page":3,"results":[{"id":1,"name":"Show"}],"total_pages":10,"total_results":200}""",
            ),
        )
        val client = TmdbClient(tokenProvider = { "token" }, baseUrl = server.url("/3/"))

        val result = client.popularTv(page = 3)
        assertTrue(result is TmdbResult.Success)
        val page = (result as TmdbResult.Success).value
        assertEquals(3, page.page)
        assertEquals(10, page.totalPages)
        assertEquals(200, page.totalResults)
        assertEquals(1, page.results.size)
    }

    @Test
    fun `requests include language and expected endpoint paths`() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"page":1,"results":[],"total_pages":1,"total_results":0}"""))
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"page":2,"results":[],"total_pages":5,"total_results":42}"""))
        val client = TmdbClient(tokenProvider = { "token" }, baseUrl = server.url("/3/"))

        client.trendingMovies(TmdbTimeWindow.Week, page = 1)
        client.discoverTv(page = 2, genreId = 18)

        val req1 = server.takeRequest()
        assertTrue(req1.path!!.contains("/trending/movie/week"))
        assertTrue(req1.path!!.contains("language=en-US"))
        assertTrue(req1.path!!.contains("page=1"))

        val req2 = server.takeRequest()
        assertTrue(req2.path!!.contains("/discover/tv"))
        assertTrue(req2.path!!.contains("with_genres=18"))
        assertTrue(req2.path!!.contains("page=2"))
    }
}
