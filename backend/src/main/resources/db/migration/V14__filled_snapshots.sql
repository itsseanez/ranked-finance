-- true for days the daily fill carried forward from the last balance. A row is real (a sync, a
-- hand-entered balance, an estimate) when it is neither derived nor filled. A real write replaces a
-- filled or derived row on the same day; filled and derived rows never replace a real one.
-- Rows written by the fill before this column existed can't be told apart and stay real.
alter table balance_snapshots
  add column filled boolean not null default false,
  add check (not (derived and filled));

-- The newest real row per account ("updated on") and the capped count of real rows.
create index balance_snapshots_real on balance_snapshots (account_id, date desc)
  where not derived and not filled;
