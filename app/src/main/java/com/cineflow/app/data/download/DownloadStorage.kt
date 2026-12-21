package com.cineflow.app.data.download

import android.content.Context
import android.content.SharedPreferences
import java.io.IOException

/** Narrow raw-storage seam for the download catalog, mirroring the Watchlist storage convention. */
interface DownloadStorage {
    fun readRaw(): String?
    fun writeRaw(json: String)

    /** Null until the one-time legacy recovery has completed successfully. */
    fun readMarker(): String?

    /** Commits catalogue records and the recovery marker in one atomic Editor.commit(). */
    suspend fun commitWithMarker(json: String, markerValue: String)
}

object DownloadStorageContract {
    const val PREFERENCES_NAME: String = "com.cineflow.app.downloads"
    const val ITEMS_KEY: String = "com.cineflow.app.downloads.items.v1"
    const val MIGRATION_KEY: String = "com.cineflow.app.downloads.legacy_recovery.v1"
    const val MIGRATION_MARKER_VALUE: String = "done"
}

/** SharedPreferences-backed store. Writes only [DownloadStorageContract.ITEMS_KEY]. */
class SharedPreferencesDownloadStorage(
    private val preferences: SharedPreferences,
) : DownloadStorage {

    constructor(context: Context) : this(
        context.applicationContext.getSharedPreferences(
            DownloadStorageContract.PREFERENCES_NAME,
            Context.MODE_PRIVATE,
        ),
    )

    override fun readRaw(): String? = preferences.getString(DownloadStorageContract.ITEMS_KEY, null)

    override fun writeRaw(json: String) {
        val committed = preferences.edit()
            .putString(DownloadStorageContract.ITEMS_KEY, json)
            .commit()
        if (!committed) throw IOException("Failed to persist the download catalog")
    }

    override fun readMarker(): String? =
        preferences.getString(DownloadStorageContract.MIGRATION_KEY, null)

    override suspend fun commitWithMarker(json: String, markerValue: String) {
        val committed = preferences.edit()
            .putString(DownloadStorageContract.ITEMS_KEY, json)
            .putString(DownloadStorageContract.MIGRATION_KEY, markerValue)
            .commit()
        if (!committed) throw IOException("Failed to persist the recovered download catalog")
    }
}
