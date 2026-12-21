package com.cineflow.app.data.tmdb

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.cineflow.app.BuildConfig
import com.cineflow.app.data.tmdb.api.TmdbClient
import com.cineflow.app.data.tmdb.api.TmdbResult
import com.cineflow.app.data.tmdb.api.TmdbTimeWindow
import com.cineflow.app.data.tmdb.config.TmdbConfig
import com.cineflow.app.data.tmdb.config.TmdbImageUrls
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.runBlocking
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Request
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class TmdbLiveInstrumentationTest {

    private data class ObservedRequest(
        val host: String,
        val hasAuthorization: Boolean,
        val path: String,
    )

    private fun isLiveTestEnabled(): Boolean {
        val args = InstrumentationRegistry.getArguments()
        val arg = args.getString("tmdbLiveTest") ?: args.getString("TMDB_LIVE_TEST")
        return arg == "true" ||
            System.getProperty("TMDB_LIVE_TEST") == "true" ||
            System.getenv("TMDB_LIVE_TEST") == "true"
    }

    private fun requireLiveOptInAndToken() {
        assumeTrue("Live TMDB instrumentation test not explicitly enabled", isLiveTestEnabled())
        assumeTrue("TMDB token not configured in BuildConfig", BuildConfig.TMDB_READ_ACCESS_TOKEN.isNotBlank())
    }

    private fun recordingClient(
        observed: MutableList<ObservedRequest>,
        tokenProvider: () -> String = { BuildConfig.TMDB_READ_ACCESS_TOKEN },
    ): OkHttpClient {
        // Mirror CineFlow's default OkHttp configuration (timeouts/retry/auth behavior)
        // while recording only non-sensitive request metadata for verification.
        val authInterceptor = Interceptor { chain ->
            val request = chain.request()
            val host = request.url.host
            if (!host.equals(TmdbConfig.API_HOST, ignoreCase = true)) {
                return@Interceptor chain.proceed(request)
            }
            val token = tokenProvider().trim()
            if (token.isBlank()) {
                return@Interceptor chain.proceed(request)
            }
            chain.proceed(
                request.newBuilder()
                    .header("Authorization", "Bearer $token")
                    .header("Accept", "application/json")
                    .build(),
            )
        }

        val recorder = Interceptor { chain ->
            val request = chain.request()
            observed.add(
                ObservedRequest(
                    host = request.url.host,
                    hasAuthorization = request.header("Authorization") != null,
                    path = request.url.encodedPath,
                ),
            )
            chain.proceed(request)
        }

        return OkHttpClient.Builder()
            .addInterceptor(authInterceptor)
            .addNetworkInterceptor(recorder)
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .writeTimeout(20, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .build()
    }

    @Test
    fun liveApiRequest_imageDownload_andHostIsolation_onDevice() = runBlocking {
        requireLiveOptInAndToken()

        val observed = CopyOnWriteArrayList<ObservedRequest>()
        val client = recordingClient(observed)
        val failures = mutableListOf<String>()

        // Test A: authenticated TMDB API request using CineFlow's actual TmdbClient and OkHttp transport/config.
        val tmdbClient = TmdbClient(
            tokenProvider = { BuildConfig.TMDB_READ_ACCESS_TOKEN },
            transport = com.cineflow.app.data.tmdb.api.OkHttpTmdbTransport(client),
        )

        var trending: com.cineflow.app.data.tmdb.dto.TmdbPageDto<com.cineflow.app.data.tmdb.dto.TmdbMovieDto>? = null
        try {
            val trendingResult = tmdbClient.trendingMovies(TmdbTimeWindow.Day, page = 1)
            if (trendingResult is TmdbResult.Success) {
                trending = trendingResult.value
                assertTrue("Test A: trending movies page invalid", trending.page >= 1)
                assertTrue("Test A: trending movies results empty", trending.results.isNotEmpty())
            } else {
                failures.add("Test A failed: typed error ${(trendingResult as TmdbResult.Failure).error::class.simpleName}")
            }
        } catch (t: Throwable) {
            failures.add("Test A failed: ${t::class.java.name}: ${t.message ?: "<no message>"}; cause=${t.cause?.javaClass?.name}")
        }

        // Test B: obtain poster path from live response, build URL via CineFlow helper, download with same OkHttp config.
        val posterPath = trending?.results?.firstNotNullOfOrNull { it.posterPath }
        val imageUrl = posterPath?.let { TmdbImageUrls.poster(it) }
        if (posterPath == null) {
            failures.add("Test B failed: no poster path available in live trending response")
        } else if (imageUrl == null) {
            failures.add("Test B failed: image URL helper returned null for live poster path")
        } else if (!imageUrl.startsWith("https://image.tmdb.org/")) {
            failures.add("Test B failed: image URL must target image.tmdb.org")
        } else {
            try {
                client.newCall(Request.Builder().url(imageUrl).get().build()).execute().use { response ->
                    if (!response.isSuccessful || response.code != 200) {
                        failures.add("Test B failed: image HTTP ${response.code}")
                    } else {
                        val body = response.body
                        val bytes = body.bytes()
                        val contentType = body.contentType()?.toString() ?: response.header("Content-Type")
                        if (bytes.isEmpty()) failures.add("Test B failed: image bytes empty")
                        if (contentType == null) {
                            failures.add("Test B failed: missing content type")
                        } else {
                            val ct = contentType.lowercase()
                            if (!(ct.startsWith("image/") || ct.contains("jpeg") || ct.contains("png") || ct.contains("webp"))) {
                                failures.add("Test B failed: unexpected content type '$ct'")
                            }
                        }
                        if (bytes.size <= 64) failures.add("Test B failed: implausibly small image payload (${bytes.size} bytes)")
                    }
                }
            } catch (t: Throwable) {
                val suppressed = t.suppressed.joinToString("; ") { s -> "${s::class.java.name}: ${s.message ?: ""}" }
                failures.add(
                    "Test B failed: ${t::class.java.name}: ${t.message ?: ""}" +
                        (t.cause?.let { "; cause=${it::class.java.name}: ${it.message ?: ""}" } ?: "") +
                        (if (suppressed.isNotBlank()) "; suppressed=[$suppressed]" else ""),
                )
            }
        }

        // Test C: host isolation / auth header restrictions (no values logged).
        val apiRequests = observed.filter { it.host.equals(TmdbConfig.API_HOST, ignoreCase = true) }
        if (apiRequests.isEmpty()) failures.add("Test C failed: no recorded API host requests")
        if (apiRequests.none { it.hasAuthorization }) failures.add("Test C failed: expected Authorization on api.themoviedb.org request")

        val imageHostRequests = observed.filter { it.host.equals("image.tmdb.org", ignoreCase = true) }
        if (imageUrl != null && imageHostRequests.isEmpty()) failures.add("Test C failed: no recorded image host requests")
        if (imageHostRequests.any { it.hasAuthorization }) failures.add("Test C failed: Authorization header must not be sent to image.tmdb.org")
        if (observed.any { !it.host.equals(TmdbConfig.API_HOST, ignoreCase = true) && it.hasAuthorization }) {
            failures.add("Test C failed: Authorization header must not be sent to non-API hosts")
        }

        if (failures.isNotEmpty()) {
            throw AssertionError(failures.joinToString("\n"))
        }
    }
}
