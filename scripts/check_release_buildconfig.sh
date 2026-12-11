#!/usr/bin/env bash
# What a published build may carry, checked against the BuildConfig the release
# build actually generated (release blocker spec 2026-12-11, F4).
#
# The APK is a public artefact: any key compiled into it is extractable with one
# `strings`. Two of the app's keys therefore must never be non-empty in a CI
# build - MDBList's (billable, and paste-your-own in the app) and InnerTube's
# (scraped from the watch page, with a blank BuildConfig as the fallback) - and
# no `*SECRET*` field may exist beyond the one exception this repo has decided
# to carry.
#
# Run from the repo root after `assembleRelease`. Reads the generated Java
# rather than the APK: same bytes that get compiled in, no signing, no unzip,
# and the failure names the field.
#
# Local builds are unaffected - local.properties may set either key. This gate
# runs in CI only (see .github/workflows/build.yml).

set -euo pipefail

BUILD_CONFIG="${1:-app/build/generated/source/buildConfig/release/com/kennyb1201/kbstream/BuildConfig.java}"

# Fields that MUST be blank in a published build.
MUST_BE_BLANK=("MDBLIST_API_KEY" "INNERTUBE_API_KEY")

# `*SECRET*` fields that may exist. The AniList client secret is the single
# recorded exception (Kenny's 2026-11-14 decision, and the allowlist entry in
# SimklClientConfigTest). When the AniList exchange moves to a server-side
# function (spec F3) this list becomes empty and the gate then keeps it that way.
ALLOWED_SECRET_FIELDS=("ANILIST_CLIENT_SECRET")

if [ ! -f "$BUILD_CONFIG" ]; then
  echo "::error::no release BuildConfig at $BUILD_CONFIG - did assembleRelease run?"
  exit 1
fi

fail=0
note() { printf '  %s\n' "$1"; }
bad() { printf '::error::%s\n' "$1"; fail=1; }

# Prints the string value of `public static final String NAME = "...";`
value_of() {
  sed -n "s/.*String $1 = \"\(.*\)\";.*/\1/p" "$BUILD_CONFIG" | head -n1
}

echo "Checking $BUILD_CONFIG"

for field in "${MUST_BE_BLANK[@]}"; do
  value="$(value_of "$field")"
  if [ -z "$value" ] && ! grep -q "String $field" "$BUILD_CONFIG"; then
    note "$field: absent (nothing to leak)"
  elif [ -n "$value" ]; then
    bad "$field is compiled into this release build - it must ship blank"
  else
    note "$field: blank"
  fi
done

# Every field whose NAME says secret, so a future addition cannot slip in with a
# name nobody checked.
while read -r field; do
  [ -z "$field" ] && continue
  allowed=0
  for ok in "${ALLOWED_SECRET_FIELDS[@]}"; do
    [ "$field" = "$ok" ] && allowed=1
  done
  if [ "$allowed" = "1" ]; then
    note "$field: allowed by the recorded exception"
  else
    bad "$field is a *SECRET* BuildConfig field the allowlist does not name"
  fi
done < <(sed -n 's/.*String \([A-Z0-9_]*SECRET[A-Z0-9_]*\) = .*/\1/p' "$BUILD_CONFIG" | sort -u)

if [ "$fail" -ne 0 ]; then
  echo "Release BuildConfig gate FAILED. Remove the key from the build env, or record the exception here and in SimklClientConfigTest."
  exit 1
fi

echo "Release BuildConfig gate passed."
