package com.cineflow.app.ui.presentation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * Preservation tests for the shared presentation helpers. Assertions mirror the behavior of the
 * original per-screen implementations, including the deliberately distinct rating policies.
 */
class PresentationFormattingTest {

    @Test
    fun `displayYear keeps catalogue prefix behavior`() {
        assertEquals("2026", PresentationFormatting.displayYear("2026-11-15"))
        assertEquals("1999", PresentationFormatting.displayYear("1999"))
        assertNull(PresentationFormatting.displayYear(null))
        assertNull(PresentationFormatting.displayYear(""))
        assertNull(PresentationFormatting.displayYear("   "))
        assertNull(PresentationFormatting.displayYear("abcd-01-01"))
        assertNull(PresentationFormatting.displayYear("123"))
        // No trimming: a leading space makes the first four characters non-numeric (original behavior).
        assertNull(PresentationFormatting.displayYear(" 2024"))
    }

    @Test
    fun `validatedYear keeps detail-page range behavior`() {
        assertEquals("2026", PresentationFormatting.validatedYear("2026-07-17"))
        assertEquals("1999", PresentationFormatting.validatedYear("1999"))
        assertNull(PresentationFormatting.validatedYear(null))
        assertNull(PresentationFormatting.validatedYear(""))
        assertNull(PresentationFormatting.validatedYear("  "))
        assertNull(PresentationFormatting.validatedYear("abcd-01-01"))
        assertNull(PresentationFormatting.validatedYear("1700-01-01"))
        assertNull(PresentationFormatting.validatedYear("0-01-01"))
    }

    @Test
    fun `compactRating keeps catalogue output including legacy invalid handling`() {
        assertEquals("8.4", PresentationFormatting.compactRating(8.43))
        assertEquals("8", PresentationFormatting.compactRating(8.0))
        assertEquals("7", PresentationFormatting.compactRating(7.0))
        assertEquals("6.5", PresentationFormatting.compactRating(6.54))
        assertNull(PresentationFormatting.compactRating(null))
        assertNull(PresentationFormatting.compactRating(0.0))
        assertNull(PresentationFormatting.compactRating(-2.0))
        // Original catalogue helpers had no finite guard; preserve their exact output.
        assertEquals("NaN", PresentationFormatting.compactRating(Double.NaN))
        assertEquals("Infinity", PresentationFormatting.compactRating(Double.POSITIVE_INFINITY))
    }

    @Test
    fun `finiteCompactRating keeps movie detail output`() {
        assertEquals("8.4", PresentationFormatting.finiteCompactRating(8.43))
        assertEquals("8", PresentationFormatting.finiteCompactRating(8.0))
        assertEquals("7.5", PresentationFormatting.finiteCompactRating(7.46))
        assertNull(PresentationFormatting.finiteCompactRating(null))
        assertNull(PresentationFormatting.finiteCompactRating(0.0))
        assertNull(PresentationFormatting.finiteCompactRating(-1.0))
        assertNull(PresentationFormatting.finiteCompactRating(Double.NaN))
        assertNull(PresentationFormatting.finiteCompactRating(Double.POSITIVE_INFINITY))
    }

    @Test
    fun `oneDecimalRating keeps tv detail output`() {
        assertEquals("8.4", PresentationFormatting.oneDecimalRating(8.43))
        assertEquals("8.0", PresentationFormatting.oneDecimalRating(8.0))
        assertEquals("7.5", PresentationFormatting.oneDecimalRating(7.46))
        assertNull(PresentationFormatting.oneDecimalRating(null))
        assertNull(PresentationFormatting.oneDecimalRating(0.0))
        assertNull(PresentationFormatting.oneDecimalRating(-1.0))
        assertNull(PresentationFormatting.oneDecimalRating(Double.NaN))
        assertNull(PresentationFormatting.oneDecimalRating(Double.POSITIVE_INFINITY))
    }

    @Test
    fun `runtime keeps detail presentation`() {
        assertEquals("2h 5m", PresentationFormatting.runtime(125))
        assertEquals("2h", PresentationFormatting.runtime(120))
        assertEquals("45m", PresentationFormatting.runtime(45))
        assertNull(PresentationFormatting.runtime(null))
        assertNull(PresentationFormatting.runtime(0))
        assertNull(PresentationFormatting.runtime(-10))
    }
}
