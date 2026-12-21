# Testing

## Local JVM / build commands

```powershell
.\gradlew.bat :app:testDebugUnitTest --console=plain
.\gradlew.bat :app:lintDebug --console=plain
.\gradlew.bat assembleDebug
```

Unit tests use JUnit 4, `kotlinx-coroutines-test`, OkHttp `MockWebServer`, and Android stubs (`unitTests.isReturnDefaultValues = true`). They cover intent construction (including header-array contract), handoff gating, HLS parsers, download orchestration, view models, and utility logic. Instrumentation tests (Compose UI test JUnit4, AndroidX runner) live under `app/src/androidTest`.

A full build/test run is not performed as part of documentation cleanup; use the commands above for reproducible verification.

## Device and environment restrictions

- Historically validated device: Samsung Galaxy S9 SC-02K, Android 10 / API 29. WVC version used in casting investigations: 6.2.0.1 (9056).
- `connectedDebugAndroidTest` requires a device and is **not** part of ordinary local verification.
- Device, WVC, LG TV, playback, Cast and pairing interactions require separate explicit operator authorization with single-attempt limits and stop conditions.
- Never log, persist, or screenshot resolved URLs, tokens, cookies, authorization values or header values. Preserve downloads/fixtures and app data; do not clear data or change network/TLS settings.
- OneTV and DirectStreamPlayer are out of scope and must not be modified.

## Known verification gaps

- No verified LG receiver playback of a CineFlow/VidCore stream through WVC.
- WVC header propagation remains unverified; two incompatible WVC reads of `HTTP_HEADERS` were observed.
- Source-resolution timeouts can block online playback and casting before handoff.
- Some UI verification runs were blocked by accessibility-observation limits rather than product failures; treat those reports as historical evidence, not current defects.
