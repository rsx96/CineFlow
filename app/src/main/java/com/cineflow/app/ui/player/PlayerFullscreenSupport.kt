package com.cineflow.app.ui.player

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat

/** Shared immersive/system-bar handling for both player routes. Behavior is unchanged from online. */
internal fun setImmersiveMode(activity: Activity, view: android.view.View, fullscreen: Boolean) {
    WindowCompat.setDecorFitsSystemWindows(activity.window, !fullscreen)
    val controller = WindowInsetsControllerCompat(activity.window, view)
    if (fullscreen) {
        controller.hide(WindowInsetsCompat.Type.systemBars())
        controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
    } else {
        controller.show(WindowInsetsCompat.Type.systemBars())
    }
}

internal tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
