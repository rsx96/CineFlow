package com.cineflow.app.ui.player

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/** Source-level guards for the D8.1 SAF upload wiring (no Compose runtime in JVM tests). */
class SubtitleUploadUiGuardTest {

    @Test
    fun `document picker and failure paths are wired in both player routes`() {
        val online = source("app/src/main/java/com/cineflow/app/ui/player/PlayerPlaceholderScreen.kt")
        val local = source("app/src/main/java/com/cineflow/app/ui/player/LocalPlayerScreen.kt")
        val picker = source("app/src/main/java/com/cineflow/app/ui/player/SubtitlePicker.kt")

        assertTrue(picker.contains("ActivityResultContracts.OpenDocument()"))
        assertTrue(picker.contains("FLAG_GRANT_READ_URI_PERMISSION"))
        assertTrue(picker.contains("SubtitlePickResult.Cancelled"))
        assertTrue(picker.contains("R.string.subtitle_upload_unsupported"))
        assertTrue(picker.contains("R.string.subtitle_upload_unreadable"))
        assertTrue(picker.contains("SubtitlePickResult.Failed"))
        assertTrue(online.contains("subtitlePicker.launch("))
        assertTrue(local.contains("subtitlePicker.launch("))
        assertTrue(local.contains("controller.updateUploadedSubtitle("))
        assertTrue(online.contains("SubtitlePickResult.Cancelled -> Unit"))
    }

    @Test
    fun `upload entry is added without changing existing selection wiring`() {
        val online = source("app/src/main/java/com/cineflow/app/ui/player/PlayerPlaceholderScreen.kt")

        assertTrue(online.contains("text = { Text(\"Off\") }"))
        assertTrue(online.contains("onSelectSubtitle(null)"))
        assertTrue(online.contains("subtitleTracks.forEach { track ->"))
        assertTrue(online.contains("if (selectedSubtitleKey == track.dedupeKey) {"))
        assertTrue(online.contains("onSelectSubtitle(track.dedupeKey)"))
        assertTrue(online.contains("R.string.subtitle_menu_upload"))
        assertTrue(online.contains("Icons.Filled.Upload"))
        assertTrue(online.contains("onUploadSubtitles()"))
    }

    @Test
    fun `online subtitle rebuild preserves playback position`() {
        val controller = source("app/src/main/java/com/cineflow/app/playback/player/RoutePlaybackController.kt")

        assertTrue(controller.contains("resumePositionMs = exo.currentPosition.coerceAtLeast(0L)"))
        assertTrue(controller.contains("exo.seekTo(resumePositionMs)"))
    }

    @Test
    fun `picker does not log document uris or subtitle contents`() {
        val picker = source("app/src/main/java/com/cineflow/app/ui/player/SubtitlePicker.kt")

        assertTrue(!picker.contains("Log."))
        assertTrue(!picker.contains("println("))
        assertTrue(!picker.contains("readText()"))
        assertTrue(!picker.contains("readBytes()"))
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
