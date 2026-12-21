# M1 — Player Foundation & Reliability

**Milestone:** CineFlow completion M1 (authorized implementation). **Date:** 2026-11-19.
**Project:** `C:\Users\PC\Documents\Default Project\CineFlow` only. OneTV/DirectStreamPlayer untouched.
**Labels:** VERIFIED BY SOURCE / VERIFIED BY UNIT TEST / VERIFIED BY BUILD / NEEDS PHYSICAL-DEVICE TESTING / NOT IMPLEMENTED.

---

## 1. Executive summary

M1 removed the temporary audio-timing diagnostic entirely, restored the original uninstrumented Media3 player construction, added Media3-managed audio focus + noisy-output handling, and added lifecycle-aware **pause-only** behavior when the playback route's activity leaves the foreground. No player UI, navigation, subtitle, catalogue, or source-resolution code was changed. All four Gradle checks pass. Actual background/audio-focus behavior requires physical-device testing by the user.

---

## 2. Initial defects confirmed

1. **VERIFIED BY SOURCE:** `app/src/debug/.../DeviceProbeWiring.kt:20` had `AUDIO_TIMING_PROBE_ENABLED = true`; a debug-only `ContentProvider` installed a `TeeAudioProcessor` into the real player, with a 1 Hz sampler. Temporary diagnostic was active in debug builds.
2. **VERIFIED BY SOURCE:** `CineFlowExoPlayerFactory.create()` contained a probe extension hook instead of the original plain `ExoPlayer.Builder(appContext).build()`.
3. **VERIFIED BY SOURCE:** `RouteScopedExoPlayerSession.release()` contained a probe notification hook.
4. **VERIFIED BY SOURCE:** player had no lifecycle-aware pausing and no audio-focus/noisy-output configuration (plain builder defaults).
5. **NOT A DEFECT (documented):** existing error/retry/position-restoration behavior had no demonstrated reliability defect; no speculative changes were made.

---

## 3. Files modified, added and removed

**Removed (diagnostic-only):**
- `app/src/debug/AndroidManifest.xml`
- `app/src/debug/java/com/cineflow/app/playback/diagnostics/{AudioFrameCounter,TeeTimingSink,DebugAudioProbe,DeviceProbeWiring,DeviceProbeInitializer}.kt`
- `app/src/main/java/com/cineflow/app/playback/diagnostics/AudioProbeRegistry.kt`
- `app/src/test/java/com/cineflow/app/playback/diagnostics/AudioFrameCounterTest.kt`
- Empty `app/src/debug/**` directories and the empty `playback/diagnostics` directories were also removed.

**Modified:**
- `app/src/main/java/com/cineflow/app/playback/player/CineFlowExoPlayerFactory.kt` — removed probe hook; added Media3 audio attributes/focus and noisy-output handling.
- `app/src/main/java/com/cineflow/app/playback/player/RouteScopedExoPlayerSession.kt` — removed probe hook; release is again the original minimal path.
- `app/src/main/java/com/cineflow/app/ui/player/PlayerPlaceholderScreen.kt` — added lifecycle observer (pause on background; no resume).
- `app/src/test/java/com/cineflow/app/playback/player/RoutePlaybackControllerTest.kt` — +2 state-safety tests.

**Added:** none. **Reports preserved:** all prior `P3.*` and audit reports at project root were left untouched.

---

## 4. Diagnostic probe cleanup details — VERIFIED BY SOURCE
- Probe activation, guard, sampler, sink, counter, initializer, manifest provider, inert main registry, sample provider hook, release hook and diagnostic unit test are all gone.
- Restricted scan of all `app/src` files for `AudioProbe|DeviceProbe|TeeTiming|DebugAudioProbe|AUDIO_TIMING_PROBE|AudioFrameCounter|TeeAudioProcessor`: **no matches**.
- `app/src/debug` no longer exists; release builds never contained the probe and still do not.
- Normal player creation now uses `ExoPlayer.Builder(appContext)` directly with only audio configuration added; neither debug nor release can activate a probe.

---

## 5. Player lifecycle implementation — VERIFIED BY SOURCE
- `RouteScopedExoPlayerSession` retains one player per route (`acquirePlayer` L37-43), idempotent terminal `release()` (L54-64), no reuse after release.
- `RoutePlaybackController.release()` (L343+) uses a CAS guard, removes listener, stops/clears the player and releases the session; stale callbacks are guarded by `released` and `routeActive` in the UI.
- Source rebuilds still use `prepareInternal(preservePosition = true)` (L272+) with position and `playWhenReady` restoration — unchanged.
- Configuration changes do not recreate the activity (`AndroidManifest.xml:16` `configChanges`), so the player is not released on rotation.

---

## 6. Background/foreground behavior — VERIFIED BY SOURCE; NEEDS PHYSICAL-DEVICE TESTING
- `PlayerPlaceholderScreen.kt:228-238` registers a `LifecycleEventObserver` via `LocalLifecycleOwner.current`.
- On `Lifecycle.Event.ON_PAUSE` or `ON_STOP` it calls `playbackController?.pause()` only — `playWhenReady = false` through the controller's main-thread helper.
- No `ON_RESUME`/`ON_START` resume is registered: returning to the foreground never auto-starts playback.
- The observer is removed in `onDispose`; it does not touch player ownership, position, sources, subtitles, or fullscreen state.
- **NEEDS PHYSICAL-DEVICE TESTING:** confirm actual pause on background/home-button and no unexpected resume on return, including during fullscreen and while a subtitle is selected.

---

## 7. Audio-focus and audio-interruption behavior — VERIFIED BY SOURCE; NEEDS PHYSICAL-DEVICE TESTING
- Media3 1.12.0-beta01 APIs verified in resolved sources: `ExoPlayer.Builder.setAudioAttributes(AudioAttributes, boolean handleAudioFocus)` (ExoPlayer.java L736-760) and `setHandleAudioBecomingNoisy(boolean)` (L799), implemented by `AudioFocusManager`/`AudioBecomingNoisyManager` in `ExoPlayerImpl`.
- `CineFlowExoPlayerFactory.create()` now builds with:
  - `setAudioAttributes(AudioAttributes.DEFAULT, /* handleAudioFocus = */ true)` — Media3 manages focus acquisition and transient/permanent loss.
  - `setHandleAudioBecomingNoisy(true)` — Media3 pauses on wired-audio disconnection.
- No parallel `AudioManager` implementation was added; no duplicate focus handling; ordinary single-audio playback unchanged.
- **NEEDS PHYSICAL-DEVICE TESTING:** transient interruption (e.g. notification audio), permanent loss, headset disconnect, and no unexpected restart.

---

## 8. Error-handling changes
No changes made. Existing `PlaybackUiState.PlaybackFailed`, safe error mapping (`RoutePlaybackController.kt:288-312`), Retry/Cancel UI, resolution errors and position restoration are preserved. No speculative retry loop or source-resolution change was introduced. Out-of-scope issue noted: user-reported subtitle drift remains paused/unaddressed by M1.

---

## 9. Existing functionality preserved — VERIFIED BY SOURCE
VidCore source resolution and WebView capture; HLS URL/headers/redirect config; Media3 playback; route-scoped player ownership; subtitle discovery/eligibility/selection/Off/attachment; manual synchronization and offset controls; origin-aware navigation and back; TMDB catalogue and detail flows. No source, subtitle, UI-design, Gradle, dependency or manifest change beyond `configChanges` (untouched).

---

## 10. Tests added or updated — VERIFIED BY UNIT TEST
`RoutePlaybackControllerTest.kt` (+2 tests, 14/0 total):
- `release clears selection and keeps controller terminal` — selection/offset reset, terminal state, idempotent repeated release.
- `pause play and seek are safe after release` — late lifecycle/UI callbacks are inert after teardown.
The diagnostic-only `AudioFrameCounterTest.kt` (9 tests) was removed together with its implementation.

---

## 11. Gradle validation results — VERIFIED BY BUILD
| Check | Result |
|---|---|
| `assembleDebug` | **BUILD SUCCESSFUL** |
| `testDebugUnitTest` | **BUILD SUCCESSFUL** — **261 tests, 0 failures, 1 skipped, 36 suites** (was 268/0/1; −9 diagnostic tests, +2 new) |
| `lintDebug` | **BUILD SUCCESSFUL** — 28 findings, **0 errors** (13 UnusedResources, 5 ModifierParameter, 4 NewerVersionAvailable, 2 SetJavaScriptEnabled, 1 each DataExtractionRules/AGP version/GradleDependency/ModifierFactory — all pre-existing) |
| `assembleDebugAndroidTest` | **BUILD SUCCESSFUL** |
| Device install / physical test | **NOT PERFORMED** (per milestone restrictions) |

Git was unavailable; no destructive operations were attempted.

---

## 12. Remaining limitations / items needing device testing
- **NEEDS PHYSICAL-DEVICE TESTING:** background pause/no auto-resume, transient & permanent focus loss, wired-audio disconnect, fullscreen + background interplay, and overall playback stability.
- **NOT IMPLEMENTED (by scope):** process-death playback persistence, player overlay redesign, video quality selection, AutoSubSync/automatic correction, search UI, Continue Watching.
- **VERIFIED BY SOURCE:** audio focus is delegated to Media3; no custom AudioManager path exists.
- Residual lint warnings are pre-existing and unrelated to M1.

**STOP:** M1 complete; no M2 work started. Awaiting your review and explicit approval.
