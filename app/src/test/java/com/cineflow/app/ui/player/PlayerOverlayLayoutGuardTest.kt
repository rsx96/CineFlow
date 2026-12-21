package com.cineflow.app.ui.player

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Source-level layout guards for the shared player overlay.
 *
 * Pixel-bound Compose UI assertions are not available in this module's current JVM unit-test setup
 * (no Robolectric/compose-ui-test unit dependency). These guards lock the D6.8-A contract:
 * one direct [Cast, Parameters, Fullscreen] utility row, with Subtitles/Quality moved into the
 * compact Parameters popup.
 */
class PlayerOverlayLayoutGuardTest {

    @Test
    fun `utility actions render cast parameters and fullscreen in order in both orientations`() {
        val source = playerOverlaySource().replace("\r\n", "\n")

        val utilityRowIndex = source.indexOf("fun UtilityActionsRow(")
        assertTrue("shared utility actions row missing", utilityRowIndex >= 0)
        val utilityRowSection = source.substring(utilityRowIndex)

        val castIndex = utilityRowSection.indexOf("CastAction()")
        val parametersIndex = utilityRowSection.indexOf("if (showParametersControl) {\n                ParametersAction()")
        val fullscreenIndex = utilityRowSection.indexOf("if (showFullscreenControl) {\n                FullscreenAction()")

        assertTrue("Cast action missing from shared row", castIndex >= 0)
        assertTrue("Parameters action missing from shared row", parametersIndex >= 0)
        assertTrue("Fullscreen action missing from shared row", fullscreenIndex >= 0)
        assertTrue("Cast must precede Parameters", castIndex < parametersIndex)
        assertTrue("Parameters must precede Fullscreen", parametersIndex < fullscreenIndex)

        val portraitMarker = "if (!isLandscape) {\n            UtilityActionsRow("
        assertTrue("portrait must use the shared utility row", source.contains(portraitMarker))

        val landscapeMarker = "// Zone 4: right-aligned utility actions — Cast, Parameters, Fullscreen."
        assertTrue("landscape utility row marker missing", source.contains(landscapeMarker))
        assertTrue(
            "landscape must use the shared utility row",
            Regex("""if \(isLandscape\) \{\s*// Zone 4:[\s\S]*?UtilityActionsRow\(""")
                .containsMatchIn(source),
        )
    }

    @Test
    fun `cast is no longer duplicated in the top bar`() {
        val source = playerOverlaySource().replace("\r\n", "\n")
        val topBarIndex = source.indexOf("// ---- Zone 1: top bar")
        val utilityMarkerIndex = source.indexOf("// Utility actions stay grouped")
        assertTrue(topBarIndex >= 0)
        assertTrue(utilityMarkerIndex > topBarIndex)

        val topBarSection = source.substring(topBarIndex, utilityMarkerIndex)
        assertFalse("landscape top-bar Cast action must be removed", topBarSection.contains("CastAction()"))
    }

    @Test
    fun `cast parameters and fullscreen each have one reusable definition`() {
        val source = playerOverlaySource()

        assertEquals("CastAction should be defined once", 1, Regex("""fun CastAction\(\)""").findAll(source).count())
        assertEquals(
            "ParametersAction should be defined once",
            1,
            Regex("""fun ParametersAction\(\)""").findAll(source).count(),
        )
        assertEquals(
            "FullscreenAction should be defined once",
            1,
            Regex("""fun FullscreenAction\(\)""").findAll(source).count(),
        )
        assertEquals(
            "Cast contentDescription should be defined once",
            1,
            Regex("""contentDescription = stringResource\(R\.string\.player_control_cast\)""")
                .findAll(source).count(),
        )
        assertEquals(
            "Parameters contentDescription should be defined once",
            1,
            Regex("""contentDescription = stringResource\(R\.string\.player_control_parameters\)""")
                .findAll(source).count(),
        )
    }

    @Test
    fun `cast keeps accessibility and handoff gating semantics`() {
        val source = playerOverlaySource()
        val castSection = sectionBetween(source, "fun CastAction()", "fun FullscreenAction()")

        assertTrue(castSection.contains("onClick = onCast,"))
        assertTrue(castSection.contains("enabled = castSourceReady &&"))
        assertTrue(castSection.contains("castState !is OnlineCastHandoffState.Resolving &&"))
        assertTrue(castSection.contains("castState !is OnlineCastHandoffState.Launching,"))
        assertTrue(castSection.contains("contentDescription = stringResource(R.string.player_control_cast)"))
        assertTrue(castSection.contains("sizeIn(minWidth = 48.dp, minHeight = 48.dp)"))
    }

    @Test
    fun `parameters popup contains subtitles and quality gated by their existing availability`() {
        val source = playerOverlaySource()
        val parametersSection = sectionBetween(source, "fun ParametersAction()", "fun UtilityActionsRow(")

        assertTrue(parametersSection.contains("expanded = parametersMenuExpanded"))
        assertTrue(parametersSection.contains("onDismissRequest = { parametersMenuExpanded = false }"))
        assertTrue(parametersSection.contains("R.string.player_control_subtitles"))
        assertTrue(parametersSection.contains("R.string.player_control_quality_label"))
        assertTrue(parametersSection.contains("enabled = subtitleTracks.isNotEmpty()"))
        assertTrue(parametersSection.contains("enabled = showQualityControl && qualityState.isAvailable"))
        assertTrue(parametersSection.contains("subtitleMenuExpanded = true"))
        assertTrue(parametersSection.contains("onOpenQuality()"))
        assertTrue(parametersSection.contains("qualityMenuExpanded = true"))
        assertTrue(parametersSection.contains("sizeIn(minWidth = 48.dp, minHeight = 48.dp)"))
    }

    @Test
    fun `parameters control is hidden when neither subtitles nor quality apply`() {
        val source = playerOverlaySource().replace("\r\n", "\n")

        assertTrue(
            source.contains(
                "val showParametersControl = subtitleTracks.isNotEmpty() || showQualityControl",
            ),
        )
        assertTrue(source.contains("if (showParametersControl) {\n                ParametersAction()"))
    }

    @Test
    fun `top-level subtitle and wide quality controls are removed`() {
        val source = playerOverlaySource()

        assertFalse("standalone subtitle icon must be removed", source.contains("ClosedCaption"))
        assertFalse(
            "wide top-level quality button label must be removed",
            source.contains("text = \"Quality: \$activeQualityLabel\""),
        )
        assertEquals(
            "quality options menu must be defined exactly once",
            1,
            Regex("""qualityState\.options\.forEach""").findAll(source).count(),
        )
        assertEquals(
            "Auto quality entry must be defined exactly once",
            1,
            Regex("""text = \{ Text\("Auto"\) \}""").findAll(source).count(),
        )
    }

    @Test
    fun `quality menu preserves auto plus options and existing selection callback`() {
        val source = playerOverlaySource()
        val qualitySection = sectionBetween(source, "fun QualityMenu()", "fun ParametersAction()")

        assertTrue(qualitySection.contains("DropdownMenu("))
        assertTrue(qualitySection.contains("expanded = qualityMenuExpanded"))
        assertTrue(qualitySection.contains("text = { Text(\"Auto\") }"))
        assertTrue(qualitySection.contains("qualityState.options.forEach"))
        assertTrue(qualitySection.contains("if (onSelectQuality(null)) qualityMenuExpanded = false"))
        assertTrue(qualitySection.contains("if (onSelectQuality(option.key)) qualityMenuExpanded = false"))
        assertTrue(qualitySection.contains("Icons.Filled.Check"))
    }

    @Test
    fun `back closes the parameters and quality popups before leaving the route`() {
        val source = playerOverlaySource()

        assertTrue(source.contains("BackHandler(enabled = parametersMenuExpanded || subtitleMenuExpanded || qualityMenuExpanded)"))
        val backSection = sectionBetween(
            source,
            "BackHandler(enabled = parametersMenuExpanded || subtitleMenuExpanded || qualityMenuExpanded)",
            "fun CastAction()",
        )
        assertTrue(backSection.contains("parametersMenuExpanded = false"))
        assertTrue(backSection.contains("subtitleMenuExpanded = false"))
        assertTrue(backSection.contains("qualityMenuExpanded = false"))
    }

    @Test
    fun `opening parameters marks interaction for the auto-hide timer`() {
        val source = playerOverlaySource()

        assertTrue(source.contains("onOpenParameters: () -> Unit = {}"))
        assertTrue(source.contains("onOpenParameters = { markInteraction() }"))
        assertTrue(source.contains("onOpenParameters()"))
    }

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
