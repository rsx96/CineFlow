package com.cineflow.app.playback.subtitle

/** Pure conversion between persisted values and [SubtitleAppearance]. No Android dependency. */
internal object SubtitleAppearanceCodec {
    const val KEY_FONT_SIZE: String = "font_size"
    const val KEY_TEXT_COLOR: String = "text_color"
    const val KEY_BACKGROUND_COLOR: String = "background_color"
    const val KEY_BACKGROUND_OPACITY: String = "background_opacity"
    const val KEY_VERTICAL_POSITION: String = "vertical_position"

    fun toMap(appearance: SubtitleAppearance): Map<String, Long> = mapOf(
        KEY_FONT_SIZE to appearance.fontSizePercent.toLong(),
        KEY_TEXT_COLOR to appearance.textColorArgb,
        KEY_BACKGROUND_COLOR to appearance.backgroundColorArgb,
        KEY_BACKGROUND_OPACITY to appearance.backgroundOpacityPercent.toLong(),
        KEY_VERTICAL_POSITION to appearance.verticalPositionPercent.toLong(),
    )

    fun fromMap(values: Map<*, *>?): SubtitleAppearance {
        if (values.isNullOrEmpty()) return SubtitleAppearance.DEFAULT
        val defaults = SubtitleAppearance.DEFAULT
        return SubtitleAppearance(
            fontSizePercent = SubtitleAppearance.clampFontSize(
                intOf(values[KEY_FONT_SIZE], defaults.fontSizePercent)
            ),
            textColorArgb = SubtitleAppearance.sanitizeColor(
                longOf(values[KEY_TEXT_COLOR]), defaults.textColorArgb
            ),
            backgroundColorArgb = SubtitleAppearance.sanitizeColor(
                longOf(values[KEY_BACKGROUND_COLOR]), defaults.backgroundColorArgb
            ),
            backgroundOpacityPercent = SubtitleAppearance.clampOpacity(
                intOf(values[KEY_BACKGROUND_OPACITY], defaults.backgroundOpacityPercent)
            ),
            verticalPositionPercent = SubtitleAppearance.clampPosition(
                intOf(values[KEY_VERTICAL_POSITION], defaults.verticalPositionPercent)
            ),
        )
    }

    private fun longOf(value: Any?): Long? = when (value) {
        is Number -> value.toLong()
        is String -> value.trim().toLongOrNull()
        else -> null
    }

    private fun intOf(value: Any?, fallback: Int): Int = longOf(value)?.let { raw ->
        if (raw in Int.MIN_VALUE.toLong()..Int.MAX_VALUE.toLong()) raw.toInt() else fallback
    } ?: fallback
}
