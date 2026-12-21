package com.cineflow.app.ui.image

import com.cineflow.app.data.tmdb.config.TmdbImageUrls
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TmdbImageUrlMappingTest {

    @Test
    fun `poster backdrop and still types reuse tmdb image url helpers`() {
        assertEquals(TmdbImageUrls.poster("/a.jpg"), tmdbImageUrl(TmdbImageType.Poster, "/a.jpg"))
        assertEquals(TmdbImageUrls.backdrop("/b.jpg"), tmdbImageUrl(TmdbImageType.Backdrop, "/b.jpg"))
        assertEquals(TmdbImageUrls.still("/c.jpg"), tmdbImageUrl(TmdbImageType.EpisodeStill, "/c.jpg"))
    }

    @Test
    fun `missing or invalid paths produce null urls to avoid malformed requests`() {
        assertNull(tmdbImageUrl(TmdbImageType.Poster, null))
        assertNull(tmdbImageUrl(TmdbImageType.Backdrop, ""))
        assertNull(tmdbImageUrl(TmdbImageType.EpisodeStill, "   "))
        assertNull(tmdbImageUrl(TmdbImageType.Poster, "null"))
    }

    @Test
    fun `image types expose expected default aspect ratios`() {
        assertEquals(2f / 3f, TmdbImageType.Poster.defaultAspectRatio, 0.0001f)
        assertEquals(16f / 9f, TmdbImageType.Backdrop.defaultAspectRatio, 0.0001f)
        assertEquals(16f / 9f, TmdbImageType.EpisodeStill.defaultAspectRatio, 0.0001f)
    }
}
