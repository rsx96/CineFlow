# CineFlow — Catalogue Error-Handling Hardening

**Date:** 2026-11-22.
**Project:** `C:\Users\PC\Documents\Default Project\CineFlow` only. OneTV / DirectStreamPlayer untouched.
**Audit reference:** `CATALOGUE-ERROR-HANDLING-AUDIT.md`.
**Labels:** VERIFIED BY SOURCE / VERIFIED BY UNIT TEST / VERIFIED BY BUILD / NEEDS PHYSICAL-DEVICE TESTING.

---

## 1. Files changed

| File | Purpose |
|---|---|
| `data/tmdb/repository/TmdbRepository.kt` | `cached()`: rethrow `CancellationException` (cancelling any in-flight waiter); convert other unexpected exceptions into a typed `TmdbResult.Failure(Network)` and **return** it instead of rethrowing; removed redundant casts surfaced in this function. |
| `data/tmdb/api/TmdbClient.kt` | Re-throw `CancellationException` from the transport call so cancellation is never converted into `TmdbError.Network`. |
| `ui/presentation/MoviesUiState.kt`, `TvShowsUiState.kt` | Added `genreError: PresentationError? = null` for a non-blocking genre-load failure notice. |
| `ui/presentation/MoviesViewModel.kt`, `TvShowsViewModel.kt` | `loadGenres()` now records `genreError` on failure and clears it on success, instead of relying on the `isInitialLoading`-gated full-content error. |
| `ui/components/catalogue/CatalogueStates.kt` | `CatalogueErrorState` and `CatalogueInlineErrorState` accept `canRetry` (default `true`) and hide the Retry action when false — uses the existing `isRetryable` policy without changing it. |
| `ui/movies/MoviesScreen.kt`, `TvShowsScreen.kt` | Render a compact genre-error notice below the genre selector (with the existing `onRetry` when retryable); pass `isRetryable` into the full and inline error states. |
| `res/values/strings.xml` | Added `catalogue_genre_error` = "Genre filters unavailable. Showing all titles." |
| `data/tmdb/repository/TmdbRepositoryTest.kt` | Fake API can throw; new tests for typed failure, cancellation propagation, and recovery after a failed result. |
| `data/tmdb/api/TmdbClientTest.kt` | New test: transport cancellation propagates unchanged. |
| `ui/presentation/MoviesViewModelTest.kt`, `TvShowsViewModelTest.kt` | New genre-failure regression tests (content preserved, pagination works, retry clears notice). |

No Gradle file, manifest, dependency, player/subtitle/navigation code, or OneTV/DirectStreamPlayer file was modified.

---

## 2. Audit findings verified before implementation

Confirmed against the current source (Step 1):

1. **`DefaultTmdbRepository.cached()`** caught `Throwable`, completed the in-flight deferred with a `Network` failure, then **rethrew** — so direct callers got an exception while concurrent waiters got a typed failure (`TmdbRepository.kt:233-242` before the change). Confirmed.
2. **ViewModels had no catch** around repository calls (initial/genre loads bare; `loadNextPage` only `try/finally`), so a throwing call could leave `isInitialLoading`/`isLoadingMore` set and produce a permanent spinner. Confirmed.
3. **Genre failures were silently hidden** by `items.isEmpty() && !isInitialLoading` (`MoviesViewModel.kt:113`, `TvShowsViewModel.kt:110`): because `init` starts genres before `loadInitialContent()` set the flag, a genre failure normally produced no state at all. Confirmed.
4. **`TmdbClient.get()`** caught broad `Exception` around the transport, so `CancellationException` became `TmdbError.Network` (`TmdbClient.kt:146-148`). Confirmed.
5. **`isRetryable` existed but was unused by the UI**; Retry was always shown for deterministic errors (audit P3). Confirmed.

All five still applied; none were dropped as stale. The previously fixed Load More behavior was verified unchanged and left intact.

---

## 3. Exact changes and rationale

### Repository exception handling (audit P1 + cancellation requirement)
- `catch (CancellationException)`: cancel the shared `CompletableDeferred` with the same cause (so co-waiters are not left suspended) and **rethrow unchanged**. Cancellation is control flow, not a network error.
- `catch (Throwable)`: build `TmdbResult.Failure(TmdbError.Network(t.message ?: "Network request failed."))`, complete the in-flight waiter with it, and **return** it. The ViewModels already convert `Failure` into UI state, so an unexpected exception can no longer strand a loading spinner. The `Success`-only cache write below is unchanged — failures are still never cached.
- Existing typed `TmdbResult`/`TmdbError` behavior, cache TTLs, key scheme and in-flight dedupe are unchanged. The `@Suppress("UNCHECKED_CAST")` casts that became redundant after restructuring were removed (no behavior change).

### Client cancellation
- Added an explicit `catch (cancelled: CancellationException) { throw cancelled }` before the `IOException`/`Exception` handlers in `TmdbClient.get()`. Normal IOException/HTTP/parsing mapping is untouched.

### Genre-loading feedback (audit P2)
- Added `genreError` to both UI states. `loadGenres()` failure now writes only `genreError` — never the full-content `error` — so **already loaded catalogue content is preserved** and no full-screen error can replace it. Success clears the field (one state update, so no repeated messages or needless recomposition).
- Both screens show a single compact `CatalogueInlineErrorState` directly under the genre selector when `genreError != null`, using the new friendly string. The catalogue (including the "All" chip and Load More) remains fully usable; `retry()` still reloads genres when they are empty, so the Retry action uses the **existing** mechanism — no new retry system.

### Retry policy (audit P3 — minimal)
- `canRetry: Boolean = true` on the shared error components; both screens pass `error.isRetryable` for the full error, the append error, and the genre notice. The `PresentationError.isRetryable` definition itself was **not** changed, and Retry remains for all retryable categories.

---

## 4. New regression tests

`TmdbRepositoryTest`:
- `unexpected exception becomes typed network failure instead of propagating` — throwing API yields `Failure(TmdbError.Network("boom"))`, not an exception.
- `cancellation propagates unchanged and never becomes a network failure` — the exact `CancellationException` instance is rethrown.
- `failed result is not cached and a later request can succeed` — a 503 Failure is followed by a successful call (two API calls).

`TmdbClientTest`:
- `cancellation propagates instead of becoming a network failure` — transport cancellation is rethrown, not mapped to `Network`.

`MoviesViewModelTest` / `TvShowsViewModelTest` (one test each):
- `genre failure keeps catalogue usable and is recoverable via retry` — asserts loaded items survive a genre failure, `error` stays null, `genreError == PresentationError.Network`, pagination still appends page 2, and `retry()` clears `genreError` and restores genres.

Normal loading/pagination behavior is additionally covered by the pre-existing tests in these classes, which were run unchanged.

---

## 5. Validation results

| Check | Result |
|---|---|
| `assembleDebug` | **BUILD SUCCESSFUL** (no compiler warnings) |
| `testDebugUnitTest` | **BUILD SUCCESSFUL** — **273 tests, 0 failures, 1 skipped, 38 suites** (was 267/0/1/37; +6 new tests) |
| `lintDebug` | **BUILD SUCCESSFUL** — **0 errors, 34 warnings** |
| `assembleDebugAndroidTest` | **BUILD SUCCESSFUL** |
| Device install / physical verification | **NOT PERFORMED** — user will test separately; no device claims made |

**Lint comparison:** baseline was 29 warnings; current is 34. The +5 are all **external version-check warnings in untouched Gradle files**: the AndroidGradlePluginVersion/GradleDependency count in Gradle config rose from 2 (baseline) to 7 (current: `gradle/libs.versions.toml` ×6, `gradle/wrapper/gradle-wrapper.properties` ×1), consistent with time-based "newer version available" checks. No Gradle file was edited by this milestone, and **no new lint warning points at any changed source file** — the only warning in a changed file is the pre-existing `ModifierParameter` on `TvShowsScreen.kt:90`, and the 14 `UnusedResources` warnings in `strings.xml` are unchanged (the newly added string is used).

---

## 6. Remaining limitations

- Genre failure still leaves no genre chips beyond "All"; the new notice explains why and keeps the catalogue usable, but there is no dedicated genre-only Retry button — Retry uses the existing `retry()` and therefore also refreshes content.
- No proactive `ConnectivityManager` offline detection or auto-retry; failures remain request-driven.
- No Retry-After handling, no `isRetryable` policy redesign, no housekeeping of the unreachable `selectGenre` branch — all explicitly excluded from this milestone.
- Physical-device confirmation of the genre notice and retry UX was not performed.

---

## 7. Confirmation of preserved behavior

- **Normal catalogue loading, genre selection, and the working Load More/pagination implementation were not changed.** Append failure, `retryAppend`, generation guards and duplicate-request guards remain untouched and are covered by passing tests.
- **Successful caching policy, TTLs, HTTP headers/request construction, TLS/security and TMDB API configuration are unchanged.**
- **Player, subtitle, fullscreen, and navigation behavior were not modified.**
- **OneTV and DirectStreamPlayer were not opened or modified.**

**STOP:** CineFlow catalogue error-handling hardening complete. No TV redesign or other milestone started.
