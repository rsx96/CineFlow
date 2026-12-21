package com.cineflow.app.domain.hls

import java.net.URI
import java.util.Locale

/** Shared, side-effect-free helpers for both HLS parsers. */
internal object HlsParserSupport {

    /** Splits on LF or CRLF and removes a leading UTF-8 BOM. */
    fun splitLines(text: String): List<String> {
        val normalized = if (text.startsWith('\uFEFF')) text.substring(1) else text
        return normalized.split(Regex("\r?\n")).map { it.trim() }
    }

    /**
     * Parses an HLS attribute list. Commas inside quoted values are preserved, and `\"` inside a
     * quoted value is accepted as an escaped quote. Returns null when the list is malformed.
     */
    fun parseAttributes(raw: String): Map<String, String>? {
        val result = LinkedHashMap<String, String>()
        var i = 0
        while (i < raw.length) {
            while (i < raw.length && (raw[i].isWhitespace() || raw[i] == ',')) i++
            if (i >= raw.length) break

            val eq = raw.indexOf('=', i)
            if (eq <= i) return null
            val key = raw.substring(i, eq).trim()
            if (key.isEmpty() || !key.all { it.isLetterOrDigit() || it == '-' }) return null

            i = eq + 1
            while (i < raw.length && raw[i].isWhitespace()) i++

            val value: String
            if (i < raw.length && raw[i] == '"') {
                i++
                val builder = StringBuilder()
                var closed = false
                while (i < raw.length) {
                    val c = raw[i]
                    if (c == '\\' && i + 1 < raw.length && raw[i + 1] == '"') {
                        builder.append('"')
                        i += 2
                    } else if (c == '"') {
                        i++
                        closed = true
                        break
                    } else {
                        builder.append(c)
                        i++
                    }
                }
                if (!closed) return null
                value = builder.toString()
            } else {
                val start = i
                while (i < raw.length && raw[i] != ',') i++
                value = raw.substring(start, i).trim()
                if (value.any { it.isWhitespace() }) return null
            }
            if (value.isEmpty()) return null
            result[key] = value

            while (i < raw.length && raw[i].isWhitespace()) i++
            if (i < raw.length && raw[i] != ',') return null
        }
        return result
    }

    fun parseLong(value: String?): Long? = value?.trim()?.toLongOrNull()

    fun parseDouble(value: String?): Double? = value?.trim()?.toDoubleOrNull()

    fun parseResolution(value: String?): Resolution? {
        val match = value?.trim()?.let { Regex("^(\\d+)x(\\d+)$", RegexOption.IGNORE_CASE).matchEntire(it) }
            ?: return null
        val width = match.groupValues[1].toIntOrNull() ?: return null
        val height = match.groupValues[2].toIntOrNull() ?: return null
        if (width <= 0 || height <= 0) return null
        return Resolution(width, height)
    }

    fun parseYesNo(value: String?): Boolean = value?.trim()?.equals("YES", ignoreCase = true) == true

    /** KEYFORMATVERSIONS uses '/' separators; accept ',' as a tolerant equivalent. */
    fun parseIntList(value: String?): List<Int> =
        value?.split(Regex("[,/]"))?.mapNotNull { it.trim().toIntOrNull() } ?: emptyList()

    /** Parses the `length[@offset]` form used by BYTERANGE attributes and tags. */
    fun parseByteRangeSpec(raw: String?): ByteRange? {
        val trimmed = raw?.trim().takeUnless { it.isNullOrEmpty() } ?: return null
        val parts = trimmed.split('@', limit = 2)
        val length = parts[0].trim().toLongOrNull() ?: return null
        if (length <= 0) return null
        if (parts.size == 1) return ByteRange(length, null, true)
        val offset = parts[1].trim().toLongOrNull() ?: return null
        return ByteRange(length, offset, false)
    }

    fun isHttpUri(uri: URI?): Boolean {
        val scheme = uri?.scheme?.lowercase(Locale.ROOT) ?: return false
        return uri.isAbsolute && (scheme == "http" || scheme == "https")
    }

    /** Resolves a playlist-relative reference; returns null for invalid or non-http(s) results. */
    fun resolveUri(base: URI, reference: String?): URI? {
        val trimmed = reference?.trim().takeUnless { it.isNullOrEmpty() } ?: return null
        val resolved = try {
            base.resolve(trimmed)
        } catch (_: Throwable) {
            return null
        }
        return if (isHttpUri(resolved)) resolved else null
    }
}
