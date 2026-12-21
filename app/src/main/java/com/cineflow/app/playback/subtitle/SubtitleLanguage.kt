package com.cineflow.app.playback.subtitle

import java.util.Locale

internal object SubtitleLanguage {

    data class Normalized(
        /** Normalized language tag for Media3/player usage (BCP-47-style when known, else preserved explicit code). */
        val tag: String,
        /** Readable label for UI. */
        val displayLabel: String,
    )

    /**
     * Normalize an explicit language code/value extracted from the same source structure as the URL.
     * Uses a small mapping and Locale resolution for readable labels; preserves unknown explicit codes
     * rather than inventing a language name.
     */
    fun normalize(explicitLanguage: String?): Normalized? {
        val raw = explicitLanguage?.trim().orEmpty()
        if (raw.isEmpty()) return null

        val mappedTag = mapToTag(raw)
        if (mappedTag != null) {
            val label = displayNameForTag(mappedTag) ?: raw
            return Normalized(tag = mappedTag, displayLabel = label.ifBlank { raw })
        }

        // Try Locale parsing for unknown-but-structured tags/codes (e.g. pt-BR, zh-Hans) without guessing from unrelated data.
        val locale = runCatching { Locale.forLanguageTag(raw.replace('_', '-')) }.getOrNull()
        val localeLang = locale?.language.orEmpty()
        if (locale != null && localeLang.isNotBlank() && localeLang != "und") {
            val tag = locale.toLanguageTag().ifBlank { raw }
            val label = locale.getDisplayName(Locale.ENGLISH).ifBlank { raw }
            // If display name is just the code/meaningless, preserve explicit raw as label fallback
            val safeLabel = if (label.equals(tag, ignoreCase = true) || label.equals(raw, ignoreCase = true)) raw else label
            return Normalized(tag = tag, displayLabel = safeLabel.ifBlank { raw })
        }

        // Unknown explicit code: preserve as-is (do not invent a language name)
        return Normalized(tag = raw, displayLabel = raw)
    }

    private fun mapToTag(raw: String): String? {
        val key = raw.trim().lowercase(Locale.ROOT).replace('_', '-')
        return when (key) {
            "en", "eng", "english" -> "en"
            "es", "spa", "spanish", "español", "espanol" -> "es"
            "fr", "fra", "fre", "french", "français", "francais" -> "fr"
            "de", "deu", "ger", "german", "deutsch" -> "de"
            "it", "ita", "italian", "italiano" -> "it"
            "pt", "por", "portuguese", "português", "portugues" -> "pt"
            "pt-br", "ptbr", "brazilian portuguese", "portuguese (brazil)" -> "pt-BR"
            "pt-pt", "portuguese (portugal)" -> "pt-PT"
            "ru", "rus", "russian" -> "ru"
            "ja", "jpn", "japanese" -> "ja"
            "ko", "kor", "korean" -> "ko"
            "zh", "zho", "chi", "chinese" -> "zh"
            "zh-cn", "zh-hans", "chinese (simplified)" -> "zh-Hans"
            "zh-tw", "zh-hant", "chinese (traditional)" -> "zh-Hant"
            "ar", "ara", "arabic" -> "ar"
            "hi", "hin", "hindi" -> "hi"
            "nl", "nld", "dut", "dutch" -> "nl"
            "pl", "pol", "polish" -> "pl"
            "tr", "tur", "turkish" -> "tr"
            "sv", "swe", "swedish" -> "sv"
            "no", "nor", "norwegian" -> "no"
            "da", "dan", "danish" -> "da"
            "fi", "fin", "finnish" -> "fi"
            "el", "ell", "gre", "greek" -> "el"
            "he", "heb", "hebrew" -> "he"
            "id", "ind", "indonesian" -> "id"
            "vi", "vie", "vietnamese" -> "vi"
            "th", "tha", "thai" -> "th"
            "cs", "ces", "cze", "czech" -> "cs"
            "ro", "ron", "rum", "romanian" -> "ro"
            "hu", "hun", "hungarian" -> "hu"
            "uk", "ukr", "ukrainian" -> "uk"
            "fa", "fas", "per", "persian", "farsi" -> "fa"
            "ms", "msa", "may", "malay" -> "ms"
            "tl", "fil", "tagalog", "filipino" -> "fil"
            else -> null
        }
    }

    private fun displayNameForTag(tag: String): String? {
        val locale = runCatching { Locale.forLanguageTag(tag) }.getOrNull() ?: return null
        val name = locale.getDisplayName(Locale.ENGLISH)
        return name.takeIf { it.isNotBlank() && !it.equals(tag, ignoreCase = true) }
    }
}