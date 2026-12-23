-- Households own the data (milestone 5H, ADR 0030): the last step. Every feature reads and writes
-- household tables by household_id, so the user_id columns V35 kept are dropped, with the user_id
-- keys and indexes (each has a household_id twin from V35 or V36) and V35's temporary trigger.
-- Accounts keep owner_user_id and connections keep linked_by_user_id; report_layouts stays per person.

-- 1. "I don't own my home" becomes the household's answer, as the rank reads it. A household
-- answers yes when its first admin (the earliest to join) had said so.
alter table households add column owns_no_home boolean not null default false;
update households h set owns_no_home = true
where (
  select u.owns_no_home
  from household_members m
  join users u on u.id = m.user_id
  where m.household_id = h.id and m.role = 'admin'
  order by m.joined_at, u.id
  limit 1);

-- The household holds the time zone and home currency (V34 copied them), and now this answer.
alter table users drop column owns_no_home;
alter table users drop column time_zone;
alter table users drop column home_currency;

-- 2. V35's temporary trigger filled household_id for code that still wrote by user. Nothing does.
drop trigger fill_household_id on connections;
drop trigger fill_household_id on accounts;
drop trigger fill_household_id on deleted_provider_accounts;
drop trigger fill_household_id on transactions;
drop trigger fill_household_id on balance_snapshots;
drop trigger fill_household_id on monthly_totals;
drop trigger fill_household_id on transfer_suggestions;
drop trigger fill_household_id on category_rules;
drop trigger fill_household_id on plan_settings;
drop trigger fill_household_id on plan_goals;
drop trigger fill_household_id on plan_loan_routes;
drop trigger fill_household_id on rank_days;
drop trigger fill_household_id on rank_state;
drop trigger fill_household_id on rank_history;
drop trigger fill_household_id on saved_reports;
drop trigger fill_household_id on sync_jobs;
drop trigger fill_household_id on merchant_logos;
drop function fill_household_id_from_user();

-- 3. counted_accounts is "select *", so it is dropped and recreated around the change (see V12).
-- security_invoker keeps reads through it under the app role's row-level security (V35).
drop view counted_accounts;

-- Dropping a column also drops every index and constraint that uses it: the user_id indexes
-- (accounts_user, transactions_user_date, ...), the unique keys V35 kept "until V40"
-- (monthly_totals_user_month_category_key, rank_state_user_id_key, plan_settings_user_id_key,
-- rank_days_user_date_key, plan_loan_routes_user_account_key, transactions' and merchant_logos'
-- user unique keys, saved_reports_user_name, accounts_one_primary_residence), and the foreign keys
-- to users. Each has a household_id twin. Fewer indexes on transactions also makes a category
-- update cheaper: an update that can't stay on the same page writes every index again.
alter table accounts drop column user_id;
alter table deleted_provider_accounts drop column user_id;
alter table transactions drop column user_id;
alter table balance_snapshots drop column user_id;
alter table monthly_totals drop column user_id;
alter table transfer_suggestions drop column user_id;
alter table category_rules drop column user_id;
alter table plan_settings drop column user_id;
alter table plan_goals drop column user_id;
alter table plan_loan_routes drop column user_id;
alter table rank_days drop column user_id;
alter table rank_state drop column user_id;
alter table rank_history drop column user_id;
alter table saved_reports drop column user_id;
alter table sync_jobs drop column user_id;
alter table merchant_logos drop column user_id;

create view counted_accounts with (security_invoker = true) as
  select * from accounts where possible_duplicate_of is null;
