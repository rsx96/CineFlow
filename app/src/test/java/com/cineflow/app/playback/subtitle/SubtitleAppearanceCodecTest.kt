package com.cineflow.app.playback.subtitle

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SubtitleAppearanceCodecTest {

    @Test
    fun `round trip preserves valid values`() {
        val appearance = SubtitleAppearance(
            fontSizePercent = 150,
            textColorArgb = 0xFFFFEB3BL,
            backgroundColorArgb = 0xFF123456L,
            backgroundOpacityPercent = 40,
            verticalPositionPercent = -25,
        )
        val restored = SubtitleAppearanceCodec.fromMap(SubtitleAppearanceCodec.toMap(appearance))
        assertEquals(appearance, restored)
    }

    @Test
    fun `missing or empty values fall back to defaults`() {
        assertEquals(SubtitleAppearance.DEFAULT, SubtitleAppearanceCodec.fromMap(null))
        assertEquals(SubtitleAppearance.DEFAULT, SubtitleAppearanceCodec.fromMap(emptyMap<Any?, Any?>()))
        assertEquals(
            SubtitleAppearance.DEFAULT.withFontSize(120),
            SubtitleAppearanceCodec.fromMap(mapOf(SubtitleAppearanceCodec.KEY_FONT_SIZE to 120L)),
        )
    }

    @Test
    fun `invalid values are clamped or replaced`() {
        val restored = SubtitleAppearanceCodec.fromMap(
            mapOf(
                SubtitleAppearanceCodec.KEY_FONT_SIZE to 9999L,
                SubtitleAppearanceCodec.KEY_TEXT_COLOR to "not a color",
                SubtitleAppearanceCodec.KEY_BACKGROUND_OPACITY to -20L,
                SubtitleAppearanceCodec.KEY_VERTICAL_POSITION to 500L,
            ),
        )
        assertEquals(SubtitleAppearance.FONT_MAX_PERCENT, restored.fontSizePercent)
        assertEquals(SubtitleAppearance.DEFAULT_TEXT_COLOR, restored.textColorArgb)
        assertEquals(0, restored.backgroundOpacityPercent)
        assertEquals(SubtitleAppearance.POSITION_MAX_PERCENT, restored.verticalPositionPercent)
    }

    @Test
    fun `string encoded numbers restore correctly`() {
        val restored = SubtitleAppearanceCodec.fromMap(
            mapOf(
                SubtitleAppearanceCodec.KEY_FONT_SIZE to "175",
                SubtitleAppearanceCodec.KEY_TEXT_COLOR to "0",
            ),
        )
        assertEquals(175, restored.fontSizePercent)
        assertEquals(0L, restored.textColorArgb)
    }

    @Test
    fun `persisted keys contain no sensitive material`() {
        val keys = SubtitleAppearanceCodec.toMap(SubtitleAppearance.DEFAULT).keys
        assertEquals(5, keys.size)
        assertFalse(keys.any { it.contains("url", ignoreCase = true) })
        assertFalse(keys.any { it.contains("uri", ignoreCase = true) })
        assertFalse(keys.any { it.contains("token", ignoreCase = true) })
        assertTrue(keys.contains(SubtitleAppearanceCodec.KEY_FONT_SIZE))
    }
}
