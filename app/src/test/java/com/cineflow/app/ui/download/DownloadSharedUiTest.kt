package com.cineflow.app.ui.download

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

/** D5.0.18-C: stable download keys and the distinct source-resolution presentation. */
class DownloadSharedUiTest {

    @Test
    fun `movie download key uses movie identity`() {
        assertEquals("movie-42", movieDownloadKey(42))
    }

    @Test
    fun `episode download key uses exact show season and episode`() {
        assertEquals("tv-7-s2-e3", episodeDownloadKey(7, 2, 3))
        assertNotEquals(episodeDownloadKey(7, 2, 3), episodeDownloadKey(7, 2, 4))
    }

    @Test
    fun `resolving is distinct from playlist loading`() {
        assertNotEquals(DownloadUiPresentation.Loading, DownloadUiPresentation.Resolving)
    }
}
