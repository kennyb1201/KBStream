-- KBStream sync: SERVER-stamped `updated_at` (release blocker spec 2026-12-11, F1).
--
-- Run ONCE in the Supabase SQL Editor (Database → SQL Editor → New query → paste
-- → Run). Safe to re-run: the function is replaced, and each trigger is dropped
-- before it is created.
--
-- What this fixes
-- ---------------
-- The client used to send `updated_at` itself, taken from the DEVICE clock (the
-- outbox row's enqueue time). Two devices then wrote the same column from two
-- different clocks, and the pull's watermark is compared against it. Two
-- failures followed:
--
--   1. A phone whose clock runs 20 minutes fast stamped every row into the
--      future. The TV pulled, advanced its watermark past those rows and then
--      never read them again - they were "in the past" forever.
--   2. A row written while offline flushed behind a sibling row that already
--      advanced the watermark by more than the pull's 10-minute overlap, so the
--      pull started after it and it was skipped permanently.
--
-- From now on the COLUMN is the server's clock on every insert and update, and
-- the client never sends it. `now()` is the transaction's start time, which the
-- pull's overlap window already accounts for.
--
-- The app stops sending `updated_at` in the same build that ships this file
-- (SupabaseSync.flushOutbox). Once this migration is applied, that column is
-- owned by Postgres alone.

-- One function, so the four tables can never drift apart.
create or replace function public.kbstream_stamp_updated_at()
returns trigger
language plpgsql
as $$
begin
  new.updated_at := now();
  return new;
end;
$$;

-- ── per table ───────────────────────────────────────────────────────
drop trigger if exists kbstream_stamp_updated_at on public.sync_watch_history;
create trigger kbstream_stamp_updated_at
  before insert or update on public.sync_watch_history
  for each row execute function public.kbstream_stamp_updated_at();

drop trigger if exists kbstream_stamp_updated_at on public.sync_watched_status;
create trigger kbstream_stamp_updated_at
  before insert or update on public.sync_watched_status
  for each row execute function public.kbstream_stamp_updated_at();

drop trigger if exists kbstream_stamp_updated_at on public.sync_image_overrides;
create trigger kbstream_stamp_updated_at
  before insert or update on public.sync_image_overrides
  for each row execute function public.kbstream_stamp_updated_at();

drop trigger if exists kbstream_stamp_updated_at on public.sync_prefs;
create trigger kbstream_stamp_updated_at
  before insert or update on public.sync_prefs
  for each row execute function public.kbstream_stamp_updated_at();

-- Rows already stamped from a fast device clock are in the future and would
-- never be re-read. Setting them once to now() (the server's) brings them back
-- inside the next pull's window; the client ALSO clears its pull watermarks once
-- on upgrade (SupabaseSync.applyWatermarkStampUpgrade), so this is belt and
-- braces rather than the only repair.
update public.sync_watch_history set updated_at = now() where updated_at > now();
update public.sync_watched_status set updated_at = now() where updated_at > now();
update public.sync_image_overrides set updated_at = now() where updated_at > now();
update public.sync_prefs set updated_at = now() where updated_at > now();
