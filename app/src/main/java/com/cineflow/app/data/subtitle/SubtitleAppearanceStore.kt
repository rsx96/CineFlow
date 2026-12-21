package com.cineflow.app.data.subtitle

import android.content.Context
import com.cineflow.app.playback.subtitle.SubtitleAppearance
import com.cineflow.app.playback.subtitle.SubtitleAppearanceCodec

/** Small dedicated store for subtitle appearance only; never holds URLs, URIs, tokens or text. */
internal interface SubtitleAppearanceStore {
    fun load(): SubtitleAppearance
    fun save(appearance: SubtitleAppearance)
}

internal class SharedPreferencesSubtitleAppearanceStore(
    context: Context,
) : SubtitleAppearanceStore {
    private val preferences = context.applicationContext.getSharedPreferences(
        PREFERENCES_NAME,
        Context.MODE_PRIVATE,
    )

    override fun load(): SubtitleAppearance = SubtitleAppearanceCodec.fromMap(preferences.all)

    override fun save(appearance: SubtitleAppearance) {
        val editor = preferences.edit()
        SubtitleAppearanceCodec.toMap(appearance).forEach { (key, value) ->
            editor.putLong(key, value)
        }
        editor.apply()
    }

    private companion object {
        const val PREFERENCES_NAME: String = "com.cineflow.app.subtitle.appearance"
    }
}
