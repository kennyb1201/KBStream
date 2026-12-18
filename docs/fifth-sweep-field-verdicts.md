# Fifth sweep — field verdicts and measurement-gated items

Landed ≠ field-verified. The following items need a device capture or a measured
baseline before further tuning; no blind tuning or fabricated numbers were shipped.

## Batch A — overnight process-start paste
- Need one overnight diagnostics paste from Kenny's TCL + phone showing
  `procstart reason=... net=... warms=... realtime=... remote=...` and per-worker
  wakes/day (`workerWake:` lines).
- A2 background gate is implemented; verify worker wakes show job-only net, no
  realtime/remote on background starts, cold start firstFrame within noise, and
  PLAY ON TV from phone still connects.

## Batch B — held-D-pad frame p95
- Compare Search/Library held-D-pad p95 against A1 and Home after the settled-glow
  gate; screenshot pair for settled focus.

## Batch C — wake counts and metered behavior
- Confirm TvPreview unchanged tick performs zero writes; verify metered phone defers
  EPG/update unless override and manual update proceeds.

## Batch D — Search timings and Detail meta-probe count
- Verify Search titles publish before slow side rails; Detail ticks appear leg-by-leg
  with final markers matching baseline; meta-probe call count per Detail open holds or
  drops.

## Batch E — render measurement
- Frame p95 on Home hero settle / Streams scroll / Guide scroll; decode counters not
  worse; screenshot pairs identical at rest.

## Batch F — sync wall time
- Pull/push wall time on Kenny's account before/after; cross-device realtime while
  foregrounded; signed-out cold start opens no socket; kill-mid-pull has no data loss.

## Batch G — write counts/guide entry
- Sync-pull burst write count before/after; guide entry paste still `unaccounted ≤5%`;
  recomposition counts on Home/Library scroll not worse; migration test on a real DB copy.

## Batch H — APK/deps, baseline profile, HTTP
- Removed unused `coil-gif` and `tv-foundation` declarations; startup PO-token
  pre-warm is now trigger-only; kids ticker only evaluates for a kids profile;
  avatar encode runs off the Save path; ESPN/TheSportsDB/IMDb/TvPairing derive
  from `BaseHttpClient`.
- Still measurement/device-gated: buildweight deltas for the remaining dependency
  list, baseline profile regeneration capture (journeys now cover phone/guide/player
  as well as TV D-pad), `largeHeap=true` heap comparison, ETag/conditional requests
  and HTTP disk cache beyond the addon client.

## Batch I — Android 16 device pass
- Landed: touch/tablet `PredictiveBackHandler` wrapper (TV Back keeps the plain
  BackHandler), shared `PlayerEdgeToEdge` cutout/inset treatment for MPV and External
  players, and fontScale/locale config preservation on activities. Splash stays
  icon-only and reduced-motion aware.
- Field-gated: Pixel/TCL device matrix (phone, tablet, foldable, split-screen, PiP),
  predictive-back cancel/complete visuals, OSD cutout screenshots and TV Back
  regression walk.

## Batch J — contrast table
- Capture Ruby + near-black custom accent screenshots and destructive focused row.
  Danger text on profile/detail screens now uses `KBDangerHi`; fills keep `KBDanger`.

## Batch K — TalkBack walkthrough
- Run TalkBack script (Home rail → card actions → Detail → Library filter → Settings
  toggle → search field error); touch choice chip now reports selected state.

## Batch L — remote key matrix
- Test Captions and Audio Track keys on TCL + Fire Stick in Native and MPV; confirm
  picker focus/Back behavior and kids filtering. Remaining Menu/color-key rows and PiP
  transport need device passes.

## Batch M — font scale / system captions / descriptive audio
- Landed: `CaptioningManager` seeds subtitle mode/size/background only when the
  profile has no explicit choice; descriptive-audio preference is synced per
  profile and selected by `SystemCaptionRules` without outranking language rules.
- Field-gated: 1.3×/1.5× font-scale screenshot set across chips/player/top bar and
  AD track selection on a real multi-track title.

## Batch N — tablet/foldable Expanded coverage
- Landed: explicit Expanded cap/two-pane table for all nine mobile surfaces,
  hinge-aware split rule, and fontScale/locale preservation (density/uiMode fold
  recreation keeps saver-backed Settings/list state).
- Field-gated: Expanded screenshots per surface, fold/unfold and split-screen
  playback, font-scale change mid-session.

## Batch O — locale passes
- Device-locale passes de-DE / ar-EG (RTL) / ja-JP; English regression screenshots.
  Display dates are locale-aware and `supportsRtl=true` is declared.

## Batch P — media-session service
- Landed: `PlaybackLibraryService` (`MediaLibraryService`) with a session, active-
  profile Continue Watching browse rows, foreground media-playback service
  declaration, and foreground-service media playback permission.
- Field-gated (needs dedicated build/verdict): screen-off audio 10 min, lock-screen
  transport, Auto/Wear playback from the service, and full player-service ownership
  parity with Native/MPV foreground sessions.

## Batch Q — shortcuts/share/widget/voice/Wear
- Landed: dynamic resume shortcuts from the active-profile CW snapshot, ACTION_SEND
  share target into Search, per-widget profile configure activity honored on read,
  voice language/partial results with catalog-match refinement, and the profile-
  isolated Wear companion payload.
- Field-gated: launcher shortcut resume, share from browser/YouTube, widget configure
  stickiness across profile switches, voice partial UX, and the standalone Wear
  transport/tile surface against the Batch P session.
