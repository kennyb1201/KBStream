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

## Batch H — APK/deps, baseline profile, HTTP (measure-gated)
- Buildweight delta is required before removing `coil-gif` / `tv-foundation` or other
  dependencies; do not remove blind.
- Baseline profile regeneration needs a device/emulator capture run
  (`.github/workflows/baseline-profile.yml`); journeys cover TV D-pad and phone.
- `largeHeap=true` decision needs heap-pressure capture on TCL-class hardware.
- HTTP client derivation and conditional requests need meter-gap measurements first.

## Batch I — Android 16 device pass
- Pixel/TCL device matrix (phone, tablet, foldable, split-screen, PiP) and TV Back
  regression list are owed. Predictive-back and player edge-to-edge/cutout verification
  are not field-tested here; splash already honors reduced motion and stays icon-only.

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
- Device pass at 1.3×/1.5× font scale; verify `CaptioningManager` integration and AD
  track preference on titles that carry one.

## Batch N — tablet/foldable Expanded coverage
- Expanded screenshot set per surface; fold/unfold and split-screen playback and
  Settings; font-scale change mid-session.

## Batch O — locale passes
- Device-locale passes de-DE / ar-EG (RTL) / ja-JP; English regression screenshots.
  Display dates are locale-aware and `supportsRtl=true` is declared.

## Batch P — media-session service
- Service ownership/background audio/Auto/Wear requires a dedicated build + field
  verdict; not shipped blind. Fallback stays: verify bridged controls on existing
  sessions if Kenny vetoes.

## Batch Q — shortcuts/share/widget/voice/Wear
- Dynamic resume shortcuts, share target, widget configure, voice refinement, and Wear
  companion need profile/kids isolation checks and a device pass.
