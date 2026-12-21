package com.cineflow.app.debug.experiment

import android.content.Intent
import android.os.Bundle
import android.net.Uri
import com.cineflow.app.playback.player.VidcorePlaybackHeaders
import java.net.URI

/**
 * Debug-only intent factory for the WVC experiment. Pure construction, no logging, no persistence.
 * The returned Intent contains sensitive URL/header data; callers must not log or persist it.
 */
internal object DebugWvcIntentFactory {
    const val WVC_PACKAGE: String = "com.instantbits.cast.webvideo"
    const val MIME_VIDEO: String = "video/*"
    const val EXTRA_HTTP_HEADERS: String = "android.media.intent.extra.HTTP_HEADERS"

    internal data class IntentSpec(
        val action: String,
        val packageName: String,
        val mimeType: String,
        val uriString: String,
        val headers: Map<String, String>,
    )

    internal fun buildSpec(resolvedUri: URI): IntentSpec = IntentSpec(
        action = Intent.ACTION_VIEW,
        packageName = WVC_PACKAGE,
        mimeType = MIME_VIDEO,
        uriString = resolvedUri.toString(),
        headers = VidcorePlaybackHeaders.requestProperties,
    )

    fun buildIntent(resolvedUri: URI): Intent {
        val spec = buildSpec(resolvedUri)
        val headers = Bundle().apply {
            spec.headers.forEach { (name, value) -> putString(name, value) }
        }
        return Intent(spec.action).apply {
            setPackage(spec.packageName)
            val parsedUri = runCatching { Uri.parse(spec.uriString) }.getOrNull()
            if (parsedUri != null) {
                setDataAndType(parsedUri, spec.mimeType)
            } else {
                // Fallback for local JVM stubs; real Android returns a parsed Uri.
                setType(spec.mimeType)
            }
            putExtra(EXTRA_HTTP_HEADERS, headers)
            // Intentionally omitted: secure_uri, skip_page_load, cookies, extra headers.
        }
    }
}
