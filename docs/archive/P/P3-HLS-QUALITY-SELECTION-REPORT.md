# P3 — HLS Video Quality Selection

**Date:** 2026-11-23.
**Project:** `C:\Users\PC\Documents\Default Project\CineFlow` (`com.cineflow.app`).

---

## 1. Exact files changed

| File | Action | Purpose |
|---|---|---|
| `app/src/main/java/com/cineflow/app/playback/player/VideoQualityCatalog.kt` | **Created** | Pure quality-option discovery, resolution grouping, content-based override signature, and `TrackSelectionParameters` builder that changes only video settings. |
| `app/src/main/java/com/cineflow/app/playback/player/RoutePlaybackController.kt` | Modified | Discovers video qualities in `onTracksChanged`, exposes `videoQualityState`, implements `selectVideoQuality`, applies/re-applies overrides safely, resets state on release. |
| `app/src/main/java/com/cineflow/app/ui/player/PlayerPlaceholderScreen.kt` | Modified | Quality button + `DropdownMenu` in the P2 control row; quality state collected from the controller; all Quality callbacks call `markInteraction()`. |
| `app/src/test/java/com/cineflow/app/playback/player/VideoQualityCatalogTest.kt` | **Created** | 9 focused unit tests. |

No Gradle, manifest, resource, theme, or dependency file was changed.

---

## 2. How available qualities are discovered from Media3

`RoutePlaybackController.onTracksChanged(tracks: Tracks)` now calls `updateVideoQualities(tracks, exo)` **before** the existing subtitle early-return (`RoutePlaybackController.kt:299–311`). Discovery:

- Iterates `tracks.groups`, keeps only `group.type == C.TRACK_TYPE_VIDEO` and `group.isSupported` (`:329–330`).
- For each index, requires `group.isTrackSupported(index)` and reads `Format.width`, `height`, `bitrate`, `frameRate`, `codecs` (`:332–343`).
- Converts those into `VideoTrackCandidate` values and calls the pure `buildVideoQualityChoices` (`VideoQualityCatalog.kt:38–83`).
- Rebuilds `TrackSelectionOverride`s from the **current** `Tracks.Group` instances and exact indices (`:347–355`); no group/index is cached across track changes.

No HLS playlist parser was added; no quality is inferred from the VidCore URL. Labels come only from `Format.height` (e.g. `"720p"`), with an optional detail line containing actual width×height, bitrate, and codec.

---

## 3. Actual resolution choices supported by the implementation

One menu entry per distinct usable `(width, height)` pair, sorted by height descending, then width descending (`VideoQualityCatalog.kt:76–82`). Unknown/zero/negative dimensions are excluded. The menu always contains **Auto**, which is the default (`selectedKey == null` in `VideoQualityState`).

The implementation does **not** assume that any particular resolution exists; the menu is empty (and the Quality button disabled) if Media3 reports no usable video variants.

---

## 4. Duplicate resolutions and multiple groups

- Variants with the same resolution **in the same `Tracks.Group`** are merged into one option with all their indices (`VideoQualityCatalog.kt:62–73`); indices are distinct and sorted, and the override uses the `TrackSelectionOverride(TrackGroup, List<Int>)` API. This keeps equivalent bitrate/frame-rate variants eligible for adaptive selection within the chosen resolution.
- If a resolution appears in **more than one group**, that resolution is omitted (`VideoQualityCatalog.kt:60`), because a single `TrackSelectionOverride` cannot span groups and selecting one group could silently switch codec. The controller also builds overrides only for options whose `groupKey` matches a current group (`RoutePlaybackController.kt:349–355`), so no invalid override is produced.
- Unsupported tracks are excluded at both the controller boundary and in the pure function (`supported` flag).

---

## 5. Exact Auto and fixed-quality selection behavior

`selectVideoQuality(key: String?)` (`RoutePlaybackController.kt:317–325`): `null` selects Auto; a non-null key is rejected if it is not in the current override map; the chosen key is published to UI state and applied on the main thread.

`buildVideoQualityParameters(current, desired)` (`VideoQualityCatalog.kt:102–119`):
- **Auto (`desired == null`):** if a video override exists, `clearOverridesOfType(C.TRACK_TYPE_VIDEO)` + `clearVideoSizeConstraints()`; otherwise returns `null` (no write).
- **Fixed:** `clearOverridesOfType(C.TRACK_TYPE_VIDEO)` then `setOverrideForType(desired)` — all built from `current.buildUpon()`, so text/subtitle overrides and unrelated parameters survive.
- Returns `null` when the content-based signature of the current video override already equals the desired one, so identical parameters are never reapplied.

`applyVideoQuality` (`RoutePlaybackController.kt:368–377`) only assigns `exo.trackSelectionParameters`; failures are swallowed so a rejected track switch cannot fail playback.

---

## 6. Evidence that subtitle overrides are preserved

- `buildVideoQualityParameters` starts from `current.buildUpon()` and clears only `C.TRACK_TYPE_VIDEO` (`VideoQualityCatalog.kt:107–118`); it never calls `clearOverrides()` or changes `setTrackTypeDisabled`.
- The existing `applySubtitleSelection` remains unchanged and likewise clears only `C.TRACK_TYPE_TEXT` (`RoutePlaybackController.kt` unchanged section).
- Executed tests assert this directly: with a text override in `TrackSelectionParameters`, a fixed video override yields **both** overrides; Auto removes only the video one; Auto on an already-Auto configuration returns `null` (`VideoQualityCatalogTest.kt`, `fixed selection sets the correct video indices and keeps subtitle override`, `auto clears only the video override and preserves subtitle override`, `identical override is not reapplied`).

---

## 7. Track-change and feedback-loop handling

- Quality discovery runs before the subtitle early-return (`:301–303`).
- `videoOverrides` is rebuilt on every `onTracksChanged`, so stale group/index references cannot persist (`:347–358`).
- If the selected resolution disappears, `selectedQualityKey` is cleared and the state publishes Auto (`:359–363`), then `applyVideoQuality` clears the video override on the next line (`:365`).
- Applying an override can trigger another `onTracksChanged`; the second pass sees an identical override via `qualityOverrideSignature` and `buildVideoQualityParameters` returns `null` — **no repeated write, no loop** (`VideoQualityCatalog.kt:85–94, 105–106`).
- `clearVideoSizeConstraints()` on Auto restores Media3's normal adaptive selection without touching audio or text settings.

---

## 8. Confirmation that player/session/source recreation does not occur

Quality paths only mutate `ExoPlayer.trackSelectionParameters`. There is no call to `setMediaSource`, `setMediaItem`, `prepare()`, `seekTo`, `retry()`, `startResolution()`, or `RouteScopedExoPlayerSession.release()` from quality code. `preparedSourceKey`, `masterResolvedHandled`, `runToken`, `AttachedVidcoreCaptureHost`, `VidcoreHlsMediaSourceFactory`, and `VidcorePlaybackHeaders` were not touched. Playback position and the route-scoped player instance are therefore preserved.

---

## 9. UI layout and accessibility details

- Row order is now **Quality → Subtitles → Fullscreen** (`PlayerPlaceholderScreen.kt:900–983`), end-aligned with `spacedBy(8.dp, Alignment.End)`, inside the existing 16/12 dp padded, 4 dp-spaced bottom column.
- Quality is an `OutlinedButton` with `minHeight = 48.dp`, text `Auto` or the active resolution label, and `contentDescription = "Quality: <label>"` (`:908–923`).
- `DropdownMenu` lists Auto plus the available options; the active entry shows a Check icon; the menu closes only when `selectVideoQuality` accepts the choice (`:924–963`).
- The button is disabled when `qualityState.isAvailable == false`, so no fabricated quality can be selected.
- All Quality callbacks call `markInteraction()` in `PlayerPlaceholderScreen` (`onOpenQuality`, `onSelectQuality`), preserving 3 s Playing-only auto-hide, surface tap-to-toggle, 200 ms fade, seek/timestamp, subtitle and fullscreen behavior.
- No new state source: quality state is collected from `RoutePlaybackController.videoQualityState` through a small `videoQualityStateFor` helper; the controller remains the single source of truth.

---

## 10. Tests added and results

`VideoQualityCatalogTest` — **9 tests, 0 failures**:
1. Auto default with no fabricated choices.
2. Resolutions derived from metadata and sorted (1080p / 720p / 480p).
3. Duplicate same-resolution variants in one group → one entry with merged indices.
4. Same resolution in different groups → omitted.
5. Unsupported and unknown-dimension tracks excluded.
6. Fixed selection uses correct group/indices and keeps the subtitle override.
7. Auto clears only the video override and preserves the subtitle override.
8. Identical override is not reapplied.
9. Override signature is content-based and distinguishes indices.

Full suite: **351 tests, 0 failures, 0 errors, 1 skipped, 44 suites** (P2 baseline 342 / 0 / 1 / 43 → +9 tests, +1 suite).

---

## 11. Build, lint, and Android-test validation

Command: `.\gradlew assembleDebug testDebugUnitTest lintDebug assembleDebugAndroidTest --console=plain`

| Task | Result | P2 baseline → now |
|---|---|---|
| `assembleDebug` | **BUILD SUCCESSFUL** — no compiler warnings | unchanged |
| `testDebugUnitTest` | **BUILD SUCCESSFUL** — 351 / 0 / 0 / 1 / 44 | +9 tests, +1 suite |
| `lintDebug` | **BUILD SUCCESSFUL** — **0 errors, 34 warnings** | unchanged |
| `assembleDebugAndroidTest` | **BUILD SUCCESSFUL** — no compiler warnings | unchanged |

**New warnings: none.** An initial lint run surfaced 4 `UnsafeOptInUsageError` findings in the new catalog file; these were resolved by applying the same file-level opt-in suppression already used by `PlayerPlaceholderScreen.kt`. No lint warning mentions any changed file. Overall `BUILD SUCCESSFUL in 38s`.

Source inspection confirmed: correct group/index handling, subtitle overrides preserved, no player/source recreation, no stale override application, and no `onTracksChanged` feedback loop.

---

## 12. Known limitations

- **No physical verification was performed.** Actual switch behavior, visible track list, and portrait/fullscreen crowding must be checked on a device in a later milestone; no APK was installed here.
- Same-resolution variants split across multiple `TrackGroup`s are intentionally omitted, so a real HLS stream using that layout will not offer that resolution. This is a deliberate safety choice over an ambiguous codec/track switch.
- Labels use height (`720p`) with width/bitrate/codec in secondary text; unusual or non-standard heights simply render as `<height>p`.
- `TrackSelectionParameters` changes can produce an extra `onTracksChanged`; the signature guard prevents repeated writes but a device trace was not captured.
- Quality state resets on route release (no cross-route persistence), consistent with the route-scoped player session.

---

## 13. Confirmation — no APK installed / no physical test

No APK was installed, no device or app data was touched, and no physical-device test was performed. No dependency, Gradle, manifest, resource, or theme change was made. P4/another milestone was not started.

**STOP:** P3 implementation, validation, and reporting complete.
