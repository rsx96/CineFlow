package com.cineflow.app.domain.hls

import java.net.URI
import java.util.Locale

/**
 * Pure, stateless parser for HLS media playlists.
 *
 * It records encryption metadata and unsupported-feature markers but never fetches keys,
 * decrypts content, or interprets a playlist beyond the metadata it exposes.
 */
object HlsMediaPlaylistParser {

    private val UNSUPPORTED_SEGMENT_TAGS = listOf(
        "#EXT-X-DISCONTINUITY",
        "#EXT-X-DATERANGE",
        "#EXT-X-GAP",
        "#EXT-X-PART:",
        "#EXT-X-PRELOAD-HINT:",
        "#EXT-X-SKIP:",
        "#EXT-X-RENDITION-REPORT:",
        "#EXT-X-MEDIA:",
    )

    fun parse(text: String, playlistUri: URI): MediaPlaylist {
        val issues = mutableListOf<ParseIssue>()
        if (!HlsParserSupport.isHttpUri(playlistUri)) {
            return empty(playlistUri, listOf(ParseIssue(IssueCode.INVALID_BASE_URI, 0)))
        }

        val lines = HlsParserSupport.splitLines(text)
        if (lines.none { it == "#EXTM3U" }) {
            return empty(playlistUri, listOf(ParseIssue(IssueCode.MISSING_EXTM3U, 0)))
        }

        val segments = mutableListOf<MediaSegment>()
        var initializationMap: InitializationMap? = null
        var mediaSequence = 0L
        var hasMediaSequence = false
        var playlistType: String? = null
        var hasEndList = false
        var currentKey: KeyInfo? = null
        var pendingDuration: Double? = null
        var pendingTitle: String? = null
        var pendingRange: ByteRange? = null
        var lastRangeEnd: Long? = null

        fun consumeRange(lineNumber: Int): ByteRange? {
            val range = pendingRange ?: return null
            pendingRange = null
            if (range.offset == null) {
                val previousEnd = lastRangeEnd
                if (previousEnd == null) {
                    issues += ParseIssue(IssueCode.BYTE_RANGE_UNRESOLVED_OFFSET, lineNumber)
                    return ByteRange(range.length, null, true)
                }
                val resolved = ByteRange(range.length, previousEnd, true)
                lastRangeEnd = previousEnd + range.length
                return resolved
            }
            lastRangeEnd = range.offset + range.length
            return range
        }

        lines.forEachIndexed { index, line ->
            val lineNumber = index + 1
            when {
                line.startsWith("#EXT-X-MEDIA-SEQUENCE:") -> {
                    val value = HlsParserSupport.parseLong(line.substringAfter(':'))
                    if (value == null) {
                        issues += ParseIssue(IssueCode.INVALID_VALUE, lineNumber)
                    } else {
                        mediaSequence = value
                        hasMediaSequence = true
                    }
                }

                line == "#EXT-X-PLAYLIST-TYPE" || line.startsWith("#EXT-X-PLAYLIST-TYPE:") -> {
                    val value = line.substringAfter(':', "").trim()
                    playlistType = value.uppercase(Locale.ROOT).takeUnless { it.isEmpty() }
                }

                line == "#EXT-X-ENDLIST" -> hasEndList = true

                line.startsWith("#EXTINF:") -> {
                    if (pendingDuration != null) {
                        issues += ParseIssue(IssueCode.MISSING_SEGMENT_URI, lineNumber)
                    }
                    val raw = line.substringAfter(':').trim()
                    val comma = raw.indexOf(',')
                    val durationPart = if (comma >= 0) raw.substring(0, comma) else raw
                    val duration = HlsParserSupport.parseDouble(durationPart)
                    if (duration == null) issues += ParseIssue(IssueCode.INVALID_VALUE, lineNumber)
                    pendingDuration = duration
                    pendingTitle = if (comma >= 0) raw.substring(comma + 1).trim().ifEmpty { null } else null
                }

                line.startsWith("#EXT-X-BYTERANGE:") -> {
                    val raw = line.substringAfter(':').trim()
                    val parts = raw.split('@', limit = 2)
                    val length = parts[0].trim().toLongOrNull()
                    val offset = parts.getOrNull(1)?.trim()?.toLongOrNull()
                    if (length == null || length <= 0 || (parts.size == 2 && offset == null)) {
                        issues += ParseIssue(IssueCode.INVALID_VALUE, lineNumber)
                        pendingRange = null
                    } else {
                        pendingRange = ByteRange(length, offset, offset == null)
                    }
                }

                line.startsWith("#EXT-X-KEY:") -> {
                    val attrs = HlsParserSupport.parseAttributes(line.substringAfter(':'))
                    if (attrs == null) {
                        issues += ParseIssue(IssueCode.MALFORMED_ATTRIBUTE_LIST, lineNumber)
                    } else {
                        val methodRaw = attrs["METHOD"]
                        if (methodRaw == null) {
                            issues += ParseIssue(IssueCode.MISSING_REQUIRED_ATTRIBUTE, lineNumber)
                        } else {
                            val method = when (methodRaw.uppercase(Locale.ROOT)) {
                                "NONE" -> KeyMethod.NONE
                                "AES-128" -> KeyMethod.AES_128
                                "SAMPLE-AES", "SAMPLE-AES-CTR" -> KeyMethod.SAMPLE_AES
                                else -> if (methodRaw.contains("DRM", ignoreCase = true)) {
                                    KeyMethod.DRM
                                } else {
                                    KeyMethod.UNKNOWN
                                }
                            }
                            val rawUri = attrs["URI"]
                            val uri = if (rawUri == null) null else HlsParserSupport.resolveUri(playlistUri, rawUri)
                            if (method == KeyMethod.AES_128 && uri == null) {
                                issues += ParseIssue(IssueCode.MISSING_REQUIRED_ATTRIBUTE, lineNumber)
                            }
                            val format = attrs["KEYFORMAT"]
                            if (method != KeyMethod.NONE && format != null &&
                                !format.equals("identity", ignoreCase = true)
                            ) {
                                issues += ParseIssue(IssueCode.UNSUPPORTED_KEY_FORMAT, lineNumber)
                            }
                            if (method == KeyMethod.SAMPLE_AES || method == KeyMethod.DRM ||
                                method == KeyMethod.UNKNOWN
                            ) {
                                issues += ParseIssue(IssueCode.UNSUPPORTED_KEY_METHOD, lineNumber)
                            }
                            currentKey = if (method == KeyMethod.NONE) {
                                null
                            } else {
                                KeyInfo(
                                    method = method,
                                    uri = uri,
                                    iv = attrs["IV"]?.removePrefix("0x").takeUnless { it.isNullOrEmpty() },
                                    format = format,
                                    formatVersions = HlsParserSupport.parseIntList(attrs["KEYFORMATVERSIONS"]),
                                )
                            }
                        }
                    }
                }

                line.startsWith("#EXT-X-MAP:") -> {
                    val attrs = HlsParserSupport.parseAttributes(line.substringAfter(':'))
                    if (attrs == null) {
                        issues += ParseIssue(IssueCode.MALFORMED_ATTRIBUTE_LIST, lineNumber)
                    } else {
                        val uri = HlsParserSupport.resolveUri(playlistUri, attrs["URI"])
                        if (uri == null) {
                            issues += ParseIssue(IssueCode.INVALID_INITIALIZATION_MAP, lineNumber)
                        } else if (initializationMap != null) {
                            issues += ParseIssue(IssueCode.DUPLICATE_INITIALIZATION_MAP, lineNumber)
                        } else {
                            val attrRangeSpec = attrs["BYTERANGE"]
                            val attrRange = if (attrRangeSpec == null) {
                                null
                            } else {
                                val parsed = HlsParserSupport.parseByteRangeSpec(attrRangeSpec)
                                if (parsed == null) {
                                    issues += ParseIssue(IssueCode.INVALID_VALUE, lineNumber)
                                }
                                parsed
                            }
                            initializationMap = InitializationMap(
                                uri = uri,
                                byteRange = attrRange ?: consumeRange(lineNumber),
                                key = currentKey,
                            )
                        }
                    }
                }

                UNSUPPORTED_SEGMENT_TAGS.any { line.startsWith(it) } -> {
                    issues += ParseIssue(IssueCode.UNSUPPORTED_TAG, lineNumber)
                }

                line.startsWith("#") -> Unit

                line.isNotEmpty() -> {
                    val uri = HlsParserSupport.resolveUri(playlistUri, line)
                    if (uri == null) {
                        issues += ParseIssue(IssueCode.INVALID_VALUE, lineNumber)
                    } else {
                        if (pendingDuration == null) {
                            issues += ParseIssue(IssueCode.MISSING_EXTINF, lineNumber)
                        }
                        segments += MediaSegment(
                            uri = uri,
                            sequenceNumber = mediaSequence + segments.size.toLong(),
                            durationSeconds = pendingDuration,
                            title = pendingTitle,
                            byteRange = consumeRange(lineNumber),
                            key = currentKey,
                        )
                        pendingDuration = null
                        pendingTitle = null
                    }
                }
            }
        }

        if (pendingDuration != null) {
            issues += ParseIssue(IssueCode.MISSING_SEGMENT_URI, lines.size)
        }
        if (!hasEndList) {
            issues += ParseIssue(IssueCode.LIVE_PLAYLIST, 0)
        }
        val fatal = if (segments.isEmpty()) ParseIssue(IssueCode.EMPTY_PLAYLIST, 0) else null

        return MediaPlaylist(
            playlistUri = playlistUri,
            segments = segments.toList(),
            initializationMap = initializationMap,
            mediaSequence = mediaSequence,
            hasMediaSequence = hasMediaSequence,
            playlistType = playlistType,
            hasEndList = hasEndList,
            issues = issues.toList(),
            fatalIssue = fatal,
        )
    }

    private fun empty(uri: URI, issues: List<ParseIssue>) = MediaPlaylist(
        playlistUri = uri,
        segments = emptyList(),
        initializationMap = null,
        mediaSequence = 0L,
        hasMediaSequence = false,
        playlistType = null,
        hasEndList = false,
        issues = issues,
        fatalIssue = issues.firstOrNull(),
    )
}
