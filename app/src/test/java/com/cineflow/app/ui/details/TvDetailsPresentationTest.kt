package com.cineflow.app.ui.details

import com.cineflow.app.domain.model.Episode
import com.cineflow.app.domain.model.Genre
import com.cineflow.app.domain.model.Season
import com.cineflow.app.domain.model.TvShowDetails
import com.cineflow.app.playback.model.SelectedEpisode
import com.cineflow.app.ui.presentation.PresentationFormatting
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TvDetailsPresentationTest {

    @Test
    fun `maps title and tv id correctly`() {
        val details = TvShowDetails(id = 77, name = "Sample Show")
        val presentation = details.toPresentation()

        assertEquals(77, presentation.id)
        assertEquals("Sample Show", presentation.title)
    }

    @Test
    fun `formatTvFirstAirYear extracts valid year and rejects invalid values`() {
        assertEquals("2024", PresentationFormatting.validatedYear("2024-09-01"))
        assertEquals("1999", PresentationFormatting.validatedYear("1999"))
        assertNull(PresentationFormatting.validatedYear(null))
        assertNull(PresentationFormatting.validatedYear(""))
        assertNull(PresentationFormatting.validatedYear("  "))
        assertNull(PresentationFormatting.validatedYear("abcd-01-01"))
        assertNull(PresentationFormatting.validatedYear("1700-01-01"))
    }

    @Test
    fun `formatTvVoteRating formats and hides missing zero and invalid ratings`() {
        assertEquals("8.4", PresentationFormatting.oneDecimalRating(8.43))
        assertEquals("8.0", PresentationFormatting.oneDecimalRating(8.0))
        assertEquals("7.5", PresentationFormatting.oneDecimalRating(7.46))
        assertNull(PresentationFormatting.oneDecimalRating(null))
        assertNull(PresentationFormatting.oneDecimalRating(0.0))
        assertNull(PresentationFormatting.oneDecimalRating(-1.0))
        assertNull(PresentationFormatting.oneDecimalRating(Double.NaN))
        assertNull(PresentationFormatting.oneDecimalRating(Double.POSITIVE_INFINITY))
    }

    @Test
    fun `genres display and empty genre handling`() {
        val withGenres = TvShowDetails(
            id = 1,
            name = "Show",
            genres = listOf(Genre(1, "Drama"), Genre(2, " "), Genre(3, "Sci-Fi")),
        ).toPresentation()
        val withoutGenres = TvShowDetails(id = 2, name = "Show 2", genres = emptyList()).toPresentation()

        assertEquals(listOf("Drama", "Sci-Fi"), withGenres.genres)
        assertTrue(shouldShowTvGenres(withGenres.genres))
        assertTrue(withoutGenres.genres.isEmpty())
        assertFalse(shouldShowTvGenres(withoutGenres.genres))
    }

    @Test
    fun `tagline visibility when present or absent`() {
        val present = TvShowDetails(id = 1, name = "Show", tagline = "  A bold tagline  ").toPresentation()
        val absent = TvShowDetails(id = 2, name = "Show", tagline = "   ").toPresentation()
        val nullTagline = TvShowDetails(id = 3, name = "Show", tagline = null).toPresentation()

        assertEquals("A bold tagline", present.tagline)
        assertTrue(shouldShowTvTagline(present.tagline))
        assertNull(absent.tagline)
        assertFalse(shouldShowTvTagline(absent.tagline))
        assertNull(nullTagline.tagline)
        assertFalse(shouldShowTvTagline(nullTagline.tagline))
    }

    @Test
    fun `overview visibility when present or absent`() {
        val present = TvShowDetails(id = 1, name = "Show", overview = "  Overview text  ").toPresentation()
        val absent = TvShowDetails(id = 2, name = "Show", overview = "").toPresentation()
        val nullOverview = TvShowDetails(id = 3, name = "Show", overview = null).toPresentation()

        assertEquals("Overview text", present.overview)
        assertTrue(shouldShowTvOverview(present.overview))
        assertNull(absent.overview)
        assertFalse(shouldShowTvOverview(absent.overview))
        assertNull(nullOverview.overview)
        assertFalse(shouldShowTvOverview(nullOverview.overview))
    }

    @Test
    fun `optional metadata handling hides misleading and empty values`() {
        val details = TvShowDetails(
            id = 5,
            name = "Meta",
            numberOfSeasons = 0,
            numberOfEpisodes = -1,
            status = "   ",
            episodeRunTime = listOf(0, -5),
        ).toPresentation()

        assertNull(details.numberOfSeasons)
        assertNull(details.numberOfEpisodes)
        assertNull(details.status)
        assertNull(details.episodeRuntimeMinutes)
        assertFalse(hasAnyTvSupportingMetadata(details.toSupportingMetadata()))

        val meaningful = TvShowDetails(
            id = 6,
            name = "Meta 2",
            numberOfSeasons = 3,
            numberOfEpisodes = 24,
            status = "Returning Series",
            episodeRunTime = listOf(0, 45, 50),
        ).toPresentation()
        val supporting = meaningful.toSupportingMetadata()
        assertEquals(3, supporting.seasons)
        assertEquals(24, supporting.episodes)
        assertEquals("Returning Series", supporting.status)
        assertEquals(45, supporting.episodeRuntimeMinutes)
        assertTrue(hasAnyTvSupportingMetadata(supporting))
        assertEquals("45m", PresentationFormatting.runtime(supporting.episodeRuntimeMinutes))
    }

    @Test
    fun `image path mapping and missing-image handling`() {
        val withImages = TvShowDetails(
            id = 10,
            name = "Images",
            posterPath = "/poster.jpg",
            backdropPath = "/backdrop.jpg",
        ).toPresentation()
        val missingImages = TvShowDetails(
            id = 11,
            name = "No Images",
            posterPath = null,
            backdropPath = null,
        ).toPresentation()

        assertEquals("/poster.jpg", withImages.posterPath)
        assertEquals("/backdrop.jpg", withImages.backdropPath)
        assertNull(missingImages.posterPath)
        assertNull(missingImages.backdropPath)
    }

    @Test
    fun `visible metadata items omit missing values in order`() {
        assertEquals(
            listOf("2024", "8.4"),
            visibleTvMetadataItems(firstAirYear = "2024", rating = "8.4"),
        )
        assertEquals(
            listOf("2024"),
            visibleTvMetadataItems(firstAirYear = "2024", rating = null),
        )
        assertEquals(
            emptyList<String>(),
            visibleTvMetadataItems(firstAirYear = null, rating = ""),
        )
    }
    @Test
    fun `episode metadata formatting and missing-value handling`() {
        val ep = Episode(
            id = 501,
            name = "  Pilot  ",
            overview = "  An intro  ",
            episodeNumber = 1,
            seasonNumber = 2,
            airDate = " 2024-01-10 ",
            runtime = 45,
            stillPath = "/still.jpg",
            voteAverage = 7.46,
        ).toPresentation()

        assertEquals(501, ep.id)
        assertEquals(2, ep.seasonNumber)
        assertEquals(1, ep.episodeNumber)
        assertEquals("Pilot", ep.title)
        assertEquals("An intro", ep.overview)
        assertEquals("45m", ep.runtimeText)
        assertEquals("2024-01-10", ep.airDate)
        assertEquals("7.5", ep.rating)
        assertEquals("/still.jpg", ep.stillPath)
        assertEquals(listOf("45m", "2024-01-10", "7.5"), episodeMetadataItems(ep.runtimeText, ep.airDate, ep.rating))

        val missing = Episode(
            id = 502,
            name = "   ",
            overview = " ",
            episodeNumber = null,
            runtime = 0,
            airDate = " ",
            stillPath = null,
            voteAverage = 0.0,
        ).toPresentation()
        assertNull(missing.title)
        assertNull(missing.overview)
        assertNull(missing.runtimeText)
        assertNull(missing.airDate)
        assertNull(missing.rating)
        assertNull(missing.stillPath)
        assertEquals(emptyList<String>(), episodeMetadataItems(missing.runtimeText, missing.airDate, missing.rating))
    }

    @Test
    fun `episode still path mapping and missing-image handling`() {
        val withStill = Episode(id = 1, name = "Ep", stillPath = "/ep_still.jpg").toPresentation()
        val missingStill = Episode(id = 2, name = "Ep", stillPath = null).toPresentation()

        assertEquals("/ep_still.jpg", withStill.stillPath)
        assertNull(missingStill.stillPath)
    }

    @Test
    fun `episode number formatting and stable key fallback`() {
        assertEquals("3", formatTvEpisodeNumber(3))
        assertEquals("0", formatTvEpisodeNumber(0))
        assertNull(formatTvEpisodeNumber(-1))
        assertNull(formatTvEpisodeNumber(null))

        assertEquals(77, tvEpisodeStableKey(Episode(id = 77, name = "Named")))
        assertEquals("2:5:Fallback", tvEpisodeStableKey(Episode(id = 0, name = "Fallback", seasonNumber = 2, episodeNumber = 5)))
    }

    private fun handoff(season: Int) = SelectedEpisode(
        tvShowId = 1,
        seasonNumber = season,
        episodeNumber = 1,
        episodeId = 100 + season,
        tvShowName = "Show",
        seasonDisplayName = null,
        episodeTitle = "Episode 1",
        episodeOverview = null,
        episodeStillPath = null,
        episodeRuntimeMinutes = null,
        episodeAirDate = null,
    )

    @Test
    fun `read more toggle appears only for long overviews`() {
        assertFalse(shouldShowOverviewReadMore(null))
        assertFalse(shouldShowOverviewReadMore(""))
        assertFalse(shouldShowOverviewReadMore("   "))
        assertFalse(shouldShowOverviewReadMore("Short overview."))
        assertFalse(shouldShowOverviewReadMore("x".repeat(TV_OVERVIEW_PREVIEW_MAX_CHARS)))
        assertTrue(shouldShowOverviewReadMore("x".repeat(TV_OVERVIEW_PREVIEW_MAX_CHARS + 1)))
        assertTrue(shouldShowOverviewReadMore("  ${"x".repeat(TV_OVERVIEW_PREVIEW_MAX_CHARS + 1)}  "))
    }

    @Test
    fun `stale handoff is not active for a different season`() {
        val selection = handoff(season = 2)
        assertTrue(isHandoffActiveForSeason(selection, 2, 2))
        assertFalse(isHandoffActiveForSeason(selection, 1, 2))
        assertFalse(isHandoffActiveForSeason(selection, 2, 1))
        assertFalse(isHandoffActiveForSeason(null, 2, 2))
    }

    @Test
    fun `season zero handoff remains active for specials`() {
        val special = handoff(season = 0)
        assertTrue(isHandoffActiveForSeason(special, 0, 0))
        assertFalse(isHandoffActiveForSeason(special, 1, 0))
    }

    @Test
    fun `sticky play label reflects the currently selected handoff`() {
        assertEquals("S2 E3", selectedEpisodeBadge(handoff(season = 2).copy(episodeNumber = 3)))
        assertEquals("S0 E1", selectedEpisodeBadge(handoff(season = 0)))
    }

    @Test
    fun `ongoing series date label only when source data supports it`() {
        assertEquals("2011–Present", formatTvShowYears("2011", "2024-05-01", true))
        assertEquals("2011–2024", formatTvShowYears("2011", "2024-05-01", false))
        assertEquals("2011", formatTvShowYears("2011", "2011-05-01", false))
        assertEquals("2011", formatTvShowYears("2011", null, null))
        assertNull(formatTvShowYears(null, "2024-05-01", true))
    }

    @Test
    fun `season sheet label shows number and name without inventing metadata`() {
        assertEquals("Season 7 · Cult", seasonSheetLabel(Season(id = 7, name = "Cult", seasonNumber = 7)))
        assertEquals("Season 7", seasonSheetLabel(Season(id = 7, name = "Season 7", seasonNumber = 7)))
        assertEquals("Specials", seasonSheetLabel(Season(id = 0, name = "Specials", seasonNumber = 0)))
        assertEquals("Season 2", seasonSheetLabel(Season(id = 2, name = "", seasonNumber = 2)))
    }

    @Test
    fun `sticky play bar is hidden while the player is open`() {
        assertTrue(shouldShowStickyPlayBar(playerOpen = false, hasActiveHandoff = true))
        assertFalse(shouldShowStickyPlayBar(playerOpen = true, hasActiveHandoff = true))
        assertFalse(shouldShowStickyPlayBar(playerOpen = false, hasActiveHandoff = false))
        assertFalse(shouldShowStickyPlayBar(playerOpen = true, hasActiveHandoff = false))
    }
}
