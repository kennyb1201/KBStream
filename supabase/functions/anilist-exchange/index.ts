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
const PINNED_REDIRECT_URI = "kbstream://oauth/anilist";

// No wildcard CORS: a browser page has no business calling this exchange. Native
// app requests carry no Origin. Only explicitly configured origins are allowed.
function corsFor(req: Request): Record<string, string> {
  const allowed = (Deno.env.get("ANILIST_ALLOWED_ORIGINS") ?? "")
    .split(",")
    .map((value) => value.trim())
    .filter((value) => value.length > 0);
  const origin = req.headers.get("origin") ?? "";
  return { "Vary": "Origin", ...(origin && allowed.includes(origin)
    ? { "Access-Control-Allow-Origin": origin }
    : {}) };
}

// Per-IP sliding window: the exchange is not an open token oracle.
const RATE_WINDOW_MS = 60_000;
const RATE_MAX = 20;
const hits = new Map<string, number[]>();
function rateLimited(req: Request): boolean {
  const ip = req.headers.get("x-forwarded-for")?.split(",")[0]?.trim() ||
    req.headers.get("cf-connecting-ip")?.trim() || "unknown";
  const now = Date.now();
  const recent = (hits.get(ip) ?? []).filter((at) => now - at < RATE_WINDOW_MS);
  if (recent.length >= RATE_MAX) {
    hits.set(ip, recent);
    return true;
  }
  recent.push(now);
  hits.set(ip, recent);
  if (hits.size > 5000) hits.clear();
  return false;
}

function json(req: Request, body: unknown, status = 200): Response {
  return new Response(JSON.stringify(body), {
    status,
    headers: { "Content-Type": "application/json", ...corsFor(req) },
  });
}

function fail(req: Request, message: string, status: number): Response {
  // One sentence, no upstream body: the upstream answer can quote the request.
  return json(req, { error: message }, status);
}

Deno.serve(async (req: Request) => {
  const cors = corsFor(req);
  if (req.method === "OPTIONS") return new Response("ok", { headers: cors });
  if (req.method !== "POST") return fail(req, "Use POST.", 405);
  if (rateLimited(req)) return fail(req, "Too many exchange attempts.", 429);

  const clientId = (Deno.env.get("ANILIST_CLIENT_ID") ?? "").trim();
  const clientSecret = (Deno.env.get("ANILIST_CLIENT_SECRET") ?? "").trim();
  if (!clientId || !clientSecret) {
    // A function with no secrets is not a server error for the viewer: say so
    // plainly, and say nothing about which one is missing.
    return fail(req, "This build has no AniList backend configured.", 503);
  }

  let payload: {
    code?: string;
    code_verifier?: string;
    redirect_uri?: string;
    client_id?: string;
  };
  try {
    payload = await req.json();
  } catch {
    return fail(req, "The request body is not JSON.", 400);
  }

  const code = (payload.code ?? "").trim();
  if (!code || code.length > 2048) return fail(req, "A code is required.", 400);
  const redirect = (payload.redirect_uri ?? "").trim();
  if (redirect && redirect !== PINNED_REDIRECT_URI) {
    return fail(req, "The redirect URI is not the one this app uses.", 400);
  }
  const rawVerifier = (payload.code_verifier ?? "").trim();
  if (rawVerifier && (rawVerifier.length < 43 || rawVerifier.length > 128)) {
    return fail(req, "Invalid code verifier.", 400);
  }

  // The id the BUILD was compiled with. Both sides must name the same AniList
  // app: a build carrying a retired id, or a build newer than this backend's
  // secret, otherwise reaches AniList as a pair that was never registered and
  // comes back as the opaque `invalid_client` (field, 2026-12-12). Naming both ids
  // here is safe - a client id is public, it is in every authorize URL - and it
  // turns that answer into one sentence the owner can act on.
  const buildClientId = (payload.client_id ?? "").trim();
  if (buildClientId && buildClientId !== clientId) {
    return fail(
      req,
      `This build asks AniList as client ${buildClientId}, but this backend holds ` +
        `client ${clientId}. Both must be the same app.`,
      409,
    );
  }

  const form = new URLSearchParams();
  form.set("grant_type", "authorization_code");
  form.set("client_id", clientId);
  form.set("client_secret", clientSecret);
  form.set("code", code);
  // AniList requires the redirect URI to match the one the code was issued for.
  form.set("redirect_uri", PINNED_REDIRECT_URI);
  if (rawVerifier) form.set("code_verifier", rawVerifier);

  let upstream: Response;
  try {
    upstream = await fetch(ANILIST_TOKEN_URL, {
      method: "POST",
      headers: { "Content-Type": "application/x-www-form-urlencoded", Accept: "application/json" },
      body: form.toString(),
    });
  } catch {
    return fail(req, "AniList could not be reached.", 502);
  }

  const text = await upstream.text();
  if (!upstream.ok) {
    // The status, and AniList's own error code - never the body, which may quote
    // the form we sent and holds the secret.
    let code = "";
    try {
      const parsed = JSON.parse(text);
      code = typeof parsed?.error === "string" ? parsed.error : "";
    } catch {
      // Not JSON: the status alone is all this function may say.
    }
    if (code === "invalid_client") {
      return fail(
        req,
        "AniList says this backend's client id and secret are not a matching " +
          "pair. Set both function secrets from the same AniList app.",
        400,
      );
    }
    return fail(req, `AniList refused the exchange (${upstream.status}).`, 400);
  }

  let token: Record<string, unknown>;
  try {
    token = JSON.parse(text);
  } catch {
    return fail(req, "AniList sent an answer this app cannot read.", 502);
  }
  if (typeof token.access_token !== "string" || token.access_token.length === 0) {
    return fail(req, "AniList issued no token.", 502);
  }

  // Only the fields a client needs. Nothing from the request, nothing else.
  return json(req, {
    access_token: token.access_token,
    token_type: token.token_type ?? "Bearer",
    expires_in: token.expires_in ?? null,
    refresh_token: token.refresh_token ?? null,
  });
});
