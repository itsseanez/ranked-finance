-- Who added an account (Dec 23, 2026), kept apart from its owner: ownership passes to an admin
-- when the owner leaves or is removed, but Account detail still says who added it ("Added by Sam",
-- or "Added by a former member"). Set once when the row is inserted (the person who entered it, or
-- the person who linked the bank) and never changed: not by a handover, a merge (the surviving
-- account keeps its own), or a move to another household.
--
-- Nothing was recorded before this, so existing accounts take their owner.

-- counted_accounts is "select *", so it is dropped and recreated around the change (see V12, V40).
-- security_invoker keeps reads through it under the app role's row-level security (V37).
drop view counted_accounts;

alter table accounts add column added_by_user_id uuid references users (id);
update accounts set added_by_user_id = owner_user_id;
alter table accounts alter column added_by_user_id set not null;

create view counted_accounts with (security_invoker = true) as
  select * from accounts where possible_duplicate_of is null;
