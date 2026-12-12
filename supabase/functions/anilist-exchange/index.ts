// AniList authorization-code exchange (owner-steps walkthrough, 2026-12-12).
//
// The app used to ship ANILIST_CLIENT_SECRET inside the APK, because AniList
// removed the implicit grant and the code grant needs the secret in the token
// request. That secret was recoverable from any published build. It lives here
// now, as a function secret, and the app posts the code to this function.
//
// Input (JSON): { "code": "...", "code_verifier": "..." (optional, PKCE) }
// Output (JSON): AniList's token answer, minus everything else.
//
// The secret is never logged, never echoed and never returned. Errors carry a
// short sentence and no body, so a client cannot use this function as an oracle.

const ANILIST_TOKEN_URL = "https://anilist.co/api/v2/oauth/token";

const CORS = {
  "Access-Control-Allow-Origin": "*",
  "Access-Control-Allow-Headers": "authorization, x-client-info, apikey, content-type",
  "Access-Control-Allow-Methods": "POST, OPTIONS",
};

function json(body: unknown, status = 200): Response {
  return new Response(JSON.stringify(body), {
    status,
    headers: { "Content-Type": "application/json", ...CORS },
  });
}

function fail(message: string, status: number): Response {
  // One sentence, no upstream body: the upstream answer can quote the request.
  return json({ error: message }, status);
}

Deno.serve(async (req: Request) => {
  if (req.method === "OPTIONS") return new Response("ok", { headers: CORS });
  if (req.method !== "POST") return fail("Use POST.", 405);

  const clientId = (Deno.env.get("ANILIST_CLIENT_ID") ?? "").trim();
  const clientSecret = (Deno.env.get("ANILIST_CLIENT_SECRET") ?? "").trim();
  if (!clientId || !clientSecret) {
    // A function with no secrets is not a server error for the viewer: say so
    // plainly, and say nothing about which one is missing.
    return fail("This build has no AniList backend configured.", 503);
  }

  let payload: { code?: string; code_verifier?: string; redirect_uri?: string };
  try {
    payload = await req.json();
  } catch {
    return fail("The request body is not JSON.", 400);
  }

  const code = (payload.code ?? "").trim();
  if (!code || code.length > 2048) return fail("A code is required.", 400);

  const form = new URLSearchParams();
  form.set("grant_type", "authorization_code");
  form.set("client_id", clientId);
  form.set("client_secret", clientSecret);
  form.set("code", code);
  // AniList requires the redirect URI to match the one the code was issued for.
  form.set("redirect_uri", (payload.redirect_uri ?? "kbstream://oauth/anilist").trim());
  const verifier = (payload.code_verifier ?? "").trim();
  if (verifier) form.set("code_verifier", verifier);

  let upstream: Response;
  try {
    upstream = await fetch(ANILIST_TOKEN_URL, {
      method: "POST",
      headers: { "Content-Type": "application/x-www-form-urlencoded", Accept: "application/json" },
      body: form.toString(),
    });
  } catch {
    return fail("AniList could not be reached.", 502);
  }

  const text = await upstream.text();
  if (!upstream.ok) {
    // The status only. `text` may quote the form we sent, which holds the secret.
    return fail(`AniList refused the exchange (${upstream.status}).`, 400);
  }

  let token: Record<string, unknown>;
  try {
    token = JSON.parse(text);
  } catch {
    return fail("AniList sent an answer this app cannot read.", 502);
  }
  if (typeof token.access_token !== "string" || token.access_token.length === 0) {
    return fail("AniList issued no token.", 502);
  }

  // Only the fields a client needs. Nothing from the request, nothing else.
  return json({
    access_token: token.access_token,
    token_type: token.token_type ?? "Bearer",
    expires_in: token.expires_in ?? null,
    refresh_token: token.refresh_token ?? null,
  });
});
