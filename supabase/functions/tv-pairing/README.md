# tv-pairing

TV sign-in pairing for KBStream (spec 2026-12-16, F2). The TV shows a QR
(`kbstream://pair?code=XXXX-XXXX`) and an 8-character code. A signed-in phone
approves it, and the TV claims a one-time token hash with the pairing secret it
kept locally, then exchanges that hash for its own Supabase session.

## Setup (release_checks O6)

1. Run `docs/supabase_tv_pairing.sql` in Database → SQL Editor.
2. Edge Functions → create function named exactly `tv-pairing`, paste
   `index.ts`, deploy.
3. Turn **Verify JWT OFF** for this function. Approve/inspect verify the
   caller's user token inside the function.
4. Secrets: `SUPABASE_URL` and `SUPABASE_SERVICE_ROLE_KEY` are provided by the
   Supabase function environment. Never put the service role key in the repo,
   the APK, or chat.
5. Set the repository variable `TV_PAIRING_ENABLED=true` (or
   `TV_PAIRING_ENABLED=true` for a local build). The TV button stays hidden
   until this flag is true.
6. Verify with `docs/supabase_rls_verify.sql`: `tv_pairing` must show
   `rls_enabled = PASS` and `no_policies = PASS`.

## Actions

- `create`: `{ action, code, secret_hash, device_label }` — TV only; stores a
  5-minute pending row. The secret itself is never sent.
- `poll`: `{ action, code, secret }` — TV only; requires the secret matching
  `secret_hash`; returns `pending`, `denied`, `expired`, or
  `approved` + `token_hash` once (row deleted on claim).
- `inspect`: `{ action, code }` + user bearer — returns the display-only TV
  label while pending.
- `approve` / `deny`: `{ action, code }` + user bearer — approve mints a
  one-time magiclink hash via `generate_link` for the signed-in user's email;
  deny deletes the row.

Codes, secrets, token hashes, emails and tokens are never logged.
