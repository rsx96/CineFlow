package com.cineflow.app.ui.navigation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class LocalPlayerNavigationTest {

    @Test
    fun `local route carries only stable record identity`() {
        val route = openLocalPlayer("movie-101")

        assertEquals("movie-101", route?.recordId)
    }

    @Test
    fun `blank identity does not create a route`() {
        assertNull(openLocalPlayer(" "))
    }

    @Test
    fun `back from local playback clears the local route`() {
        val route = openLocalPlayer("tv-202-s2-e3")

        assertNull(backFromLocalPlayer(route))
    }

    @Test
    fun `local route is distinct from streaming player route`() {
        val local = openLocalPlayer("movie-1")
        val streaming = openPlayer(
            com.cineflow.app.playback.model.PlaybackRequest.Movie(
                com.cineflow.app.playback.model.MoviePlaybackRequest(1, "Title", null, null, null, null, null),
            ),
            PlayerOrigin.Movie(MovieDetailsRoute(movieId = 1, origin = com.cineflow.app.navigation.CineFlowDestination.Home)),
        )

        assertEquals("movie-1", local?.recordId)
        assertNotNull(streaming)
    }
}
