# M2 — In-Player Controls, Auto-Hide & Fullscreen

**Milestone:** CineFlow completion M2. **Date:** 2026-11-19.
**Project:** `C:\Users\PC\Documents\Default Project\CineFlow` only. OneTV/DirectStreamPlayer untouched.
**Labels:** VERIFIED BY SOURCE / VERIFIED BY BUILD / NEEDS PHYSICAL-DEVICE TESTING.

---

## 1. Files changed and purpose
| File | Change |
|---|---|
| `app/src/main/java/com/cineflow/app/ui/player/PlayerPlaceholderScreen.kt` | Controls moved into a new `PlayerOverlay` composable drawn inside `PlayerSurface` over the video; tap-to-reveal, auto-hide timer, relative seek callbacks, fullscreen/orientation helpers, system-inset handling; error Retry/Cancel kept in overlay; old `PlaybackControlsPanel` and sibling-column layout removed |
| `app/src/main/java/com/cineflow/app/playback/player/RoutePlaybackController.kt` | Added `seekBy(deltaMs)` — main-thread relative seek using live `currentPosition`, no-op after release |
| `app/src/test/java/com/cineflow/app/playback/player/RoutePlaybackControllerTest.kt` | Extended safety test with `seekBy` after release (no new test suite; total unchanged) |

No other production file, test, dependency, Gradle, manifest or resource file changed. Protected areas (subtitle discovery/extraction/eligibility, `VidcorePlaybackSourceResolver`, `VidcorePlaybackHeaders`, `VidcoreHlsMediaSourceFactory`, `SubtitleSync`, M1 lifecycle/audio changes) were untouched — verified by file timestamps and content scan.

---

## 2. Overlay implementation details — VERIFIED BY SOURCE
- `PlayerSurface` (L578+) now renders: `AndroidView(PlayerView)` (unchanged `useController=false`), a full-size `pointerInput` tap layer calling `onReveal()`, a loading spinner, and — when `controlsVisible` — `PlayerOverlay` filling the surface with `windowInsetsPadding(WindowInsets.systemBars)`.
- `PlayerOverlay` (L657+) uses top and bottom vertical gradient scrims (`Color.Black` alpha 0.72→0 and 0→0.88) so the video remains visible beneath; controls are white-on-scrim, 48.dp minimum touch targets.
- Top bar: back button (exits fullscreen first, otherwise route), single-line ellipsized title, fullscreen toggle, and one-line status.
- Bottom bar: `Slider` progress with current/total time labels; Play/Pause/Replay button; **−10s / +10s** buttons via `seekBy`; Subtitles icon button; and the preserved Manual Sync row (Earlier / `formatOffsetMs` / Later / Reset with the same bounds/disabled logic). Error states still show Retry/Close; resolving/preparing shows Cancel.
- The overlay is shown even before a video surface exists so error handling is not lost (regression fixed during validation).
- Three layout branches now only choose the video container (fullscreen Box, landscape full-bleed Box, portrait 16:9 Surface); controls are never rendered outside the video area.

---

## 3. Auto-hide behavior and lifecycle handling — VERIFIED BY SOURCE
- `controlsVisible` and `lastInteractionTick` are `remember(request)` state (L115-116); `markInteraction()` sets visible and bumps the tick (L118-121).
- `LaunchedEffect(controlsVisible, uiState, lastInteractionTick)` (L277-281): hides controls after **3 s** only when `uiState is PlaybackUiState.Playing`; it is cancelled/restarted on any interaction tick and on state change, so no unmanaged timers or duplicate callbacks. While paused/buffering/error, controls stay visible.
- Every overlay control callback calls `markInteraction()` first (via `playerStage` lambda L391-420), so interacting resets the timer; tapping the video reveals the overlay.
- Playback starting/resuming produces a `Playing` state which triggers the timer; because `controlsVisible` starts `true` (L114) controls are visible at playback start. No stuck state on seek/state changes (state is the effect key).

---

## 4. Fullscreen / orientation — VERIFIED BY SOURCE
- `enterFullscreen()` (L124-131): saves `activity.requestedOrientation` into `previousOrientation` (guarded by `AtomicBoolean` so first entry wins), sets `isFullscreen`, requests `SCREEN_ORIENTATION_SENSOR_LANDSCAPE`, and reveals controls.
- `exitFullscreen()` (L133-138): clears fullscreen flag, restores `previousOrientation` (the user's actual prior setting, not an assumed portrait), reveals controls.
- Entry points: overlay toggle and (non-fullscreen) TopAppBar fullscreen icon. Exit: overlay toggle, back arrow, `BackHandler` (L237-243) and player exit.
- Immersive system bars: existing `DisposableEffect(activity, view, isFullscreen)` + `setImmersiveMode` retained; `onDispose` restores non-fullscreen bars.
- Route disposal while fullscreen: `DisposableEffect(request)` `onDispose` (L285-294) restores the previous orientation via `fullscreenFlag.getAndSet(false)` before releasing playback — safe if the route is torn down mid-fullscreen.
- `AndroidManifest.xml` `configChanges` is unchanged: the activity is not recreated on rotation, so the player session survives; only the app is briefly landscape while fullscreen. No permanent app-wide landscape lock.

---

## 5. Tests added or updated
- `RoutePlaybackControllerTest.kt`: existing post-release safety test now also calls `seekBy(-10_000L)` after release, verifying the new relative-seek path is inert on a released controller. No tests removed or weakened.

---

## 6. Validation results — VERIFIED BY BUILD
| Check | Result |
|---|---|
| `assembleDebug` | **BUILD SUCCESSFUL** |
| `testDebugUnitTest` | **BUILD SUCCESSFUL** — **261 tests, 0 failures, 1 skipped, 36 suites** (unchanged from M1) |
| `lintDebug` | **BUILD SUCCESSFUL** — 28 findings, **0 errors** (all pre-existing: 13 UnusedResources, 5 ModifierParameter, 4 NewerVersionAvailable, 2 SetJavaScriptEnabled, 1 each DataExtractionRules/AGP/GradleDependency/ModifierFactory) |
| `assembleDebugAndroidTest` | **BUILD SUCCESSFUL** |
| Device install / physical tests | **NOT PERFORMED** (explicitly excluded) |

Two compile issues (`matchParentSize`, `WindowInsets.systemBars` imports) were resolved using `fillMaxSize` and the correct `systemBars` import; a transient regression where error Retry/Cancel could be hidden before a surface existed was found during review and fixed before final validation.

---

## 7. Limitations / outstanding concerns
- **NEEDS PHYSICAL-DEVICE TESTING:** tap-to-reveal and 3 s auto-hide feel, control touch targets on the S9, −10s/+10s accuracy, fullscreen landscape expansion, orientation restoration (including entering fullscreen from an already-landscape device), system-bar reappearance on exit, and Back behavior in fullscreen.
- The auto-hide timer uses state equality on `PlaybackUiState.Playing`; if playback state callbacks are sparse on a device, hide timing may vary — verify on device.
- Manual sync controls remain available in the overlay exactly as before (unchanged behavior).
- Video quality selection (M3), casting, multi-audio, process-death persistence, catalogue/design redesign, and any subtitle-sync work remain **NOT IMPLEMENTED** by scope.
- No automatic subtitle correction was introduced; protected areas unchanged.

**STOP:** M2 complete. No M3 or other milestone started. Awaiting review and explicit approval.
