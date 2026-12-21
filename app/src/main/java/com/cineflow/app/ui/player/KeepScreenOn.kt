package com.cineflow.app.ui.player

import android.app.Activity
import android.view.WindowManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext

/**
 * Keeps the screen on only while [isPlaying] is true, using the window-level
 * FLAG_KEEP_SCREEN_ON flag. The flag is cleared on every non-playing state and
 * when this composable leaves composition, so it never outlives the player.
 *
 * No partial wake lock or permission is used; the flag is scoped to this window.
 */
@Composable
fun KeepScreenOnWhilePlaying(isPlaying: Boolean) {
    val context = LocalContext.current
    val window = remember(context) { context.findActivity()?.window }
    // Capture the flag's pre-existing state once, before any mutation, so cleanup restores
    // the original condition instead of blindly clearing a flag that was already set.
    val originallyHadFlag = remember(window) {
        window?.attributes?.flags?.and(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) != 0
    }

    DisposableEffect(window, isPlaying) {
        if (window != null && !originallyHadFlag) {
            if (isPlaying) {
                window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            } else {
                window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            }
        }
        onDispose {
            if (window != null && !originallyHadFlag) {
                window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            }
        }
    }
}
