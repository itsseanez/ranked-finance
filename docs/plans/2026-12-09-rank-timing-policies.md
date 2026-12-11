# Rank Timing Policies Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Replace M4's 14-day earn and drop buffer with per-rule timing policies: promotion is immediate, every rule gets its own grace period before a drop, data that can't be trusted is "unverified" and runs the same clock, days the app missed are skipped, Platinum's investing rate uses the last complete calendar month, and Legend is smoothed over 30 days.

**Architecture:**
- **Each day stores every rank's outcome** (`met`, `failed`, `unverified`) as a `statuses` jsonb map on `rank_days`. A day the app missed is a row with `skipped = true`. This replaces the single qualifying rank (ADR 0024 supersedes ADR 0023).
- **The pure core stays pure.** `RankEvaluator` turns one day's facts into an `Outcome` per rank. `RankBuffer` turns the stored non-skipped days into the held rank, the countdown for each rule, and the at-risk warning. `RankDaily` stays the only class that joins them to the database.
- **Policies are data.** Each entry in `ranks/ranks.json` gains `graceDays`, `measure`, and (where the measure needs one) `windowDays`. `RankRules` checks each rank's measure against the ones its rule supports, and refuses to start on anything else.
- **Staleness is a fact, not a rule.** `RankFactsService` marks each counted linked account as stale today (needs reconnecting, revoked, or no successful sync for more than 7 days). `RankEvaluator` decides which rules that affects.

**Tech Stack:** as in M4. No new dependencies.

**Spec:**
- `docs/design.md`, "Rank timing policies (decided Dec 7, 2026; clarified Dec 9, 2026)". This is the source of truth. Where it conflicts with "How ranks are evaluated (M4)", the timing policies win.
- "How ranks are evaluated (M4)" still applies for everything the timing section doesn't replace: stacking, card debt, debt types, Gold's months, the edge-case notes, and the at-risk warning pointing at the rank that slipped.
- The M4 plan `docs/plans/2026-12-06-m4-ranks.md`, for the testing strategy (table-driven pure tests, invariants, one scenario test, the full-size replay). Reuse its builders and helpers.

## Global Constraints

- Money is `BigDecimal`. Compare with `compareTo`, never `equals`.
- Rank thresholds and timing are data in `ranks/ranks.json` → `rank_definitions`. The code holds no day counts, windows, or thresholds. The one exception is the 7-day stale-sync limit: a named constant `STALE_AFTER` in `RankFactsService`, with a comment citing design.md. It is a data-freshness rule, not a rank rule.
- Shipped values: `graceDays` 14 for every rank except Legend, which gets 30. Platinum uses `measure: "calendar_month"`. Legend uses `measure: "rolling_average"` with `windowDays: 30`. Gold uses `"median_of_months"`. Every other rank uses `"current"`.
- Pure classes take the date as input; they never call `now()`. `RankDaily` reads the clock once per run.
- Schema changes are new Flyway files: V22 and V23. Never edit V15–V21.
- Ranks read only normalized tables. Staleness reads `connections.status`, `connections.last_successful_update`, and `connections.created_at`, never a provider type.
- API stays `/api/v1/`. Removing `earnDays`, `dropDays`, and `earningDays` from `RankView` is allowed only because the API isn't public before 1.0. Regenerate types with `npm run gen:api`; never hand-edit `api-schema.d.ts`.
- Error and log messages are fixed text. Never log account ids or names.
- Performance: the full-size demo replay and the Ranks page stay within the M4 budgets in `DemoSeederFullSizeTest`. A missed budget gets a query fix, not a raised budget.

## Review Focus

1. **A long outage.** The app is down for 40 days while Bronze is on day 5 of 14. On restart, the 40 days are stored as skipped, and Bronze is still on day 5 with 9 days left: not lost, not reset. *(Test in Task 4, `RankDailyTest.outageDaysAreSkipped`.)*
2. **Fixing a stale account the same day.** A Gold holder's bank needs reconnecting, so Gold is at risk. The owner converts the account to hand-entered and types a balance. The `AccountsChanged` re-evaluation turns today's row back to `met`, and the warning is gone right away, not tomorrow. *(Task 7 scenario step.)*
3. **A freshly linked bank** has `last_successful_update` null. It is not stale for 7 days from `connections.created_at`; after that it is. *(Task 2, `RankFactsRepositoryTest.newConnectionIsFreshForSevenDays`.)*
4. **Upgrading an install that ran M4.** V23 turns each old row into statuses: ranks at or below `qualifying_rank` are `met`, the rest `failed`, and a null qualifying rank is all `failed`. A held rank that was inside its M4 drop buffer shows the same days counted down after the upgrade. *(Task 4, backfill test over the migration's own SQL, the V16 pattern in `AccountRepositoryTest.aLoanLinkedToAHomeIsAMortgage`.)*
5. **A closed or removed account is never stale.** An account closed at the bank, or whose connection was removed, doesn't count, so it can't make a rule unverified. Only counted accounts on `active`, `needs_reconnect`, or `revoked` connections are checked. *(Task 2, `RankFactsRepositoryTest.closedAccountIsNotStale`.)*

---

## File Structure

| File | Change |
| --- | --- |
| `docs/adr/0024-store-each-days-rank-statuses.md` | new; ADR 0023's status becomes "Superseded by 0024" |
| `backend/src/main/resources/db/migration/V22__rank_policies.sql` | new: `grace_days`, `measure`, `window_days` on `rank_definitions` |
| `backend/src/main/resources/db/migration/V23__rank_day_statuses.sql` | new: `statuses`, `skipped` on `rank_days`; backfill; drop the old columns |
| `backend/src/main/resources/ranks/ranks.json` | policy fields; remove `earnDays`, `dropDays`, `highInterestDropDays`, Platinum `windowDays` |
| `ranks/Outcome.java` | new enum `MET, FAILED, UNVERIFIED` |
| `ranks/Measure.java` | new enum |
| `ranks/RankRules.java`, `RankDefinitions.java` | policies in, earn and drop days out |
| `ranks/RankFacts.java`, `RankFactsService.java`, `RankFactsRepository.java` | accounts with staleness, the investing window, Legend's average |
| `ranks/RankEvaluator.java`, `RankResult.java` | outcomes per rank; no fast drop |
| `ranks/RankBuffer.java` | rewritten: grace countdowns, immediate promotion |
| `ranks/RankRepository.java`, `RankDaily.java` | statuses and skipped days |
| `ranks/RankService.java`, `RankView.java`, `AtRiskView.java`, new `AtRiskAccountView.java` | API |
| `frontend/src/lib/rank-text.ts`, `lib/ranks.ts`, `features/ranks/*`, `features/home/RoadToLegend.tsx` | no day count; grace text; at-risk fixes |

(Java paths are under `backend/src/main/java/com/rankedfinance/`; tests mirror them.)

---

### Task 1: Timing policies as data, plus the ADR

**Files:**
- Create: `docs/adr/0024-store-each-days-rank-statuses.md`, `backend/src/main/resources/db/migration/V22__rank_policies.sql`, `ranks/Measure.java`
- Modify: `docs/adr/0023-store-each-days-qualifying-rank.md` (status line only), `ranks/ranks.json`, `ranks/RankRules.java`, `ranks/RankDefinitions.java`, `test/.../ranks/TestRankRules.java`
- Test: `ranks/RankDefinitionsTest.java`

**Interfaces:**
- Produces:
  - `enum Measure { CURRENT, CALENDAR_MONTH, ROLLING_RATIO, ROLLING_AVERAGE, MEDIAN_OF_MONTHS; static Measure of(String key) }`. The keys are the lowercase snake-case names (`"calendar_month"`).
  - `RankRules.Definition(String name, int earnDays, int dropDays, int graceDays, Measure measure, Integer windowDays, Map<String,String> params)`. Earn and drop days are removed in Task 4.
  - `int RankRules.graceDays(Rank)`, `Measure RankRules.measure(Rank)`, `int RankRules.windowDays(Rank)` (throws `incomplete()` when the rank has none)
  - `int RankRules.longestGrace()`
  - `TestRankRules` gains `withGrace(Rank, int)` and `withMeasure(Rank, Measure, Integer windowDays)`

The ADR records the decision: one `statuses` map per day, with skipped days as rows. It lists the options considered and rejected: a `rank_day_statuses` table with nine rows per day, rejected because a replay over years writes 33k rows per user and the buffer reads whole days anyway; and per-rule streak counters, rejected for the same reasons as in ADR 0023. Its consequences: the backfill is approximate, and skipped days are explicit. V22 adds `grace_days int not null default 14 check (grace_days >= 1)`, `measure text not null default 'current'`, and `window_days int check (window_days >= 1)`.

- [ ] **Step 1: Write the failing tests** in `RankDefinitionsTest`:
  - `loadsEachRanksPolicy`: after `load()`, `rules().graceDays(LEGEND) == 30`, `graceDays(SILVER) == 14`, `measure(PLATINUM) == CALENDAR_MONTH`, `measure(LEGEND) == ROLLING_AVERAGE`, `windowDays(LEGEND) == 30`, `measure(GOLD) == MEDIAN_OF_MONTHS`, `measure(DIAMOND) == CURRENT`.
  - `rejectsAMeasureTheRuleDoesNotSupport` (parameterized): Diamond with `rolling_average`; Platinum with `median_of_months`; Gold with `current`. Each makes `new RankRules(...)` throw `IllegalStateException("The rank definitions are incomplete.")`.
  - `rejectsAWindowedMeasureWithoutAWindow`: Legend `rolling_average` with no `windowDays`, and Platinum `rolling_ratio` with no `windowDays`. Both throw.
  - `rejectsZeroGraceDays`.
- [ ] **Step 2: Run** `cd backend && ./mvnw test -Dtest=RankDefinitionsTest`. Expected: compile failure (no `Measure`).
- [ ] **Step 3: Implement.**
  - The supported measures, checked in the `RankRules` constructor:
    - Platinum: `CALENDAR_MONTH` or `ROLLING_RATIO`
    - Legend: `CURRENT` or `ROLLING_AVERAGE`
    - Gold: `MEDIAN_OF_MONTHS`
    - every other rank: `CURRENT`
    - `ROLLING_RATIO` and `ROLLING_AVERAGE` require `windowDays`.
  - `longestGrace()` is the largest grace of any rank.
  - The loader reads `graceDays`, `measure`, and `windowDays` from the JSON and upserts them.
  - Add the policy fields to `ranks.json`, keeping `earnDays` and `dropDays` until Task 4. Platinum keeps `params.windowDays` until Task 3.
- [ ] **Step 4: Run** `./mvnw test -Dtest='Rank*'`. Expected: all pass. Nothing reads the new fields yet.
- [ ] **Step 5: Commit** `feat(ranks): store each rank's grace days and measure as data`

---

### Task 2: Facts carry each account's staleness, the investing window, and Legend's average

**Files:**
- Modify: `ranks/RankFacts.java`, `ranks/RankFactsService.java`, `ranks/RankFactsRepository.java`, `test/.../ranks/RankFactsBuilder.java`
- Test: `ranks/RankFactsRepositoryTest.java`, `ranks/RankFactsServiceTest.java`

**Interfaces:**
- Consumes: `RankRules.measure`, `RankRules.windowDays` (Task 1)
- Produces (all in `RankFacts`):
  - `record FactAccount(UUID id, AccountKind kind, boolean emergencyFund, boolean stale)`: every counted account that day, with or without a balance. `stale` is false on every day but today.
  - `record HabitWindow(LocalDate from, LocalDate to, BigDecimal income, BigDecimal invested)`
  - New components: `List<FactAccount> accounts`, `Optional<HabitWindow> investing` (empty when the earliest transaction is after `from`, or there are no transactions), `BigDecimal investedAssetsAverage`.
  - Remove `income` and `invested`; they move into `investing`.
  - `Set<UUID> RankFactsRepository.staleAccountIds(UUID userId, Instant cutoff)`
  - `RankFactsBuilder` gains `account(FactAccount)`, `staleAccount(AccountKind, boolean emergencyFund)`, `investing(String income, String invested)`, `noInvestingHistory()`, `investedAssetsAverage(String)`.

The facts decide nothing. `RankEvaluator` keeps reading the old meaning until Task 3, so `investing` must be filled the way the evaluator expects: Platinum's measure as configured.

- [ ] **Step 1: Write the failing SQL tests** in `RankFactsRepositoryTest`. Each case is a linked account on a connection set up with `jdbc` updates, and the cutoff is `now - 7 days`:
  - `needsReconnectIsStale`, `revokedIsStale`
  - `syncedEightDaysAgoIsStale`, `syncedSixDaysAgoIsFresh`
  - `newConnectionIsFreshForSevenDays`: null `last_successful_update`; `created_at` 6 days ago is fresh, 8 days ago is stale.
  - `manualAccountIsNeverStale`
  - `closedAccountIsNotStale`: `closed_on` set.
  - `possibleDuplicateIsNotStale`: not in `counted_accounts`.
  - `removedConnectionIsNotStale`
  - `otherUsersConnectionsAreIgnored`
- [ ] **Step 2: Write the failing service tests** in `RankFactsServiceTest`, with `MovableClock` and real Postgres as the existing class does:
  - `calendarMonthWindowIsLastCompleteMonth`: on 2026-12-09, `investing` runs from 2026-11-01 to 2026-11-30. A paycheck on Dec 1 is not counted; one on Nov 30 is. An entered monthly contribution adds exactly the monthly amount once.
  - `calendarMonthNeedsTheWholeMonth`: earliest transaction 2026-11-02 → `investing` empty. 2026-11-01 → present.
  - `rollingRatioWindow`: with `measure rolling_ratio, windowDays 60`, the window is the 60 days ending on the date, both ends counted, and entered contributions are prorated by `entered(monthly, 60)`.
  - `investedAssetsAverageOverThirtyDays`: snapshots of 100, then 200 for the newest 10 days → average `133.33` (HALF_UP). Days before the first snapshot are left out of the mean. Today uses live balances when it has no row.
  - `staleOnlyToday`: a stale account is `stale` in today's facts and not in yesterday's from the same `Context`.
- [ ] **Step 3: Run** `./mvnw test -Dtest='RankFacts*'`. Expected: compile failure.
- [ ] **Step 4: Implement.**
  - **Stale accounts.** `staleAccountIds` joins `counted_accounts a` to `connections c` on `a.connection_id`, scoped to `a.user_id = :userId`, `a.closed_on is null`, and `a.source = 'provider'`. An account is stale when `c.status in ('needs_reconnect','revoked')`, or when `c.status = 'active' and coalesce(c.last_successful_update, c.created_at) < :cutoff`.
  - **Context.** It gains `Set<UUID> staleToday` (loaded once, with cutoff `clock.instant().minus(STALE_AFTER)`) and the extra snapshot days for Legend's window: balances are loaded from `from.minusDays(windowDays(LEGEND) - 1)`.
  - The income and investing ranges reach back far enough for either Platinum measure.
  - **Legend's average.** Compute each day's invested-assets total once per `Context` (a `Map<LocalDate, BigDecimal>` filled lazily). That keeps a 10-year replay linear in days, not 30× days.
  - When Legend's measure is `CURRENT`, `investedAssetsAverage` equals today's `investedAssets`.
- [ ] **Step 5: Run** `./mvnw test -Dtest='Rank*'`. Expected: all pass. `RankEvaluator` now reads `facts.investing()` for Platinum, which keeps its old result whenever the window is present. Update the Platinum rows of `RankEvaluatorTest` only where the window moved from 90 days to the calendar month.
- [ ] **Step 6: Commit** `feat(ranks): mark stale linked accounts and measure investing by calendar month`

---

### Task 3: The evaluator gives each rank an outcome

**Files:**
- Create: `ranks/Outcome.java`
- Modify: `ranks/RankEvaluator.java`, `ranks/RankResult.java`, `ranks/RiskMeasure.java` (only if `met()` callers move)
- Test: `ranks/RankEvaluatorTest.java`, `ranks/RankEvaluatorInvariantsTest.java`

**Interfaces:**
- Consumes: `RankFacts.accounts`, `investing`, `investedAssetsAverage` (Task 2); `RankRules.measure` (Task 1)
- Produces:
  - `enum Outcome { MET, FAILED, UNVERIFIED; String key() }`. `key()` is lowercase, as stored in jsonb.
  - `RankResult.Status(Outcome outcome, Progress progress, String lockedReason, List<UUID> staleAccountIds)`, with `boolean met()` returning `outcome == MET`.
  - `RankResult.qualifying()` is kept: the highest rank met along with every rank below it. `fastDropRank` stays until Task 4.
  - New reason codes: `RankEvaluator.RECONNECT_ACCOUNT = "reconnect_account"` and `NEEDS_INVESTING_HISTORY = "needs_investing_history"`.

**Rules** (from design.md, Dec 9). Precedence: a stale input makes the rank `UNVERIFIED` whatever its numbers say. Otherwise each rank is `UNVERIFIED` only for the causes listed here, or else `MET` or `FAILED` from its numbers.

| Rank | Inputs a stale account affects | Other unverified causes |
| --- | --- | --- |
| Iron | none | none |
| Bronze | cash marked emergency fund | none |
| Silver | debt accounts | any counted debt with no APR, unless a known debt over 8% makes it `FAILED` |
| Gold | cash marked emergency fund | median spending empty → `NEEDS_SPENDING_HISTORY` |
| Platinum | non-mortgage debts, emergency fund, investment (cover) | `investing` empty → `NEEDS_INVESTING_HISTORY`; or the only debts in the way have no APR and investing is met |
| Diamond, Master, Grandmaster | every counted account | none |
| Legend | cash, investment, retirement, HSA, crypto | spending without debt payments empty → `NEEDS_SPENDING_HISTORY` |

- `lockedReason` precedence: `RECONNECT_ACCOUNT`, then `ENTER_APR`, then the history codes. A missing emergency fund mark (`CHOOSE_EMERGENCY_FUND`) and no income (`NEEDS_INCOME`) stay `FAILED`.
- `staleAccountIds` lists the stale inputs, in `facts.accounts()` order.
- Legend with `ROLLING_AVERAGE` is `MET` when `max(investedAssets, investedAssetsAverage) >= target`. Its progress still shows today's `investedAssets` ("Home keeps showing live values").

- [ ] **Step 1: Write the failing table-driven tests** in `RankEvaluatorTest`, one `@ParameterizedTest` row per case, built with `RankFactsBuilder`:
  - each rank's stale cases from the table: a stale emergency-fund account makes Bronze and Gold `UNVERIFIED` with `reconnect_account`, but not Silver.
  - `staleAccountUnverifiesEvenWhenNumbersPass`
  - `staleNonEmergencyCashLeavesBronzeAlone`
  - `staleCardUnverifiesSilverPlatinumAndNetWorthRanksOnly`
  - `ironIgnoresStaleness`
  - `debtWithNoAprIsUnverifiedForSilver`, `knownHighInterestBeatsMissingApr` (FAILED)
  - `goldWithoutHistoryIsUnverified`
  - `platinumWithoutAWholeMonthIsUnverified`, `platinumWithNoIncomeFails`
  - `legendMetByAverageAfterADip`: today 24×, average 25.2× → MET. `legendFailsWhenBothAreBelow`.
  - `qualifyingStopsAtFirstUnverified`
- [ ] **Step 2: Extend the invariants** in `RankEvaluatorInvariantsTest`:
  - Marking any account stale never turns a rank's outcome into `MET`.
  - With no stale accounts, all debts having an APR, and spending and investing history present, no outcome is `UNVERIFIED`.
  - Stacking holds with `qualifying` defined over `MET`.
- [ ] **Step 3: Run** `./mvnw test -Dtest='RankEvaluator*'`. Expected: FAIL.
- [ ] **Step 4: Implement.** Map `Status.met` callers to `met()`. Existing M4 tests keep passing because `UNVERIFIED` is not `met()`, so qualifying ranks are unchanged.
- [ ] **Step 5: Run** `./mvnw test -Dtest='Rank*'`. Expected: all pass.
- [ ] **Step 6: Commit** `feat(ranks): give each rank met, failed, or unverified for the day`

---

### Task 4: Grace countdowns, immediate promotion, and skipped days

The core change. The buffer, storage, and daily job change together because the stored shape is their shared contract.

**Files:**
- Create: `backend/src/main/resources/db/migration/V23__rank_day_statuses.sql`
- Modify:
  - `ranks/RankBuffer.java`, `RankRepository.java`, `RankDaily.java`, `RankResult.java` (drop `fastDropRank`), `RankRules.java` and `RankDefinitions.java` (drop earn, drop, and fast-drop days), `ranks.json`
  - `RankService.java` and `RankView.java`: only the compile-level changes listed below
- Test: `RankBufferTest.java`, `RankBufferInvariantsTest.java`, `RankDailyTest.java`, `RankRepositoryTest.java` (or the existing class covering `RankRepository`), `HighInterestDebtTest.java` (rewritten)

**Interfaces:**
- Consumes: `Outcome`, `RankResult.Status` (Task 3); `RankRules.graceDays`, `longestGrace` (Task 1)
- Produces:
  - `RankBuffer.Day(Map<Rank, Outcome> outcomes)`: one evaluated (non-skipped) day.
  - `static Optional<Rank> RankBuffer.next(Optional<Rank> held, List<Day> days, RankRules rules)`
  - `static int RankBuffer.countdown(Rank rank, List<Day> days)`: the number of newest days that aren't `MET`, counting back to the newest `MET` day.
  - `record RankBuffer.AtRisk(Rank rank, Rank causeRank, int daysLeft)`, from `static Optional<AtRisk> RankBuffer.atRisk(Optional<Rank> held, List<Day> days, RankRules rules)`
  - `void RankRepository.upsertDays(UUID, Map<LocalDate, Day>)`, `void RankRepository.upsertSkipped(UUID, List<LocalDate>)`, and `List<Day> RankRepository.lastDays(UUID, int limit)`, which returns non-skipped days, newest first.
  - `RankView`: remove `earnDays`, `dropDays`, `earningDays`; add `int graceDays`.

**The buffer** (`days` is newest first and never contains a skipped day):

```
next(held, days):
  if days is empty: return held
  today = days[0]
  if held is empty: return the highest rank r where every rank ≤ r is MET today   // first rank, instant
  kept = empty
  for rank in Iron..held:
    if countdown(rank) >= graceDays(rank): break
    kept = rank
  if kept == held and every rank ≤ held is MET today:
    climb above held while each next rank is MET today                            // promotion is immediate
  return kept
atRisk(held, days):
  among ranks ≤ held with countdown ≥ 1, take the one with the fewest graceDays − countdown left
  (the lowest rank on a tie): AtRisk(held, thatRank, graceDays − countdown)
```

**V23:**
- Add `statuses jsonb` and `skipped boolean not null default false`.
- Between `-- backfill:start` and `-- backfill:end`, set `statuses` for every row to `jsonb_object_agg(r.key, 'met' if r.position <= qualifying position else 'failed')` over `rank_definitions`. A null `qualifying_rank` is all `failed`.
- Add the check `skipped or statuses is not null`.
- Drop `rank_days.qualifying_rank` and `rank_days.fast_drop_rank`, and `rank_definitions.earn_days` and `rank_definitions.drop_days`.
- The PK `(user_id, date)` serves `where user_id = ? and not skipped order by date desc limit ?`. Check with `EXPLAIN` in the full-size test (Task 7); add a partial index only if the plan says so.

**`RankDaily`:**
- Days between the last stored day and today go to `upsertSkipped`. Today is evaluated.
- `advance` applies `next` once per non-skipped new day, oldest first. It reads `lastDays(userId, newDays + longestGrace() - 1)` and slices it as today.
- The first-day branch stays as it is: the setup day still follows today's numbers through `next(empty, …)`.
- `replay` evaluates every day; nothing is skipped and nothing is stale on past days.
- History rows are written as today: `started`, `earned` (with comeback), and `dropped`.

**`RankService`** (compile-level only): delete `earningDays`. `RankView.graceDays = rules.graceDays(rank)`. `atRisk` now takes the cause from `AtRisk.causeRank` instead of searching for the lowest unmet rank. The amount and reason logic is unchanged.

- [ ] **Step 1: Write the failing `RankBufferTest` cases** (table-driven; a day is written as a string such as `"MMMFU…"` in ladder order, parsed by a test helper):
  - `promotionIsImmediate`: held Bronze, today Iron–Gold all MET → Gold.
  - `noPromotionWhileALowerRuleCountsDown`: held Gold, Bronze FAILED today, Platinum and Diamond MET → stays Gold.
  - `unverifiedBlocksPromotion`
  - `dropAfterGraceDays`: held Silver, Silver FAILED for 13 days → Silver; for 14 → Bronze.
  - `legendGetsThirtyDays`: 29 → Legend, 30 → Grandmaster.
  - `unverifiedDaysCountLikeFailed`: 7 FAILED + 7 UNVERIFIED → dropped.
  - `metDayCancelsTheCountdown`: 10 FAILED, 1 MET, 10 FAILED → kept.
  - `highInterestDebtGetsTheFullGrace`: replaces the M4 at-once rule.
  - `lowerRuleLostDropsEverythingAboveIt`: held Diamond, Bronze FAILED for 14 → Iron.
  - `atRiskNamesTheSoonestCountdown`: held Diamond, Diamond at 10, Bronze at 3 → `AtRisk(DIAMOND, DIAMOND, 4)`. With Bronze at 12 instead → `AtRisk(DIAMOND, BRONZE, 2)`.
  - `firstRankIsTodaysMetPrefix`
- [ ] **Step 2: Rewrite `RankBufferInvariantsTest`** (seeded random day sequences). The held rank never rises above today's MET prefix unless it was already held. No rank is lost before `graceDays` non-MET days. Removing a MET day from the middle of a run never makes the result higher.
- [ ] **Step 3: Write the failing `RankDailyTest` cases** (`MovableClock`, real Postgres):
  - `outageDaysAreSkipped`: Review Focus 1.
  - `skippedDaysAreNotReturnedByLastDays`
  - `setupDayStillFollowsTodaysNumbers`: day 1 gains then loses Bronze → one `started` row and no countdown.
  - `secondDayDropStartsTheGrace`
  - `runningTwiceADayChangesNothing`
  - `replayStoresEveryDayEvaluated`
- [ ] **Step 4: Write the failing V23 backfill test**, following the V16 pattern. Create a `legacy_rank_days` temporary table with the old columns, insert rows with qualifying `silver`, `null`, and `legend`, run the statements between the markers with `rank_days` replaced by `legacy_rank_days`, and assert:
  - silver → `{iron: met, bronze: met, silver: met, gold: failed, …}`
  - null → all `failed`
  - legend → all `met`
- [ ] **Step 5: Run** `./mvnw test -Dtest='Rank*,HighInterestDebtTest'`. Expected: FAIL.
- [ ] **Step 6: Implement.** Write `statuses` as a JSON object keyed by `Rank.key()` and valued by `Outcome.key()`, through `cast(:statuses as jsonb)`. Remove `earnDays`, `dropDays`, and `highInterestDropDays` from `ranks.json` and `RankRules`. `RankRules` now checks only `graceDays >= 1`.
- [ ] **Step 7: Run** `./mvnw test`. Expected: all backend tests pass, including `ModularityTest`. `RankScenarioTest` may fail where it asserted M4 timing; mark exactly those steps `@Disabled("rewritten in Task 7")` and list them in the report.
- [ ] **Step 8: Commit** `feat(ranks)!: earn ranks at once and drop only after each rule's grace period`, with a `BREAKING CHANGE:` footer naming the removed `RankView` fields.

---

### Task 5: The at-risk warning names what to fix

**Files:**
- Create: `ranks/AtRiskAccountView.java`
- Modify: `ranks/AtRiskView.java`, `ranks/RankService.java`
- Test: `ranks/RankServiceTest.java`, `ranks/RankControllerTest.java`

**Interfaces:**
- Consumes: `RankBuffer.AtRisk` (Task 4); `Status.staleAccountIds`, `RECONNECT_ACCOUNT` (Task 3)
- Produces:
  - `record AtRiskAccountView(UUID id, String name, String institutionName)`
  - `AtRiskView(String rank, int daysLeft, String causeRank, ProgressView shortfall, String reason, List<AtRiskAccountView> accounts)`. `accounts` is empty unless `reason` is `reconnect_account`.
  - `RankService.response(...)` gains a `Map<UUID, AtRiskAccountView> accounts` parameter, built from `context.accounts()`.

- [ ] **Step 1: Write the failing tests** in `RankServiceTest` (pure `response(...)`):
  - `staleCauseListsTheAccountsToReconnect`: held Gold, Bronze UNVERIFIED for 5 days with one stale account → `reason "reconnect_account"`, `daysLeft 9`, and `accounts` holding that account's id, name, and institution.
  - `aprCauseHasNoAccounts`: Silver UNVERIFIED by a missing APR → `reason "enter_apr"`, `accounts` empty.
  - `failedCauseShowsTheShortfall`: an M4 case, kept.
  - `ladderCarriesGraceDays`: Legend 30, others 14.
  - In `RankControllerTest`: the JSON contains `accounts` and no `earningDays`.
- [ ] **Step 2: Run** `./mvnw test -Dtest='RankService*,RankController*'`. Expected: FAIL.
- [ ] **Step 3: Implement.**
- [ ] **Step 4: Run** `./mvnw test`. Expected: all pass.
- [ ] **Step 5: Commit** `feat(ranks): name the accounts to reconnect in the at-risk warning`

---

### Task 6: Frontend: no day count, grace text, and the fix in each warning

**Files:**
- Modify:
  - `frontend/src/lib/api-schema.d.ts` (generated), `lib/rank-text.ts`, `lib/ranks.ts`
  - `features/ranks/text.ts`, `Ladder.tsx`
  - `features/home/RoadToLegend.tsx`, `features/home/text.ts`
- Test: `lib/rank-text.test.ts`, `features/ranks/Ladder.test.tsx`, `features/ranks/text.test.ts`, `lib/ranks.test.ts`, `features/home/text.test.ts`

**Interfaces:**
- Consumes: `RankView.graceDays` and the new `AtRiskView` fields (Tasks 4–5), through the generated types.
- Produces:
  - `atRiskFix(risk: AtRiskView, ladder: RankView[]): { text: string; links: { href: string; label: string }[] }` in `lib/rank-text.ts`
  - `graceSentences(ladder: RankView[]): string[]` in `features/ranks/text.ts`

Copy (exact):
- **Reconnect:** `Reconnect ${institutions} within ${days(n)} to keep ${rank}.`
  - `institutions` joins distinct institution names with `Intl.ListFormat` (conjunction).
  - Fall back to the account name when an institution name is missing.
  - One link per account, to `/accounts/${id}`, labelled `Reconnect ${institution or name}`.
- **APR:** `Enter the APR on your debt within ${days(n)} to keep ${rank}.`
- **History:** `${rank} needs more history to check. You have ${days(n)} before it drops.`
- **Amount** (unchanged from M4): the existing "$400 more … keeps Diamond" sentence.
- **How ranks work:**
  - `You reach a rank the day you meet it and every rank below it.`
  - `If you slip below one, you have ${days(g)} to get back.` (`g` is the most common grace)
  - one sentence per rank with a different grace: `${name} allows ${days(g)}.`
  - `If a bank needs reconnecting, its numbers can't be checked. Reconnect it or enter it by hand within the same days.`
  - The "right away" high-interest sentences are removed.

- [ ] **Step 1: Run** `cd frontend && npm run gen:api` with the backend from Task 5 running. Expected: `api-schema.d.ts` loses `earningDays`, `earnDays`, `dropDays` and gains `graceDays` and `accounts`.
- [ ] **Step 2: Write the failing tests:**
  - `rank-text.test.ts`:
    - `reconnectNamesEachInstitutionOnce`: two Chase accounts and one Amex → "Reconnect Chase and Amex within 9 days to keep Gold." with three links.
    - `reconnectFallsBackToAccountName`
    - `aprFix`
    - `historyFix`
    - `oneDayIsSingular`
  - `text.test.ts`: `graceSentencesNameLegendsThirtyDays`, `noRightAwaySentence`.
  - `Ladder.test.tsx`: the at-risk banner shows the reconnect sentence with a link to `/accounts/<id>`, and no element reads `Day 6 of 14`.
- [ ] **Step 3: Run** `npx vitest run`. Expected: FAIL. TypeScript also flags every remaining `earningDays` use.
- [ ] **Step 4: Implement.** Remove the "Day N of 14" helpers and the earning meter in `Ladder.tsx` and `RoadToLegend.tsx`. A rank above the held one always shows its percent or what's left. Render the fix links as real `<a>` elements via React Router `Link`, with visible focus.
- [ ] **Step 5: Run** `npx vitest run && npm run format && npm run lint && npx tsc -b`. Expected: all clean.
- [ ] **Step 6: Check by hand** against `design/images/01-desktop-home.png` and `10-desktop-ranks.png`, using `npm run dev` with the dev backend and a connection set to `needs_reconnect` via `psql`. The banner wording and links should match the copy above at desktop and phone widths.
- [ ] **Step 7: Commit** `feat(web): show grace periods and what to fix when a rank is at risk`

---

### Task 7: Scenario, demo replay, and docs

**Files:**
- Modify: `test/.../ranks/RankScenarioTest.java`, `test/.../demo/DemoSeederFullSizeTest.java` (story assertions only), `docs/design.md`, `CLAUDE.md` (Testing bullet)

**Interfaces:**
- Consumes: everything above. Produces nothing new.

- [ ] **Step 1: Rewrite `RankScenarioTest`** (`@SpringBootTest`, `MovableClock`, reading `GET /api/v1/ranks` after each step). Remove the Task 4 `@Disabled` marks. Steps:
  1. Day 1: setup. Add hand-entered accounts plus one linked cash account. The linked account is inserted with `jdbc` on an `active` connection synced today, because no provider is called. Mark the emergency fund, then unmark it → one `started` row.
  2. Day 2: emergency fund at $1,000.00 → Bronze at once (`earned`).
  3. Add a hand-entered card at 24% with a balance → still Bronze; Silver is `FAILED` and not earned. Pay it to zero → Silver at once.
  4. Give the card a balance again → `atRisk {rank: silver, causeRank: silver, daysLeft: 14}` on the first day.
  5. Pay it on day 5 → the warning is gone.
  6. Mark the linked account as the emergency fund. Then set its `connections.status = 'needs_reconnect'` and publish `AccountsChanged` → at risk with `reason reconnect_account` and that account in `accounts`. Convert it to manual and set a balance through the API → the warning is gone the same day (Review Focus 2).
  7. Stop evaluating for 10 days (advance the clock without running), then run → 10 skipped rows and no countdown change.
  8. Fail Silver for 14 evaluated days → `dropped` to Bronze.
  9. Fix it → `earned` Silver, `comeback: true`.
- [ ] **Step 2: Run** `./mvnw test -Dtest=RankScenarioTest`. Expected: PASS.
- [ ] **Step 3: Run the full-size replay:** `./mvnw test -Dtest=DemoSeederFullSizeTest -Ddemo.fullSize=true`. Expected: every budget met. Update the story assertion to the history the new rules produce (read it from the run, check that it's plausible for the demo person, and paste it in the report). Paste the timings and the `lastDays` query plan.
- [ ] **Step 4: Update the docs.**
  - `docs/design.md`: change the timing section's heading to "built Dec 2026". In "How ranks are evaluated (M4)", put "(replaced by Rank timing policies)" after each bullet it replaces: one qualifying rank per day, high-interest at once, 14 days for no APR, missed days repeat, and the day count.
  - `CLAUDE.md` Testing: "rank rules (grace periods, unverified data, stacking, drops, credit-card-as-debt)".
- [ ] **Step 5: Run everything:** `cd backend && ./mvnw spotless:apply && ./mvnw test` and `cd frontend && npx vitest run`. Expected: all green. Show the output.
- [ ] **Step 6: Commit** `test(ranks): walk the timing policies end to end and update the docs`
