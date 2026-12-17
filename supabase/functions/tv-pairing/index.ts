// TV sign-in pairing (spec 2026-12-16, F2).
//
// The TV creates a 5-minute pairing with a random secret (only its SHA-256
// hash is sent here) and an 8-character human code. A signed-in phone approves
// the code; the function mints a one-time magiclink token hash and stores it
// only until the TV claims it by presenting the secret. The TV then exchanges
// that hash for its OWN Supabase session.
//
// Security rules:
//  - code alone can never claim a session; poll requires the secret;
//  - the token hash is returned once and deleted in the same atomic claim;
//  - approve/inspect require a valid user access token;
//  - no codes, secrets, token hashes, emails or tokens are logged or returned
//    except the token hash to the claiming TV.
//
// Deployment: disable JWT verification for this function (the app sends the
// public anon key, and approve/inspect carry the user's bearer token, which is
// verified here against /auth/v1/user). Service-role key stays in the function
// environment only.

const TTL_MS = 5 * 60 * 1000;
const CODE_RE = /^[23456789ABCDEFGHJKMNPQRSTUVWXYZ]{4}-[23456789ABCDEFGHJKMNPQRSTUVWXYZ]{4}$/;
const HASH_RE = /^[0-9a-f]{64}$/;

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
  return json({ error: message }, status);
}

function constantTimeEqual(a: string, b: string): boolean {
  if (a.length !== b.length) return false;
  let diff = 0;
  for (let i = 0; i < a.length; i++) {
    diff |= a.charCodeAt(i) ^ b.charCodeAt(i);
  }
  return diff === 0;
}

function cleanLabel(raw: unknown): string {
  if (typeof raw !== "string") return "";
  return raw.replace(/[\u0000-\u001f\u007f]/g, " ").trim().slice(0, 80);
}

type RateBucket = { count: number; resetAt: number };
const buckets = new Map<string, RateBucket>();

function rateLimited(scope: string, key: string, limit: number, windowMs: number): boolean {
  const now = Date.now();
  if (buckets.size > 2000) {
    for (const [k, v] of buckets) {
      if (v.resetAt <= now) buckets.delete(k);
    }
  }
  const id = `${scope}:${key}`;
  const bucket = buckets.get(id);
  if (!bucket || bucket.resetAt <= now) {
    buckets.set(id, { count: 1, resetAt: now + windowMs });
    return false;
  }
  bucket.count += 1;
  return bucket.count > limit;
}

function clientIp(req: Request): string {
  const forwarded = req.headers.get("x-forwarded-for") ?? "";
  return forwarded.split(",")[0].trim() || req.headers.get("cf-connecting-ip") || "unknown";
}

Deno.serve(async (req: Request) => {
  if (req.method === "OPTIONS") return new Response("ok", { headers: CORS });
  if (req.method !== "POST") return fail("Use POST.", 405);

  const supabaseUrl = (Deno.env.get("SUPABASE_URL") ?? "").trim();
  const serviceKey = (Deno.env.get("SUPABASE_SERVICE_ROLE_KEY") ?? "").trim();
  if (!supabaseUrl || !serviceKey) {
    return fail("TV sign-in backend is not configured.", 503);
  }

  let payload: Record<string, unknown>;
  try {
    payload = await req.json();
  } catch {
    return fail("The request body is not JSON.", 400);
  }
  const action = typeof payload.action === "string" ? payload.action : "";
  const ip = clientIp(req);
  const now = Date.now();
  const nowIso = new Date(now).toISOString();

  const rest = async (
    path: string,
    init: RequestInit = {},
  ): Promise<{ status: number; body: unknown }> => {
    const headers: Record<string, string> = {
      apikey: serviceKey,
      Authorization: `Bearer ${serviceKey}`,
      "Content-Type": "application/json",
      Accept: "application/json",
      ...(init.headers as Record<string, string> | undefined),
    };
    const response = await fetch(`${supabaseUrl}/rest/v1/${path}`, { ...init, headers });
    const text = await response.text();
    let body: unknown = null;
    try {
      body = text ? JSON.parse(text) : null;
    } catch {
      body = null;
    }
    return { status: response.status, body };
  };

  const purgeExpired = async () => {
    try {
      await rest(`tv_pairing?expires_at=lt.${encodeURIComponent(nowIso)}`, {
        method: "DELETE",
      });
    } catch {
      // Cleanup is best effort; every action still checks expires_at itself.
    }
  };

  const userFromRequest = async (): Promise<{ id: string; email: string } | null> => {
    const header = req.headers.get("authorization") ?? "";
    const token = header.toLowerCase().startsWith("bearer ")
      ? header.slice(7).trim()
      : "";
    if (!token) return null;
    try {
      const response = await fetch(`${supabaseUrl}/auth/v1/user`, {
        headers: {
          apikey: serviceKey,
          Authorization: `Bearer ${token}`,
          Accept: "application/json",
        },
      });
      if (!response.ok) return null;
      const user = await response.json();
      const id = typeof user?.id === "string" ? user.id : "";
      const email = typeof user?.email === "string" ? user.email : "";
      if (!id || !email) return null;
      return { id, email };
    } catch {
      return null;
    }
  };

  const validCode = typeof payload.code === "string" && CODE_RE.test(payload.code)
    ? payload.code
    : "";

  if (action === "create") {
    if (rateLimited("create-ip", ip, 20, 60_000)) {
      return fail("Too many attempts. Wait a minute and try again.", 429);
    }
    const secretHash = typeof payload.secret_hash === "string" ? payload.secret_hash : "";
    if (!validCode) return fail("That pairing code is not valid.", 400);
    if (!HASH_RE.test(secretHash)) return fail("The pairing secret is not valid.", 400);
    await purgeExpired();
    const expiresAt = new Date(now + TTL_MS).toISOString();
    const inserted = await rest("tv_pairing", {
      method: "POST",
      headers: { Prefer: "return=minimal" },
      body: JSON.stringify({
        code: validCode,
        secret_hash: secretHash,
        expires_at: expiresAt,
        status: "pending",
        device_label: cleanLabel(payload.device_label) || null,
      }),
    });
    if (inserted.status === 409) return fail("Code already in use. Try again.", 409);
    if (inserted.status < 200 || inserted.status >= 300) {
      return fail("Could not start TV sign-in.", 502);
    }
    return json({ status: "pending" });
  }

  if (action === "poll") {
    if (rateLimited("poll-ip", ip, 180, 60_000)) {
      return fail("Too many attempts. Wait a minute and try again.", 429);
    }
    const secret = typeof payload.secret === "string" ? payload.secret : "";
    if (!validCode || secret.length < 32 || secret.length > 256) {
      return fail("Pairing not found.", 404);
    }
    const found = await rest(
      `tv_pairing?code=eq.${encodeURIComponent(validCode)}&select=*`,
      { method: "GET" },
    );
    const row = Array.isArray(found.body) ? found.body[0] : null;
    if (!row || typeof row.secret_hash !== "string") {
      return json({ status: "expired" });
    }
    const presentedHash = await crypto.subtle.digest(
      "SHA-256",
      new TextEncoder().encode(secret),
    ).then((buffer) =>
      Array.from(new Uint8Array(buffer)).map((b) => b.toString(16).padStart(2, "0")).join("")
    );
    if (!constantTimeEqual(presentedHash, row.secret_hash)) {
      return fail("Pairing not found.", 403);
    }
    if (Date.parse(row.expires_at) <= now) {
      await rest(`tv_pairing?code=eq.${encodeURIComponent(validCode)}`, { method: "DELETE" });
      return json({ status: "expired" });
    }
    if (row.status === "pending") return json({ status: "pending" });
    if (row.status === "denied") {
      await rest(`tv_pairing?code=eq.${encodeURIComponent(validCode)}`, { method: "DELETE" });
      return json({ status: "denied" });
    }
    if (row.status === "approved") {
      // Atomic single claim: DELETE ... RETURNING returns the row only once,
      // and only when the secret hash still matches.
      const claimed = await rest(
        `tv_pairing?code=eq.${encodeURIComponent(validCode)}` +
          `&status=eq.approved&secret_hash=eq.${encodeURIComponent(row.secret_hash)}`,
        { method: "DELETE", headers: { Prefer: "return=representation" } },
      );
      const claimedRow = Array.isArray(claimed.body) ? claimed.body[0] : null;
      const tokenHash = typeof claimedRow?.token_hash === "string" ? claimedRow.token_hash : "";
      if (!tokenHash) return json({ status: "expired" });
      return json({ status: "approved", token_hash: tokenHash });
    }
    await rest(`tv_pairing?code=eq.${encodeURIComponent(validCode)}`, { method: "DELETE" });
    return json({ status: "expired" });
  }

  if (action === "inspect" || action === "approve" || action === "deny") {
    const user = await userFromRequest();
    if (!user) return fail("Sign in on your phone first.", 401);
    if (rateLimited("approve-user", user.id, 30, 60_000)) {
      return fail("Too many attempts. Wait a minute and try again.", 429);
    }
    if (rateLimited("approve-ip", ip, 60, 60_000)) {
      return fail("Too many attempts. Wait a minute and try again.", 429);
    }
    if (!validCode) return fail("Enter a valid TV code.", 400);

    const found = await rest(
      `tv_pairing?code=eq.${encodeURIComponent(validCode)}&select=*`,
      { method: "GET" },
    );
    const row = Array.isArray(found.body) ? found.body[0] : null;
    if (!row) {
      return fail("This TV code expired. Ask the TV for a new one.", 404);
    }
    if (Date.parse(row.expires_at) <= now) {
      await rest(`tv_pairing?code=eq.${encodeURIComponent(validCode)}`, { method: "DELETE" });
      return fail("This TV code expired. Ask the TV for a new one.", 404);
    }

    if (action === "inspect") {
      return json({
        device_label: typeof row.device_label === "string" ? row.device_label : "",
      });
    }

    if (action === "deny") {
      await rest(`tv_pairing?code=eq.${encodeURIComponent(validCode)}`, { method: "DELETE" });
      return json({ status: "denied" });
    }

    if (row.status !== "pending") {
      return fail("This code was already used. Ask the TV for a new one.", 409);
    }

    let tokenHash = "";
    try {
      const link = await fetch(`${supabaseUrl}/auth/v1/admin/generate_link`, {
        method: "POST",
        headers: {
          apikey: serviceKey,
          Authorization: `Bearer ${serviceKey}`,
          "Content-Type": "application/json",
          Accept: "application/json",
        },
        body: JSON.stringify({ type: "magiclink", email: user.email }),
      });
      if (!link.ok) return fail("Could not create the TV session.", 502);
      const answer = await link.json();
      tokenHash = typeof answer?.hashed_token === "string"
        ? answer.hashed_token
        : typeof answer?.properties?.hashed_token === "string"
        ? answer.properties.hashed_token
        : "";
    } catch {
      return fail("Could not create the TV session.", 502);
    }
    if (!tokenHash) return fail("Could not create the TV session.", 502);

    const updated = await rest(
      `tv_pairing?code=eq.${encodeURIComponent(validCode)}` +
        `&status=eq.pending&expires_at=gt.${encodeURIComponent(nowIso)}`,
      {
        method: "PATCH",
        headers: { Prefer: "return=representation" },
        body: JSON.stringify({
          status: "approved",
          approved_by: user.id,
          token_hash: tokenHash,
        }),
      },
    );
    const updatedRow = Array.isArray(updated.body) ? updated.body[0] : null;
    if (!updatedRow) {
      return fail("This code was already used. Ask the TV for a new one.", 409);
    }
    return json({ status: "approved" });
  }

  return fail("Unknown action.", 400);
});
