# D1 — CineFlow Offline Downloads Architecture Audit Report

**Project:** `C:\Users\PC\Documents\Default Project\CineFlow` — package `com.cineflow.app`
**Milestone type:** Read-only architecture and feasibility audit. **No implementation.**
**Date:** 2026-11-26
**Declared configuration (verified):** `minSdk 29`, `targetSdk 37`, `compileSdk 37`, JVM 17, Compose, Media3 `1.12.0-beta01`.

## Scope and method

Inspection was confined to CineFlow. OneTV and DirectStreamPlayer were not inspected or changed. No source file, Gradle file, manifest, or resource was modified. No dependency was added, no APK was built or installed, no media was downloaded, and no TLS/authentication/access-control protection was weakened. APIs were checked against the **actually resolved** Media3 artifacts in the local Gradle cache (`.pom`, `-sources.jar`, and compiled `classes.jar` inside the `.aar` files), not guessed from documentation.

**Evidence labels used throughout:**
- **[VERIFIED]** — directly observed in CineFlow source/config or in the resolved Media3 artifacts.
- **[ASSUMPTION]** — engineering inference or platform knowledge, not proven by this repository.
- **[PROVIDER CONFIRMATION REQUIRED]** — can only be decided by the content/service provider or an authorized, sanitized runtime check.
- **[PROPOSAL]** — recommendation for a later milestone; nothing here is implemented.

No actual playback URL, Referer value, User-Agent string, cookie, token, signed parameter, or authorization data is reproduced in this report.

---

## 0. Executive summary

| Question | Answer |
|---|---|
| Are Media3 offline APIs available at the resolved version? | **Yes.** `DownloadManager`, `DownloadService`, `DownloadRequest`, `DownloadIndex`, `SimpleCache`, `CacheDataSource`, `HlsDownloader`, and notification/scheduler helpers are all compiled into the already-resolved `media3-exoplayer`, `media3-datasource`, `media3-database`, and `media3-exoplayer-hls` artifacts. **No separate Media3 "download" artifact was found in the cache, and none is required for these APIs at this version.** [VERIFIED] |
| Can the current HLS source be handed to Media3 downloads? | **Technically yes, transiently** — a `DownloadRequest` can carry the resolved URI and headers can be injected through the upstream `DataSource.Factory`. But the URI is an in-memory, WebView-derived value with no known lifetime and no persistence, so it **cannot be the durable source of truth** for a download. [VERIFIED + ASSUMPTION] |
| Is offline storage authorized? | **Unknown.** Nothing in CineFlow establishes that the provider permits storing or redistributing its HLS content, nor how long a resolved link remains valid. This is the **gating question** and must be answered before implementation. [PROVIDER CONFIRMATION REQUIRED] |
| Can offline playback reuse the player route? | **Only with a small internal change.** The existing route always performs live WebView source resolution and has no local-file/cache branch. A cache-backed media-source path must be added inside the playback layer; the player UI/navigation route itself can be reused. [VERIFIED + PROPOSAL] |
| Recommended next step | **Stop after this audit.** Run a narrowly scoped, read-only provider-authorization and link-lifetime verification (D2) before any download code is written. [PROPOSAL] |

**Overall feasibility verdict:** technically feasible with the resolved Media3 version and a modest app-private storage layer; **blocked, not by APIs, but by unresolved provider authorization and source-URL lifetime questions.** Any implementation that ignores those questions risks persisting content or links the provider did not authorize for offline storage. This audit does not attempt to circumvent DRM, access controls, expiring links, or provider restrictions.

---

## 1. Existing playback architecture findings (Phase 1)

### 1.1 Source resolution path — verified facts

| Class / file | Verified behavior |
|---|---|
| `playback/source/PlaybackSourceResolutionResult.kt:9-16` | Sealed interface. `Resolved` holds **only** `sourceUri: URI` and is documented "In-memory only." `Failed` carries a typed safe error; `Cancelled` is distinct. |
| `playback/source/PlaybackRequest.kt:11-20`, `MoviePlaybackRequest.kt:13-26`, `SelectedEpisode.kt:14-34` | Handoff models carry validated TMDB identity and safe display metadata only; explicitly no stream URLs, source-page URLs, headers, cookies, tokens, or secrets. `SelectedEpisode` carries `tvShowId`, `seasonNumber`, `episodeNumber`, `episodeId`. |
| `playback/source/VidcoreSourcePageUrlBuilder.kt:13-33` | Builds the provider source-page URI from validated IDs only (`movieId`, or `tvId`/`seasonNumber`/`episodeNumber`). This is the stable, re-derivable identity input for any future re-resolution. |
| `playback/source/VidcorePlaybackSourceResolver.kt:20-45` | Serialized via `Mutex`; builds source-page URI, runs capture, maps `Outcome` to typed result. Catches `CancellationException` separately. |
| `playback/source/VidcoreWebViewSourceCapture.kt:26-119` | Standalone path: creates a `WebView` on the main thread, passively observes `.m3u8` requests/JS, resolves on `HlsCandidateEvaluator` evidence, then **destroys the WebView** in cleanup. 30 s timeout. No header capture; TLS handling left at platform defaults. |
| `playback/source/VidcoreWebViewCaptureSession.kt:40-207, 302-417` | Attached-host path: `attach()`/`startNavigation()`, 15 s timeout, `completeMasterResolved()` delivers the URI once. After master handoff, observation/discovery stays alive until `stop()`/`cancel()`. Teardown stops loading, navigates to blank, removes JS interface/listener, clears discovery state; the host owns WebView destruction. |
| `playback/source/HlsCandidateEvaluator.kt:23-78` | Accepts only HTTP(S) URLs whose **path ends in `.m3u8`**. Master classification is a conservative filename heuristic (name contains "master"). **No expiry, signature, session, or validity parsing exists.** |
| `ui/player/AttachedVidcoreCaptureHost.kt:32-159` | Compose host keeps an attached-but-invisible WebView (1 dp, alpha 0). Navigation starts only once the view is attached, parented and sized. Session stops on disposal; WebView is destroyed when the host leaves composition. |
| `ui/player/PlayerPlaceholderScreen.kt:130-131, 331-403` | Production player path uses `AttachedVidcoreCaptureHost`. The `resolver` parameter is unused ("retained for call-site compatibility"). On `Resolved`, the URI is handed directly to `controller.startPlayback(result.sourceUri)`; the capture session is deliberately kept alive after handoff for subtitle discovery. |

### 1.2 Player preparation path — verified facts

| Class / file | Verified behavior |
|---|---|
| `playback/player/CineFlowExoPlayerFactory.kt:19-40` | Creates a fresh, plain `ExoPlayer` with audio focus / noisy-output handling. Does not configure sources, headers, or items. |
| `playback/player/RouteScopedExoPlayerSession.kt:20-63` | At most one player per route; explicit acquire/release; no singleton, no Activity/View references; release is terminal and idempotent. |
| `playback/player/VidcorePlaybackHeaders.kt:9-17` | Static, build-time constants applied only to the dedicated playback HTTP data source. **Not captured from the WebView response**, not per-source, not stored alongside the URI, not logged. (Values intentionally omitted from this report.) |
| `playback/player/VidcoreHlsMediaSourceFactory.kt:43-62, 121-145` | `DefaultHttpDataSource.Factory` with those static request properties; `setAllowCrossProtocolRedirects(false)`. Media item has MIME type `APPLICATION_M3U8`; external subtitles are attached as normal subtitle configurations. |
| `playback/player/RoutePlaybackController.kt:88-99, 225-278` | `startPlayback(URI)` converts the URI to a `String` key, then `prepareInternal()` acquires the route player, builds a media source through the factory, `stop()`/`clearMediaItems()`, `setMediaSource()`, `prepare()`. Source preparation and playback are **owned by the current route player session**. |
| `RoutePlaybackController.kt:485-526` | Pause/play/seek/release operate on that same player; release removes the listener, stops/clears the player and releases the session. |
| `PlayerPlaceholderScreen.kt:303-315, 339-351` | On `ON_PAUSE`/`ON_STOP` the player is paused and **never auto-resumed**; route disposal stops capture and releases playback. |

### 1.3 Answers to the eight Phase 1 questions

1. **Where the resolved HLS master URI becomes available.** **[VERIFIED]** It appears in-memory as `PlaybackSourceResolutionResult.Resolved.sourceUri`, is delivered to the `AttachedVidcoreCaptureHost.onResult` callback in `PlayerPlaceholderScreen.kt:370-384`, and is passed to `RoutePlaybackController.startPlayback(URI)`, which reduces it to a `String` key. It is never written to storage, UI state, or logs.

2. **Whether request headers are retained alongside the resolved URI.** **[VERIFIED] No.** The result type carries only the URI. Headers are a fixed set of static constants applied by `VidcoreHlsMediaSourceFactory` to its own `DefaultHttpDataSource.Factory`. There is no per-response header capture, no header/URI association, and no header persistence.

3. **How long the captured source and its headers remain valid.** **[VERIFIED]** The code contains **no TTL, expiry parsing, refresh, or invalidation** for the captured URI; headers are static and have no expiry concept. **[ASSUMPTION]** A provider-generated `.m3u8` URL may carry time-limited or session-bound parameters. **[PROVIDER CONFIRMATION REQUIRED]** Actual validity window, renewal semantics, and whether the static headers remain sufficient for a later, delayed download.

4. **Whether the source can be handed to another component safely.** **[VERIFIED]** An in-process, in-memory handoff already exists (capture → controller). The value is a plain `URI`/`String` and could be passed to a download coordinator while live. **[PROPOSAL]** It must be treated as ephemeral: never persisted as the durable source of truth, never placed in `SavedItem`, navigation state, notifications, or logs. Any durable record should be keyed by stable identity (`MoviePlaybackRequest`/`SelectedEpisode`) and re-resolved when work actually starts.

5. **Whether source preparation and playback are coupled to the current player session.** **[VERIFIED] Yes.** `RoutePlaybackController.prepareInternal()` acquires the route-scoped player and prepares the media source on it. There is no decoupled "source preparation" component that a downloader could reuse. Media3 `DownloadManager` is independent of any `ExoPlayer`, so download work does not require this coupling — but the source *resolution* capability currently lives inside the player route's Compose host.

6. **Whether the current source can be used by Media3's offline download APIs without recreating or modifying the source URL.** **[VERIFIED]** At the API level, yes: `DownloadRequest.Builder(id, uri)` plus `mimeType`/`streamKeys`, with headers injected through the `DataSource.Factory` given to `DownloadManager`. No URL rewriting is needed to *start* such a download. **[ASSUMPTION]** For a *persistent, resumable* download, re-resolution is unavoidable because the URI is transient; only the identity can be persisted. Cache addressing depends on the URI (see §2.6), so a changed URI may not hit cached content.

7. **Whether source resolution requires the WebView to remain alive.** **[VERIFIED] Yes, during resolution.** The attached host requires a live, attached, sized WebView; `VidcoreWebViewCaptureSession` keeps discovery alive after master handoff and tears down at route end. The standalone `VidcoreWebViewSourceCapture` creates and destroys its own WebView per capture. Neither path yields a source that remains resolvable after the WebView is gone.

8. **What happens when a source URL expires or becomes invalid.** **[VERIFIED]** There is no explicit expiry handling. A failed fetch surfaces through Media3 as a generic `PlaybackUiState.PlaybackFailed(...)` message (`RoutePlaybackController.kt:305-308, 550-574`); the user can Retry, which performs a fresh capture. **[ASSUMPTION]** A download that started from an expired URI would fail with a download error rather than silently succeed; automatic refresh is not implemented anywhere.

---

## 2. Media3 download API findings (Phase 2)

### 2.1 How this was verified

Resolved artifacts in `C:\Users\PC\.gradle\caches\modules-2\files-2.1\androidx.media3\` at version `1.12.0-beta01` were inspected via `-sources.jar` and the `classes.jar` embedded in each `.aar`. Both source declarations and compiled bytecode classes were confirmed.

**Important correction to a common assumption:** there is **no `media3-download` artifact in the resolved cache**, and the offline classes are not missing. At this version they are packaged inside `media3-exoplayer` (package `androidx.media3.exoplayer.offline`), with HLS segment downloading inside `media3-exoplayer-hls` and cache primitives inside `media3-datasource`. Adding a new Media3 artifact is therefore **not required** to obtain these APIs. [VERIFIED]

### 2.2 Components present

| Component | Status / verified location |
|---|---|
| `DownloadManager`, `DownloadIndex`, `WritableDownloadIndex`, `DefaultDownloadIndex`, `Download`, `DownloadProgress`, `DownloadRequest`, `DownloadService`, `DownloadNotificationHelper`, `DownloadHelper`, `DefaultDownloaderFactory`, `SegmentDownloader`, `ProgressiveDownloader` | **Present** in compiled `media3-exoplayer-1.12.0-beta01.aar` under `androidx/media3/exoplayer/offline/`. |
| `HlsDownloader` and `HlsDownloader.Factory` | **Present** in compiled `media3-exoplayer-hls-1.12.0-beta01.aar` under `androidx/media3/exoplayer/hls/offline/`. |
| `SimpleCache`, `CacheDataSource`, `CacheKeyFactory`, `CacheEvictor`, `LeastRecentlyUsedCacheEvictor`, `ContentMetadataMutations` | **Present** in compiled `media3-datasource-1.12.0-beta01.aar` under `androidx/media3/datasource/cache/`. |
| `DatabaseProvider` (needed by `DefaultDownloadIndex`/`SimpleCache`) | **Present** transitively via `media3-database-1.12.0-beta01` (declared in the `media3-exoplayer` POM). |
| `PlatformScheduler`, `Requirements`, `RequirementsWatcher`, `Scheduler` | **Present** in `media3-exoplayer` under `androidx/media3/exoplayer/scheduler/`. No WorkManager-backed scheduler artifact was found in the cache. |
| App-side wiring (service subclass, manifest `<service>`, notification channel, coordinator, metadata store, UI) | **Absent** — must be written in later milestones. [VERIFIED] |

### 2.3 Verified API details that constrain the design

- **`DownloadRequest.Builder(String id, Uri uri)`** exposes `setMimeType`, `setStreamKeys`, `setKeySetId`, `setCustomCacheKey`, `setData(byte[])`, `setTimeRange`, `setByteRange`. **There is no header parameter.** `customCacheKey` is validated to be `null` for DASH/HLS/SS. `id` is the durable key used by the index. [VERIFIED]
- **`DownloadManager(Context, DatabaseProvider, Cache, DataSource.Factory upstreamFactory, Executor)`** builds a `DefaultDownloadIndex` and a `DefaultDownloaderFactory` over a `CacheDataSource.Factory` whose upstream is `upstreamFactory`. Default requirements are `Requirements.NETWORK`; `downloadsPaused` starts `true`. Public controls include `addDownload`, `removeDownload`, `setStopReason`, `setRequirements`, `setMaxParallelDownloads`, `setMinRetryCount`, `getDownloadIndex`, `addListener`. [VERIFIED]
- **`DownloadHelper.Factory.setDataSourceFactory(...)`** and `DownloadHelper.getDownloadRequest(...)` are the sanctioned way to build a request with a custom upstream data source (and therefore headers) and selected stream keys. `DownloadHelper` also defines `LiveContentUnsupportedException` — live content is not downloadable. [VERIFIED]
- **`DefaultDownloaderFactory`** resolves segment downloaders reflectively (`androidx.media3.exoplayer.hls.offline.HlsDownloader$Factory`) and throws `IllegalStateException("Module missing for content type …")` if the module is absent. The HLS module **is** present. Its source notes a ProGuard-rule coupling; app minification is currently disabled (`build.gradle.kts:61-67`), so this is a future consideration only if minify is enabled. [VERIFIED]
- **`DownloadService(int foregroundNotificationId, …)`** requires subclass implementations of `getDownloadManager()`, `getScheduler()` (nullable), and `getForegroundNotification(...)`; it exposes static `sendAddDownload`, `sendRemoveDownload`, `sendRemoveAllDownloads`, `sendResumeDownloads`, `sendPauseDownloads`, `sendSetStopReason`, `sendSetRequirements`. A real service declaration and notification are therefore mandatory for foreground operation. [VERIFIED]
- **`HlsDownloader`** expands a multivariant (master) playlist into media playlists and segments, respects `StreamKey` selection and time ranges, and treats full-segment encryption key URIs as additional downloadable segments. No offline DRM license acquisition is performed by this class. [VERIFIED]

### 2.4 Answers to the six Phase 2 questions

1. **Which download components are already present.** All core Media3 components in §2.2 are present in the resolved artifacts. None are wired into CineFlow source. [VERIFIED]

2. **Which components would need to be added.** **[PROPOSAL]** App-owned: a singleton `DownloadManager`/`SimpleCache` holder, a `DownloadService` subclass, a notification channel + strings/icon, a manifest `<service>` declaration, a download metadata repository, a coordinator that converts identity → resolved URI → `DownloadRequest`, a state observer, a Downloads screen/ViewModel, and detail-screen actions. **No new Media3 artifact is required** for the core path; a WorkManager dependency is optional and only justified for deferred retries/cleanup, not for the transfer itself.

3. **Whether the current HLS source can be represented as a persistent download request.** **[VERIFIED]** Structurally yes (`DownloadRequest(id, uri)`, MIME hint `APPLICATION_M3U8`, optional `StreamKey`s). **[ASSUMPTION/PROVIDER CONFIRMATION REQUIRED]** It is only *durable* if the resolved URI remains usable for the whole download and for later verification. Because the URI is transient and no validity metadata exists, the durable request should be reconstructed on demand from stable identity, not stored as a permanent literal. [VERIFIED]

4. **How download request headers would be supplied securely.** **[VERIFIED API]** Through the upstream `DataSource.Factory` supplied to `DownloadManager`/`DownloadHelper` (e.g., a `DefaultHttpDataSource.Factory` with `setDefaultRequestProperties(...)` derived from the existing playback constants). **[PROPOSAL]** Keep header construction in one internal component; never put values in `DownloadRequest.data`, persisted metadata, UI state, notifications, or logs. Do not capture or replay cookies/authorization headers from WebView traffic, and do not alter TLS verification.

5. **Whether the provider's stream format and access restrictions permit offline storage.** **[VERIFIED]** The stream is passively observed HLS (`m3u8`); no DRM scheme, license server, or access-control metadata is visible in CineFlow. **[PROVIDER CONFIRMATION REQUIRED]** Whether storage/caching is permitted, whether links expire, whether headers alone are sufficient later, and whether any stream is DRM-protected. If a source does not permit offline storage, it must be classified **unsupported** rather than worked around. [VERIFIED]

6. **How downloaded HLS content would be read during offline playback.** **[VERIFIED API]** Through `HlsMediaSource` backed by a `CacheDataSource`/`SimpleCache`, with the same master URI and upstream headers used at download time; `CacheDataSource.FLAG_BLOCK_ON_CACHE` forces cache reads. **Default cache keys are `DataSpec.key` or the URI string** (`CacheKeyFactory.DEFAULT`), so URI stability directly affects cache hits. **[ASSUMPTION]** A stable cache-key strategy (or persisting and reusing the exact download URI when still valid) is required; a fresh, different URI from a new WebView capture may not find cached segments. This must be validated in a later milestone. [VERIFIED + ASSUMPTION]

---

## 3. Source URL and header lifetime considerations

| Aspect | Verified fact | Implication |
|---|---|---|
| Captured data | Master HLS URI only; no headers, cookies, tokens, or response metadata. | A download cannot reconstruct the full request context from the captured value alone. |
| Header source | Static constants in `VidcorePlaybackHeaders`, applied by `VidcoreHlsMediaSourceFactory`. | Headers are reproducible at any time from app code; they are not "captured" and do not expire in-app. [VERIFIED] |
| URI source | Passive observation of WebView requests / JS; classification by `.m3u8` path and filename heuristic. | The app never inspects playlist contents for expiry/session markers. |
| Lifetime metadata | None. No `expires=`, TTL, token timestamp, or refresh flow exists. | **[PROVIDER CONFIRMATION REQUIRED]** before persisting any URI. |
| Validity after WebView death | The session/WebView is torn down at route disposal; no guarantee the URI remains fetchable. | Re-resolve at actual download start using stable identity. |
| Expiry behavior | Generic playback failure + manual Retry (fresh capture). No automatic recovery. | A download must classify expiry as a retryable/terminal failure and re-resolve, not replay blindly. [PROPOSAL] |
| Persistence hygiene | Existing docs and code repeatedly state in-memory-only for resolved/subtitle URIs. | Preserve this invariant; download metadata should contain identity and cache keys, not raw URLs or headers. [VERIFIED] |

**Conclusion:** the pair `(resolved URI, static headers)` is sufficient for an immediate, in-session handoff. It is **not** a proven durable download recipe. Any architecture must (a) re-resolve using `PlaybackRequest` identity when a download actually starts, and (b) treat stored cache identity and URI validity as separate concerns. [VERIFIED + PROPOSAL]

---

## 4. Storage and persistence findings (Phase 3)

### 4.1 Verified current patterns

- **Watchlist storage** (`data/watchlist/SharedPreferencesWatchlistStorage.kt:13-30`): private `SharedPreferences` named with the app package + `.watchlist`, mode `MODE_PRIVATE`, one JSON-array string under a `.v1`-suffixed key; `commit()` (synchronous) with an `IOException` on failure. [VERIFIED]
- **Serialization** (`data/watchlist/WatchlistJson.kt:6-14`): kotlinx.serialization with `ignoreUnknownKeys = true`, strict leniency/null/coercion settings; no in-band schema version field. [VERIFIED]
- **Repository** (`data/watchlist/WatchlistRepository.kt:41-173`): `Mutex`-serialized, `Dispatchers.IO`, tolerant per-entry decode, dedupe/sort, and publishes to `StateFlow` only after a successful `commit()`. [VERIFIED]
- **`SavedItem`** (`domain/model/SavedItem.kt:5-42`): `@Serializable`; `contentType` enum (`MOVIE`/`TV`) is the only discriminator; fields are `contentId`, `title`, `addedAtMillis`, `posterPath`, `year`, `rating`. Composite key `movie:<id>` / `tv:<id>` is derived. **No season/episode IDs or numbers.** [VERIFIED]
- **Filesystem use:** only Coil's `cacheDir/image_cache` (`CineFlowApplication.kt:46-56`). No `filesDir`, external/shared storage, `FileProvider`, `MediaStore`, storage permission, Room, DataStore, or ContentProvider anywhere in `app/src/main`. [VERIFIED]
- **App initialization** (`CineFlowApplication.kt:20-77`): lazy, synchronized singletons for TMDB repository, Watchlist repository, and Coil image loader; **no `onCreate()` override**, notification setup, or lifecycle observers. [VERIFIED]
- **`allowBackup="false"`** (`AndroidManifest.xml:8`): no backup/restore path for existing data. In-place updates normally keep app-private data; clear data/uninstall erase everything. [VERIFIED + ASSUMPTION about platform behavior]

### 4.2 Proposals

- **Media location:** app-private internal storage under `filesDir` (e.g., `filesDir/downloads/media` for the Media3 `SimpleCache`, plus sidecars). Do **not** use `cacheDir` (system-evictable) and do **not** use external/shared storage without a documented user requirement. Consider `noBackupFilesDir` if backup behavior is ever revisited. [PROPOSAL]
- **Metadata store:** a separate `DownloadRepository` with a `DownloadStorage` seam mirroring Watchlist, with an explicit schema version and migration path (unlike Watchlist's key-suffix-only versioning). Store **relative** paths. [PROPOSAL]
- **Separate from `SavedItem`:** keep `SavedItem` as the bookmark snapshot. Downloads need state, byte counts, cache keys, file paths, and episode identity it does not have. Link logically via `movie:<id>` / `tv:<id>` keys. [PROPOSAL]
- **Movie association:** `contentType=MOVIE`, TMDB `movieId`, display snapshot from `MoviePlaybackRequest`. [PROPOSAL]
- **TV association:** `contentType=TV`, TMDB `tvShowId`, `seasonNumber`, `episodeNumber`, plus `episodeId` (all `Int` in TMDB models) in a composite key such as `tv:<show>:S<season>:E<episode>`; retain IDs to survive numbering changes. [PROPOSAL]
- **Missing/incomplete detection:** on startup and before playback, verify file existence, `length > 0`, recorded size/checksum; publish a temp-file → atomic rename → `COMPLETED` state transition, mirroring Watchlist's "persist before publish" rule. [PROPOSAL]
- **Storage usage:** sum verified completed file sizes plus sidecars, cross-checked by walking the app-private download directory; reconcile orphan files and missing files at startup. [PROPOSAL]
- **Deletion/cleanup:** mark deleting → stop any active transfer → delete files → remove metadata → prune empty dirs; keep both file and record in a recoverable state on failure; skip files referenced by a live playback session. [PROPOSAL]
- **Upgrade / clear data:** revalidate all records after upgrade; given `allowBackup=false`, document that downloads are intentionally not restored and disappear on clear data/uninstall. Do not silently flip `allowBackup`. [PROPOSAL]

---

## 5. Android background execution findings (Phase 4)

### 5.1 Verified current state

- **Manifest** (`AndroidManifest.xml:1-27`): only `INTERNET` is source-declared; one exported `MainActivity` with `configChanges`; `allowBackup=false`. **No `<service>`, `<receiver>`, `<provider>`, `foregroundServiceType`, or `POST_NOTIFICATIONS`.** [VERIFIED]
- **Merged debug manifest** (build outputs): `ACCESS_NETWORK_STATE` and `WAKE_LOCK` arrive from libraries; `androidx.startup.InitializationProvider` initializes `ProcessLifecycleInitializer`, but no CineFlow code observes it. Still no service. [VERIFIED]
- **No foreground service, notification channel, notification permission request, WorkManager, JobScheduler, or AlarmManager** anywhere in `app/src`. [VERIFIED]
- **App lifecycle:** no `onCreate()` in `CineFlowApplication`; `MainActivity.kt:10-20` only sets edge-to-edge + Compose content. [VERIFIED]
- **Player background policy:** `PlayerPlaceholderScreen.kt:303-315` pauses on `ON_PAUSE`/`ON_STOP` and never resumes automatically; route disposal releases the player and capture session. [VERIFIED]
- **Resources:** only navigation/catalogue/player/watchlist strings and theme; no notification/download strings or icons. [VERIFIED]

### 5.2 Proposals for Android 10+ (API 29+)

- **Vehicle:** Media3 `DownloadService` + `DownloadManager`. It gives FGS-backed continuity, persisted index, progress notification helpers, pause/resume/stop-reason semantics, and restart handling — all from the already-resolved library. Avoid a bare coroutine in a ViewModel (dies with process, violates background limits). WorkManager is a reasonable **companion** for deferred retries/cleanup, not for long HLS transfers. [PROPOSAL]
- **Foreground service:** declare the service with `android:exported="false"` and an appropriate `foregroundServiceType` (commonly `dataSync` for download/sync work — **verify exact requirement for `targetSdk 37` before implementation**). Create a dedicated low-priority notification channel and provide progress + pause/cancel actions via `DownloadNotificationHelper`/`getForegroundNotification()`. [PROPOSAL / platform detail to verify]
- **Android 13+ (API 33+) `POST_NOTIFICATIONS`:** request contextually when a user starts a download; degrade gracefully (in-app status remains authoritative if denied). [PROPOSAL / platform behavior]
- **Android 12+ (API 31+) FGS launch restrictions:** start downloads only from a foreground user action; do not auto-start an FGS from the background or on boot. [PROPOSAL / platform behavior]
- **Android 14+ (API 34+) FGS type permissions and data-sync quotas:** verify the current rules for the declared type before implementation; do not assume indefinite background transfer time. [PROPOSAL / platform detail to verify]
- **Process death / recovery:** rely on the Media3 download index as the durable queue; on app start, reconcile app metadata with `DownloadIndex` state, mark interrupted work paused/interrupted, and resume only on explicit user action or a documented policy. Verify partial files before declaring completion. [PROPOSAL]
- **Network/battery/storage:** default Media3 requirement is `NETWORK`; consider `setRequirements(...)` and companion constraint-gated retries for connectivity, low battery, and low storage. Cap parallel downloads; add free-space checks and size caps. [VERIFIED default + PROPOSAL]
- **Cancellation:** use `sendRemoveDownload`/`removeDownload`, delete partials and metadata, stop foreground state when the queue empties. [PROPOSAL]
- **Audit boundary:** no permission or service was added during this audit. [VERIFIED]

---

## 6. UI and navigation integration proposal (Phase 5)

### 6.1 Verified current structure

- **Bottom navigation** (`navigation/CineFlowDestination.kt:17-27`; `ui/CineFlowApp.kt:151-160, 169-193, 224-248`): five entries in order — Home, Movies, TvShows, Search, Watchlist. `CineFlowBottomBar` iterates `entries`, so a sixth enum entry is rendered automatically. Detail and player are overlays; the bottom bar is hidden while either is open. Centralized `BackHandler` handles player → details → top-level. [VERIFIED]
- **Movie action** (`ui/details/MovieDetailsScreen.kt:27-75`; `MovieDetailsPlaceholder.kt:151, 298-317, 400-428`): Play is a filled primary button using `MoviePlaybackRequest.from(details)`; `WatchlistSaveButton` is a neutral secondary sibling. [VERIFIED]
- **TV per-episode action** (`TvDetailsViewModel.kt:28-84`; `TvDetailsPlaceholderScreen.kt:107-165, 352-370, 909-1058`; `TvDetailsPresentation.kt:79-116`): `SelectedEpisode` is built by the ViewModel with season-membership validation; a sticky bar hosts the primary Play button; `EpisodeRow` already has a secondary action outside its selection click area. [VERIFIED]
- **Player entry** (`ui/navigation/PlayerNavigation.kt:8-42`; `CineFlowApp.kt:82-139`): `PlaybackRequest` + `PlayerOrigin` are validated and kept in memory; back restores the exact originating detail route. `PlayerPlaceholderScreen` carries safe display metadata only. [VERIFIED]
- **Reusable states** (`DetailStates.kt`, `CatalogueStates.kt`, `WatchlistScreen.kt:72-190`, `WatchlistSaveButton.kt`): existing patterns for loading/error/empty, operation-error banner, neutral secondary buttons, busy flags, and touch targets. A `AlertDialog` precedent exists in the player subtitle dialog. [VERIFIED]
- **No download UI/strings exist** anywhere in `app/src/main`. [VERIFIED]

### 6.2 Proposals (no UI changes made)

1. **Downloads destination:** add a sixth `CineFlowDestination` entry, string, and `when` branch rendering a `DownloadsScreen`; verify six-tab fit on the target device. Keep overlay/back logic untouched. [PROPOSAL]
2. **Movie download action:** thread an `onDownload(MoviePlaybackRequest)` callback beside `onPlay`; add a neutral secondary button near Play/Watchlist; reuse `MoviePlaybackRequest.from(details)` as identity only; drive state from download repository with busy/saved-after-persist semantics. [PROPOSAL]
3. **Episode download action:** add `onDownloadEpisode(SelectedEpisode)` through the existing TV detail chain; place the control outside the row's selection click area (mirroring the description button), keyed by the stable episode key; use the ViewModel's validated handoff, not a row-local reconstruction. [PROPOSAL]
4. **Progress/status:** immutable per-item state (`QUEUED`, `DOWNLOADING(progress)`, `PAUSED`, `COMPLETED`, `FAILED`, `REMOVING`) rendered with existing progress/states components; only safe metadata and percentages/bytes; stable item keys and semantics. [PROPOSAL]
5. **Pause/resume/cancel/delete:** row actions plus notification actions; busy guards; confirmation dialog for delete; retry only when allowed. [PROPOSAL]
6. **Offline playback entry:** preferred path is Downloads item → existing detail screen → existing Play → existing `openPlayer`, preserving `PlayerOrigin` and back restoration. If direct entry is required, extend `PlayerOrigin` with a Downloads variant and wire `openPlayer`/`backFromPlayer` symmetrically. **Do not add a second player screen, resolver, or local-file branch in UI**; resolve any local/cache URI inside the playback layer. [PROPOSAL]
7. **States:** empty / loading / error+retry / storage-full with neutral copy; keep the library local-first so it renders without network, like Watchlist. Distinguish connectivity-offline from storage-full. [PROPOSAL]

---

## 7. Security and provider-authorization limitations

- **[VERIFIED]** Current code keeps TLS validation at platform defaults; SSL errors are cancelled, not overridden (`VidcoreWebViewCaptureSession.kt:401-415`; `VidcoreWebViewSourceCapture.kt:192-194`). No certificate/trust/DNS weakening exists.
- **[VERIFIED]** Headers are static, narrowly scoped to the playback data source, and never logged or persisted; resolved URIs are in-memory only. Existing project reports consistently enforce the same hygiene.
- **[VERIFIED]** Handoff models explicitly forbid URLs, tokens, cookies, and headers. No Authorization data exists in the download-relevant path.
- **[PROVIDER CONFIRMATION REQUIRED]** Whether CineFlow is authorized to download, store, and play back this provider's HLS content offline; whether the fixed header set remains valid for later requests; whether links are time-limited; whether any titles are DRM-protected; and whether segment caching is permitted by the provider's terms.
- **[VERIFIED / constraint]** If a stream is DRM-protected, Media3's `DownloadRequest.keySetId` and a lawful offline license flow would be required — not available today. If offline storage is not permitted, the title must be reported as **unsupported**; do not attempt to bypass DRM, licensing, anti-bot measures, expiring links, or access controls.
- **[PROPOSAL]** Never capture or replay cookies/authorization headers from WebView traffic; never embed credentials in notifications, persisted metadata, UI state, or reports; keep the existing "no sensitive data in logs/UI" convention.

---

## 8. Recommended architecture

### 8.1 Smallest maintainable component set

| # | Component | Responsibility | Key constraint |
|---|---|---|---|
| 1 | **DownloadCoordinator** (app/domain layer) | Validate `PlaybackRequest`/identity → resolve a fresh source through the existing capture capability → build `DownloadRequest` → dispatch via `DownloadService.sendAddDownload`. | Source resolution stays behind the existing boundary; URI never stored as durable truth. |
| 2 | **CineFlowDownloadService** (`: DownloadService`) + singleton `DownloadManager`/`SimpleCache` holder | Own FGS lifecycle, notification, Media3 queue, pause/resume/stop reasons, progress. | Manifest service + channel; no new Media3 artifact. |
| 3 | **DownloadCatalogRepository** + `DownloadStorage` seam | Durable metadata keyed by stable content identity; file validation, usage, safe deletion, relative paths, schema version. | Separate from `SavedItem`; app-private `filesDir`; no external storage. |
| 4 | **DownloadStateObserver** | Flow combining `DownloadManager` listener/index with catalog reconciliation; exposes safe UI snapshots. | No URLs/headers/paths in state. |
| 5 | **Offline playback adapter** (inside existing playback layer) | Build an HLS media source backed by `CacheDataSource`/`SimpleCache` with the same URI/headers; let the existing player route play it. | Small branch in the playback layer; **no second player**, no `PlaybackRequest` change. |
| 6 | **UI / ViewModel** | Downloads screen, detail-screen actions, progress/controls/states. | Additive only; existing Movies/TV/player behavior unchanged. |

Textual flow: `Details action → DownloadCoordinator → (identity → resolve → DownloadRequest) → DownloadService → DownloadManager → SimpleCache(filesDir)`. Playback: `Downloads item → details → existing player route → cache-backed media source (same cache/URI/headers)`.

### 8.2 Required changes (all deferred to later milestones)

- **Dependencies:** none new for the core path — Media3 `exoplayer`, `exoplayer-hls`, `datasource`/`database` (transitive) already resolve the needed APIs; keep all Media3 artifacts at the same `1.12.0-beta01` version. Optional WorkManager only if deferred retries are justified. [VERIFIED + PROPOSAL]
- **Manifest:** add a non-exported `<service>` for the download service with the appropriate `foregroundServiceType` (verify for `targetSdk 37`). No storage permission needed. [PROPOSAL]
- **Storage components:** `SimpleCache` under `filesDir/downloads/media`, metadata JSON/shared-prefs with explicit version, cleanup/reconciliation on startup. [PROPOSAL]
- **Navigation:** sixth destination + `DownloadsScreen`; optional `PlayerOrigin.Downloads` variant only if direct offline playback is required. [PROPOSAL]
- **Security/provider:** hard gate on provider authorization and link lifetime; unsupported classification when storage is not permitted; no security relaxations. [PROVIDER CONFIRMATION REQUIRED]
- **Failure/recovery cases:** expired URI → re-resolve/retry; network loss → Media3 requirements + bounded retry; process death → index reconciliation, no silent auto-resume; expired/partial file → invalidate and re-download; storage full → distinct state and cleanup; cancellation → remove files/metadata; upgrade → revalidate records; clear data → documented loss. [PROPOSAL]
- **Can offline playback reuse the existing player route safely?** **[VERIFIED]** Not *as-is*: the route always builds a provider source-page URI from the request and starts WebView resolution, with no local/cache branch. **[PROPOSAL]** Reuse the route and UI, but add an internal source-selection branch in the playback layer (resolved-live URI vs. cached URI) and configure `CacheDataSource` there. Keep `PlaybackRequest`, `PlayerRoute`, and saved navigation state free of local file URIs.

---

## 9. Phased implementation plan

Each milestone is small and independently verifiable. **No milestone below writes media to disk or downloads content until D2 authorization is confirmed.**

| Milestone | Scope | Verification (no media download unless noted) | Gate |
|---|---|---|---|
| **D2 — Authorization & link-lifetime verification** | Read-only, sanitized determination of provider permission to store content, expiry/session behavior of resolved links, and DRM presence. Do not expose raw URLs/headers. | Written decision record: permitted / not permitted / unknown per content class. | **HARD STOP for all later milestones** if storage is not authorized. |
| **D3 — Download metadata data layer** | Model, storage seam, repository with versioning, identity keys, file validation, usage/cleanup logic; unit tests. | JVM tests for keys, migration, incomplete-file detection, deletion ordering; no UI, no service. | D2 = permitted. |
| **D4 — Media3 download plumbing** | Singleton `SimpleCache` + `DownloadManager` holder, `DownloadService` subclass, notification channel/strings, manifest `<service>`; request/header factory unit tests with fakes. | Compiles; service declaration verified; tests assert headers flow only through upstream `DataSource.Factory`; no real transfer. | D3 complete. |
| **D5 — Source→download bridge** | Coordinator using existing identity → capture → `DownloadRequest`; re-resolution policy and expiry classification; tests with a fake resolver. | Tests cover transient URI, re-resolve, cancellation, and unsupported classification; no persisted URI. | D4 complete. |
| **D6 — Downloads UI & detail actions** | Sixth destination, `DownloadsScreen`, ViewModel/state, movie + episode actions, progress/controls/states. | Compose tests for states/actions; existing Movies/TV/player behavior unchanged. | D5 complete. |
| **D7 — Offline playback integration** | Cache-backed media-source branch inside existing playback layer; reuse existing route; cache-key stability validation. | Device verification: offline launch from Downloads, seek, pause/resume, exit/back restoration; cache hits after URI change assessed. | D2 link lifetime understood. |
| **D8 — Hardening & device verification** | Process death, network loss, storage-full, cancellation, upgrade/clear-data, six-tab fit, cleanup. | Sanitized device report; no URLs/tokens in artifacts. | D7 complete. |

---

## 10. Risks, unknowns, and unresolved questions

| Item | Classification | Why it matters / who decides |
|---|---|---|
| Provider authorization to download/store HLS content | **[PROVIDER CONFIRMATION REQUIRED]** | Legal/terms and product gate; without it the feature must be classified unsupported. |
| Resolved-link lifetime, signing, and renewal | **[PROVIDER CONFIRMATION REQUIRED]** | Determines whether a download can start/finish and whether a cached item can be revalidated later. |
| DRM / offline license requirements | **[PROVIDER CONFIRMATION REQUIRED]** | `DownloadRequest.keySetId` implies a lawful license flow; no such flow exists today. |
| Cache-key stability when URI changes across re-resolution | **[ASSUMPTION]** | Default cache keys are URI-based; a fresh URI may miss cached segments. Needs D7 validation. |
| HLS variant/rendition and subtitle selection for download | **[ASSUMPTION]** | `StreamKey` selection exists; which tracks are needed and whether sidecar subtitles are in scope is undecided. |
| Foreground-service type and permission rules at `targetSdk 37` | **[PROVIDER/PLATFORM VERIFICATION REQUIRED]** | Forward SDK; exact FGS type permission/quota behavior must be checked against current official docs before manifest work. |
| `media3 1.12.0-beta01` API stability | **[VERIFIED present / ASSUMPTION stable]** | Beta APIs may shift; keep all Media3 artifacts version-aligned and re-check at implementation time. |
| WorkManager necessity | **[ASSUMPTION]** | Optional; only for deferred retries/cleanup, not the transfer. Avoid extra dependency unless justified. |
| Storage quota / large downloads | **[ASSUMPTION]** | Need caps and free-space checks; app-private storage may be limited. |
| Backup semantics with `allowBackup=false` | **[VERIFIED + ASSUMPTION]** | Downloads will not survive clear data/uninstall; document rather than silently change. |
| Six-tab bottom bar fit | **[ASSUMPTION]** | Existing five-tab fit was previously a device check; verify on target hardware. |
| Offline reuse of current player route | **[VERIFIED not as-is / PROPOSAL]** | Requires a playback-layer cache branch; must not duplicate the player system. |

---

## Compliance statement

- Only CineFlow was inspected; OneTV and DirectStreamPlayer were not touched.
- No source file, Gradle file, manifest, resource, dependency, or APK was modified, added, built, or installed.
- No media was downloaded and no network media request was made.
- No TLS, certificate, authentication, DRM, access-control, or anti-bot protection was weakened or bypassed.
- No actual playback URL, Referer value, User-Agent string, cookie, token, signed parameter, or authorization data appears in this report.
- The only file created is this report: `D1-OFFLINE-DOWNLOADS-ARCHITECTURE-AUDIT-REPORT.md`.

**STOP.** This is the end of the architecture audit. Await approval before beginning any implementation milestone.
