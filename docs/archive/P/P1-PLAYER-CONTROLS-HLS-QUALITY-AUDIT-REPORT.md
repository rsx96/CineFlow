# P1 — Player Controls & HLS Quality Audit

**Date:** 2026-11-23.
**Project:** `C:\Users\PC\Documents\Default Project\CineFlow` (`com.cineflow.app`).
**Type:** Read-only audit preparing two future player changes. **No Kotlin, XML, Compose, resource, manifest or Gradle file was modified; no APK was installed; no implementation was started.**

---

## 1. Exact player UI files and relevant composables

| File | Relevant declarations |
|---|---|
| `app/src/main/java/com/cineflow/app/ui/player/PlayerPlaceholderScreen.kt` | `PlayerPlaceholderScreen` (`:117–507`) — route-level state, capture/controller lifecycle, `playerStage`; `PlayerSurface` (`:574–705`) — surface, tap layer, loading, `AnimatedVisibility`; `PlayerOverlay` (`:708–944`) — **the in-player controls**; `SubtitleSelectionDialog` (`:509–572`); `PlaybackSeekBar` (`:1044–1128`); pure helpers `togglePlayPause` (`:1130`), `hideControlsOnSurfaceTap` (`:1174`), `shouldConsumeSurfaceTouches` (`:1181`). |
| `app/src/main/java/com/cineflow/app/ui/player/AttachedVidcoreCaptureHost.kt` | Attached hidden WebView host; one session per `runToken` (`:54–66`), single master result per token (`:45–52`), navigation start gate (`:83–94`), WebView destroyed on disposal (`:96–104`). |
| `app/src/main/java/com/cineflow/app/playback/player/PlaybackUiState.kt` | Route-scoped UI states (`ResolvingSource`, `Preparing`, `Buffering`, `Ready`, `Playing`, `Paused`, `Ended`, failures) — no track/quality state exists today. |
| `app/src/main/java/com/cineflow/app/playback/player/RoutePlaybackController.kt` | Player/session owner; `startPlayback` (`:65–76`), `prepareInternal` (`:202–255`), `ensureListener`/`onTracksChanged` (`:257–301`), `applySubtitleSelection` (`:303–339`), subtitle offset APIs (`:120–198`), `seekTo`/`seekBy`/`pause`/`play` (`:341–355`), `release` (`:357–372`). |
| `app/src/main/java/com/cineflow/app/playback/player/RouteScopedExoPlayerSession.kt` | Single `ExoPlayer` per route; `acquirePlayer` (`:36–42`), idempotent `release` (`:54–63`). |
| `app/src/main/java/com/cineflow/app/playback/player/CineFlowExoPlayerFactory.kt` | Creates a plain `ExoPlayer` with audio attributes only (`:35–40`); **no track-selection configuration**. |
| `app/src/main/java/com/cineflow/app/playback/player/VidcoreHlsMediaSourceFactory.kt` | `DefaultMediaSourceFactory` + `DefaultHttpDataSource` with Vidcore request properties (`:43–62`); `buildMediaItem` sets URI and `MimeTypes.APPLICATION_M3U8` (`:121–145`) and attaches external SRT configs. |
| `app/src/main/java/com/cineflow/app/playback/source/VidcorePlaybackSourceResolver.kt`, `VidcoreWebViewCaptureSession.kt`, `HlsCandidateEvaluator.kt` | Passive capture → `PlaybackSourceResolutionResult.Resolved(sourceUri)` (resolver `:29–35`); only a master-candidate URI is passed onward. |

No existing Quality/Resolution control or video-track model exists anywhere in `ui/player` (targeted grep found only source-resolution terms).

---

## 2. Existing control layout and proposed revised order

**Current bottom overlay** (`PlayerOverlay.kt:853–942`): a single `Column` with `verticalArrangement = Arrangement.spacedBy(4.dp)`, `padding(horizontal = 16.dp, vertical = 12.dp)`, bottom scrim:

1. `PlaybackSeekBar` — only when `durationMs > 0L` (`:868–875`).
2. **Timestamp row** — position/duration `Text`s in a `fillMaxWidth()` `Row` with `Arrangement.SpaceBetween` (`:876–886`).
3. **Secondary controls row** — `Row(fillMaxWidth, spacedBy(8.dp, Alignment.End))` containing Subtitles `IconButton` (only when `subtitleTracks.isNotEmpty()`, `:893–904`) **and** Fullscreen `IconButton` (`:905–914`). Both are 48 × 48 dp.
4. Subtitle manual-sync row (Earlier / offset / Later / Reset) when a subtitle is selected (`:916–940`).

Therefore **Fullscreen and Subtitles already share one row, but that row sits *below* the timestamp line**, not above it.

**Seek bar vs timestamp constraints are independent:** the seek bar is a 48 dp-tall `Box` with a 24 dp `Canvas` and its own `pointerInput(durationMs)` (`:1060–1087`); the timestamp row is a plain `Row` with `labelMedium` text. They are siblings, so reordering around them requires no layout-contract change.

**Exact proposed adjustment:**
- Keep the seek bar where it is.
- Insert a new dedicated row **immediately before the timestamp row**, using the existing secondary-row modifiers: `fillMaxWidth()`, `Arrangement.spacedBy(8.dp, Alignment.End)`, `verticalAlignment = CenterVertically`, each control `sizeIn(minWidth = 48.dp, minHeight = 48.dp)`.
- Contents (aligned end): **Quality**, **Subtitles** (existing conditional button), **Fullscreen** (existing button). Remove the old secondary row at `:888–915` so buttons are not duplicated.
- Emit this new row in the `else` branch of `:865–941` but **outside** `if (durationMs > 0L)`, so the controls remain available while duration is unknown; when `durationMs > 0`, the row is literally directly above the timestamp line.
- Keep the subtitle-sync row after the timestamps (unchanged), the 4 dp `spacedBy`, 16/12 dp padding, scrim, and 200 ms fade.
- Add a `DropdownMenu` anchored to the Quality button, following the existing `AlertDialog`/`RadioButton` selection idiom in `SubtitleSelectionDialog` (`:509–572`).

**Portrait-space risk:** the non-fullscreen portrait surface is a 16:9 box (`:487–490`), and the code already contains a comment (`:841–843`) about bottom-area insets pushing controls out of that clipped surface. Adding a 48 dp row consumes additional vertical space. Implementation must visually verify portrait (and landscape/fullscreen) and may need to collapse the sync row or reduce padding — but that is an implementation-time check, not a redesign.

---

## 3. Existing auto-hide/tap behavior and how it will be preserved

- `markInteraction()` (`:151–154`) sets `controlsVisible = true` and increments `lastInteractionTick`. Every existing overlay callback uses it (`:450–461`).
- Surface tap: `toggleControlsFromSurface()` (`:159–166`) hides only when `hideControlsOnSurfaceTap(controlsVisible, uiState)` is true — i.e. visible **and** `Playing` (`:1174–1175`); paused/buffering/error taps keep controls visible; hidden controls are revealed by a tap.
- Auto-hide: `LaunchedEffect(controlsVisible, uiState, lastInteractionTick)` (`:309–313`) waits 3 s only while `Playing`; any interaction bumps the tick and restarts the timer. A second effect (`:317–319`) reveals controls for every non-playing state.
- Visibility animation: `AnimatedVisibility` with 200 ms fade in/out (`:665–703`); hidden controls are removed from the tree so they cannot intercept video taps.
- Fullscreen orientation and immersive mode: `enterFullscreen`/`exitFullscreen` (`:168–183`), `DisposableEffect` (`:282–291`), `setImmersiveMode` (`:1141–1150`) — entirely independent of the control rows.
- **Preservation rule for the new Quality control:** every Quality interaction (open menu, choose Auto/fixed, dismiss) must call `markInteraction()` exactly like the other callbacks. No change to `hideControlsOnSurfaceTap`, the 3 s timer, `AnimatedVisibility`, or Back handling (`:274–280`).

---

## 4. Existing Media3 track-discovery architecture and relevant APIs

**Path:** `VidcoreSourcePageUrlBuilder.build(request)` → `AttachedVidcoreCaptureHost` (one attached hidden WebView, one `VidcoreWebViewCaptureSession` per `runToken`) → `Resolved(sourceUri)` delivered once (`:363–374`) → `RoutePlaybackController.startPlayback(sourceUri)` (guarded by `preparedSourceKey`, `:66–76`) → `VidcoreHlsMediaSourceFactory.createMediaSource` → `MediaItem` with `APPLICATION_M3U8` → `ExoPlayer.setMediaSource` + `prepare()` (`:225–235`).

**Track observation is already in place:** `RoutePlaybackController.ensureListener` implements `onTracksChanged(tracks: Tracks)` (`:287–297`) and inspects `tracks.groups`, `g.type == C.TRACK_TYPE_TEXT`, `g.getTrackFormat(i).id`; `applySubtitleSelection` (`:303–339`) reads `exo.currentTracks.groups` and applies `TrackSelectionOverride(group.mediaTrackGroup, 0)`. All accesses are read-only with respect to media playback.

**Media3 1.12.0-beta01 APIs verified directly from the local `media3-common-1.12.0-beta01.aar` (`classes.jar`, `javap`):**
- `TrackSelectionParameters.Builder.setOverrideForType(TrackSelectionOverride)`, `addOverride(...)`, `clearOverride(TrackGroup)`, `clearOverridesOfType(int)`, `clearOverrides()`, `setTrackTypeDisabled(int, boolean)`, `setMaxVideoSize(int,int)`, `clearVideoSizeConstraints()`, `build()`.
- `TrackSelectionOverride(TrackGroup, int)` and `TrackSelectionOverride(TrackGroup, List<Integer>)`; public fields `mediaTrackGroup`, `trackIndices`.
- `Tracks.Group.getMediaTrackGroup()`, `getTrackFormat(int)`, `getType()`, `isSelected()` (and `getLength()` used in project code).
- `Format.width`, `height`, `bitrate`, `averageBitrate`, `frameRate`, `codecs`, `sampleMimeType`, `id`.

Dependency evidence: `gradle/libs.versions.toml:8` (`media3 = "1.12.0-beta01"`), `:49–51` (exoplayer, exoplayer-hls, ui); `app/build.gradle.kts:113–115`.

**Current video-track constraints:** none. `DefaultCineFlowExoPlayerFactory` (`:35–40`) uses default parameters; `VidcoreHlsMediaSourceFactory` attaches only subtitle configs. `RoutePlaybackController` clears/sets overrides **only for `C.TRACK_TYPE_TEXT`** (`:310–335`). Adaptive ABR is therefore already the default ("Auto" today).

---

## 5. Evidence that HLS variants are exposed as selectable tracks

- **Architectural evidence:** the source is explicitly built as `MimeTypes.APPLICATION_M3U8` (`VidcoreHlsMediaSourceFactory.kt:129`) and `media3-exoplayer-hls` is on the classpath; Media3's `DefaultMediaSourceFactory` delegates to `HlsMediaSource`, which parses a master playlist into video `TrackGroup`s. No custom HLS parser exists in the project (`HlsCandidateEvaluator` only classifies captured URLs, `:37–75`).
- **In-code evidence:** `onTracksChanged(tracks: Tracks)` already runs on the live player (`:287`) and reads group type/format; the controller successfully applies a text-track override from those groups (`:320–327`). The same `Tracks.Group`/`Format` mechanism yields video variants.
- **Limitation:** no runtime track dump or device evidence of this specific stream's variants exists in the repository or milestone reports. Therefore the menu must be populated **only from the live `Tracks` reported by Media3**, and no assumption about 1080p/720p/any resolution may be encoded in code or docs.

---

## 6. Proposed Auto / fixed-quality selection design

1. Add a small immutable model in `playback/player` (e.g. `VideoQualityOption`): `Auto` plus fixed entries holding `Tracks.Group` identity + the list of track indices that share a resolution, and a derived label.
2. In `RoutePlaybackController`, derive options inside `onTracksChanged` (before the existing subtitle early-return at `:289`) from video groups (`g.type == C.TRACK_TYPE_VIDEO`), reading each `Format.width/height/bitrate/frameRate/codecs`. Publish via a `StateFlow` (or callback) so the UI can render without touching the player.
3. `selectVideoQuality(option)` runs via `runOnMain` (`:380`) and mutates **only** video parameters on the existing player:
   - **Auto:** `exo.trackSelectionParameters.buildUpon().clearOverridesOfType(C.TRACK_TYPE_VIDEO).clearVideoSizeConstraints().build()` (no text/audio changes).
   - **Fixed:** `clearOverridesOfType(C.TRACK_TYPE_VIDEO)` then `setOverrideForType(TrackSelectionOverride(group.mediaTrackGroup, indices))`, building from `exo.trackSelectionParameters` so existing text overrides are preserved.
   - Store the chosen key in the controller and re-apply it in `onTracksChanged` when new groups appear (mirroring the subtitle re-apply at `:294–296`).
4. Expose selected mode in the menu with a radio/check indicator; the Quality button label can show `Auto` or the active resolution.
5. UI state may remain route-local in `PlayerPlaceholderScreen` (as `subtitleTracks`/`selectedSubtitleKey` are, `:140–142`) fed by the controller's flow; no new persistent storage.

**Multiple variants with the same resolution:** group by the derived `(width, height)` pair when both are positive; select all indices of that resolution **within the same `TrackGroup`** via the `List<Int>` override constructor so bitrate/frame-rate/codec siblings remain eligible for ABR. Do not create one menu row per bitrate/fps/codec. If variants of one resolution span multiple groups, `setOverrideForType` supports one group per type — implement a documented fallback (prefer the group containing the highest-bitrate matching format, or use `setMaxVideoSize`/`setMaxVideoBitrate` constraints) rather than fabricating duplicate entries.

**Unavailable metadata:** skip formats with missing/zero dimensions for fixed labels; if no usable video groups exist, disable (or hide) the Quality control and keep `Auto` implied. Never display guessed resolutions.

---

## 7. Lifecycle and playback-position preservation strategy

- Quality changes call only `trackSelectionParameters` mutation on the already-acquired `ExoPlayer`; they must **not** call `retry()`, `startResolution()`, `prepareInternal`, `setMediaSource`, `setMediaItem`, `seekTo`, or alter `runToken` / `masterResolvedHandled` / `preparedSourceKey`.
- `AttachedVidcoreCaptureHost` remains untouched (`AttachedVidcoreCaptureHost.kt:45–66, 75–79`); no new WebView capture or URL resolution occurs.
- `RouteScopedExoPlayerSession` remains the sole player owner (`RouteScopedExoPlayerSession.kt:36–63`); no new player instance is created.
- `RoutePlaybackController.prepareInternal` rebuilds the media source for late subtitle discoveries (`:79–96`) but keeps the same player and restores position (`resumePositionMs`/`playWhenReady`, `:215–241`). The stored quality mode must be re-applied after that rebuild through `onTracksChanged`.
- Seek/rebuffer/playlist refresh do not change `TrackSelectionParameters`; only group identity can change, which the `onTracksChanged` re-apply handles. Playback position is untouched by parameter changes.
- Route exit/release (`PlayerPlaceholderScreen.kt:252–272, 329–341`; controller `:357–372`) can clear the stored selection; no cross-route state is retained.

---

## 8. Risk and compatibility findings

| Risk | Assessment / mitigation |
|---|---|
| Media3 1.12.0-beta01 API drift | All required APIs were verified in the exact local AAR; the controller already uses `@OptIn(UnstableApi::class)` (`:28`) and the UI file suppresses unsafe-opt-in warnings (`:1`). No new dependency needed. |
| Subtitle override collision | `applySubtitleSelection` builds from current `trackSelectionParameters` and clears only TEXT overrides (`:309–335`). Quality code must do the same for VIDEO and must never call `clearOverrides()` or `setDisabledTrackTypes` globally. `refreshTextTrackForCues` (`:191–198`) captures/restores params on the main thread; main-thread serialization prevents interleaving with a quality write. |
| `onTracksChanged` early return | Current listener returns when no subtitle is selected (`:289`); quality discovery must run **before** that return. |
| Multiple video groups per resolution | `TrackSelectionOverride` indices apply within one `TrackGroup`; design a documented fallback rather than duplicate menu rows. |
| Portrait overlay crowding | Adding a 48 dp row in a 16:9 portrait surface may push controls out of view; verify on device and adjust padding/collapse sync row if needed. |
| Playback state interaction | Quality change during `Buffering`/`Preparing` should be allowed to set parameters but must not emit an artificial `Playing` state; `mapPlaybackUiState` (`:386–398`) remains the only state source. |
| Fullscreen/orientation | Independent of control rows; no changes required. |
| Audio / player lifecycle / capture / HLS URL | No changes proposed; audio track selection untouched. |
| Extra dependencies / Gradle changes | None required. |

---

## 9. Exact files expected to change during implementation

| File | Expected change |
|---|---|
| `app/src/main/java/com/cineflow/app/ui/player/PlayerPlaceholderScreen.kt` | Move Fullscreen/Subtitles into a dedicated row above timestamps; add Quality button + menu; thread controller quality state/callbacks through `PlayerSurface` → `PlayerOverlay`; call `markInteraction()` from all new callbacks. |
| `app/src/main/java/com/cineflow/app/playback/player/RoutePlaybackController.kt` | Discover video variants in `onTracksChanged`, expose quality options/selected mode, implement Auto/fixed selection with type-scoped `TrackSelectionParameters`, re-apply after track/source changes. |
| `app/src/main/java/com/cineflow/app/playback/player/VideoQualityOption.kt` (new) | Small immutable quality option model + label derivation from actual `Format` values. |
| `app/src/test/java/com/cineflow/app/playback/player/RoutePlaybackControllerTest.kt` | Tests for option derivation, duplicate-resolution merging, Auto/fixed parameter changes, and preservation of subtitle/audio parameters. |
| Possibly `app/src/test/java/com/cineflow/app/ui/player/...` | Pure helper tests for label derivation/ordering if extracted. |

`CineFlowExoPlayerFactory`, `RouteScopedExoPlayerSession`, `VidcoreHlsMediaSourceFactory`, `VidcorePlaybackHeaders`, all `playback/source/*`, subtitle files, `CineFlowApp`, detail screens, catalogue screens, OneTV and DirectStreamPlayer are **not** expected to change. No XML/Gradle/manifest change is expected unless new labels are added to `strings.xml` (current player UI uses literal strings, e.g. `"Subtitles"` at `:518`, so strings are optional).

---

## 10. Confirmation — no files modified

This was a read-only audit. No Kotlin, XML, Compose, resource, manifest, Gradle, test or report file was created, edited or deleted. No APK was installed and no device state was changed. The only new file is:

`C:\Users\PC\Documents\Default Project\CineFlow\P1-PLAYER-CONTROLS-HLS-QUALITY-AUDIT-REPORT.md`

**STOP:** Audit complete. P2/P3 implementation was not started.
