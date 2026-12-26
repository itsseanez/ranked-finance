-- Savings depth: savings_depth rows in peer_benchmarks, for a household that qualifies for a lower
-- rank than its savings suggest (a Legend whose Gold slipped qualifies for Silver, with 6 years of
-- expenses saved). share is the fraction of the group that holds the rank (every lower rank met
-- too) and has saved at least value of its own expenses. item is the unit of value: months of cash
-- (Gold's measure) or years of investable savings (Diamond to Legend's). rank is null for
-- everyone in the group, whatever their rank. households is the survey households behind the share.
--
-- rank_depth (V49) is the same idea for a rank's own measure: share is the fraction holding the
-- rank with at least value saved, in months for Gold and years for Diamond to Legend.

alter table peer_benchmarks drop constraint peer_benchmarks_metric_check;
alter table peer_benchmarks add constraint peer_benchmarks_metric_check
  check (metric in (
    'net_worth', 'income_after_tax', 'rank_share', 'rank_depth', 'savings_depth',
    'spending_mean', 'debt_holder_share', 'debt_holder_median', 'debt_total', 'debt_to_income',
    'payment_to_income', 'payment_over_40_share', 'saved_share', 'asset', 'home_ownership'));

-- V48's items, plus the two units.
alter table peer_benchmarks drop constraint peer_benchmarks_item_check;
alter table peer_benchmarks add constraint peer_benchmarks_item_check check (item in (
    'groceries', 'eating_out', 'alcohol', 'rent', 'utilities', 'gas', 'car_upkeep',
    'getting_around', 'car_home_insurance', 'health_care', 'clothing', 'home_electronics',
    'entertainment', 'personal_care', 'childcare_education', 'pets', 'giving', 'lodging',
    'card', 'auto', 'student', 'mortgage', 'other',
    'cash', 'retirement', 'investments', 'home_equity',
    'months', 'years'));

-- V49's five kinds, unchanged, plus savings depth.
alter table peer_benchmarks drop constraint peer_benchmarks_row_kind;
alter table peer_benchmarks add constraint peer_benchmarks_row_kind check (
  (metric = 'rank_share'
    and rank is not null and share is not null
    and percentile is null and value is null and item is null)
  or (metric = 'rank_depth'
    and rank is not null and value is not null and share is not null and households is not null
    and percentile is null and item is null)
  or (metric = 'savings_depth'
    and item is not null and item in ('months', 'years')
    and value is not null and share is not null and households is not null
    and percentile is null)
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

-- Both depth kinds have one row per step, so value keys them; it stays null for every other kind.
drop index peer_benchmarks_group;
create unique index peer_benchmarks_group on peer_benchmarks
  (metric, unit, age_band, household_type, item, percentile, rank,
   (case when metric in ('rank_depth', 'savings_depth') then value end)) nulls not distinct;
