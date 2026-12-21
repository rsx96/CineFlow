package com.cineflow.app.playback.source

/**
 * Document-start media observation script for the single existing VidCore capture WebView.
 *
 * It is installed through WebViewCompat.addDocumentStartJavaScript before page scripts run, is
 * restricted to the VidCore origin, and reports only URLs plus bounded, non-sensitive metadata
 * (content type and content length). It never reads cookies, authorization values, or response
 * bodies, and it ignores subframes so unrelated content cannot contaminate the current result.
 */
internal object VidcoreMediaDocumentStartObserver {
    const val BRIDGE_NAME = "CineFlowSourceObserver"
    val ALLOWED_ORIGINS: Set<String> = setOf("https://vidcore.io")

    data class Configuration(
        val script: String,
        val allowedOrigins: Set<String>,
        val bridgeName: String,
    )

    fun configuration(): Configuration = Configuration(script(), ALLOWED_ORIGINS, BRIDGE_NAME)

    fun script(): String = """
(function(){
  try {
    // Main-frame documents on the allowed origin only; no iframe contamination.
    if (window.top !== window) return;
    if (window.__cfMediaObserverInstalled) return;
    window.__cfMediaObserverInstalled = true;

    var reported = Object.create(null);
    function bounded(value){
      try { return value == null ? '' : String(value).slice(0, 2048); } catch (e) { return ''; }
    }
    function report(url, contentType, length){
      try {
        var u = bounded(url);
        if (!/^https?:\/\//i.test(u)) return;
        if (reported[u]) return;
        reported[u] = 1;
        var bridge = window.CineFlowSourceObserver;
        if (!bridge) return;
        if (typeof bridge.onMediaResource === 'function') {
          bridge.onMediaResource(u, bounded(contentType), bounded(length));
        } else if (typeof bridge.onResource === 'function') {
          bridge.onResource(u);
        }
      } catch (e) {}
    }

    try {
      var originalFetch = window.fetch;
      if (typeof originalFetch === 'function') {
        window.fetch = function(){
          var requested = null;
          try {
            var input = arguments[0];
            requested = (typeof input === 'string') ? input : (input && input.url) ? input.url : null;
          } catch (e) {}
          var promise = originalFetch.apply(this, arguments);
          try {
            promise.then(function(response){
              try {
                var finalUrl = (response && response.url) ? response.url : requested;
                var type = response && response.headers ? response.headers.get('content-type') : null;
                var length = response && response.headers ? response.headers.get('content-length') : null;
                report(finalUrl, type, length);
              } catch (e) {}
              return response;
            }, function(){});
          } catch (e) {}
          return promise;
        };
      }
    } catch (e) {}

    try {
      var xhr = window.XMLHttpRequest;
      if (xhr && xhr.prototype) {
        var originalOpen = xhr.prototype.open;
        xhr.prototype.open = function(method, url){
          var requested = null;
          try { requested = bounded(url); } catch (e) {}
          this.addEventListener('readystatechange', function(){
            try {
              if (this.readyState !== 2) return;
              var finalUrl = this.responseURL || requested;
              report(finalUrl, this.getResponseHeader('content-type'), this.getResponseHeader('content-length'));
            } catch (e) {}
          });
          return originalOpen.apply(this, arguments);
        };
      }
    } catch (e) {}

    try {
      var scan = function(){
        try {
          var entries = performance.getEntriesByType('resource') || [];
          for (var i = 0; i < entries.length; i++) {
            if (entries[i] && entries[i].name) report(entries[i].name, null, null);
          }
        } catch (e) {}
        try {
          var elements = document.querySelectorAll('video, audio, source');
          for (var j = 0; j < elements.length; j++) {
            var element = elements[j];
            if (element && element.src) report(element.src, null, null);
            if (element && element.currentSrc) report(element.currentSrc, null, null);
          }
        } catch (e) {}
      };
      scan();
      setInterval(scan, 2000);
    } catch (e) {}
  } catch (e) {}
})();
""".trimIndent()
}
