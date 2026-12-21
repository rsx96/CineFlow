# Precise issue report: "We can detect the master URL, so why can't we download it?"

**Project:** CineFlow (`C:\Users\PC\Documents\Default Project\CineFlow`)
**Date:** 2026-11-27
**Type:** Read-only synthesis of existing sanitized evidence. No production code changed, no new device test, no fix implemented.

---

## 1. Short answer

The statement is **conditionally true**, not universally true. CineFlow's pipeline has demonstrably captured a real HLS master for one title (*The Mosquito Bowl*) in an earlier session, and the userscript can often discover master URLs in a browser page. But in every recent controlled run against the tested provider/title (TMDB `1263337`), **no master URL was observed at all**: the capture ended with the typed `Timeout`, zero HLS/MP4 candidates, and zero JavaScript bridge reports. Because no candidate ever entered `VidcoreCaptureResultHolder`, the download path never had a source to submit to Media3.

**The issue is upstream source observation, not the Media3 downloader or the shared capture architecture.** The download engine has been proven to work with a valid HLS source (public Mux VOD in D3.2.7: progress to 98.46 %, ~21 MB, completion, removal, persistence). With VidCore, the flow stops before that point.

---

## 2. Evidence chain

| Milestone | What was observed | What it proves |
|---|---|---|
| D3.3.1 | Download and reference online playback both ended `Failed(Timeout)` for the same movie; `candidates=0`; `SESSION_ATTACH` and `SESSION_NAVIGATION_START` occurred; `onPageFinished` was not observed in the download run. Earlier in the same session, *The Mosquito Bowl* did yield a source and started playback. | The pipeline **can** work; the failure is before candidate handoff, and is provider/session/title dependent. **[E]** |
| D3.6.1 | Real Galaxy S9 movie and TV flows reached details screens; Download produced no source dialog and the typed unsupported dialog after ~10–12 s; Downloads stayed empty. | Same failure on both movie and TV flows. **[E]** |
| D3.6.2 | Static comparison: userscript hooks at `document-start`; CineFlow injected its media observer only at `onPageFinished`; native interception passes no response metadata; master election uses filename. | Identified plausible mechanisms for late/no observation. **[S]** |
| D3.6.3 | Counter-only diagnostic: `SESSION_ATTACH`, `NAVIGATION_START`, `typed=Timeout`, `PAGE_FINISHED=0`, `NATIVE_REQUESTS=1`, `JS_BRIDGE_REPORTS=0`, `HLS_SUFFIX=0`, `MP4_SUFFIX=0`, `MASTER_NAMED=0`, `UNCLASSIFIED=1`. | The single native request was unclassified; no page-world observer ran; no HLS/MP4 candidate existed. **[E]** |
| D3.6.6 | One shared WebView/host across playback and download; both used the same coordinator; still `Timeout`; no download accepted. | Shared architecture works structurally; source observation still blocked. **[E]** |
| D3.6.7 | Document-start media observer added via `WebViewCompat.addDocumentStartJavaScript`, main-frame/origin restricted. Automated tests pass. | Code-level fix applied; runtime effect not yet proven. **[S]** |
| D3.6.8 | Galaxy S9 retest after D3.6.7: playback "Finding a source…" for ~10 s, then typed `Timeout`; WebView 0 → 1 → 0; Download requested a fresh capture through the same owner and failed; Downloads empty. | Document-start installation did **not** produce a usable source in that session. **[E]** |

**[E]** = sanitized earlier device evidence · **[S]** = source-verified.

---

## 3. Exact pipeline and where it stops

```
VidCore page navigation (hidden WebView, shared host)
  → media observation (native shouldInterceptRequest + JS document-start hooks)
      STOP: no HLS/MP4 candidate observed in failing runs
  → URL classification (ObservedSourceUrlEvaluator / HlsCandidateEvaluator)
      STOP: D3.6.3 native request was UNCLASSIFIED; HLS_SUFFIX=0, MP4_SUFFIX=0
  → VidcoreCaptureCoordinator.onCandidate()
      not reached
  → VidcoreCaptureResultHolder (VALID result for content identity/session)
      not reached
  → Playback via RoutePlaybackController.startPlayback()
      not reached → typed Timeout UI
  → Download reuse via usableUris()
      empty → download requests same shared owner → same failure
  → AuthorizedDownloadRequestBuilder → Media3 DownloadManager
      not reached
```

The two concrete stop points in the observed failing session are **observation** and **classification**. Everything downstream is functioning but idle.

---

## 4. Why a master URL can be detected in some cases but not here

1. **Title/session dependence.** D3.3.1 recorded a successful source capture for *The Mosquito Bowl* in the same session where the tested title failed. That proves the app is capable of capturing a master when the provider page actually emits observable HLS evidence. **[E]**
2. **The userscript runs with different privileges and timing.** It uses `@run-at document-start`, page-world `fetch`/XHR hooks, broad `@match *://*/*` and `@connect *`, `GM_xmlhttpRequest`, and content-type-based classification. It is not restricted to a single origin or main frame in the way CineFlow deliberately is. That explains why it can discover more URLs in a browser page. **[S]** CineFlow intentionally does not copy those privileges — no header rotation, no credential use, no broad interception.
3. **The tested VidCore runs produced no observable media evidence.** `PAGE_FINISHED=0` and `JS_BRIDGE_REPORTS=0` mean the page never completed loading and the JS observer reported nothing. The only native request was unclassified. **[E]** So "we can detect the master" was not true for those runs.
4. **D3.6.7's document-start fix did not change the runtime outcome.** Code inspection confirms the script is registered, but no runtime counter proved script execution or bridge calls; the same `Timeout` occurred. **[E][I]** Possible reasons remain: provider never requests media before timeout, request occurs in a frame/origin excluded by the guard, WebView feature unsupported, or media is delivered through a mechanism not hooked. Static inspection cannot distinguish these.

---

## 5. What is *not* broken

| Component | Status | Evidence |
|---|---|---|
| Media3 HLS download engine | **Working** with a valid source | D3.2.7 real public Mux VOD: progress, completion, removal, persistence on Galaxy S9 **[D]** |
| Shared one-host architecture | **Working** | D3.6.6/D3.6.8: one WebView across playback and download; no second host **[E]** |
| Typed failure handling | **Working** | Stable `Timeout` / `SourceCaptureFailed` style results and safe UI dialogs **[E]** |
| Holder identity/session/stale protections | **Working in unit tests** | D3.6.5 tests: 13 holder tests pass **[T]** |
| Download acceptance path | **Not reached**, therefore not proven broken | No source was ever submitted in recent VidCore runs **[E]** |

---

## 6. Ranked issue list

| Rank | Issue | Status | Evidence |
|---|---|---|---|
| 1 | **No usable source candidate is observed from VidCore for the tested title/session.** The provider page does not reach `onPageFinished`, and no JS bridge report occurs. | **Confirmed blocker** (runtime) | D3.6.3 counters; D3.6.8 retest **[E]** |
| 2 | **Document-start observer execution is unverified on device.** The script is installed in code, but no counter/log proves it ran or reported candidates. | **Unresolved** | D3.6.7 code **[S]** vs D3.6.8 UI-only evidence **[E]** |
| 3 | **Classification gate is extension/suffix based; master election uses filename heuristic.** Even if a URL were observed without `.m3u8`/`.mp4` or without "master" in its name, it could be rejected. | **Plausible secondary contributor**, not the observed primary cause | D3.6.2/D3.6.3 **[S][E]** |
| 4 | **No source reaches the shared holder, so download cannot reuse anything.** The download path correctly requests a fresh capture through the same owner. | **Consequence of #1**, not a separate defect | D3.6.5/D3.6.6/D3.6.8 **[S][E]** |

No P0 security or data-corruption defect is implicated.

---

## 7. Smallest justified next diagnostic

With separate approval, repeat **one** capture with temporary, reverted, counter-only diagnostics (the D3.6.3 pattern, extended):

- document-start script installed = 0/1
- bridge `onMediaResource` calls = count
- candidate buckets: HLS suffix / MP4 suffix / unclassified
- final typed result unchanged

Interpretation:
- installed=0 → WebView feature/rule problem.
- installed=1, bridge=0 → page made no observable media requests (provider/page timing or hook mismatch).
- bridge>0, buckets zero → classification gate is the blocker.
- buckets>0 but no VALID result → master election or downstream holder issue.

No production change should be made to force a pass; no URLs or headers should be logged.

---

## 8. Conclusion

CineFlow cannot download the VidCore master because, in the tested sessions, it never actually obtained that master through its own capture path. The earlier successful detection and the userscript's behavior show the pipeline is capable, but recent runs stopped at source observation with `Timeout`, zero JS reports, and one unclassified native request. Media3, the shared holder, and the download lifecycle are not the failing layer. The next useful step is a counter-only diagnostic or retesting a title already known to yield a source, not a downloader change.

No raw media URLs, cookies, headers, tokens, or identifiers are included in this report.
