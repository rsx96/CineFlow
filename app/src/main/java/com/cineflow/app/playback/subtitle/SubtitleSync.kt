package com.cineflow.app.playback.subtitle

import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToLong

/**
 * Pure helpers for manual, user-controlled subtitle synchronization.
 *
 * The offset is a playback-session value expressed in whole milliseconds. Media3 1.12.0-beta01
 * expects the native offset in microseconds (`MediaItem.SubtitleConfiguration.timeOffsetUs`),
 * where a positive value displays cues later and a negative value displays them earlier. This
 * object contains no Android dependency so the arithmetic and display formatting are JVM-testable.
 *
 * No automatic correction, timing heuristic, or subtitle-content rewriting is performed here.
 */
internal object SubtitleSync {

    /** One adjustment step, in milliseconds (0.5 seconds). */
    const val STEP_MS: Long = 500L

    /** Lower adjustment bound, in milliseconds (-60 seconds). */
    const val MIN_OFFSET_MS: Long = -60_000L

    /** Upper adjustment bound, in milliseconds (+60 seconds). */
    const val MAX_OFFSET_MS: Long = 60_000L

    /** Every playback session starts with no manual adjustment. */
    fun initialOffsetMs(): Long = 0L

    /** Clamps [value] to the configured adjustment range. */
    fun clampOffsetMs(value: Long): Long = value.coerceIn(MIN_OFFSET_MS, MAX_OFFSET_MS)

    /** Applies [deltaMs] to [currentMs] and clamps the result to the adjustment range. */
    fun adjustOffsetMs(currentMs: Long, deltaMs: Long): Long = clampOffsetMs(currentMs + deltaMs)

    /** Returns the session reset value. */
    fun resetOffsetMs(): Long = initialOffsetMs()

    /** Converts a value in seconds to Media3's microsecond units without float drift. */
    fun secondsToMicros(seconds: Double): Long = (seconds * 1_000_000.0).roundToLong()

    /** Converts whole milliseconds to Media3's microsecond units. */
    fun millisToMicros(millis: Long): Long = millis * 1_000L

    /**
     * Formats an offset for display: `0.0s` at zero, `+` for positive values and the typographic
     * minus sign (`−`) for negative values, always with one decimal place.
     */
    fun formatOffsetMs(offsetMs: Long): String {
        val clamped = clampOffsetMs(offsetMs)
        val seconds = abs(clamped) / 1_000.0
        val text = String.format(Locale.ROOT, "%.1fs", seconds)
        return when {
            clamped > 0L -> "+$text"
            clamped < 0L -> "−$text"
            else -> text
        }
    }

    /**
     * Returns the offset to apply to each subtitle configuration identified by [configIds].
     * Only the selected configuration (matched by its stable id) receives [offsetUs]; all other
     * configurations receive zero. A null [selectedKey] (Subtitle Off) yields all zeroes.
     */
    fun offsetsForConfigs(configIds: List<String?>, selectedKey: String?, offsetUs: Long): List<Long> =
        configIds.map { id -> if (selectedKey != null && id == selectedKey) offsetUs else 0L }
}
