# Architecture

This describes code that exists today, not abandoned designs.

## Module and packages

Single Gradle module `:app`, package root `com.cineflow.app`:

- `data/` — TMDB API/repository, download storage and engine, watchlist storage, HLS playlist retrieval.
- `domain/` — models, pure HLS parsers, playlist views, download coordinator and VOD preflight.
- `navigation/` — top-level destinations and route helpers.
- `playback/` — source resolution, Media3 player construction, local playback, WVC cast handoff, subtitles.
- `ui/` — Compose screens, view models, shared components, theme, player overlay and download UI.

`CineFlowApplication` is the manual composition root: TMDB repository, watchlist repository, download repository, app-scoped download launch coordinator, local-playback registration, and a Coil image loader with a dedicated OkHttp client that deliberately excludes the TMDB Bearer interceptor.

## Playback

- **Online:** `VidcorePlaybackSourceResolver` → passive WebView capture (`VidcoreWebViewCaptureSession`, 15 s master timeout) → `VidcoreHlsMediaSourceFactory` (Media3 `HlsMediaSource`, `DefaultHttpDataSource` with `Referer`/`User-Agent`). `RoutePlaybackController`/`PlayerPlaceholderScreen` map resolver and Media3 callbacks to `PlaybackUiState`.
- **Local:** `LocalMediaSourceValidator` accepts `.mp4`/`.ts`; `LocalMediaSourceProvider` uses `DefaultMediaSourceFactory` without network headers. Seekability is a tri-state projection of Media3's timeline window.
- **Subtitles:** discovered subtitle tracks are attached through Media3 subtitle configuration; a compact selection menu is used.

## Downloads

Pure Kotlin HLS master/media parsers feed `HlsDownloadPreflight` (VOD-only, no active encryption, safe byte ranges, output FMP4 via `EXT-X-MAP` or MPEG-TS via `.ts`). `HlsSegmentDownloadEngine` writes segment bytes; `Fmp4RandomAccessIndexer` appends `mfra/tfra/mfro`. `DownloadRepository`/`SharedPreferencesDownloadStorage` maintain the catalog; `LegacyDownloadDiscovery` handles migration.

## Casting boundary

`OnlineCastHandoffCoordinator` reuses only a primed resolved source; no second capture. After disclosure and a second confirmation it builds the intent via `WvcCastIntentFactory` (`ACTION_VIEW`, `setPackage("com.instantbits.cast.webvideo")`, `video/*`, `title`, `HTTP_HEADERS` as alternating `String[]`; no cookies, `secure_uri`, or `skip_page_load`). The intent is transient in memory and never logged or persisted. The manifest's `<queries>` entry declares WVC visibility. No receiver-side implementation exists in CineFlow.

## Build configuration

AGP 9.5.1, Kotlin 2.4.21, Compose BOM 2026.09.00, Media3 1.12.0-beta01, OkHttp 5.5.1, Coil 3.6.3, AndroidX WebKit 1.12.1; JVM target 17; Compose and BuildConfig enabled. Version catalog: `gradle/libs.versions.toml`.

## Security boundaries

No URL/signed query/cookie/token/header value is logged or persisted by application code. The TMDB Bearer interceptor is isolated to API requests; image requests use a separate client. Casting requires explicit disclosure and confirmation. No security control is weakened and no DRM/protection is bypassed.
