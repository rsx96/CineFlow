package com.cineflow.app.ui.player

import android.annotation.SuppressLint
import android.graphics.Typeface
import androidx.media3.common.text.Cue
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.CaptionStyleCompat
import androidx.media3.ui.SubtitleView
import com.cineflow.app.playback.subtitle.SubtitleAppearance

/**
 * Single bridge from the authoritative [SubtitleAppearance] to Media3's existing `SubtitleView`.
 * No independent renderer is introduced: the preview and active playback use the same function.
 */
@SuppressLint("UnsafeOptInUsageError")
@OptIn(UnstableApi::class)
internal object SubtitleStyling {

    private const val PREVIEW_TEXT: String = "This is a subtitle preview"

    @Suppress("DEPRECATION")
    @OptIn(UnstableApi::class)
    fun apply(view: SubtitleView?, appearance: SubtitleAppearance) {
        if (view == null) return
        val foreground = appearance.textColorArgb.toInt()
        val background = SubtitleAppearance.backgroundArgb(appearance).toInt()
        val edge = if (isLight(foreground)) 0xFF000000.toInt() else 0xFFFFFFFF.toInt()
        val style = CaptionStyleCompat(
            foreground,
            background,
            background,
            CaptionStyleCompat.EDGE_TYPE_OUTLINE,
            edge,
            Typeface.DEFAULT_BOLD,
        )
        // Embedded cue styling must not override the user's explicit appearance choices.
        view.setApplyEmbeddedStyles(false)
        view.setStyle(style)
        view.setFractionalTextSize(SubtitleAppearance.fractionalTextSize(appearance))
        view.setBottomPaddingFraction(SubtitleAppearance.bottomPaddingFraction(appearance))
    }

    /** Uses Media3's own renderer with a sample cue, so the preview matches playback rendering. */
    @OptIn(UnstableApi::class)
    fun applyPreview(view: SubtitleView?, appearance: SubtitleAppearance) {
        if (view == null) return
        apply(view, appearance)
        view.setCues(listOf(Cue.Builder().setText(PREVIEW_TEXT).build()))
    }

    private fun isLight(argb: Int): Boolean {
        val r = (argb shr 16) and 0xFF
        val g = (argb shr 8) and 0xFF
        val b = argb and 0xFF
        return (r + g + b) / 3 >= 0x80
    }
}
