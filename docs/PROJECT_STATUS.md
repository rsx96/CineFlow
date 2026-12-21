# Project Status

**Scope:** verified current functionality only. Processed historical reports are in `docs/archive/` and are not authoritative for current behavior; the recent D7.3/D7.4 audit reports and the pending deletion candidate remain at the project root (see `DECISIONS.md` item 11).

## Verified functionality

- **Six top-level destinations** (`navigation/CineFlowDestination.kt`): Home, Movies, TV Shows, Search, Watchlist, Downloads. Details and player routes are managed in `CineFlowApp.kt`.
- **Catalogue:** TMDB-backed movies and TV shows, details, seasons and episodes; repository and DTO/data layers under `data/tmdb`.
- **Search** with debounced state, movie/TV categories and generation guards; **watchlist** stored in SharedPreferences.
- **Online playback:** `VidcorePlaybackSourceResolver` performs passive WebView source capture; `VidcoreHlsMediaSourceFactory` builds a Media3 HLS source with a dedicated HTTP data source carrying `Referer` and `User-Agent`. UI states come from resolver outcomes and Media3 callbacks (`PlaybackUiState`).
- **Local playback:** completed downloads (`.mp4`, `.ts`) are played from app-private files via `LocalMediaSourceProvider`; seeking follows Media3's authoritative timeline window (`LocalPlaybackSeekability`). Keep-screen-awake and an in-player compact subtitle menu are present.
- **Downloads:** VOD-only HLS pipeline with pure-Kotlin playlist parsers, byte-range segment engine, fMP4 `mfra/tfra` indexing, persistent catalog, quality selection, legacy recovery, and delete management. `HlsDownloadPreflight` rejects live playlists, active encryption, invalid byte ranges, and unsupported containers.
- **Casting:** disclosure-gated `OnlineCastHandoffCoordinator` builds an `ACTION_VIEW` intent with explicit WVC package, `video/*`, `title` and `HTTP_HEADERS` as an alternating `String[]` (`WvcCastIntentFactory`). Manifest declares WVC package visibility only.
- **Splash screen** implemented and visually verified on the authorized device.
- **Generated caches (D7.2):** `app/build/`, `.gradle/`, `.kotlin/` and root `build/` were cleaned; clean `assembleDebug` succeeded, `testDebugUnitTest` passed with 756 tests (0 failures, 1 skipped), `lintDebug` had 0 errors, and Gradle recreated the generated build directories during validation.

## Known limitations

- Online source resolution can time out (~15 s capture gate) and then blocks online playback **and** casting before any handoff; no retry is built in.
- WVC header propagation is **unverified** (`HEADER_DELIVERY_UNVERIFIED`); WVC 6.2.0.1 has two incompatible reads of `HTTP_HEADERS`, and playback succeeded in one run despite a null header read.
- No verified successful LG receiver playback of a CineFlow/VidCore stream through WVC. Operator reports of other apps casting to the LG are unverified as to app, codec, protocol, and receiver path.
- The download launch coordinator is app-scoped; it survives navigation but **not process death** (no foreground service/WorkManager).
- Downloads reject live, encrypted and unsupported-container HLS; no decryption is implemented.
- TMDB token is optional and client-side extractable; `allowBackup=false`.

## Outstanding work

- Receiver-side header behavior and LG HLS/fMP4 compatibility remain unresolved; any playback/pairing test needs separate explicit operator authorization.
- No connected Android tests or device/WVC/TV interactions were run during documentation cleanup.
