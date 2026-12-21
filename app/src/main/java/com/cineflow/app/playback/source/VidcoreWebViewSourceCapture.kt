package com.cineflow.app.playback.source

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.webkit.JavascriptInterface
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import java.net.URI
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

/**
 * Passive, hidden-WebView Vidcore source capture (Android-specific).
 *
 * Observes normal page network activity without modifying/blocking requests.
 * Standard TLS/certificate validation remains enabled; SSL errors are not overridden to proceed.
 * Captured source URI is returned in-memory only; never logged/persisted/exposed.
 */
class VidcoreWebViewSourceCapture(
    private val appContext: Context,
    private val timeoutMs: Long = DEFAULT_TIMEOUT_MS,
) {
    sealed interface Outcome {
        data class Resolved(val sourceUri: URI) : Outcome
        data class Failed(val error: PlaybackResolutionError) : Outcome
        data object Cancelled : Outcome
    }

    suspend fun capture(pageUri: URI): Outcome = suspendCancellableCoroutine { cont ->
        val mainHandler = Handler(Looper.getMainLooper())
        val finished = AtomicBoolean(false)
        val webViewRef = AtomicReference<WebView?>(null)
        val candidates = LinkedHashSet<String>()
        var timeoutPosted = false
        var timeoutRunnable: Runnable? = null

        fun cleanupOnMain() {
            val view = webViewRef.getAndSet(null) ?: return
            try {
                view.stopLoading()
                view.loadUrl("about:blank")
                view.removeJavascriptInterface(JS_INTERFACE)
                view.webViewClient = WebViewClient()
                view.destroy()
            } catch (_: Throwable) {
                // Best-effort cleanup; never expose raw exceptions.
            }
        }

        fun complete(outcome: Outcome) {
            if (!finished.compareAndSet(false, true)) return
            timeoutRunnable?.let { mainHandler.removeCallbacks(it) }
            mainHandler.post { cleanupOnMain() }
            if (cont.isActive) {
                cont.resume(outcome)
            }
        }

        fun offer(rawUrl: String) {
            if (finished.get()) return
            if (!HlsCandidateEvaluator.isHlsCandidateUrl(rawUrl)) return
            mainHandler.post {
                if (finished.get()) return@post
                val trimmed = rawUrl.trim()
                if (!candidates.add(trimmed)) return@post
                // Resolve only when a master playlist can be reliably distinguished.
                val selected = HlsCandidateEvaluator.selectMasterCandidate(candidates.toList())
                if (selected != null) {
                    complete(Outcome.Resolved(selected))
                }
            }
        }

        fun fail(error: PlaybackResolutionError) {
            complete(Outcome.Failed(error))
        }

        timeoutRunnable = Runnable {
            if (finished.get()) return@Runnable
            val hasAny = HlsCandidateEvaluator.hasAnyHlsCandidate(candidates.toList())
            val error = if (hasAny) {
                PlaybackResolutionError.MasterPlaylistNotDistinguished
            } else {
                PlaybackResolutionError.Timeout
            }
            fail(error)
        }
        val tr = timeoutRunnable

        cont.invokeOnCancellation {
            if (finished.compareAndSet(false, true)) {
                tr?.let { mainHandler.removeCallbacks(it) }
                mainHandler.post { cleanupOnMain() }
            }
        }

        mainHandler.post {
            if (finished.get()) return@post
            try {
                val webView = WebView(appContext)
                webViewRef.set(webView)
                configure(webView, ::offer) { error -> fail(error) }
                if (!timeoutPosted) {
                    timeoutPosted = true
                    mainHandler.postDelayed(timeoutRunnable, timeoutMs)
                }
                webView.loadUrl(pageUri.toString())
            } catch (_: Throwable) {
                fail(PlaybackResolutionError.CaptureUnavailable)
            }
        }
    }

    private fun configure(
        webView: WebView,
        offer: (String) -> Unit,
        onFailure: (PlaybackResolutionError) -> Unit,
    ) {
        try {
            webView.settings.apply {
                javaScriptEnabled = true
                domStorageEnabled = true
                @Suppress("DEPRECATION")
                databaseEnabled = true
                loadWithOverviewMode = true
                useWideViewPort = true
                // Keep platform defaults for TLS/cert validation; do not override SSL handling.
                mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
                javaScriptCanOpenWindowsAutomatically = false
                mediaPlaybackRequiresUserGesture = false
            }

            webView.addJavascriptInterface(object {
                @JavascriptInterface
                fun onResource(url: String) {
                    // Passive observation only; never expose/log URL.
                    offer(url)
                }
            }, JS_INTERFACE)

            webView.webViewClient = object : WebViewClient() {
                override fun shouldInterceptRequest(
                    view: WebView,
                    request: WebResourceRequest,
                ): WebResourceResponse? {
                    try {
                        offer(request.url.toString())
                    } catch (_: Throwable) {
                        // Observation must never break the page/capture.
                    }
                    return null // do not block/modify
                }

                override fun onPageFinished(view: WebView, url: String?) {
                    super.onPageFinished(view, url)
                    try {
                        view.evaluateJavascript(OBSERVER_JS, null)
                    } catch (_: Throwable) {
                        // ignore; request observation may still work
                    }
                }

                override fun onReceivedError(
                    view: WebView,
                    request: WebResourceRequest,
                    error: android.webkit.WebResourceError,
                ) {
                    super.onReceivedError(view, request, error)
                    // Treat main-frame navigation failures as capture failure (safe typed reason).
                    if (request.isForMainFrame) {
                        onFailure(PlaybackResolutionError.SourceCaptureFailed)
                    }
                }

                @Suppress("OVERRIDE_DEPRECATION")
                override fun onReceivedError(
                    view: WebView,
                    errorCode: Int,
                    description: String?,
                    failingUrl: String?,
                ) {
                    super.onReceivedError(view, errorCode, description, failingUrl)
                    onFailure(PlaybackResolutionError.SourceCaptureFailed)
                }
                // IMPORTANT: do NOT override onReceivedSslError to proceed.
                // Default WebView behavior cancels the request on SSL/TLS errors.
            }
        } catch (_: Throwable) {
            onFailure(PlaybackResolutionError.CaptureUnavailable)
        }
    }

    companion object {
        const val DEFAULT_TIMEOUT_MS: Long = 30_000L
        private const val JS_INTERFACE = "CineFlowSourceObserver"

        private const val OBSERVER_JS = """
(function () {
  if (window.__cfSourceObserverInstalled) return;
  window.__cfSourceObserverInstalled = true;

  function report(u) {
    try {
      if (u && window.CineFlowSourceObserver) window.CineFlowSourceObserver.onResource(String(u));
    } catch (e) { /* observation must never break the page */ }
  }

  var originalFetch = window.fetch;
  if (originalFetch) {
    window.fetch = function (input, init) {
      try {
        var u = (typeof input === 'string') ? input : (input && input.url);
        if (u) report(u);
      } catch (e) {}
      return originalFetch.apply(this, arguments);
    };
  }

  var originalOpen = XMLHttpRequest.prototype.open;
  XMLHttpRequest.prototype.open = function (method, url) {
    try { this.__cfUrl = url; } catch (e) {}
    return originalOpen.apply(this, arguments);
  };
  var originalSend = XMLHttpRequest.prototype.send;
  XMLHttpRequest.prototype.send = function () {
    try { report(this.__cfUrl); } catch (e) {}
    return originalSend.apply(this, arguments);
  };

  function scan() {
    try {
      var entries = performance.getEntriesByType('resource');
      for (var i = 0; i < entries.length; i++) {
        if (entries[i] && entries[i].name) report(entries[i].name);
      }
    } catch (e) {}
    try {
      var els = document.querySelectorAll('video, audio');
      for (var i = 0; i < els.length; i++) {
        var el = els[i];
        if (el.currentSrc) report(el.currentSrc);
        if (el.src) report(el.src);
        var sources = el.querySelectorAll('source');
        for (var j = 0; j < sources.length; j++) {
          if (sources[j].src) report(sources[j].src);
        }
      }
    } catch (e) {}
  }

  scan();
  setInterval(scan, 2000);
})();
"""
    }
}
