package com.cineflow.app.ui.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Focused JVM tests for the pure math behind the refined player overlay. These keep seek
 * accuracy and safe buffering representation verifiable without a Compose/Android runtime.
 */
class PlayerOverlayMathTest {

    @Test
    fun `formatMs renders seconds minutes and hours without inventing values`() {
        assertEquals("0:00", formatMs(0L))
        assertEquals("0:00", formatMs(-5_000L))
        assertEquals("0:59", formatMs(59_999L))
        assertEquals("1:00", formatMs(60_000L))
        assertEquals("9:05", formatMs(545_000L))
        assertEquals("1:02:03", formatMs(3_723_000L))
    }

    @Test
    fun `formatTimestamp uses one consistent format for elapsed and total`() {
        val longDuration = 7_560_000L // 2:06:00
        assertEquals("0:00:00", formatTimestamp(0L, longDuration))
        assertEquals("0:10:21", formatTimestamp(621_000L, longDuration))
        assertEquals("2:06:00", formatTimestamp(longDuration, longDuration))

        val shortDuration = 545_000L // 9:05
        assertEquals("0:00", formatTimestamp(0L, shortDuration))
        assertEquals("9:05", formatTimestamp(shortDuration, shortDuration))
        assertEquals("0:00", formatTimestamp(-4_000L, shortDuration))
    }

    @Test
    fun `seekPositionFromFraction is accurate and clamped to the duration`() {
        assertEquals(0L, seekPositionFromFraction(0f, 100_000L))
        assertEquals(50_000L, seekPositionFromFraction(0.5f, 100_000L))
        assertEquals(100_000L, seekPositionFromFraction(1f, 100_000L))
        // Out-of-range and unknown values never produce an invalid seek target.
        assertEquals(0L, seekPositionFromFraction(-0.2f, 100_000L))
        assertEquals(100_000L, seekPositionFromFraction(1.5f, 100_000L))
        assertEquals(0L, seekPositionFromFraction(0.9f, 0L))
        assertEquals(0L, seekPositionFromFraction(0.9f, -1L))
    }

    @Test
    fun `bufferedFractionFor is truthful and clamped`() {
        assertEquals(0f, bufferedFractionFor(50_000L, 0L), 0f)
        assertEquals(0f, bufferedFractionFor(0L, 100_000L), 0f)
        assertEquals(0f, bufferedFractionFor(-1L, 100_000L), 0f)
        assertEquals(0.25f, bufferedFractionFor(25_000L, 100_000L), 0f)
        assertEquals(1f, bufferedFractionFor(200_000L, 100_000L), 0f)
    }

    @Test
    fun `timeout gets a friendly message while other errors keep theirs`() {
        assertEquals(
            "Couldn't load this episode. The source took too long to respond.",
            friendlyPlayerErrorMessage(TIMEOUT_SAFE_MESSAGE),
        )
        assertEquals("Playback failed.", friendlyPlayerErrorMessage("Playback failed."))
        assertEquals("Playback was cancelled.", friendlyPlayerErrorMessage("Playback was cancelled."))
        assertEquals(
            "The source couldn't be loaded.",
            friendlyPlayerErrorMessage("source capture failed."),
        )
    }

    @Test
    fun `no-surface player states consume touches over the full overlay area`() {
        assertTrue(shouldConsumeSurfaceTouches(showSurface = false, playerPresent = false))
        assertTrue(shouldConsumeSurfaceTouches(showSurface = false, playerPresent = true))
        assertFalse(shouldConsumeSurfaceTouches(showSurface = true, playerPresent = true))
    }

    @Test
    fun `seekProgressToPosition converts midpoint and clamps out of range values`() {
        assertEquals(0L, seekProgressToPosition(0f, 100_000L))
        assertEquals(50_000L, seekProgressToPosition(0.5f, 100_000L))
        assertEquals(100_000L, seekProgressToPosition(1f, 100_000L))
        assertEquals(0L, seekProgressToPosition(-0.2f, 100_000L))
        assertEquals(100_000L, seekProgressToPosition(1.5f, 100_000L))
    }

    @Test
    fun `seekProgressToPosition handles zero unknown and invalid duration safely`() {
        assertEquals(0L, seekProgressToPosition(0.5f, 0L))
        assertEquals(0L, seekProgressToPosition(0.5f, -1L))
        assertEquals(0L, seekProgressToPosition(Float.NaN, 100_000L))
        assertEquals(0L, seekProgressToPosition(Float.POSITIVE_INFINITY, 100_000L))
    }

    @Test
    fun `seekStateDescription announces current and total position`() {
        assertEquals("0:00 of 1:00", seekStateDescription(0L, 60_000L))
        assertEquals("0:30 of 1:00", seekStateDescription(30_000L, 60_000L))
        assertEquals("1:00 of 1:00", seekStateDescription(60_000L, 60_000L))
        assertEquals("0:00 of 0:00", seekStateDescription(-5_000L, 0L))
    }
}
