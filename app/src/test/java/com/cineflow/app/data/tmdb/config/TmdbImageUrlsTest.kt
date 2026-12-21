package com.cineflow.app.data.tmdb.config

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TmdbImageUrlsTest {

    @Test
    fun `poster backdrop and still use required sizes`() {
        assertEquals(
            "https://image.tmdb.org/t/p/w342/poster.jpg",
            TmdbImageUrls.poster("/poster.jpg"),
        )
        assertEquals(
            "https://image.tmdb.org/t/p/w780/backdrop.jpg",
            TmdbImageUrls.backdrop("/backdrop.jpg"),
        )
        assertEquals(
            "https://image.tmdb.org/t/p/w185/still.jpg",
            TmdbImageUrls.still("/still.jpg"),
        )
    }

    @Test
    fun `build normalizes missing leading slash`() {
        assertEquals(
            "https://image.tmdb.org/t/p/w342/path.jpg",
            TmdbImageUrls.poster("path.jpg"),
        )
    }

    @Test
    fun `null empty blank and literal null paths return null`() {
        assertNull(TmdbImageUrls.poster(null))
        assertNull(TmdbImageUrls.poster(""))
        assertNull(TmdbImageUrls.poster("   "))
        assertNull(TmdbImageUrls.poster("null"))
        assertNull(TmdbImageUrls.backdrop(null))
        assertNull(TmdbImageUrls.still(""))
    }

    @Test
    fun `invalid or unusable image path values are handled safely`() {
        assertNull(TmdbImageUrls.build("null", TmdbImageUrls.POSTER_SIZE))
        assertNull(TmdbImageUrls.build("\n\t", TmdbImageUrls.BACKDROP_SIZE))
    }
}
