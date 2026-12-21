package com.cineflow.app.domain.download

import com.cineflow.app.domain.hls.ByteRange
import java.io.File
import java.net.URI

/** Diagnostic-only request classification; never affects request construction. */
enum class DownloadRequestKind { PLAYLIST, INITIALIZATION, MEDIA_SEGMENT }

data class SegmentRequest(
    val uri: URI,
    val referer: String,
    val byteRange: ByteRange? = null,
    val connectTimeoutMs: Long = 10_000L,
    val readTimeoutMs: Long = 15_000L,
    val maxBytes: Int = 16 * 1024 * 1024,
    val kind: DownloadRequestKind = DownloadRequestKind.MEDIA_SEGMENT,
    /** Diagnostic-only playlist-order media index; null for init/playlist requests. */
    val index: Int? = null,
)

enum class SegmentFetchError {
    HTTP_ERROR,
    TIMEOUT,
    CANCELLED,
    NETWORK_ERROR,
    RESPONSE_TOO_LARGE,
    CONTENT_LENGTH_MISMATCH,
    CONTENT_RANGE_MISMATCH,
    UNSUPPORTED_RANGE,
    INVALID_RANGE,
    INVALID_REQUEST,
}

data class SegmentFetchFailure(
    val error: SegmentFetchError,
    val status: Int? = null,
)

sealed interface SegmentFetchResult {
    data class Success(val bytes: ByteArray, val expectedLength: Long?) : SegmentFetchResult
    data class Failure(val failure: SegmentFetchFailure) : SegmentFetchResult
}

interface SegmentCall {
    fun execute(): SegmentFetchResult
    fun cancel()
}

interface SegmentRetriever {
    fun newCall(request: SegmentRequest): SegmentCall
}

enum class DownloadStage { PREFLIGHT, INITIALIZATION_MAP, SEGMENTS, FINALIZING }

enum class DownloadStatus { RUNNING, COMPLETED, FAILED, CANCELLED }

/** Immutable snapshot; never contains a URL, token, header, or secret. */
data class DownloadProgress(
    val completedSegments: Int,
    val totalSegments: Int,
    val downloadedBytes: Long,
    val expectedBytes: Long?,
    val stage: DownloadStage,
    val status: DownloadStatus,
)

enum class OutputFormat { FMP4, MPEG_TS }

enum class DownloadFailure {
    PREFLIGHT_REJECTED,
    HTTP_ERROR,
    TIMEOUT,
    CANCELLED,
    TRUNCATED_RESPONSE,
    UNEXPECTED_CONTENT_LENGTH,
    CONTENT_RANGE_MISMATCH,
    RESPONSE_TOO_LARGE,
    NETWORK_ERROR,
    WRITE_FAILED,
    WORKER_FAILED,
    INVALID_CONFIGURATION,
    DESTINATION_COLLISION,
}

sealed interface SegmentDownloadResult {
    data class Success(
        val outputFile: File,
        val format: OutputFormat,
        val bytesWritten: Long,
        val segmentCount: Int,
    ) : SegmentDownloadResult

    data class Failure(
        val failure: DownloadFailure,
        val progress: DownloadProgress,
    ) : SegmentDownloadResult
}
