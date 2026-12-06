-- The account facts the rank rules read: what kind of debt it is, whether a card is paid in full
-- each month, which cash accounts are the emergency fund, and what the owner contributes each
-- month. counted_accounts is "select *", so it is dropped and recreated around the change (V12).
drop view counted_accounts;

alter table accounts
    add column debt_type text check (debt_type in ('card', 'mortgage', 'auto', 'student', 'other')),
    add column pays_in_full boolean not null default false,
    add column emergency_fund boolean not null default false,
    add column monthly_contribution numeric(14, 2) check (monthly_contribution >= 0);

alter table accounts
    add constraint accounts_debt_type_is_debt check (debt_type is null or kind = 'debt'),
    add constraint accounts_pays_in_full_is_card check (not pays_in_full or coalesce(debt_type, '') = 'card'),
    add constraint accounts_emergency_fund_is_cash check (not emergency_fund or kind = 'cash'),
    add constraint accounts_contribution_is_investing
        check (monthly_contribution is null or kind in ('investment', 'retirement', 'hsa'));

-- backfill:start
-- The same mapping as DebtType.fromProvider, on the stored raw_type / raw_subtype strings.
update accounts
set debt_type = case
    when raw_type = 'credit' then 'card'
    when raw_subtype in ('mortgage', 'home equity') then 'mortgage'
    when raw_subtype = 'auto' then 'auto'
    when raw_subtype = 'student' then 'student'
    else 'other'
end
where kind = 'debt' and debt_type is null;

-- A loan some property points at is that home's mortgage, whatever the bank called it.
update accounts
set debt_type = 'mortgage'
where kind = 'debt'
  and id in (select linked_loan_id from accounts where linked_loan_id is not null);
-- backfill:end

-- Added last, so the backfill above has run on every existing debt first.
alter table accounts
    add constraint accounts_debt_has_type check (kind <> 'debt' or debt_type is not null);

create view counted_accounts as select * from accounts where possible_duplicate_of is null;
