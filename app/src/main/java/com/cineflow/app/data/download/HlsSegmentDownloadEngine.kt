package com.cineflow.app.data.download

import com.cineflow.app.domain.download.DownloadFailure
import com.cineflow.app.domain.download.DownloadRequestKind
import com.cineflow.app.domain.download.DownloadProgress
import com.cineflow.app.domain.download.DownloadStage
import com.cineflow.app.domain.download.DownloadStatus
import com.cineflow.app.domain.download.OutputFormat
import com.cineflow.app.domain.download.SegmentDownloadResult
import com.cineflow.app.domain.download.SegmentFetchError
import com.cineflow.app.domain.download.SegmentFetchResult
import com.cineflow.app.domain.download.SegmentRequest
import com.cineflow.app.domain.download.SegmentRetriever
import com.cineflow.app.domain.download.SegmentCall
import com.cineflow.app.domain.download.HlsDownloadPreflight
import com.cineflow.app.domain.hls.ByteRange
import com.cineflow.app.domain.hls.MediaPlaylist
import com.cineflow.app.domain.playlist.MediaPlaylistView
import java.io.File
import java.io.FileOutputStream
import java.net.URI
import java.nio.file.FileAlreadyExistsException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * Standalone VOD HLS segment engine. Writes an app-private file supplied by the caller; no
 * MediaStore, public Downloads integration, playback coupling, or encryption is involved.
 */
class HlsSegmentDownloadEngine(
    private val retriever: SegmentRetriever,
    private val outputDirectory: File,
    private val baseName: String,
    private val concurrency: Int = 4,
    private val windowSize: Int = 8,
    private val onProgress: (DownloadProgress) -> Unit = {},
    private val indexer: Fmp4IndexWriter = Fmp4RandomAccessIndexer(),
    private val diagnostics: DownloadHttpDiagnostics = NoOpDownloadHttpDiagnostics,
) {
    @Volatile
    private var cancelled = false

    @Volatile
    private var currentProgress = DownloadProgress(0, 0, 0L, null, DownloadStage.PREFLIGHT, DownloadStatus.RUNNING)

    @Volatile
    private var wakeWorkers: (() -> Unit)? = null

    private val activeCalls = ConcurrentHashMap.newKeySet<SegmentCall>()
    private val registrationLock = Any()
    private val progressLock = Any()
    private val progressSequence = java.util.concurrent.atomic.AtomicLong(0)
    private var lastPublishedSequence = 0L
    @Volatile private var progressListener: ((DownloadProgress) -> Unit)? = onProgress

    companion object {
        const val MAX_CONCURRENCY = 4
        const val MAX_WINDOW_SIZE = 8
        const val RESOURCE_MAX_BYTES = 4 * 1024 * 1024
        // Conservative aggregate budget: (MAX_CONCURRENCY + MAX_WINDOW_SIZE) * RESOURCE_MAX_BYTES.
        const val MAX_TOTAL_BUFFER_BYTES = 48L * 1024 * 1024
    }

    fun progress(): DownloadProgress = currentProgress

    /** Replaces the progress listener; a no-op listener disables further callbacks. */
    fun setProgressListener(listener: (DownloadProgress) -> Unit) {
        synchronized(progressLock) { progressListener = listener }
    }

    /**
     * Publishes an already-computed snapshot. Ordering is enforced by the sequence assigned when
     * the snapshot was created; unchanged or older snapshots are skipped. Callbacks are invoked
     * outside every engine lock.
     */
    private fun publishProgress(snapshot: DownloadProgress, sequence: Long) {
        val listener = synchronized(progressLock) {
            if (sequence <= lastPublishedSequence || snapshot == currentProgress) return
            lastPublishedSequence = sequence
            currentProgress = snapshot
            progressListener
        }
        try {
            listener?.invoke(snapshot)
        } catch (_: Throwable) {
            // A listener must never alter download execution or terminal results.
        }
    }

    private fun nextProgressSequence(): Long = progressSequence.incrementAndGet()

    fun cancel() {
        synchronized(registrationLock) {
            cancelled = true
            activeCalls.forEach { it.cancel() }
        }
        wakeWorkers?.invoke()
    }

    fun download(
        playlist: MediaPlaylist,
        view: MediaPlaylistView,
        referer: String,
    ): SegmentDownloadResult {
        if (concurrency <= 0 || windowSize <= 0 || concurrency > MAX_CONCURRENCY || windowSize > MAX_WINDOW_SIZE) {
            currentProgress = currentProgress.copy(stage = DownloadStage.PREFLIGHT, status = DownloadStatus.FAILED)
            return SegmentDownloadResult.Failure(DownloadFailure.INVALID_CONFIGURATION, currentProgress)
        }
        // Effective window is clamped so that (concurrency + window) * per-resource cap never
        // exceeds the documented aggregate in-memory budget.
        val budgetSlots = ((MAX_TOTAL_BUFFER_BYTES / RESOURCE_MAX_BYTES).toInt() - concurrency)
            .coerceAtLeast(1)
        val effectiveWindow = windowSize.coerceAtMost(budgetSlots).coerceAtMost(MAX_WINDOW_SIZE)

        val preflight = HlsDownloadPreflight.validate(playlist, view)
        if (!preflight.accepted) {
            currentProgress = currentProgress.copy(stage = DownloadStage.PREFLIGHT, status = DownloadStatus.FAILED)
            return SegmentDownloadResult.Failure(DownloadFailure.PREFLIGHT_REJECTED, currentProgress)
        }
        val format = preflight.format!!
        val hasMap = playlist.initializationMap != null
        val cancellationAccepted = { synchronized(registrationLock) { cancelled } }

        val items = buildList {
            playlist.initializationMap?.let {
                add(DownloadItem(it.uri, it.byteRange, DownloadRequestKind.INITIALIZATION, null))
            }
            playlist.segments.forEachIndexed { i, segment ->
                add(DownloadItem(segment.uri, segment.byteRange, DownloadRequestKind.MEDIA_SEGMENT, i))
            }
        }
        val initCount = if (hasMap) 1 else 0
        val total = items.size
        val workerCount = concurrency.coerceAtLeast(1).coerceAtMost(total)

        publishProgress(
            DownloadProgress(
                0, total - initCount, 0L, null,
                if (hasMap) DownloadStage.INITIALIZATION_MAP else DownloadStage.SEGMENTS,
                DownloadStatus.RUNNING,
            ),
            nextProgressSequence(),
        )

        val finalExtension = if (format == OutputFormat.FMP4) ".mp4" else ".ts"
        val finalFile = File(outputDirectory, sanitizeName(baseName) + finalExtension)
        // Fail-safe: never overwrite or delete a destination that existed before this operation.
        if (finalFile.exists()) {
            publishProgress(
                currentProgress.copy(stage = DownloadStage.PREFLIGHT, status = DownloadStatus.FAILED),
                nextProgressSequence(),
            )
            return SegmentDownloadResult.Failure(DownloadFailure.DESTINATION_COLLISION, currentProgress)
        }
        val temp = File.createTempFile("cineflow-hls-", ".part", outputDirectory)
        @Suppress("PLATFORM_CLASS_MAPPED_TO_KOTLIN") val lock = java.lang.Object()
        wakeWorkers = { synchronized(lock) { lock.notifyAll() } }
        var outputCreatedByThisOperation = false
        val slots = arrayOfNulls<ByteArray>(total)
        var next = 0
        var flushed = 0
        var fatal: DownloadFailure? = null
        var written = 0L
        var expectedKnown = true
        var expectedTotal = 0L
        var requestsStarted = 0
        var successfulResults = 0
        var outputClosed = false
        val operationStartNanos = System.nanoTime()

        val executor = Executors.newFixedThreadPool(
            workerCount,
        ) { runnable -> Thread(runnable, "hls-segment-worker").apply { isDaemon = true } }
        val issued = BooleanArray(total)

        try {
            FileOutputStream(temp).use { output ->
                val worker = Runnable worker@{
                    while (!cancelled && fatal == null) {
                        val index = synchronized(lock) {
                            if (next < total) next++ else -1
                        }
                        if (index < 0) return@worker

                        synchronized(lock) {
                            while (index - flushed >= effectiveWindow && !cancelled && fatal == null) {
                                try {
                                    lock.wait(50L)
                                } catch (_: InterruptedException) {
                                    Thread.currentThread().interrupt()
                                    return@worker
                                }
                            }
                        }
                        if (cancelled || fatal != null) return@worker

                        if (cancellationAccepted()) return@worker
                        synchronized(registrationLock) { issued[index] = true }
                        if (items[index].kind == DownloadRequestKind.MEDIA_SEGMENT) requestsStarted++
                        val call = retriever.newCall(
                            SegmentRequest(
                                uri = items[index].uri,
                                referer = referer,
                                byteRange = items[index].range,
                                maxBytes = RESOURCE_MAX_BYTES,
                                kind = items[index].kind,
                                index = items[index].index,
                            ),
                        )
                        // Registration and cancellation share one lock: once cancel() is accepted,
                        // no request may start afterwards.
                        synchronized(registrationLock) {
                            if (cancelled) {
                                call.cancel()
                                return@worker
                            }
                            activeCalls.add(call)
                        }
                        val result = try {
                            call.execute()
                        } finally {
                            activeCalls.remove(call)
                        }

                        var pendingProgress: Pair<DownloadProgress, Long>? = null
                        when (result) {
                            is SegmentFetchResult.Failure -> synchronized(lock) {
                                val category = mapFailure(result).name
                                if (fatal == null) {
                                    fatal = mapFailure(result)
                                    diagnostics.onEvent(engineEvent(
                                        DownloadHttpStage.FIRST_FATAL_FAILURE,
                                        items[index].index,
                                        category,
                                        operationStartNanos,
                                        inFlight = activeCalls.size,
                                        schedulingStopped = true,
                                    ))
                                } else {
                                    diagnostics.onEvent(engineEvent(
                                        DownloadHttpStage.SUBSEQUENT_FAILURE_AFTER_FATAL,
                                        items[index].index,
                                        category,
                                        operationStartNanos,
                                    ))
                                }
                                lock.notifyAll()
                            }

                            is SegmentFetchResult.Success -> synchronized(lock) {
                                if (fatal == null && result.expectedLength != null) {
                                    if (result.bytes.size < result.expectedLength) {
                                        fatal = DownloadFailure.TRUNCATED_RESPONSE
                                        lock.notifyAll()
                                        return@synchronized
                                    }
                                    if (result.bytes.size > result.expectedLength) {
                                        fatal = DownloadFailure.UNEXPECTED_CONTENT_LENGTH
                                        lock.notifyAll()
                                        return@synchronized
                                    }
                                }
                                slots[index] = result.bytes
                                if (items[index].kind == DownloadRequestKind.MEDIA_SEGMENT) successfulResults++
                                expectedKnown = expectedKnown && result.expectedLength != null
                                expectedTotal += result.expectedLength ?: result.bytes.size.toLong()
                                while (flushed < total && slots[flushed] != null) {
                                    val bytes = slots[flushed]!!
                                    output.write(bytes)
                                    written += bytes.size
                                    slots[flushed] = null
                                    flushed++
                                    val completed = (flushed - initCount).coerceAtLeast(0)
                                    pendingProgress = currentProgress.copy(
                                        completedSegments = completed,
                                        downloadedBytes = written,
                                        expectedBytes = if (expectedKnown) expectedTotal else null,
                                        stage = if (flushed <= initCount && hasMap) {
                                            DownloadStage.INITIALIZATION_MAP
                                        } else {
                                            DownloadStage.SEGMENTS
                                        },
                                    ) to nextProgressSequence()
                                }
                                lock.notifyAll()
                            }
                        }
                        pendingProgress?.let { (snapshot, sequence) ->
                            publishProgress(snapshot, sequence)
                        }
                    }
                }
                repeat(workerCount) { executor.execute(worker) }
                executor.shutdown()
                if (!executor.awaitTermination(30, TimeUnit.MINUTES)) {
                    executor.shutdownNow()
                    activeCalls.forEach { it.cancel() }
                }
            }
            // FileOutputStream.use closes the stream (including on exceptions); reaching this
            // line means the use block completed and close was attempted successfully.
            outputClosed = true

            val terminalError = when {
                cancellationAccepted() && issued.any { it } -> DownloadFailure.CANCELLED
                fatal != null && fatal != DownloadFailure.CANCELLED -> fatal
                flushed != total -> DownloadFailure.WORKER_FAILED
                expectedKnown && written != expectedTotal -> DownloadFailure.UNEXPECTED_CONTENT_LENGTH
                else -> null
            }
            emitSummary(operationStartNanos, total, initCount, requestsStarted, successfulResults, flushed, written, hasMap, outputClosed)
            wakeWorkers = null
            // Cancellation accepted before any request began: report it without touching any
            // destination, even if one already existed at operation start.
            if (cancellationAccepted() && !issued.any { it }) {
                cleanup(temp, finalFile, false)
                publishProgress(
                    currentProgress.copy(status = DownloadStatus.CANCELLED),
                    nextProgressSequence(),
                )
                return SegmentDownloadResult.Failure(DownloadFailure.CANCELLED, currentProgress)
            }
            if (terminalError != null) {
                cleanup(temp, finalFile, outputCreatedByThisOperation)
                publishProgress(
                    currentProgress.copy(
                        stage = if (cancelled) currentProgress.stage else DownloadStage.SEGMENTS,
                        status = if (cancelled) DownloadStatus.CANCELLED else DownloadStatus.FAILED,
                    ),
                    nextProgressSequence(),
                )
                return SegmentDownloadResult.Failure(terminalError, currentProgress)
            }

            // Index only newly assembled, fully validated fMP4 output, before the atomic commit.
            if (cancellationAccepted()) {
                cleanup(temp, finalFile, false)
                publishProgress(
                    currentProgress.copy(status = DownloadStatus.CANCELLED),
                    nextProgressSequence(),
                )
                return SegmentDownloadResult.Failure(DownloadFailure.CANCELLED, currentProgress)
            }
            if (format == OutputFormat.FMP4) {
                when (indexer.index(temp, cancellationAccepted)) {
                    is IndexOutcome.Indexed, is IndexOutcome.Skipped -> Unit
                    is IndexOutcome.Failed -> {
                        cleanup(temp, finalFile, false)
                        publishProgress(
                            currentProgress.copy(status = DownloadStatus.FAILED),
                            nextProgressSequence(),
                        )
                        return SegmentDownloadResult.Failure(DownloadFailure.WRITE_FAILED, currentProgress)
                    }
                    IndexOutcome.Cancelled -> {
                        cleanup(temp, finalFile, false)
                        publishProgress(
                            currentProgress.copy(status = DownloadStatus.CANCELLED),
                            nextProgressSequence(),
                        )
                        return SegmentDownloadResult.Failure(DownloadFailure.CANCELLED, currentProgress)
                    }
                }
            }
            if (cancellationAccepted()) {
                cleanup(temp, finalFile, false)
                publishProgress(
                    currentProgress.copy(status = DownloadStatus.CANCELLED),
                    nextProgressSequence(),
                )
                return SegmentDownloadResult.Failure(DownloadFailure.CANCELLED, currentProgress)
            }

            publishProgress(
                currentProgress.copy(stage = DownloadStage.FINALIZING),
                nextProgressSequence(),
            )
            // createFile is an atomic no-overwrite operation; it closes the exists()/rename race.
            try {
                Files.createFile(finalFile.toPath())
                outputCreatedByThisOperation = true
            } catch (_: FileAlreadyExistsException) {
                cleanup(temp, finalFile, false)
                publishProgress(
                    currentProgress.copy(status = DownloadStatus.FAILED),
                    nextProgressSequence(),
                )
                return SegmentDownloadResult.Failure(DownloadFailure.DESTINATION_COLLISION, currentProgress)
            } catch (_: Throwable) {
                cleanup(temp, finalFile, false)
                publishProgress(
                    currentProgress.copy(status = DownloadStatus.FAILED),
                    nextProgressSequence(),
                )
                return SegmentDownloadResult.Failure(DownloadFailure.WRITE_FAILED, currentProgress)
            }
            try {
                Files.copy(temp.toPath(), finalFile.toPath(), StandardCopyOption.REPLACE_EXISTING)
            } catch (_: Throwable) {
                cleanup(temp, finalFile, true)
                publishProgress(
                    currentProgress.copy(status = DownloadStatus.FAILED),
                    nextProgressSequence(),
                )
                return SegmentDownloadResult.Failure(DownloadFailure.WRITE_FAILED, currentProgress)
            }
            try { temp.delete() } catch (_: Throwable) {}
            publishProgress(
                currentProgress.copy(
                    completedSegments = total - initCount,
                    downloadedBytes = written,
                    expectedBytes = if (expectedKnown) expectedTotal else null,
                    stage = DownloadStage.FINALIZING,
                    status = DownloadStatus.COMPLETED,
                ),
                nextProgressSequence(),
            )
            return SegmentDownloadResult.Success(finalFile, format, written, total - initCount)
        } catch (_: Throwable) {
            emitSummary(operationStartNanos, total, initCount, requestsStarted, successfulResults, flushed, written, hasMap, outputClosed)
            wakeWorkers = null
            cleanup(temp, finalFile, outputCreatedByThisOperation)
            publishProgress(
                currentProgress.copy(status = DownloadStatus.FAILED),
                nextProgressSequence(),
            )
            return SegmentDownloadResult.Failure(DownloadFailure.WRITE_FAILED, currentProgress)
        }
    }

    private fun engineEvent(
        stage: DownloadHttpStage,
        requestIndex: Int?,
        category: String,
        startedNanos: Long,
        inFlight: Int? = null,
        schedulingStopped: Boolean? = null,
    ): DownloadHttpEvent = DownloadHttpEvent(
        kind = DownloadRequestKind.MEDIA_SEGMENT,
        stage = stage,
        elapsedMs = elapsedMsSince(startedNanos),
        requestIndex = requestIndex,
        category = category,
        inFlight = inFlight,
        schedulingStopped = schedulingStopped,
    )

    /** One compact terminal record; counters come from the engine, never from response estimates. */
    private fun emitSummary(
        startedNanos: Long,
        total: Int,
        initCount: Int,
        requestsStarted: Int,
        successfulResults: Int,
        flushed: Int,
        written: Long,
        hasMap: Boolean,
        outputClosed: Boolean,
    ) {
        val summary = "expected=${total - initCount} started=$requestsStarted " +
            "success=$successfulResults flushed=${flushed - initCount} finalFlushed=$flushed " +
            "init=${if (hasMap && flushed > 0) 1 else 0} bytes=$written closed=$outputClosed"
        diagnostics.onEvent(engineEvent(DownloadHttpStage.DOWNLOAD_SUMMARY, null, summary, startedNanos))
    }

    private fun mapFailure(result: SegmentFetchResult.Failure): DownloadFailure =
        when (result.failure.error) {
            SegmentFetchError.HTTP_ERROR -> DownloadFailure.HTTP_ERROR
            SegmentFetchError.TIMEOUT -> DownloadFailure.TIMEOUT
            SegmentFetchError.CANCELLED -> DownloadFailure.CANCELLED
            SegmentFetchError.RESPONSE_TOO_LARGE -> DownloadFailure.RESPONSE_TOO_LARGE
            SegmentFetchError.CONTENT_RANGE_MISMATCH -> DownloadFailure.CONTENT_RANGE_MISMATCH
            SegmentFetchError.NETWORK_ERROR -> DownloadFailure.NETWORK_ERROR
            else -> DownloadFailure.WORKER_FAILED
        }

    /** Deletes only files created by this operation; never a pre-existing destination. */
    private fun cleanup(temp: File, finalFile: File, outputCreatedByThisOperation: Boolean) {
        try { temp.delete() } catch (_: Throwable) {}
        if (outputCreatedByThisOperation) {
            try { finalFile.delete() } catch (_: Throwable) {}
        }
    }

    private fun sanitizeName(name: String): String =
        name.replace(Regex("[^A-Za-z0-9._-]"), "_").take(80).ifEmpty { "hls-download" }

    private data class DownloadItem(
        val uri: URI,
        val range: ByteRange?,
        val kind: DownloadRequestKind = DownloadRequestKind.MEDIA_SEGMENT,
        val index: Int? = null,
    )
}
