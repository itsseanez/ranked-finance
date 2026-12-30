-- Peer stats (milestone 5C-2): item rows in peer_benchmarks, for the BLS Consumer Expenditure
-- Survey's spending means (source CE) and the SCF's debt, ratio, saved, and asset rows. An item is
-- a spending comparison group, a debt type, or an asset row; whole-household metrics have none.
-- 5C's rows (rank shares, net worth and income cut points) have no item, so they stay valid, and
-- the generated R__peer_benchmarks.sql, which Flyway runs after this file, may still leave the
-- column out of its inserts.
--
-- The check names are the ones Postgres gave V44's inline checks (<table>_<column>_check).

alter table peer_benchmarks drop constraint peer_benchmarks_source_check;
alter table peer_benchmarks add constraint peer_benchmarks_source_check
  check (source in ('SCF', 'SIPP', 'CPS', 'CE'));

alter table peer_editions drop constraint peer_editions_source_check;
alter table peer_editions add constraint peer_editions_source_check
  check (source in ('SCF', 'SIPP', 'CPS', 'CE'));

alter table peer_benchmarks drop constraint peer_benchmarks_metric_check;
alter table peer_benchmarks add constraint peer_benchmarks_metric_check
  check (metric in (
    'net_worth', 'income_after_tax', 'rank_share',
    'spending_mean', 'debt_holder_share', 'debt_holder_median', 'debt_total', 'debt_to_income',
    'payment_to_income', 'payment_over_40_share', 'saved_share', 'asset', 'home_ownership'));

-- Spending comparison groups (CE; pets and personal care are allowed for a later edition, though
-- the Interview survey doesn't cover them today), debt types, and asset rows (SCF).
alter table peer_benchmarks add column item text
  constraint peer_benchmarks_item_check check (item in (
    'groceries', 'eating_out', 'alcohol', 'rent', 'utilities', 'gas', 'car_upkeep',
    'getting_around', 'car_home_insurance', 'health_care', 'clothing', 'home_electronics',
    'entertainment', 'personal_care', 'childcare_education', 'pets', 'giving', 'lodging',
    'card', 'auto', 'student', 'mortgage', 'other',
    'cash', 'retirement', 'investments', 'home_equity'));

-- Four kinds of row:
-- - rank share: the share of the group meeting a rank.
-- - percentile: cut points p1..p99 in value (dollars, or percent for the two ratios); only the
--   asset rows name an item.
-- - share: a 0-1 share of the group; only the debt holder shares name an item (the debt type).
-- - value: one value per item, the CE mean or the SCF median among holders.
alter table peer_benchmarks drop constraint peer_benchmarks_row_kind;
alter table peer_benchmarks add constraint peer_benchmarks_row_kind check (
  (metric = 'rank_share'
    and rank is not null and share is not null
    and percentile is null and value is null and item is null)
  or (metric in ('net_worth', 'income_after_tax', 'debt_total', 'debt_to_income',
                 'payment_to_income', 'asset')
    and percentile is not null and value is not null
    and rank is null and share is null
    and (item is not null) = (metric = 'asset'))
  or (metric in ('debt_holder_share', 'home_ownership', 'payment_over_40_share', 'saved_share')
    and share is not null
    and percentile is null and value is null and rank is null
    and (item is not null) = (metric = 'debt_holder_share'))
  or (metric in ('spending_mean', 'debt_holder_median')
    and value is not null and item is not null
    and percentile is null and rank is null and share is null));

-- One row per group, metric, item, and percentile or rank. The lookups still read a whole group
-- at once (metric, unit, age_band, household_type), which the leading columns serve.
drop index peer_benchmarks_group;
create unique index peer_benchmarks_group on peer_benchmarks
  (metric, unit, age_band, household_type, item, percentile, rank) nulls not distinct;
