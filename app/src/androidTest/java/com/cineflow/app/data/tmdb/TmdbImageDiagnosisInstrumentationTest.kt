package com.cineflow.app.data.tmdb

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.cineflow.app.BuildConfig
import com.cineflow.app.data.tmdb.api.OkHttpTmdbTransport
import com.cineflow.app.data.tmdb.api.TmdbClient
import com.cineflow.app.data.tmdb.api.TmdbResult
import com.cineflow.app.data.tmdb.api.TmdbTimeWindow
import com.cineflow.app.data.tmdb.config.TmdbConfig
import com.cineflow.app.data.tmdb.config.TmdbImageUrls
import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.runBlocking
import okhttp3.Dns
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Request
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class TmdbImageDiagnosisInstrumentationTest {

    private fun isLiveTestEnabled(): Boolean {
        val args = InstrumentationRegistry.getArguments()
        val arg = args.getString("tmdbLiveTest") ?: args.getString("TMDB_LIVE_TEST")
        return arg == "true" ||
            System.getProperty("TMDB_LIVE_TEST") == "true" ||
            System.getenv("TMDB_LIVE_TEST") == "true"
    }

    private fun baseClientBuilder(tokenProvider: () -> String = { BuildConfig.TMDB_READ_ACCESS_TOKEN }): OkHttpClient.Builder {
        // Mirror CineFlow's default OkHttp configuration (timeouts/retry/auth behavior).
        val authInterceptor = Interceptor { chain ->
            val request = chain.request()
            if (!request.url.host.equals(TmdbConfig.API_HOST, ignoreCase = true)) {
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
        return OkHttpClient.Builder()
            .addInterceptor(authInterceptor)
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .writeTimeout(20, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
    }

    private fun summarizeThrowable(t: Throwable?): String {
        if (t == null) return "none"
        val parts = mutableListOf<String>()
        var cur: Throwable? = t
        var depth = 0
        while (cur != null && depth < 6) {
            parts.add("${cur::class.java.name}:${cur.message ?: ""}")
            cur = cur.cause
            depth++
        }
        if (t.suppressed.isNotEmpty()) {
            parts.add("suppressed=" + t.suppressed.joinToString(" | ") { s -> "${s::class.java.name}:${s.message ?: ""}" })
        }
        return parts.joinToString(" <-cause- ")
    }

    private data class AttemptResult(
        val label: String,
        val success: Boolean,
        val httpCode: Int?,
        val byteCount: Int?,
        val contentType: String?,
        val error: String?,
        val resolvedV4Count: Int?,
        val resolvedV6Count: Int?,
    )

    private fun attemptDownload(
        label: String,
        client: OkHttpClient,
        url: String,
        resolvedV4Count: Int? = null,
        resolvedV6Count: Int? = null,
    ): AttemptResult {
        return try {
            client.newCall(Request.Builder().url(url).get().build()).execute().use { response ->
                if (!response.isSuccessful) {
                    AttemptResult(label, false, response.code, null, response.header("Content-Type"), "http_error_${response.code}", resolvedV4Count, resolvedV6Count)
                } else {
                    val body = response.body
                    val bytes = body.bytes()
                    val ct = body.contentType()?.toString() ?: response.header("Content-Type")
                    val ok = bytes.isNotEmpty() && bytes.size > 64 && (ct?.lowercase()?.let { it.startsWith("image/") || it.contains("jpeg") || it.contains("png") || it.contains("webp") } == true)
                    AttemptResult(label, ok, response.code, bytes.size, ct, if (ok) null else "invalid_payload", resolvedV4Count, resolvedV6Count)
                }
            }
        } catch (t: Throwable) {
            AttemptResult(label, false, null, null, null, summarizeThrowable(t), resolvedV4Count, resolvedV6Count)
        }
    }

    @Test
    fun diagnoseImageDownloadOnAndroid7() = runBlocking {
        assumeTrue("Live TMDB instrumentation test not explicitly enabled", isLiveTestEnabled())
        assumeTrue("TMDB token not configured in BuildConfig", BuildConfig.TMDB_READ_ACCESS_TOKEN.isNotBlank())

        val defaultClient = baseClientBuilder().build()
        val tmdbClient = TmdbClient(
            tokenProvider = { BuildConfig.TMDB_READ_ACCESS_TOKEN },
            transport = OkHttpTmdbTransport(defaultClient),
        )

        val trendingResult = tmdbClient.trendingMovies(TmdbTimeWindow.Day, 1)
        assertTrue(
            "API precondition failed: ${(trendingResult as? TmdbResult.Failure)?.error?.let { it::class.simpleName }}",
            trendingResult is TmdbResult.Success,
        )
        val trending = (trendingResult as TmdbResult.Success).value
        val posterPath = trending.results.firstNotNullOfOrNull { it.posterPath }
        assertNotNull("No poster path in trending response", posterPath)
        val imageUrl = TmdbImageUrls.poster(posterPath)
        assertNotNull("Image URL helper returned null", imageUrl)
        assertTrue("Image URL must target image.tmdb.org", imageUrl!!.startsWith("https://image.tmdb.org/"))

        val systemDns = Dns.SYSTEM
        val addresses = try {
            systemDns.lookup("image.tmdb.org")
        } catch (t: Throwable) {
            throw AssertionError("DNS lookup failed for image.tmdb.org: ${summarizeThrowable(t)}", t)
        }
        val v4 = addresses.filterIsInstance<Inet4Address>()
        val v6 = addresses.filterIsInstance<Inet6Address>()

        val results = mutableListOf<AttemptResult>()

        // Baseline: same/mirrored OkHttp config behavior as production defaults.
        results.add(attemptDownload("baseline_default_dns", baseClientBuilder().build(), imageUrl, v4.size, v6.size))

        if (v4.isNotEmpty()) {
            val v4OnlyClient = baseClientBuilder().dns { hostname ->
                if (hostname.equals("image.tmdb.org", ignoreCase = true)) v4 else systemDns.lookup(hostname)
            }.build()
            results.add(attemptDownload("dns_ipv4_only", v4OnlyClient, imageUrl, v4.size, v6.size))
        } else {
            results.add(AttemptResult("dns_ipv4_only", false, null, null, null, "no_ipv4_addresses_resolved", v4.size, v6.size))
        }

        if (v6.isNotEmpty()) {
            val v6OnlyClient = baseClientBuilder().dns { hostname ->
                if (hostname.equals("image.tmdb.org", ignoreCase = true)) v6 else systemDns.lookup(hostname)
            }.build()
            results.add(attemptDownload("dns_ipv6_only", v6OnlyClient, imageUrl, v4.size, v6.size))
        } else {
            results.add(AttemptResult("dns_ipv6_only", false, null, null, null, "no_ipv6_addresses_resolved", v4.size, v6.size))
        }

        val report = buildString {
            append("DNS image.tmdb.org v4=").append(v4.size).append(" v6=").append(v6.size).append('\n')
            results.forEach { r ->
                append("RESULT label=").append(r.label)
                    .append(" success=").append(r.success)
                    .append(" http=").append(r.httpCode)
                    .append(" bytes=").append(r.byteCount)
                    .append(" contentType=").append(r.contentType)
                    .append(" v4=").append(r.resolvedV4Count)
                    .append(" v6=").append(r.resolvedV6Count)
                    .append(" error=").append(r.error)
                    .append('\n')
            }
        }

        // Emit diagnostic report in test output (no tokens/headers/URLs with secrets; image URL is public CDN path).
        println(report)

        // Determination: require that diagnosis executed and produced comparative results.
        // We do not force success here if device/environment exhibits the investigated issue;
        // the report above is the evidence. At minimum API precondition succeeded and attempts ran.
        assertTrue("Diagnosis did not produce results", results.isNotEmpty())
    }
}
