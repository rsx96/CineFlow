package com.cineflow.app.playback.cast

import android.content.Intent
import com.cineflow.app.playback.player.VidcorePlaybackHeaders
import java.net.URI

/**
 * Production WVC online-handoff intent factory.
 *
 * Pure construction only: no logging, no persistence, no UI, no WebView/ExoPlayer.
 * Returned Intent may contain sensitive resolved URL/headers; callers must not log or persist it.
 */
internal object WvcCastIntentFactory {
    const val WVC_PACKAGE: String = "com.instantbits.cast.webvideo"
    const val MIME_VIDEO: String = "video/*"
    const val EXTRA_TITLE: String = "title"
    const val EXTRA_HTTP_HEADERS: String = "android.media.intent.extra.HTTP_HEADERS"

    internal data class IntentSpec(
        val action: String,
        val packageName: String,
        val mimeType: String,
        val uriString: String,
        val title: String,
        val headers: Map<String, String>,
        val headerArray: Array<String>,
        val extraKeys: Set<String>,
    )

    internal fun buildSpec(resolvedUri: URI, title: String): IntentSpec = IntentSpec(
        action = Intent.ACTION_VIEW,
        packageName = WVC_PACKAGE,
        mimeType = MIME_VIDEO,
        uriString = resolvedUri.toString(),
        title = title,
        headers = VidcorePlaybackHeaders.requestProperties,
        headerArray = VidcorePlaybackHeaders.requestProperties
            .flatMap { (name, value) -> listOf(name, value) }
            .toTypedArray(),
        extraKeys = setOf(EXTRA_TITLE, EXTRA_HTTP_HEADERS),
    )

    fun buildIntent(resolvedUri: URI, title: String): Intent {
        val spec = buildSpec(resolvedUri, title)
        return Intent(spec.action).apply {
            setPackage(spec.packageName)
            val parsedUri = runCatching { android.net.Uri.parse(spec.uriString) }.getOrNull()
            if (parsedUri != null) {
                setDataAndType(parsedUri, spec.mimeType)
            } else {
                // Fallback for local JVM stubs; real Android returns a parsed Uri.
                setType(spec.mimeType)
            }
            putExtra(EXTRA_TITLE, spec.title)
            // WVC 6.2.0.1 reads this extra as alternating String[] name/value pairs, not a Bundle.
            putExtra(EXTRA_HTTP_HEADERS, spec.headerArray)
            // Intentionally omitted: secure_uri, skip_page_load, cookies, extra headers.
        }
    }
}
