# Release checks only the owner can run

Release blocker spec 2026-12-11. Everything here needs a browser session on the
Supabase project, a set of throwaway accounts, or a device — so it cannot run in
CI and cannot be proven by reading the repo. Each entry has the command or page
to use, what a pass looks like, and a line to fill in.

Do not tick an entry from memory. Tick it from the date you ran it and the
result you saw.

## F2 — Row level security on the live project

Repo SQL is not proof the deployed project matches it: dashboard policy edits
are invisible to the repository.

1. **Configuration.** Run `docs/supabase_rls_verify.sql` in Database → SQL
   Editor. Pass: every row reads `PASS` (RLS on, exactly one owner policy per
   table, `user_id` not null with `auth.uid()` default, composite primary keys,
   `sync_keys` absent from the realtime publication).
2. **Behaviour.** Create two throwaway accounts (A and B, both confirmed), then:

   ```bash
   SUPABASE_URL=https://<project>.supabase.co \
   ANON_KEY=<anon key> \
   A_EMAIL=a@example.com A_PASSWORD=<pw> \
   B_EMAIL=b@example.com B_PASSWORD=<pw> \
   bash docs/supabase_rls_probe.sh
   ```

   Pass: `RESULT: PASS (0 failures)`.
3. **Auth settings.** Authentication → Settings: email confirmation on, a
   minimum password length at 6 or more, rate limits left at their defaults.
4. **No service-role key in the repo or the app.** `git grep -l 'service_role'`
   returns nothing, and the `SUPABASE_SERVICE_ROLE_KEY` secret does not exist in
   this repository's Actions secrets. GitHub secret scanning stays enabled.
5. Re-run 1 and 2 after ANY dashboard policy change, and record the new date.

Record: configuration (1) passed on ______ ; probe (2) passed on ______ ; auth
settings verified (3) = on/off, min length ____ ; service-role key absent (4) =
yes/no.

## F3 — AniList secret, terms and rotation

Decided option: **backend exchange via a Supabase Edge Function holding the
client secret** (Kenny, 2026-12-11). The app sends the auth code and receives
tokens from the function. AniList's code grant accepts no PKCE challenge, so
the app sends no verifier; the function validates a verifier only if a caller
supplies one.

1. Deploy `supabase/functions/anilist-exchange` (see its README: phone-only
   steps, dashboard, no CLI) with `ANILIST_CLIENT_ID` and
   `ANILIST_CLIENT_SECRET` set as function secrets, and JWT verification off.
2. **Done 2026-12-12.** `ANILIST_CLIENT_SECRET` is out of the GitHub Actions
   env, out of `app/build.gradle.kts`'s BuildConfig, out of the
   `scripts/check_release_buildconfig.sh` allowlist (now empty) and out of
   `SimklClientConfigTest`'s cited exception. The app posts the code to
   `<SUPABASE_URL>/functions/v1/anilist-exchange`; `AniListConfig.canConnect`
   now asks for a client id and a backend, not a secret.
3. Rotate the client secret at AniList (the shipped one is burned by definition),
   then connect from a fresh install and confirm the row reads "connected as …".
4. Verify the registered redirect URI on AniList's app page matches the app's
   (`anilist://kbstream-auth` style value in `AniListConfig`). Record what the
   page shows.
5. Terms: either AniList's answer in writing, or Kenny's recorded acceptance that
   AniList may revoke API access and KBStream then degrades to no-AniList without
   crashing or losing local data.

Record: function deployed ______ ; secret removed from build **yes, 2026-12-12** ;
rotated ______ ; fresh-install connect verified ______ ; redirect verified
______ ; terms = answer/acceptance, dated ______.

## F4 — Bundled keys and fail-soft

`docs/key_rotation.md` has the runbook. Two owner steps:

1. Confirm the CI step "Check the release BuildConfig carries no extra secrets"
   is green on the release candidate.
2. Run the fail-soft drill once per artwork/metadata leg (TMDB, Fanart, TVDB)
   with a deliberately invalid key.

Record: gate green on ______ ; fail-soft drill (TMDB/Fanart/TVDB) ______.

## F5 — Sentry

1. Sentry project quota and spike alerts configured (Sentry → Settings →
   Usage & billing / Alerts).
2. Ship a release build with the new `beforeSendTransaction` scrub; trigger one
   real transaction (open a rail, start a stream) and read its span descriptions
   in Sentry. Pass: no path, query string or token — hosts only.
3. Trigger a test crash from a release build and confirm it arrives
   symbolicated with the right release/dist.
4. Settings → Sync health → SEND CRASH REPORTS: OFF, restart the app, confirm a
   crash in that run does not arrive.

Record: quota/alerts set ______ ; spans read clean ______ ; symbolicated crash
______ ; opt-out honoured ______.

## F6 — Account deletion, end to end

1. Apply `docs/supabase_account_delete.sql` and verify the function's owner is
   `postgres` (the query at the bottom of that file).
2. In the app, signed in on a throwaway account: Settings → Account → DELETE
   ACCOUNT…, type the email, enter the password. Pass: "Account deleted", signed
   out, and every `sync_*` table has no rows for that user id (check in the SQL
   editor).
3. Repeat with a wrong password: pass means nothing is deleted and the account
   still signs in.
4. Publish `docs/delete-account.html` (GitHub Pages → main → /docs, or any static
   host) and fill `docs/delete-account-config.js` with the project URL and anon
   key, then delete a second throwaway account from the page alone.
   **Config filled 2026-12-12** with
   `https://dnmmepgtpelnznudfnbu.supabase.co` and the publishable key
   (   `sb_publishable_…`), contact email left empty on purpose. Pages is not on
   yet. The taps to turn it on: repo → Settings → Pages → Source: *Deploy from
   a branch* → Branch: `main` → Folder: `/docs` → Save. The page will be at
   `https://kennyb1201.github.io/KBStream/delete-account.html`, and that is the
   address for the Play listing and for `PRIVACY.md`.
5. Put the page's URL in the Play listing (see `docs/play_listing.md`).

Record: function applied **yes, verified live** ; in-app delete verified
**yes** ; wrong password verified ______ ; page published at ______ ; page delete
verified ______ ; listing updated ______.

## F9 — Token store fallback

**Changed 2026-12-12** after the TCL field report (Android 12, armeabi-v7a): the
Tink keyset could not be built, and the old rule (a release build never writes a
credential in the clear) turned that into `tokenStore=session-only:11` with a
sign-out on every restart. A broken keystore now persists to the app's private
plain file and retries encryption on each start; the first start that gets a
keyset adopts that file and deletes it. Memory-only remains for the case where a
caller refuses the file (`allowPlaintextFallback = false`, used by tests).

No action is required on a healthy device: the row reads `TOKEN STORE encrypted`.
To see the other state, run a debug build with a damaged keystore (or read the
diagnostics paste of a device that reports it) and confirm:

- the row reads `plain:N/<ExceptionClass>` (for example `plain:11/KeyStoreException`);
- the settings warning says sign-ins are kept in private storage;
- **sign in once, force-stop the app, reopen: still signed in, integrations
  connected.** That last check is the one this section exists for.

Record: healthy device reads `encrypted` on ______ ; fallback seen on ______ and
the restart kept the session ______.

## F10 — Password reset, recovery and keyring re-wrap (spec 2026-12-16, F5)

Phone-only steps for the Supabase dashboard (no computer, no CLI):

1. Open the Supabase dashboard in the phone browser → your KBStream project.
2. Tap Authentication → URL Configuration.
3. In **Redirect URLs**, tap Add URL and enter
   `kbstream://auth/recovery` (exactly, lowercase). Save.
4. Tap Authentication → Email Templates → Reset Password. Confirm the
   `{{ .ConfirmationURL }}` link is present; save if changed.
5. Tap Authentication → Rate Limits. Confirm email rate limits are the project
   defaults (or tighter); record the reset-request limit shown.

App checks (throwaway account where stated):

1. Signed out: Settings → Account → enter the email → FORGOT PASSWORD?.
   Pass: generic "If that email has an account, a reset link is on its way."
   appears; pressing again inside a minute shows the countdown; no wording
   reveals whether the email exists.
2. Tap the email link on the phone → KBStream opens "Set a new password".
   Enter the new password twice → SET PASSWORD → signed in with the new
   password. Pass: trackers/keys still present when this phone held the DEK.
3. Tap an old/used link → "Reset link expired" and request a new one.
4. Signed in on TV: Settings → Sync → FORGOT PASSWORD? with the remote only
   (email prefilled if known). Complete the reset on the phone. Pass: D-pad
   reaches the button, Back returns focus.
5. Signed in on phone with a device that holds no DEK: after reset + sign-in,
   the notice must offer the honest "Start fresh?" confirmation, never
   "Sign out, then sign in again". Confirm: sync works again, other devices
   are told to sign in again.
6. Signed in: Settings → Account → change password with a wrong current
   password (must refuse), then the right one. Pass: other device unlocks with
   the new password and SECRET data is readable.

Record: redirect URL + template + rate limit set on ______ ; reset link completed in-app on ______ ; keys survived on DEK-holding device ______ ; expired link copy verified ______ ; TV request verified ______ ; no-DEK fresh-start notice verified ______ ; change password verified ______.

## F11 — Field-verification checklist (spec 2026-12-16, F6)

Run on a named build; report **pass/fail by number**. On a fail, send only the
named narrow diagnostic line(s) from COPY DIAGNOSTICS — never a full paste
unless asked. Each fail reopens that F; it does not block unrelated items.

1. **TVDB gap-fill surfaces (F2–F21 beyond episode order).** Open a show TMDB
   has thin data for (missing episode stills/dates) and a kids-profile title
   with no TMDB rating. Pass: stills/dates filled, "Metadata provided by
   TheTVDB" attribution visible where TVDB data shows, kids gate uses strictest
   rating. Fail line: `tvdb.` lines only.
2. **TVDB alias search + list import.** Search a show by an alternate title;
   import a TVDB list as a rail if offered. Pass: found / rail loads. Fail: say
   which, no paste.
3. **TorBox Instant badges.** Open sources for a cached title: quality/language
   chips beside Cached in the list; play it: same chips + Cached in player
   overlay; autoplay Instant pick same. Pass: chips in all three. Fail: photo
   of the row.
4. **IPTV guide refresh.** Cold-start, open guide, wait for refresh cycle.
   Pass: guide data current (today's programs), no stale-age warning. Fail
   line: `guide: refresh` line only.
5. **Sentry.** Force the test crash if a drill exists; toggle opt-out off/on.
   Pass: crash appears symbolicated in Sentry, no event while opted out, no
   span carries a key/token. Fail: Sentry issue link.
6. **Anime writes land.** Play an anime episode to completion on
   AniList/Kitsu/MAL-connected profile; check each service. Pass: progress
   advanced on the correct season entry (post-F2). Fail: which service,
   expected vs shown progress.
7. **Rating writes land.** Rate a title (thumbs/stars as offered) with
   Simkl/Trakt/MDBList connected; check each service. Pass: rating present on
   each. Fail: which leg.
8. **In-app account delete (throwaway account only).** Create throwaway, sign
   in on phone, delete in-app with wrong password first (must refuse), then
   correct. Pass: wrong refused, correct deletes, sign-in after fails, other
   account untouched. Fail: exact error copy.
9. **Feature acceptances (run each as its field item when it lands):**
   - **F1 unmark durability:** mark E1–E5 watched, unmark E3–E5 once from
     Detail, reopen Detail — E3–E5 ticks stay off; show sits in CW at E3;
     force-stop, reopen, sync — no re-mark on TV or phone. Unmark a movie and a
     series from Home poster with a tracker leg forced to fail (airplane mode),
     reconnect — remove lands, title does not resurrect. Paste shows the
     `tracker-removes:` line draining to `parked=0`.
   - **F2 anime season identity:** two-season anime connected on AniList (and
     Kitsu/MAL if connected): finish a late S2 episode; the service shows S2
     entry advanced, S1 unchanged, nothing regressed. Mark/unmark a season from
     Detail lands. Detail ticks/eye match the service on TV and phone.
   - **F3 first-try completion:** autoplay + manual, same title that failed
     first-try before: first press plays (or silently skips the dead row) with
     no "can't play on Exo" verdict before it plays. If it still fails, send
     only the `autoplay.start` line (names probe verdict and family).
   - **F4 connected-only:** disconnect AniList, reconnect, type nothing: CW and
     Calendar show AniList titles without visiting the username row; same for
     Kitsu; a private list still reads.
   - **F5 password reset:** on phone request reset, tap email link, set new
     password, sign in — trackers/keys still there. On TV request reset from
     Settings with the remote only. Wrong-password/unopenable-ring prompt
     offers the honest Start fresh path, not a loop.

Record (date + build + pass/fail per number):
build ________ date ________
1 ____ 2 ____ 3 ____ 4 ____ 5 ____ 6 ____ 7 ____ 8 ____
9: F1 ____ F2 ____ F3 ____ F4 ____ F5 ____
Notes/fail lines: ______________________________________________

## F12 — AniList API terms gate (spec 2026-12-16, F7)

Decision owner: **Kenny**. This is a gating owner checklist, not legal advice.
No public release with AniList writes enabled until the record line is filled.
The in-code comment in `AniListWrites.kt` records the decision below.

1. Read AniList's current API docs/terms page at check time. Specifically check
   clauses on: competing tracker/list services, commercial use, attribution.
   Record the page URL and the date read.
2. Decide whether KBStream's use (read own list including private, write
   progress/ratings, display scores) falls under any restriction and whether
   written permission is needed.
3. Record below: date, terms version/URL, conclusion, and either AniList's
   written answer or Kenny's explicit acceptance that AniList may revoke API
   access and KBStream then degrades to read-only without crashing or losing
   local data.
4. Fallback decided now: set `ANILIST_WRITES_ENABLED = false` in
   `data/anime/AniListRatingWrites.kt`. One edit makes the leg read-only
   (public/private reads + scores stay; progress/rating writes and progress
   removals stop); no rewrite is needed.

Record: **UNCONFIRMED — no approval recorded.** Terms page reference
`https://docs.anilist.co/guide/terms-of-use` ; conclusion: pending Kenny's
explicit confirmation and public-vs-private list disclosure decision ; writes
enabled for public release: **NO (hard gate)** ; fallback flag verified on
**2026-12-16** (`ANILIST_WRITES_ENABLED = true`). Delete this block only after
filling date, terms version/URL, conclusion, acceptance, and public-release yes.

## Google sign-in + TV pairing (spec 2026-12-16)

### Owner steps O1–O7 (browser work; desktop mode recommended)

- [ ] **O1 (first, before anyone enables Google):** Supabase dashboard →
  Authentication → Sign In / Providers → Email → turn **Confirm email ON**.
  Verify with a throwaway sign-up.
- [ ] **O2:** Google Cloud Console → create project → Google Auth Platform:
  Audience **External**; scopes `openid`, `email`, `profile` only; branding
  app name "KBStream" + privacy URL; **Publish** the app.
- [ ] **O3:** Clients → **Web application** client: Authorized redirect URI
  exactly `https://dnmmepgtpelnznudfnbu.supabase.co/auth/v1/callback` (copy from
  Supabase provider page). Save Client ID + Secret. Add **Android** client(s)
  for the package name + SHA-1 of each signing cert (release, debug optional,
  Play App Signing when it exists). The agent supplies SHA-1; Kenny never handles
  keystore files.
- [ ] **O4:** Supabase → Authentication → Sign In / Providers → **Google**:
  enable; Client IDs = web ID first, then Android ID(s), comma-separated;
  Client Secret = web secret; **Skip nonce check OFF**. Authentication →
  settings: **Enable Manual Linking ON**. URL Configuration: keep
  `kbstream://auth/recovery` allow-listed. No new redirect needed for native or
  pairing flows.
- [ ] **O5:** Email templates: "Magic link or OTP" and "Confirm sign up" include
  `{{ .Token }}` (6-digit code) with KBStream wording.
- [ ] **O6:** Run `docs/supabase_tv_pairing.sql`; deploy
  `supabase/functions/tv-pairing/index.ts` and follow its README (Verify JWT
  OFF); keep the service-role key in the function environment only. Set repo
  variable `TV_PAIRING_ENABLED=true` only after deployment. Run
  `docs/supabase_rls_verify.sql`: `tv_pairing` rows must PASS.
- [ ] **O7:** GitHub secret `GOOGLE_WEB_CLIENT_ID` = web client ID. Next build
  shows the Google button. Rollback = remove secret/rebuild or disable the
  provider in the dashboard; email/password keeps working.

### Field checks (narrow diagnostics: `auth method=google|otp|pairing|email ring=unlocked|locked|created link=none|auto|manual`)

1. [ ] Phone new Google account → set sync password → keys sync.
2. [ ] Phone existing email account, Google same email → same data, no
   duplicate, password door still works.
3. [ ] TV QR pairing approved on phone → TV signed in → unlock with sync
   password → SECRET data present; sign out phone, TV stays in.
4. [ ] TV OTP code sign-in (Fire Stick) → unlock → data present.
5. [ ] New device Google sign-in, wrong sync password → locked, plain sync
   only, row intact; correct password → unlocked.
6. [ ] Skip unlock (NOT NOW) → restore popup next launch, copy correct.
7. [ ] Google different email → empty-account notice, sign-out path works.
8. [ ] Delete account (Google-created, password set) in-app succeeds.
9. [ ] Provider disabled in dashboard → plain error copy, email door fine.

Sequence: gate refactor + phone (dark) → O1–O5, O7 → field 1,2,5–9 → pairing
function + TV UI → O6 → field 3,4. Do not enable O4 before O1. Do not ship the
TV button before O6.
