package com.cineflow.app.domain.playlist

import com.cineflow.app.domain.hls.HlsMasterPlaylistParser
import com.cineflow.app.domain.hls.HlsMediaPlaylistParser
import com.cineflow.app.domain.hls.IssueCode
import com.cineflow.app.domain.hls.KeyMethod
import com.cineflow.app.domain.hls.MediaPlaylist
import java.net.URI

/**
 * Headless orchestration for master retrieval, explicit quality selection, and selected-variant
 * playlist inspection. It never downloads segments, writes files, or touches playback types.
 *
 * Cancellation is sticky for the lifetime of a session: a call created after [cancel] is cancelled
 * before it can execute, closing the gap between cancellation and active-call registration.
 */
class HlsPlaylistSession(
    private val retriever: PlaylistRetriever,
    private val referer: String,
    private val requestFor: (URI) -> PlaylistTextRequest = { uri -> PlaylistTextRequest(uri, referer) },
) {
    private val cancellationLock = Any()
    private var masterView: MasterPlaylistView? = null
    private var activeCall: PlaylistCall? = null
    @Volatile private var cancelled = false

    fun cancel() {
        val call: PlaylistCall?
        synchronized(cancellationLock) {
            cancelled = true
            call = activeCall
        }
        call?.cancel()
    }

    fun load(uri: URI): PlaylistLoadResult {
        val text = when (val fetched = fetch(uri)) {
            is PlaylistTextResult.Failure ->
                return PlaylistLoadResult.Failure(PlaylistLoadFailure.Retrieval(fetched.failure))
            is PlaylistTextResult.Success -> fetched.text
        }

        val master = HlsMasterPlaylistParser.parse(text, uri)
        if (master.variants.isNotEmpty() || master.hasIFrameVariants || master.renditions.isNotEmpty()) {
            val view = MasterPlaylistView(
                sourceUri = uri,
                options = master.variants.mapIndexed { index, variant ->
                    QualityOption(
                        index = index,
                        uri = variant.uri,
                        bandwidth = variant.bandwidth,
                        averageBandwidth = variant.averageBandwidth,
                        resolution = variant.resolution,
                        frameRate = variant.frameRate,
                        codecs = variant.codecs,
                        audioGroup = variant.audioGroup,
                        subtitleGroup = variant.subtitleGroup,
                    )
                },
                renditionCount = master.renditions.size,
                hasIFrameVariants = master.hasIFrameVariants,
                issueCodes = master.issues.map { it.code },
            )
            masterView = view
            return PlaylistLoadResult.Master(view)
        }

        val media = HlsMediaPlaylistParser.parse(text, uri)
        if (media.segments.isNotEmpty()) {
            masterView = null
            return PlaylistLoadResult.DirectMedia(media, media.toView(uri))
        }

        val codes = (
            master.issues.map { it.code } + listOfNotNull(master.fatalIssue?.code) +
                media.issues.map { it.code } + listOfNotNull(media.fatalIssue?.code)
            ).distinct()
        masterView = null
        return PlaylistLoadResult.Failure(
            if (codes.isEmpty()) PlaylistLoadFailure.NoUsableVariants else PlaylistLoadFailure.Parse(codes),
        )
    }

    fun selectVariant(index: Int): VariantLoadResult {
        val master = masterView ?: return VariantLoadResult.Failure(PlaylistLoadFailure.InvalidSelection)
        val option = master.options.getOrNull(index)
            ?: return VariantLoadResult.Failure(PlaylistLoadFailure.InvalidSelection)

        val selectedText = when (val fetched = fetch(option.uri)) {
            is PlaylistTextResult.Failure ->
                return VariantLoadResult.Failure(PlaylistLoadFailure.Retrieval(fetched.failure))
            is PlaylistTextResult.Success -> fetched.text
        }
        val media = HlsMediaPlaylistParser.parse(selectedText, option.uri)
        if (media.segments.isEmpty()) {
            val codes = (media.issues.map { it.code } + listOfNotNull(media.fatalIssue?.code))
                .ifEmpty { listOf(IssueCode.EMPTY_PLAYLIST) }
            return VariantLoadResult.Failure(PlaylistLoadFailure.Parse(codes))
        }
        return VariantLoadResult.Loaded(media, media.toView(option.uri))
    }

    private fun fetch(uri: URI): PlaylistTextResult {
        val call = retriever.newCall(requestFor(uri))
        val cancelledBeforeRegistration = synchronized(cancellationLock) {
            activeCall = call
            cancelled
        }
        if (cancelledBeforeRegistration) {
            call.cancel()
            return PlaylistTextResult.Failure(
                PlaylistRetrievalFailure(PlaylistRetrievalError.CANCELLED),
            )
        }
        return try {
            call.execute()
        } finally {
            synchronized(cancellationLock) {
                if (activeCall === call) activeCall = null
            }
        }
    }

    private fun MediaPlaylist.toView(uri: URI): MediaPlaylistView {
        val codes = issues.map { it.code }
        val methods = buildSet {
            initializationMap?.key?.method?.let { add(it) }
            segments.forEach { segment -> segment.key?.method?.let { add(it) } }
        }
        val hints = buildSet {
            initializationMap?.uri?.let { add(containerHint(it)) }
            segments.forEach { add(containerHint(it.uri)) }
        }
        val totalDuration = if (segments.isNotEmpty() && segments.all { it.durationSeconds != null }) {
            segments.sumOf { it.durationSeconds ?: 0.0 }
        } else {
            null
        }
        return MediaPlaylistView(
            sourceUri = uri,
            playlistType = playlistType,
            isLive = !hasEndList,
            segmentCount = segments.size,
            totalDurationSeconds = totalDuration,
            containerHints = hints,
            hasInitializationMap = initializationMap != null,
            hasByteRanges = initializationMap?.byteRange != null || segments.any { it.byteRange != null },
            encryptionMethods = methods,
            encryptionSupported = codes.none {
                it == IssueCode.UNSUPPORTED_KEY_METHOD || it == IssueCode.UNSUPPORTED_KEY_FORMAT
            },
            unsupportedFeatureCodes = codes.filter { it in REPORTABLE_CODES }.distinct(),
        )
    }

    private fun containerHint(uri: URI): String = when (uri.path.substringAfterLast('.', "").lowercase()) {
        "m4s", "cmfv", "cmfa" -> "fragmented MP4"
        "mp4" -> "MP4"
        "ts" -> "MPEG-TS"
        "aac" -> "AAC"
        "mp3" -> "MP3"
        "" -> "unknown"
        else -> uri.path.substringAfterLast('.').uppercase()
    }

    private companion object {
        val REPORTABLE_CODES = setOf(
            IssueCode.MISSING_EXTINF,
            IssueCode.MISSING_SEGMENT_URI,
            IssueCode.BYTE_RANGE_UNRESOLVED_OFFSET,
            IssueCode.UNSUPPORTED_KEY_METHOD,
            IssueCode.UNSUPPORTED_KEY_FORMAT,
            IssueCode.UNSUPPORTED_TAG,
            IssueCode.INVALID_INITIALIZATION_MAP,
            IssueCode.DUPLICATE_INITIALIZATION_MAP,
            IssueCode.MALFORMED_ATTRIBUTE_LIST,
            IssueCode.MISSING_REQUIRED_ATTRIBUTE,
            IssueCode.INVALID_VALUE,
            IssueCode.LIVE_PLAYLIST,
            IssueCode.I_FRAME_STREAM_INF_UNSUPPORTED,
        )
    }
}
