# D3 — CineFlow Offline Downloads Foundation Report

**Project:** `C:\Users\PC\Documents\Default Project\CineFlow` — package `com.cineflow.app`
**Milestone:** D3 implementation (foundation, no device testing, no authorized source connected)
**Date:** 2026-11-26
**Configuration (unchanged):** `minSdk 29`, `targetSdk 37`, `compileSdk 37`, JVM 17, Media3 `1.12.0-beta01`.

## Scope compliance

- Only CineFlow was modified. OneTV and DirectStreamPlayer were not touched.
- The existing online playback pipeline, source resolver, WebView capture, subtitle discovery/sync, HLS quality selection, player controls and four-zone layout were not modified.
- No dependency was added or changed. No media was downloaded, no APK was installed, and no device verification was performed.
- No TLS/authentication/security bypass, DRM circumvention, access-control circumvention, cookie/token persistence, or provider-policy bypass was introduced.
- Generic terminology **Video Provider** / **download source provider** is used throughout new code, UI and this report. No provider-specific branding was added.
- **The existing Video Provider master URL was deliberately NOT connected to the downloader.** The installed provider is `NoAuthorizedDownloadSourceProvider`, which always returns a typed `Unsupported` result. This respects the D2 implementation gate (`UNCONFIRMED — IMPLEMENTATION BLOCKED`) while completing D3's foundation.

---

## 1. Architecture implemented

```
Movie details / TV episode row
        -> DownloadsViewModel.submit(identity, displayMetadata)
                -> DownloadCoordinator
                     1. AuthorizedDownloadRequestBuilder (typed source authorization gate)
                     2. duplicate guard (Media3 index + in-process detector)
                     3. free-space guard (StatFs)
                     4. DownloadCatalogRepository.save (persist before publish)
                     5. Media3DownloadRequestFactory -> Media3DownloadController
                                -> DownloadService.sendAddDownload
                                        -> DownloadManager -> SimpleCache(filesDir/downloads/media)

Media3 listener -> DownloadStateObserver -> DownloadMetadataRecovery.combine
                -> DownloadsUiState (immutable) -> DownloadsScreen / DownloadsViewModel
```

One composition root (`CineFlowApplication`) and one process-wide holder (`DownloadInfrastructure`) own the manager, cache, database provider and upstream factory. `DownloadService` obtains the same holder. No composable or ViewModel creates a manager or cache.

## 2. Domain and persistence model

New package `com.cineflow.app.download`:

- `model/ContentIdentity.kt` — sealed identity with stable request ids `movie:<tmdbMovieId>` and `episode:<tmdbShowId>:<seasonNumber>:<episodeNumber>`; optional TMDB season/episode ids retained as metadata; positive IDs, `season >= 0` (TMDB specials) and `episode >= 1` enforced; typed parser for recovery.
- `model/DownloadDisplayMetadata.kt` — app-owned display metadata (title, episode title, numbers, TMDB image paths, timestamps, coarse error category). **No state, progress, bytes, URI, header, token or credential.**
- `model/DownloadState.kt` — `Media3DownloadSnapshot` (transient copy of Media3-owned state/bytes/timestamps), `DownloadUiState` (QUEUED/DOWNLOADING/PAUSED/COMPLETED/FAILED/REMOVING), state mapper and pure progress math (unknown total size yields `null`, never a fabricated percentage).
- `model/DownloadItem.kt` — immutable UI composition of snapshot + metadata; `hasMissingMetadata` flag; cache-backed byte size; storage info model.
- `catalog/` — separate SharedPreferences store (`com.cineflow.app.downloads`, `.v1` key), versioned `@Serializable` records with tolerant per-entry decode, dedupe and persist-before-publish semantics mirroring Watchlist but **not reusing `SavedItem`**. Corrupt entries are skipped; metadata without a Media3 request is never shown as a download; a Media3 request without metadata is shown with a flagged, non-fabricated fallback label.
- `catalog/DownloadDuplicateDetector.kt` and `DownloadStorageGuard.kt` — pure in-process duplicate guard and conservative free-space check (≥256 MB and ≥5% of volume).

Media3's `DownloadIndex` remains the single owner of transfer state, progress and byte counters; the app database never duplicates them.

## 3. Media3 download manager/service design

Verified against the resolved `1.12.0-beta01` sources/jars before coding (no guessed APIs):

- `DownloadManager(Context, DatabaseProvider, Cache, DataSource.Factory, Executor)` — one instance, max 3 parallel downloads, min retry 5.
- `SimpleCache(filesDir/downloads/media)` with `StandaloneDatabaseProvider` (`exoplayer_internal.db`) and `NoOpCacheEvictor`: app-private, stable, non-system-evictable; completed downloads are never silently evicted. Explicit removal plus the pre-submit space guard manage storage.
- `DownloadRequest.Builder(id, uri).setMimeType(...)` only. **`customCacheKey` is never set** (forbidden for HLS); no `data` payload or headers are persisted in the request. HLS aliases normalize to `MimeTypes.APPLICATION_M3U8`; HLS downloader comes from the already-resolved `media3-exoplayer-hls` module. No custom HLS parsing and no second download engine.
- Default upstream `DataSource.Factory` is `DefaultHttpDataSource.Factory()` with cross-protocol redirects disabled and **no default request properties** — no playback headers are copied. A replaceable `DownloadUpstreamFactoryProvider` seam exists for a future authorized adapter.
- `DownloadStateObserver` exposes `Flow<Snapshots>` + `Flow<Failures>` via `callbackFlow` and `DownloadManager.Listener`; cleanup on `awaitClose`. `Application.onTerminate()` releases the manager, executor and cache.
- `Media3DownloadController` issues all commands through `DownloadService` static helpers (add, set stop reason for per-item pause/resume, remove, pause/resume all), so work is not tied to UI lifecycle.

## 4. Background execution and notification behavior

Manifest changes (source and merged debug manifest verified):

- Permissions added: `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_DATA_SYNC`, `RECEIVE_BOOT_COMPLETED`, `POST_NOTIFICATIONS`, `ACCESS_NETWORK_STATE` (the latter is required by Media3 `Requirements.NETWORK` and was previously library-merged; now explicit). `INTERNET` retained.
- Non-exported `CineFlowDownloadService` with `android:foregroundServiceType="dataSync"` (the type Media3 itself uses for `startForeground`) and the `downloadService.action.RESTART` intent filter.
- `PlatformScheduler$PlatformSchedulerService` declared with `BIND_JOB_SERVICE` — JobScheduler-based recovery after process death/network restoration. No WorkManager added.
- `POST_NOTIFICATIONS` is requested only after an authorized download is accepted; denial degrades gracefully because in-app status stays authoritative.

Service behavior: Media3-created low-priority channel `cineflow_downloads`; foreground progress notification with pause/resume and cancel-all actions routed to the service; terminal completed/failed notifications through `DownloadNotificationHelper` using only coarse, safe messages; permission check + `SecurityException` guard before posting. Requirements default to `NETWORK`; retry count 5. Storage exhaustion is reported as `STORAGE_FULL` by the pre-submit guard and by coarse error classification of terminal failures. Service stops when the queue empties (Media3 lifecycle) and removes its listener in `onDestroy()`.

**Platform caveat:** on Android 15+ (target 37), `dataSync` foreground services are subject to system time/quotas. Media3 hardcodes `dataSync`; long transfers may require a future user-initiated data-transfer job path. No security behavior was downgraded.

## 5. Downloads library UI

- Sixth top-level destination `Downloads` added to `CineFlowDestination` and `CineFlowApp` (Home, Movies, TV Shows, Search, Watchlist, Downloads). Existing destinations, overlay/back behavior and detail/player routing are unchanged. Bottom bar still uses Material3 `NavigationBarItem` defaults (48dp+ touch targets preserved). Six-tab visual fit on the Galaxy S9 was **not** device-verified because device testing is out of scope for D3.
- `ui/downloads/DownloadsScreen.kt` provides route and stateless `DownloadsContent` overloads: separate Movies / TV Episodes sections, header, storage usage, loading, error + retry, empty state, progress indicators, queued/downloading/paused/completed/failed/removing indicators, coarse error labels, missing-metadata note, pause/resume controls, cancel/remove controls, and a completed-download Play-offline action. Accent `#E50914` remains from the shared theme; the primary filled button remains reserved for Play.
- `DownloadsViewModel` observes with `collectAsStateWithLifecycle`, keeps immutable state, prevents duplicate submissions, handles failures and storage info, and exposes offline readiness notices.

## 6. Movie and episode action integration

- Movie details: neutral `DownloadActionButton` inserted beside Play/Watchlist. It reflects existing state, disables when a download already exists, shows a typed "no authorized offline source" dialog on rejection, and leaves Play untouched.
- TV: download action added to each `EpisodeRow` **outside the selection click area** and to the selected-episode sticky bar beside Play. Row actions are validated through the same `SelectedEpisode.from(...)` handoff used by Play; only the selected episode is submitted (never a whole season). Selection, navigation and back behavior unchanged.
- Notification permission is requested only after an authorized submission is accepted.

Because the only installed provider is the no-authorized provider, these actions currently show the unsupported-source explanation rather than starting a download.

## 7. Offline playback integration status

**Minimal safe seam implemented; full route intentionally not wired.**

- `offline/OfflinePlaybackGate.kt` + `OfflinePlaybackAvailabilityChecker` gate playback on `Download.STATE_COMPLETED`, `bytesDownloaded > 0` and non-empty app cache. Typed `Ready` / `Unavailable(reason)` results; no URI exposed.
- `CacheBackedPlaybackSourceFactory` builds a normal `HlsMediaSource` over `CacheDataSource` with `FLAG_BLOCK_ON_CACHE` and the single app cache. It is documented and ready but **not connected** to the existing player route.
- The Downloads Play-offline button is gated by availability; when content is ready it reports an honest "offline playback is not available yet" notice instead of launching online WebView resolution. Wiring it into `PlayerPlaceholderScreen`/`RoutePlaybackController` would require changing the existing player handoff, which this milestone forbids.

Remaining work: add an offline-only playback request variant and a cache-backed branch inside the existing player layer, keeping the online resolver untouched; verify cache-key stability across any future source refresh.

## 8. Source-provider authorization boundary

- `DownloadSourceProvider.resolveDownloadSource(identity): DownloadSourceResult` with typed `Authorized` / `Unsupported` / `Unavailable` results.
- `DownloadSource` carries identity, transient media URI, MIME type, supported download type, explicit `OfflineStoragePermission`, non-sensitive request configuration, optional expiry metadata, and `refreshSupported`. No refresh mechanism was invented.
- `NonSensitiveRequestConfiguration` rejects `Authorization`, `Cookie`, `Set-Cookie`, `X-API-Key` and similar names at construction. Nothing sensitive is ever persisted.
- `AuthorizedDownloadRequestBuilder` rejects `NOT_PERMITTED`, `UNKNOWN`, mismatched identity, unsupported MIME and all provider-level rejections. Online playback success is never interpreted as offline permission.
- `NoAuthorizedDownloadSourceProvider` is the only adapter installed in D3. A future authorized Video Provider adapter can replace both the source provider and upstream factory provider via `DownloadDependencies` without touching coordinator, service, repository or UI.

## 9. Tests and build validation

All four required commands were run with `--no-daemon --console=plain`:

| Command | Outcome |
|---|---|
| `gradlew.bat assembleDebug` | **SUCCESS** |
| `gradlew.bat testDebugUnitTest` | **SUCCESS** — 393 tests, 0 failures, 0 errors, 1 skipped (`TmdbLiveSmokeTest`, pre-existing) |
| `gradlew.bat lintDebug` | **SUCCESS** — 0 errors, 38 warnings |
| `gradlew.bat assembleDebugAndroidTest` | **SUCCESS** — instrumentation APK builds |

Lint warnings are in pre-existing categories (`UnusedResources` 14, dependency/version advisories 12, `ModifierParameter` 5, WebKit/other 7); no new download-related lint warnings remain.

New JVM tests cover: stable movie/episode identity, invalid IDs and episode numbering, identity parsing/recovery, permitted vs unsupported source results, sensitive-header rejection, HLS MIME normalization, no custom cache key, state mapping, progress with known/unknown totals, error categorization, duplicate prevention (detector + coordinator + index), persist-before-dispatch ordering, storage-full rejection, metadata recovery/missing metadata, removal behavior, ViewModel state combination/commands, and offline availability gating. New Compose instrumentation test covers loading, empty, error+retry, section separation, storage display and completed-download Play action. No existing test was weakened or deleted.

## 10. Remaining limitations and next recommended milestone

1. **No authorized source is connected** — all download actions intentionally report unsupported. Written provider/rights-holder authorization and source-lifetime confirmation remain required (D2 gate).
2. **Offline playback route not wired** — only the cache-backed seam exists; the existing player architecture was preserved.
3. **HLS cache completeness** cannot be verified without manifest/segment inspection, which this milestone forbids; Media3 cache-only reads fail safely if data is missing.
4. **Per-source non-sensitive request properties** are modeled and validated but the default upstream factory attaches none; a future adapter must supply its own factory. No playback headers are copied automatically.
5. **Six-tab bottom bar fit** on the Galaxy S9 was not device-verified (no device testing in D3).
6. **Android 15+ `dataSync` FGS quotas** may require a user-initiated job path for very long transfers.
7. Downloads are intentionally not backed up (`allowBackup=false` unchanged) and disappear on clear data/uninstall.

**Next recommended milestone (D4):** after explicit authorization opens the gate, add a single authorized Video Provider adapter implementing `DownloadSourceProvider` + `DownloadUpstreamFactoryProvider` with documented source lifetime/refresh, then wire the cache-backed offline playback branch inside the existing player layer and verify the six-tab navigation and real transfer behavior on device. No work beyond D3 was started.

---

## Change inventory

**New main source files:** `download/DownloadDependencies.kt`, `download/DownloadObservationSource.kt`, `download/DownloadActionPorts.kt`; `download/model/{ContentIdentity,DownloadDisplayMetadata,DownloadState,DownloadItem}.kt`; `download/source/{DownloadSource,DownloadSourceProvider,AuthorizedDownloadRequestBuilder}.kt`; `download/catalog/{DownloadMetadataRecord,DownloadCatalogStorage,SharedPreferencesDownloadCatalogStorage,DownloadCatalogJson,DownloadCatalogResult,DefaultDownloadCatalogRepository,DownloadMetadataRecovery,DownloadDuplicateDetector,DownloadStorageGuard}.kt`; `download/coordinator/DownloadCoordinator.kt`; `download/media3/{DownloadInfrastructure,CineFlowDownloadService,DownloadStateObserver,Media3DownloadController,Media3DownloadRequestFactory}.kt`; `download/offline/{OfflinePlaybackAvailability,OfflinePlaybackGate,CacheBackedPlaybackSourceFactory}.kt`; `ui/downloads/{DownloadsScreen,DownloadFormatting,DownloadActionSupport,DownloadPermissionRequest}.kt`; `ui/presentation/{DownloadsUiState,DownloadsViewModel}.kt`; `ui/components/download/DownloadActionComponents.kt`; `res/drawable/ic_download_notification.xml`.

**New test files:** `test/.../download/model/{ContentIdentityTest,DownloadStateMappingTest}.kt`, `test/.../download/source/DownloadSourceAuthorizationTest.kt`, `test/.../download/DownloadCoordinatorTest.kt`, `test/.../download/offline/OfflinePlaybackGateTest.kt`, `test/.../ui/presentation/DownloadsViewModelTest.kt`, `androidTest/.../ui/downloads/DownloadsContentTest.kt`.

**Modified files:** `AndroidManifest.xml`, `CineFlowApplication.kt`, `navigation/CineFlowDestination.kt`, `ui/CineFlowApp.kt`, `ui/details/MovieDetailsScreen.kt`, `ui/details/MovieDetailsPlaceholder.kt`, `ui/details/TvDetailsPlaceholderScreen.kt`, `res/values/strings.xml`.

**Manifest changes:** five permissions added, two service declarations added (download service + platform scheduler job), as detailed in §4.
**Dependency changes:** none — `app/build.gradle.kts`, `gradle/libs.versions.toml` and all Gradle wrapper files are untouched.
**Storage behavior:** single app-private cache at `filesDir/downloads/media` with Media3's standalone `exoplayer_internal.db`; no external/shared storage, no `FileProvider`, no storage permission, no backup.
