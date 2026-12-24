-- How you compare (milestone 5C, ADR 0032): survey benchmarks from tools/peer-data. These tables
-- belong to the install, like rank_definitions: no household_id, no row-level security policy. The
-- generated repeatable migration R__peer_benchmarks.sql fills them; Flyway runs it after the
-- versioned files and again whenever its contents change. The app only reads them.
--
-- No foreign keys to rank_definitions: that table is filled from ranks.json at startup, after
-- Flyway, so on an empty database the repeatable migration's rows would have nothing to point at.
-- The rank columns list the keys instead, and PeerRankBasisTest fails when they drift.

-- Percentile rows (net worth from SIPP, after-tax income from CPS): cut points p1..p99 per group,
-- in dollars of dollar_month. Rank share rows (SCF): the share of the group meeting each rank,
-- stacked; ratios, so no dollar_month.
create table peer_benchmarks (
  id bigserial primary key,
  source text not null check (source in ('SCF', 'SIPP', 'CPS')),
  survey_year int not null,
  dollar_month date,
  unit text not null check (unit in ('household', 'person')),
  age_band text not null
    check (age_band in ('under_35', '35_44', '45_54', '55_64', '65_74', '75_plus', 'all')),
  household_type text not null
    check (household_type in ('couple', 'single_male', 'single_female', 'single', 'all')),
  metric text not null check (metric in ('net_worth', 'income_after_tax', 'rank_share')),
  percentile smallint check (percentile between 1 and 99),
  rank text check (
    rank in ('bronze', 'silver', 'gold', 'platinum', 'diamond', 'master', 'grandmaster', 'legend')),
  value numeric(14, 2),
  share numeric(6, 5) check (share between 0 and 1),
  -- Unweighted households or persons in the group.
  sample_size int not null check (sample_size > 0),
  constraint peer_benchmarks_row_kind check (
    (metric = 'rank_share'
      and rank is not null and share is not null and percentile is null and value is null)
    or (metric <> 'rank_share'
      and percentile is not null and value is not null and rank is null and share is null))
);

-- One row per group, metric, and percentile or rank. The lookups read a whole group at once
-- (metric, unit, age_band, household_type), which this index's leading columns serve.
create unique index peer_benchmarks_group on peer_benchmarks
  (metric, unit, age_band, household_type, percentile, rank) nulls not distinct;

-- The rank thresholds the shares were computed with (ranks.json's params, as the pipeline read
-- them). Iron is here too, with no params, so the rank list matches rank_definitions.
create table peer_rank_basis (
  rank text primary key check (
    rank in ('iron', 'bronze', 'silver', 'gold', 'platinum', 'diamond', 'master', 'grandmaster',
             'legend')),
  params jsonb not null
);

-- One row per source, for the sources line and the data update notice. loaded_at moves only when
-- the repeatable migration brings a new survey year.
create table peer_editions (
  source text primary key check (source in ('SCF', 'SIPP', 'CPS')),
  survey_year int not null,
  dollar_month date,
  loaded_at timestamptz not null
);

-- V4's default privileges gave the app role read and write on every new table (and, in tests
-- only, TRUNCATE). These tables change only through migrations, so the app role may only read.
revoke all on peer_benchmarks, peer_rank_basis, peer_editions from ${app_role};
revoke all on sequence peer_benchmarks_id_seq from ${app_role};
grant select on peer_benchmarks, peer_rank_basis, peer_editions to ${app_role};
