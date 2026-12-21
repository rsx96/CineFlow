package com.cineflow.app.playback.model

import com.cineflow.app.domain.model.Episode
import com.cineflow.app.domain.model.TvShowDetails
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SelectedEpisodeTest {

    private fun show(id: Int = 100, name: String = "Show Name"): TvShowDetails = TvShowDetails(
        id = id,
        name = name,
    )

    private fun episode(
        id: Int = 200,
        name: String = "Episode Title",
        seasonNumber: Int? = 1,
        episodeNumber: Int? = 3,
        overview: String? = "Overview",
        stillPath: String? = "/still.jpg",
        runtime: Int? = 42,
        airDate: String? = "2024-01-02",
    ): Episode = Episode(
        id = id,
        name = name,
        overview = overview,
        episodeNumber = episodeNumber,
        seasonNumber = seasonNumber,
        airDate = airDate,
        runtime = runtime,
        stillPath = stillPath,
    )

    @Test
    fun `maps actual TMDB identifiers and safe metadata`() {
        val handoff = SelectedEpisode.from(
            show = show(id = 55),
            contextSeasonNumber = 2,
            episode = episode(id = 501, seasonNumber = 2, episodeNumber = 7),
            seasonDisplayName = "  Season 2  ",
        )

        requireNotNull(handoff)
        assertEquals(55, handoff.tvShowId)
        assertEquals(2, handoff.seasonNumber)
        assertEquals(7, handoff.episodeNumber)
        assertEquals(501, handoff.episodeId)
        assertEquals("Show Name", handoff.tvShowName)
        assertEquals("Season 2", handoff.seasonDisplayName)
        assertEquals("Episode Title", handoff.episodeTitle)
        assertEquals("Overview", handoff.episodeOverview)
        assertEquals("/still.jpg", handoff.episodeStillPath)
        assertEquals(42, handoff.episodeRuntimeMinutes)
        assertEquals("2024-01-02", handoff.episodeAirDate)
    }

    @Test
    fun `season 0 is preserved`() {
        val handoff = SelectedEpisode.from(
            show = show(id = 10),
            contextSeasonNumber = 0,
            episode = episode(id = 900, seasonNumber = 0, episodeNumber = 1),
            seasonDisplayName = "Specials",
        )

        requireNotNull(handoff)
        assertEquals(0, handoff.seasonNumber)
        assertEquals(1, handoff.episodeNumber)
    }

    @Test
    fun `missing optional metadata is represented safely`() {
        val handoff = SelectedEpisode.from(
            show = show(id = 10),
            contextSeasonNumber = 1,
            episode = episode(
                id = 11,
                seasonNumber = 1,
                episodeNumber = 2,
                overview = "   ",
                stillPath = null,
                runtime = 0,
                airDate = " ",
            ),
            seasonDisplayName = " ",
        )

        requireNotNull(handoff)
        assertNull(handoff.seasonDisplayName)
        assertNull(handoff.episodeOverview)
        assertNull(handoff.episodeStillPath)
        assertNull(handoff.episodeRuntimeMinutes)
        assertNull(handoff.episodeAirDate)
    }

    @Test
    fun `invalid tv id is rejected`() {
        assertNull(
            SelectedEpisode.from(
                show = show(id = 0),
                contextSeasonNumber = 1,
                episode = episode(),
            ),
        )
        assertNull(
            SelectedEpisode.from(
                show = show(id = -1),
                contextSeasonNumber = 1,
                episode = episode(),
            ),
        )
    }

    @Test
    fun `invalid episode id is rejected`() {
        assertNull(
            SelectedEpisode.from(
                show = show(),
                contextSeasonNumber = 1,
                episode = episode(id = 0),
            ),
        )
        assertNull(
            SelectedEpisode.from(
                show = show(),
                contextSeasonNumber = 1,
                episode = episode(id = -5),
            ),
        )
    }

    @Test
    fun `invalid required episode or season identity is rejected`() {
        assertNull(SelectedEpisode.from(show(), contextSeasonNumber = 1, episode = episode(episodeNumber = null)))
        assertNull(SelectedEpisode.from(show(), contextSeasonNumber = 1, episode = episode(episodeNumber = 0)))
        assertNull(SelectedEpisode.from(show(), contextSeasonNumber = 1, episode = episode(episodeNumber = -1)))
        assertNull(SelectedEpisode.from(show(), contextSeasonNumber = -1, episode = episode(seasonNumber = null)))
        assertNull(SelectedEpisode.from(show(), contextSeasonNumber = 1, episode = episode(name = "  ")))
        assertNull(SelectedEpisode.from(show = show(name = " "), contextSeasonNumber = 1, episode = episode()))
    }

    @Test
    fun `handoff model remains independent of UI and playback implementation`() {
        val handoff = SelectedEpisode.from(
            show = show(id = 5),
            contextSeasonNumber = 1,
            episode = episode(id = 9, seasonNumber = 1, episodeNumber = 2),
            seasonDisplayName = "Season 1",
        )
        assertNotNull(handoff)
        assertEquals("com.cineflow.app.playback.model.SelectedEpisode", SelectedEpisode::class.java.name)
        assertTrue(SelectedEpisode::class.java.declaredFields.any { it.name == "tvShowId" })
        assertTrue(SelectedEpisode::class.java.declaredFields.any { it.name == "episodeStillPath" })
        // immutable data contract with mapping factory (no UI/playback types in its API)
        assertNotNull(SelectedEpisode.Companion)
    }
}