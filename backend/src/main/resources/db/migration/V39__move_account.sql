-- Moving an account to another household (milestone 5H). Row-level security lets the app's role
-- see and write only the current household's rows, and a move changes rows from one household to
-- another, so it runs as a definer function (it runs as its owner, the migration role, which
-- row-level security doesn't apply to; see V36). Each function pins search_path (public, then
-- pg_temp last, so a temporary table can't stand in for a real one), names its tables with their
-- schema, and may be run by the app's role only.
--
-- These functions check nothing themselves: AccountMove first checks that the account is the
-- caller's own, in their current household, and that they belong to the target household. A target
-- household that doesn't exist fails the foreign key.

-- Moves the account and everything stored under it: its transactions, balance snapshots, and the
-- transfer suggestions whose two sides are both on it.
--   * A suggestion with a side left behind is dropped: it would pair rows in two households.
--   * A matched transfer split by the move keeps its transfer category on both sides (so neither
--     becomes spending or income); only the link between the two rows goes, as when an account is
--     deleted (transactions.transfer_pair_id is "on delete set null").
--   * A "same as ...?" question that names an account in the other household is cleared, both the
--     moved account's own and any that name it: neither household can see the other's account to
--     answer it, and each account now counts once in its own household.
create function move_account(p_account uuid, p_to uuid)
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

  update public.transactions set household_id = p_to where account_id = p_account;

  update public.balance_snapshots set household_id = p_to where account_id = p_account;

  update public.accounts set possible_duplicate_of = null where possible_duplicate_of = p_account;

  update public.accounts set household_id = p_to, possible_duplicate_of = null
  where id = p_account;
$$;

-- The household of the connection an account syncs through. A moved account's connection stays in
-- the household it was linked in, so a delete of the account locks the connection and records its
-- tombstone there (as a sync of that connection does), even from the account's new household.
create function account_connection_household(p_account uuid)
returns uuid
language sql stable security definer
set search_path = public, pg_temp
as $$
  select c.household_id from public.accounts a
  join public.connections c on c.id = a.connection_id
  where a.id = p_account
$$;

-- The households holding a connection's accounts: its own, plus any its accounts were moved to.
-- A sync writes each account's balances and transactions in the account's household.
create function connection_account_households(p_connection uuid)
returns setof uuid
language sql stable security definer
set search_path = public, pg_temp
as $$
  select distinct a.household_id from public.accounts a where a.connection_id = p_connection
$$;

-- Functions are executable by everyone unless revoked.
revoke all on function move_account(uuid, uuid) from public;
revoke all on function account_connection_household(uuid) from public;
revoke all on function connection_account_households(uuid) from public;
grant execute on function move_account(uuid, uuid) to ${app_role};
grant execute on function account_connection_household(uuid) to ${app_role};
grant execute on function connection_account_households(uuid) to ${app_role};
