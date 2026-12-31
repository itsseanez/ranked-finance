-- Income sources (M5b, Dec 30, 2026): what the household expects to be paid, entered or confirmed
-- by a person. The plan's dates use this steady pay instead of the average of past deposits; ranks
-- never read it. No grants are needed: V4's default privileges cover new tables.

create table income_sources (
  id                 uuid primary key,
  household_id       uuid not null references households (id) on delete cascade,
  name               text not null check (length(name) between 1 and 80),
  type               text not null check (type in
                       ('salary', 'hourly', 'tips', 'commission', 'per_diem', 'gig', 'other')),
  schedule           text not null check (schedule in
                       ('weekly', 'biweekly', 'semimonthly', 'monthly', 'irregular')),
  planned_amount     numeric(14, 2) not null check (planned_amount > 0),  -- one payday's pay
  range_low          numeric(14, 2) check (range_low is null or range_low >= 0),
  range_high         numeric(14, 2) check (range_high is null or range_high >= 0),
  extra_shift_amount numeric(14, 2) check (extra_shift_amount is null or extra_shift_amount > 0),
  account_id         uuid references accounts (id) on delete set null,
  earner_user_id     uuid references users (id) on delete set null,       -- display only
  match_merchant_key text,        -- the deposits this source stands for, as MerchantKey
  active             boolean not null default true,
  created_at         timestamptz not null default now(),
  check (range_low is null or range_high is null or range_low <= range_high)
);
-- The plan and the Ranks page read the active ones on every load.
create index income_sources_household
  on income_sources (household_id, active, created_at, id);
-- For "on delete set null", which otherwise reads the whole table.
create index income_sources_account on income_sources (account_id);
create index income_sources_earner on income_sources (earner_user_id);

-- A detected deposit pattern someone said isn't income to plan on, so it is never proposed again.
create table income_source_dismissals (
  household_id uuid not null references households (id) on delete cascade,
  match_key    text not null,     -- IncomeDetector's: "<account id>:<merchant key>"
  dismissed_at timestamptz not null default now(),
  primary key (household_id, match_key)
);

-- Row-level security, as for every household table (V37).
do $$
declare
  t text;
begin
  foreach t in array array['income_sources', 'income_source_dismissals']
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
