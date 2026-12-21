# M3 — TV Shows & Episode Experience Redesign

**Date:** 2026-11-22.
**Project:** `C:\Users\PC\Documents\Default Project\CineFlow` only. OneTV / DirectStreamPlayer untouched.
**Reference:** `TV-SHOWS-EPISODE-EXPERIENCE-AUDIT.md`.
**Labels:** VERIFIED BY SOURCE / VERIFIED BY UNIT TEST / VERIFIED BY BUILD / NEEDS PHYSICAL-DEVICE TESTING.

---

## 1. Files changed and why

| File | Purpose |
|---|---|
| `app/src/main/java/com/cineflow/app/ui/details/TvDetailsPlaceholderScreen.kt` | Rebuilt the success screen as one `LazyColumn`, added Read more / Read less overview, rating line, season dropdown, lazy episode rows with compact cards and deliberate selected styling, removed developer-facing TMDB IDs. |
| `app/src/main/java/com/cineflow/app/ui/details/TvDetailsPresentation.kt` | Added testable constants/helpers: `TV_OVERVIEW_PREVIEW_MAX_CHARS`, `TV_OVERVIEW_COLLAPSED_MAX_LINES`, `shouldShowOverviewReadMore`, `isHandoffActiveForSeason`. |
| `app/src/test/java/com/cineflow/app/ui/details/TvDetailsPresentationTest.kt` | Added 3 focused tests for Read-more threshold, stale-handoff guard, and season-0 handoff consistency. |
| `app/src/main/res/values/strings.xml` | TV-local string changes: Read more/Read less, user-facing `Selected:` label, `Selected` chip label; removed now-unused `tv_details_placeholder_id` and `tv_details_episode_title_fallback`. |

**No other production file, test, Gradle file, manifest, Movie detail/catalogue file, player/subtitle/navigation file was modified.** Modification-time scan confirms only the four files above changed during M3.

---

## 2. Before / after implementation summary

**Before:** one `Column` with `verticalScroll`; 16:9 backdrop; poster 120/160dp; title + `year • rating` metadata + genres; tagline; **unbounded** overview; horizontally scrolling `FilterChip` season row; selected banner with `"Selected for future player"`; eager `Column` of 140dp-thumbnail episode rows with unbounded overview; loading/not-found/error states displayed raw `TMDB TV ID`.

**After:** one screen-level **`LazyColumn`** (no nested scroll) with keyed items:
- **Backdrop** (16:9, gradient + back button) unchanged in presentation but now the first lazy item.
- **Identity section:** poster 112dp portrait / 168dp wide; `headlineLarge` title; **dedicated rating line with star icon** (rating no longer duplicated in the metadata line — metadata now carries only the year); genres; italic tagline; supporting metadata; **overview capped at 3 lines with ellipsis and a Read more / Read less `TextButton`** whose state is keyed to the show id.
- **Season selector:** a button showing the current season name opens a `DropdownMenu` of all selectable seasons.
- **Episodes:** keyed lazy rows; compact 112dp 16:9 still; episode number highlighted, title single-line with ellipsis, runtime • air date • rating line, **overview capped at 2 lines**; selected row uses a 2dp primary border, stronger primary tint and a `Selected` label.
- **States:** loading / not found / error no longer show raw TMDB IDs; Retry still respects `isRetryable`.

Read-more expansion uses a character threshold (260) measured by `shouldShowOverviewReadMore`; collapsed rendering uses `maxLines = 3` + ellipsis.

---

## 3. Season selector behavior, including Specials

- Chosen approach: **`DropdownMenu` anchored to a full-width button** (Material3, already a dependency). An `ExposedDropdownMenuBox` would need `menuAnchor` wiring inside a lazy item; the button + menu is simpler and has no nested-scroll interaction. No ViewModel or data-flow change was needed.
- The menu label uses `seasonDisplayName(season)` — TMDB's name when present, otherwise `Specials` for season 0 / `Season N`.
- **Season 0 is preserved:** the existing `isSelectableSeason` filter only requires a non-null `seasonNumber`, so Specials appear whenever TMDB supplies them. No filtering or hiding was added.
- Existing ViewModel behavior is untouched: `selectSeason` validation, generation counter, stale-result guards, duplicate-request guard, and default-season selection (`selectDefaultSeasonNumber`) remain as before. Selected-season state remains in the keyed ViewModel, so it survives the in-process player overlay navigation.
- Empty/unavailable seasons: `TvSeasonSelectorSection` still shows `"No seasons available."` and the episode states still cover None/Loading/Empty/Error with retry.

---

## 4. Episode card and list implementation

- `LazyColumn` hosts all content; `tvSeasonEpisodes` is a `LazyListScope` extension emitting `item`s for loading/empty/error/selected-banner and `items(..., key = { "episode-${tvEpisodeStableKey(it)}" })` for rows. This **reuses the previously test-only `tvEpisodeStableKey`** for stable keys.
- No nested `verticalScroll`/`horizontalScroll` remains in the success screen — no nested-scroll conflict.
- 16:9 thumbnail ratio preserved (`aspectRatio = 16f / 9f`), width reduced 140dp → 112dp; `CineFlowTmdbImage` continues to handle missing/error stills gracefully, and metadata items are omitted when absent.
- Overview preview limited to 2 lines with `TextOverflow.Ellipsis`, so long descriptions no longer create excessively tall cards.
- Selected appearance: `BorderStroke(2.dp, primary)`, `primary.copy(alpha = 0.18f)` background, and a `Selected` label; non-selected rows keep the subtle `surfaceVariant` background.
- `"Selected for future player: …"` replaced with `"Selected: …"`; raw TMDB IDs removed from all TV detail states.
- The selected-episode banner and its Play button are unchanged functionally (`onPlayEpisode(handoff)`); no automatic playback was added.

---

## 5. Scroll-reset and playback-handoff verification — VERIFIED BY SOURCE

- **Scroll reset:** `rememberLazyListState()` + `LaunchedEffect(selectedSeasonNumber) { if (selectedSeasonNumber != null) listState.scrollToItem(0) }`. Selecting a new season sets `_selectedSeasonNumber` in the ViewModel, which re-runs the effect and scrolls the single list to the top. The ViewModel already resets `TvSeasonUiState` to `Loading` and clears the episode handoff in `loadSeason`, so the old episode list is gone when the new one is rendered.
- **Handoff preserved:** `selectEpisode` and `SelectedEpisode.from` are untouched; validation, IDs and safe metadata contracts are unchanged. The UI still calls `onSelectEpisode` on row tap and `onPlayEpisode(activeSelectedEpisode)` from the banner. A pure helper `isHandoffActiveForSeason` now guards the banner against stale handoffs (selected season must equal displayed season).
- **Season 0 handoff** remains valid (`SelectedEpisode` accepts season 0; covered by existing and new tests).

---

## 6. Tests added / updated and results

Added 3 tests to `TvDetailsPresentationTest` (no duplicate coverage):
- `read more toggle appears only for long overviews` — null/blank/short/exact-threshold → false; over-threshold (and padded) → true.
- `stale handoff is not active for a different season` — matching season true; mismatched selected or displayed season false; null false.
- `season zero handoff remains active for specials` — season 0 matching true, mismatched false.

Existing coverage retained and passing: `TvDetailsViewModelTest` (30 tests, incl. "season 0 remains selectable", "switching seasons clears previous selection and handoff", handoff-ID validation, stale episode rejection), `TvDetailsPresentationTest` (12 → 15), `TvDetailsNavigationTest` (6), `PlayerNavigationTest` (8).

**Result:** 276 tests, 0 failures, 1 skipped, 38 suites (was 273/0/1/38; +3).

---

## 7. Validation results

| Check | Result |
|---|---|
| `assembleDebug` | **BUILD SUCCESSFUL** (no compiler warnings) |
| `testDebugUnitTest` | **BUILD SUCCESSFUL** — **276 tests, 0 failures, 1 skipped, 38 suites** |
| `lintDebug` | **BUILD SUCCESSFUL** — **0 errors, 34 warnings** |
| `assembleDebugAndroidTest` | **BUILD SUCCESSFUL** |
| Device install / physical verification | **NOT PERFORMED** — per instruction; no device claims made |

---

## 8. Lint comparison

Baseline **34 warnings** → current **34 warnings**, identical breakdown: 14 UnusedResources, 5 ModifierParameter, 5 GradleDependency, 4 NewerVersionAvailable, 2 SetJavaScriptEnabled, 2 AndroidGradlePluginVersion, 1 each ModifierFactoryExtensionFunction / DataExtractionRules.

- The single warning in `TvDetailsPlaceholderScreen.kt` (`ModifierParameter`, line 137) and the one in `strings.xml` (one of 14 UnusedResources) were **pre-existing**; no new warning concerns a modified source file.
- The two removed strings had been in use before, so removing them together with their usages did not change the unused-resource count; the three new strings are all used.

---

## 9. Preservation boundaries — confirmed

- **Movie detail screens and Movie catalogue screens:** not modified (`MovieDetailsScreen.kt`, `MovieDetailsPlaceholder.kt`, `MovieDetailsPresentation.kt`, `MoviesScreen.kt` untouched). Shared components (`CineFlowTmdbImage`, `TmdbImageUrls`, `PresentationError`, theme) were reused unchanged.
- **TMDB request formats/API, player, Media3, VidCore/HLS, subtitles, navigation routes, episode handoff contracts:** untouched. No new dependency added.
- **Not introduced:** watched/completed indicators, Continue Watching, playback progress, persistence/DataStore/Room, playback speed, multi-audio, casting. No watched status inferred from selection or handoff.
- **OneTV and DirectStreamPlayer:** not touched.

---

## 10. Limitations / physical-device checks still required

- Read more uses a 260-character heuristic; actual line wrapping varies with font scale and width, so the toggle may appear on text that fits in 3 lines (or vice versa) on some configurations.
- Scroll reset to the top of the whole detail screen (rather than only the episode section) is a deliberate choice — season switching normally happens near the selector. Needs device confirmation that it feels natural.
- No Compose UI-test harness exists for detail screens, so the lazy-list scroll reset, dropdown interaction, and selected-row appearance are verified by source inspection and JVM tests only.
- **Needs physical-device testing (user):** dropdown usability/season 0 visibility on the S9, Read more/less feel, compact card readability and overview truncation, selected-state clarity, scroll position after season change, player round-trip preserving the selected season, landscape layout.

**STOP:** M3 complete. No further milestone started.
