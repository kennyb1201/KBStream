-- KBStream sync: READ-ONLY verification of the live project's row level
-- security (release blocker spec 2026-12-11, F2).
--
-- Why this file exists: docs/supabase_sync_rls.sql is what the repo SAYS the
-- database should look like. Dashboard edits are invisible to the repo, so the
-- deployed project can drift - a permissive policy added in the table editor
-- re-opens every account's rows no matter what the file says. This script reads
-- the live catalogs and prints one PASS/FAIL row per guarantee. It changes
-- nothing: every statement is a SELECT.
--
-- Run it in Database -> SQL Editor against the project the app actually uses,
-- before any public build, and again after ANY dashboard policy change. Paste
-- nothing but the PASS/FAIL rows into the record (no tokens, no row contents).
--
-- A FAIL is a release blocker, not a warning. The two-account probe in
-- docs/supabase_rls_probe.sh is the behavioural half of the same check: this
-- file proves the configuration, the probe proves nobody can read another
-- account's rows through PostgREST.

with sync_tables(tbl, key_col, policy_name) as (
  values
    ('sync_watch_history',   'item_id',      'kbstream_own_watch_history'),
    ('sync_watched_status',  'item_key',     'kbstream_own_watched_status'),
    ('sync_image_overrides', 'override_key', 'kbstream_own_image_overrides'),
    ('sync_prefs',           'pref_key',     'kbstream_own_prefs'),
    ('sync_keys',            'pref_key',     'kbstream_own_keys')
),
-- 1. RLS is switched on. Without it a table is readable by every signed-in
--    account through PostgREST, policies or no policies.
rls as (
  select t.tbl,
         'rls_enabled'::text as check_name,
         'on'::text as expected,
         case when c.relrowsecurity then 'on' else 'off' end as actual
  from sync_tables t
  left join pg_class c on c.oid = format('public.%I', t.tbl)::regclass
),
-- 2. Exactly ONE policy, and it is the owner policy this repo creates.
policy_count as (
  select t.tbl,
         'policy_count' as check_name,
         '1' as expected,
         count(p.policyname)::text as actual
  from sync_tables t
  left join pg_policies p
    on p.schemaname = 'public' and p.tablename = t.tbl
  group by t.tbl
),
-- 3. No permissive leftover from the dashboard editor. Permissions are OR'd,
--    so one extra policy makes the owner policy meaningless.
policy_extra as (
  select t.tbl,
         'no_extra_policies' as check_name,
         '0' as expected,
         count(p.policyname)::text as actual
  from sync_tables t
  left join pg_policies p
    on p.schemaname = 'public' and p.tablename = t.tbl
   and p.policyname <> t.policy_name
  group by t.tbl
),
-- 4. The owner policy scopes BOTH directions: using (what you can read) and
--    with check (what you can write). A policy with only USING lets an account
--    insert rows stamped with someone else's user_id.
policy_shape as (
  select t.tbl,
         'owner_policy_shape' as check_name,
         'auth.uid() = user_id (using + with check)' as expected,
         coalesce(
           (select 'using=' || coalesce(regexp_replace(p.qual, '\s+', ' ', 'g'), 'none') ||
                   ' check=' || coalesce(regexp_replace(p.with_check, '\s+', ' ', 'g'), 'none')
              from pg_policies p
             where p.schemaname = 'public' and p.tablename = t.tbl
               and p.policyname = t.policy_name),
           'policy missing') as actual
  from sync_tables t
),
-- 5. Ownership columns: user_id present, NOT NULL, and defaulting to
--    auth.uid() so the app never has to send it (and cannot forget to).
user_id_shape as (
  select t.tbl,
         'user_id_column' as check_name,
         'not null, default auth.uid()' as expected,
         coalesce(
           (select 'not null=' || (a.attnotnull)::text ||
                   ' default=' || coalesce(pg_get_expr(d.adbin, d.adrelid), 'none')
              from pg_attribute a
              left join pg_attrdef d
                on d.adrelid = a.attrelid and d.adnum = a.attnum
             where a.attrelid = format('public.%I', t.tbl)::regclass
               and a.attname = 'user_id' and a.attnum > 0 and not a.attisdropped),
           'column missing') as actual
  from sync_tables t
),
-- 6. Composite primary key (user_id, <key column>): PostgREST upsert needs it,
--    and a key-only PK makes two accounts watching the same title collide.
pk_shape as (
  select t.tbl,
         'composite_pk' as check_name,
         -- Sorted by column name, which is how the aggregation below reads
         -- them back: every key column sorts before "user_id".
         (t.key_col || ',user_id') as expected,
         coalesce(
           (select string_agg(a.attname, ',' order by a.attname)
              from pg_constraint c
              join pg_attribute a
                on a.attrelid = c.conrelid and a.attnum = any(c.conkey)
             where c.conrelid = format('public.%I', t.tbl)::regclass
               and c.contype = 'p'),
           'no primary key') as actual
  from sync_tables t
),
-- 7. Realtime membership. The live-copy tables must be published (or a change
--    on one device never reaches a sibling); sync_keys must NOT be (it changes
--    only on a password change or reset, and both paths re-read it).
realtime as (
  select t.tbl,
         'realtime_membership' as check_name,
         case when t.tbl = 'sync_keys' then 'not published' else 'published' end as expected,
         case
           when exists (
             select 1
               from pg_publication_tables pt
              where pt.pubname = 'supabase_realtime'
                and pt.schemaname = 'public' and pt.tablename = t.tbl)
           then 'published' else 'not published'
         end as actual
  from sync_tables t
),
-- 8. TV pairing table (spec 2026-12-16, F2): RLS on with ZERO policies, so
--    only the tv-pairing Edge Function's service role can touch it.
tv_pairing as (
  select 'tv_pairing'::text as tbl,
         'rls_enabled'::text as check_name,
         'on'::text as expected,
         coalesce(
           (select case when c.relrowsecurity then 'on' else 'off' end
              from pg_class c
             where c.oid = to_regclass('public.tv_pairing')),
           'table missing') as actual
  union all
  select 'tv_pairing'::text,
         'no_policies'::text,
         '0'::text,
         case
           when to_regclass('public.tv_pairing') is null then 'table missing'
           else (select count(*)::text from pg_policies p
                  where p.schemaname = 'public' and p.tablename = 'tv_pairing')
         end
)
select check_name, tbl as table_name, expected, actual,
       case
         when check_name = 'owner_policy_shape'
           then case when actual like '%using=%auth.uid() = user_id%'
                      and actual like '%check=%auth.uid() = user_id%'
                     then 'PASS' else 'FAIL' end
         when check_name = 'user_id_column'
           then case when actual like 'not null=true%'
                      and actual like '%auth.uid()%'
                     then 'PASS' else 'FAIL' end
         when check_name = 'composite_pk'
           then case when actual like '%,user_id' then 'PASS' else 'FAIL' end
         when check_name = 'realtime_membership'
           then case when actual = expected then 'PASS' else 'FAIL' end
         else case when actual = expected then 'PASS' else 'FAIL' end
       end as result
from (
  select tbl, check_name, expected, actual from rls
  union all select tbl, check_name, expected, actual from policy_count
  union all select tbl, check_name, expected, actual from policy_extra
  union all select tbl, check_name, expected, actual from policy_shape
  union all select tbl, check_name, expected, actual from user_id_shape
  union all select tbl, check_name, expected, actual from pk_shape
  union all select tbl, check_name, expected, actual from realtime
  union all select tbl, check_name, expected, actual from tv_pairing
) x
order by table_name, check_name;
