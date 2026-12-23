-- Households own the data (milestone 5H). Every household table gets household_id, filled from each
-- row's person through their household (V34 gave every user exactly one, as their current one).
-- user_id stays, nullable, until the features move to household_id one by one; V40 drops it, the
-- user_id indexes and keys kept below, and the temporary trigger at the end.

-- counted_accounts is "select *", so it is dropped and recreated around the change (see V12).
drop view counted_accounts;

-- Connections record who linked them; the household owns them.
alter table connections rename column user_id to linked_by_user_id;
alter table connections rename constraint connections_user_id_fkey to connections_linked_by_user_id_fkey;
alter index connections_user rename to connections_linked_by;

alter table connections add column household_id uuid references households (id);
update connections r set household_id = u.current_household_id
from users u where u.id = r.linked_by_user_id;
alter table connections alter column household_id set not null;

alter table accounts add column household_id uuid references households (id);
update accounts r set household_id = u.current_household_id from users u where u.id = r.user_id;
alter table accounts alter column household_id set not null;

alter table deleted_provider_accounts add column household_id uuid references households (id);
update deleted_provider_accounts r set household_id = u.current_household_id
from users u where u.id = r.user_id;
alter table deleted_provider_accounts alter column household_id set not null;

alter table transactions add column household_id uuid references households (id);
update transactions r set household_id = u.current_household_id from users u where u.id = r.user_id;
alter table transactions alter column household_id set not null;

alter table balance_snapshots add column household_id uuid references households (id);
update balance_snapshots r set household_id = u.current_household_id
from users u where u.id = r.user_id;
alter table balance_snapshots alter column household_id set not null;

alter table monthly_totals add column household_id uuid references households (id);
update monthly_totals r set household_id = u.current_household_id
from users u where u.id = r.user_id;
alter table monthly_totals alter column household_id set not null;

alter table transfer_suggestions add column household_id uuid references households (id);
update transfer_suggestions r set household_id = u.current_household_id
from users u where u.id = r.user_id;
alter table transfer_suggestions alter column household_id set not null;

-- Starter rules (user_id null) belong to the install and stay without a household.
alter table category_rules add column household_id uuid references households (id);
update category_rules r set household_id = u.current_household_id
from users u where u.id = r.user_id;

alter table plan_settings add column household_id uuid references households (id);
update plan_settings r set household_id = u.current_household_id
from users u where u.id = r.user_id;
alter table plan_settings alter column household_id set not null;

alter table plan_goals add column household_id uuid references households (id);
update plan_goals r set household_id = u.current_household_id from users u where u.id = r.user_id;
alter table plan_goals alter column household_id set not null;

alter table plan_loan_routes add column household_id uuid references households (id);
update plan_loan_routes r set household_id = u.current_household_id
from users u where u.id = r.user_id;
alter table plan_loan_routes alter column household_id set not null;

alter table rank_days add column household_id uuid references households (id);
update rank_days r set household_id = u.current_household_id from users u where u.id = r.user_id;
alter table rank_days alter column household_id set not null;

alter table rank_state add column household_id uuid references households (id);
update rank_state r set household_id = u.current_household_id from users u where u.id = r.user_id;
alter table rank_state alter column household_id set not null;

alter table rank_history add column household_id uuid references households (id);
update rank_history r set household_id = u.current_household_id
from users u where u.id = r.user_id;
alter table rank_history alter column household_id set not null;

alter table saved_reports add column household_id uuid references households (id);
update saved_reports r set household_id = u.current_household_id
from users u where u.id = r.user_id;
alter table saved_reports alter column household_id set not null;

alter table sync_jobs add column household_id uuid references households (id);
update sync_jobs r set household_id = u.current_household_id from users u where u.id = r.user_id;
alter table sync_jobs alter column household_id set not null;

alter table merchant_logos add column household_id uuid references households (id);
update merchant_logos r set household_id = u.current_household_id
from users u where u.id = r.user_id;
alter table merchant_logos alter column household_id set not null;

-- Accounts have an owner (who may keep them private) and a visibility. Every existing account is
-- its user's and shared.
alter table accounts
  add column owner_user_id uuid references users (id),
  add column visibility text not null default 'shared' check (visibility in ('shared', 'private'));
update accounts set owner_user_id = user_id;
alter table accounts alter column owner_user_id set not null;
create index accounts_owner on accounts (owner_user_id);

-- Primary keys move to household_id. A primary key column can't be null, so user_id leaves each
-- key; a plain unique constraint on the old columns stays until V40, so the existing
-- "on conflict (user_id, ...)" statements still find their key.
alter table monthly_totals drop constraint monthly_totals_pkey,
  add primary key (household_id, month, category_id),
  add constraint monthly_totals_user_month_category_key unique (user_id, month, category_id);
alter table rank_state drop constraint rank_state_pkey,
  add primary key (household_id),
  add constraint rank_state_user_id_key unique (user_id);
alter table plan_settings drop constraint plan_settings_pkey,
  add primary key (household_id),
  add constraint plan_settings_user_id_key unique (user_id);
alter table rank_days drop constraint rank_days_pkey,
  add primary key (household_id, date),
  add constraint rank_days_user_date_key unique (user_id, date);
alter table plan_loan_routes drop constraint plan_loan_routes_pkey,
  add primary key (household_id, account_id),
  add constraint plan_loan_routes_user_account_key unique (user_id, account_id);

-- Unique keys get a household twin beside the user one (kept until V40).
alter table category_rules
  add constraint category_rules_household_pattern_key unique (household_id, pattern);
alter table merchant_logos
  add constraint merchant_logos_household_merchant_key_key unique (household_id, merchant_key);
alter table transactions
  add constraint transactions_household_provider_transaction_id_key
  unique (household_id, provider_transaction_id);
create unique index saved_reports_household_name on saved_reports (household_id, lower(name));
create unique index accounts_household_one_primary_residence on accounts (household_id)
  where primary_residence;

-- user_id becomes optional: rows written by household code carry household_id only.
alter table accounts alter column user_id drop not null;
alter table deleted_provider_accounts alter column user_id drop not null;
alter table transactions alter column user_id drop not null;
alter table balance_snapshots alter column user_id drop not null;
alter table monthly_totals alter column user_id drop not null;
alter table transfer_suggestions alter column user_id drop not null;
alter table plan_settings alter column user_id drop not null;
alter table plan_goals alter column user_id drop not null;
alter table plan_loan_routes alter column user_id drop not null;
alter table rank_days alter column user_id drop not null;
alter table rank_state alter column user_id drop not null;
alter table rank_history alter column user_id drop not null;
alter table saved_reports alter column user_id drop not null;
alter table sync_jobs alter column user_id drop not null;
alter table merchant_logos alter column user_id drop not null;

-- Every index that leads with user_id gets a twin that leads with household_id.
create index accounts_household on accounts (household_id);
create index accounts_household_stale_estimates on accounts (household_id, valued_on)
  where valuation_source = 'estimate';
create index balance_snapshots_household_date on balance_snapshots (household_id, date);
create index category_rules_household on category_rules (household_id);
create index connections_household on connections (household_id);
create index deleted_provider_accounts_household on deleted_provider_accounts (household_id);
create index plan_goals_household_gap on plan_goals (household_id, after_rank, position);
create index rank_history_household_date on rank_history (household_id, date desc);
create index transactions_household_category_date
  on transactions (household_id, category_id, date desc);
create index transactions_household_date on transactions (household_id, date desc);
create index transactions_household_merchant_key on transactions (household_id, merchant_key);
create index transfer_suggestions_household_state on transfer_suggestions (household_id, state);

-- TEMPORARY (V40 drops it): code that still writes by user doesn't set household_id yet, so this
-- trigger fills it from the person's current household (for connections, the person who linked
-- it), and fills accounts.owner_user_id from user_id. Starter category rules (no user) stay
-- without a household. Postgres compiles a trigger function once per table, so each branch only
-- touches columns that table has.
create function fill_household_id_from_user() returns trigger
language plpgsql as $$
begin
  if new.household_id is null then
    if tg_table_name = 'connections' then
      select current_household_id into new.household_id from users where id = new.linked_by_user_id;
    elsif new.user_id is not null then
      select current_household_id into new.household_id from users where id = new.user_id;
    end if;
  end if;
  -- Nested, not "and": the whole condition is one SQL expression, so it would read owner_user_id
  -- on every table.
  if tg_table_name = 'accounts' then
    if new.owner_user_id is null then
      new.owner_user_id := new.user_id;
    end if;
  end if;
  return new;
end;
$$;

create trigger fill_household_id before insert on connections
  for each row execute function fill_household_id_from_user();
create trigger fill_household_id before insert on accounts
  for each row execute function fill_household_id_from_user();
create trigger fill_household_id before insert on deleted_provider_accounts
  for each row execute function fill_household_id_from_user();
create trigger fill_household_id before insert on transactions
  for each row execute function fill_household_id_from_user();
create trigger fill_household_id before insert on balance_snapshots
  for each row execute function fill_household_id_from_user();
create trigger fill_household_id before insert on monthly_totals
  for each row execute function fill_household_id_from_user();
create trigger fill_household_id before insert on transfer_suggestions
  for each row execute function fill_household_id_from_user();
create trigger fill_household_id before insert on category_rules
  for each row execute function fill_household_id_from_user();
create trigger fill_household_id before insert on plan_settings
  for each row execute function fill_household_id_from_user();
create trigger fill_household_id before insert on plan_goals
  for each row execute function fill_household_id_from_user();
create trigger fill_household_id before insert on plan_loan_routes
  for each row execute function fill_household_id_from_user();
create trigger fill_household_id before insert on rank_days
  for each row execute function fill_household_id_from_user();
create trigger fill_household_id before insert on rank_state
  for each row execute function fill_household_id_from_user();
create trigger fill_household_id before insert on rank_history
  for each row execute function fill_household_id_from_user();
create trigger fill_household_id before insert on saved_reports
  for each row execute function fill_household_id_from_user();
create trigger fill_household_id before insert on sync_jobs
  for each row execute function fill_household_id_from_user();
create trigger fill_household_id before insert on merchant_logos
  for each row execute function fill_household_id_from_user();

-- A plain view runs with its owner's rights, and the owner (the migration role) bypasses
-- row-level security; security_invoker makes reads through it run as the app's role instead.
create view counted_accounts with (security_invoker = true) as
  select * from accounts where possible_duplicate_of is null;
