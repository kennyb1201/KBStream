# Bundled keys: where they live, how to rotate, what breaks

Release blocker spec 2026-12-11, F4.5. Written for the person holding the
GitHub repository, not for the app.

Everything here is a key or identifier compiled into the APK. That makes each
one **public**: treat a leaked copy as already known, and treat rotation as
routine maintenance, not an incident.

Nothing on this page is a value. The only place a value exists is the GitHub
secret named in the table, and (locally) `local.properties`.

## The keys

| BuildConfig field | GitHub secret | What it is | If it is revoked or throttled |
| --- | --- | --- | --- |
| `TMDB_API_KEY` | `TMDB_API_KEY` | Project key for TMDB metadata and artwork | Guide/detail metadata falls back to cache; artwork goes missing. App stays usable. |
| `FANART_API_KEY` | `FANART_API_KEY` | fanart.tv project key | Artwork leg only; TMDB-only look, no error dialog. |
| `TVDB_API_KEY` | `TVDB_API_KEY` | TheTVDB project key | Episode-order row stops being offered; the rest is unaffected. |
| `SIMKL_CLIENT_ID`, `SIMKL_CLIENT_ID_V2` | `SIMKL_CLIENT_ID`, `SIMKL_CLIENT_ID_V2` | Public client ids, device flow | New Simkl connects fail; existing sessions keep working until their tokens expire. |
| `TRAKT_CLIENT_ID` | `TRAKT_CLIENT_ID` | Public client id, device flow | New Trakt connects fail (the device code is refused). |
| `MAL_CLIENT_ID` | `MAL_CLIENT_ID` | Public client id, PKCE | New MAL connects fail. |
| `BINGECAT_CLIENT_ID` | `BINGECAT_CLIENT_ID` | Public client id, device flow | New BingeCat connects fail. |
| `KITSU_CLIENT_ID` | `KITSU_CLIENT_ID` | Optional public client id | Nothing: Kitsu's password grant works without one. |
| `ANILIST_CLIENT_ID` | `ANILIST_CLIENT_ID` | Public client id | New AniList connects fail. The id is COMPILED IN, so an APK built before the secret changed keeps the old id: the authorize page answers `{"error":"invalid_client"}` and no rebuild of the function helps. Build and tag again, then install that build (field, 2026-12-12). The paste's `anilist client=` line names the id a build carries. |
| `ANILIST_CLIENT_SECRET` | *(none - the function's secret, not the build's)* | **Secret**, held by the `anilist-exchange` function | Every AniList connect fails until the function secret is updated. No app update is needed, and nothing to rotate in the build or in Actions. Set it in the Supabase dashboard (supabase/functions/anilist-exchange/README.md). |
| `SENTRY_DSN` | `SENTRY_DSN` | Public ingest endpoint | Crash reports and traces stop arriving. Nothing user-facing changes. |
| `SUPABASE_URL`, `SUPABASE_ANON_KEY` | `SUPABASE_URL`, `SUPABASE_ANON_KEY` | Public project endpoint and anon key | Sign-in and sync stop. Row level security, not the key, is what protects data (see `supabase_rls_verify.sql`). |
| `GOOGLE_WEB_CLIENT_ID` | `GOOGLE_WEB_CLIENT_ID` | Public Google web client ID (`serverClientId`) | The Google button disappears (blank = inert). Rotation = create a new Web client, update the Supabase Google provider client IDs, update this GitHub secret, rebuild. No user data is lost. |
| `GOOGLE_WEB_CLIENT_SECRET` | *(none - dashboard only)* | **Secret**, held by Supabase Auth's Google provider | Google sign-in fails; email/password and existing sessions are unaffected. Never put this in the repo, APK, BuildConfig, or chat. Rotation = new secret in Google Cloud Console + Supabase dashboard → Authentication → Sign In / Providers → Google. |
| `TV_PAIRING_ENABLED` | *(repo variable)* | Feature flag, not a secret | TV pairing button is hidden unless true. Set it only after deploying `tv-pairing` and running `docs/supabase_tv_pairing.sql` (release_checks O6). |
| `MDBLIST_API_KEY` | *(none - must ship blank)* | Billable API key | The app ships it blank on purpose; the viewer pastes their own. The CI gate fails a build that sets it. |
| `INNERTUBE_API_KEY` | *(none - must ship blank)* | Scraped fallback key | Blank on purpose; the key is read from the watch page at runtime. |

## Rotating anything except the AniList secret

1. Get the new value from the provider.
2. Update the GitHub secret (Settings → Secrets and variables → Actions).
3. Push to `main`, or dispatch the build workflow, to produce a build carrying it.
4. Ship a version tag. Old builds keep the old key: they fail soft (see the table)
   and the next update repairs them.

## Rotating the AniList client secret

This is the only rotation that **breaks old builds hard**, so it has its own
sequence:

1. Create or rotate the app registration at AniList (developer settings).
2. Copy the new client id **and** secret into the GitHub secrets.
3. Push and tag a build, and install it on one device.
4. Confirm connect works end to end: AniList → CONNECT → approve in the browser →
   the code comes back and the row reads "connected as …".
5. Only then revoke the old registration at AniList. Revoking first leaves a gap
   in which no build can connect.
6. Record the date and the result in `release_checks.md`.

Detection of a revocation in the wild: AniList connect failures spike (the
connect dialog reports the exchange refused), while **synced sessions keep
working** because they use tokens, not the client secret. If only new connects
fail, suspect the registration, not the app.

## Fail-soft drill (do this before a public release, once per leg)

1. Build a release with one key deliberately set to an invalid value.
2. Install it and confirm the app starts, navigates, and plays.
3. Confirm only that key's leg is missing or degraded: no crash, no retry storm,
   no empty error dialog on the home screen.
4. Repeat for TMDB, Fanart, TVDB.

Record the date and the result in `release_checks.md`. A key that takes the
whole app down when it is wrong is worse than the key being public.
