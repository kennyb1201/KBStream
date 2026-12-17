# KBStream Privacy Policy

**Effective date:** 16 December 2026
**Applies to:** the KBStream Android application (`com.kennyb1201.kbstream`) and
its optional companion sync service (Supabase).

KBStream is a media streaming client for Android TV, Fire TV and phones. It has
no advertising, no user tracking, and no analytics SDK. This policy says exactly
what the app does with your data, which is what the code actually does.

Contact for anything in this policy: **kennykenny1201@gmail.com**,
or open an issue at <https://github.com/kennyb1201/KBStream/issues>.

---

## 1. Summary

- **No ads, no ad ID, no tracking, no data selling.** The app contains no
  advertising SDK and no third-party analytics SDK.
- **Everything is optional.** Core playback and browsing work with no account
  and no sign-in.
- **Three things leave your device:** crash and performance reports (Sentry,
  which you can switch off), and — only if you sign in — your library, history,
  settings, and the credentials of the services you connected (Supabase sync).
  Sign-in can use email + password, Google (phone or TV pairing), or a 6-digit
  email code; a sync password protects your encrypted keys. All are described in
  full below.
- **If you sign in, your tracker sessions and API keys are encrypted on this
  device before they sync.** We cannot read them, and neither can anyone who
  obtains a database copy. Your other synced data (history, settings, profiles)
  is readable by the database operator; it is protected from other users by row
  level security. Section 2.3 lists which is which.

---

## 2. Data the app handles

### 2.1 Stored on your device only (never sent to us)

- **Playback and decoder settings** that describe this device: maximum auto-play
  quality, buffer and tunnelling options, Dolby Vision compatibility, aspect
  ratio, picture-in-picture, poster size and card shape.
- **The episode-numbering scheme** the player learns for a show.
- **Cached metadata and artwork** so the app opens quickly.
- **Diagnostics** written to the app's own folder when you press "Copy
  diagnostics". They stay on the device unless you choose to share them.

Clearing the app's data or uninstalling the app deletes all of the above from
your device.

### 2.2 Crash and performance reports (Sentry) — automatic, and switchable off

If the build includes a Sentry DSN, the app reports **crashes, native crashes,
and non-fatal errors** to Sentry, and samples **10% of performance traces**.
Each report contains:

- the error/exception and its stack trace;
- the app version, build number, and short commit hash;
- the device model, Android/API level, and ABI;
- breadcrumbs of recent app activity;
- for the sampled traces: the name of the slow operation and its host, e.g.
  `https://addon.example`.

**What is deliberately NOT sent:** no name, no email, no account identity — the
app never calls `setUser`, so reports are not tied to your account by us.
Free-text in messages, breadcrumbs, extras and tags is scrubbed on the way out,
and performance events are reduced the same way: URLs keep their scheme and host
and lose their path and query string, and bearer tokens, passwords, API keys and
JWTs are masked by `data/reporting/Redaction.kt` before the event leaves the
device.

**You can turn this off:** Settings → Sync health → SEND CRASH REPORTS: OFF. The
setting takes effect the next time the app starts, and from then on Sentry is not
started at all in that process — nothing is captured and nothing already queued
is sent.

Sentry processes the data as our service provider; see
<https://sentry.io/privacy/>. Reports are retained per Sentry's retention
settings (30 days by default). A build with no DSN baked in sends nothing.

### 2.3 Account and cross-device sync (Supabase) — only if you sign in

Signing in is optional. When you create an account or sign in, the app uses
**Supabase** (the project configured for this build) to authenticate you. The
available methods are a Supabase **email address and password**, **Google
sign-in** (on a phone through the system Credential Manager sheet; on a TV by
approving a short-lived pairing code on a signed-in phone), or a **6-digit email
one-time code** (no magic link). Supabase stores, per account and protected by
row level security, the data your devices share. With Google, Supabase receives
your Google account email and profile as provided by Google, and this app
receives your email address and provider identity id. The app never receives or
stores your Google password.

**Encrypted on your device before it is stored — we cannot read it:**

- tracker sessions: Simkl, Trakt, BingeCat, Kitsu, MyAnimeList, AniList
  (access tokens, and refresh tokens where the service issues them);
- API keys you paste: TorBox, MDBList, OMDb, OpenSubtitles;
- your IPTV configuration, including the provider URL that may contain your
  provider username and password;
- your addon URLs, which can embed a private configuration;
- your profiles, including the Kids-Mode PIN — the PIN is stored as a hash, and
  the hash is inside the encrypted blob.

These are sealed with AES-256-GCM under a random key that belongs to the
account. That key is stored on the server only in a form locked with a key
derived from your **sync password**, so the operator of the database (and anyone
holding a copy of it) cannot open your credentials without that password. A
Google sign-in does not unlock them: the first time you use Google, email code,
or TV pairing you choose a sync password (it is also set as your Supabase
account password, which keeps password reset, password change and account
deletion working). Your password itself is only ever sent to Supabase Auth; the
app does not store it.

**Not encrypted, protected from other users by row level security, and readable
by the database operator:**

- watch history, resume positions, watched marks;
- display settings and your home arrangement;
- profiles metadata (names, avatars, Kids-Mode settings), personal lists,
  collections, taste ratings, hidden titles, "not tonight" choices;
- poster and backdrop overrides.

This is the data that makes "continue watching" and setup follow you between
devices.

**If you reset your password:** resetting through the app's recovery link sets a
new password. If the device that completes the reset still holds your data key,
the key is re-wrapped under the new password and your connected services keep
working; other devices unlock with the new password. If no device holds the old
key, the old encrypted data cannot be recovered — by us or by anyone else — and
you start fresh, re-entering tracker sign-ins and API keys. Your history,
settings and lists are not affected. Google sign-in cannot recover a forgotten
sync password or the keys.

**TV pairing and temporary rows:** TV sign-in creates a temporary pairing row in
the `tv_pairing` table (the short code, a hash of a random secret kept on the TV,
an optional device label, and an expiry of five minutes). It is deleted on the
first claim, on denial, or at expiry. Only the `tv-pairing` server function can
read it; row level security has no client policies. When a phone approves, the
function creates a one-time Supabase token hash for the approving account, keeps
it only until the TV claims it, and the TV receives its own separate session.

The sync schema and its row-level-security policies are in
`docs/supabase_sync_rls.sql`, `docs/supabase_realtime.sql` and
`docs/supabase_account_delete.sql` (account deletion). Supabase processes this
data as our service provider; see <https://supabase.com/privacy>.

### 2.4 Third-party services

When a feature needs content or a service you asked for, the app contacts the
service below. Only what each row says is sent, and each service handles it under
its own privacy policy.

| Service | Used for | What is sent |
| --- | --- | --- |
| Supabase | Account, sign-in, sync, TV pairing (only if you sign in) | Email, password or email OTP code (auth only), Google ID token verified by Supabase, the synced blobs above, temporary TV pairing rows |
| Google | Sign-in with Google (only if you choose it) | Your Google account email/profile and a one-time nonce through Credential Manager; Google's client secret lives only in the Supabase dashboard |
| Sentry | Crash and performance reports (switchable off) | The report contents listed in 2.2 |
| TMDB | Titles, artwork, metadata | Lookup queries, with the build's project key |
| Fanart.tv | Extra artwork | Lookup queries, with the build's project key |
| TheTVDB | Episode ordering | Lookup queries, with the build's project key |
| Simkl | Watch history / scrobbling, if you link it | Your Simkl token and what you watch |
| Trakt | Watch history / scrobbling and lists, if you link it | Your Trakt session (access and refresh tokens) and what you watch |
| BingeCat | Watch history / scrobbling, if you link it | Your BingeCat session and what you watch |
| Kitsu | Anime ratings and progress, if you link it | Your Kitsu session and what you watch |
| MyAnimeList | Anime ratings and progress, if you link it | Your MAL session and what you watch |
| AniList | Anime ratings and progress, if you link it | Your AniList token; when you connect, the app has the authorisation code exchanged for a token by KBStream's own server function (see below) |
| MDBList | Ratings, if you provide a key | Your key and the titles looked up |
| TorBox | Debrid sources and your cloud library, if you provide a key | Your key, the hashes you ask about, and the torrents you choose to add |
| OpenSubtitles | Subtitles, if you provide a key | Your key and the title you requested |
| OMDb | Ratings, if you provide a key | Your key and the title looked up |
| TVmaze / ESPN | Air dates and sports scores | Lookup queries |
| YouTube | Trailers (via NewPipeExtractor) | The trailer lookup |
| Your addons | Stream sources you installed | The request your addon makes, including any configuration in its URL |
| Your IPTV provider | Live TV and EPG from the playlist you entered | Requests to your provider, with the provider credentials in the URL |
| GitHub Releases | In-app update check and download | The app version |

**Kitsu passwords:** the password you type on Kitsu's connect screen is sent
once, to Kitsu, to obtain a token — the grant Kitsu documents for apps like this
one. It is never stored and never synced; the app keeps only the token.

**Plain HTTP:** KBStream's own services (Supabase, Sentry, the metadata and
tracker APIs) are HTTPS. Addresses you supply — an IPTV provider, an addon on
your own network — may be HTTP, because they are yours to configure.

**The AniList connect exchange:** AniList's authorisation code is exchanged for
a token by a small function that KBStream runs on its own Supabase project, which
is the only place AniList's app secret lives. The code, the PKCE verifier and the
redirect URI are sent to that function, and it returns the token to your device.
No account data is logged there.

---

## 3. What the app does NOT collect

- No precise or approximate **location**.
- No **contacts**, calendar, SMS, or call data.
- No **advertising identifier** and no ad profiling.
- No **account or device fingerprinting** beyond the crash metadata above.
- We do **not sell or rent** your data to anyone.

---

## 4. Children

KBStream's **Kids Mode** is a parental control inside the app (a rating ceiling,
an optional Live TV channel filter, an optional daily watch-time limit, and an
optional bedtime lock, with a parent PIN). It is not a separate "app for
children" directed at children, and the app does not knowingly collect personal
information from children. On Google Play, use the content-rating and
target-audience declarations that match how you actually ship the app.

---

## 5. Security and retention

- Credentials stored on the device are encrypted with the Android Keystore. If
  a device cannot encrypt them, the app says so in Settings and keeps them for
  the session only, so a restart asks you to reconnect — it does not write them
  out in the clear.
- Synced credentials are encrypted on the device before upload, as in 2.3;
  synced history and settings are protected by row level security.
- Crash reports are retained by Sentry for its default period (usually 30 days).
- Synced account data is retained until you delete it (section 6). Database
  backups are kept by Supabase for its own retention period (currently up to 7
  days on the free plan, longer on paid plans); rows deleted today disappear from
  backups as they age out.

---

## 6. Your choices and deletion

- **No account, no sync:** just do not sign in; nothing syncs.
- **Turn off crash reports:** Settings → Sync health → SEND CRASH REPORTS: OFF.
- **Remove local data:** Android Settings → Apps → KBStream → Storage → Clear
  data, or uninstall the app.
- **Delete your account and everything synced to it** — either path works, and
  neither needs you to ask us:
  - **In the app:** Settings → Account → "Delete account & synced data". It asks
    for your password and for your email typed out, then deletes every synced
    row and the account itself, on the server, and signs this device out. Other
    devices sign out on their next sync. Google-created accounts have a sync
    password by design, so the same password works here.
  - **On the web, without the app:** the account deletion page linked from the
    Google Play listing and from this policy. Sign in with the same email and
    password, type the email to confirm, and the same deletion runs.
  Deleting the account removes your synced history, watched marks, profiles,
  lists, settings, addons, IPTV configuration, tracker sessions, saved API keys,
  and the encryption key that protects them. It cannot be undone.
- **Stop syncing without deleting:** sign out. The account keeps its data until
  you delete it.
- **Request a copy or correction** of your synced data via the contact address
  above.

---

## 7. Changes to this policy

If this policy changes, the effective date above is updated and the new version
is committed with the source. Material changes will also be noted in the release
notes.

---

## 8. Contact

**KB / kennykenny1201@gmail.com**
<https://github.com/kennyb1201/KBStream/issues>
