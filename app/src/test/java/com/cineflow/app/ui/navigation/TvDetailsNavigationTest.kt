package com.cineflow.app.ui.navigation

import com.cineflow.app.navigation.CineFlowDestination
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TvDetailsNavigationTest {

    @Test
    fun `openTvDetails records tv id and origin for valid id`() {
        val route = openTvDetails(tvId = 42, origin = CineFlowDestination.TvShows)
        assertEquals(TvDetailsRoute(tvId = 42, origin = CineFlowDestination.TvShows), route)
    }

    @Test
    fun `openTvDetails ignores invalid ids`() {
        assertNull(openTvDetails(tvId = 0, origin = CineFlowDestination.Home))
        assertNull(openTvDetails(tvId = -1, origin = CineFlowDestination.Home))
    }

    @Test
    fun `toolbar or system back from tv details returns to recorded origin`() {
        val route = TvDetailsRoute(tvId = 7, origin = CineFlowDestination.Home)
        val (detail, destination) = backFromTvDetails(route, CineFlowDestination.Home)
        assertNull(detail)
        assertEquals(CineFlowDestination.Home, destination)

        val (detailFromTv, destinationTv) =
            backFromTvDetails(TvDetailsRoute(tvId = 9, origin = CineFlowDestination.TvShows), CineFlowDestination.TvShows)
        assertNull(detailFromTv)
        assertEquals(CineFlowDestination.TvShows, destinationTv)
    }

    @Test
    fun `system back on normal non-home destination preserves existing behavior when tv details closed`() {
        val (detailMovies, destinationMovies) = backFromTvDetails(null, CineFlowDestination.Movies)
        assertNull(detailMovies)
        assertEquals(CineFlowDestination.Home, destinationMovies)

        val (detailTv, destinationTv) = backFromTvDetails(null, CineFlowDestination.TvShows)
        assertNull(detailTv)
        assertEquals(CineFlowDestination.Home, destinationTv)
    }

    @Test
    fun `system back on home with no tv details stays home`() {
        val (detail, destination) = backFromTvDetails(null, CineFlowDestination.Home)
        assertNull(detail)
        assertEquals(CineFlowDestination.Home, destination)
    }

    @Test
    fun `closeTvDetails clears detail route`() {
        assertNull(closeTvDetails())
    }
}
