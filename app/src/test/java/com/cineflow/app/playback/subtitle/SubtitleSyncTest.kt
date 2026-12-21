package com.cineflow.app.playback.subtitle

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Pure unit tests for manual subtitle offset arithmetic, bounds, formatting and identity. */
class SubtitleSyncTest {

    @Test
    fun `initial offset is zero`() {
        assertEquals(0L, SubtitleSync.initialOffsetMs())
    }

    @Test
    fun `earlier moves subtitles by minus half a second`() {
        assertEquals(-500L, SubtitleSync.adjustOffsetMs(0L, -SubtitleSync.STEP_MS))
        assertEquals(-1_000L, SubtitleSync.adjustOffsetMs(-500L, -SubtitleSync.STEP_MS))
    }

    @Test
    fun `later moves subtitles by plus half a second`() {
        assertEquals(500L, SubtitleSync.adjustOffsetMs(0L, SubtitleSync.STEP_MS))
        assertEquals(1_000L, SubtitleSync.adjustOffsetMs(500L, SubtitleSync.STEP_MS))
    }

    @Test
    fun `seconds convert to microseconds for positive and negative values`() {
        assertEquals(500_000L, SubtitleSync.secondsToMicros(0.5))
        assertEquals(-1_500_000L, SubtitleSync.secondsToMicros(-1.5))
        assertEquals(60_000_000L, SubtitleSync.secondsToMicros(60.0))
        assertEquals(0L, SubtitleSync.secondsToMicros(0.0))
    }

    @Test
    fun `milliseconds convert to microseconds exactly`() {
        assertEquals(1_000L, SubtitleSync.millisToMicros(1L))
        assertEquals(-500_000L, SubtitleSync.millisToMicros(-500L))
        assertEquals(60_000_000L, SubtitleSync.millisToMicros(60_000L))
    }

    @Test
    fun `reset returns the offset to zero`() {
        assertEquals(0L, SubtitleSync.resetOffsetMs())
        assertEquals(-2_000L, SubtitleSync.adjustOffsetMs(-1_500L, -500L))
        assertEquals(0L, SubtitleSync.adjustOffsetMs(-2_000L, 2_000L))
    }

    @Test
    fun `minimum and maximum bounds are enforced`() {
        assertEquals(-60_000L, SubtitleSync.clampOffsetMs(-60_001L))
        assertEquals(60_000L, SubtitleSync.clampOffsetMs(60_001L))
        assertEquals(-60_000L, SubtitleSync.clampOffsetMs(Long.MIN_VALUE))
        assertEquals(60_000L, SubtitleSync.clampOffsetMs(Long.MAX_VALUE))
        assertEquals(-1_000L, SubtitleSync.clampOffsetMs(-1_000L))
    }

    @Test
    fun `repeated adjustments cannot exceed the bounds`() {
        var offset = SubtitleSync.initialOffsetMs()
        repeat(200) { offset = SubtitleSync.adjustOffsetMs(offset, SubtitleSync.STEP_MS) }
        assertEquals(60_000L, offset)
        repeat(500) { offset = SubtitleSync.adjustOffsetMs(offset, -SubtitleSync.STEP_MS) }
        assertEquals(-60_000L, offset)
    }

    @Test
    fun `display uses zero without sign plus for positive and minus for negative`() {
        assertEquals("0.0s", SubtitleSync.formatOffsetMs(0L))
        assertEquals("+0.5s", SubtitleSync.formatOffsetMs(500L))
        assertEquals("−0.5s", SubtitleSync.formatOffsetMs(-500L))
        assertEquals("+60.0s", SubtitleSync.formatOffsetMs(60_000L))
        assertEquals("−60.0s", SubtitleSync.formatOffsetMs(-60_000L))
    }

    @Test
    fun `only the selected configuration receives the offset`() {
        val offsets = SubtitleSync.offsetsForConfigs(listOf("key-en", "key-tr"), "key-tr", 500_000L)
        assertEquals(listOf(0L, 500_000L), offsets)
    }

    @Test
    fun `subtitle off leaves every configuration without an offset`() {
        val offsets = SubtitleSync.offsetsForConfigs(listOf("key-en", "key-tr"), null, 500_000L)
        assertEquals(listOf(0L, 0L), offsets)
    }

    @Test
    fun `null identifiers never match the selected track`() {
        val offsets = SubtitleSync.offsetsForConfigs(listOf(null, "key-tr"), "key-tr", -500_000L)
        assertEquals(listOf(0L, -500_000L), offsets)
    }

    @Test
    fun `tracks sharing a language keep distinct identities`() {
        val first = ConfirmedSubtitleTrack("https://vidcore.io/wyzie/aaa", "en", "English")
        val second = ConfirmedSubtitleTrack("https://vidcore.io/wyzie/bbb", "en", "English")
        assertTrue(first.dedupeKey != second.dedupeKey)

        val offsets = SubtitleSync.offsetsForConfigs(
            listOf(first.dedupeKey, second.dedupeKey),
            second.dedupeKey,
            -1_000_000L,
        )
        assertEquals(listOf(0L, -1_000_000L), offsets)
    }
}
