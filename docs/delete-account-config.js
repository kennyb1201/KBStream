// Public connection settings for docs/delete-account.html (release blocker
// spec 2026-12-11, F6).
//
// Fill these in once, then publish this directory (GitHub Pages -> branch
// main, folder /docs, or any static host). Both values are PUBLIC by design:
// they are compiled into every KBStream build already, and the Supabase anon
// key carries no privileges of its own - row level security decides what it
// can read, and the deletion function only ever acts on the caller's own
// account (docs/supabase_account_delete.sql).
//
// Never put the service-role key here, or anywhere else outside the Supabase
// dashboard. The page needs no other secret.
//
// The Play listing and PRIVACY.md must link to the published URL of
// delete-account.html, not to this file.
window.KBSTREAM_SUPABASE = {
  // e.g. "https://abcdefghijklm.supabase.co"
  url: "YOUR-PROJECT-URL",
  // Project Settings -> API -> Project API keys -> "anon" / "public"
  anonKey: "YOUR-ANON-KEY",
  // Shown for "problems? email ..."; leave empty to hide the address.
  contactEmail: ""
};
