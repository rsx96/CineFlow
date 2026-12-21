package com.cineflow.app.playback.model

import com.cineflow.app.domain.model.Episode
import com.cineflow.app.domain.model.TvShowDetails

/**
 * Immutable future player handoff contract for a user-selected TV episode.
 *
 * Contains only TMDB identifiers and safe display metadata required to identify/describe
 * the selection for a future CineFlow player. Independent of UI, navigation, network,
 * WebView, and playback implementation; contains no credentials, headers, cookies,
 * signed URLs, stream URLs, or secrets.
 */
data class SelectedEpisode(
    val tvShowId: Int,
    val seasonNumber: Int,
    val episodeNumber: Int,
    val episodeId: Int,
    val tvShowName: String,
    val seasonDisplayName: String?,
    val episodeTitle: String,
    val episodeOverview: String?,
    val episodeStillPath: String?,
    val episodeRuntimeMinutes: Int?,
    val episodeAirDate: String?,
) {
    init {
        require(tvShowId > 0) { "tvShowId must be positive" }
        require(seasonNumber >= 0) { "seasonNumber must be >= 0" }
        require(episodeNumber > 0) { "episodeNumber must be positive" }
        require(episodeId > 0) { "episodeId must be positive" }
        require(tvShowName.isNotBlank()) { "tvShowName must not be blank" }
        require(episodeTitle.isNotBlank()) { "episodeTitle must not be blank" }
    }

    companion object {
        /**
         * Maps the selected show/season/episode to a handoff contract.
         * [contextSeasonNumber] is the currently displayed season number for the episode.
         * Returns null for invalid or incomplete required identity (safe failure, no fabricated IDs).
         */
        fun from(
            show: TvShowDetails,
            contextSeasonNumber: Int,
            episode: Episode,
            seasonDisplayName: String? = null,
        ): SelectedEpisode? {
            if (show.id <= 0) return null
            if (episode.id <= 0) return null
            if (contextSeasonNumber < 0) return null

            val resolvedSeasonNumber = episode.seasonNumber ?: contextSeasonNumber
            if (resolvedSeasonNumber < 0) return null

            val resolvedEpisodeNumber = episode.episodeNumber ?: return null
            if (resolvedEpisodeNumber <= 0) return null

            val tvShowName = show.name.trim().takeIf { it.isNotEmpty() } ?: return null
            val episodeTitle = episode.name.trim().takeIf { it.isNotEmpty() } ?: return null
            val safeSeasonDisplayName = seasonDisplayName?.trim()?.takeIf { it.isNotEmpty() }

            return try {
                SelectedEpisode(
                    tvShowId = show.id,
                    seasonNumber = resolvedSeasonNumber,
                    episodeNumber = resolvedEpisodeNumber,
                    episodeId = episode.id,
                    tvShowName = tvShowName,
                    seasonDisplayName = safeSeasonDisplayName,
                    episodeTitle = episodeTitle,
                    episodeOverview = episode.overview?.trim()?.takeIf { it.isNotEmpty() },
                    episodeStillPath = episode.stillPath,
                    episodeRuntimeMinutes = episode.runtime?.takeIf { it > 0 },
                    episodeAirDate = episode.airDate?.trim()?.takeIf { it.isNotEmpty() },
                )
            } catch (_: IllegalArgumentException) {
                null
            }
        }
    }
}
