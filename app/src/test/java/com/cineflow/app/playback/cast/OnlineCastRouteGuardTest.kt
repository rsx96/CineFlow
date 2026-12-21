package com.cineflow.app.playback.cast

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OnlineCastRouteGuardTest {

    @Test
    fun `local player screen does not reference online cast handoff`() {
        val root = locateRepoRoot()
        val localPlayer = root.resolve("app/src/main/java/com/cineflow/app/ui/player/LocalPlayerScreen.kt").readText()
        assertFalse(localPlayer.contains("OnlineCastHandoffCoordinator"))
        assertFalse(localPlayer.contains("WvcCastIntentFactory"))
        assertFalse(localPlayer.contains("cast_disclosure_title"))
    }

    @Test
    fun `online player screen contains cast handoff wiring`() {
        val root = locateRepoRoot()
        val onlinePlayer = root.resolve("app/src/main/java/com/cineflow/app/ui/player/PlayerPlaceholderScreen.kt").readText()
        assertTrue(onlinePlayer.contains("OnlineCastHandoffCoordinator"))
        assertTrue(onlinePlayer.contains("castState"))
    }

    @Test
    fun `online player screen gates cast to primed source and avoids confirm relaunch`() {
        val root = locateRepoRoot()
        val onlinePlayer = root.resolve("app/src/main/java/com/cineflow/app/ui/player/PlayerPlaceholderScreen.kt").readText()
        assertTrue(onlinePlayer.contains("castSourceReady"))
        assertTrue(onlinePlayer.contains("invalidatePrimedSourceForPlaybackChange"))
        assertTrue(onlinePlayer.contains("if (castResolveJob?.isActive == true) return@CastHandoffDialogs"))
        // D3 regression: do not cancel+replace active confirmation.
        assertFalse(onlinePlayer.contains("onConfirmDisclosure = {\n            val title = playbackRequestTitle(request)\n            castResolveJob?.cancel()"))
    }

    private fun locateRepoRoot(): File {
        var dir = File(System.getProperty("user.dir") ?: ".")
        repeat(6) {
            if (dir.resolve("app/src/main/java/com/cineflow/app/ui/player/LocalPlayerScreen.kt").exists()) return dir
            dir = dir.parentFile ?: return dir
        }
        return File(System.getProperty("user.dir") ?: ".")
    }
}
