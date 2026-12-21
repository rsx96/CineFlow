package com.cineflow.app.ui.presentation

import java.util.Locale
import kotlin.math.round

/**
 * Pure display formatting shared by Home, catalogue and detail screens.
 *
 * Each function preserves an existing screen policy exactly; the distinct rating policies are
 * deliberately exposed as separate functions rather than silently unified.
 */
internal object PresentationFormatting {

    /**
     * Catalogue poster-card year: first four characters of the raw date, no trimming and no
     * range validation (existing Home/Movies/TV Shows behavior).
     */
    fun displayYear(date: String?): String? {
        val value = date?.takeIf { it.isNotBlank() } ?: return null
        val year = value.take(4)
        return year.takeIf { it.length == 4 && it.all(Char::isDigit) }
    }

    /**
     * Detail-page year: trimmed four-digit prefix constrained to 1888..2100 (existing
     * Movie/TV detail behavior).
     */
    fun validatedYear(date: String?): String? {
        val value = date?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val match = Regex("""^(\d{4})""").find(value) ?: return null
        val year = match.groupValues[1].toIntOrNull() ?: return null
        return if (year in 1888..2100) match.groupValues[1] else null
    }

    /** Catalogue rating policy: rounded to one decimal, trailing ".0" dropped. */
    fun compactRating(voteAverage: Double?): String? =
        formatRating(voteAverage, guardFinite = false, alwaysOneDecimal = false)

    /**
     * Movie-details rating policy: same as [compactRating] but non-finite values are hidden
     * (existing `formatVoteRating` behavior).
     */
    fun finiteCompactRating(voteAverage: Double?): String? =
        formatRating(voteAverage, guardFinite = true, alwaysOneDecimal = false)

    /** TV-details rating policy: non-finite values hidden and exactly one decimal ("8.0"). */
    fun oneDecimalRating(voteAverage: Double?): String? =
        formatRating(voteAverage, guardFinite = true, alwaysOneDecimal = true)

    /** Runtime label used by both movie and TV detail presentations. */
    fun runtime(runtimeMinutes: Int?): String? {
        val total = runtimeMinutes ?: return null
        if (total <= 0) return null
        val hours = total / 60
        val minutes = total % 60
        return when {
            hours > 0 && minutes > 0 -> "${hours}h ${minutes}m"
            hours > 0 -> "${hours}h"
            else -> "${minutes}m"
        }
    }

    private fun formatRating(
        voteAverage: Double?,
        guardFinite: Boolean,
        alwaysOneDecimal: Boolean,
    ): String? {
        val value = voteAverage ?: return null
        if (guardFinite && !value.isFinite()) return null
        if (value <= 0.0) return null
        val rounded = round(value * 10.0) / 10.0
        return if (alwaysOneDecimal || rounded % 1.0 != 0.0) {
            String.format(Locale.US, "%.1f", rounded)
        } else {
            rounded.toInt().toString()
        }
    }
}
