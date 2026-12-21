package com.cineflow.app.ui.player

import com.cineflow.app.playback.model.MoviePlaybackRequest
import com.cineflow.app.playback.model.PlaybackRequest
import com.cineflow.app.playback.model.SelectedEpisode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PlayerSurfacePresentationTest {

    @Test
    fun `streaming movie title and metadata are unchanged by shared surface extraction`() {
        val request = PlaybackRequest.Movie(
            MoviePlaybackRequest(11, "Film", "2020-05-01", null, null, null, null),
        )

        assertEquals("Film", playbackRequestTitle(request))
        assertEquals("2020", playbackRequestMetadata(request))
    }

    @Test
    fun `streaming episode title includes show season episode and name`() {
        val request = PlaybackRequest.TvEpisode(
            SelectedEpisode(22, 2, 3, 4, "Show", null, "Episode", null, null, null, null),
        )

        assertEquals("Show — S2E3 Episode", playbackRequestTitle(request))
        assertEquals("", playbackRequestMetadata(request))
    }

    @Test
    fun `enabled seek control keeps full icon opacity`() {
        assertEquals(1f, seekControlIconAlpha(seekEnabled = true), 0f)
    }

    @Test
    fun `disabled seek control icon is visibly dimmed but not invisible`() {
        val alpha = seekControlIconAlpha(seekEnabled = false)

        assertTrue("disabled alpha must be below full opacity: $alpha", alpha < 1f)
        assertTrue("disabled alpha must remain visible: $alpha", alpha > 0f)
    }
}
