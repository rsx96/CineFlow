package com.cineflow.app.ui.navigation

import com.cineflow.app.navigation.CineFlowDestination
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MovieDetailsNavigationTest {

    @Test
    fun `openMovieDetails records movie id and origin for valid id`() {
        val route = openMovieDetails(movieId = 42, origin = CineFlowDestination.Movies)
        assertEquals(MovieDetailsRoute(movieId = 42, origin = CineFlowDestination.Movies), route)
    }

    @Test
    fun `openMovieDetails ignores invalid ids`() {
        assertNull(openMovieDetails(movieId = 0, origin = CineFlowDestination.Home))
        assertNull(openMovieDetails(movieId = -1, origin = CineFlowDestination.Home))
    }

    @Test
    fun `toolbar or system back from details returns to recorded origin`() {
        val route = MovieDetailsRoute(movieId = 7, origin = CineFlowDestination.Home)
        val (detail, destination) = backFromMovieDetails(route, CineFlowDestination.Home)
        assertNull(detail)
        assertEquals(CineFlowDestination.Home, destination)

        val (detailFromMovies, destinationMovies) =
            backFromMovieDetails(MovieDetailsRoute(movieId = 9, origin = CineFlowDestination.Movies), CineFlowDestination.Movies)
        assertNull(detailFromMovies)
        assertEquals(CineFlowDestination.Movies, destinationMovies)
    }

    @Test
    fun `system back on normal non-home destination preserves existing behavior`() {
        val (detailMovies, destinationMovies) = backFromMovieDetails(null, CineFlowDestination.Movies)
        assertNull(detailMovies)
        assertEquals(CineFlowDestination.Home, destinationMovies)

        val (detailTv, destinationTv) = backFromMovieDetails(null, CineFlowDestination.TvShows)
        assertNull(detailTv)
        assertEquals(CineFlowDestination.Home, destinationTv)
    }

    @Test
    fun `system back on home with no details stays home`() {
        val (detail, destination) = backFromMovieDetails(null, CineFlowDestination.Home)
        assertNull(detail)
        assertEquals(CineFlowDestination.Home, destination)
    }

    @Test
    fun `closeMovieDetails clears detail route`() {
        assertNull(closeMovieDetails())
    }
}
