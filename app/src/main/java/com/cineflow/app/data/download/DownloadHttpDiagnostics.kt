package com.cineflow.app.data.download

import android.util.Log
import com.cineflow.app.domain.download.DownloadRequestKind
import javax.net.ssl.SSLException
import javax.net.ssl.SSLHandshakeException
import javax.net.ssl.SSLPeerUnverifiedException
import javax.net.ssl.SSLProtocolException

/** Network stage classification. UNKNOWN_TIMEOUT is used when OkHttp cannot prove the phase. */
enum class DownloadHttpStage {
    STARTED,
    DNS_FAILURE,
    SSL_EXCEPTION,
    SSL_HANDSHAKE_EXCEPTION,
    SSL_PEER_VERIFICATION_EXCEPTION,
    SSL_PROTOCOL_EXCEPTION,
    SSL_OTHER_EXCEPTION,
    UNKNOWN_SSL_EXCEPTION,
    UNKNOWN_TIMEOUT,
    CONNECTION_OR_HEADERS_FAILURE,
    HTTP_ERROR,
    BODY_READ_FAILURE,
    CANCELLED,
    SUCCESS,
    FIRST_FATAL_FAILURE,
    SUBSEQUENT_FAILURE_AFTER_FATAL,
    DOWNLOAD_SUMMARY,
}

/**
 * Classifies an SSL-layer exception by its actual runtime type only. No message or peer detail is
 * inspected or emitted. A plain SSLException remains general because its message cannot be trusted
 * to identify a sub-phase without leaking host data.
 */
internal fun classifySsl(error: Throwable): DownloadHttpStage = when (error) {
    is SSLHandshakeException -> DownloadHttpStage.SSL_HANDSHAKE_EXCEPTION
    is SSLPeerUnverifiedException -> DownloadHttpStage.SSL_PEER_VERIFICATION_EXCEPTION
    is SSLProtocolException -> DownloadHttpStage.SSL_PROTOCOL_EXCEPTION
    is SSLException -> if (error.javaClass == SSLException::class.java) {
        DownloadHttpStage.SSL_EXCEPTION
    } else {
        DownloadHttpStage.SSL_OTHER_EXCEPTION
    }
    else -> DownloadHttpStage.UNKNOWN_SSL_EXCEPTION
}

/** Safe, URL-free diagnostic event. Only fields listed here may be emitted. */
data class DownloadHttpEvent(
    val kind: DownloadRequestKind,
    val stage: DownloadHttpStage,
    val exceptionClass: String? = null,
    val statusCode: Int? = null,
    val elapsedMs: Long,
    val bytes: Long? = null,
    val requestIndex: Int? = null,
    val category: String? = null,
    val inFlight: Int? = null,
    val schedulingStopped: Boolean? = null,
)

interface DownloadHttpDiagnostics {
    fun onEvent(event: DownloadHttpEvent)
}

object NoOpDownloadHttpDiagnostics : DownloadHttpDiagnostics {
    override fun onEvent(event: DownloadHttpEvent) = Unit
}

/** Production diagnostics: one short line per event with no URL, referer, header, or body data. */
class LogcatDownloadHttpDiagnostics : DownloadHttpDiagnostics {
    override fun onEvent(event: DownloadHttpEvent) {
        Log.d(TAG, format(event))
    }

    companion object {
        private const val TAG = "CineFlowDownloadHttp"

        internal fun format(event: DownloadHttpEvent): String =
            "kind=${event.kind} stage=${event.stage} index=${event.requestIndex ?: "-"} " +
                "status=${event.statusCode ?: "-"} elapsedMs=${event.elapsedMs} " +
                "bytes=${event.bytes ?: "-"} exception=${event.exceptionClass ?: "-"}" +
                (event.category?.let { " category=$it" } ?: "") +
                (event.inFlight?.let { " inFlight=$it" } ?: "") +
                (event.schedulingStopped?.let { " schedulingStopped=$it" } ?: "")
    }
}

internal fun elapsedMsSince(startNanos: Long): Long = (System.nanoTime() - startNanos) / 1_000_000L
