-- KBStream sync: in-app and web ACCOUNT DELETION (release blocker spec
-- 2026-12-11, F6).
--
-- Run ONCE in the Supabase SQL Editor, after docs/supabase_sync_rls.sql.
-- Safe to re-run.
--
-- Why a database function and not an Edge Function: Play requires a deletion
-- path that needs no app install, so the same code has to be reachable from a
-- plain web page with nothing but the user's own access token and the public
-- anon key. A SECURITY DEFINER function on PostgREST does exactly that with no
-- second deployment, no service-role key in a browser, and one implementation
-- shared by the app and the web page. The function runs as its OWNER, which is
-- the role that created it here - `postgres` in the SQL Editor - so it can
-- delete from `auth.users` as well as the sync tables.
--
-- Safety properties:
--   * auth.uid() is the caller. It comes from the caller's JWT, never from a
--     parameter, so one account cannot delete another by passing an id.
--   * Nothing is returned and nothing is logged: a deletion is not a read.
--   * Each statement is idempotent, so an interrupted run finishes on the next
--     call. Once `auth.users` is gone the caller has no session left, which the
--     clients treat as done - there is no state in which a half-deleted account
--     can be signed in.
--   * Only `authenticated` may EXECUTE it. `anon` cannot call it at all.

create or replace function public.kbstream_delete_account()
returns void
language plpgsql
security definer
set search_path = public, pg_temp
as $$
declare
  uid uuid := auth.uid();
begin
  if uid is null then
    raise exception 'not signed in' using errcode = '42501';
  end if;

  -- Every table the app writes. Kept in one place, in the same order as
  -- docs/supabase_sync_rls.sql, and sync_keys last because it is the row that
  -- unlocks the others.
  delete from public.sync_watch_history   where user_id = uid;
  delete from public.sync_watched_status  where user_id = uid;
  delete from public.sync_image_overrides where user_id = uid;
  delete from public.sync_prefs           where user_id = uid;
  delete from public.sync_keys            where user_id = uid;

  -- The account itself. Supabase's auth schema cascades the caller's
  -- identities, sessions and refresh tokens with this row; the rows above are
  -- deleted first so a failure part-way leaves an account that can still sign
  -- in and finish the job, never orphaned data with no way to reach it.
  delete from auth.users where id = uid;
end;
$$;

revoke all on function public.kbstream_delete_account() from public;
revoke all on function public.kbstream_delete_account() from anon;
grant execute on function public.kbstream_delete_account() to authenticated;

-- Verify (run after the create): owner must be postgres, and only
-- authenticated may execute.
--
--   select p.proname, r.rolname as owner, p.prosecdef as security_definer,
--          coalesce(array_agg(g.grantee::regrole::text)
--                   filter (where g.privilege_type = 'EXECUTE'), '{}') as executors
--     from pg_proc p
--     join pg_roles r on r.oid = p.proowner
--     left join information_schema.routine_privileges g
--            on g.routine_schema = 'public' and g.routine_name = p.proname
--    where p.proname = 'kbstream_delete_account'
--    group by p.proname, r.rolname, p.prosecdef;
--
-- Expected: owner postgres, security_definer true, executors {authenticated,
-- postgres} (postgres is the owner, not a caller).
