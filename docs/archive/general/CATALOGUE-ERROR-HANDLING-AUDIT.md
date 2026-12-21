# CineFlow — Catalogue Error-Handling Audit (Read-Only)

**Date:** 2026-11-22.
**Project:** `C:\Users\PC\Documents\Default Project\CineFlow` only. OneTV / DirectStreamPlayer untouched.
**Mode:** READ-ONLY inspection plus existing-test execution. **No source file was modified.**
**Scope note:** The previously reported Load More issue is treated as **fixed** per user confirmation; no catalogue code was changed and that old issue is not reported as an active defect.
**Evidence labels:** VERIFIED BY SOURCE / VERIFIED BY EXISTING TEST / NOT PHYSICALLY VERIFIED.

---

## 1. Files and classes inspected

**Presentation / UI**
- `ui/presentation/MoviesViewModel.kt`, `MoviesUiState.kt`
- `ui/presentation/TvShowsViewModel.kt`, `TvShowsUiState.kt`
- `ui/presentation/PresentationError.kt` (`TmdbError.toPresentationError()`, `isRetryable`)
- `ui/movies/MoviesScreen.kt` (state branches, pagination footer, `moviesErrorMessage`)
- `ui/tv/TvShowsScreen.kt` (state branches, pagination footer, `tvErrorMessage`)
- `ui/components/catalogue/CatalogueStates.kt` (loading / error / empty / inline-loading / inline-error)
- `ui/presentation/HomeViewModel.kt` (cross-screen isolation check), `ui/CineFlowApp.kt` (screen composition/navigation)

**Data / domain**
- `data/tmdb/repository/TmdbRepository.kt` (`DefaultTmdbRepository`, `cached`, DTO→domain mapping via `TmdbMappers.kt`)
- `data/tmdb/api/TmdbClient.kt`, `TmdbTransport.kt`, `TmdbResult.kt`, `TmdbError.kt`, `TmdbJson.kt`, `TmdbAuthInterceptor.kt`
- `data/tmdb/TmdbRepositoryProvider.kt`, `CineFlowApplication.kt` (repository/token wiring)
- `res/values/strings.xml` (user-facing catalogue strings)

**Tests**
- `ui/presentation/{MoviesViewModelTest,TvShowsViewModelTest,PresentationErrorTest,FakeTmdbRepository}.kt`
- `ui/movies/MoviesScreenPresentationTest.kt`, `ui/tv/TvShowsScreenPresentationTest.kt`
- `data/tmdb/api/{TmdbClientTest,TmdbLiveSmokeTest}.kt`, `data/tmdb/repository/TmdbRepositoryTest.kt`

---

## 2. Existing error-handling architecture

1. **Typed results, not thrown exceptions (normal path).** `TmdbClient.get()` returns `TmdbResult.Success<T>` or `TmdbResult.Failure(TmdbError)`. Transport `IOException`/`Exception` → `TmdbError.Network`; HTTP 401 → `Http(401)`, 404 → `NotFound`, 429 → `RateLimited(retryAfterSeconds from Retry-After header)`, other non-200 → `Http(code)`; empty or undecodable body → `TmdbError.Parsing`. Missing token short-circuits to `MissingConfiguration` with **no request sent** (`TmdbClient.kt:132-173`).
2. **Repository cache/dedupe.** `DefaultTmdbRepository.cached()` caches only `Success` results (failures are never cached — covered by `TmdbRepositoryTest`), and collapses concurrent identical requests into one in-flight `CompletableDeferred` (`TmdbRepository.kt:203-252`).
3. **State mapping.** ViewModels convert `TmdbResult.Failure` → `PresentationError` via `toPresentationError()`, which drops the internal error message and keeps only a category (plus `retryAfterSeconds`, HTTP code). `isRetryable` marks Network/Http/RateLimited as retryable and MissingConfiguration/NotFound/Parsing as not (`PresentationError.kt:9-31`).
4. **Separate initial vs append state.** `MoviesUiState`/`TvShowsUiState` carry `isInitialLoading`, `error`, `isLoadingMore`, `appendError`, `currentPage`, `totalPages`, `isEmpty`. `canLoadMore` requires no loading, no errors, `currentPage in 1 until totalPages`, and non-empty items (`MoviesUiState.kt:18-20`, `TvShowsUiState.kt:18-20`). This keeps a pagination failure from destroying already-loaded content.
5. **UI branches.** Each screen's `LazyVerticalGrid` has mutually exclusive branches: initial loading → `CatalogueLoadingState`; `error != null && items.isEmpty()` → `CatalogueErrorState` (Retry); `isEmpty` → `CatalogueEmptyState`; otherwise items + pagination footer. Footer shows inline loading, inline error + Retry, or the Load More button (`MoviesScreen.kt:111-159,260-296`; `TvShowsScreen.kt:111-159,260-296`).
6. **User-facing copy.** Friendly, category-specific strings such as "Check your connection and try again.", "Too many requests. Please wait and try again.", "Movie data could not be read. Please try again." (`MoviesScreen.kt:316-329`, `TvShowsScreen.kt:315-329`). Internal `TmdbError.message` values never reach the UI. There are **no `Log.*`/`println`/Timber calls in the TMDB data layer** — technical details are neither shown nor logged; they exist only inside typed errors and are discarded at the presentation boundary.

---

## 3. Behavior by failure scenario

| # | Scenario | Behavior (source-verified) |
|---|---|---|
| 1 | **Initial Movies loading** | `init` starts genres + page 1. State sets `isInitialLoading=true`, clears items/page metadata. Success fills items, page, `totalPages`, clears flags; Failure sets `isInitialLoading=false`, `error=…`, empty items, page 0. UI switches from spinner to `CatalogueErrorState` with Retry. |
| 2 | **Initial TV Shows loading** | Identical structure with `discoverTv`/`getTvGenres`. |
| 3 | **Load More / pagination** | `canLoadMore` and `loadingPage == nextPage` guards prevent duplicate/concurrent requests (`MoviesViewModel.kt:54-66`, `TvShowsViewModel.kt:52-64`). Success appends `page.results`, updates `currentPage`/`totalPages`, clears `isLoadingMore`/`appendError`. Failure clears `isLoadingMore`, sets `appendError`, **preserves existing items and currentPage**; footer shows inline error + Retry, and Load More is hidden until retry succeeds. |
| 4 | **Network disconnection** | Transport throws `IOException` → `TmdbError.Network` → `PresentationError.Network` → "Check your connection and try again." OkHttp also has `retryOnConnectionFailure(true)` (`TmdbTransport.kt:43-50`). Initial → full error state; append → inline error. |
| 5 | **Request timeouts** | connect 15 s / read / write 20 s (`TmdbTransport.kt:46-49`) surface as `IOException` → same Network path. No separate timeout type or message; no hang beyond the OkHttp deadline. |
| 6 | **API error responses** | 401/other → generic "The movie/TV service returned an error. Please try again."; 404 → "The requested movies/TV shows could not be found."; 429 → "Too many requests. Please wait and try again." (`retryAfterSeconds` is captured but not displayed). |
| 7 | **Empty / malformed responses** | Empty body → `Parsing`; invalid JSON → `Parsing` → "Movie/TV data could not be read. Please try again." Valid JSON with zero results → `isEmpty=true` → "Nothing to show" / "No movies found for your selection." `TmdbJson` uses `ignoreUnknownKeys`, `coerceInputValues`, `explicitNulls=false`, so missing fields fall back to DTO defaults. |
| 8 | **Retry behavior** | `retry()` reloads genres if empty and forces page 1 (resets state first). `retryAppend()` clears `appendError` then calls `loadNextPage()`, which re-requests `currentPage + 1` — unchanged on failure — so **no item duplication**. Verified by `MoviesViewModelTest`/`TvShowsViewModelTest`. |
| 9 | **Loading / empty / error UI** | Spinner shown only while `isInitialLoading && items.isEmpty()`; inline spinner only while `isLoadingMore`. Both flags are cleared on both Success and Failure branches. Empty results are distinguished from errors. |
| 10 | **Cross-screen / navigation isolation** | Each screen uses its own ViewModel/StateFlow (`moviesViewModel()`, `tvShowsViewModel()`), so a Movies failure does not mutate TV state. `CineFlowApp` composes screens independently and navigation callbacks are gated only by valid IDs, not catalogue state. The single shared repository/OkHttp client means a global outage affects all screens' requests, but each reports independently and navigation is never blocked. |

---

## 4. Existing test coverage — VERIFIED BY EXISTING TEST

Ran the seven relevant classes: **46 tests, 0 failures, 0 skipped** (`testDebugUnitTest` filtered).

- **MoviesViewModelTest (7):** initial success; empty results; missing-configuration→error; retry after Network failure; genre change discards stale response; duplicate Load More prevented; **append failure preserves results and `retryAppend()` succeeds without duplication**.
- **TvShowsViewModelTest (4):** initial success; stale genre response; duplicate Load More prevention **plus `RateLimited` append failure preserving results**; retry after MissingConfiguration.
- **MoviesScreenPresentationTest / TvShowsScreenPresentationTest (8 each):** `canLoadMore` gating with `isLoadingMore`, `appendError`, `error`, last page and empty list; append-error state preserves content.
- **TmdbClientTest (8):** missing token (no request), 404, 429 with Retry-After, 500, thrown `IOException`, invalid JSON, pagination metadata, endpoint/query construction.
- **TmdbRepositoryTest (6):** cache hit/expiry/longer TTL, **failed responses not cached**, search not cached, DTO→domain mapping.
- **PresentationErrorTest (5):** all error mappings and `isRetryable` classification.
- **Coverage gaps:** no test injects a repository that *throws* (see weakness W1); no test for a genres-only failure with successful content; no test that a thrown exception clears loading flags; user-facing message strings are `@Composable` and not directly asserted. `TmdbLiveSmokeTest` is opt-in (`TMDB_LIVE_TEST=true`) and skipped by default — no live network verification was performed.

---

## 5. Confirmed weaknesses

**W1 — Latent stuck-spinner path: exceptions escaping the repository are rethrown, and ViewModels do not catch them. (Severity: medium impact, low likelihood)**
`DefaultTmdbRepository.cached()` catches `Throwable`, completes the in-flight deferred with a `Network` failure for concurrent waiters, but then **rethrows** the original throwable (`TmdbRepository.kt:233-242`). The ViewModels have no `catch`: `loadInitialContent`/`loadGenres` call the repository bare, and `loadNextPage` has only `try/finally` (`MoviesViewModel.kt:63-95,108-119,139-175`; `TvShowsViewModel.kt:61-93,106-115,136-172`). If a throwable escapes `TmdbClient` (e.g., DTO mapping or a non-`SerializationException` decoding error), the coroutine fails with `isInitialLoading=true` or `isLoadingMore=true` left set — a permanent spinner with no error or Retry. In the built-in path this is unlikely because `TmdbClient` already catches transport/decoding exceptions and the DTO mappers are total, so this is a defensive gap rather than an observed defect. The rethrow also makes direct callers and concurrent waiters receive different result shapes.

**W2 — Genre-load failure is usually silent. (Severity: low/medium)**
`loadGenres()` surfaces an error only when `items.isEmpty() && !isInitialLoading` (`MoviesViewModel.kt:113`, `TvShowsViewModel.kt:110`). Because `init` starts the genre request immediately before `loadInitialContent()` sets `isInitialLoading=true`, a genre failure typically fails that condition: genre chips silently reduce to "All" while content loads normally, with no indication or retry affordance for genres.

**W3 — `isRetryable` is computed but never used. (Severity: low)**
`PresentationError.isRetryable` distinguishes retryable from deterministic failures, but `CatalogueErrorState` and `CatalogueInlineErrorState` always render a Retry button and `retry()` always re-requests. Users can retry non-retryable errors (NotFound, Parsing, MissingConfiguration) with no chance of success. Not a correctness bug — the messages remain understandable.

**W4 — Retry-After is captured but not surfaced. (Severity: low)**
`RateLimited(retryAfterSeconds)` is preserved through mapping, but `moviesErrorMessage`/`tvErrorMessage` ignore it, so 429 responses give a generic "wait and try again" rather than an actionable delay.

**W5 — Cancellation is converted to a Network failure. (Severity: low, no visible impact)**
`TmdbClient.get()` catches broad `Exception` around the transport call (`TmdbClient.kt:146-148`), so a coroutine `CancellationException` is turned into `TmdbError.Network` instead of propagating. Stale-generation guards discard such results, so no UI defect was identified; it only weakens cancellation semantics.

**W6 — Dead branch in `selectGenre`. (Severity: cosmetic)**
The inner reload condition in `selectGenre` (`MoviesViewModel.kt:45-47`, `TvShowsViewModel.kt:43-45`) is logically unreachable given the outer guard (`items.isEmpty() && !isEmpty` requires `isInitialLoading`, while the inner requires `!isInitialLoading`). Harmless, but confusing for future maintenance.

**Limitations (not defects):** no proactive `ConnectivityManager` offline detection or auto-retry on reconnect; no persistent/offline cache (in-memory TTL only); pagination is button-driven rather than auto-load-on-scroll. These are scope/design choices, not failures of graceful degradation.

---

## 6. Recommended minimal improvements (prioritized)

1. **P1 — Make repository exceptions flow through the typed error channel.** In `DefaultTmdbRepository.cached()`, catch `Throwable`, complete the deferred with the Network failure, and `return failure` instead of `throw t` (rethrow only `CancellationException` to preserve cancellation). This single change converts every escaping throwable into a `TmdbResult.Failure` that both ViewModels already handle, eliminating W1 and the direct-caller/in-flight-waiter inconsistency. Add one repository test asserting a throwing API yields `Failure(Network)`.
2. **P2 — Cover the silent genre failure.** Either surface a small non-blocking genre error/retry affordance, or relax the guard so a genre failure is recorded separately from content errors. At minimum, capture it in state so the missing chips are explainable (W2). No repository/request changes needed.
3. **P3 — Respect `isRetryable` in the UI.** Hide or disable Retry (or change the label) for non-retryable `PresentationError`s in both full and inline error states (W3). This is a UI-only change using existing data.
4. **P4 — Surface Retry-After for 429.** Include the `retryAfterSeconds` value in the RateLimited message when present (W4).
5. **P5 — Housekeeping.** Narrow `TmdbClient`'s transport catch so `CancellationException` propagates (W5), and remove the unreachable `selectGenre` inner branch (W6).

None of these require changing TMDB requests/API configuration, pagination mechanics, player/subtitle/navigation behavior, or adding dependencies.

---

## 7. Validation performed

- **Source inspection** of all files listed in §1; no source edits.
- **Existing tests executed** (read-only with respect to sources): `testDebugUnitTest` filtered to the seven catalogue-related classes → **BUILD SUCCESSFUL, 46 tests, 0 failures, 0 skipped**.
- **NOT performed / NOT claimed:** physical-device testing, live network disconnection, real timeout injection, or live TMDB calls (the live smoke test is opt-in and was not enabled). Failure behavior conclusions are based on source logic and JVM fakes/`MockWebServer`, not on-device verification.

---

## 8. Confirmation

No source files, tests, resources, Gradle files, manifests, player/subtitle/navigation/design code were modified during this audit. One new file was created: `CATALOGUE-ERROR-HANDLING-AUDIT.md` (this report). OneTV and DirectStreamPlayer were not touched. The working pagination implementation and the confirmed Load More fix were left intact.

**STOP:** Audit complete. No fixes implemented; no milestone started.
