# CineFlow — TV Shows & Episode Experience Audit (Read-Only)

**Date:** 2026-11-22.
**Project:** `C:\Users\PC\Documents\Default Project\CineFlow` only. OneTV / DirectStreamPlayer untouched.
**Mode:** READ-ONLY inspection and reporting. **No source file was modified. No build/test run was required for this audit** (existing tests were read, not executed).

**Evidence labels used below:**
- **[SOURCE]** — verified directly in the current source.
- **[OBSERVATION]** — visual/UX observation inferred from the source layout (not device-verified).
- **[RECOMMENDATION]** — proposed change for M3, not implemented.

---

## 1. Exact files and components inspected

**TV detail screen and presentation**
- `ui/details/TvDetailsPlaceholderScreen.kt` — `TvDetailsPlaceholderScreen`, `tvDetailsViewModel`, `TvDetailsContent`, `TvDetailsStateScaffold`, `TvDetailsLoadingState`, `TvDetailsNotFoundState`, `TvDetailsErrorState`, `tvDetailsErrorMessage`, `TvDetailsSuccessContent`, `TvDetailsBackdropHeader`, `TvDetailsBody`, `TvDetailsPoster`, `TvDetailsPrimaryInfo`, `TvDetailsSupportingMetadata`, `TvSeasonSection`, `TvSeasonSelector`, `TvSeasonEpisodesContent`, `EpisodeRow`.
- `ui/details/TvDetailsPresentation.kt` — `TvDetailsPresentation`, `toPresentation`, `formatTvFirstAirYear`, `formatTvVoteRating`, `formatTvRuntime`, `visibleTvMetadataItems`, `TvSupportingMetadata`, `toSupportingMetadata`, `hasAnyTvSupportingMetadata`, `TvEpisodePresentation`, `Episode.toPresentation`, `tvEpisodeStableKey`, `formatTvEpisodeNumber`, `episodeMetadataItems`.

**State / ViewModel / navigation**
- `ui/presentation/TvDetailsUiState.kt` (`Loading`/`Success`/`NotFound`/`Error`).
- `ui/presentation/TvSeasonUiState.kt` (`None`/`Loading`/`Success`/`Empty`/`Error`, `selectDefaultSeasonNumber`, `seasonDisplayName`, `isSelectableSeason`).
- `ui/presentation/TvDetailsViewModel.kt` (`load`, `retry`, `selectSeason`, `retrySeason`, `selectEpisode`, `loadSeason`, `clearSeasonState`, generation guard).
- `ui/navigation/TvDetailsNavigation.kt`, `ui/navigation/PlayerNavigation.kt`, `ui/CineFlowApp.kt` (route state and overlay composition).

**Data / domain / playback contracts**
- `domain/model/TvShowDetails.kt`, `Season.kt`, `SeasonDetails.kt`, `Episode.kt`.
- `data/tmdb/dto/EpisodeDtos.kt`, `data/tmdb/repository/TmdbMappers.kt` (season/episode mapping).
- `data/tmdb/config/TmdbImageUrls.kt`, `data/tmdb/repository/TmdbRepository.kt` (in-memory cache only).
- `playback/model/SelectedEpisode.kt`, `PlaybackRequest.kt`.
- `ui/image/TmdbImage.kt` (`CineFlowTmdbImage`, `TmdbImageType`).
- `res/values/strings.xml` (TV detail labels).

**Movie detail (comparison only, not to be changed)**
- `ui/details/MovieDetailsScreen.kt`, `MovieDetailsPlaceholder.kt`, `MovieDetailsPresentation.kt`.

**Tests read**
- `ui/presentation/TvDetailsViewModelTest.kt` (30 tests), `ui/details/TvDetailsPresentationTest.kt` (12), `ui/navigation/TvDetailsNavigationTest.kt` (6), `ui/navigation/PlayerNavigationTest.kt` (8).

---

## 2. Current screen architecture and data flow — [SOURCE]

1. `CineFlowApp` holds `tvDetailTvId`/`tvDetailOrigin` in `rememberSaveable`, renders the TV detail screen as an **overlay above the active top-level destination**, and keeps the active destination composed underneath. `playerRoute` is a plain `remember` (not saved).
2. `TvDetailsPlaceholderScreen(tvId, onBack, onPlayEpisode)` obtains a `TvDetailsViewModel` keyed `tv-details-$tvId` from `CineFlowApplication.tmdbRepository`, collects four `StateFlow`s — `uiState`, `selectedSeasonNumber`, `seasonUiState`, `selectedEpisodeHandoff` — and forwards them plus callbacks to `TvDetailsContent`.
3. `TvDetailsContent` dispatches on `TvDetailsUiState`: `Loading` → spinner + "TMDB TV ID" text; `NotFound` → message + ID; `Error` → message + retry (only when `isRetryable`); `Success` → `TvDetailsSuccessContent`.
4. `init { load() }` fetches `repository.getTvShowDetails(tvId)`. On success, `onShowDetailsLoaded` picks a default season via `selectDefaultSeasonNumber(details.seasons)` and calls `loadSeason`, which fetches `repository.getSeasonDetails(tvId, seasonNumber)` and stores its `episodes` in `TvSeasonUiState`.
5. `TvDetailsSuccessContent` puts the entire screen in **one `Column` with `verticalScroll(rememberScrollState())`**: backdrop header → poster + primary info → tagline → supporting metadata → overview → season section (chips + selected banner + episode rows) → spacer.
6. Episode selection is local: `selectEpisode` validates the episode belongs to the displayed season, then builds an immutable `SelectedEpisode` handoff. Tapping a row **selects only**; the separate "Play selected episode" button (shown in the selected banner) starts playback.

**[OBSERVATION]** Because everything shares one scroll container, the season selector and episode list sit below a 16:9 backdrop plus a tall poster row plus an unbounded overview — reaching the first episode can require substantial scrolling on a phone.

---

## 3. Season selector findings

**How seasons are loaded** — [SOURCE]: `TvShowDetails.seasons` comes from the show-details TMDB response and is mapped to `Season` by `TmdbMappers`. The selected season's episodes are fetched separately via `getSeasonDetails(tvId, seasonNumber)`; there is no full-season preload.

**Where selection is stored / how it changes** — [SOURCE]: `_selectedSeasonNumber: MutableStateFlow<Int?>` in `TvDetailsViewModel`. `selectSeason(seasonNumber)` validates the number against the provided seasons, ignores a duplicate request while that season is loading, then calls `loadSeason`. `loadSeason` cancels the previous job, increments `seasonRequestGeneration`, sets the selected number, clears episode selection, emits `TvSeasonUiState.Loading`, then replaces it with `Success`/`Empty`/`Error` (stale results are discarded by generation + selected-number checks).

**Season 0 (specials)** — [SOURCE]: **not hidden.** `isSelectableSeason` only requires a non-null `seasonNumber`; `selectDefaultSeasonNumber` prefers the first *regular* season with `episodeCount > 0`, but falls back to the first listed season (which may be 0). `seasonDisplayName` returns TMDB's name when present, otherwise "Specials" for 0. `SelectedEpisode.from` accepts season 0. Tests explicitly cover `season 0 remains selectable`, `season 0 selection is preserved in handoff`, and the fallback-to-season-0 case. Do not assume specials should be removed.

**Consistency across recomposition/navigation** — [SOURCE + Android semantics]: the ViewModel is scoped by key to the owning `ViewModelStoreOwner` (the Activity), so the selected season survives recomposition and in-process navigation, including entering/leaving the player overlay (TV details stays composed underneath). There is **no** `SavedStateHandle`/`rememberSaveable` for the season number, so it is **not** restored after process death (only the detail route IDs are saved).

**Season switch and episode list / scroll** — [SOURCE]: the episode list is reset (replaced by `Loading` then new episodes) and the selected episode handoff is cleared on every `loadSeason`. **[SOURCE]** There is **no explicit scroll reset** — the single `rememberScrollState()` is not keyed and no `scrollTo(0)` is issued, so a vertical scroll offset is preserved (and merely clamped if the new season is shorter). **[OBSERVATION]** Switching seasons while scrolled into the episode list can therefore land the user mid-list or past the end of a shorter season.

**Dropdown / bottom sheet feasibility** — [SOURCE]: `TvSeasonSelector` is a private leaf composable — a horizontal `Row` of `FilterChip`s with its own `rememberScrollState()`, taking only `seasons`, `selectedSeasonNumber`, and `onSelectSeason`. It has no ViewModel coupling. **[RECOMMENDATION]** It can be swapped for an `ExposedDropdownMenuBox` or `ModalBottomSheet` purely as a local UI change (Material3 is already a dependency); the ViewModel, data flow and screen structure need not change. For shows with many seasons, a chip row requires horizontal scrubbing; a dropdown/sheet with name + episode count is a contained improvement.

---

## 4. Episode cards

**Thumbnail** — [SOURCE]: `EpisodeRow` renders `CineFlowTmdbImage` with `Modifier.width(140.dp)` and `aspectRatio = 16f/9f` (`ContentScale.Crop`), using TMDB still size `w185` (`TmdbImageUrls.STILL_SIZE`). At 140dp wide the image is ~79dp tall; `TmdbImageType.EpisodeStill` supplies a placeholder/error icon.

**Card layout** — [SOURCE]: `Surface(fillMaxWidth, sizeIn(minHeight = 48.dp))`, `clickable(role = Button, onClickLabel = displayTitle)`, `Row(padding = 12.dp, spacedBy = 12.dp, verticalAlignment = Top)`, thumbnail then a `weight(1f)` text column. Selected state = `primary.copy(alpha = 0.12f)` background plus a 1dp `primary` border; otherwise `surfaceVariant.copy(alpha = 0.35f)`.

**Text** — [SOURCE]: title `titleMedium`, prefixed `N. ` when an episode number exists (fallback strings `Episode %1$d` / `Episode`); metadata `bodyMedium` joined with `" • "` in order runtime • air date • rating (`episodeMetadataItems`); overview `bodyMedium` rendered with **no `maxLines` and no `overflow`**, so it is unbounded.

**[OBSERVATION] / smallest improvements:**
- [RECOMMENDATION] On a narrow portrait screen the fixed 140dp thumbnail plus paddings leaves roughly half the width for text; making the thumbnail responsive (e.g., 88–140dp by `BoxWithConstraints`) recovers text space.
- [RECOMMENDATION] Cap the overview to 2–3 lines with `TextOverflow.Ellipsis` (or expand-on-tap) — currently long descriptions make cards very tall.
- [RECOMMENDATION] All episodes are composed eagerly in a `Column` (no `LazyColumn`/keys); a season with 20+ episodes is a composition/scroll cost. `tvEpisodeStableKey` exists but is **only used in tests** — a lazy list could reuse it.
- [SOURCE] There is no per-card Play button; only the selected-episode banner exposes "Play selected episode".
- [SOURCE] **Developer-facing / stale wording:** `tv_details_episode_selected` = `"Selected for future player: %1$s"`; `tv_details_placeholder_unfinished` = `"Unfinished TV Details (navigation placeholder). TV data loading is not implemented yet."` (unused); `tv_details_placeholder_id` = `"TMDB TV ID: %1$d"` shown in loading/not-found/error. `tv_details_loaded_id` and `tv_details_episode_selected_content_description` are also unused. [RECOMMENDATION] Replace with user-facing copy in M3.

---

## 5. Playback / navigation behavior — [SOURCE]

- `EpisodeRow` tap → `onSelectEpisode(episode)` → `TvDetailsViewModel.selectEpisode` → validates membership in the displayed season, builds `SelectedEpisode` (IDs and safe display metadata only; no URLs/credentials), stored in `_selectedEpisodeHandoff`. No repository or network call is triggered (test verified).
- Banner button → `onPlayEpisode(SelectedEpisode)` → `CineFlowApp.onOpenTvPlayer` → `SelectedEpisode.toPlaybackRequest()` → `PlaybackRequest.TvEpisode` → `openPlayer(..., PlayerOrigin.Tv(TvDetailsRoute))`; player is an overlay and TV details stays composed underneath; back returns to the recorded TV detail origin.
- `SelectedEpisode.from` returns `null` for invalid show/episode IDs, season < 0, missing episode number, or blank names — safe failure, no fabricated identity.
- **[SOURCE]** No watched, playing, or completion flag is passed into the player or back into the detail screen. Episode selection is purely a handoff selection, not a progress signal.

---

## 6. Actual persistence capabilities and limitations — [SOURCE]

**There is no persistent watch progress of any kind.** Verified by scanning all of `app/src/main/java` for `SharedPreferences`, `DataStore`, Room/`@Entity`, `Bundle`/`SavedStateHandle`, file writes and progress-related symbols:

- No watched-episode flag, no last-watched episode, no saved playback position, no Continue Watching data, and no episode completion status exists.
- `rememberSaveable` in `CineFlowApp` stores only navigation IDs/origins (`selectedDestination`, movie/TV detail IDs and origins); `playerRoute` is plain `remember`. These are navigation state, **not** viewing progress.
- Player position/duration/buffered values in `PlayerPlaceholderScreen` are `remember`ed and polled from the live `Player` every 500 ms; `RoutePlaybackController`/`RouteScopedExoPlayerSession` are in-memory and released on route disposal. No persistence and no restoration on return.
- The only disk writes are the Coil image cache (`cacheDir/image_cache`) and the subtitle session cache (ephemeral `.srt` files) — neither is watch progress.

**Conclusion:** reliable persistent progress does **not** exist. **[RECOMMENDATION]** Do not show watched ticks, "continue" badges, progress bars, or completion styling in M3, and **do not infer completion from episode selection**. Defer these indicators to a separate persistence milestone that defines a real store and event semantics. Current tests likewise contain no progress assertions.

---

## 7. Shared Movie/TV component risks — [SOURCE]

**Actually shared (safe read-only reuse):** `CineFlowTmdbImage` + `TmdbImageType` (`ui/image/TmdbImage.kt`), `TmdbImageUrls`, `PresentationError`/`toPresentationError`, MaterialTheme tokens, and common strings (`catalogue_error_title`, `catalogue_retry`, `home_error_*`).

**Duplicated, not shared:** `MovieDetailsPlaceholder.kt` and `TvDetailsPlaceholderScreen.kt` each define their own private state scaffold, loading/not-found/error states, `errorMessage` mapper, 16:9 backdrop header with the identical gradient, 2:3 poster, primary info (`headlineLarge` + `" • "` metadata), and `BoxWithConstraints(wideLayout >= 600.dp)` body. `MovieDetailsPresentation.kt` and `TvDetailsPresentation.kt` duplicate rating/runtime/year formatting. The detail composables are `private` per file, so TV cannot reuse them directly today.

**[RECOMMENDATION] Risk boundary:** editing a shared utility (e.g., `CineFlowTmdbImage`, `PresentationError`, theme) would change Movie details too. Because the duplicated detail composables are private to their files, an M3 TV redesign can be TV-local with **zero Movie changes**. If extraction of a common `DetailsScaffold`/`BackdropHeader` is desired, treat it as a separate refactor with Movie regression tests — not part of the TV redesign.

---

## 8. Prioritized redesign proposal — [OBSERVATION]/[RECOMMENDATION] (not implemented)

1. **P1 — Reach the episodes faster.** Cap the backdrop height in landscape; consider truncating/collapsing supporting metadata and moving the long overview below the season selector (or behind an expander). The source currently stacks all of these above the episode list in one scroll column.
2. **P2 — Season selection for many seasons.** Replace the chip row with a dropdown/bottom-sheet showing season name and episode count, with season 0 kept and labelled "Specials"; required because horizontal chip scrubbing does not scale to long-running shows. Leaf-composable swap, no ViewModel change.
3. **P3 — Episode card readability.** Responsive thumbnail width; 2–3 line overview with ellipsis; consistent metadata line; clear selected state (already present); explicit scroll-to-season on season switch; consider `LazyColumn` with `tvEpisodeStableKey` for large seasons; optional per-card Play affordance.
4. **P4 — User-facing copy.** Replace `"Selected for future player"` and the raw TMDB-ID lines; remove/retire unused placeholder strings and the test-only stable-key helper once no longer needed.
5. **P5 — Landscape/adaptive layout.** Consider a two-pane season-list + episode-list layout at wide widths (the current `wideLayout` only changes poster width 120→160dp), and verify long overviews do not dominate.
6. **P6 — State/UX polish.** Keep loading/empty/error states but with friendly wording; preserve selection across recomposition; keep the existing generation/stale-result guards intact.

**Excluded by design:** watched indicators, playback progress UI, Continue Watching, completion state (see §6).

---

## 9. Recommended implementation boundaries for M3 — [RECOMMENDATION]

**In scope (TV-only):**
- `ui/details/TvDetailsPlaceholderScreen.kt` (season selector + episode cards + layout), `ui/details/TvDetailsPresentation.kt` (pure helpers if needed), `res/values/strings.xml` (TV-detail strings).
- `ui/presentation/TvSeasonUiState.kt` / `TvDetailsViewModel.kt` **only** if selection semantics must change (e.g., explicit scroll/selection preservation); keep the existing generation guards.
- Focused unit tests for any new pure presentation helpers; note that no Compose UI-test harness exists for detail screens today (only an image-loading instrumentation test).

**Out of scope / do not touch:**
- Movie detail files (`MovieDetailsScreen.kt`, `MovieDetailsPlaceholder.kt`, `MovieDetailsPresentation.kt`) and Movie navigation.
- Player, subtitle, source capture/resolution, `CineFlowApp` navigation state, TMDB request/config, shared image/error utilities (read-only reuse only).
- Any watched-status/persistence/Continue Watching feature; OneTV and DirectStreamPlayer.
- No new dependencies (Material3 components already available).

**Preserve verified behaviors:** season 0 selectable; default season = first regular season with episodes, fallback to first listed; stale season results discarded; episode selection cleared on season change; handoff validation; safe error/retry states.

---

**STOP:** Audit complete. No implementation, no Movie changes, no other milestone started.
