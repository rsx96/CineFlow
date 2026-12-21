package com.cineflow.app.ui.navigation

/** Separate local-download playback route; never carries a captured/streaming source URI. */
data class LocalPlaybackRoute(val recordId: String)

fun openLocalPlayer(recordId: String): LocalPlaybackRoute? =
    if (recordId.isBlank()) null else LocalPlaybackRoute(recordId)

/** Back from local playback always returns to the Downloads destination. */
fun backFromLocalPlayer(current: LocalPlaybackRoute?): LocalPlaybackRoute? = null
