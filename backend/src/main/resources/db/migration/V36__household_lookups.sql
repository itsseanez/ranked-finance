-- Sync by household (milestone 5H). Work that starts with no household (a webhook, claiming the
-- next sync job, the server-wide Plaid limit) finds what it needs through narrow SECURITY DEFINER
-- functions. A definer function runs with its owner's rights (the migration role, which row-level
-- security doesn't apply to), so each one returns only the few values its caller needs. Each pins
-- search_path (public, then pg_temp last, so a temporary table can't stand in for a real one),
-- names its tables with their schema, and may be run by the app's role only.

-- The visibility a connection's new accounts get: chosen when the bank is linked (or more accounts
-- are added), and used by every later sync that brings in a new account.
alter table connections add column default_visibility text not null default 'shared'
  check (default_visibility in ('shared', 'private'));

-- Jobs are requeued per household at startup.
create index sync_jobs_household on sync_jobs (household_id);

-- A webhook names only the provider's own id for the connection.
create function household_for_connection(p_provider text, p_external_id text)
returns uuid
language sql stable security definer
set search_path = public, pg_temp
as $$
  select c.household_id from public.connections c
  where c.provider = p_provider and c.external_id = p_external_id
$$;

-- The sync worker's claim, as it was in SyncJobRepository: "for update skip locked" locks the
-- chosen row and makes a concurrent worker skip it, so two workers never claim the same job.
create function claim_next_sync_job(p_now timestamptz)
returns table (id uuid, household_id uuid, connection_id uuid, attempts int)
language sql volatile security definer
set search_path = public, pg_temp
as $$
  update public.sync_jobs j set state = 'running'
  where j.id = (
    select q.id from public.sync_jobs q
    where q.state = 'queued' and q.run_after <= p_now
    order by q.run_after
    for update skip locked
    limit 1)
  returning j.id, j.household_id, j.connection_id, j.attempts
$$;

-- Plaid's Trial plan limits the server's lifetime connections, across every household, removed
-- ones included. Only the number leaves the function.
create function connection_count(p_provider text)
returns int
language sql stable security definer
set search_path = public, pg_temp
as $$
  select count(*)::int from public.connections c where c.provider = p_provider
$$;

-- Functions are executable by everyone unless revoked.
revoke all on function household_for_connection(text, text) from public;
revoke all on function claim_next_sync_job(timestamptz) from public;
revoke all on function connection_count(text) from public;
grant execute on function household_for_connection(text, text) to ${app_role};
grant execute on function claim_next_sync_job(timestamptz) to ${app_role};
grant execute on function connection_count(text) to ${app_role};

-- Category rules are keyed by household (V35 added the household key). The V9 key on
-- (user_id, pattern) refused one person saving the same merchant rule in two households, and the
-- starter-rule index read "no user" as "starter rule"; a starter rule is now one with no household.
alter table category_rules drop constraint category_rules_user_id_pattern_key;
drop index category_rules_starter_pattern;
create unique index category_rules_starter_pattern on category_rules (pattern)
  where household_id is null;
