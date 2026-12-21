package com.cineflow.app.ui.player

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Source-level guards for the D6.8-C compact subtitle selection menu.
 *
 * The module's JVM unit-test source set has no Compose UI/Robolectric runtime, so these tests lock
 * the menu structure, options, selection wiring and dismissal contract at the source level. This
 * mirrors the existing [PlayerOverlayLayoutGuardTest] approach while asserting real production
 * markers rather than mock behaviour.
 */
class SubtitleMenuLayoutGuardTest {

    @Test
    fun `full-screen subtitle dialog is replaced by a compact menu`() {
        val source = playerOverlaySource()

        assertFalse(
            "full-screen subtitle dialog must be removed",
            source.contains("fun SubtitleSelectionDialog("),
        )
        assertFalse(
            "AlertDialog-based subtitle picker must be removed",
            source.contains("title = { Text(text = \"Subtitles\") }"),
        )
        assertTrue("compact subtitle menu missing", source.contains("fun SubtitleMenu()"))
        assertEquals(
            "subtitle menu must be defined exactly once",
            1,
            Regex("""fun SubtitleMenu\(\)""").findAll(source).count(),
        )
    }

    @Test
    fun `subtitle menu matches the quality menu surface width and anchoring`() {
        val section = subtitleSection(playerOverlaySource())

        assertTrue(section.contains("DropdownMenu("))
        assertTrue(section.contains("expanded = subtitleMenuExpanded"))
        assertTrue(section.contains("onDismissRequest = { subtitleMenuExpanded = false }"))
        assertTrue(section.contains("widthIn(min = 220.dp, max = 320.dp)"))
    }

    @Test
    fun `off is offered and marked when no track is selected`() {
        val section = subtitleSection(playerOverlaySource())

        assertTrue("Off row missing", section.contains("text = { Text(\"Off\") }"))
        assertTrue(
            "Off must be check-marked only when no track is selected",
            section.contains("if (selectedSubtitleKey == null) {"),
        )
        assertTrue(section.contains("onSelectSubtitle(null)"))
        assertTrue(section.contains("Icons.Filled.Check"))
    }

    @Test
    fun `selected subtitle is visibly marked`() {
        val section = subtitleSection(playerOverlaySource())

        assertTrue(
            "selected track checkmark gate missing",
            section.contains("if (selectedSubtitleKey == track.dedupeKey) {"),
        )
        assertTrue(section.contains("onSelectSubtitle(track.dedupeKey)"))
    }

    @Test
    fun `confirmed tracks render labels with optional language metadata`() {
        val section = subtitleSection(playerOverlaySource())

        assertTrue(section.contains("subtitleTracks.forEach { track ->"))
        assertTrue(section.contains("Text(track.displayLabel)"))
        assertTrue(section.contains("track.languageTag"))
        assertTrue(
            "language tag must be suppressed when it duplicates the display label",
            section.contains("!track.languageTag.equals(track.displayLabel, ignoreCase = true)"),
        )
        assertTrue(section.contains("MaterialTheme.typography.bodySmall"))
        assertTrue(section.contains("MaterialTheme.colorScheme.onSurfaceVariant"))
    }

    @Test
    fun `subtitle selection callback is preserved`() {
        val source = playerOverlaySource()

        assertTrue(source.contains("onSelectSubtitle: (String?) -> Unit"))
        assertTrue(source.contains("onSelectSubtitle = { key ->"))
        assertTrue(source.contains("selectedSubtitleKey = key"))
        assertTrue(source.contains("playbackController?.selectSubtitle(key)"))
    }

    @Test
    fun `parameters subtitles row opens the compact menu instead of the dialog`() {
        val source = playerOverlaySource()
        val parametersSection = sectionBetween(source, "fun ParametersAction()", "fun UtilityActionsRow(")

        assertTrue(parametersSection.contains("subtitleMenuExpanded = true"))
        assertFalse(parametersSection.contains("onOpenSubtitles"))
    }

    @Test
    fun `back dismisses the subtitle menu before leaving the route`() {
        val source = playerOverlaySource()
        val backMarker =
            "BackHandler(enabled = parametersMenuExpanded || subtitleMenuExpanded || qualityMenuExpanded)"

        assertTrue(source.contains(backMarker))
        val backSection = sectionBetween(source, backMarker, "fun CastAction()")
        assertTrue(backSection.contains("subtitleMenuExpanded = false"))
    }

    @Test
    fun `long subtitle lists are height bounded for scrolling`() {
        val section = subtitleSection(playerOverlaySource())

        assertTrue(
            "subtitle menu must cap its height so long lists scroll instead of clipping",
            section.contains("heightIn(max = 320.dp)"),
        )
        assertTrue("subtitle menu must remain a scroll-capable DropdownMenu", section.contains("DropdownMenu("))
    }

    @Test
    fun `quality menu behavior is unchanged`() {
        val source = playerOverlaySource()
        val qualitySection = sectionBetween(source, "fun QualityMenu()", "fun SubtitleMenu()")

        assertTrue(qualitySection.contains("text = { Text(\"Auto\") }"))
        assertTrue(qualitySection.contains("qualityState.options.forEach"))
        assertTrue(qualitySection.contains("if (onSelectQuality(null)) qualityMenuExpanded = false"))
        assertTrue(qualitySection.contains("if (onSelectQuality(option.key)) qualityMenuExpanded = false"))
        assertTrue(qualitySection.contains("Icons.Filled.Check"))
    }

    private fun subtitleSection(source: String): String =
        sectionBetween(source, "fun SubtitleMenu()", "fun ParametersAction()")

    private fun sectionBetween(source: String, startMarker: String, endMarker: String): String {
        val start = source.indexOf(startMarker)
        assertTrue("start marker missing: $startMarker", start >= 0)
        val end = source.indexOf(endMarker, start + startMarker.length)
        assertTrue("end marker missing after $startMarker: $endMarker", end > start)
        return source.substring(start, end)
    }

    private fun playerOverlaySource(): String {
        val root = locateRepoRoot()
        return root.resolve("app/src/main/java/com/cineflow/app/ui/player/PlayerPlaceholderScreen.kt").readText()
    }

    private fun locateRepoRoot(): File {
        var dir = File(System.getProperty("user.dir") ?: ".")
        repeat(6) {
            if (dir.resolve("app/src/main/java/com/cineflow/app/ui/player/PlayerPlaceholderScreen.kt").exists()) return dir
            dir = dir.parentFile ?: return dir
        }
        return File(System.getProperty("user.dir") ?: ".")
    }
}
