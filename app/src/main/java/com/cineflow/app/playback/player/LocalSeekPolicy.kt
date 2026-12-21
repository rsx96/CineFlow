package com.cineflow.app.playback.player

import androidx.media3.common.Timeline

/** Current media item's timeline seekability, kept tri-state so "not known yet" is not "unseekable". */
internal enum class LocalSeekability { UNKNOWN, SEEKABLE, UNSEEKABLE }

/**
 * Pure projection of Media3's authoritative timeline window flag. `BasePlayer.isCurrentMediaItemSeekable()`
 * reads exactly `timeline.getWindow(index, window).isSeekable`, and returns false for an empty timeline;
 * keeping UNKNOWN separate prevents controls from being presented as a final decision before preparation.
 */
internal object LocalPlaybackSeekability {
    fun from(timeline: Timeline?, windowIndex: Int): LocalSeekability {
        if (timeline == null || timeline.isEmpty) return LocalSeekability.UNKNOWN
        if (windowIndex < 0 || windowIndex >= timeline.windowCount) return LocalSeekability.UNKNOWN
        val window = timeline.getWindow(windowIndex, Timeline.Window())
        return if (window.isSeekable) LocalSeekability.SEEKABLE else LocalSeekability.UNSEEKABLE
    }
}

/** Unchanged arithmetic used by the local relative-seek control. */
internal fun relativeSeekTargetMs(currentPositionMs: Long, deltaMs: Long): Long =
    (currentPositionMs + deltaMs).coerceAtLeast(0L)
