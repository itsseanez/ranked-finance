# Rank Projections Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Every rank you haven't reached shows an estimated date ("around April 2027"), or "Not at your current pace". The date is computed in code from real history.

**Architecture:**
- **A pure class does the math.** `ranks/RankProjection` turns a starting value, a target and a monthly pace (plus an optional growth rate) into the number of months to reach the target. It then stacks the results up the ladder.
- **A small service gathers the paces.** `ranks/RankPaceService` reads month-end balances and monthly investment additions from existing tables.
- **`RankService` puts them on each `RankView`.**
- **The frontend shows them** on the Ladder and on Home's Road to Legend band.

**Tech Stack:** Java 25, Spring Boot 4, `JdbcClient`, JUnit with Testcontainers; React 19, Vitest.

**Spec:** `docs/design.md`, under "Rank steps from Diamond to Legend": "Projected dates" and "Every rank you haven't reached shows an estimated date" (Dec 11, 2026). The mockups `design/images/01-desktop-home.png` show "around Dec 8 at your pace" and "Around April 2027".

## Global Constraints

- **History window:**
  - The last 6 complete calendar months in the user's time zone.
  - At least 2 complete months are needed, or the projection is `unknown`.
  - A month's value is the balance on its last day, from `balance_snapshots` through the existing `RankFactsRepository.balancesByDay`.
- **Pace per measure:** the average monthly change over the window, which is (last month-end minus first month-end) divided by the months between them.
  - **Bronze and Gold:** the emergency fund balance (sum of `emergency_fund` cash accounts), moving up toward the target.
  - **Silver:** the total balance of debts over `maxApr`, moving down toward 0.
  - **Platinum, debt part:** the total of the debts in Platinum's way (the evaluator's `debtsInTheWay`), moving down toward 0.
  - **Platinum, investing part:**
    - Met if the last complete month met the investing share.
    - Otherwise the earliest date is the last day of the current month.
    - If there's no income history, it's `unknown`.
  - **Diamond through Legend:** start from today's `investedAssets` (the Legend measure).
    - **Monthly additions** = the average monthly investment additions (`RankFactsRepository.investedByDay`, summed per month) + the average monthly change in cash plus rental equity.
    - **Each projected month:** investment balances grow by `(1 + annualGrowth)^(1/12) − 1`, then the additions are added.
    - **The target** is today's target (spending is held constant).
    - **Growth rate:** `annualGrowth` is `"0.05"`, stored as a new Legend param in `ranks.json`, never a constant in code. It applies only to the investment, retirement, HSA and crypto part.
- **Outcome per rank:**
  - `reached`: met today, so no date.
  - `projected`: with `projectedOn`, a `LocalDate`.
  - `no_pace`: the pace is ≤ 0 toward the target, or the target is beyond 600 months.
  - `unknown`: too little history, or the target is unknown.
- **Stacking:**
  - A rank's `projectedOn` is the latest of its own and every lower rank's.
  - If any lower rank is `no_pace` or `unknown`, this rank takes that outcome too. `no_pace` wins over `unknown`.
- **Dates:**
  - From today in the user's time zone, plus the whole months needed, rounded up, landing on the same day of the month.
  - Iron is always `reached` or `unknown`.
- **Display:**
  - Within 90 days of today: "around Dec 8"; beyond that: "around April 2027". The text says "Around" where it starts a sentence.
  - Diamond through Legend dates get the note "assumes about 5% a year after inflation", built from `annualGrowth`.
  - `no_pace` shows "Not at your current pace". `unknown` shows nothing.
- **Rules:**
  - Money is `BigDecimal`. Projections never affect a rank's outcome. The API change is additive to v1.
  - Every SQL statement runs in at least one test against real Postgres.
  - Rank math is test-first and pure: data and the date go in, a result comes out.
  - No `now()` inside logic: pass `LocalDate today`.

## Review Focus

1. **A pace that is positive but tiny** (e.g. $1 a month toward $1M) must be `no_pace`, not a date centuries away. Pinned by `beyondFiftyYearsIsNoPace` (Task 1).
2. **A debt that's growing** (a negative paydown) is `no_pace`, and so are the ranks above it. Pinned by `aGrowingDebtStopsTheLadder` (Task 1).
3. **Growth alone reaching the target**, with zero additions but invested money, still projects a date, while zero additions and zero invested money is `no_pace`. Pinned by `growthAloneCanReachTheTarget` (Task 1).
4. **A user who joined last month** (fewer than 2 complete months) gets `unknown`, not a crash and not a date. Pinned by `tooLittleHistoryIsUnknown` (Task 2).
5. **The `/ranks` response stays fast with 10 years of data.** The pace service reads only the last 7 month-ends, never full history. Pinned by `readsOnlyTheWindow` (Task 2), which asserts the query's date range.

---

### Task 1: The projection math

**Files:**
- Create: `backend/src/main/java/com/rankedfinance/ranks/RankProjection.java`, `backend/src/test/java/com/rankedfinance/ranks/RankProjectionTest.java`

**Interfaces:**
- Produces:

  ```java
  enum ProjectionOutcome { REACHED, PROJECTED, NO_PACE, UNKNOWN }
  record Projection(ProjectionOutcome outcome, LocalDate projectedOn) {}
  final class RankProjection {
      /** Months until value reaches target at a steady monthly pace (negative pace for a debt falling to 0 is passed as a positive "toward" pace). Empty when not reachable within 600 months. */
      static OptionalInt monthsAtPace(BigDecimal value, BigDecimal target, BigDecimal pacePerMonth);
      /** Months for Diamond..Legend: invested grows at annualGrowth and the other part does not; both get their monthly additions. Empty when not reachable within 600 months. */
      static OptionalInt monthsWithGrowth(BigDecimal invested, BigDecimal other, BigDecimal investedAdditions, BigDecimal otherAdditions, BigDecimal annualGrowth, BigDecimal target);
      /** Applies stacking up the ladder (Rank order) and turns months into dates from today. */
      static Map<Rank, Projection> stack(Map<Rank, Projection> own, LocalDate today);
  }
  ```

- [ ] **Step 1: Write the failing tests** (plain JUnit):
  - `monthsAtPace(1000, 9000, 1000)` returns 8.
  - `monthsAtPace(1000, 9000, 1500)` returns 6, because 5.33 rounds up.
  - A value already at or above the target returns 0.
  - `pace ≤ 0` returns empty.
  - `beyondFiftyYearsIsNoPace`: `monthsAtPace(0, 1000000, 1)` returns empty.
  - `growthAloneCanReachTheTarget`:
    - `monthsWithGrowth(invested 100000, other 0, additions 0, 0, growth 0.05, target 110000)` is present and about 24 months, within a tolerance of ±1.
    - With invested 0 and additions 0, it returns empty.
  - `stack`:
    - Own projections Gold in 6 months and Platinum in 3 months give Platinum's date = Gold's date.
    - `aGrowingDebtStopsTheLadder`: Silver `NO_PACE` makes Gold through Legend all `NO_PACE`.
    - A lower `UNKNOWN` makes higher ranks `UNKNOWN`, unless one of them is already `NO_PACE`.
    - `REACHED` ranks don't hold anything back.
    - Dates are `today.plusMonths(n)`.
- [ ] **Step 2: Run** `cd backend && ./mvnw test -Dtest=RankProjectionTest`. Expected: FAIL (no class).
- [ ] **Step 3: Implement.** `monthsWithGrowth` simulates month by month up to 600 months. Use `BigDecimal` with `MathContext.DECIMAL64`. The monthly rate is `(1+g)^(1/12)−1`, computed with `Math.pow` on the double value of `g` and then turned back into a `BigDecimal` at 10 decimal places. This is a projection estimate, not money math on balances, and the note in the code says so.
- [ ] **Step 4: Run** the tests. Expected: PASS.
- [ ] **Step 5: Commit** `feat(ranks): project when each rank would be reached`

### Task 2: Paces from real history

**Files:**
- Create: `backend/src/main/java/com/rankedfinance/ranks/RankPaceService.java`, `backend/src/test/java/com/rankedfinance/ranks/RankPaceServiceTest.java` (Testcontainers, the same base as `RankFactsServiceTest`)
- Modify: `ranks/RankFactsRepository.java`, only if a month-end query is cheaper than `balancesByDay` over 7 months. Otherwise reuse `balancesByDay(userId, from, to)` and pick each month's last day.
- Modify: `backend/src/main/resources/ranks/ranks.json`, adding `"annualGrowth": "0.05"` to Legend's params, and `ranks/RankRules.java`, adding `BigDecimal annualGrowth()` (missing → the usual incomplete-rules failure).

**Interfaces:**
- Consumes: `RankProjection` (Task 1); `RankFacts` for today; `LegendAssets` for which accounts count; `RankEvaluator`'s debts-in-the-way logic (make a package-private static helper if it isn't one already).
- Produces: `Map<Rank, Projection> project(UUID userId, RankFacts today, RankResult todayResult, LocalDate today)`.

- [ ] **Step 1: Write the failing tests** (real Postgres, seeded with `AccountBuilder` and snapshots):
  - `emergencyFundPace`: emergency fund month-ends of 2,000, 3,000, 4,000 and 5,000 over 4 complete months, against a Gold target of 9,000. The result is `PROJECTED`, 4 months from today.
  - `tooLittleHistoryIsUnknown`: one complete month of snapshots gives every unreached rank `UNKNOWN`.
  - `readsOnlyTheWindow`: snapshots 3 years old don't change the pace, and the query's `from` date is ≥ today minus 7 months. Assert this through the results: put a large old snapshot outside the window and check the pace is unchanged.
  - `reachedRanksHaveNoDate`: a met Bronze gives `REACHED`.
- [ ] **Step 2: Run** `./mvnw test -Dtest=RankPaceServiceTest`. Expected: FAIL.
- [ ] **Step 3: Implement** per Global Constraints.
- [ ] **Step 4: Run** `./mvnw test`. Expected: PASS.
- [ ] **Step 5: Commit** `feat(ranks): measure each rank's pace from the last six months`

### Task 3: Projections on the API

**Files:**
- Modify: `ranks/RankView.java`, adding `String projection` (`"reached"`, `"projected"`, `"no_pace"`, `"unknown"`) and `LocalDate projectedOn` (nullable), after `graceDays`.
- Modify: `ranks/RankService.java`, which calls `RankPaceService.project` once per request and fills both fields.
- Test: `RankControllerTest`. For a seeded owner with emergency fund history, the Gold entry has `"projection":"projected"` and a `projectedOn` date. Every reached rank has `"projection":"reached"`.

- [ ] **Step 1: Write the failing test.** **Step 2: Run**, expect FAIL. **Step 3: Implement.** **Step 4: Run** `./mvnw test`, expect PASS. **Step 5: Commit** `feat(ranks): add projected dates to the ranks api`

### Task 4: Show the dates

**Files:**
- Run `cd frontend && npm run gen:api` with the backend running.
- Modify: `frontend/src/lib/rank-text.ts`, adding `projectionText(rank: RankView, today: Date, timeZone: string): string | null` per the Display line. It uses `Intl.DateTimeFormat` with `{ month: "short", day: "numeric" }` within 90 days and `{ month: "long", year: "numeric" }` beyond that. Diamond through Legend get the assumption note, built from Legend's `annualGrowth` param.
- Modify:
  - `frontend/src/features/ranks/Ladder.tsx`: under each unreached rank's description, a line with the projection text.
  - `frontend/src/features/home/RoadToLegend.tsx`: the in-progress detail ends with "around Dec 8 at your pace", and the "After that" box shows "Around April 2027".
- Test: `frontend/src/lib/rank-text.test.ts`:
  - `nearDatesShowTheDay`: 40 days out gives "around Jan 20".
  - `farDatesShowTheMonth`: 200 days out gives "around June 2027".
  - `noPaceSaysSo`: gives "Not at your current pace".
  - `unknownShowsNothing`: gives null.
  - `diamondNamesTheAssumption`: includes "assumes about 5% a year after inflation".
- [ ] **Step 1: Write the failing tests.** **Step 2: Run** `npx vitest run src/lib/rank-text.test.ts`, expect FAIL. **Step 3: Implement.** **Step 4: Run** `npx vitest run && npx tsc --noEmit -p . && npm run format && npm run lint`, expect all pass. **Step 5: Browser check** with the demo seed: each unreached rank on Ranks shows a date or "Not at your current pace", and the dates rise up the ladder. If you can't sign in, say so. **Step 6: Commit** `feat(web): show when each rank would be reached`
