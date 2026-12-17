-- KBStream TV sign-in pairing (spec 2026-12-16, F2).
--
-- Run once in Supabase SQL Editor before enabling TV_PAIRING_ENABLED.
-- The table is touched ONLY by the tv-pairing Edge Function through the
-- service role. RLS is enabled and intentionally has NO anon/authenticated
-- policies, so the app's public key cannot read codes, secret hashes, or the
-- one-time token hash.

create table if not exists public.tv_pairing (
    code text primary key,
    secret_hash text not null,
    expires_at timestamptz not null,
    status text not null default 'pending'
        check (status in ('pending', 'approved', 'denied', 'claimed')),
    device_label text,
    approved_by uuid,
    token_hash text,
    created_at timestamptz not null default now()
);

create index if not exists tv_pairing_expires_at_idx
    on public.tv_pairing (expires_at);

alter table public.tv_pairing enable row level security;

-- No policies for anon or authenticated on purpose (function-only table).
revoke all on table public.tv_pairing from anon, authenticated;
grant all on table public.tv_pairing to service_role;

-- Keep this table out of the realtime publication.
do $$
begin
    if exists (
        select 1
          from pg_publication_tables
         where pubname = 'supabase_realtime'
           and schemaname = 'public'
           and tablename = 'tv_pairing'
    ) then
        execute 'alter publication supabase_realtime drop table public.tv_pairing';
    end if;
end $$;
