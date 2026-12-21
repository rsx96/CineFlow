package com.cineflow.app.playback.player

import android.content.Context
import androidx.annotation.OptIn
import androidx.core.net.toUri
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.source.MediaSource
import java.io.File
import java.net.URI

enum class LocalPlaybackFormat { MP4, TS }

enum class LocalSourceError { MISSING_FILE, NOT_A_FILE, UNREADABLE, UNSUPPORTED_FORMAT }

sealed interface LocalSourceResult {
    data class Ready(
        val file: File,
        val format: LocalPlaybackFormat,
        val uri: URI,
    ) : LocalSourceResult

    data class Rejected(val reason: LocalSourceError) : LocalSourceResult
}

/** Validation and progressive source construction for app-private completed downloads. */
interface LocalSourceProvider {
    fun prepare(file: File?): LocalSourceResult
    fun create(ready: LocalSourceResult.Ready): MediaSource

    /** Sideloaded subtitle variant; default keeps existing implementers unchanged. */
    fun create(
        ready: LocalSourceResult.Ready,
        subtitleConfigurations: List<MediaItem.SubtitleConfiguration>,
    ): MediaSource = create(ready)
}

/** Safe, path-free messages for local source failures. */
internal fun safeLocalSourceMessage(reason: LocalSourceError): String = when (reason) {
    LocalSourceError.MISSING_FILE -> "This download is no longer available on this device."
    LocalSourceError.NOT_A_FILE -> "This download cannot be opened."
    LocalSourceError.UNREADABLE -> "This download could not be read."
    LocalSourceError.UNSUPPORTED_FORMAT -> "This file type cannot be played here."
}

/** Pure validation seam; no Media3, Context, headers, capture, or HLS logic. */
object LocalMediaSourceValidator {
    fun prepare(file: File?): LocalSourceResult {
        if (file == null || !file.exists()) return LocalSourceResult.Rejected(LocalSourceError.MISSING_FILE)
        if (!file.isFile) return LocalSourceResult.Rejected(LocalSourceError.NOT_A_FILE)
        if (!file.canRead()) return LocalSourceResult.Rejected(LocalSourceError.UNREADABLE)
        val format = when (file.extension.lowercase()) {
            "mp4" -> LocalPlaybackFormat.MP4
            "ts" -> LocalPlaybackFormat.TS
            else -> return LocalSourceResult.Rejected(LocalSourceError.UNSUPPORTED_FORMAT)
        }
        return LocalSourceResult.Ready(file, format, file.toURI())
    }
}

/**
 * Production provider: DefaultMediaSourceFactory with default data source only.
 * No VidCore Referer, User-Agent, cookies, HLS factory, or network source resolution is involved.
 */
class LocalMediaSourceProvider(
    private val appContext: Context,
) : LocalSourceProvider {

    override fun prepare(file: File?): LocalSourceResult = LocalMediaSourceValidator.prepare(file)

    @OptIn(UnstableApi::class)
    override fun create(ready: LocalSourceResult.Ready): MediaSource = create(ready, emptyList())

    @OptIn(UnstableApi::class)
    override fun create(
        ready: LocalSourceResult.Ready,
        subtitleConfigurations: List<MediaItem.SubtitleConfiguration>,
    ): MediaSource {
        val builder = MediaItem.Builder().setUri(ready.uri.toString().toUri())
        if (subtitleConfigurations.isNotEmpty()) {
            builder.setSubtitleConfigurations(subtitleConfigurations)
        }
        return DefaultMediaSourceFactory(appContext.applicationContext).createMediaSource(builder.build())
    }
}
