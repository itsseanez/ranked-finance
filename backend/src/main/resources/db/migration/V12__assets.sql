-- Homes (valued by address or by hand), cars, and other assets.
-- V5's kind check was unnamed, so Postgres named it accounts_kind_check.
alter table accounts drop constraint accounts_kind_check;
alter table accounts add constraint accounts_kind_check
  check (kind in ('cash','investment','retirement','hsa','crypto','debt','property','other_asset'));

-- counted_accounts is "select *", which Postgres expands to a fixed column list when the view is
-- created, so it is dropped and recreated after the columns are added (and again after any later
-- change to accounts).
drop view counted_accounts;

alter table accounts
  add column address text,
  add column valuation_source text check (valuation_source in ('estimate','manual')),
  add column value_low numeric(14,2),
  add column value_high numeric(14,2),
  add column valued_on date,
  add column linked_loan_id uuid references accounts(id) on delete set null,
  add check (address is null or kind = 'property');

create view counted_accounts as select * from accounts where possible_duplicate_of is null;

-- The refresh looks up estimated homes by age.
create index accounts_stale_estimates on accounts (user_id, valued_on) where valuation_source = 'estimate';
