package com.cineflow.app.domain.hls

import java.net.URI

/**
 * Immutable, Android-free HLS playlist models.
 *
 * These types describe playlist metadata only. They never contain key bytes, response bodies,
 * credentials, cookies, headers, or any other secret, and they perform no I/O.
 */

data class Resolution(
    val width: Int,
    val height: Int,
)

enum class RenditionType {
    AUDIO,
    SUBTITLES,
    CLOSED_CAPTIONS,
    VIDEO,
    UNKNOWN,
}

enum class KeyMethod {
    NONE,
    AES_128,
    SAMPLE_AES,
    DRM,
    UNKNOWN,
}

/** Encryption metadata only; [iv] is hex text, never key material. */
data class KeyInfo(
    val method: KeyMethod,
    val uri: URI?,
    val iv: String?,
    val format: String?,
    val formatVersions: List<Int>,
)

data class ByteRange(
    val length: Long,
    /** Null when no safe offset could be derived; never guessed. */
    val offset: Long?,
    val offsetIsImplicit: Boolean,
)

/** One playable variant. Variants are never selected or sorted by the parser. */
data class Variant(
    val uri: URI,
    val bandwidth: Long?,
    val averageBandwidth: Long?,
    val resolution: Resolution?,
    val frameRate: Double?,
    val codecs: String?,
    val audioGroup: String?,
    val subtitleGroup: String?,
)

/** One `#EXT-X-MEDIA` rendition, linked to variants through [groupId]. */
data class Rendition(
    val uri: URI?,
    val type: RenditionType,
    val groupId: String?,
    val name: String?,
    val language: String?,
    val channels: String?,
    val characteristics: String?,
    val isDefault: Boolean,
    val autoSelect: Boolean,
    val forced: Boolean,
)

data class MasterPlaylist(
    val playlistUri: URI,
    val variants: List<Variant>,
    val renditions: List<Rendition>,
    /** True when I-frame-only variants were seen; they are reported but not modeled. */
    val hasIFrameVariants: Boolean,
    val issues: List<ParseIssue>,
    /** Non-null when the document cannot be used as a master playlist at all. */
    val fatalIssue: ParseIssue?,
)

data class MediaSegment(
    val uri: URI,
    val sequenceNumber: Long,
    val durationSeconds: Double?,
    val title: String?,
    val byteRange: ByteRange?,
    /** Key state at this segment; key rotation is represented per segment. */
    val key: KeyInfo?,
)

data class InitializationMap(
    val uri: URI,
    val byteRange: ByteRange?,
    val key: KeyInfo?,
)

enum class IssueCode {
    INVALID_BASE_URI,
    MISSING_EXTM3U,
    EMPTY_PLAYLIST,
    MISSING_REQUIRED_ATTRIBUTE,
    MALFORMED_ATTRIBUTE_LIST,
    INVALID_VALUE,
    MISSING_EXTINF,
    MISSING_SEGMENT_URI,
    BYTE_RANGE_UNRESOLVED_OFFSET,
    UNSUPPORTED_KEY_METHOD,
    UNSUPPORTED_KEY_FORMAT,
    UNSUPPORTED_TAG,
    INVALID_INITIALIZATION_MAP,
    DUPLICATE_INITIALIZATION_MAP,
    I_FRAME_STREAM_INF_UNSUPPORTED,
    LIVE_PLAYLIST,
}

/** Fixed-code diagnostic; never carries raw URLs, tokens, or page-provided strings. */
data class ParseIssue(
    val code: IssueCode,
    val lineNumber: Int,
)

data class MediaPlaylist(
    val playlistUri: URI,
    val segments: List<MediaSegment>,
    val initializationMap: InitializationMap?,
    val mediaSequence: Long,
    val hasMediaSequence: Boolean,
    val playlistType: String?,
    val hasEndList: Boolean,
    val issues: List<ParseIssue>,
    /** Non-null when the document cannot be used as a media playlist at all. */
    val fatalIssue: ParseIssue?,
)
