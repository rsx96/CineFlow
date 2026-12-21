package com.cineflow.app.playback.subtitle

import kotlin.math.roundToInt

/**
 * Authoritative subtitle appearance state. Pure and Android-free so bounds, defaults and
 * serialization are JVM-testable. Colors are ARGB packed into a Long to avoid Android dependencies.
 *
 * Timing/manual offset is deliberately NOT part of appearance and remains a session value owned by
 * [SubtitleSync] and the playback controllers.
 */
data class SubtitleAppearance(
    val fontSizePercent: Int = DEFAULT_FONT_SIZE_PERCENT,
    val textColorArgb: Long = DEFAULT_TEXT_COLOR,
    val backgroundColorArgb: Long = DEFAULT_BACKGROUND_COLOR,
    val backgroundOpacityPercent: Int = DEFAULT_BACKGROUND_OPACITY,
    val verticalPositionPercent: Int = DEFAULT_VERTICAL_POSITION,
) {
    fun withFontSize(value: Int): SubtitleAppearance =
        copy(fontSizePercent = clampFontSize(value))

    fun withTextColor(argb: Long): SubtitleAppearance =
        copy(textColorArgb = sanitizeColor(argb, DEFAULT_TEXT_COLOR))

    fun withBackgroundColor(argb: Long): SubtitleAppearance =
        copy(backgroundColorArgb = sanitizeColor(argb, DEFAULT_BACKGROUND_COLOR))

    fun withBackgroundOpacity(value: Int): SubtitleAppearance =
        copy(backgroundOpacityPercent = clampOpacity(value))

    fun withVerticalPosition(value: Int): SubtitleAppearance =
        copy(verticalPositionPercent = clampPosition(value))

    companion object {
        const val FONT_MIN_PERCENT: Int = 50
        const val FONT_MAX_PERCENT: Int = 200
        const val DEFAULT_FONT_SIZE_PERCENT: Int = 100

        const val OPACITY_MIN_PERCENT: Int = 0
        const val OPACITY_MAX_PERCENT: Int = 100
        const val DEFAULT_BACKGROUND_OPACITY: Int = 0

        const val POSITION_MIN_PERCENT: Int = -50
        const val POSITION_MAX_PERCENT: Int = 50
        const val DEFAULT_VERTICAL_POSITION: Int = 0

        val DEFAULT_TEXT_COLOR: Long = 0xFFFFFFFFL
        val DEFAULT_BACKGROUND_COLOR: Long = 0xFF000000L

        /** High-contrast presets on a dark player surface. */
        val TEXT_COLOR_PRESETS: List<Long> = listOf(
            0xFFFFFFFFL, // white
            0xFFFFEB3BL, // yellow
            0xFF40E0D0L, // cyan
            0xFFBDBDBDL, // light gray
        )
        val BACKGROUND_COLOR_PRESETS: List<Long> = listOf(
            0xFF000000L, // black
            0xFF424242L, // dark gray
            0xFF0D47A1L, // deep blue
            0xFFB71C1CL, // deep red
        )

        val DEFAULT: SubtitleAppearance = SubtitleAppearance()

        fun clampFontSize(value: Int): Int = value.coerceIn(FONT_MIN_PERCENT, FONT_MAX_PERCENT)
        fun clampOpacity(value: Int): Int = value.coerceIn(OPACITY_MIN_PERCENT, OPACITY_MAX_PERCENT)
        fun clampPosition(value: Int): Int = value.coerceIn(POSITION_MIN_PERCENT, POSITION_MAX_PERCENT)

        fun sanitizeColor(value: Long?, fallback: Long): Long =
            if (value != null && (value and 0xFFFFFFFFL) == value) value else fallback

        /** Fraction of player height used by Media3's `setFractionalTextSize`. */
        fun fractionalTextSize(appearance: SubtitleAppearance): Float {
            val percent = clampFontSize(appearance.fontSizePercent)
            return (0.05f * percent / 100f).coerceIn(0.025f, 0.10f)
        }

        /** Bottom padding fraction; positive values raise the text, negative values lower it. */
        fun bottomPaddingFraction(appearance: SubtitleAppearance): Float {
            val percent = clampPosition(appearance.verticalPositionPercent)
            return (0.14f + percent / 100f).coerceIn(0.02f, 0.64f)
        }

        /** Applies the selected opacity to the selected background ARGB value. */
        fun backgroundArgb(appearance: SubtitleAppearance): Long {
            val alpha = (clampOpacity(appearance.backgroundOpacityPercent) * 255.0 / 100.0).roundToInt()
            return (appearance.backgroundColorArgb and 0x00FFFFFFL) or ((alpha.toLong() and 0xFFL) shl 24)
        }
    }
}
