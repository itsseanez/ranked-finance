-- Row-level security (milestone 5H, ADR 0030): the database's own check that the app reads and
-- writes only the current household's rows, behind every query's "where household_id = ?". The app
-- puts the household on each connection it borrows as the setting app.household_id
-- (HouseholdDataSource); with no setting, nothing is visible and nothing can be written.
--
-- Policies apply to the app's role because it doesn't own the tables (ADR 0015). The owner, which
-- runs migrations, bypasses them on purpose (no FORCE), so backfills see every row. Foreign key
-- checks and cascades also run as the owner. households, household_members, users, the passkey
-- tables, report_layouts, and the install tables (categories, rank_definitions) get no policy:
-- sign-in and the household filter read them before any household is set.
--
-- current_setting(..., true) returns null instead of failing when the setting was never made, and
-- '' after a reset; nullif turns both into null, which matches no row. The expression is the same
-- for every row of a query, so Postgres compares it against the household_id indexes.
do $$
declare
  t text;
begin
  foreach t in array array[
    'connections', 'accounts', 'deleted_provider_accounts', 'transactions', 'balance_snapshots',
    'monthly_totals', 'transfer_suggestions', 'category_rules', 'plan_settings', 'plan_goals',
    'plan_loan_routes', 'rank_days', 'rank_state', 'rank_history', 'saved_reports', 'sync_jobs',
    'merchant_logos']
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

-- Starter category rules (no household) belong to the install: every household reads them, and
-- the app never writes one through the table (a select-only policy; the policies on a table are
-- or-ed, so household_only still decides every write).
create policy starter_rules_readable on category_rules for select using (household_id is null);

-- StarterData replaces the starter rules from starter-rules.json at every startup. It does so
-- through this definer function (it runs as the owner, see V36), which can only swap the whole
-- starter set for the given one: [{"pattern": ..., "category": <category key>, "priority": n}].
create function replace_starter_rules(p_rules jsonb)
returns void
language sql volatile security definer
set search_path = public, pg_temp
as $$
  delete from public.category_rules where household_id is null;
  insert into public.category_rules (id, household_id, pattern, match, category_id, priority)
  select gen_random_uuid(), null, r ->> 'pattern', 'contains', c.id,
         coalesce((r ->> 'priority')::int, 0)
  from jsonb_array_elements(p_rules) r
  join public.categories c on c.key = r ->> 'category';
$$;

revoke all on function replace_starter_rules(jsonb) from public;
grant execute on function replace_starter_rules(jsonb) to ${app_role};
