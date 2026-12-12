// Public connection settings for docs/delete-account.html (release blocker
// spec 2026-12-11, F6).
//
// Filled 2026-12-12. Both values are PUBLIC by design: the URL is the app's own
// project address and the publishable key is compiled into every KBStream build.
// The key carries no privileges of its own - row level security decides what it
// can read, and the deletion function only ever acts on the caller's own account
// (docs/supabase_account_delete.sql).
//
// Never put the service-role key here, or anywhere else outside the Supabase
// dashboard. The page needs no other secret.
//
// The Play listing and PRIVACY.md must link to the published URL of
// delete-account.html, not to this file.
window.KBSTREAM_SUPABASE = {
  url: "https://dnmmepgtpelnznudfnbu.supabase.co",
  // The publishable key (the "anon" key's replacement). Public by design.
  anonKey: "sb_publishable_Hy_A60ZCfMGSuYtxmjHETA_jhOAl4cp",
  // Shown for "problems? email ..."; left empty, so the page hides the address
  // (the README sweep rule: no address unless the page needs one).
  contactEmail: ""
};
