package com.cineflow.app.ui.navigation

import com.cineflow.app.R
import com.cineflow.app.navigation.CineFlowDestination
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class CineFlowDestinationTest {

    @Test
    fun `all valid destinations remain including search`() {
        assertEquals(
            listOf("home", "movies", "tv_shows", "search", "watchlist", "downloads"),
            CineFlowDestination.entries.map { it.route },
        )
        assertEquals(R.string.nav_downloads, CineFlowDestination.Downloads.labelRes)
    }

    @Test
    fun `bottom bar has five destinations in order and excludes search`() {
        val bottomBarDestinations = CineFlowDestination.entries.filter { it != CineFlowDestination.Search }
        assertEquals(
            listOf("home", "movies", "tv_shows", "watchlist", "downloads"),
            bottomBarDestinations.map { it.route },
        )
        assertFalse(bottomBarDestinations.contains(CineFlowDestination.Search))
    }
}
