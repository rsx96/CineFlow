package com.cineflow.app.data.download

import com.cineflow.app.domain.download.SegmentCall
import com.cineflow.app.domain.download.SegmentFetchError
import com.cineflow.app.domain.download.SegmentFetchFailure
import com.cineflow.app.domain.download.SegmentFetchResult
import com.cineflow.app.domain.download.SegmentRequest
import com.cineflow.app.domain.download.SegmentRetriever
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.net.ssl.SSLException
import java.util.concurrent.TimeUnit
import okhttp3.OkHttpClient
import okhttp3.Request
import okio.Buffer

/**
 * Isolated HTTP component for one media resource (initialization map or segment).
 *
 * The shared client is injected so many segments reuse one connection pool. No URL, token, cookie,
 * header, or body is logged; only safe diagnostic fields are passed to the injected sink. TLS
 * validation is unchanged and no header profile rotation or credential guessing is performed.
 */
class OkHttpSegmentRetriever(
    internal val httpClient: OkHttpClient = DownloadHttpClients.create(),
    private val diagnostics: DownloadHttpDiagnostics = NoOpDownloadHttpDiagnostics,
) : SegmentRetriever {

    override fun newCall(request: SegmentRequest): SegmentCall {
        val scheme = request.uri.scheme?.lowercase()
        if (scheme != "http" && scheme != "https") return FailedCall(SegmentFetchError.INVALID_REQUEST)
        if (request.uri.host.isNullOrEmpty() || request.referer.isBlank() || request.maxBytes <= 0) {
            return FailedCall(SegmentFetchError.INVALID_REQUEST)
        }
        val range = request.byteRange
        if (range != null && range.offset == null) return FailedCall(SegmentFetchError.UNSUPPORTED_RANGE)
        if (range != null && (range.offset!! < 0 || range.length <= 0)) {
            return FailedCall(SegmentFetchError.INVALID_RANGE)
        }
        val rangeStart = range?.offset
        val rangeEnd = if (range != null) {
            try {
                Math.addExact(rangeStart!!, Math.subtractExact(range.length, 1L))
            } catch (_: ArithmeticException) {
                return FailedCall(SegmentFetchError.INVALID_RANGE)
            }
        } else {
            null
        }

        val httpRequest = Request.Builder()
            .url(request.uri.toString())
            .header("Referer", request.referer)
            .header("Accept", "video/mp2t,application/octet-stream,video/mp4,*/*;q=0.5")
        if (range != null) {
            httpRequest.header("Range", "bytes=$rangeStart-$rangeEnd")
        }

        // newBuilder() inherits the shared dispatcher and connection pool; only the per-call
        // timeout overrides from the existing request model are changed.
        val callClient = httpClient.newBuilder()
            .connectTimeout(request.connectTimeoutMs, TimeUnit.MILLISECONDS)
            .readTimeout(request.readTimeoutMs, TimeUnit.MILLISECONDS)
            .build()
        val call = callClient.newCall(httpRequest.get().build())
        return object : SegmentCall {
            override fun cancel() = call.cancel()

            override fun execute(): SegmentFetchResult {
                val start = System.nanoTime()
                diagnostics.onEvent(event(DownloadHttpStage.STARTED, start))
                return try {
                    call.execute().use { response ->
                        if (!response.isSuccessful) {
                            diagnostics.onEvent(event(DownloadHttpStage.HTTP_ERROR, start, statusCode = response.code))
                            return@use SegmentFetchResult.Failure(
                                SegmentFetchFailure(SegmentFetchError.HTTP_ERROR, response.code),
                            )
                        }
                        val declaredLength = response.header("Content-Length")?.trim()?.toLongOrNull()
                        if (declaredLength != null && declaredLength > request.maxBytes) {
                            return@use SegmentFetchResult.Failure(
                                SegmentFetchFailure(SegmentFetchError.RESPONSE_TOO_LARGE),
                            )
                        }

                        val buffer = Buffer()
                        val source = response.body.source()
                        var total = 0L
                        while (true) {
                            val read = source.read(buffer, 8192L)
                            if (read == -1L) break
                            total += read
                            if (total > request.maxBytes) {
                                return@use SegmentFetchResult.Failure(
                                    SegmentFetchFailure(SegmentFetchError.RESPONSE_TOO_LARGE),
                                )
                            }
                        }
                        val bytes = buffer.readByteArray()

                        if (range != null) {
                            val match = response.header("Content-Range")?.trim()?.let { CONTENT_RANGE.matchEntire(it) }
                            val responseStart = match?.groupValues?.get(1)?.toLongOrNull()
                            val responseEnd = match?.groupValues?.get(2)?.toLongOrNull()
                            val totalText = match?.groupValues?.get(3)
                            val totalInRange = totalText?.toLongOrNull()
                            if (response.code != 206 || responseStart != rangeStart || responseEnd != rangeEnd ||
                                totalInRange == null || totalInRange <= rangeEnd!!
                            ) {
                                return@use SegmentFetchResult.Failure(
                                    SegmentFetchFailure(SegmentFetchError.CONTENT_RANGE_MISMATCH, response.code),
                                )
                            }
                        } else if (response.code == 206) {
                            return@use SegmentFetchResult.Failure(
                                SegmentFetchFailure(SegmentFetchError.CONTENT_RANGE_MISMATCH, response.code),
                            )
                        }

                        val expected = if (range != null) range.length else declaredLength
                        if (expected != null && bytes.size.toLong() != expected) {
                            return@use SegmentFetchResult.Failure(
                                SegmentFetchFailure(SegmentFetchError.CONTENT_LENGTH_MISMATCH, response.code),
                            )
                        }
                        diagnostics.onEvent(event(DownloadHttpStage.SUCCESS, start, bytes = total))
                        SegmentFetchResult.Success(bytes, expected)
                    }
                } catch (e: SocketTimeoutException) {
                    diagnostics.onEvent(event(DownloadHttpStage.UNKNOWN_TIMEOUT, start, e))
                    SegmentFetchResult.Failure(SegmentFetchFailure(SegmentFetchError.TIMEOUT))
                } catch (e: UnknownHostException) {
                    diagnostics.onEvent(event(DownloadHttpStage.DNS_FAILURE, start, e))
                    SegmentFetchResult.Failure(SegmentFetchFailure(SegmentFetchError.NETWORK_ERROR))
                } catch (e: SSLException) {
                    diagnostics.onEvent(event(classifySsl(e), start, e))
                    SegmentFetchResult.Failure(SegmentFetchFailure(SegmentFetchError.NETWORK_ERROR))
                } catch (e: IOException) {
                    val stage = if (call.isCanceled()) DownloadHttpStage.CANCELLED
                    else DownloadHttpStage.CONNECTION_OR_HEADERS_FAILURE
                    diagnostics.onEvent(event(stage, start, e))
                    val error = if (call.isCanceled()) SegmentFetchError.CANCELLED else SegmentFetchError.NETWORK_ERROR
                    SegmentFetchResult.Failure(SegmentFetchFailure(error))
                } catch (e: IllegalArgumentException) {
                    diagnostics.onEvent(event(DownloadHttpStage.CONNECTION_OR_HEADERS_FAILURE, start, e))
                    SegmentFetchResult.Failure(SegmentFetchFailure(SegmentFetchError.INVALID_REQUEST))
                }
            }

            private fun event(
                stage: DownloadHttpStage,
                start: Long,
                error: Throwable? = null,
                statusCode: Int? = null,
                bytes: Long? = null,
            ) = DownloadHttpEvent(
                kind = request.kind,
                stage = stage,
                exceptionClass = error?.javaClass?.simpleName,
                statusCode = statusCode,
                elapsedMs = elapsedMsSince(start),
                bytes = bytes,
                requestIndex = request.index,
            )
        }
    }

    private companion object {
        val CONTENT_RANGE = Regex("^bytes\\s+(\\d+)-(\\d+)/(\\d+|\\*)$", RegexOption.IGNORE_CASE)

        fun failed(error: SegmentFetchError) = FailedCall(error)
    }

    private class FailedCall(private val error: SegmentFetchError) : SegmentCall {
        override fun execute(): SegmentFetchResult =
            SegmentFetchResult.Failure(SegmentFetchFailure(error))

        override fun cancel() = Unit
    }
}
