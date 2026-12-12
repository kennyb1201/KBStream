# Play listing — copy and assets

Phase 4 needs a phone listing in addition to the TV one. The copy below is
written to be pasted into Play Console as-is; the assets cannot be produced here
(there is no device or emulator in the build sandbox), so they are a capture
list with the exact states to shoot.

The TV banner stays the TV listing's; this file is the phone listing.

## Copy

**App name** (30 chars max)

```
KBStream
```

**Short description** (80 chars max)

```
Your add-ons, your library, your streams — on Android TV and on your phone.
```

**Full description** (4000 chars max)

```
KBStream is a personal streaming hub for people who already know where their
media lives.

Connect your add-ons, point it at your IPTV playlist and EPG, and KBStream puts
everything behind one interface: a home screen built from the rails you choose,
a library of what you actually watch, and a player that stays out of the way.

BUILT FOR THE BIG SCREEN
• D-pad first: every screen is reachable with a remote, with no pointer in sight
• Dolby Vision, HDR10 and frame-rate matching handled per display
• ExoPlayer for everyday streams, MPV for the files that need it, or hand off to
  VLC, MX Player or Kodi
• Channel guide with EPG import, favourites and REMIND ME alerts

AND IT WORKS ON YOUR PHONE
• The same library, profiles and watch history, with layouts built for touch
• Tap for controls, swipe to seek, drag for brightness or volume, pinch to
  change the aspect, hold to go fullscreen
• Picture-in-picture, so browsing does not stop what is playing

YOUR DATA, YOUR ACCOUNTS
• Trakt, Simkl and MDBList sync, TMDB metadata and artwork
• Multiple profiles with a kids mode that is a lock, not a filter
• Add-on manifests, per-title source memory and subtitle search

KBStream ships no content and hosts nothing. It plays what you point it at:
your add-ons, your playlist, your files.

Add-on support follows the Stremio add-on protocol. IPTV support reads M3U
playlists and XMLTV guides.
```

**What's new** (500 chars max, per release)

```
The phone build lands: every screen has a touch layout, the player answers a
finger instead of a remote (tap, swipe, pinch, hold), and the phone is a
first-class device in the same single APK — your profiles, library, add-ons and
watch history carry over from the TV with no separate install.
```

## Assets

| Asset | Spec | Source |
|---|---|---|
| App icon | 512 × 512 PNG, 32-bit, no transparency | `app/src/main/ic_launcher` art, exported at 512 |
| Feature graphic | 1024 × 500 PNG or JPEG, no alpha | **to make**: brand mark on the void background, no device mockup |
| Phone screenshots | 2–8, PNG/JPEG, ≥ 1080 px on the short side, 9:16 portrait | capture list below |
| TV banner | 1280 × 720 PNG | already shipped for the TV listing — reuse |
| Promo video | optional, YouTube URL | not planned |

### Phone screenshot shot list

Capture in this order; each state exists in the app already. Use a light-mode
and a dark-mode device pair only if the listing wants both — otherwise AMOLED off
(the default) for consistency.

1. **Home** — arranged rails loaded, one poster focused/pressed so the ripple is
   in frame. This is the store thumbnail.
2. **Detail** — a film with a clearlogo, PLAY button and the action row visible.
3. **Player, portrait, chrome up** — the video band on top and the controls
   below it (the Phase 3 layout), playing something with subtitles on.
4. **Player, landscape** — a frame from the same title with the chrome hidden,
   to show the picture and nothing else.
5. **Live TV guide** — channel list with now/next populated.
6. **Sports hub** — a league with a live game card.
7. **Settings** — the Playback section (the phone's two-column rows).
8. **Library** — a populated watched/watchlist grid.

Artwork rule, 2026-12-11: no shot may show a copyrighted poster, still or
logo that KBStream does not own. Home, Detail, Player and Library use
public-domain titles or blurred posters; the sports shot shows the card layout
only, with no broadcaster or league mark. Names too: no add-on or debrid name
in any frame.

Capture with the debug build over adb, then crop nothing: Play accepts the raw
frames as long as the short side is ≥ 1080 px.

```bash
adb shell screencap -p /sdcard/shot-home.png
adb pull /sdcard/shot-home.png
```

Keep the system status bar and navigation bar visible in at least one shot;
that is what a phone screenshot is expected to look like.

## Release decisions — 2026-12-11

Recorded before the first Play upload, per the Play/build release-blocker spec.
Each decision names what it costs; changing one later is a new entry, not an
edit.

**Free TV: out of the Play build.** The built-in lineup is not offered there
(`FreeLineup.builtInOfferAllowed`, `!BuildConfig.PLAY_BUILD`). A lineup already
installed on a profile is kept as an ordinary source and can be typed in by
hand. Reason: the listing says KBStream ships no content, and a one-press
directory of third-party broadcaster streams reads as bundling it. Cost: Play
users do not get the no-playlist on-ramp.

**Downloads: kept.** Offline downloads stay in the Play build, with the
foreground-service (dataSync) declaration filed in Console and the
user-initiated video recorded. Cost: one Console form and one video, and the
6-hour Android 15 budget must degrade gracefully (`DownloadsService.onTimeout`).

**CPU types: ARM only.** The Play bundle ships `arm64-v8a` and `armeabi-v7a`.
x86_64 (Chromebooks, x86 boxes) is excluded on purpose until the player
library, FFmpeg extension, libass and libdovi are built and 16 KB-aligned for
it. Cost: Play shows the exclusion in the device catalog.

**Version code: the CI run number, for both channels.** Every Play upload is a
CI run and never a hand-built AAB. The publish guard refuses a Play upload whose
code is not above the last Play-uploaded code.

**Native symbols: symbol table only.**
`android.bundle.nativeDebugSymbolLevel = "SYMBOL_TABLE"`, not `FULL`.
Cost: native stack traces are usable but not line-level; `FULL` is a later,
measured decision. CI fails a tag whose AAB carries no symbols for either
shipped ABI, and prints the AAB size in the same step.

**Instrumented smoke gate.** `.github/workflows/android-smoke.yml` runs
`app/src/androidTest` against the benchmark build type (a copy of release: same
R8, same shrink, debug-signed) on an API 35 emulator, so a minified APK is
installed on every push. It starts non-blocking; flip `continue-on-error` off
after two green tag runs. The 16 KB page-size boot is **open**: GitHub's runners
are x86_64 and boot 4 KB pages, so it needs an arm64 image or a device.

**Version code record.** `docs/play_version_code.txt` holds the last code
uploaded to Play (0 until the first upload). CI refuses a run whose code is not
above it. After each successful Play upload, write the new code into that file
in its own commit — the record is the repo's only evidence of what Play holds.

### Reviewer note (paste-ready)

```
KBStream is a player, not a content service. It ships no movies, channels or
streams and hosts nothing.

- Default add-on: Cinemeta only (metadata and artwork from TMDB). Anything else
  is installed by the user from a manifest URL they supply.
- IPTV: the user types their own M3U playlist and XMLTV guide URL. There is no
  bundled playlist in this build.
- Debrid: if the user connects a debrid account, links resolve through their own
  account. KBStream has no account of its own and resells nothing.
- Downloads: offline copies of streams the user selected, started by the user,
  shown in a notification with a cancel action.
- Cleartext traffic: only for user-entered LAN, IPTV and add-on sources, which are
  often plain HTTP on the local network. All KBStream services use HTTPS.
- Permissions: `largeHeap` for the video decoders, package-visibility queries for
  the external players and the sideload update check, `WRITE_EPG_DATA` for the
  guide database.
```

## Pre-publish checklist

- [ ] Feature graphic exists at 1024 × 500
- [ ] All screenshots ≥ 1080 px on the short side, no TV UI in any of them
- [ ] Short description ≤ 80 characters (the one above is 75)
- [ ] Full description pasted without markdown (Play renders plain text)
- [ ] `What's new` matches the release being uploaded
- [ ] **Account deletion URL** set in the listing (Play Console → App content →
      Data deletion). The address to use, once Pages is on:
      `https://kennyb1201.github.io/KBStream/delete-account.html`. Pages taps:
      repo → Settings → Pages → Source: *Deploy from a branch* → Branch: `main`
      → Folder: `/docs` → Save, then wait for "Your site is live at …". Play
      requires a web deletion path wherever account creation is offered.
- [ ] **Data safety form** matches `PRIVACY.md` line by line (release blocker
      spec 2026-12-11, F7). The answers the policy now requires:
  - *Account info*: email address - collected, for account management;
  - *App activity*: watch history and in-app actions - collected, for sync;
  - *App info and performance*: crash logs and diagnostics - collected, shared
    with Sentry as a processor, for crash reporting and analytics-adjacent
    performance work (declare it as diagnostics, not advertising);
  - *Other info*: app settings, lists and connected-service credentials -
    collected, for sync. Mark the credentials as encrypted in transit, and note
    that they are also encrypted at rest before upload;
  - **All data: encrypted in transit, not sold, no advertising use, deletion
    available** (the in-app path and the deletion URL above), and the data is
    not shared beyond the processors named in PRIVACY.md §2.4.
- [ ] Decisions above recorded and dated (Free TV out, downloads kept, ARM
      only, CI run number as version code, symbol table)
- [ ] Play App Signing enrolled with the EXISTING upload key, certificate
      fingerprint matching the sideload APK
- [ ] Version code authority enforced by CI: no Play upload whose code is not
      above the last Play-uploaded code, and no hand-built AAB
- [ ] Keystore backup exists offline; place recorded (not the key)
- [ ] Foreground-service declaration (dataSync) filed with the user-initiated
      download video, or downloads gated out and the overlay CI-verified
- [ ] Crash reports switch (Settings → Sync health) described in the listing's
      privacy section, so the Data Safety "optional collection" answer is true.
- [ ] TV listing untouched: its banner and its screenshots still describe the
      TV app
