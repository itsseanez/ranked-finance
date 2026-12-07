-- V19's grace_rank marked a day that missed a rank only for a missing APR. The rule changed before
-- release: a rank is lost early only on a day with known high-interest debt, and every other day
-- below a rank uses its ordinary drop days. So the column now holds the rank such a day loses on
-- the fast count (Silver, at once), and null on every other day. The old marks meant something
-- else, so they are cleared.
alter table rank_days rename column grace_rank to fast_drop_rank;
update rank_days set fast_drop_rank = null where fast_drop_rank is not null;
