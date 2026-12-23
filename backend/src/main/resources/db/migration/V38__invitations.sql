-- Invites (milestone 5H). An admin creates a single-use link; the token is 32 random bytes shown
-- once, and only its SHA-256 hash is stored. An invite is open until it is used, revoked, or
-- expires (3 days after creation). Grants come from V4's default privileges.
create table invitations (
  id          uuid primary key,
  household_id uuid not null references households(id) on delete cascade,
  role        text not null check (role in ('admin','member','guest')),
  name        text,
  token_hash  bytea not null unique,
  created_by  uuid references users(id) on delete set null,
  created_at  timestamptz not null default now(),
  expires_at  timestamptz not null,
  used_at     timestamptz,
  revoked_at  timestamptz
);

-- An admin's list of pending invites.
create index invitations_household on invitations (household_id, created_at);

-- Row-level security, as V37 gives every household table.
alter table invitations enable row level security;
create policy household_only on invitations
  using (household_id = nullif(current_setting('app.household_id', true), '')::uuid)
  with check (household_id = nullif(current_setting('app.household_id', true), '')::uuid);

-- Accepting an invite starts with no household: the token is all the visitor has. This definer
-- function (it runs as the owner, see V36) finds the one invitation with that token hash and
-- returns only what deciding validity and joining need. Marking it used happens afterwards in the
-- invite's own household, through the policy.
create function invitation_by_token_hash(p_token_hash bytea)
returns table (id uuid, household_id uuid, role text, expires_at timestamptz,
               used_at timestamptz, revoked_at timestamptz)
language sql stable security definer
set search_path = public, pg_temp
as $$
  select i.id, i.household_id, i.role, i.expires_at, i.used_at, i.revoked_at
  from public.invitations i
  where i.token_hash = p_token_hash
$$;

revoke all on function invitation_by_token_hash(bytea) from public;
grant execute on function invitation_by_token_hash(bytea) to ${app_role};
