package com.cineflow.app.data.watchlist

import android.content.Context
import android.content.SharedPreferences
import java.io.IOException

/**
 * SharedPreferences-backed [WatchlistStorage] using a single namespaced preference key.
 *
 * Writes use `commit()` (not `apply()`) on a background dispatcher owned by the repository, so a
 * write is never reported as successful before it has actually been persisted.
 */
class SharedPreferencesWatchlistStorage(
    private val preferences: SharedPreferences,
) : WatchlistStorage {

    constructor(context: Context) : this(
        context.applicationContext.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE),
    )

    override fun readRaw(): String? = preferences.getString(ITEMS_KEY, null)

    override fun writeRaw(json: String) {
        val committed = preferences.edit().putString(ITEMS_KEY, json).commit()
        if (!committed) throw IOException("Failed to persist the Watchlist")
    }

    companion object {
        const val PREFERENCES_NAME: String = "com.cineflow.app.watchlist"
        const val ITEMS_KEY: String = "com.cineflow.app.watchlist.items.v1"
    }
}
