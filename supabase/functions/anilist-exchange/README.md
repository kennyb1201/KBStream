# anilist-exchange

The AniList client secret's home. The app posts an authorization code here and
gets the token back; the secret never leaves this function.

## What goes in and out

Request (`POST`, JSON):

```json
{ "code": "<from the redirect>", "redirect_uri": "kbstream://oauth/anilist" }
```

`code_verifier` is accepted too, for a build that turns PKCE on.

Answer: the token fields only - `access_token`, `token_type`, `expires_in`,
`refresh_token`. Failures answer `{ "error": "<one sentence>" }` with a status,
never the upstream body (it can quote the request, which holds the secret).

## Deploy from the Supabase dashboard (phone only, no CLI)

1. Open the dashboard for the KBStream project and sign in.
2. **Edge Functions → Create a new function** (or **Deploy a new function**),
   name it exactly `anilist-exchange`.
3. Choose **Edit code** / **Open editor**. Delete the sample body and paste the
   whole of `index.ts` from this folder. Tap **Deploy**.
4. **Turn off JWT verification for this function**: on the function's page open
   **Settings** (or the ⋮ menu) → **Verify JWT** → off / **Disable**. The app
   calls it with the public key only, and a refused call would read to the
   viewer as "AniList would not accept the code".
5. **Project Settings → Edge Functions → Secrets** (older dashboards:
   **Functions → Secrets**) → add two:
   - `ANILIST_CLIENT_ID` - the app's client id (the same value the build gets). It
     must be the SAME AniList app as the secret beside it: a new client with an old
     id, or the other way round, is the `invalid_client` field report of 2026-12-12.
     The function now refuses a build whose id differs and names both ids.
   - `ANILIST_CLIENT_SECRET` - the client secret **after** you rotate it at
     AniList (the old one shipped inside published APKs, so treat it as public).
6. Back on the function page, open **Logs** after the first connect. A healthy
   call shows one `POST 200`. No log line ever contains the secret; if one does,
   that is a bug in this function, not in the setup.

The function URL is
`https://dnmmepgtpelnznudfnbu.supabase.co/functions/v1/anilist-exchange`, and the
app builds it from the build's `SUPABASE_URL` - do not hard-code it anywhere.

## When it answers 503

`This build has no AniList backend configured` means one of the two secrets is
missing. Re-check step 5; the message deliberately does not say which one.

## Verification, in order

1. From a desktop terminal (optional): `curl` the URL with a dummy code and
   expect `400` with `AniList refused the exchange` - that proves secrets are
   present and the request reached AniList.
2. Fresh install of the app, Settings → Account → connect AniList, approve in
   the browser, and check the row reads "connected as …".
3. Write one thing (a score or a status) and confirm it lands on AniList.
