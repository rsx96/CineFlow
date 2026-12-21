package com.cineflow.app.ui.player

import android.view.View
import android.webkit.WebView
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.cineflow.app.playback.source.PlaybackSourceResolutionResult
import com.cineflow.app.playback.source.VidcoreWebViewCaptureSession
import com.cineflow.app.playback.subtitle.ConfirmedSubtitleTrack
import java.net.URI

/**
 * Production attached-but-invisible WebView host for a single active VidCore capture/discovery run.
 *
 * The WebView remains in-tree (1dp, alpha 0, non-interactable) so it is actually attached and can
 * complete normal loads. Master capture starts exactly once per [runToken] after readiness is observed.
 * On master [PlaybackSourceResolutionResult.Resolved], [onResult] is delivered once immediately while the
 * session/WebView stay alive for continued subtitle discovery until host disposal/route end.
 */
@Composable
internal fun AttachedVidcoreCaptureHost(
    pageUri: URI?,
    runToken: Int,
    onResult: (PlaybackSourceResolutionResult) -> Unit,
    onSubtitlesUpdated: (List<ConfirmedSubtitleTrack>) -> Unit = {},
) {
    val currentOnResult by rememberUpdatedState(onResult)
    val currentOnSubtitles by rememberUpdatedState(onSubtitlesUpdated)
    var webViewState by remember { mutableStateOf<WebView?>(null) }
    var attached by remember { mutableStateOf(false) }
    var hasParent by remember { mutableStateOf(false) }
    var hasSize by remember { mutableStateOf(false) }

    var startAttemptedForToken by remember(runToken) { mutableStateOf(false) }
    var resultReportedForToken by remember(runToken) { mutableStateOf(false) }

    fun reportOnce(result: PlaybackSourceResolutionResult) {
        if (resultReportedForToken) return
        resultReportedForToken = true
        currentOnResult(result)
    }

    val session = remember(runToken, pageUri) {
        if (runToken <= 0 || pageUri == null) {
            null
        } else {
            startAttemptedForToken = false
            resultReportedForToken = false
            VidcoreWebViewCaptureSession(
                pageUri = pageUri,
                onResult = { reportOnce(it) },
                onSubtitlesUpdated = { currentOnSubtitles(it) },
            )
        }
    }

    // Attach the session once the hosted WebView exists; stop session/discovery on disposal.
    LaunchedEffect(session, webViewState) {
        val view = webViewState
        if (session != null && view != null) {
            session.attach(view)
        }
    }
    DisposableEffect(session, runToken, pageUri) {
        onDispose {
            session?.stop()
        }
    }

    fun ready(): Boolean = attached && hasParent && hasSize

    fun tryStartIfReady(view: WebView?, activeSession: VidcoreWebViewCaptureSession?) {
        if (activeSession == null || view == null) return
        if (runToken <= 0 || startAttemptedForToken) return
        if (!ready()) return
        if (!view.isAttachedToWindow || view.width <= 0 || view.height <= 0 || view.parent == null) return
        startAttemptedForToken = true
        activeSession.startNavigation()
    }

    LaunchedEffect(session, runToken, webViewState, attached, hasParent, hasSize) {
        tryStartIfReady(webViewState, session)
    }

    // Destroy the WebView when the host leaves composition (route/session scope).
    DisposableEffect(webViewState) {
        val view = webViewState
        onDispose {
            try { view?.stopLoading() } catch (_: Throwable) {}
            try { view?.loadUrl("about:blank") } catch (_: Throwable) {}
            try { view?.destroy() } catch (_: Throwable) {}
        }
    }

    if (runToken <= 0 || pageUri == null) {
        return
    }

    AndroidView(
        modifier = Modifier
            .size(1.dp)
            .alpha(0f),
        factory = { context ->
            WebView(context).apply {
                layoutParams = android.view.ViewGroup.LayoutParams(1, 1)
                visibility = View.VISIBLE
                isClickable = false
                isFocusable = false
                isFocusableInTouchMode = false
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                alpha = 0f

                addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
                    override fun onViewAttachedToWindow(v: View) {
                        attached = v.isAttachedToWindow
                        hasParent = v.parent != null
                        hasSize = v.width > 0 && v.height > 0
                    }

                    override fun onViewDetachedFromWindow(v: View) {
                        attached = false
                        hasParent = v.parent != null
                    }
                })
                addOnLayoutChangeListener { v, _, _, _, _, _, _, _, _ ->
                    hasSize = v.width > 0 && v.height > 0
                    hasParent = v.parent != null
                    attached = v.isAttachedToWindow
                }

                webViewState = this
                attached = isAttachedToWindow
                hasParent = parent != null
                hasSize = width > 0 && height > 0
            }
        },
        update = { view ->
            webViewState = view
            attached = view.isAttachedToWindow
            hasParent = view.parent != null
            hasSize = view.width > 0 && view.height > 0
        },
        onRelease = { view ->
            if (webViewState === view) {
                webViewState = null
            }
        },
    )
}