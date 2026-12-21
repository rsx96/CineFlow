package com.cineflow.app.playback.subtitle

internal object SubtitleDiscoveryScripts {

    /**
     * Document-start page script (registered through `WebViewCompat.addDocumentStartJavaScript`).
     *
     * Responsibilities are limited to observation and transport:
     * - Hook `fetch`/`XMLHttpRequest` and inspect only small, relevant response bodies.
     * - Scan `<track>` elements, including dynamically added ones.
     * - Post the raw structure (HLS playlist text, DASH manifest text, JSON text, or track attributes)
     *   to the origin-restricted `CfSubBridge` WebMessageListener.
     *
     * URL/language pairing, eligibility, normalization, and de-duplication happen natively in
     * [SubtitleStructureExtractor] / [SubtitleDiscoveryCollector] so that behavior is unit-tested.
     * Payloads are only forwarded when they contain a `vidcore.io/wyzie/` URL, are size-capped, and
     * are never logged.
     */
    val DOCUMENT_START_OBSERVER: String = """
(function(){
  try {
    if (window.__cfSubInstalled) return;
    window.__cfSubInstalled = true;

    var MAX_BODY = 200000;
    var sent = Object.create(null);

    function bridge(){
      try { return window.CfSubBridge || null; } catch(e) { return null; }
    }

    function post(obj){
      try {
        var b = bridge();
        if (!b || typeof b.postMessage !== 'function') return;
        var payload = JSON.stringify(obj);
        var key = (obj.t || '') + '|' + (obj.u || '') + '|' + payload.length;
        if (sent[key]) return;
        sent[key] = 1;
        b.postMessage(payload);
      } catch(e) {}
    }

    function abs(u){
      try { return new URL(u, location.href).toString(); } catch(e) { return ''; }
    }

    function hasWyzie(text){
      try { return typeof text === 'string' && text.indexOf('/wyzie/') >= 0; } catch(e) { return false; }
    }

    function isWyzieUrl(u){
      try { return /^https:\/\/vidcore\.io\/wyzie\//i.test(String(u || '')); } catch(e) { return false; }
    }

    function emitBody(type, body, url){
      try {
        if (!body || !hasWyzie(body)) return;
        var b = body.length > MAX_BODY ? body.slice(0, MAX_BODY) : body;
        post({ t: type, b: b, u: url || location.href });
      } catch(e) {}
    }

    function classifyAndEmit(url, contentType, body){
      try {
        if (!body) return;
        var c = String(contentType || '').toLowerCase();
        if (c.indexOf('mpegurl') >= 0 || /\.m3u8(\?|#|$)/i.test(String(url || '')) || /^\s*#EXTM3U/m.test(body)) {
          emitBody('hls', body, url);
          return;
        }
        if (c.indexOf('dash+xml') >= 0 || /\.mpd(\?|#|$)/i.test(String(url || '')) || /<MPD[\s>]/.test(body)) {
          emitBody('dash', body, url);
          return;
        }
        var trimmed = body.trim();
        if ((c.indexOf('json') >= 0 || trimmed.charAt(0) === '{' || trimmed.charAt(0) === '[') && hasWyzie(body)) {
          emitBody('json', body, url);
        }
      } catch(e) {}
    }

    function scanTracks(){
      try {
        var tracks = document.querySelectorAll('track');
        for (var i = 0; i < tracks.length; i++) {
          var t = tracks[i];
          var src = t.getAttribute('src') || t.src || '';
          if (!src) continue;
          var absolute = abs(src);
          if (!isWyzieUrl(absolute)) continue;
          post({
            t: 'track',
            u: absolute,
            k: t.getAttribute('kind') || '',
            sl: t.getAttribute('srclang') || '',
            lb: t.getAttribute('label') || ''
          });
        }
      } catch(e) {}
    }

    try {
      var mo = new MutationObserver(function(){ scanTracks(); });
      var startMo = function(){
        try {
          if (document.documentElement) {
            mo.observe(document.documentElement, {
              childList: true,
              subtree: true,
              attributes: true,
              attributeFilter: ['src', 'label', 'srclang', 'kind']
            });
          }
        } catch(e) {}
      };
      if (document.readyState === 'loading') {
        document.addEventListener('DOMContentLoaded', function(){ scanTracks(); startMo(); }, { once: true });
      } else {
        scanTracks();
        startMo();
      }
      setInterval(scanTracks, 2500);
    } catch(e) {}

    try {
      var origFetch = window.fetch;
      if (typeof origFetch === 'function') {
        window.fetch = function(input, init){
          var requestUrl = '';
          try { requestUrl = (typeof input === 'string') ? input : ((input && input.url) ? input.url : ''); } catch(e) {}
          return origFetch.apply(this, arguments).then(function(resp){
            try {
              var u = '';
              try { u = (resp && resp.url) ? resp.url : requestUrl; } catch(e) { u = requestUrl; }
              var ct = '';
              try { ct = (resp && resp.headers) ? (resp.headers.get('content-type') || '') : ''; } catch(e) {}
              if (resp && resp.clone) {
                resp.clone().text().then(function(body){
                  classifyAndEmit(u || requestUrl || location.href, ct, body || '');
                }).catch(function(){});
              }
            } catch(e) {}
            return resp;
          });
        };
      }
    } catch(e) {}

    try {
      var X = window.XMLHttpRequest;
      if (X && X.prototype) {
        var origOpen = X.prototype.open;
        var origSend = X.prototype.send;
        X.prototype.open = function(method, url){
          try { this.__cfSubUrl = url; } catch(e) {}
          return origOpen.apply(this, arguments);
        };
        X.prototype.send = function(){
          try {
            this.addEventListener('load', function(){
              try {
                var u = this.responseURL || this.__cfSubUrl || '';
                var ct = '';
                try { ct = this.getResponseHeader('content-type') || ''; } catch(e) {}
                var body = '';
                try { body = (typeof this.responseText === 'string') ? this.responseText : ''; } catch(e) { body = ''; }
                classifyAndEmit(u || location.href, ct, body);
              } catch(e) {}
            });
          } catch(e) {}
          return origSend.apply(this, arguments);
        };
      }
    } catch(e) {}

  } catch(e) {}
})();
""".trimIndent()
}
