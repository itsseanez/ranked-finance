-- A day can miss a rank only because something isn't known yet (a debt with no APR entered). The
-- buffer gives a holder that rank's grace days instead of its drop days, so each stored day keeps
-- which rank that was. Null on every other day.
alter table rank_days add column grace_rank text references rank_definitions (key);
