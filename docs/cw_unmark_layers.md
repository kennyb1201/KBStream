# Continue Watching and the unmark (spec 2026-12-11)

Field report: History's Greatest Myths S01E01-E04 watched by playback, E02-E04
unmarked from Detail, and the show never came back to Continue Watching - not
even after a force-stop.

## Layer 1 - local history rows: fixed

`markEpisodesUnwatchedLocal` deleted the completed rows for the episode with a
plain query and filed no tombstone. Whole-show unmark had already learned this
(the rows are captured, their tombstones published, and only then are the rows
deleted), so a failed delete can be repaired by the next pull. The episode path
had nothing to repair it with, and the cloud copy of episodes 2-4 came back on
the next pull. That is why a force-stop changed nothing.

It also took only completed rows, so a resume row a few minutes short of the end
stayed behind - and a resume row re-reads as watched on its own.

Now: every row of the episode is captured by id, its tombstone is published,
then exactly those rows are deleted. Pinned by
`EpisodeUnmarkTombstoneContractTest`.

## Layer 2 - tracker legs: open

All four legs (Simkl, MDBList, Trakt, BingeCat) are called from the same
function, each in a `runCatching` that only logs. A failed remove is dropped, not
parked for retry, and nothing in the diagnostics names the leg or its state.

## Layers 3 and 4 - seed, caches and totals: not examined

The CW seed snapshot, the caught-up blob, the watched-state caches, and the
aired/watched totals have not been read against this report. An explicit unmark
should invalidate them (spec F4) and outrank a stale finished leg at admission
(spec F3).
