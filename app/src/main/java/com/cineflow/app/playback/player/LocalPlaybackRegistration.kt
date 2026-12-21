package com.cineflow.app.playback.player

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * App-scoped registration of the one local download whose file is currently open in the player.
 *
 * The registration is owned by the local-player route and released from its `DisposableEffect`
 * on disposal, including navigation away and exceptional composition cleanup. It records only a
 * repository identity (the download `id`), never a path or URI.
 */
class LocalPlaybackRegistration {

    private val _activeId = MutableStateFlow<String?>(null)
    val activeId: StateFlow<String?> = _activeId.asStateFlow()

    fun register(id: String) {
        _activeId.value = id
    }

    fun release(id: String) {
        if (_activeId.value == id) _activeId.value = null
    }

    fun isActive(id: String): Boolean = _activeId.value == id
}
