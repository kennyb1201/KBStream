# KBStream — Ratings/reviews improvements, Batch H field protocol

Status: landed locally, awaiting CI and a published build. Nothing in this
document has been field-verified yet.

Kenny's eyeball list on a published build:

1. **Clear stays cleared across sync and restart.** Rate a title, clear the
   rating, sync the other device and restart. The rating must stay cleared on
   both devices, and Because You Watched must stop steering from it.
2. **Own Trakt review first.** Post a Trakt review on a popular title. In the
   Reviews rail the viewer's own review must be visible first, with the date
   interleave and the "Showing X of Y" count still truthful.
3. **Kids profile rate writes nothing to a tracker.** With a tracker connected,
   rate a title on a kids profile. The local row and the kids profile's Because
   You Watched must update; no tracker write may leave the device. Adult profile
   state for the same title must be unchanged.
4. **Live-action rating creates no AniList entry.** Rate a live-action title
   with an AniList account connected. The account must gain no entry and the
   AniList leg must record not-tracked, not create.
5. **Unvisited season shows scores.** Open Ratings on a show and check a season
   never visited in Episodes. Its aired episode scores must paint (bounded
   season-scope fetch), with the truthful source label.
6. **TV spoiler reveal by remote.** With spoiler-free on, open a review card on
   the TV app and reach the reveal control with the D-pad only. Reveal must be a
   named focus stop before the body scroll, keep the scroll position, and show
   the focus ring and scrollbar.

Additional H checks on the same build:

- Episode/season rating from Episodes tab and grid menu: half-stars on the 1-10
  scale, local-only store, title rating untouched; kids local-only, Guest full
  parity.
- In-player rating panel: rate the playing title/episode with half-stars
  without pausing playback; focus returns to the invoking control; spoiler-free
  keeps the generic label.
- Ratings grid TalkBack cells: season/episode, score or "Score hidden" / "No
  rating", and watched state are announced truthfully; one selected cell; focus
  ring readable on heat colours in both themes.
- Press responsiveness: rating/clear presses and Settings clear-all run
  off-main; feedback lands with the stored/refused outcome.

## Paste ask (only if a leg still misbehaves)

Do not paste tokens, headers, or account ids. Paste:

- queue outcome lines (landed / parked-retry / auth-dead / not-tracked /
  refused) with timestamps;
- counts only for each outcome class and for diagnostics/dropped entries;
- which of the six checks above failed and on which form factor/profile.
