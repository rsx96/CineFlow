package com.cineflow.app.ui.presentation

import com.cineflow.app.data.tmdb.api.TmdbError
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PresentationErrorTest {

    @Test
    fun `maps missing configuration distinctly`() {
        val mapped = TmdbError.MissingConfiguration.toPresentationError()
        assertEquals(PresentationError.MissingConfiguration, mapped)
        assertFalse(mapped.isRetryable)
    }

    @Test
    fun `maps rate limited distinctly`() {
        val mapped = TmdbError.RateLimited(retryAfterSeconds = 30).toPresentationError()
        assertEquals(PresentationError.RateLimited(30), mapped)
        assertTrue(mapped.isRetryable)
    }

    @Test
    fun `maps network as retryable`() {
        val mapped = TmdbError.Network("offline").toPresentationError()
        assertEquals(PresentationError.Network, mapped)
        assertTrue(mapped.isRetryable)
    }

    @Test
    fun `maps not found and parsing as non-retryable`() {
        assertFalse(TmdbError.NotFound.toPresentationError().isRetryable)
        assertFalse(TmdbError.Parsing("bad").toPresentationError().isRetryable)
        assertEquals(PresentationError.NotFound, TmdbError.NotFound.toPresentationError())
        assertEquals(PresentationError.Parsing, TmdbError.Parsing("bad").toPresentationError())
    }

    @Test
    fun `maps http errors`() {
        val mapped = TmdbError.Http(503, "oops").toPresentationError()
        assertEquals(PresentationError.Http(503), mapped)
        assertTrue(mapped.isRetryable)
    }
}
