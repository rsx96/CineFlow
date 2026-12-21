package com.cineflow.app.ui.player

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Source-level guards for D8.2 wiring and D8.1/selection regressions (no Compose JVM runtime). */
class SubtitleCustomizationGuardTest {

    @Test
    fun `customization screen is reachable from existing subtitle menu`() {
        val player = source("app/src/main/java/com/cineflow/app/ui/player/PlayerPlaceholderScreen.kt")

        assertTrue(player.contains("R.string.subtitle_menu_customize"))
        assertTrue(player.contains("customizeSubtitlesVisible = true"))
        assertTrue(player.contains("SubtitleCustomizationScreen("))
        assertTrue(player.contains("onSubtitleAppearanceChange = onSubtitleAppearanceChange"))
        assertTrue(player.contains("SubtitleStyling.apply(subtitleView, subtitleAppearance)"))
        assertTrue(player.contains("SubtitleStyling.apply(view.subtitleView, subtitleAppearance)"))
    }

    @Test
    fun `media3 styling bridge uses existing subtitle view only`() {
        val styling = source("app/src/main/java/com/cineflow/app/ui/player/SubtitleStyling.kt")
        val screen = source("app/src/main/java/com/cineflow/app/ui/player/SubtitleCustomizationScreen.kt")

        assertTrue(styling.contains("CaptionStyleCompat("))
        assertTrue(styling.contains("setFractionalTextSize("))
        assertTrue(styling.contains("setBottomPaddingFraction("))
        assertTrue(styling.contains("setApplyEmbeddedStyles(false)"))
        assertTrue(styling.contains("Cue.Builder()"))
        assertTrue(screen.contains("AndroidView("))
        assertTrue(screen.contains("SubtitleStyling.applyPreview(view, appearance)"))
        assertFalse(styling.contains("ExoPlayer"))
    }

    @Test
    fun `online and local routes share appearance state`() {
        val online = source("app/src/main/java/com/cineflow/app/ui/player/PlayerPlaceholderScreen.kt")
        val local = source("app/src/main/java/com/cineflow/app/ui/player/LocalPlayerScreen.kt")

        assertTrue(online.contains("SharedPreferencesSubtitleAppearanceStore(appContext)"))
        assertTrue(local.contains("SharedPreferencesSubtitleAppearanceStore(application.applicationContext)"))
        assertTrue(online.contains("appearanceStore.save(next)"))
        assertTrue(local.contains("appearanceStore.save(next)"))
    }

    @Test
    fun `d8 upload and selection behavior remains intact`() {
        val player = source("app/src/main/java/com/cineflow/app/ui/player/PlayerPlaceholderScreen.kt")
        val picker = source("app/src/main/java/com/cineflow/app/ui/player/SubtitlePicker.kt")
        val sync = source("app/src/main/java/com/cineflow/app/playback/subtitle/SubtitleSync.kt")

        assertTrue(player.contains("fun SubtitleMenu()"))
        assertTrue(player.contains("onSelectSubtitle(null)"))
        assertTrue(player.contains("onSelectSubtitle(track.dedupeKey)"))
        assertTrue(player.contains("if (selectedSubtitleKey == track.dedupeKey) {"))
        assertTrue(player.contains("onUploadSubtitles()"))
        assertTrue(player.contains("SubtitlePickResult.Cancelled -> Unit"))
        assertTrue(picker.contains("ActivityResultContracts.OpenDocument()"))
        assertTrue(sync.contains("const val STEP_MS: Long = 500L"))
        assertFalse(sync.contains("autoCorrect"))
    }

    private fun source(relative: String): String = locateRepoRoot().resolve(relative).readText()

    private fun locateRepoRoot(): File {
        var dir = File(System.getProperty("user.dir") ?: ".")
        repeat(6) {
            if (dir.resolve("app/src/main/java/com/cineflow/app/ui/player/PlayerPlaceholderScreen.kt").exists()) {
                return dir
            }
            dir = dir.parentFile ?: return dir
        }
        return File(System.getProperty("user.dir") ?: ".")
    }
}
