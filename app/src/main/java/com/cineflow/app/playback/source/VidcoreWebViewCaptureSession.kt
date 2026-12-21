package com.cineflow.app.playback.source

import android.net.Uri
import android.net.http.SslError
import android.os.Handler
import android.os.Looper
import android.webkit.JavascriptInterface
import android.webkit.SslErrorHandler
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import com.cineflow.app.playback.subtitle.ConfirmedSubtitleTrack
import com.cineflow.app.playback.subtitle.SubtitleDiscoveryCollector
import com.cineflow.app.playback.subtitle.SubtitleDiscoveryScripts
import com.cineflow.app.playback.subtitle.SubtitleStructureExtractor
import java.net.URI
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * Production capture session for a single VidCore page load on an already-hosted, attached WebView.
 *
 * Preserves existing master HLS URL observation/selection/resolution behavior (passive request/JS URL
 * observation + [HlsCandidateEvaluator]) and immediate in-memory master handoff on first reliable
 * master evidence. Adds isolated, feature-gated early subtitle discovery (document-start observation
 * + origin-restricted web message delivery) that may continue after master resolution and is stopped
 * explicitly by [stop]/[cancel] when the route/session ends.
 *
 * Standard TLS validation remains in effect. Never logs, persists, or exposes observed/captured URLs
 * or sensitive request data.
 */
internal class VidcoreWebViewCaptureSession(
    private val pageUri: URI,
    private val onResult: (PlaybackSourceResolutionResult) -> Unit,
    private val onSubtitlesUpdated: ((List<ConfirmedSubtitleTrack>) -> Unit)? = null,
    private val timeoutMs: Long = DEFAULT_TIMEOUT_MS,
    private val graceAfterMasterCandidateMs: Long = DEFAULT_GRACE_MS, // retained for API compatibility
    @Suppress("UNUSED_PARAMETER") private val logTag: String = "CineFlowVidcoreCapture",
    private val mainHandler: Handler? = null,
    private val postToMain: ((() -> Unit) -> Unit)? = null,
    private val postDelayedToMain: ((Runnable, Long) -> Unit)? = null,
    private val removeCallbacksFromMain: ((Runnable) -> Unit)? = null,
    private val isMainThread: () -> Boolean = { Looper.myLooper() == Looper.getMainLooper() },
) {
    private val resolvedHandler: Handler? = mainHandler ?: runCatching { Handler(Looper.getMainLooper()) }.getOrNull()
    private val postMain: (() -> Unit) -> Unit = postToMain ?: { block -> resolvedHandler?.post(block) ?: block() }
    private val postDelayedMain: (Runnable, Long) -> Unit = postDelayedToMain
        ?: { r, d -> resolvedHandler?.postDelayed(r, d) }
    private val removeCallbacksMain: (Runnable) -> Unit = removeCallbacksFromMain
        ?: { r -> resolvedHandler?.removeCallbacks(r) }
    private val stopped = AtomicBoolean(false)
    private val navigationStarted = AtomicBoolean(false)
    private val masterResultDelivered = AtomicBoolean(false)
    private val sawAnyHlsCandidate = AtomicBoolean(false)
    private val candidates = linkedSetOf<String>()

    private val subtitleCollector = SubtitleDiscoveryCollector()
    @Volatile
    private var lastSubtitleSnapshot: List<ConfirmedSubtitleTrack> = emptyList()

    private var webView: WebView? = null
    private var masterTimeoutRunnable: Runnable? = null
    private var docStartScript: androidx.webkit.ScriptHandler? = null
    private var mediaDocStartScript: androidx.webkit.ScriptHandler? = null
    private var webMessageListenerAdded = false

    fun isActive(): Boolean = !stopped.get()

    /** Attach/configure the hosted WebView. Must be called on the main thread before [startNavigation]. */
    fun attach(hostedWebView: WebView) {
        runOnMain {
            if (stopped.get()) return@runOnMain
            if (webView != null) return@runOnMain
            webView = hostedWebView
            configure(hostedWebView)
        }
    }

    /** Begin navigation to [pageUri] once (after [attach] and host readiness). */
    fun startNavigation() {
        runOnMain {
            if (stopped.get()) return@runOnMain
            val view = webView ?: return@runOnMain
            if (!navigationStarted.compareAndSet(false, true)) return@runOnMain

            val timeout = Runnable {
                if (stopped.get() || masterResultDelivered.get()) return@Runnable
                val error = if (sawAnyHlsCandidate.get()) {
                    PlaybackResolutionError.MasterPlaylistNotDistinguished
                } else {
                    PlaybackResolutionError.Timeout
                }
                failMaster(error)
            }
            masterTimeoutRunnable = timeout
            postDelayedMain(timeout, timeoutMs)

            try {
                view.loadUrl(pageUri.toString())
            } catch (_: Throwable) {
                failMaster(PlaybackResolutionError.SourceCaptureFailed)
            }
        }
    }

    /**
     * Stop observation/discovery and release session state.
     * If master result was not delivered yet, delivers [PlaybackSourceResolutionResult.Cancelled] once.
     * If master was already delivered, stops discovery quietly (playback handoff already occurred).
     */
    fun cancel() {
        stopInternal(cancelMasterIfPending = true)
    }

    /** Explicit stop/cleanup without emitting cancellation to master result consumers. */
    fun stop() {
        stopInternal(cancelMasterIfPending = false)
    }

    private fun stopInternal(cancelMasterIfPending: Boolean) {
        if (!stopped.compareAndSet(false, true)) return
        if (cancelMasterIfPending && !masterResultDelivered.get()) {
            deliverMasterOnce(PlaybackSourceResolutionResult.Cancelled)
        }
        teardown()
    }

    private fun failMaster(error: PlaybackResolutionError) {
        if (stopped.get()) return
        if (masterResultDelivered.get()) return
        // Master-resolution failure is terminal for capture; stop discovery/session as before.
        stopped.set(true)
        deliverMasterOnce(PlaybackSourceResolutionResult.Failed(error))
        teardown()
    }

    private fun completeMasterResolved(sourceUri: URI) {
        if (stopped.get()) return
        if (!masterResultDelivered.compareAndSet(false, true)) return
        // Preserve immediate handoff timing: deliver master result now, but keep observation/discovery alive.
        masterTimeoutRunnable?.let { removeCallbacksMain(it) }
        masterTimeoutRunnable = null
        try {
            onResult(PlaybackSourceResolutionResult.Resolved(sourceUri))
        } catch (_: Throwable) {
        }
    }

    private fun deliverMasterOnce(result: PlaybackSourceResolutionResult) {
        if (!masterResultDelivered.compareAndSet(false, true)) return
        masterTimeoutRunnable?.let { removeCallbacksMain(it) }
        masterTimeoutRunnable = null
        try {
            onResult(result)
        } catch (_: Throwable) {
        }
    }

    private fun teardown() {
        runOnMain {
            masterTimeoutRunnable?.let { removeCallbacksMain(it) }
            masterTimeoutRunnable = null
            val view = webView
            webView = null
            if (view != null) {
                try {
                    view.stopLoading()
                } catch (_: Throwable) {
                }
                try {
                    view.loadUrl("about:blank")
                } catch (_: Throwable) {
                }
                try {
                    view.removeJavascriptInterface(JS_INTERFACE_NAME)
                } catch (_: Throwable) {
                }
                try {
                    if (webMessageListenerAdded && WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER)) {
                        WebViewCompat.removeWebMessageListener(view, SUBTITLE_BRIDGE_NAME)
                    }
                } catch (_: Throwable) {
                }
                try {
                    if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
                        mediaDocStartScript?.remove()
                        docStartScript?.remove()
                    }
                } catch (_: Throwable) {
                }
                try {
                    view.webViewClient = WebViewClient()
                } catch (_: Throwable) {
                }
            }
            docStartScript = null
            mediaDocStartScript = null
            webMessageListenerAdded = false
            subtitleCollector.clear()
            // Host owns WebView destruction.
        }
    }

    private fun runOnMain(block: () -> Unit) {
        if (isMainThread()) block() else postMain(block)
    }

    // --- Existing master HLS observation/selection (unchanged behavior) ---

    internal fun offer(rawUrl: String) {
        if (stopped.get()) return
        if (!HlsCandidateEvaluator.isHlsCandidateUrl(rawUrl)) return
        runOnMain {
            if (stopped.get()) return@runOnMain
            if (masterResultDelivered.get()) return@runOnMain
            if (!candidates.add(rawUrl)) return@runOnMain
            sawAnyHlsCandidate.set(true)
            val master = HlsCandidateEvaluator.selectMasterCandidate(candidates.toList())
            if (master != null) {
                try {
                    completeMasterResolved(master)
                } catch (_: Exception) {
                    failMaster(PlaybackResolutionError.SourceCaptureFailed)
                }
            }
        }
    }

    // --- Subtitle discovery (isolated, additive) ---

    internal fun onSubtitleBridgeMessage(message: String?) {
        if (stopped.get() || message.isNullOrBlank()) return
        val candidates = try {
            parseSubtitleBridgeMessage(message)
        } catch (_: Throwable) {
            emptyList()
        }
        if (candidates.isEmpty()) return
        var added = false
        for (candidate in candidates) {
            val offered = subtitleCollector.offer(
                SubtitleDiscoveryCollector.RawCandidate(
                    url = candidate.url,
                    explicitLanguage = candidate.explicitLanguage,
                ),
            )
            if (offered) added = true
        }
        if (added) publishSubtitlesIfChanged()
    }

    /**
     * Interprets a page message from the observation script. The script only transports raw
     * structures/attributes; pairing, eligibility, normalization, and dedupe happen here.
     */
    private fun parseSubtitleBridgeMessage(message: String): List<SubtitleStructureExtractor.Candidate> {
        val obj = bridgeJson.parseToJsonElement(message).jsonObject
        val type = obj["t"]?.jsonPrimitive?.contentOrNull ?: return emptyList()
        return when (type) {
            "track" -> listOfNotNull(
                SubtitleStructureExtractor.fromTrackAttributes(
                    src = obj["u"]?.jsonPrimitive?.contentOrNull,
                    label = obj["lb"]?.jsonPrimitive?.contentOrNull,
                    srclang = obj["sl"]?.jsonPrimitive?.contentOrNull,
                    kind = obj["k"]?.jsonPrimitive?.contentOrNull,
                ),
            )
            "hls", "dash", "json" -> {
                val body = obj["b"]?.jsonPrimitive?.contentOrNull ?: return emptyList()
                val base = obj["u"]?.jsonPrimitive?.contentOrNull
                when (type) {
                    "hls" -> SubtitleStructureExtractor.fromHlsPlaylist(body, base)
                    "dash" -> SubtitleStructureExtractor.fromDashMpd(body, base)
                    else -> SubtitleStructureExtractor.fromJsonText(
                        body,
                        base,
                        subtitleContextHint = SubtitleStructureExtractor.isSubtitleContextUrl(base),
                    )
                }
            }
            else -> emptyList()
        }
    }

    private fun publishSubtitlesIfChanged() {
        if (stopped.get()) return
        val snapshot = subtitleCollector.snapshot()
        if (snapshot == lastSubtitleSnapshot) return
        lastSubtitleSnapshot = snapshot
        val cb = onSubtitlesUpdated ?: return
        try {
            cb(snapshot)
        } catch (_: Throwable) {
        }
    }

    private fun configure(webView: WebView) {
        val settings = webView.settings
        settings.javaScriptEnabled = true
        settings.domStorageEnabled = true
        @Suppress("DEPRECATION")
        settings.saveFormData = false
        settings.loadsImagesAutomatically = false
        settings.blockNetworkImage = true
        settings.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW

        // Existing passive master-URL resource observer (kept for parity; unchanged semantics).
        webView.addJavascriptInterface(object {
            @JavascriptInterface
            fun onResource(url: String?) {
                if (url != null) offer(url)
            }

            /** Document-start media observer bridge; only the observed URL is used for playback. */
            @JavascriptInterface
            fun onMediaResource(url: String?, contentType: String?, contentLength: String?) {
                if (url != null) offer(url)
            }
        }, VidcoreMediaDocumentStartObserver.BRIDGE_NAME)

        // Primary media observer: installed at document start, before page scripts run.
        if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
            try {
                val config = VidcoreMediaDocumentStartObserver.configuration()
                mediaDocStartScript = WebViewCompat.addDocumentStartJavaScript(
                    webView,
                    config.script,
                    config.allowedOrigins,
                )
            } catch (_: Throwable) {
                mediaDocStartScript = null
            }
        }

        // Early subtitle discovery: register origin-restricted message listener and document-start script
        // before navigation when runtime features are supported.
        val vidcoreOrigin = setOf("https://vidcore.io")
        try {
            if (WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER)) {
                WebViewCompat.addWebMessageListener(
                    webView,
                    SUBTITLE_BRIDGE_NAME,
                    vidcoreOrigin,
                ) { _, message, sourceOrigin, _, _ ->
                    try {
                        if (!isAllowedVidcoreOrigin(sourceOrigin)) return@addWebMessageListener
                        val data = try { message.data } catch (_: Throwable) { null }
                        if (data != null) onSubtitleBridgeMessage(data)
                    } catch (_: Throwable) {
                    }
                }
                webMessageListenerAdded = true
            }
        } catch (_: Throwable) {
            webMessageListenerAdded = false
        }

        try {
            if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
                docStartScript = WebViewCompat.addDocumentStartJavaScript(
                    webView,
                    SubtitleDiscoveryScripts.DOCUMENT_START_OBSERVER,
                    vidcoreOrigin,
                )
            }
        } catch (_: Throwable) {
            docStartScript = null
        }

        webView.webViewClient = object : WebViewClient() {
            override fun shouldInterceptRequest(
                view: WebView,
                request: WebResourceRequest,
            ): WebResourceResponse? {
                if (!stopped.get() && !masterResultDelivered.get()) {
                    try {
                        offer(request.url.toString())
                    } catch (_: Throwable) {
                    }
                }
                return null
            }

            override fun onReceivedError(
                view: WebView,
                request: WebResourceRequest,
                error: WebResourceError,
            ) {
                super.onReceivedError(view, request, error)
                if (stopped.get() || masterResultDelivered.get()) return
                if (!request.isForMainFrame) return
                failMaster(PlaybackResolutionError.SourceCaptureFailed)
            }

            @Suppress("OVERRIDE_DEPRECATION")
            override fun onReceivedError(
                view: WebView,
                errorCode: Int,
                description: String?,
                failingUrl: String?,
            ) {
                super.onReceivedError(view, errorCode, description, failingUrl)
                if (stopped.get() || masterResultDelivered.get()) return
                failMaster(PlaybackResolutionError.SourceCaptureFailed)
            }

            override fun onReceivedSslError(
                view: WebView,
                handler: SslErrorHandler,
                error: SslError,
            ) {
                try {
                    handler.cancel()
                } catch (_: Throwable) {
                }
                if (stopped.get() || masterResultDelivered.get()) return
                val mainFrameAffected = isMainFrameSslError(view, error)
                if (mainFrameAffected) {
                    failMaster(PlaybackResolutionError.SecureConnectionFailed)
                }
            }
        }
    }

    private fun isAllowedVidcoreOrigin(origin: Uri?): Boolean {
        if (origin == null) return false
        return try {
            origin.scheme.equals("https", ignoreCase = true) &&
                origin.host.equals("vidcore.io", ignoreCase = true)
        } catch (_: Throwable) {
            false
        }
    }

    private fun isMainFrameSslError(view: WebView, error: SslError): Boolean {
        return try {
            val failing = error.url
            if (failing.isNullOrBlank()) {
                true
            } else {
                failing == pageUri.toString() || failing == view.url
            }
        } catch (_: Throwable) {
            true
        }
    }

    companion object {
        internal const val DEFAULT_TIMEOUT_MS: Long = 15_000L
        internal const val DEFAULT_GRACE_MS: Long = 1_000L
        private val JS_INTERFACE_NAME = VidcoreMediaDocumentStartObserver.BRIDGE_NAME
        internal const val SUBTITLE_BRIDGE_NAME = "CfSubBridge"

        private val bridgeJson = Json { ignoreUnknownKeys = true; isLenient = true }
    }
}