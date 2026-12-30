# Unlimited scrolling pagination — caps report (2026-12-30)

Kenny ruling: unlimited scrolling pagination, not See More / LOAD MORE buttons.

## Paginated on scroll

- Home add-on catalog rails (TV + phone): scroll sentinel, `skip` advances by
  each source page; filtered/duplicate walks are bounded and retryable; END is
  only shown after a proven empty source page (or the explicit item cap below).
- CatalogGrid (TV + phone): Paging3 over the same source pages. A capped
  all-filtered walk is a retryable error, not a false END.
- TV Tag/Studio/Decade rails and the rail grid (`BrowseRailSeeAll`): scroll
  sentinel, per-rail page cursor, retry tail on failure.
- Phone Tag/Studio/Decade rails and expanded grid: same sentinel rules.
- Search Titles (TV + phone): existing scroll sentinel, unchanged.
- History (TV + phone): scroll sentinel; filtered-empty pages auto-fill.
- Search Collections/Keywords/Actors/Studios (TV + phone): per-rail scroll
  sentinel with in-flight guard, empty-visible auto-fill, retry tail.
- KB folders (TV + phone): skeleton rails and flattened grid sentinels; all
  hidden/empty rails probe later pages without requiring the tools bar.

## Finite caps (named reason, not silent)

- Home add-on catalog item cap `MAX_RAIL_ITEMS = 4000` (`HomeViewModel`):
  finite memory/Compose-row guard; reaching it marks the rail exhausted with
  the END tail. The first-page all-filtered rail now walks to page 2+ before
  giving up, so page 2 is reachable.
- Search add-on rails `MAX_ADDON_RESULTS_PER_ADDON = 40` and catalog rails
  `MAX_ADDON_CATALOG_RESULTS = 20` (`SearchViewModel`): finite per-rail display
  quota; omitted rows are surfaced in the group's `hiddenByCap` count
  ("N more not shown").
- Search side rails (`MAX_PERSON_RESULTS`, `MAX_STUDIO_RESULTS`,
  `MAX_COLLECTION_RESULTS`, `MAX_KEYWORD_RESULTS`): each page load raises its
  rail limit; no hidden overflow is dropped silently.
- Picker candidate pool (`PickerCatalogRules.MAX_PAGES` /
  `MAX_PAGES_ENGLISH`, ~100 candidates): finite picker shuffle pool; picker is
  a bounded recommendation surface, not a paginated list.
- KB folder non-TMDB/single-page sources (collection, company, network,
  non-TMDB provider): finite source contract (one response, no page cursor);
  these rails are not marked as having more pages.
- Library BingeCat >1000 list rows: `BingeCatRepository.listRows()` returns
  null for a list too large to walk in one bounded read; the UI treats null as
  unavailable rather than as an empty or complete list.
- Calendar `MAX_CALENDAR_SHOWS = 300` (`LibraryCalendarViewModel`): finite
  calendar horizon to keep the schedule usable.
- Sports FINAL `FINAL_CARD_CAP = 20` (`SportsFinalWindowRules`): finite final
  section backstop over the 7-day window; favorites stay first, remaining
  finals are ordered newest first.
- Player More From `MAX_MORE_FROM_TITLES = 12` / `MAX_MORE_FROM_PEOPLE = 6`:
  finite player-panel recommendation band, not a browse rail.
- Kids/guest/custom shelves (Top Today, guest rails, Catalog Builder shelves):
  finite app-built rows, explicitly marked exhausted; the pinned/guest
  builders use a fixed TMDB page depth and do not pretend to paginate.
