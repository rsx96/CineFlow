package com.cineflow.app.playback.subtitle

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SubtitleAppearanceTest {

    @Test
    fun `defaults are safe and reset returns them`() {
        val default = SubtitleAppearance.DEFAULT
        assertEquals(100, default.fontSizePercent)
        assertEquals(0xFFFFFFFFL, default.textColorArgb)
        assertEquals(0xFF000000L, default.backgroundColorArgb)
        assertEquals(0, default.backgroundOpacityPercent)
        assertEquals(0, default.verticalPositionPercent)
        assertEquals(default, SubtitleAppearance())
    }

    @Test
    fun `font size is bounded`() {
        assertEquals(SubtitleAppearance.FONT_MIN_PERCENT, SubtitleAppearance.DEFAULT.withFontSize(-50).fontSizePercent)
        assertEquals(SubtitleAppearance.FONT_MAX_PERCENT, SubtitleAppearance.DEFAULT.withFontSize(999).fontSizePercent)
        assertEquals(125, SubtitleAppearance.DEFAULT.withFontSize(125).fontSizePercent)
    }

    @Test
    fun `opacity and position are bounded`() {
        assertEquals(0, SubtitleAppearance.DEFAULT.withBackgroundOpacity(-5).backgroundOpacityPercent)
        assertEquals(100, SubtitleAppearance.DEFAULT.withBackgroundOpacity(200).backgroundOpacityPercent)
        assertEquals(-50, SubtitleAppearance.DEFAULT.withVerticalPosition(-90).verticalPositionPercent)
        assertEquals(50, SubtitleAppearance.DEFAULT.withVerticalPosition(90).verticalPositionPercent)
    }

    @Test
    fun `colors are validated and presets are readable`() {
        assertEquals(SubtitleAppearance.DEFAULT_TEXT_COLOR, SubtitleAppearance.sanitizeColor(null, SubtitleAppearance.DEFAULT_TEXT_COLOR))
        assertEquals(SubtitleAppearance.DEFAULT_BACKGROUND_COLOR, SubtitleAppearance.sanitizeColor(0x1_0000_0000L, SubtitleAppearance.DEFAULT_BACKGROUND_COLOR))
        assertEquals(0xFF40E0D0L, SubtitleAppearance.sanitizeColor(0xFF40E0D0L, 0L))
        assertTrue(SubtitleAppearance.TEXT_COLOR_PRESETS.all { (it and 0xFF000000L) != 0L })
        assertEquals(4, SubtitleAppearance.TEXT_COLOR_PRESETS.size)
        assertTrue(SubtitleAppearance.BACKGROUND_COLOR_PRESETS.isNotEmpty())
    }

    @Test
    fun `media3 fractions stay in safe bounds and react to appearance`() {
        val small = SubtitleAppearance.DEFAULT.withFontSize(50)
        val large = SubtitleAppearance.DEFAULT.withFontSize(200)
        assertTrue(SubtitleAppearance.fractionalTextSize(small) < SubtitleAppearance.fractionalTextSize(large))
        assertTrue(SubtitleAppearance.fractionalTextSize(small) >= 0.025f)
        assertTrue(SubtitleAppearance.fractionalTextSize(large) <= 0.10f)

        val low = SubtitleAppearance.DEFAULT.withVerticalPosition(-50)
        val high = SubtitleAppearance.DEFAULT.withVerticalPosition(50)
        assertTrue(SubtitleAppearance.bottomPaddingFraction(low) < SubtitleAppearance.bottomPaddingFraction(high))
        assertTrue(SubtitleAppearance.bottomPaddingFraction(low) >= 0.02f)
        assertTrue(SubtitleAppearance.bottomPaddingFraction(high) <= 0.64f)
    }

    @Test
    fun `background opacity produces transparent to opaque argb`() {
        val transparent = SubtitleAppearance.backgroundArgb(SubtitleAppearance.DEFAULT)
        assertEquals(0x00000000L, transparent)
        val opaque = SubtitleAppearance.backgroundArgb(
            SubtitleAppearance.DEFAULT.withBackgroundColor(0xFF123456L).withBackgroundOpacity(100),
        )
        assertEquals(0xFF123456L, opaque)
        assertNotEquals(transparent, opaque)
    }

    @Test
    fun `appearance updates are immediate and independent`() {
        val first = SubtitleAppearance.DEFAULT.withFontSize(150)
        val second = first.withTextColor(0xFFFFEB3BL)
        assertEquals(150, second.fontSizePercent)
        assertEquals(0xFFFFEB3BL, second.textColorArgb)
        assertEquals(SubtitleAppearance.DEFAULT.fontSizePercent, SubtitleAppearance.DEFAULT.fontSizePercent)
    }
}
