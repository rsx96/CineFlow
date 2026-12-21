package com.cineflow.app.playback.player

import androidx.annotation.OptIn
import androidx.media3.common.Timeline
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.source.SinglePeriodTimeline
import org.junit.Assert.assertEquals
import org.junit.Test

@OptIn(UnstableApi::class)
class LocalSeekPolicyTest {

    private fun timeline(seekable: Boolean): Timeline =
        SinglePeriodTimeline(
            /* durationUs= */ 60_000_000L,
            /* isSeekable= */ seekable,
            /* isDynamic= */ false,
            /* useLiveConfiguration= */ false,
            /* manifest= */ null,
            /* tag= */ null,
        )

    @Test
    fun `empty timeline maps to unknown not unseekable`() {
        assertEquals(LocalSeekability.UNKNOWN, LocalPlaybackSeekability.from(Timeline.EMPTY, 0))
    }

    @Test
    fun `null timeline maps to unknown`() {
        assertEquals(LocalSeekability.UNKNOWN, LocalPlaybackSeekability.from(null, 0))
    }

    @Test
    fun `out of range window maps to unknown`() {
        assertEquals(LocalSeekability.UNKNOWN, LocalPlaybackSeekability.from(timeline(seekable = true), 1))
    }

    @Test
    fun `seekable current window maps to seekable`() {
        assertEquals(LocalSeekability.SEEKABLE, LocalPlaybackSeekability.from(timeline(seekable = true), 0))
    }

    @Test
    fun `unseekable current window maps to unseekable`() {
        assertEquals(LocalSeekability.UNSEEKABLE, LocalPlaybackSeekability.from(timeline(seekable = false), 0))
    }

    @Test
    fun `relative seek target preserves forward calculation`() {
        assertEquals(70_000L, relativeSeekTargetMs(60_000L, 10_000L))
    }

    @Test
    fun `relative seek target preserves backward calculation and zero clamp`() {
        assertEquals(0L, relativeSeekTargetMs(5_000L, -10_000L))
        assertEquals(10_000L, relativeSeekTargetMs(0L, 10_000L))
    }
}
