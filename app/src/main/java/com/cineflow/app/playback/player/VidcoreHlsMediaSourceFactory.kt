package com.cineflow.app.playback.player

import android.content.Context
import androidx.annotation.OptIn
import androidx.core.net.toUri
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.source.MediaSource
import com.cineflow.app.playback.subtitle.ConfirmedSubtitleTrack

internal interface HlsMediaSourceProvider {
    fun createMediaSource(
        resolvedHlsUri: String,
        subtitleTracks: List<ConfirmedSubtitleTrack> = emptyList(),
    ): MediaSource

    /**
     * Creates a source with the session's manual offset applied to the selected subtitle
     * configuration, in microseconds. Implementations that do not support offsets keep the
     * default behaviour, which ignores the two extra arguments.
     */
    fun createMediaSource(
        resolvedHlsUri: String,
        subtitleTracks: List<ConfirmedSubtitleTrack>,
        selectedSubtitleKey: String?,
        subtitleOffsetUs: Long,
    ): MediaSource = createMediaSource(resolvedHlsUri, subtitleTracks)
}

/**
 * Creates HLS media sources for resolved VidCore playback using a dedicated HTTP data source.
 *
 * Every confirmed external subtitle track is attached through Media3's normal subtitle
 * configuration path. Subtitle resources are fetched and parsed by Media3 unchanged.
 */
@OptIn(UnstableApi::class)
internal class VidcoreHlsMediaSourceFactory(
    appContext: Context,
) : HlsMediaSourceProvider {
    private val hlsHttpDataSourceFactory = DefaultHttpDataSource.Factory()
        .setDefaultRequestProperties(VidcorePlaybackHeaders.requestProperties)
        .setAllowCrossProtocolRedirects(false)

    override fun createMediaSource(
        resolvedHlsUri: String,
        subtitleTracks: List<ConfirmedSubtitleTrack>,
    ): MediaSource = createMediaSource(resolvedHlsUri, subtitleTracks, null, 0L)

    override fun createMediaSource(
        resolvedHlsUri: String,
        subtitleTracks: List<ConfirmedSubtitleTrack>,
        selectedSubtitleKey: String?,
        subtitleOffsetUs: Long,
    ): MediaSource {
        return DefaultMediaSourceFactory(hlsHttpDataSourceFactory)
            .createMediaSource(
                buildMediaItem(resolvedHlsUri, subtitleTracks, selectedSubtitleKey, subtitleOffsetUs),
            )
    }

    internal companion object {
        /**
         * Plain configuration spec for a discovered external subtitle track. Kept free of Android
         * types so MIME/language/label wiring is unit-testable on the JVM.
         */
        internal data class SubtitleConfigSpec(
            val id: String,
            val url: String,
            val mimeType: String,
            val language: String,
            val label: String,
        )

        /**
         * Every confirmed track carries its own source URI and MIME. Wyzie SRT tracks keep the
         * previously verified `APPLICATION_SUBRIP` value; uploaded tracks carry SRT or WebVTT.
         * No local download/parse/format guessing is performed here.
         *
         * The [SubtitleConfigSpec.id] is the stable dedupe key used for exact subtitle selection.
         */
        internal fun buildSubtitleConfigSpecs(
            subtitleTracks: List<ConfirmedSubtitleTrack>,
        ): List<SubtitleConfigSpec> = subtitleTracks.map { track ->
            SubtitleConfigSpec(
                id = track.dedupeKey,
                url = track.url,
                mimeType = track.mimeType,
                language = track.languageTag,
                label = track.displayLabel,
            )
        }

        /**
         * Builds the Media3 subtitle configuration for one confirmed track.
         *
         * The configuration keeps the original discovered URL, language, label, and stable id.
         */
        @OptIn(UnstableApi::class)
        internal fun buildSubtitleConfiguration(
            track: ConfirmedSubtitleTrack,
            timeOffsetUs: Long = 0L,
        ): MediaItem.SubtitleConfiguration {
            val spec = SubtitleConfigSpec(
                id = track.dedupeKey,
                url = track.url,
                mimeType = track.mimeType,
                language = track.languageTag,
                label = track.displayLabel,
            )
            return MediaItem.SubtitleConfiguration.Builder(spec.url.toUri())
                .setId(spec.id)
                .setMimeType(spec.mimeType)
                .setLanguage(spec.language)
                .setLabel(spec.label)
                .setTimeOffsetUs(timeOffsetUs)
                .build()
        }

        internal fun buildMediaItem(
            resolvedHlsUri: String,
            subtitleTracks: List<ConfirmedSubtitleTrack> = emptyList(),
            selectedSubtitleKey: String? = null,
            subtitleOffsetUs: Long = 0L,
        ): MediaItem {
            val builder = MediaItem.Builder()
                .setUri(resolvedHlsUri)
                .setMimeType(MimeTypes.APPLICATION_M3U8)

            val configs = subtitleTracks.map { track ->
                buildSubtitleConfiguration(
                    track,
                    if (selectedSubtitleKey != null && track.dedupeKey == selectedSubtitleKey) {
                        subtitleOffsetUs
                    } else {
                        0L
                    },
                )
            }
            if (configs.isNotEmpty()) {
                builder.setSubtitleConfigurations(configs)
            }
            return builder.build()
        }
    }
}
