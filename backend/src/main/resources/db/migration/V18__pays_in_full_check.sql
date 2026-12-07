-- V16's check let pays_in_full through on an account with no debt type (a cash account): with a
-- null debt_type, "debt_type = 'card'" is null rather than false, and a check passes on null.
-- coalesce turns the null into '' so the comparison is false. V16 has already run, so the fix is
-- a new file. Only a constraint changes, so counted_accounts does not need to be recreated.

-- Clear the switch on any row the old check let through, or the new check could not be added.
update accounts set pays_in_full = false where pays_in_full and debt_type is distinct from 'card';

alter table accounts
    drop constraint accounts_pays_in_full_is_card,
    add constraint accounts_pays_in_full_is_card
        check (not pays_in_full or coalesce(debt_type, '') = 'card');
