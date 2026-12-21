package com.cineflow.app.domain.playlist

import com.cineflow.app.domain.hls.IssueCode
import com.cineflow.app.domain.hls.KeyMethod
import com.cineflow.app.domain.hls.MediaPlaylist
import com.cineflow.app.domain.hls.Resolution
import java.net.URI

/** Input and typed results for isolated playlist text retrieval. No URL is ever logged. */
data class PlaylistTextRequest(
    val uri: URI,
    val referer: String,
    val connectTimeoutMs: Long = 10_000L,
    val readTimeoutMs: Long = 15_000L,
    val maxBytes: Int = 1_000_000,
)

enum class PlaylistRetrievalError {
    HTTP_ERROR,
    TIMEOUT,
    CANCELLED,
    MALFORMED_RESPONSE,
    UNSUPPORTED_CONTENT_TYPE,
    RESPONSE_TOO_LARGE,
    NETWORK_ERROR,
    INVALID_REQUEST,
}

data class PlaylistRetrievalFailure(
    val error: PlaylistRetrievalError,
    val status: Int? = null,
)

sealed interface PlaylistTextResult {
    data class Success(val text: String, val contentType: String?) : PlaylistTextResult
    data class Failure(val failure: PlaylistRetrievalFailure) : PlaylistTextResult
}

interface PlaylistCall {
    fun execute(): PlaylistTextResult
    fun cancel()
}

interface PlaylistRetriever {
    fun newCall(request: PlaylistTextRequest): PlaylistCall
}

/** One user-selectable master variant; source order is preserved by index. */
data class QualityOption(
    val index: Int,
    val uri: URI,
    val bandwidth: Long?,
    val averageBandwidth: Long?,
    val resolution: Resolution?,
    val frameRate: Double?,
    val codecs: String?,
    val audioGroup: String?,
    val subtitleGroup: String?,
) {
    /** Sanitized display lines; never includes the URI or any query parameter. */
    fun displayLines(): List<String> = buildList {
        resolution?.let { add("${it.width}x${it.height}") }
        bandwidth?.let { add("${it / 1000} kbps") }
        averageBandwidth?.let { add("avg ${it / 1000} kbps") }
        frameRate?.let { add("${it}fps") }
        codecs?.let { add(it) }
    }
}

data class MasterPlaylistView(
    val sourceUri: URI,
    val options: List<QualityOption>,
    val renditionCount: Int,
    val hasIFrameVariants: Boolean,
    val issueCodes: List<IssueCode>,
)

data class MediaPlaylistView(
    val sourceUri: URI,
    val playlistType: String?,
    val isLive: Boolean,
    val segmentCount: Int,
    /** Null unless every segment declares an EXTINF duration. */
    val totalDurationSeconds: Double?,
    val containerHints: Set<String>,
    val hasInitializationMap: Boolean,
    val hasByteRanges: Boolean,
    val encryptionMethods: Set<KeyMethod>,
    val encryptionSupported: Boolean,
    val unsupportedFeatureCodes: List<IssueCode>,
)

sealed interface PlaylistLoadFailure {
    data class Retrieval(val failure: PlaylistRetrievalFailure) : PlaylistLoadFailure
    data class Parse(val issueCodes: List<IssueCode>) : PlaylistLoadFailure
    data object NoUsableVariants : PlaylistLoadFailure
    data object InvalidSelection : PlaylistLoadFailure
}

sealed interface PlaylistLoadResult {
    data class Master(val view: MasterPlaylistView) : PlaylistLoadResult
    data class DirectMedia(val playlist: MediaPlaylist, val view: MediaPlaylistView) : PlaylistLoadResult
    data class Failure(val failure: PlaylistLoadFailure) : PlaylistLoadResult
}

sealed interface VariantLoadResult {
    data class Loaded(val playlist: MediaPlaylist, val view: MediaPlaylistView) : VariantLoadResult
    data class Failure(val failure: PlaylistLoadFailure) : VariantLoadResult
}
