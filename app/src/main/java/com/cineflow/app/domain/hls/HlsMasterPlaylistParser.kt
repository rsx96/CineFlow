package com.cineflow.app.domain.hls

import java.net.URI

/**
 * Pure, stateless parser for HLS master playlists.
 *
 * It exposes every usable variant in source order and never selects, ranks, or downloads one.
 */
object HlsMasterPlaylistParser {

    fun parse(text: String, playlistUri: URI): MasterPlaylist {
        val issues = mutableListOf<ParseIssue>()
        if (!HlsParserSupport.isHttpUri(playlistUri)) {
            return empty(playlistUri, listOf(ParseIssue(IssueCode.INVALID_BASE_URI, 0)))
        }

        val lines = HlsParserSupport.splitLines(text)
        if (lines.none { it == "#EXTM3U" }) {
            return empty(playlistUri, listOf(ParseIssue(IssueCode.MISSING_EXTM3U, 0)))
        }

        val variants = mutableListOf<Variant>()
        val renditions = mutableListOf<Rendition>()
        var hasIFrameVariants = false

        var i = 0
        while (i < lines.size) {
            val line = lines[i]
            when {
                line.startsWith("#EXT-X-STREAM-INF:") -> {
                    val attrs = HlsParserSupport.parseAttributes(line.substringAfter(':'))
                    if (attrs == null) {
                        issues += ParseIssue(IssueCode.MALFORMED_ATTRIBUTE_LIST, i + 1)
                        i++
                        continue
                    }
                    val bandwidth = HlsParserSupport.parseLong(attrs["BANDWIDTH"])
                    if (bandwidth == null) {
                        issues += ParseIssue(IssueCode.MISSING_REQUIRED_ATTRIBUTE, i + 1)
                        i++
                        continue
                    }

                    var uriLineIndex = i + 1
                    while (uriLineIndex < lines.size && lines[uriLineIndex].isEmpty()) uriLineIndex++
                    val uriLine = lines.getOrNull(uriLineIndex)
                    if (uriLine == null || uriLine.startsWith("#")) {
                        issues += ParseIssue(IssueCode.MISSING_REQUIRED_ATTRIBUTE, i + 1)
                        i++
                        continue
                    }
                    val uri = HlsParserSupport.resolveUri(playlistUri, uriLine)
                    if (uri == null) {
                        issues += ParseIssue(IssueCode.INVALID_VALUE, uriLineIndex + 1)
                        i = uriLineIndex + 1
                        continue
                    }

                    val averageBandwidth = HlsParserSupport.parseLong(attrs["AVERAGE-BANDWIDTH"])
                    if (attrs.containsKey("AVERAGE-BANDWIDTH") && averageBandwidth == null) {
                        issues += ParseIssue(IssueCode.INVALID_VALUE, i + 1)
                    }
                    val frameRate = HlsParserSupport.parseDouble(attrs["FRAME-RATE"])
                    if (attrs.containsKey("FRAME-RATE") && frameRate == null) {
                        issues += ParseIssue(IssueCode.INVALID_VALUE, i + 1)
                    }
                    val resolution = HlsParserSupport.parseResolution(attrs["RESOLUTION"])
                    if (attrs.containsKey("RESOLUTION") && resolution == null) {
                        issues += ParseIssue(IssueCode.INVALID_VALUE, i + 1)
                    }

                    variants += Variant(
                        uri = uri,
                        bandwidth = bandwidth,
                        averageBandwidth = averageBandwidth,
                        resolution = resolution,
                        frameRate = frameRate,
                        codecs = attrs["CODECS"],
                        audioGroup = attrs["AUDIO"],
                        subtitleGroup = attrs["SUBTITLES"],
                    )
                    i = uriLineIndex + 1
                }

                line.startsWith("#EXT-X-I-FRAME-STREAM-INF:") -> {
                    // Identified but deliberately not modeled; future selection must not treat it
                    // as a regular variant without dedicated support.
                    hasIFrameVariants = true
                    issues += ParseIssue(IssueCode.I_FRAME_STREAM_INF_UNSUPPORTED, i + 1)
                    i++
                }

                line.startsWith("#EXT-X-MEDIA:") -> {
                    val attrs = HlsParserSupport.parseAttributes(line.substringAfter(':'))
                    if (attrs == null) {
                        issues += ParseIssue(IssueCode.MALFORMED_ATTRIBUTE_LIST, i + 1)
                        i++
                        continue
                    }
                    val typeRaw = attrs["TYPE"]
                    if (typeRaw == null || attrs["GROUP-ID"] == null || attrs["NAME"] == null) {
                        issues += ParseIssue(IssueCode.MISSING_REQUIRED_ATTRIBUTE, i + 1)
                        i++
                        continue
                    }
                    val type = when (typeRaw.uppercase()) {
                        "AUDIO" -> RenditionType.AUDIO
                        "SUBTITLES" -> RenditionType.SUBTITLES
                        "CLOSED-CAPTIONS" -> RenditionType.CLOSED_CAPTIONS
                        "VIDEO" -> RenditionType.VIDEO
                        else -> RenditionType.UNKNOWN
                    }
                    val rawUri = attrs["URI"]
                    val uri = if (rawUri == null) null else HlsParserSupport.resolveUri(playlistUri, rawUri)
                    if (rawUri != null && uri == null) {
                        issues += ParseIssue(IssueCode.INVALID_VALUE, i + 1)
                    }
                    if (rawUri == null && type != RenditionType.CLOSED_CAPTIONS) {
                        issues += ParseIssue(IssueCode.MISSING_REQUIRED_ATTRIBUTE, i + 1)
                    }
                    renditions += Rendition(
                        uri = uri,
                        type = type,
                        groupId = attrs["GROUP-ID"],
                        name = attrs["NAME"],
                        language = attrs["LANGUAGE"],
                        channels = attrs["CHANNELS"],
                        characteristics = attrs["CHARACTERISTICS"],
                        isDefault = HlsParserSupport.parseYesNo(attrs["DEFAULT"]),
                        autoSelect = HlsParserSupport.parseYesNo(attrs["AUTOSELECT"]),
                        forced = HlsParserSupport.parseYesNo(attrs["FORCED"]),
                    )
                    i++
                }

                else -> i++
            }
        }

        val fatal = if (variants.isEmpty() && renditions.isEmpty() && !hasIFrameVariants) {
            ParseIssue(IssueCode.EMPTY_PLAYLIST, 0)
        } else {
            null
        }
        return MasterPlaylist(
            playlistUri = playlistUri,
            variants = variants.toList(),
            renditions = renditions.toList(),
            hasIFrameVariants = hasIFrameVariants,
            issues = issues.toList(),
            fatalIssue = fatal,
        )
    }

    private fun empty(uri: URI, issues: List<ParseIssue>) = MasterPlaylist(
        playlistUri = uri,
        variants = emptyList(),
        renditions = emptyList(),
        hasIFrameVariants = false,
        issues = issues,
        fatalIssue = issues.firstOrNull(),
    )
}
