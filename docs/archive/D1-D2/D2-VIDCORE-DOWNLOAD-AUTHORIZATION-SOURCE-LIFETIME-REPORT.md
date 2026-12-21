# D2 — VidCore Download Authorization & Source Lifetime Report

**Project:** `C:\Users\PC\Documents\Default Project\CineFlow` — package `com.cineflow.app`
**Milestone type:** Read-only investigation. **No implementation.**
**Date:** 2026-11-26
**Subject service:** `https://vidcore.io/` only (the service CineFlow actually resolves through).

## Scope and method

This report resolves the two D1 blockers: (1) whether persistent offline downloading/storage of VidCore-served content is explicitly authorized, and (2) whether the existing resolved HLS source and its request configuration can support reliable background downloading and later offline playback.

Boundaries honored: read-only investigation; no source, Gradle, manifest, or resource modification; no dependency added; no APK build/install; no media downloaded; no automated scraping of media, no access-control/DRM/TLS bypass; no changes to OneTV or DirectStreamPlayer. No actual playback URL, query string, header value, cookie, token, or authorization data is reproduced here.

**Labels:** `VERIFIED` (directly observed), `UNCONFIRMED` (no authoritative evidence found), `PROHIBITED` (explicit official prohibition found), `PROPOSAL` (recommendation only).

---

## 1. Official provider policy evidence

### 1.1 Evidence gathered from the exact service (`vidcore.io`)

| # | Source / URL | What was observed | Date info | Policy scope | Finding |
|---|---|---|---|---|---|
| E1 | `https://vidcore.io/` (HTTP HTML + public SPA bundle `https://vidcore.io/assets/index-BnJVkwlL.js`) | Site identifies as "VidCore — Next-Gen Video Embedding", described as a "Premium video embedding service built for developers" with iframe embed examples and player parameters (subtitle language, server selection). | No publication/update date on site. Wayback capture exists (2026-10-12) but serves the same SPA shell. | Marketing/documentation only. **No statement about downloading, offline storage, caching, redistribution, or content rights.** | **UNCONFIRMED** |
| E2 | `https://vidcore.io/terms` | Returns the same SPA shell as the homepage. The bundle declares only router paths `/` and `*` (catch-all); it contains **no** "Terms of Service", "Privacy Policy", "Impressum", "Legal", "download", "offline", "redistribute", or usage-policy prose. | n/a | No policy document is published at this path by the SPA. | **UNCONFIRMED** |
| E3 | `https://vidcore.io/sitemap.xml` | Returns the SPA shell, not an XML sitemap. No discoverable policy pages. | n/a | n/a | **UNCONFIRMED** |
| E4 | Public SPA bundle string scan (full 357,080-byte bundle) | Keyword counts: `Terms` 0, `Privacy` 0, `Impressum` 0, `Legal` 0, `redistribut` 0, `agree` 0, `download` 1 (React DOM `download` attribute only), `offline` 3 (React Query network-mode code only), `copyright` 9 (third-party library license headers only). | n/a | No download/offline policy text exists anywhere in the served application. | **UNCONFIRMED** |
| E5 | Web archive capture of `https://vidcore.io/` (2026-10-12) | Same SPA shell; no policy text retrievable. | Capture dated 2026-10-12. | n/a | **UNCONFIRMED** |

### 1.2 Excluded similarly named services — explicitly NOT evidence for `vidcore.io`

| Service | Why excluded |
|---|---|
| `vidcore.ai` ("VIDCore AI", pay-per-video AI generator) with its own Terms of Service | Different product and domain. Search results surfaced its ToS; it is **not** the CineFlow provider. |
| `vidcore.org` ("VidCore — Next-Gen TMDB Video Streaming API") with a `/terms` page surfaced in search | Different domain and service; its terms (where reachable) do **not** govern `vidcore.io`. |
| `videocore.uk` (YouTube analytics/downloader extension) and `www.vidiocore.com` | Different products. |
| "VidiCore" by Vidispine (enterprise media server) | Different product; storage-state documentation is irrelevant. |

**VERIFIED:** No authoritative Terms of Service, usage policy, developer documentation, or written permission from `vidcore.io` authorizing offline download, persistent storage, caching beyond normal playback, or redistribution could be located.

### 1.3 Third-party signals (context only, not provider policy)

- A search-index snippet of the Motion Picture Association's *2026 Notorious Markets submission* (motionpictures.org) lists `vidcore[.]io` among examples of infringing `.io` domains. The full PDF could not be parsed by the available fetch tool, so this is **UNCONFIRMED as a verified document quote** and is **not** a legal determination. It is a negative risk signal only.
- A third-party GitHub project README for a `vidcore.io` stream resolver states it "does not host or redistribute media" and tells users to follow copyright law and terms of service. This is a third-party disclaimer, **not** provider authorization.

**CRITICAL RULE APPLIED:** Browser playback permission is not offline-download permission; technical accessibility of an HLS playlist is not authorization; temporary playback buffering is not persistent-storage permission; permission from an intermediary does not establish content rights; and **absence of an explicit prohibition is not permission**. No such inference is made here.

---

## 2. Authorization assessment

| Content class | Result |
|---|---|
| VidCore-served HLS content, generic | **UNCONFIRMED — IMPLEMENTATION BLOCKED** |
| Any specific movie/episode | **UNCONFIRMED — IMPLEMENTATION BLOCKED** (no title-specific permission exists) |

**VERIFIED:** No written permission from the user authorizing offline downloads was found in the repository or in this milestone's instructions. The user's current instructions explicitly restrict this milestone to read-only investigation and forbid media downloads.

**Finding:** Because no authoritative permission could be established, authorization is classified exactly as required:

> **`UNCONFIRMED — IMPLEMENTATION BLOCKED`**

No workaround, DRM/access-control bypass, or "technical feasibility implies permission" argument is offered.

---

## 3. Source lifetime and refresh findings (Phase 2)

All findings below are from CineFlow source only; no live stream was fetched or inspected.

| # | Question | Finding |
|---|---|---|
| 1 | Observable expiry information in captured master URI? | **VERIFIED:** No. `playback/source/HlsCandidateEvaluator.kt:23-78` accepts any HTTP(S) URL whose path ends in `.m3u8` and classifies master/media by filename only. No expiry parameter or field is parsed. `PlaybackSourceResolutionResult.Resolved` (`...:11`) carries only a `URI`. |
| 2 | Expiry in query parameters or another documented source field? | **VERIFIED (code):** Query strings are tolerated but ignored. Unit tests use synthetic placeholders (e.g. token/signature-like query values on `example.test`/`example.invalid` hosts) and confirm classification uses only the path/filename. **UNCONFIRMED (provider):** Whether real served URLs carry expiry/signature parameters and what their validity window is — this cannot be established without inspecting a live URL, which this milestone forbids. |
| 3 | Known TTL? | **VERIFIED:** None in CineFlow — no TTL, timestamp, refresh token, or invalidation exists in the resolution/playback path. **UNCONFIRMED:** Provider-side TTL, if any. |
| 4 | Can the source be refreshed by resolving again through the existing WebView pipeline? | **VERIFIED:** Yes, in the foreground route. `PlayerPlaceholderScreen.kt:248-282` provides `startResolution(forceRestart = true)` via Retry; `AttachedVidcoreCaptureHost` creates a new session per `runToken`. The standalone `VidcoreWebViewSourceCapture` can also perform a new capture with app context. |
| 5 | Does refresh require the original route, active WebView, or user action? | **VERIFIED:** The production path requires an active Compose route, an attached/sized WebView (`AttachedVidcoreCaptureHost.kt:81-94`), and a user Retry action. The standalone capture creates its own WebView on the main thread and destroys it afterward (`VidcoreWebViewSourceCapture.kt:36-119`). There is **no** background/headless refresh mechanism. |
| 6 | Do source and request config remain available after route disposal? | **VERIFIED:** The resolved URI lives only in route-scoped Compose state and `RoutePlaybackController.currentSourceKey`, both cleared on disposal (`RoutePlaybackController.kt:501-526`); the WebView is destroyed (`AttachedVidcoreCaptureHost.kt:96-104`). The static request properties remain available app-wide because they are build-time constants. |
| 7 | Could a background download continue after WebView/route disposal? | **VERIFIED:** No CineFlow component supports this today — resolution is coupled to a live WebView and there is no download component. Media3's `DownloadManager` could run independently, but obtaining a *fresh* source still requires the WebView pipeline. **UNCONFIRMED:** Whether the provider permits such background retrieval/storage at all. |
| 8 | Could a failed download safely request a fresh authorized source? | **VERIFIED:** The foreground mechanism for a fresh capture exists (Retry above). No download code exists to call it. **PROPOSAL:** A future coordinator would have to re-resolve from stable identity (`PlaybackRequest` / `VidcoreSourcePageUrlBuilder`) rather than reuse an expired URI — but only after authorization is settled. |
| 9 | Reusability assumption | **VERIFIED:** Reuse after foreground success is **not** established. The code discards the URI at route end and has no way to test continued validity. The D1 instruction "do not assume a source is reusable just because it worked during foreground playback" is upheld. |

---

## 4. Required request configuration assessment (Phase 3)

| Item | Finding |
|---|---|
| Which headers are applied | **VERIFIED:** `playback/player/VidcorePlaybackHeaders.kt:9-17` defines a static map with two properties: a Referer-style origin value and a User-Agent-style value (values intentionally not reproduced). `VidcoreHlsMediaSourceFactory.kt:43-45` applies them to the dedicated `DefaultHttpDataSource.Factory` for playback; cross-protocol redirects are disabled (`...:45`). |
| Whether they are *required* for authorized playback | **UNCONFIRMED:** The code always sends them, but no provider documentation or written statement confirms they are authorization credentials or that they are sufficient for later/delayed requests. |
| Origin | **VERIFIED:** Hard-coded build-time constants in app source; **not** dynamically obtained, **not** captured from WebView responses, **not** per-source. |
| Static or dynamic | **VERIFIED:** Static. No cookie jar, token exchange, authorization header, or signed-parameter generation exists in this path. |
| Can they be supplied to Media3 download upstream `DataSource.Factory`? | **VERIFIED (API):** Yes — `DownloadManager(context, databaseProvider, cache, upstreamFactory, executor)` and `DownloadHelper.Factory.setDataSourceFactory(...)` accept a `DataSource.Factory`; a `DefaultHttpDataSource.Factory` with these request properties would fit. This is an API capability, **not** permission to use it. |
| Can request configuration be stored safely? | **VERIFIED:** Static constants can be rebuilt in code; no credentials exist to store. **PROPOSAL:** Keep construction in one internal component; never persist cookies/tokens/sensitive headers, never put them in notifications, UI state, or logs. |
| Does provider policy permit retaining credentials for background work? | **UNCONFIRMED:** No policy found. If a future source requires credentials that cannot be legitimately retained, background downloading is **unsupported** for that source. |

**Finding:** No credential-retention problem exists in the current configuration (headers are static), but there is also **no authorization** for using them to store content. Technical supply path ≠ permission.

---

## 5. Background-download feasibility

| Aspect | Finding |
|---|---|
| Media3 APIs | **VERIFIED:** Present in resolved artifacts (D1 §2); no new artifact needed. |
| Durable source of truth | **UNCONFIRMED / unsupported today:** Only a transient WebView-derived URI exists; no stable, provider-sanctioned source reference is available. |
| Source refresh for a background job | **VERIFIED:** Not supported — refresh needs an active route/WebView and a user action. |
| Foreground service / notification | **VERIFIED:** None exists; would be required for long-running work, but must not be built while blocked. |
| Policy/authorization gate | **UNCONFIRMED — IMPLEMENTATION BLOCKED.** |

**Conclusion:** Even if the Media3 mechanics are feasible, background downloading of VidCore-served content is **not authorized and not reliably sourceable** at this time.

---

## 6. Decision matrix

| Requirement | Result |
|---|---|
| Explicit offline-download authorization | **Unconfirmed** |
| HLS source lifetime known | **No** |
| Source refresh supported | **No** (background/headless); foreground-only refresh exists |
| Background request configuration safe | **Unknown** (static headers are safe in principle; provider permission unknown) |
| Persistent storage authorized | **Unknown** |
| Offline playback technically feasible | **Conditional** (Media3 APIs exist, but cache stability across URI changes and permission are unresolved) |

No row equates technical feasibility with permission.

---

## 7. Remaining unknowns

1. **[UNCONFIRMED]** Whether `vidcore.io` publishes any Terms of Service at a path not reachable through the SPA or search indexing (e.g., a PDF, Discord-pinned document, or API-served legal text).
2. **[UNCONFIRMED]** Whether the provider grants developers/rights holders explicit offline-storage rights, and to whom.
3. **[UNCONFIRMED]** Real resolved-URL validity window, presence/meaning of signed query parameters, and whether links are session-bound.
4. **[UNCONFIRMED]** Whether any title uses DRM or encrypted HLS requiring an offline license.
5. **[UNCONFIRMED]** Whether the static Referer/User-Agent configuration remains valid for delayed/background requests.
6. **[UNCONFIRMED]** Whether normal playback buffering/cache behavior is treated by the provider as permitted transient caching only.
7. **[UNCONFIRMED]** Full content of the MPA submission snippet referenced in §1.3 (PDF could not be parsed).
8. **[PROPOSAL]** Whether an alternative, explicitly licensed source architecture could supply CineFlow's Downloads feature without touching VidCore.

---

## 8. Recommended next milestone

**Outcome B — Authorization unconfirmed.** Keep the VidCore download path **blocked**.

Required before any implementation:

1. **Written confirmation from the provider** (or the rights holder for the specific content) that explicitly permits persistent offline download, storage, and playback of the served content by CineFlow, including the intended retention period and any geographic/account restrictions.
2. **Official documentation or written statement** covering link lifetime, any supported refresh/renewal mechanism, and whether background retrieval is permitted.
3. **Confirmation that no title requires DRM/offline licensing** that CineFlow cannot lawfully obtain.
4. If confirmation is not obtainable, treat VidCore as **unsupported for offline storage** and scope a separate milestone for an alternative authorized source (e.g., a licensed/download API or user-provided, rights-cleared media) — **do not** build a VidCore download path or workaround.

`PROPOSAL — D3 (only after the gate opens):** plan the metadata/storage/Media3 milestones described in D1 §9; no implementation during D2.

---

## 9. Explicit implementation gate

> **IMPLEMENTATION GATE: CLOSED.**
>
> Classification: **`UNCONFIRMED — IMPLEMENTATION BLOCKED`**
>
> No offline-download code, Media3 download wiring, foreground service, manifest change, dependency change, storage component, UI action, or media download may be added for VidCore-served content until the written authorization and technical-lifetime items in §8 are reviewed and **explicitly approved**.
>
> This report does not authorize any implementation. **STOP.**

---

## Compliance statement

- Only CineFlow and public, non-media web pages were inspected; OneTV and DirectStreamPlayer were untouched.
- No source, Gradle, manifest, resource, dependency, or APK was modified, added, built, or installed.
- No media was downloaded; no stream URL, playlist, or protected resource was fetched.
- No DRM, authentication, TLS, anti-bot, access-control, or provider-policy bypass was attempted.
- No actual playback URL, query string, header value, cookie, token, or authorization data appears in this report.
- The only project file created is this report: `D2-VIDCORE-DOWNLOAD-AUTHORIZATION-SOURCE-LIFETIME-REPORT.md`.
