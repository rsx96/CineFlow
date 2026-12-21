package com.cineflow.app.ui.player

import com.cineflow.app.playback.player.PlaybackUiState
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Focused JVM tests for the video-surface tap-toggle rule. The toggle itself is Compose state,
 * but the decision of when a visible overlay may be hidden is a pure, testable function.
 */
class PlayerTapToggleTest {

    @Test
    fun `surface tap hides visible controls only while playing`() {
        assertTrue(hideControlsOnSurfaceTap(true, PlaybackUiState.Playing))
        assertFalse(hideControlsOnSurfaceTap(false, PlaybackUiState.Playing))
    }

    @Test
    fun `surface tap never hides controls in states where auto-hide is disabled`() {
        assertFalse(hideControlsOnSurfaceTap(true, PlaybackUiState.Paused))
        assertFalse(hideControlsOnSurfaceTap(true, PlaybackUiState.Buffering))
        assertFalse(hideControlsOnSurfaceTap(true, PlaybackUiState.Ready))
        assertFalse(hideControlsOnSurfaceTap(true, PlaybackUiState.Ended))
        assertFalse(hideControlsOnSurfaceTap(true, PlaybackUiState.ResolvingSource))
        assertFalse(hideControlsOnSurfaceTap(true, PlaybackUiState.Preparing))
        assertFalse(hideControlsOnSurfaceTap(true, PlaybackUiState.Cancelled))
        assertFalse(hideControlsOnSurfaceTap(true, PlaybackUiState.ResolutionFailed("error")))
        assertFalse(hideControlsOnSurfaceTap(true, PlaybackUiState.PlaybackFailed("error")))
    }

    @Test
    fun `hidden controls are never hidden again by a surface tap`() {
        assertFalse(hideControlsOnSurfaceTap(false, PlaybackUiState.Playing))
        assertFalse(hideControlsOnSurfaceTap(false, PlaybackUiState.Paused))
    }
}
