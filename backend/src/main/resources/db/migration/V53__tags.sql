-- Tags (Dec 13, 2026; household-owned since ADR 0030). A tag is a label on transactions: it never
-- decides what is spending or income, and nothing outside the tag views reads these tables, so
-- categories, monthly totals, ranks, and the plan are untouched by tagging. No grants are needed:
-- V4's default privileges cover new tables.

create table tags (
  id           uuid primary key,
  household_id uuid not null references households (id),
  name         text not null,
  color        text not null,              -- a key of TagPalette
  created_at   timestamptz not null default now()
);
-- One name per household whatever its case; also serves the list by household.
create unique index tags_household_name on tags (household_id, lower(name));

create table transaction_tags (
  transaction_id uuid not null references transactions (id) on delete cascade,
  tag_id         uuid not null references tags (id) on delete cascade,
  household_id   uuid not null references households (id),
  source         text not null check (source in ('user', 'rule')),
  created_at     timestamptz not null default now(),
  primary key (transaction_id, tag_id)     -- serves the tags of a page of transactions
);
-- One tag's transactions, from the index alone: tag-filtered reports, the tag page, the counts in
-- Settings, merge, and delete.
create index transaction_tags_household_tag
  on transaction_tags (household_id, tag_id, transaction_id);

-- A tag someone took off a transaction by hand, so a rule never adds it back.
create table transaction_tag_removals (
  transaction_id uuid not null references transactions (id) on delete cascade,
  tag_id         uuid not null references tags (id) on delete cascade,
  household_id   uuid not null references households (id),
  removed_at     timestamptz not null default now(),
  primary key (transaction_id, tag_id)
);
create index transaction_tag_removals_household_tag
  on transaction_tag_removals (household_id, tag_id);

-- A merchant rule sets a category, adds tags, or both: with no category it only adds tags.
alter table category_rules alter column category_id drop not null;

create table category_rule_tags (
  rule_id      uuid not null references category_rules (id) on delete cascade,
  tag_id       uuid not null references tags (id) on delete cascade,
  household_id uuid not null references households (id),
  primary key (rule_id, tag_id)
);
create index category_rule_tags_household_tag on category_rule_tags (household_id, tag_id);

-- Row-level security, as for every household table (V37).
do $$
declare
  t text;
begin
  foreach t in array array[
    'tags', 'transaction_tags', 'transaction_tag_removals', 'category_rule_tags']
  loop
    execute format('alter table %I enable row level security', t);
    execute format(
      'create policy household_only on %I'
      ' using (household_id = nullif(current_setting(''app.household_id'', true), '''')::uuid)'
      ' with check (household_id = nullif(current_setting(''app.household_id'', true), '''')::uuid)',
      t);
  end loop;
end;
$$;

-- move_account (V39), now with the tags on the account's transactions. Replacing a function keeps
-- its owner and its grants. What V39 says still holds; the tag statements add:
--   * A tag belongs to a household, so the moved rows get the target household's tag of the same
--     name (ignoring case), made there with the same color when it has none.
--   * Removals say "a rule of this household may not add this back". The rules stay behind, so
--     the removals go.
create or replace function move_account(p_account uuid, p_to uuid)
returns void
language sql volatile security definer
set search_path = public, pg_temp
as $$
  update public.transactions o set transfer_pair_id = null
  where o.transfer_pair_id in (select m.id from public.transactions m where m.account_id = p_account)
    and o.account_id <> p_account;

  update public.transactions m set transfer_pair_id = null
  where m.account_id = p_account and m.transfer_pair_id is not null
    and not exists (
      select 1 from public.transactions o
      where o.id = m.transfer_pair_id and o.account_id = p_account);

  delete from public.transfer_suggestions s
  using public.transactions o, public.transactions i
  where o.id = s.out_transaction_id and i.id = s.in_transaction_id
    and (o.account_id = p_account) <> (i.account_id = p_account);

  update public.transfer_suggestions s set household_id = p_to
  from public.transactions o
  where o.id = s.out_transaction_id and o.account_id = p_account;

  insert into public.tags (id, household_id, name, color)
  select gen_random_uuid(), p_to, s.name, s.color
  from public.tags s
  where s.household_id <> p_to
    and s.id in (
      select tt.tag_id from public.transaction_tags tt
      join public.transactions m on m.id = tt.transaction_id
      where m.account_id = p_account)
  on conflict (household_id, lower(name)) do nothing;

  update public.transaction_tags tt set tag_id = d.id, household_id = p_to
  from public.transactions m, public.tags s, public.tags d
  where m.id = tt.transaction_id and m.account_id = p_account
    and s.id = tt.tag_id and s.household_id <> p_to
    and d.household_id = p_to and lower(d.name) = lower(s.name);

  delete from public.transaction_tag_removals x
  using public.transactions m
  where m.id = x.transaction_id and m.account_id = p_account;

  update public.transactions set household_id = p_to where account_id = p_account;

  update public.balance_snapshots set household_id = p_to where account_id = p_account;

  update public.accounts set possible_duplicate_of = null where possible_duplicate_of = p_account;

  update public.accounts set household_id = p_to, possible_duplicate_of = null
  where id = p_account;
$$;
