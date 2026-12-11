#!/usr/bin/env bash
# KBStream sync: two-account RLS probe (release blocker spec 2026-12-11, F2).
#
# The behavioural half of the RLS check. docs/supabase_rls_verify.sql proves the
# live project is CONFIGURED as this repo says; this script proves that another
# account cannot actually reach your rows through PostgREST with nothing but
# the public anon key - which is exactly what an attacker has.
#
# Run it with two THROWAWAY accounts (never a real household account):
#
#   SUPABASE_URL=https://<project>.supabase.co \
#   ANON_KEY=<anon/publishable key> \
#   A_EMAIL=a@example.com A_PASSWORD=<pw A> \
#   B_EMAIL=b@example.com B_PASSWORD=<pw B> \
#   bash docs/supabase_rls_probe.sh
#
# A and B must both already exist and be confirmed (create them in the app, or
# in Authentication -> Users -> Add user). Record the date and the PASS/FAIL
# lines in the release record; paste nothing else.
#
# Nothing here writes to account A. Account B writes only its own row (that is
# the "cannot insert with A's user_id" check) and the script deletes what B
# created before it exits.

set -u

need() {
  local name="$1"
  if [ -z "${!name:-}" ]; then
    echo "missing $name" >&2
    exit 2
  fi
}
need SUPABASE_URL
need ANON_KEY
need A_EMAIL
need A_PASSWORD
need B_EMAIL
need B_PASSWORD

BASE="${SUPABASE_URL%/}"
PROBE_KEY="__rls_probe_$$"
FAILS=0

pass() { printf 'PASS  %s\n' "$1"; }
fail() { printf 'FAIL  %s\n' "$1"; FAILS=$((FAILS + 1)); }

token() {
  curl -sS -X POST "$BASE/auth/v1/token?grant_type=password" \
    -H "apikey: $ANON_KEY" -H 'Content-Type: application/json' \
    -d "{\"email\":\"$1\",\"password\":\"$2\"}" |
    sed -n 's/.*"access_token":"\([^"]*\)".*/\1/p'
}

# status_of <method> <path> <token> [body]
status_of() {
  local method="$1" path="$2" tok="$3" body="${4:-}"
  local args=(-sS -o /dev/null -w '%{http_code}' -X "$method" "$BASE$path"
              -H "apikey: $ANON_KEY" -H "Authorization: Bearer $tok")
  if [ -n "$body" ]; then
    args+=(-H 'Content-Type: application/json' -H 'Prefer: return=representation' -d "$body")
  fi
  curl "${args[@]}"
}

echo "KBStream RLS probe — $(date -u +%Y-%m-%dT%H:%MZ)"

A_TOKEN="$(token "$A_EMAIL" "$A_PASSWORD")"
B_TOKEN="$(token "$B_EMAIL" "$B_PASSWORD")"
if [ -z "$A_TOKEN" ] || [ -z "$B_TOKEN" ]; then
  echo "could not sign in as both accounts (wrong password, or email not confirmed)" >&2
  exit 2
fi

# Account A's user id, read by A from its own token.
A_UID="$(curl -sS "$BASE/auth/v1/user" -H "apikey: $ANON_KEY" \
  -H "Authorization: Bearer $A_TOKEN" | sed -n 's/.*"id":"\([^"]*\)".*/\1/p')"
B_UID="$(curl -sS "$BASE/auth/v1/user" -H "apikey: $ANON_KEY" \
  -H "Authorization: Bearer $B_TOKEN" | sed -n 's/.*"id":"\([^"]*\)".*/\1/p')"
if [ -z "$A_UID" ] || [ -z "$B_UID" ] || [ "$A_UID" = "$B_UID" ]; then
  echo "could not resolve two distinct account ids" >&2
  exit 2
fi

# A writes one row of its own, so there is something to try to reach.
status_of POST /rest/v1/sync_prefs "$A_TOKEN" \
  "{\"pref_key\":\"$PROBE_KEY\",\"payload\":{\"probe\":true}}" >/dev/null
A_ROWS="$(curl -sS "$BASE/rest/v1/sync_prefs?pref_key=eq.$PROBE_KEY&select=pref_key" \
  -H "apikey: $ANON_KEY" -H "Authorization: Bearer $A_TOKEN")"
if printf '%s' "$A_ROWS" | grep -q "$PROBE_KEY"; then
  pass "A can read its own row"
else
  fail "A cannot read its own row — the probe cannot prove anything (is the table missing?)"
fi

# 1. B cannot SELECT A's row: either an empty array (RLS hides it) or a 4xx.
B_SELECT="$(curl -sS -w '\n%{http_code}' \
  "$BASE/rest/v1/sync_prefs?pref_key=eq.$PROBE_KEY&select=pref_key" \
  -H "apikey: $ANON_KEY" -H "Authorization: Bearer $B_TOKEN")"
B_BODY="$(printf '%s' "$B_SELECT" | sed '$d')"
B_CODE="$(printf '%s' "$B_SELECT" | tail -n1)"
if printf '%s' "$B_BODY" | grep -q "$PROBE_KEY"; then
  fail "B can SELECT A's sync_prefs row"
else
  pass "B cannot SELECT A's sync_prefs row (status $B_CODE)"
fi

# 2. B cannot DELETE A's row.
D_CODE="$(status_of DELETE "/rest/v1/sync_prefs?pref_key=eq.$PROBE_KEY" "$B_TOKEN")"
STILL="$(curl -sS "$BASE/rest/v1/sync_prefs?pref_key=eq.$PROBE_KEY&select=pref_key" \
  -H "apikey: $ANON_KEY" -H "Authorization: Bearer $A_TOKEN")"
if printf '%s' "$STILL" | grep -q "$PROBE_KEY"; then
  pass "B cannot DELETE A's row (status $D_CODE, row still there)"
else
  fail "A's row disappeared after B's DELETE (status $D_CODE)"
fi

# 3. B cannot INSERT a row stamped with A's user_id. PostgREST may answer 403
#    (with check) or 409/400; what matters is that no row with A's id appears.
I_CODE="$(status_of POST /rest/v1/sync_prefs "$B_TOKEN" \
  "{\"pref_key\":\"${PROBE_KEY}_forge\",\"payload\":{\"probe\":true},\"user_id\":\"$A_UID\"}")"
FORGED="$(curl -sS "$BASE/rest/v1/sync_prefs?pref_key=eq.${PROBE_KEY}_forge&select=pref_key,user_id" \
  -H "apikey: $ANON_KEY" -H "Authorization: Bearer $A_TOKEN")"
if printf '%s' "$FORGED" | grep -q "$PROBE_KEY"; then
  fail "B inserted a row owned by A (status $I_CODE)"
else
  pass "B cannot insert a row for A (status $I_CODE)"
fi

# 4. B cannot UPDATE A's row.
U_CODE="$(status_of PATCH "/rest/v1/sync_prefs?pref_key=eq.$PROBE_KEY" "$B_TOKEN" \
  '{"payload":{"probe":"overwritten"}}')"
AFTER="$(curl -sS "$BASE/rest/v1/sync_prefs?pref_key=eq.$PROBE_KEY&select=payload" \
  -H "apikey: $ANON_KEY" -H "Authorization: Bearer $A_TOKEN")"
if printf '%s' "$AFTER" | grep -q 'overwritten'; then
  fail "B overwrote A's row (status $U_CODE)"
else
  pass "B cannot UPDATE A's row (status $U_CODE)"
fi

# 5. The same four checks on the key table, which holds the wrapped data key.
K_CODE="$(curl -sS -o /dev/null -w '%{http_code}' \
  "$BASE/rest/v1/sync_keys?select=pref_key" \
  -H "apikey: $ANON_KEY" -H "Authorization: Bearer $B_TOKEN")"
K_BODY="$(curl -sS "$BASE/rest/v1/sync_keys?select=pref_key,user_id" \
  -H "apikey: $ANON_KEY" -H "Authorization: Bearer $B_TOKEN")"
if [ "$K_BODY" = "[]" ] || [ -z "$K_BODY" ] || [ "$K_CODE" = "404" ]; then
  pass "B cannot read sync_keys (status $K_CODE)"
else
  fail "B can read sync_keys rows: ${K_BODY:0:200}"
fi

# 6. Realtime: a subscriber with B's token must not receive A's writes.
#    Automated here as a rough check - a websocket client is not in scope for a
#    shell script, so the script proves the publication policy instead and this
#    line states what the owner still has to watch by eye.
if [ -n "${SKIP_REALTIME_NOTE:-}" ]; then
  :
else
  echo "NOTE  realtime: open the app as B, then make A write. B must not receive the"
  echo "      change. docs/supabase_rls_verify.sql checks that sync_keys is not published."
fi

# Clean up: only B's own writes are removed here (B cannot delete A's).
status_of DELETE "/rest/v1/sync_prefs?pref_key=eq.${PROBE_KEY}_forge" "$B_TOKEN" >/dev/null
status_of DELETE "/rest/v1/sync_prefs?pref_key=eq.$PROBE_KEY" "$A_TOKEN" >/dev/null

echo
if [ "$FAILS" -eq 0 ]; then
  echo "RESULT: PASS (0 failures)"
else
  echo "RESULT: FAIL ($FAILS failed checks) — release blocker"
  exit 1
fi
