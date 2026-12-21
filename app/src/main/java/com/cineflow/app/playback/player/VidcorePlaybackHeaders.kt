package com.cineflow.app.playback.player

/**
 * Reference playback request headers for VidCore HLS delivery (M1.7.5.0/M1.7.5.2).
 *
 * Applied only to the dedicated playback HTTP data source used for the resolved HLS media source.
 * Never applied to TMDB/image/WebView requests and never logged or exposed.
 */
internal object VidcorePlaybackHeaders {
    const val REFERER: String = "https://vidcore.io/"
    const val USER_AGENT: String =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 Chrome/120 Safari/537.36"

    val requestProperties: Map<String, String> = mapOf(
        "Referer" to REFERER,
        "User-Agent" to USER_AGENT,
    )
}
