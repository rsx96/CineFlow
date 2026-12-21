package com.cineflow.app.data.playlist

import com.cineflow.app.data.download.DownloadHttpDiagnostics
import com.cineflow.app.data.download.DownloadHttpClients
import com.cineflow.app.data.download.DownloadHttpEvent
import com.cineflow.app.data.download.DownloadHttpStage
import com.cineflow.app.data.download.classifySsl
import com.cineflow.app.data.download.NoOpDownloadHttpDiagnostics
import com.cineflow.app.data.download.elapsedMsSince
import com.cineflow.app.domain.download.DownloadRequestKind
import com.cineflow.app.domain.playlist.PlaylistCall
import com.cineflow.app.domain.playlist.PlaylistRetrievalError
import com.cineflow.app.domain.playlist.PlaylistRetrievalFailure
import com.cineflow.app.domain.playlist.PlaylistRetriever
import com.cineflow.app.domain.playlist.PlaylistTextRequest
import com.cineflow.app.domain.playlist.PlaylistTextResult
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.net.ssl.SSLException
import okhttp3.OkHttpClient
import okhttp3.Request
import okio.Buffer

/**
 * Isolated playlist-text retrieval using the project's existing OkHttp dependency.
 *
 * The client is injected so playlist and segment requests can share one connection pool.
 * No playback or capture type is referenced. Standard platform TLS validation is left untouched,
 * redirects are followed normally, and a single fixed header set is used with no rotation.
 * Nothing here logs a URL, header, token, cookie, or response body.
 */
class OkHttpHlsPlaylistRetriever(
    internal val httpClient: OkHttpClient = DownloadHttpClients.create(),
    private val diagnostics: DownloadHttpDiagnostics = NoOpDownloadHttpDiagnostics,
) : PlaylistRetriever {

    override fun newCall(request: PlaylistTextRequest): PlaylistCall {
        val scheme = request.uri.scheme?.lowercase()
        if (scheme != "http" && scheme != "https") return FailedCall(PlaylistRetrievalError.INVALID_REQUEST)
        if (request.uri.host.isNullOrEmpty() || request.referer.isBlank() || request.maxBytes <= 0) {
            return FailedCall(PlaylistRetrievalError.INVALID_REQUEST)
        }

        val httpRequest = Request.Builder()
            .url(request.uri.toString())
            .header("Referer", request.referer)
            .header("Accept", ACCEPT)
            .get()
            .build()

        // newBuilder() inherits the shared dispatcher and connection pool; only the per-call
        // timeout overrides from the existing request model are changed.
        val callClient = httpClient.newBuilder()
            .connectTimeout(request.connectTimeoutMs, java.util.concurrent.TimeUnit.MILLISECONDS)
            .readTimeout(request.readTimeoutMs, java.util.concurrent.TimeUnit.MILLISECONDS)
            .build()
        val call = callClient.newCall(httpRequest)
        return object : PlaylistCall {
            override fun cancel() = call.cancel()

            override fun execute(): PlaylistTextResult {
                val start = System.nanoTime()
                diagnostics.onEvent(event(DownloadHttpStage.STARTED, start))
                return try {
                    call.execute().use { response ->
                        if (!response.isSuccessful) {
                            diagnostics.onEvent(event(DownloadHttpStage.HTTP_ERROR, start,
                                statusCode = response.code))
                            return@use PlaylistTextResult.Failure(
                                PlaylistRetrievalFailure(PlaylistRetrievalError.HTTP_ERROR, response.code),
                            )
                        }
                        val contentType = response.header("Content-Type")
                            ?.substringBefore(';')?.trim()?.lowercase()
                        if (contentType == null || !isPlaylistContentType(contentType)) {
                            return@use PlaylistTextResult.Failure(
                                PlaylistRetrievalFailure(PlaylistRetrievalError.UNSUPPORTED_CONTENT_TYPE),
                            )
                        }

                        val body = response.body
                        val buffer = Buffer()
                        val source = body.source()
                        var total = 0L
                        while (true) {
                            val read = source.read(buffer, 8192L)
                            if (read == -1L) break
                            total += read
                            if (total > request.maxBytes) {
                                return@use PlaylistTextResult.Failure(
                                    PlaylistRetrievalFailure(PlaylistRetrievalError.RESPONSE_TOO_LARGE),
                                )
                            }
                        }
                        val text = buffer.readUtf8()
                        if (!text.trimStart().startsWith("#EXTM3U")) {
                            return@use PlaylistTextResult.Failure(
                                PlaylistRetrievalFailure(PlaylistRetrievalError.MALFORMED_RESPONSE),
                            )
                        }
                        diagnostics.onEvent(event(DownloadHttpStage.SUCCESS, start, bytes = total))
                        PlaylistTextResult.Success(text, contentType)
                    }
                } catch (e: SocketTimeoutException) {
                    diagnostics.onEvent(event(DownloadHttpStage.UNKNOWN_TIMEOUT, start, e))
                    PlaylistTextResult.Failure(PlaylistRetrievalFailure(PlaylistRetrievalError.TIMEOUT))
                } catch (e: UnknownHostException) {
                    diagnostics.onEvent(event(DownloadHttpStage.DNS_FAILURE, start, e))
                    PlaylistTextResult.Failure(PlaylistRetrievalFailure(PlaylistRetrievalError.NETWORK_ERROR))
                } catch (e: SSLException) {
                    diagnostics.onEvent(event(classifySsl(e), start, e))
                    PlaylistTextResult.Failure(PlaylistRetrievalFailure(PlaylistRetrievalError.NETWORK_ERROR))
                } catch (e: IOException) {
                    val stage = if (call.isCanceled()) DownloadHttpStage.CANCELLED
                    else DownloadHttpStage.CONNECTION_OR_HEADERS_FAILURE
                    diagnostics.onEvent(event(stage, start, e))
                    val error = if (call.isCanceled()) PlaylistRetrievalError.CANCELLED
                    else PlaylistRetrievalError.NETWORK_ERROR
                    PlaylistTextResult.Failure(PlaylistRetrievalFailure(error))
                } catch (e: IllegalArgumentException) {
                    diagnostics.onEvent(event(DownloadHttpStage.CONNECTION_OR_HEADERS_FAILURE, start, e))
                    PlaylistTextResult.Failure(PlaylistRetrievalFailure(PlaylistRetrievalError.INVALID_REQUEST))
                }
            }

            private fun event(
                stage: DownloadHttpStage,
                start: Long,
                error: Throwable? = null,
                statusCode: Int? = null,
                bytes: Long? = null,
            ) = DownloadHttpEvent(
                kind = DownloadRequestKind.PLAYLIST,
                stage = stage,
                exceptionClass = error?.javaClass?.simpleName,
                statusCode = statusCode,
                elapsedMs = elapsedMsSince(start),
                bytes = bytes,
            )
        }
    }

    private companion object {
        const val ACCEPT = "application/vnd.apple.mpegurl,application/mpegurl,text/plain;q=0.9,*/*;q=0.5"

        fun isPlaylistContentType(contentType: String): Boolean =
            contentType.contains("mpegurl") || contentType.startsWith("text/") ||
                contentType == "application/octet-stream"
    }

    private class FailedCall(private val error: PlaylistRetrievalError) : PlaylistCall {
        override fun execute(): PlaylistTextResult =
            PlaylistTextResult.Failure(PlaylistRetrievalFailure(error))

        override fun cancel() = Unit
    }
}
