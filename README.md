# CineFlow

CineFlow is a single-module Android application (`com.cineflow.app`) for browsing **Movies and TV Shows** from TMDB, with search, a watchlist, downloads, and playback of online and locally stored media. It can hand a resolved online stream to **Web Video Caster (WVC)** for casting.

## Scope

- Movies and TV Shows catalogue (TMDB), including details, seasons and episodes.
- Search with movie/TV categories; watchlist saved locally.
- Online playback: a VidCore source is resolved by a passive WebView capture, then played with Media3 HLS.
- Local playback: completed downloads (MP4 or TS) played from app-private storage.
- Downloads: VOD-only HLS downloads with fMP4/TS output and indexing; live and encrypted streams are rejected.
- Casting: a disclosure-gated `ACTION_VIEW` handoff to WVC. Receiver playback is **not** verified.

CineFlow does not decrypt protected streams, bypass DRM, or modify other apps (OneTV / DirectStreamPlayer are out of scope).

## Prerequisites

- JDK 17 and Android SDK; `compileSdk 37`, `minSdk 29`, `targetSdk 37`.
- Android Studio or command-line Gradle wrapper (`gradlew` / `gradlew.bat`).
- A TMDB read access token is optional for bootstrap; supply it via a Gradle property, `TMDB_READ_ACCESS_TOKEN` environment variable, or machine-local `local.properties`. It is never committed. Client-side tokens remain extractable from an APK.
- Device validation historically used a Galaxy S9 SC-02K (Android 10 / API 29) with WVC 6.2.0.1.

## Build and test

```powershell
.\gradlew.bat assembleDebug
.\gradlew.bat :app:testDebugUnitTest --console=plain
.\gradlew.bat lintDebug --console=plain
```

Connected/instrumentation tests require a device and separate authorization; see [docs/TESTING.md](docs/TESTING.md).

## Documentation

- [PROJECT_STATUS.md](docs/PROJECT_STATUS.md) â€” verified functionality, limitations and outstanding work.
- [ARCHITECTURE.md](docs/ARCHITECTURE.md) â€” code structure as it exists today.
- [TESTING.md](docs/TESTING.md) â€” build, test and device-validation constraints.
- [DECISIONS.md](docs/DECISIONS.md) â€” durable decisions and security constraints.

Processed historical milestone reports are preserved under `docs/archive/` (and are not current instructions).

## License

This project is licensed under the [MIT License](LICENSE).
