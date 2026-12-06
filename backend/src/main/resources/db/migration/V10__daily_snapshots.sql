-- true for history worked back from transactions; false for real rows (sync, hand-entered) and for
-- days the daily fill carried forward. A real write replaces a derived row on the same day.
alter table balance_snapshots add column derived boolean not null default false;
