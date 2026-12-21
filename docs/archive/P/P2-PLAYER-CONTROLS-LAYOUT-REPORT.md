# P2 — Player Controls Layout Refinement

**Date:** 2026-11-23.
**Project:** `C:\Users\PC\Documents\Default Project\CineFlow` (`com.cineflow.app`).
**Scope:** Reorder the existing Subtitles and Fullscreen controls in the in-player overlay. **No Quality selection implementation.**

---

## 1. Exact files changed

| File | Change |
|---|---|
| `app/src/main/java/com/cineflow/app/ui/player/PlayerPlaceholderScreen.kt` | Only file changed. Inside `PlayerOverlay`, the existing secondary-controls `Row` was moved from below the timestamp row to directly above it; the duration conditional was split so the seek bar remains first and the timestamp row remains after the controls row. |

No new files, dependencies, Gradle, manifest, resource, theme, or other source files were changed.

---

## 2. Before / after control order

**Before** (`PlayerOverlay`, bottom `Column`):
1. Seek bar (when `durationMs > 0L`)
2. Timestamp row (position / duration)
3. Secondary controls row: Subtitles (conditional) + Fullscreen
4. Subtitle manual-sync row (when a subtitle is selected)

**After** (verified at `PlayerPlaceholderScreen.kt:868–918`):
1. Seek bar (when `durationMs > 0L`) — `:868–876`
2. **Dedicated Subtitles + Fullscreen row** — `:877–905`
3. Timestamp row (when `durationMs > 0L`) — `:906–918`
4. Subtitle manual-sync row — `:919–943`, unchanged

The `if (durationMs > 0L)` check now wraps the seek bar and timestamp row separately; the controls row sits between them and is still emitted when duration is unknown (e.g. early `Buffering`), preserving prior availability. There is exactly **one** controls row and one instance of each button — source-level hierarchy inspection found no duplication, and no new composable or wrapper was introduced.

---

## 3. Touch targets and spacing preservation

- Controls row keeps `Modifier.fillMaxWidth()`, `Arrangement.spacedBy(8.dp, Alignment.End)`, `verticalAlignment = Alignment.CenterVertically` (`:878–881`).
- Both `IconButton`s keep `sizeIn(minWidth = 48.dp, minHeight = 48.dp)` (`:886`, `:897`).
- Parent `Column` keeps `padding(horizontal = 16.dp, vertical = 12.dp)` and `verticalArrangement = Arrangement.spacedBy(4.dp)` (`:862–863`).
- Icons (`ClosedCaption`, `Fullscreen`/`FullscreenExit`), tints, labels and content descriptions are byte-for-byte unchanged (`:888–903`).
- Timestamp row keeps `fillMaxWidth()`, `Arrangement.SpaceBetween`, `labelMedium` text and `formatMs(...)` calls (`:907–917`). The seek bar composable itself was not modified.

---

## 4. Callbacks and `markInteraction()` intact

- `onOpenSubtitles` and `onToggleFullscreen` are still the same callbacks passed from `PlayerPlaceholderScreen` where they already call `markInteraction()` (`:453`, `:458`).
- `PlayerOverlay` parameter list and the `playerStage` wiring (`:434–463`) were not changed; no callback signature changed.
- No new interaction calls were added or removed; the relocated buttons invoke exactly the same handlers as before.

---

## 5. Behavior preservation

No changes were made to:
- 3-second Playing-only auto-hide (`LaunchedEffect` at `:309–313`) or the non-playing reveal effect (`:317–319`).
- `hideControlsOnSurfaceTap` / tap-to-toggle (`:159–166`, `:1174–1175`) and `markInteraction()` (`:151–154`).
- 200 ms `AnimatedVisibility` fade (`:665–703`).
- Subtitle discovery, selection, dialog, rendering, or manual sync (`SubtitleSelectionDialog` `:509–572`, sync row `:919–943`, controller untouched).
- Fullscreen orientation, `BackHandler`, immersive mode, and system-bar restoration (`:168–183`, `:274–291`, `:1141–1150`).
- Playback lifecycle, `RoutePlaybackController`, `RouteScopedExoPlayerSession`, Media3 track selection, HLS source, VidCore capture, and audio behavior.

---

## 6. Validation results

Command: `.\gradlew assembleDebug testDebugUnitTest lintDebug assembleDebugAndroidTest --console=plain`

| Task | Result | Baseline → now |
|---|---|---|
| `assembleDebug` | **BUILD SUCCESSFUL** — no compiler warnings | unchanged |
| `testDebugUnitTest` | **BUILD SUCCESSFUL** — **342 tests, 0 failures, 0 errors, 1 skipped, 43 suites** | baseline 342 / 0 / 1 / 43 — unchanged |
| `lintDebug` | **BUILD SUCCESSFUL** — **0 errors, 34 warnings** | unchanged; no lint warning mentions `PlayerPlaceholderScreen` |
| `assembleDebugAndroidTest` | **BUILD SUCCESSFUL** — no compiler warnings | unchanged |

Overall: `BUILD SUCCESSFUL in 1m 44s`. **No new warnings.** The existing player-related unit tests (`RoutePlaybackControllerTest`, `RouteScopedExoPlayerSessionTest`, pure seek/format helpers in `PlayerPlaceholderScreen`) all pass unchanged.

---

## 7. Known limitations

- Visual order was confirmed by inspecting the resulting Compose source hierarchy (single bottom `Column`, sibling order at `:868–943`), not by a device run — APK installation and physical-device changes are outside this milestone's scope.
- The P1 audit's portrait-space caveat still applies in principle: the bottom row is unchanged in size and count (no row was added), so this reorder does not increase vertical footprint, but visual confirmation on the Galaxy S9 is deferred to a later verification milestone.
- `durationMs > 0L` is now checked twice (one branch per sibling). This is a deliberate, minimal duplication to keep the controls visible when duration is unknown; no state or abstraction was added.

---

## 8. Confirmation — Quality selection not implemented

No Quality control, video-track discovery, `TrackSelectionOverride` usage, resolution menu, or Media3/HLS change was added. The only behavioral difference is the visual position of the two existing buttons.

---

## 9. Confirmation — no APK installed

No APK was installed, no device or app data was touched, and no implementation beyond the single layout reorder was performed. The only other new artifact is this report.

**STOP:** P2 implementation, validation and reporting complete. P3 was not started.
