package com.cineflow.app.playback.subtitle

import java.net.URI
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive

/**
 * Extracts explicit same-structure URL-language candidates from supported source structures.
 * Does not guess language, does not accept ambiguous or incomplete associations, and does not
 * apply wyzie eligibility (caller/collector enforces strict URL eligibility).
 */
internal object SubtitleStructureExtractor {

    data class Candidate(val url: String, val explicitLanguage: String)

    /** Pair src with label or srclang from the same <track> element. */
    fun fromTrackAttributes(src: String?, label: String?, srclang: String?, kind: String? = null): Candidate? {
        val k = kind?.trim()?.lowercase()
        if (k != null && k.isNotEmpty() && k != "subtitles" && k != "captions") return null
        val u = src?.trim().orEmpty()
        if (u.isEmpty()) return null
        val lang = srclang?.trim().orEmpty().ifBlank { label?.trim().orEmpty() }
        if (lang.isEmpty()) return null
        return Candidate(url = u, explicitLanguage = lang)
    }

    /** HLS subtitle declarations: pair URI with NAME or LANGUAGE from the same declaration line. */
    fun fromHlsPlaylist(playlistText: String?, baseUrl: String?): List<Candidate> {
        if (playlistText.isNullOrBlank()) return emptyList()
        val out = mutableListOf<Candidate>()
        val lines = playlistText.split('\n', '\r')
        for (rawLine in lines) {
            val line = rawLine.trim()
            if (!line.startsWith("#EXT-X-MEDIA:", ignoreCase = true)) continue
            if (!containsAttr(line, "TYPE", "SUBTITLES")) continue
            val uri = attrValue(line, "URI") ?: continue
            val language = attrValue(line, "LANGUAGE")
            val name = attrValue(line, "NAME")
            val explicit = (language ?: "").ifBlank { name ?: "" }.trim()
            if (explicit.isEmpty()) continue // missing explicit language in same declaration
            val resolved = resolveUrl(uri, baseUrl) ?: continue
            out.add(Candidate(resolved, explicit))
        }
        return out
    }

    /** DASH: pair subtitle resource BaseURL with lang or Label from the same text-track representation/context. */
    fun fromDashMpd(mpdText: String?, baseUrl: String?): List<Candidate> {
        if (mpdText.isNullOrBlank()) return emptyList()
        val out = mutableListOf<Candidate>()
        try {
            // Lightweight XML-ish parsing to avoid heavy dependencies; sufficient for common MPD structures.
            val adaptationBlocks = Regex("(?is)<AdaptationSet\\b([^>]*)>(.*?)</AdaptationSet>").findAll(mpdText)
            for (m in adaptationBlocks) {
                val attrs = m.groupValues[1]
                val body = m.groupValues[2]
                val mime = attrFromAttrs(attrs, "mimeType").lowercase()
                val contentType = attrFromAttrs(attrs, "contentType").lowercase()
                val isTextAdaptation = contentType == "text" || mime.startsWith("text/") ||
                    mime.contains("vtt") || mime.contains("ttml") || mime.contains("subtitle") || mime.contains("caption")
                val reps = Regex("(?is)<Representation\\b([^>]*)>(.*?)</Representation>").findAll(body).toList()
                val repTextLike = reps.any { r ->
                    val rm = attrFromAttrs(r.groupValues[1], "mimeType").lowercase()
                    rm.contains("vtt") || rm.contains("ttml") || rm.startsWith("text/") || rm.contains("subtitle") || rm.contains("caption")
                }
                if (!isTextAdaptation && !repTextLike) continue
                val lang = attrFromAttrs(attrs, "lang").trim()
                val label = Regex("(?is)<Label\\b[^>]*>(.*?)</Label>").find(body)?.groupValues?.get(1)?.let { stripTags(it).trim() }.orEmpty()
                val explicit = lang.ifBlank { label }
                if (explicit.isEmpty()) continue
                val setBase = directBaseUrl(body)
                if (reps.isNotEmpty()) {
                    for (r in reps) {
                        val repBase = directBaseUrl(r.groupValues[2]).ifBlank { setBase }
                        if (repBase.isNotBlank()) {
                            val resolved = resolveUrl(repBase, baseUrl) ?: continue
                            out.add(Candidate(resolved, explicit))
                        }
                    }
                } else if (setBase.isNotBlank()) {
                    val resolved = resolveUrl(setBase, baseUrl) ?: continue
                    out.add(Candidate(resolved, explicit))
                }
            }
        } catch (_: Throwable) {
        }
        return out
    }

    /** JSON structures: same-object URL+language pairing or explicit language-key->URL maps in subtitle context. */
    fun fromJsonText(jsonText: String?, baseUrl: String?, subtitleContextHint: Boolean = false): List<Candidate> {
        if (jsonText.isNullOrBlank()) return emptyList()
        return try {
            val root = jsonParser.parseToJsonElement(jsonText.trim())
            val out = mutableListOf<Candidate>()
            walkJson(root, subCtx = subtitleContextHint, depth = 0, baseUrl = baseUrl, out = out)
            out
        } catch (_: Throwable) {
            emptyList()
        }
    }

    /**
     * Best-effort hint that a resource URL belongs to a subtitle-oriented endpoint
     * (used to allow explicit language-key -> URL maps and generic labels for that payload only).
     */
    internal fun isSubtitleContextUrl(url: String?): Boolean =
        !url.isNullOrBlank() &&
            Regex("subtitle|caption|track|text", RegexOption.IGNORE_CASE).containsMatchIn(url)

    private fun walkJson(node: JsonElement?, subCtx: Boolean, depth: Int, baseUrl: String?, out: MutableList<Candidate>) {
        if (node == null || node is JsonNull || depth > 8) return
        when (node) {
            is JsonArray -> {
                val limit = minOf(node.size, 500)
                for (i in 0 until limit) {
                    walkJson(node[i], subCtx, depth + 1, baseUrl, out)
                }
            }
            is JsonObject -> {
                val keys = node.keys.toList()

                // language-key -> URL map in subtitle context, e.g. {"en":"https://..."}
                if (subCtx) {
                    for (k in keys) {
                        if (isUrlFieldKey(k) || isNameFieldKey(k) || isLangCodeFieldKey(k)) continue
                        val v = node[k].asStringOrNull()
                        if (v != null && isUrlLike(v) && isLangKey(k)) {
                            val resolved = resolveUrl(v, baseUrl) ?: continue
                            out.add(Candidate(resolved, k))
                        }
                    }
                }

                // same-object explicit pairing with ambiguity rejection
                val urlEntries = mutableListOf<Pair<String, String>>() // key,value
                var explicitLang: String? = null
                for (k in keys) {
                    val sv = node[k].asStringOrNull()?.trim() ?: continue
                    if (isUrlLike(sv) && isUrlFieldKey(k)) {
                        urlEntries.add(k to sv)
                    }
                    if (explicitLang == null && isLangCodeFieldKey(k) && sv.length in 1..60) {
                        explicitLang = sv
                    }
                    if (explicitLang == null && subCtx && isNameFieldKey(k) && sv.length in 1..80 && !sv.startsWith("http", true)) {
                        explicitLang = sv
                    }
                }
                if (urlEntries.size == 1 && !explicitLang.isNullOrBlank()) {
                    val resolved = resolveUrl(urlEntries[0].second, baseUrl)
                    if (resolved != null) out.add(Candidate(resolved, explicitLang))
                }

                for (k in keys) {
                    val v = node[k]
                    if (v is JsonObject || v is JsonArray) {
                        walkJson(v, subCtx || isSubtitleContextKey(k), depth + 1, baseUrl, out)
                    }
                }
            }
            else -> Unit
        }
    }

    private fun JsonElement?.asStringOrNull(): String? = (this as? JsonPrimitive)?.contentOrNull

    private val jsonParser = Json { ignoreUnknownKeys = true; isLenient = true }

    private fun isSubtitleContextKey(k: String): Boolean = Regex("subtitle|caption|track|text", RegexOption.IGNORE_CASE).containsMatchIn(k)
    private fun isUrlLike(v: String): Boolean = Regex("^(https?:)?//|^/").containsMatchIn(v.trim())
    private fun isUrlFieldKey(k: String): Boolean = Regex("^(url|src|file|path|href|link|uri)$", RegexOption.IGNORE_CASE).matches(k) ||
        Regex("url|src|href|link|uri|file|path", RegexOption.IGNORE_CASE).containsMatchIn(k)
    private fun isLangCodeFieldKey(k: String): Boolean = Regex("^(lang|language|languageCode|language_code|lang_code|srclang|locale|iso|iso639|code)$", RegexOption.IGNORE_CASE).matches(k)
    private fun isNameFieldKey(k: String): Boolean = Regex("^(label|name|title|languageName|language_name|display)$", RegexOption.IGNORE_CASE).matches(k)
    private fun isLangKey(k: String): Boolean = Regex("^[a-zA-Z]{2,3}([_-][a-zA-Z0-9]{2,8})?$").matches(k)

    private fun resolveUrl(url: String, baseUrl: String?): String? {
        val trimmed = url.trim()
        if (trimmed.isEmpty()) return null
        return try {
            if (baseUrl.isNullOrBlank()) {
                URI(trimmed).toString()
            } else {
                URI(baseUrl).resolve(trimmed).toString()
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun containsAttr(line: String, name: String, value: String): Boolean {
        val v = attrValue(line, name) ?: return false
        return v.equals(value, ignoreCase = true)
    }

    private fun attrValue(line: String, name: String): String? {
        val quoted = Regex("""$name\s*=\s*"([^"]*)"""", RegexOption.IGNORE_CASE)
        val m = quoted.find(line)
        if (m != null) return m.groupValues.getOrNull(1)
        val unquoted = Regex("""$name\s*=\s*([^,]+)""", RegexOption.IGNORE_CASE)
        return unquoted.find(line)?.groupValues?.getOrNull(1)?.trim()
    }

    private fun attrFromAttrs(attrs: String, name: String): String = attrValue(attrs, name) ?: ""

    private fun directBaseUrl(blockBody: String): String {
        // Find BaseURL elements that are direct-ish/simple occurrences; prefer first.
        val m = Regex("(?is)<BaseURL\\b[^>]*>(.*?)</BaseURL>").find(blockBody) ?: return ""
        return stripTags(m.groupValues[1]).trim()
    }

    private fun stripTags(s: String): String = s.replace(Regex("(?is)<[^>]+>"), "")
}