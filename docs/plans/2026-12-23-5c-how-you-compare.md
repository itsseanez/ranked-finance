# How You Compare (5C) Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Turn the Ranks page into one comparison screen that shows how rare the household's rank and position are among similar U.S. households, using survey data processed offline, and close the rank loophole.

**Architecture:** An offline Python pipeline (`tools/peer-data/`) reads SCF, SIPP, and CPS public CSVs and writes a repeatable Flyway migration that fills `peer_benchmarks`. A new `peers` backend package resolves the household's group (from the reference person's About you) and looks up shares and percentiles, served at `GET /api/v1/peers`. The rank loophole fix is a change to the pure `RankBuffer`, plus the data and wiring it needs.

**Tech Stack:** Java 25, Spring Boot 4, `JdbcClient`, Flyway, PostgreSQL 19, Testcontainers; React 19, TanStack Query, Tailwind v4, Vitest; Python 3.13, uv, pandas, pytest, ruff.

**Spec:** `docs/superpowers/specs/2026-12-22-how-you-compare-design.md` (approved Dec 23, 2026). Read it before any task. The spec's "Decisions" sections are the source of truth for values. This plan decides files, names, and tests.

## Global Constraints

- Branch `feature/how-you-compare` (from `main` after the spec/plan PR merges). One PR per task or a stacked series; PR titles are Conventional Commits.
- Migrations: **V43** (Task 1), **V44** (Task 6), **V45** (Task 8), and the repeatable `R__peer_benchmarks.sql` (written by the pipeline in Tasks 6–7). No other task adds a migration. Never edit V1–V42.
- Every CLAUDE.md rule: money `BigDecimal` / `numeric(14,2)` / decimal strings in JSON (ADR 0017); queries household-scoped and parameterized; RLS stays on; API additive under `/api/v1/`; errors as Problem Details via `ErrorCode`; `ModularityTest` passes; feature folders never import each other (shared code in `components/` or `lib/`); UI text in each feature's `text.ts`; keyboard-usable, visible focus, WCAG AA, color never the only signal; money and dates via `Intl`.
- Regenerate `frontend/src/lib/api-schema.d.ts` with `npm run gen:api` against a throwaway backend on :8081 after any API change. Never hand-edit it.
- Survey data: read Census and Fed files directly, **never IPUMS**. Raw files live in `tools/peer-data/raw/` (git-ignored) and are never committed. Only derived tables are committed.
- Never combine two surveys into one figure; never multiply percentages. Every number names its survey and group.
- About you values (birth year, sex, living situation) are returned only to their owner. Other people get the group name only.
- Formatting: Spotless (Java), Prettier (frontend), ruff format (Python). Oxlint and `ruff check` are for quality only.
- No attribution lines in commits or PR bodies (CLAUDE.local.md).

## Review Focus

1. **Reference person with no About you, or partly filled** (birth year missing, sex "prefer not to say," no living situation): the page must still show a named group, never an error or a blank card. Tested in Task 9 (`groupWithoutBirthYearIsAllHouseholds`, `missingLivingSituationUsesAgeBandAll`).
2. **Negative net worth, or income/net worth beyond the top or bottom cut point:** the lookup must return 0 or 99 and the text must read "lower than about 99%" / "higher than about 99%," never crash or show 100%. Tested in Task 9 (`belowFirstCutIsZero`, `negativeNetWorthLooksUp`) and Task 10 (`standingCaps`).
3. **Reference person leaves, is removed, or is demoted to guest:** the household must fall back to the longest-standing admin, never point at a non-member. Tested in Task 8 (`leavingClearsReferencePerson`, `demotionToGuestClearsReferencePerson`, `referencePersonMustBeAMember`).
4. **A household with under 3 complete months of history, or a gap month with no income:** no income card under 3 months, and a missing month inside the window counts as zero, not skipped. Tested in Task 9 (`incomeNeedsThreeCompleteMonths`, `gapMonthCountsAsZero`).
5. **Existing households on the first evaluation after deploy:** stored days are judged with the new pause rule, but a rank first reached inside the window gets its full grace. Tested in Task 2 (`firstEvaluationAfterDeployUsesStoredDays`, `rankFirstReachedYesterdayHasFullGrace`).

---

### Task 1: Pause countdowns instead of resetting them (pure rule)

**Files:**
- Create: `backend/src/main/resources/db/migration/V43__rank_clear_days.sql`
- Modify: `backend/src/main/resources/ranks/ranks.json` (add `"clearDays": 14` to every rank)
- Modify: `backend/src/main/java/com/rankedfinance/ranks/RankDefinitions.java` (upsert and read `clear_days`)
- Modify: `backend/src/main/java/com/rankedfinance/ranks/RankRules.java` (`Definition` gains `int clearDays`; validated ≥ 1)
- Modify: `backend/src/main/java/com/rankedfinance/ranks/RankBuffer.java`
- Test: `backend/src/test/java/com/rankedfinance/ranks/RankBufferTest.java`, `RankBufferInvariantsTest.java`, `TestDays.java` (helpers)

**Interfaces:**
- Produces:
  - `RankRules.clearDays(Rank) -> int`, `RankRules.lookbackDays() -> int` (= `longestGrace() * max clearDays`, so 420 with today's data)
  - `RankBuffer.countdown(Rank rank, List<Day> days, RankRules rules, int countable) -> int`
  - `RankBuffer.next(Optional<Rank> held, List<Day> days, RankRules rules, Map<Rank,Integer> countable) -> Optional<Rank>`
  - `RankBuffer.atRisk(Optional<Rank> held, List<Day> days, RankRules rules, Map<Rank,Integer> countable) -> Optional<AtRisk>`
  - `record RankBuffer.Paused(Rank rank, Rank causeRank, int daysLeft, int clearIn)`; `RankBuffer.paused(held, days, rules, countable) -> Optional<Paused>`
  - `RankBuffer.countable(List<LocalDate> datesNewestFirst, Map<Rank,LocalDate> firstHeld) -> Map<Rank,Integer>`: for each rank in `firstHeld`, the number of dates on or after its date. A rank absent from the map counts 0.

- [ ] **Step 1: Migration and data.** `V43`: `alter table rank_definitions add column clear_days int not null default 14 check (clear_days >= 1);`. Add `"clearDays": 14` to each rank in `ranks.json`. Read and upsert it in `RankDefinitions`. Expose `clearDays` and `lookbackDays` in `RankRules`, failing loudly if it's missing or below 1, like `graceDays`.

- [ ] **Step 2: Write the failing tests** in `RankBufferTest` (the days lists are newest first; `countable` is everything unless a test says otherwise):
  - `metDayPausesCountdown`: 13 failing days, 1 met, 1 failing (newest) → `countdown(GOLD…) == 14`, and `next` from held Gold returns Silver.
  - `clearAfterExactlyClearDaysMet`: 13 failing, 14 met, 1 failing → `countdown == 1`; with 13 met → `14`.
  - `metTodayKeepsRankEvenWithSpentCountdown`: held Gold, today met, older days give a count ≥ 14 → `next` keeps Gold; with one more failing day on top → loses Gold.
  - `legendThirtyGraceFourteenClear`: Legend rule failing 29 days, met 5, failing 1 → lost (count 30). The same with met 14 in between → kept (count 1).
  - `unverifiedCountsAsFailing`: the same as `metDayPausesCountdown` using `UNVERIFIED`.
  - `countableLimitsCountdown`: 20 failing days, but `countable = 3` for Gold → `countdown == 3`. This is the "first time reaching a rank" case: full grace.
  - `pausedReportsBothNumbers`: held Gold, today met, a paused count of 12 after a 5-day met run → `Paused(GOLD, GOLD, daysLeft=2, clearIn=9)`. No `Paused` when `atRisk` is present or the count is 0.
  - `countableCountsDatesOnOrAfterFirstHeld`: dates `[d5…d1]`, `firstHeld {GOLD: d3}` → `{GOLD: 3}`. A rank not in the map → absent (treated as 0).
  - Keep every existing test; update their calls to pass `countable` = all days for held ranks.

- [ ] **Step 3: Run them and make sure they fail.** Run `cd backend && ./mvnw test -Dtest=RankBufferTest`. Expect compile errors or failures.

- [ ] **Step 4: Implement.** The countdown (the rest follows from the signatures):

```java
// newest first; stop at a run of clearDays met days or at the countable limit
int count = 0, i = 0, limit = Math.min(days.size(), countable);
while (i < limit) {
    if (!days.get(i).met(rank)) { count++; i++; continue; }
    int run = 0;
    while (i < limit && days.get(i).met(rank)) { run++; i++; }
    if (run >= rules.clearDays(rank)) break;
}
return count;
```

  `next`: a held rank is lost only when **today is not met** and `countdown >= graceDays`. The climb is unchanged. `atRisk`: only for rules not met today (as now, using the new countdown). `paused`: rules ≤ held that are met today with count > 0. Take the fewest days left; on a tie, the lowest rank. `clearIn` = `clearDays` minus the current met run.

- [ ] **Step 5: Run `RankBufferTest` and `RankBufferInvariantsTest` and make sure they pass.** Update invariants that assumed a reset. Each change gets a comment pointing to the spec.

- [ ] **Step 6: Commit** `feat(ranks): pause a rank countdown instead of resetting it`.

### Task 2: Wire the pause rule into the daily evaluation and the Ranks API

**Files:**
- Modify: `ranks/RankRepository.java` (add `lastDates`, `firstHeld`), `ranks/RankDaily.java`, `ranks/RankService.java`, `ranks/RanksResponse.java` (add `paused`), plus a view record `ranks/PausedView.java`
- Test: `backend/src/test/java/com/rankedfinance/ranks/RankRepositoryTest.java` (`@JdbcTest`), `RankDailyTest.java`, `RankServiceTest.java` (or the existing service test)

**Interfaces:**
- Consumes: Task 1's `RankBuffer` and `RankRules` methods.
- Produces:
  - `RankRepository.lastDates(UUID householdId, int limit) -> List<LocalDate>`: the same filter and order as `lastDays`.
  - `RankRepository.firstHeld(UUID householdId) -> Map<Rank, LocalDate>`: for each rank, the earliest `rank_history` date (kind `started` or `earned`) whose rank is at or above it in `rank_definitions.position`.
  - `RanksResponse.paused`: `PausedView(String rank, String causeRank, int daysLeft, int clearIn)` or null.

- [ ] **Step 1: Write the failing tests.**
  - `@JdbcTest firstHeldUsesHighestRankEverReached`: history started Bronze (d1), earned Gold (d5), dropped to Silver (d9), earned Gold (d12) → `{IRON: d1, BRONZE: d1, SILVER: d5, GOLD: d5}`.
  - `lastDatesMatchesLastDays`: skipped days are left out, newest first, and the dates line up index-for-index with `lastDays`.
  - `RankDailyTest firstEvaluationAfterDeployUsesStoredDays`: a household held Gold since d0; stored days show Gold failing 13, met 1, failing (today) → after the run, rank Silver plus a `dropped` history row.
  - `rankFirstReachedYesterdayHasFullGrace`: Gold's rule failed for 60 stored days before Gold was first earned yesterday. Today it fails → Gold is kept, at risk with 13 days left.
  - `replayEarnsAndPausesWithinOneRun`: in a `replay` over 40 days, Gold is first earned on day 20 and fails on days 21–25 → `firstHeld` is updated in memory during the loop, so the countdown counts 5, not 25.
  - Service: `ranksResponseShowsPaused`: the paused case from Task 1 → `paused` has `daysLeft` and `clearIn`.

- [ ] **Step 2: Run them and make sure they fail.** Run `./mvnw test -Dtest='RankRepositoryTest,RankDailyTest,RankService*'`.

- [ ] **Step 3: Implement.** `RankDaily.advance` reads `rules.lookbackDays()` worth of days and dates, loads `firstHeld` once, computes `RankBuffer.countable` on each loop sublist, and adds every rank ≤ the newly held rank that's missing from `firstHeld` (at that loop date) whenever the held rank rises. `RankService` uses `lookbackDays()`, `firstHeld`, and `countable` for `atRisk` and `paused`. Keep RankDaily's existing comment style explaining why.

- [ ] **Step 4: Run them and make sure they pass,** then the whole backend suite: `./mvnw test`.

- [ ] **Step 5: Commit** `feat(ranks): judge stored days with the pause rule`.

### Task 3: Pipeline scaffold and statistics core

**Files:**
- Create: `tools/peer-data/pyproject.toml`, `uv.lock`, `.gitignore` (`raw/`, `.venv/`), `README.md` (commands), `peerdata/__init__.py`, `peerdata/stats.py`, `peerdata/groups.py`, `peerdata/cpi.py`, `tests/test_stats.py`, `tests/test_groups.py`, `tests/test_cpi.py`
- Modify: `.github/workflows/ci.yml` (a `peer-data` job with a path filter on `tools/peer-data/**`: `uv sync --locked`, `uv run ruff format --check`, `uv run ruff check`, `uv run pytest`)

**Interfaces:**
- Produces (Python):
  - `stats.weighted_percentiles(values: pd.Series, weights: pd.Series) -> list[float]`: 99 cut points, p1…p99, using the weighted CDF's lower value (the smallest value whose cumulative weight share is ≥ p/100).
  - `stats.weighted_share(mask: pd.Series, weights: pd.Series) -> float`
  - `stats.across_implicates(df, implicate_col, fn) -> float | list[float]`: applies `fn` to each implicate and averages the results (element-wise for lists).
  - `groups.AGE_BANDS = ["under_35","35_44","45_54","55_64","65_74","75_plus"]`; `groups.age_band(age: int) -> str`
  - `groups.HOUSEHOLD_TYPES = ["couple","single_male","single_female","single","all"]`
  - `groups.MIN_SHARE_SAMPLE = 100`, `groups.MIN_PERCENTILE_SAMPLE = 200`
  - `groups.expand(df, age_col, type_col) -> Iterator[(age_band, household_type, sub_df)]`: yields every group: each band × each type, each band × `single` and `all`, and `all`×`all`.
  - `cpi.factor(series: pd.DataFrame, from_months: list[date], to_month: date) -> float` (CPI-U NSA, series `CUUR0000SA0`; the "from" level is the average over `from_months`)
  - `cpi.latest_month(series) -> date`

- [ ] **Step 1: Write the failing tests:**
  - `test_weighted_percentiles_uniform`: values 1..100 with weight 1 → p50 == 50, p1 == 1, p99 == 99.
  - `test_weighted_percentiles_respects_weights`: values [10, 20] with weights [3, 1] → p50 == 10, p80 == 20.
  - `test_across_implicates_averages`: 5 implicates whose medians are 10..14 → 12.
  - `test_age_band_edges`: 34 → `under_35`, 35 → `35_44`, 75 → `75_plus`.
  - `test_expand_yields_fallback_groups`: the yielded keys include `("35_44","single")`, `("35_44","all")`, and `("all","all")`.
  - `test_cpi_factor`: a fixture where 2024 averages 300 and Nov 2026 is 330 → 1.1.

- [ ] **Step 2: Run them and make sure they fail.** Run `cd tools/peer-data && uv run pytest`.

- [ ] **Step 3: Implement** the signatures above. Dependencies: `pandas`; dev: `pytest`, `ruff`. Python `>=3.13`.

- [ ] **Step 4: Run** `uv run pytest && uv run ruff format --check && uv run ruff check`. Expect a pass.

- [ ] **Step 5: Commit** `build(ci): add the peer-data pipeline scaffold and statistics`.

### Task 4: SCF per-rank shares

**Files:**
- Create: `tools/peer-data/peerdata/scf.py`, `tools/peer-data/METHODS.md` (SCF section), `tests/fixtures/scf_small.csv`, `tests/test_scf.py`

**Interfaces:**
- Consumes: Task 3's `stats`, `groups`.
- Produces:
  - `scf.load(path) -> pd.DataFrame` with columns `implicate, weight, age, household_type (couple|single_male|single_female), liq, card_balance, card_rate, loans (list of (balance, rate, is_mortgage)), gold_spending, fi_spending, investable`
  - `scf.rank_flags(df, rules: RankThresholds) -> pd.DataFrame[bool]`: one column per rank, already stacked (a column is true only if every lower column is).
  - `scf.share_rows(df, rules) -> list[ShareRow]`
  - `RankThresholds`, read from `backend/src/main/resources/ranks/ranks.json` by `peerdata.rules.load(path)`: emergencyFund, maxApr, spendingMonths, coverBelowApr, and the spending multiples per rank. (Instead of the spec's mirrored `rank_rules.toml`, the pipeline reads `ranks.json` directly: same intent, no copy to drift.)
  - `ShareRow(source="SCF", survey_year, unit="household", age_band, household_type, rank, share, sample_size)`

- [ ] **Step 1: Map the variables first.** Read the SCF 2025 codebook and summary-extract macro. Fill in `METHODS.md`:
  - each column's source variables
  - which `TPAY` components are mortgage, card, and other
  - which `FIN` parts are excluded (cash-value life insurance, future pension values) and which non-primary property equity is added
  - the loan rate slots used for Silver and Platinum
  - the citation

  Data needing the full public dataset (rates) is joined on the household and implicate ids. Write the decisions down before coding.

- [ ] **Step 2: Write the failing tests** on a hand-built fixture, one household per rule edge, all 5 implicates, weight 1:
  - `test_bronze_needs_liquid_threshold`: liq 999.99 fails, 1000 passes.
  - `test_silver_card_balance_missing_rate_fails`: card_balance > 0 with card_rate NaN → Silver false.
  - `test_silver_student_loan_without_rate_passes`
  - `test_gold_uses_gold_spending`: liq = 3 × gold_spending / 12 passes; 1 cent less fails.
  - `test_platinum_covered_low_rate_loan`: a 4% loan of 5,000 with liq − 3 months gold spending = 5,000 passes; 4,999.99 fails. A 6% loan fails.
  - `test_diamond_to_legend_multiples`: investable = 25 × fi_spending → all four true.
  - `test_ranks_stack`: a household meeting Legend's multiple but failing Silver → only Bronze true.
  - `test_shares_average_implicates_and_count_households`: sample_size equals the number of households, not 5×.
  - `test_small_group_omitted`: a group under `MIN_SHARE_SAMPLE` produces no rows.
  - `test_iron_not_emitted`.

- [ ] **Step 3: Run them and make sure they fail.**

- [ ] **Step 4: Implement** `scf.py` and `rules.py`.

- [ ] **Step 5: Run them and make sure they pass,** plus ruff.

- [ ] **Step 6: Commit** `feat(ranks): compute per-rank shares from the scf`. (The scope is the closest existing one; the PR body says it's the pipeline.)

### Task 5: SIPP net worth and CPS after-tax income percentiles

**Files:**
- Create: `tools/peer-data/peerdata/sipp.py`, `peerdata/cps.py`, `tests/fixtures/sipp_small.csv`, `tests/fixtures/cps_small.csv`, `tests/test_sipp.py`, `tests/test_cps.py`; add SIPP and CPS sections to `METHODS.md`

**Interfaces:**
- Consumes: Task 3.
- Produces: `sipp.percentile_rows(path, cpi_factor) -> list[PercentileRow]`, `cps.percentile_rows(path, cpi_factor) -> list[PercentileRow]`, `cps.after_tax_household(df) -> pd.Series`, `cps.after_tax_person(df) -> pd.Series`. `PercentileRow(source, survey_year, unit, age_band, household_type, metric ("net_worth"|"income_after_tax"), percentile (1–99), value (Decimal, 2 places, inflation-adjusted), sample_size)`.

- [ ] **Step 1: Map the variables** in `METHODS.md`:
  - SIPP: the householder's December record (`ERELRPE` 1 or 2), `THNETWORTH`, `WPFINWGT`, couple = the householder's spouse or partner is present; person rows (`TNETWORTH`) for unpartnered adults living with a parent (parent links). Confirm in the 2025 Users' Guide that a householder's person weight is the documented household weight, and record what it says.
  - CPS: `HTOTVAL` by household, `HSUP_WGT`; taxes `FEDTAX_AC` and `STATETAX_A` summed over tax units (`TAX_ID`), and `FICA` per person; person rows use `MARSUPWT`.
  - Write down the gap: no state credits, and payroll deductions.

- [ ] **Step 2: Write the failing tests:**
  - `test_sipp_one_row_per_household_december`: 12 monthly rows → 1 record.
  - `test_sipp_couple_detection`
  - `test_sipp_person_rows_for_adult_children`
  - `test_cps_after_tax_household`: two members with PTOTVAL 60,000 and 40,000, one tax unit with FEDTAX_AC 9,000 and STATETAX_A 3,000, FICA 4,590 and 3,060 → 80,350.
  - `test_cps_after_tax_person_dependent`: a dependent in a parent's tax unit → PTOTVAL minus own FICA only.
  - `test_values_inflation_adjusted`: factor 1.1 → value × 1.1, rounded to cents.
  - `test_percentile_groups_below_minimum_omitted`.

- [ ] **Step 3: Run them and make sure they fail.** **Step 4: Implement.** **Step 5: Run them and make sure they pass,** plus ruff.

- [ ] **Step 6: Commit** `feat(ranks): compute sipp net worth and cps after-tax income percentiles`.

### Task 6: Peer tables, the generated migration, and ADR 0032

**Files:**
- Create: `backend/src/main/resources/db/migration/V44__peer_benchmarks.sql`, `tools/peer-data/peerdata/output.py`, `peerdata/download.py`, `peerdata/__main__.py`, `tests/test_output.py`, `docs/adr/0032-peer-data-offline-python-pipeline.md`, `backend/src/test/java/com/rankedfinance/peers/PeerRankBasisTest.java`
- Modify: `docs/adr/README.md` (index)

**Interfaces:**
- Consumes: Tasks 4–5's rows.
- Produces:
  - Tables (install-level, no RLS; `grant select ... to rankedfinance_app` only):
    - `peer_benchmarks(id bigserial pk, source text check (source in ('SCF','SIPP','CPS')), survey_year int, dollar_month date null, unit text check (unit in ('household','person')), age_band text, household_type text, metric text check (metric in ('net_worth','income_after_tax','rank_share')), percentile smallint null check (percentile between 1 and 99), rank text null references rank_definitions(key), value numeric(14,2) null, share numeric(6,5) null, sample_size int not null)`, with a check that percentile rows have `value` and share rows have `rank` + `share`. Index `(metric, unit, age_band, household_type)`.
    - `peer_rank_basis(rank text pk references rank_definitions(key), params jsonb not null)`
    - `peer_editions(source text pk, survey_year int not null, dollar_month date, loaded_at timestamptz not null)`
  - `output.write_sql(share_rows, percentile_rows, basis, editions, path)`: writes `R__peer_benchmarks.sql`. It deletes and re-inserts `peer_benchmarks` and `peer_rank_basis` in multi-row inserts, and upserts `peer_editions`, changing `loaded_at = now()` **only when `survey_year` changed** (`on conflict (source) do update set ... loaded_at = case when peer_editions.survey_year <> excluded.survey_year then now() else peer_editions.loaded_at end`).
  - `output.write_summary(rows, path)`: Markdown tables, one per metric, by group.
  - CLI: `uv run python -m peerdata download` (fetches the SCF extract and full public CSVs, SIPP 2025 CSV, CPS ASEC 2026 CSV, and the BLS CPI-U series into `raw/`; URLs in `download.py`; a plain non-identifying User-Agent) and `uv run python -m peerdata build` (writes the migration and `output/summary.md`).

- [ ] **Step 1: Write the failing tests:**
  - `test_write_sql_round_trip`: write 3 rows → the file contains `delete from peer_benchmarks` and exactly 3 value tuples, and money is formatted without exponent.
  - `test_editions_loaded_at_only_on_new_year`: the generated SQL contains the `case when` clause.
  - Java `PeerRankBasisTest` (`@JdbcTest` with Flyway): every `peer_rank_basis.params` equals the matching `rank_definitions.params` after `RankDefinitions` loads `ranks.json`. Name it `peerBasisMatchesRankDefinitions`.

- [ ] **Step 2: Run them and make sure they fail.**

- [ ] **Step 3: Implement.** For now, commit a **fixture-generated** `R__peer_benchmarks.sql` built from the test fixtures (`uv run python -m peerdata build --fixtures`), so the backend has rows to test against. Task 7 replaces it with real data. Write ADR 0032 from the spec's ADR paragraph (template in `docs/adr/template.md`).

- [ ] **Step 4: Run** `uv run pytest` and `cd backend && ./mvnw test -Dtest='PeerRankBasisTest,ApplicationSmokeTest'`. Expect a pass, with migrations applied.

- [ ] **Step 5: Commit** `feat(db): add peer benchmark tables and the generated migration`.

### Task 7: Run the real pipeline and review the numbers

**Files:**
- Modify: `backend/src/main/resources/db/migration/R__peer_benchmarks.sql` (real data), `tools/peer-data/output/summary.md`, `tools/peer-data/METHODS.md` (run notes)

- [ ] **Step 1: Run** `cd tools/peer-data && uv run python -m peerdata download && uv run python -m peerdata build`.
- [ ] **Step 2: Sanity checks**, recorded in METHODS.md "2026 run":
  - the all-households SIPP net worth median and CPS after-tax median are near published figures (Census reports a 2025 median post-tax household income of $76,060; inflation adjustment moves it slightly)
  - the Bronze share is above the Gold share, and each share falls as rank rises
  - single men 75+ have no SCF share rows (fallback)
  - about 6–7k rows in total
- [ ] **Step 3: Run** `cd backend && ./mvnw test -Dtest='PeerRankBasisTest,ApplicationSmokeTest'`. Expect a pass.
- [ ] **Step 4: Commit** `feat(db): load 2025 scf, 2025 sipp, and 2026 cps peer benchmarks`. The PR body includes `summary.md`'s headline numbers for the maintainer to check.

### Task 8: About you and household comparison settings

**Files:**
- Create: `backend/src/main/resources/db/migration/V45__about_you_and_reference_person.sql`, `user/AboutYou.java`, `user/AboutYouController.java` (or add to `MeController`)
- Modify:
  - backend: `user/User.java`, `user/UserRepository.java` (drop `maritalStatus`, `country`), `households/UpdateHouseholdRequest.java`, `HouseholdDetailsResponse.java`, `HouseholdController.java`, `PeopleService.java`
  - frontend: `features/households/ProfileSettingsPage.tsx`, `HouseholdSettingsPage.tsx`, `api.ts`, `text.ts`
- Test: `backend/src/test/java/com/rankedfinance/user/AboutYouControllerTest.java` (`@WebMvcTest`), `households/PeopleServiceTest.java` (or the existing households tests), migration backfill test

**Interfaces:**
- Produces:
  - `V45`:
    - `alter table users drop column marital_status, drop column country;`
    - `alter table households add column reference_user_id uuid references users(id), add column country text not null default 'US' check (country in ('US','CA'));`
    - backfill `country = 'CA'` where `home_currency = 'CAD'`
  - `GET /api/v1/me/about` → `AboutYou(Integer birthYear, String sex /* male|female|null */, String livingSituation /* alone|partner|parents|other|null */)`; `PUT /api/v1/me/about` with the same body.
    - Validation: birthYear between 1900 and the current year (from the injected `Clock`), else 400 `validation_failed` naming the field.
    - Owner only: there's no path for anyone else's About you.
  - `PATCH /api/v1/household` accepts `referenceUserId` (UUID; must be an admin or member of this household, else 400 naming `referenceUserId`) and `country` (`US`|`CA`). Admin only, as today.
  - `HouseholdDetailsResponse` adds `referenceUserId` (the stored one or null), `effectiveReferenceUserId` (after fallback), and `country`.
  - `households` public API for `peers`: `HouseholdComparison.of(UUID householdId) -> ComparisonSettings(String country, UUID referenceUserId)` with the fallback applied: stored, else the longest-standing admin. Expose it from a public class in the package root so Modulith allows the call.
  - `user` public API for `peers`: `AboutYouService.forUser(UUID userId) -> AboutYou`.

- [ ] **Step 1: Write the failing tests:**
  - `aboutYouRoundTrip`
  - `aboutYouRejectsFutureBirthYear`
  - `aboutYouAcceptsPreferNotToSay` (null sex)
  - `referencePersonMustBeAMember` (a guest → 400; another household's person → 400)
  - `leavingClearsReferencePerson`
  - `removalClearsReferencePerson`
  - `demotionToGuestClearsReferencePerson`
  - `effectiveReferenceFallsBackToLongestStandingAdmin`
  - `countryBackfilledFromHomeCurrency` (migration)
  - `guestCannotChangeComparisonSettings`

- [ ] **Step 2: Run them and make sure they fail.**

- [ ] **Step 3: Implement.** Clearing happens in the same transaction as leave, remove, and role change in `PeopleService`. Remove every `marital_status` and `country` read and write from `users` (grep the backend and the demo seeder).

- [ ] **Step 4: Frontend.**
  - Profile: an "About you" section with birth year (number input), sex (Male / Female / Prefer not to say), and living situation (On my own / With a partner / With my parents / With roommates). Under it: "If you're the household's reference person, it's compared with: {group}" (from Task 9's group label helper, or a local label until Task 10 moves it to `lib/peers.ts`). A line says only you see these.
  - Household settings (admins): Country (United States / Canada), and a reference-person select listing admins and members.
  - Regenerate API types.

- [ ] **Step 5: Run** `./mvnw test` and `cd frontend && npx vitest run && npx tsc -b && npm run lint`. Expect a pass.

- [ ] **Step 6: Commit** `feat(user): add about you and the household's comparison settings`.

### Task 9: The peers backend: groups, lookups, income, and `GET /api/v1/peers`

**Files:**
- Create: `backend/src/main/java/com/rankedfinance/peers/` with:
  - `package-info.java`
  - `PeerGroup.java`
  - `PeerGroups.java` (pure)
  - `PeerPercentiles.java` (pure)
  - `PeerIncome.java` (pure)
  - `PeerRepository.java`
  - `PeerService.java`
  - `PeerController.java`
  - `PeersResponse.java` (with nested views)
- Test: `backend/src/test/java/com/rankedfinance/peers/` with `PeerGroupsTest`, `PeerPercentilesTest`, `PeerIncomeTest` (plain JUnit), `PeerRepositoryTest` (`@JdbcTest`), `PeerControllerTest` (`@WebMvcTest`)

**Interfaces:**
- Consumes:
  - `RankService.today(householdId)` → `RankToday.held()`
  - `NetWorthService.netWorth(householdId, viewerId).total()` (household scope, shared only)
  - `MonthlyTotalsRepository.forMonths(householdId, from, to)`
  - Task 8's `HouseholdComparison.of` and `AboutYouService.forUser`
  - the household's time zone (for "today" and the age)
- Produces:
  - `record PeerGroup(String ageBand, String householdType, String unit)`
  - `PeerGroups.requested(AboutYou ref, int currentYear) -> PeerGroup`:
    - no birth year → `(all, all, household)`
    - `partner` → `(band, couple, household)`
    - `parents` → `(band, single_male|single_female|single, person)`
    - `alone`/`other` → `(band, single_male|single_female|single, household)`
    - null living situation → `(band, all, household)`
  - `PeerGroups.chain(PeerGroup requested, String metric) -> List<PeerGroup>`:
    - single sex → single → band all → all/all
    - couple → band all → all/all
    - person unit → the same chain in person, then `(all, all, household)`
    - for `rank_share`, person unit maps onto the household singles chain
  - `PeerRepository.cuts(String metric, PeerGroup g) -> Optional<Cuts(List<BigDecimal> p1to99, int sampleSize, String source, int surveyYear, LocalDate dollarMonth)>`; `PeerRepository.shares(PeerGroup g) -> Map<Rank, BigDecimal>`; `PeerRepository.editions() -> List<Edition(String source, int surveyYear, LocalDate dollarMonth, Instant loadedAt)>`
  - `PeerPercentiles.standing(List<BigDecimal> cuts, BigDecimal value) -> int` (0–99: the highest p whose cut ≤ value, 0 if below p1)
  - `PeerIncome.annual(Map<YearMonth, List<MonthTotal>> totals, YearMonth firstDataMonth, YearMonth lastComplete) -> Optional<AnnualIncome(BigDecimal amount, int months)>`:
    - complete months are strictly after `firstDataMonth`, up to `lastComplete`, capped at 12
    - every `INCOME`-kind total counts, interest, dividends, and tax refunds included
    - a missing month inside the window is zero
    - fewer than 3 months → empty
    - fewer than 12 → annualized as `sum × 12 / months`, rounded half-even to cents
  - `GET /api/v1/peers` → `PeersResponse`:

```java
record PeersResponse(
    boolean usOnly,                 // household country CA: everything else null/empty
    GroupView requested,            // the group About you implies (+ boolean aboutYouMissing)
    RankSharesView rankShares,      // GroupView group (actually used), List<RankShareView(String rank, String share)>
    PercentileCardView netWorth,    // null when no data
    PercentileCardView income,      // null under 3 months
    List<SourceView> sources,       // source, surveyYear, dollarMonth
    NoticeView notice)              // newest edition whose loadedAt is within 30 days, else null
record PercentileCardView(GroupView group, int percentile, String median, String currency,
    String source, int surveyYear, Integer monthsUsed)
record GroupView(String ageBand, String householdType, String unit, boolean fellBack)
```

  Shares and money are decimal strings (ADR 0017). Iron isn't in `rankShares`. The response never includes birth year, sex, or living situation.

- [ ] **Step 1: Write the failing tests:**
  - `PeerGroupsTest`:
    - `groupWithoutBirthYearIsAllHouseholds`
    - `partnerIsCouple`
    - `parentsUsesPersonUnit`
    - `preferNotToSayUsesSingles`
    - `missingLivingSituationUsesAgeBandAll`
    - `ageFromCurrentYear` (born 1991, year 2026 → `35_44`)
    - `chainForSingleWoman` (four groups in the order above)
    - `rankShareChainForPersonUsesHouseholdSingles`
  - `PeerPercentilesTest`:
    - `belowFirstCutIsZero`
    - `exactCutCounts`
    - `aboveTopIs99`
    - `negativeNetWorthLooksUp` (cuts beginning negative)
  - `PeerIncomeTest`:
    - `incomeNeedsThreeCompleteMonths`
    - `partialFirstMonthExcluded`
    - `annualizesUnderTwelve` (6 months of 5,000 → 60,000)
    - `capsAtTwelve`
    - `gapMonthCountsAsZero`
    - `includesInterestDividendsAndRefunds`
  - `PeerRepositoryTest` (insert rows in the test; the data is install-level):
    - `cutsReturnsNinetyNineInOrder`
    - `missingGroupIsEmpty`
    - `sharesByRank`
    - `editionsNewestFirst`
  - `PeerControllerTest`:
    - `canadaIsUsOnly`
    - `responseNeverContainsAboutYouFields` (assert the JSON has no `birthYear`, `sex`, or `livingSituation`)
    - `fallbackGroupIsNamed` (`fellBack` true and the used group returned)
    - `noticeWithinThirtyDays`

- [ ] **Step 2: Run them and make sure they fail.** **Step 3: Implement.** **Step 4: Run** `./mvnw test`, including `ModularityTest`. Expect a pass.

- [ ] **Step 5: Timing.** Add `GET /api/v1/peers` to `DemoSeederFullSizeTest`'s timed reads. It must stay under the 500 ms page budget. Its reads are about 5 indexed lookups plus the existing rank and net worth reads.

- [ ] **Step 6: Commit** `feat(ranks): add the peers endpoint for how you compare`.

### Task 10: The one-page Ranks screen

**Files:**
- Create: `frontend/src/lib/peers.ts` (the `usePeers` query hook, `rarity`, `standing`, `groupLabel`), `frontend/src/lib/peers.test.ts`, `frontend/src/lib/peers-text.ts`, `frontend/src/components/PeerRarityLine.tsx`, `frontend/src/features/ranks/RarityHero.tsx`, `PercentileCard.tsx`, `SourcesCard.tsx`, `NextRankCard.tsx`, `PeerNotices.tsx`
- Modify: `frontend/src/features/ranks/RanksPage.tsx` (remove `Tabs`), `Ladder.tsx` (per-rank share), `text.ts`, `features/households/ProfileSettingsPage.tsx` (use `groupLabel`), `frontend/.oxlintrc.json` only if needed
- Mockups: `design/images/04-desktop-how-you-compare.png`, `22-how-you-compare.png`

**Interfaces:**
- Consumes: the generated `PeersResponse` types; `useRanks`; `RanksResponse.paused`.
- Produces:
  - `rarity(share: string): { kind: "oneIn"; n: number } | { kind: "percent"; percent: number }`: under 0.5 → `oneIn`, with n = round(1/share); otherwise `percent`, rounded.
  - `standing(p: number): { kind: "higher" | "lower"; percent: number }`: p ≥ 1 → higher than about min(p, 99)%; p = 0 → lower than about 99%.
  - `groupLabel(g: GroupView): string` (e.g. "couples 35–44," "single women under 35," "all U.S. households"; strings in `peers-text.ts`).

- [ ] **Step 1: Write the failing tests** (`lib/peers.test.ts`):
  - `rarityOneInUnderHalf` ("0.21500" → oneIn 5)
  - `rarityPercentAtHalfAndAbove` ("0.50000" → 50%)
  - `standingCaps` (99 → higher 99; 0 → lower 99; 100 is never returned)
  - `groupLabelAllHouseholds`
  - `groupLabelPersonUnit` ("single men 25–34 living with parents" wording, per `peers-text.ts`)

- [ ] **Step 2: Run them and make sure they fail.** Run `cd frontend && npx vitest run src/lib/peers.test.ts`.

- [ ] **Step 3: Implement the helpers,** then the page, in the spec's order, matching the mockups' visual language:
  - the group chip + "Edit about you" (link to `/settings/profile`)
  - `RarityHero` (accent background, rank medal, "about 1 in N {group} have reached {rank}", "{n}% to {next}")
  - the Ladder with "X% of {group} have reached this" (none for Iron)
  - `NextRankCard` ("Reaching {next} puts you among the X% of {group} who have")
  - `PercentileCard` × 2: a track with a median marker. The marker is labelled in text, not color alone, and each card has a visually hidden table row with its percentile, median, survey, and group.
  - `SourcesCard`: sources, "adjusted for inflation to {Month YYYY}" via `Intl.DateTimeFormat`, the joint-accounts note for couples, and "Deposits into shared accounts, after tax and payroll deductions like 401(k)" with "based on N months" when it applies
  - Rank history below
  - `PeerNotices`:
    - the data-update notice (dismissible; `localStorage` key `peer-notice-dismissed:{source}-{surveyYear}`, wrapped in try/catch)
    - the group-change line (key `peer-group-last`, the JSON of the used groups; shown once when it differs, then stored)
  - The paused note from `RanksResponse.paused` sits beside the at-risk warning: "Gold: met today. Keep it up {clearIn} more days to clear the countdown ({daysLeft} days left if it slips)."
  - Canada (`usOnly`): the rank and ladder only, plus the U.S.-only line.
  - Missing About you: everything against all U.S. households, plus "Add your age to compare with households like yours."
  - Phone: the same sections stacked, cards one per row.

- [ ] **Step 4: Run** `npx vitest run && npx tsc -b && npm run format && npm run lint`. Expect a pass. Then check the page against the mockups with `npm run dev` and the demo seed (light, dark, and phone width).

- [ ] **Step 5: Commit** `feat(web): make the ranks page the how you compare screen`.

### Task 11: Rank rarity on Reports and the recaps

**Files:**
- Modify: `frontend/src/features/reports/RankLine.tsx` (render `PeerRarityLine`), the recap headers if they exist on `main` (grep `recap`; if they don't exist yet, note it in the PR and skip), `features/reports/text.ts`

**Interfaces:**
- Consumes: Task 10's `PeerRarityLine` (props: `heldRank: string | null`). It calls `usePeers` itself and renders nothing when `usOnly`, when there is no held rank, or while loading.

- [ ] **Step 1:** Render "Gold · about 1 in 5 {group} have reached Gold" in the Reports rank header. It's the same in the Household and Just me views. No new test (it's layout); check it in the app.
- [ ] **Step 2: Run** `npx vitest run && npx tsc -b && npm run lint`. Expect a pass.
- [ ] **Step 3: Commit** `feat(web): show rank rarity on reports`.

### Task 12: Watch for new survey editions

**Files:**
- Create: `.github/workflows/peer-data-editions.yml`, `tools/peer-data/peerdata/editions.py`, `tests/test_editions.py`, `tools/peer-data/editions.json` (the last-seen fingerprint per source)

**Interfaces:**
- Produces: `editions.check(pages: dict[str, str], seen: dict) -> list[str]` returns the sources whose edition marker changed (for example, the newest year linked on each source's data page: SCF index, SIPP datasets, CPS ASEC datasets).

- [ ] **Step 1: Write the failing tests:** `test_new_year_detected` (seen 2025, page links 2028 → `["SCF"]`) and `test_same_year_quiet`.
- [ ] **Step 2: Run them and make sure they fail.** **Step 3: Implement.** The workflow runs monthly (`cron: "0 14 1 * *"`) plus `workflow_dispatch`, with `permissions: issues: write, contents: read`. It runs `uv run python -m peerdata editions`, which prints new sources, and opens one issue per new source with `gh issue create` (title "New {source} edition available"), unless an open issue with that title already exists. Updating `editions.json` happens in the human update PR, not in the Action.
- [ ] **Step 4: Run** `uv run pytest`. Expect a pass.
- [ ] **Step 5: Commit** `ci: open an issue when a new survey edition appears`.

### Task 13: Docs

**Files:** `docs/design.md`, `ROADMAP.md`, `CLAUDE.md` (Commands), `tools/peer-data/README.md`

- [ ] **Step 1:** Update design.md:
  - "V2: How you compare": the headline is the SCF rank share, "where your plan takes you" is the next rank's share, income after tax vs deposits, groups and fallbacks, the reference person, inflation to the latest month, and the `ranks.json`-driven pipeline
  - "About you": fields, marital status dropped, privacy, country on the household
  - the loophole "Known trade-off" bullet: fixed, with the pause rule and the no-trial-period rule
  - the Ranks page description (one page, no tabs)
- [ ] **Step 2:** In ROADMAP 5C, link this plan and the spec, marked done when merged. In CLAUDE.md Commands, add `cd tools/peer-data && uv run python -m peerdata download && uv run python -m peerdata build` (a new survey edition, reviewed like any change) and `cd tools/peer-data && uv run pytest`.
- [ ] **Step 3: Commit** `docs: record the how you compare decisions`.
