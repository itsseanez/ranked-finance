-- Rank depth (milestone 5C-2): how long a rank stays within reach, as rank_depth rows in
-- peer_benchmarks, plus the number of households behind a share. A rank_depth row is one step of
-- a rank's depth curve: value is the step (whole months, or years for the age curves), share the
-- share of the group meeting the rank at that depth, households the unweighted households behind
-- it. rank_share rows may now carry households too. The generated R__peer_benchmarks.sql, which
-- Flyway runs after this file, may still leave the column out of its inserts (null means a legacy
-- row, which counts as supported).
--
-- The check names are the ones V44 and V48 left (<table>_<column>_check, peer_benchmarks_row_kind).

alter table peer_benchmarks add column households int
  constraint peer_benchmarks_households_check check (households >= 0);

alter table peer_benchmarks drop constraint peer_benchmarks_metric_check;
alter table peer_benchmarks add constraint peer_benchmarks_metric_check
  check (metric in (
    'net_worth', 'income_after_tax', 'rank_share', 'rank_depth',
    'spending_mean', 'debt_holder_share', 'debt_holder_median', 'debt_total', 'debt_to_income',
    'payment_to_income', 'payment_over_40_share', 'saved_share', 'asset', 'home_ownership'));

-- Five kinds of row. The four from V48 are unchanged except that they carry no household count:
-- - rank share: the share of the group meeting a rank (households optional).
-- - rank depth: the share meeting a rank at one step (value) of its depth curve.
-- - percentile: cut points p1..p99 in value; only the asset rows name an item.
-- - share: a 0-1 share of the group; only the debt holder shares name an item.
-- - value: one value per item, the CE mean or the SCF median among holders.
alter table peer_benchmarks drop constraint peer_benchmarks_row_kind;
alter table peer_benchmarks add constraint peer_benchmarks_row_kind check (
  (metric = 'rank_share'
    and rank is not null and share is not null
    and percentile is null and value is null and item is null)
  or (metric = 'rank_depth'
    and rank is not null and value is not null and share is not null and households is not null
    and percentile is null and item is null)
  or (metric in ('net_worth', 'income_after_tax', 'debt_total', 'debt_to_income',
                 'payment_to_income', 'asset')
    and percentile is not null and value is not null
    and rank is null and share is null and households is null
    and (item is not null) = (metric = 'asset'))
  or (metric in ('debt_holder_share', 'home_ownership', 'payment_over_40_share', 'saved_share')
    and share is not null
    and percentile is null and value is null and rank is null and households is null
    and (item is not null) = (metric = 'debt_holder_share'))
  or (metric in ('spending_mean', 'debt_holder_median')
    and value is not null and item is not null
    and percentile is null and rank is null and share is null and households is null));

-- A depth step is its own row, so value keys the rank_depth rows. It is an expression that is null
-- for every other kind, so the other kinds stay unique exactly as before.
drop index peer_benchmarks_group;
create unique index peer_benchmarks_group on peer_benchmarks
  (metric, unit, age_band, household_type, item, percentile, rank,
   (case when metric = 'rank_depth' then value end)) nulls not distinct;
