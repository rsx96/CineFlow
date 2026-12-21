package com.cineflow.app.data.watchlist

/**
 * Narrowly scoped raw storage seam for the Watchlist.
 *
 * Encoding/decoding and all mutation logic live in [WatchlistRepository], so this interface can be
 * backed by SharedPreferences in production and by a tiny in-memory fake in unit tests without any
 * Android test dependency.
 */
interface WatchlistStorage {
    /** Returns the stored JSON array, or `null` when nothing has been saved yet. */
    fun readRaw(): String?

    /** Persists a complete JSON array. Implementations must not return before persistence ends. */
    fun writeRaw(json: String)
}
