# Ranks Scale With Spending Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Diamond, Master and Grandmaster stop measuring net worth. They measure what Legend counts, against 1×, 5× and 15× yearly spending. Platinum's low-rate-loan cover counts only the emergency fund beyond Gold's 3 months, not the brokerage.

**Architecture:**
- The four ranks from Diamond to Legend share one rule in `RankEvaluator`. That rule reads the Legend facts that already exist (`investedAssets`, `investedAssetsAverage`, `monthlySpendingWithoutDebtPayments`, `FactAccount.countsTowardLegend`) and multiplies spending by each rank's `spendingMultiple` from `ranks.json`.
- The 30-day average stays a single fact, so every rank on `rolling_average` must share one window.
- Platinum's cover becomes just the emergency fund beyond Gold's target.

**Builds on:** the residence-choice work, which now lives on `feature/legend-counts-other-property` (PR #48). This branch, `feature/ranks-scale-with-spending`, starts from there.

**Tech Stack:** Java 25, Spring Boot 4, JUnit, Testcontainers; React 19, Vitest.

**Spec:** `docs/design.md`, as decided Dec 11, 2026:
- the rank table rows for Diamond, Master and Grandmaster;
- "Diamond through Legend scale with your spending";
- "Diamond through Legend are smoothed";
- the stale-account line;
- "Low-rate debt you choose to keep doesn't block Platinum";
- "Rank steps from Diamond to Legend".

## Global Constraints

- **Multiples:** Diamond 1, Master 5, Grandmaster 15, Legend 25, stored as `"spendingMultiple"` params in `backend/src/main/resources/ranks/ranks.json`. No multiple is a constant in code.
- **Measure, Diamond to Grandmaster:**
  - `"measure": "rolling_average"`, `"windowDays": 30`, `"graceDays": 14`.
  - Legend keeps its own settings: `graceDays` 30, `rolling_average`, `windowDays` 30.
- **What counts:** the same as Legend. That means `investedAssets` today, or `investedAssetsAverage` when the rank is on `rolling_average` (the better of the two counts). The target is `monthlySpendingWithoutDebtPayments × 12 × multiple`.
- **Stale accounts:** a stale account affects a rank from Diamond to Legend only if it's `countsTowardLegend`.
- **Unknown spending:** with no spending history (`monthlySpendingWithoutDebtPayments` empty), each of the four is `UNVERIFIED` with locked reason `needs_spending_history`, the same as Legend today.
- **Nothing to count:** with no counted account and zero spending, the rank is not met. This is Legend's existing `somethingToCount` guard.
- **One shared window:** among Diamond to Legend, every rank on `rolling_average` must have the same `windowDays`, or `RankRules` fails to load with its usual incomplete-rules error. A rank on `current` reads today's value only.
- **Hints:** `choose_primary_residence` and `link_rental_loan` go on exactly one rank. That rank is the lowest of Diamond to Legend whose outcome isn't `MET`, or Legend if all four are met.
- **At-risk measure:** Diamond, Master and Grandmaster use `RiskMeasure.INVESTED_ASSETS`, the same as Legend.
- **Ladder `params`:** Diamond, Master and Grandmaster get the computed `target` added to their params, the same as Gold and Legend.
- **Platinum cover:** a low-rate loan (under `coverBelowApr`) is covered when the emergency fund minus Gold's target, floored at 0, is at least the low-rate balance. With no spending history there is no "beyond Gold", so the cover is 0. The brokerage never counts as cover, and a stale brokerage no longer affects Platinum.
- **Copy (verbatim):**
  - Requirement for Diamond to Legend, where `n` is `spendingMultiple`:
    - `n === 1`: `invest a year of your spending`
    - otherwise: `` `invest ${n} years of your spending` ``
    - either way, followed by `` ` (${money(target)})` `` when a target is known. This replaces Legend's "invest 25 times your yearly spending".
  - What these ranks are measured in (`where`): `"invested"` for Diamond to Legend.
  - Home's `emptyProperty`: "Your car, home, or valuables. They count toward net worth; a rental or second home also counts toward your rank."
  - Home's add-a-home `footer`: "Counts toward your net worth, and toward your rank if it's a rental or second home. You can override the estimate any time. Cars and other assets are entered by hand."
- Money is `BigDecimal`. Rank rules are test-first. Logic stays pure: data in, result out.

## Review Focus

1. **Someone who holds Diamond, but whose spending history drops below 2 complete months.** Diamond is unverified, not failed, so the 14-day grace applies rather than an instant drop. Pinned by `diamondUnverifiedWithoutSpending` (Task 2).
2. **A market dip.** Today's assets fall below 5× but the 30-day average is above it, so Master stays met. Pinned by `masterUsesTheBetterOfTodayAndTheAverage` (Task 2).
3. **A stale account Legend doesn't count** (the residence's mortgage, a car). Diamond isn't made unverified. A stale cash account does make Diamond unverified. Pinned by `diamondStalenessFollowsLegend` (Task 2).
4. **A user at Platinum with an unflagged property.** The residence hint shows once, on Diamond, not on all four ranks. Pinned by `residenceHintOnTheLowestUnmetRank` (Task 2).
5. **A low-rate loan with a big brokerage but little cash beyond 3 months.** It is no longer covered. Pinned by `brokerageNoLongerCovers` (Task 1).

---

### Task 1: Platinum's cover is the emergency fund only

**Files:**
- Modify:
  - `backend/src/main/java/com/rankedfinance/ranks/RankEvaluator.java`:
    - `coverPool` returns only the emergency fund beyond Gold's target.
    - The Platinum staleness comment and predicate no longer include the brokerage.
  - `ranks/RankFacts.java` and `ranks/RankFactsService.java`: delete the `brokerage` fact and its sum if nothing else reads it. Grep for it first.
- Test: `backend/src/test/java/com/rankedfinance/ranks/RankEvaluatorTest.java`. Update `RankFactsBuilder` and any `RankScenarioTest`/`RankEvaluatorInvariantsTest` cases that relied on brokerage cover.

- [ ] **Step 1: Write the failing tests** in `RankEvaluatorTest`:
  - `brokerageNoLongerCovers`: monthly spending 2,000, so Gold's target is 6,000. Emergency fund 8,000, brokerage 50,000, one 3% loan of 5,000. Platinum's debt part isn't met.
  - `emergencyFundBeyondGoldCovers`: the same, but with emergency fund 11,000 and no brokerage. The loan is covered.
  - `staleBrokerageDoesNotAffectPlatinum`: a stale investment account and a low-rate loan covered by the emergency fund. Platinum is decided by the numbers, not `UNVERIFIED`.
- [ ] **Step 2: Run** `cd backend && ./mvnw test -Dtest=RankEvaluatorTest`. Expected: FAIL.
- [ ] **Step 3: Implement.**
- [ ] **Step 4: Run** `./mvnw test`. Expected: PASS. Fix any scenario test that assumed brokerage cover, and say which ones in the report.
- [ ] **Step 5: Commit** `feat(ranks): count only the emergency fund as platinum cover`

### Task 2: Diamond, Master and Grandmaster measure what Legend counts

**Files:**
- Modify:
  - `backend/src/main/resources/ranks/ranks.json`: the three rows, with the values from Global Constraints. Replace `netWorth` with `spendingMultiple`.
  - `ranks/RankRules.java`:
    - Replace `netWorth(Rank)` with `int spendingMultiple(Rank)` for Diamond, Master, Grandmaster and Legend.
    - `checkPolicy` allows `CURRENT` or `ROLLING_AVERAGE` for all four.
    - Add the shared-window check.
    - Remove the old Legend-only `spendingMultiple()` if `spendingMultiple(Rank.LEGEND)` replaces it.
  - `ranks/RankFactsService.java`: compute `investedAssetsAverage` when any of the four is `ROLLING_AVERAGE`, over the shared window (today it checks Legend only). Delete the `netWorth` fact if nothing reads it after this task.
  - `ranks/RankEvaluator.java`: one method, `livable(Rank rank, RankFacts facts, RankRules rules)`, built from today's `legendStatus`, serves all four ranks.
    - The better-of-today-and-average check applies only when `rules.measure(rank) == ROLLING_AVERAGE`.
    - Hints are placed per Global Constraints, after all four statuses are known.
    - The old `netWorth(...)` status method goes.
  - `ranks/RiskMeasure.java`: Diamond, Master and Grandmaster map to `INVESTED_ASSETS`. Drop `NET_WORTH` if it's unused.
  - `ranks/RankService.java` (`params`): add `target` for Diamond, Master, Grandmaster, Gold and Legend.
- Test:
  - `RankEvaluatorTest`, `RankRulesTest` (or wherever the rules loading is tested), `RankFactsServiceTest`, `RankControllerTest`.
  - Update every existing Diamond/Master/Grandmaster net-worth case in `RankEvaluatorTest`, `RankScenarioTest`, `RankEvaluatorInvariantsTest`, `RankServiceTest` and the builders to the new measure. Keep what each test was checking (stacking, drops, grace), and change only the numbers that set it up.

**Interfaces:**
- Consumes: `LegendAssets`, plus `FactAccount.countsTowardLegend`, `unchosenPropertyId` and `unlinkedRentalId` (from #48 and residence-choice).
- Produces: `RankRules.spendingMultiple(Rank)`.

- [ ] **Step 1: Write the failing tests:**
  - `RankEvaluatorTest`. All amounts use monthly spending without debt payments of 2,000, so yearly spending is 24,000.
    - `diamondAtOneYearOfSpending`: invested 24,000 meets Diamond; 23,999.99 doesn't.
    - `masterAtFiveYears`: invested 120,000 meets Master.
    - `grandmasterAtFifteenYears`: invested 360,000 meets Grandmaster.
    - `homeEquityNoLongerCounts`: net worth 500,000 that is all residence equity, with invested 0. Diamond isn't met.
    - `diamondUnverifiedWithoutSpending`: empty spending gives Diamond `UNVERIFIED` with `needs_spending_history`.
    - `masterUsesTheBetterOfTodayAndTheAverage`: today 110,000 and average 121,000 meets Master.
    - `diamondStalenessFollowsLegend`:
      - a stale `FactAccount` with `countsTowardLegend` false leaves Diamond decided by the numbers;
      - one with `countsTowardLegend` true gives `UNVERIFIED` with `reconnect_account`.
    - `residenceHintOnTheLowestUnmetRank`: `unchosenPropertyId` P, with Diamond not met. Only Diamond carries `choose_primary_residence` and P. With all four met, only Legend carries it.
  - `RankRulesTest`, `rollingWindowsMustMatch`: rules where Diamond has `windowDays` 30 and Legend has 60 fail to load. Rules where all are 30 load. Rules where Diamond is `current` load.
  - `RankControllerTest`: the Diamond entry's `params` has `spendingMultiple` "1" and a `target`.
- [ ] **Step 2: Run** `cd backend && ./mvnw test -Dtest='RankEvaluatorTest,RankRulesTest,RankControllerTest'`. Expected: FAIL.
- [ ] **Step 3: Implement.**
- [ ] **Step 4: Run** `./mvnw test`. Expected: PASS, with the existing rank tests updated as described above.
- [ ] **Step 5: Commit** `feat(ranks)!: diamond to grandmaster scale with spending like legend`. The footer is `BREAKING CHANGE: Diamond, Master and Grandmaster no longer use net worth; a held rank can drop after this release.`

### Task 3: Ladder and Home copy

**Files:**
- Modify:
  - `frontend/src/lib/rank-text.ts`: the requirement text for `diamond`, `master`, `grandmaster` and `legend`, and `where`, per Global Constraints. Remove the net-worth default branch if nothing reaches it.
  - `frontend/src/features/home/text.ts`: `emptyProperty` and the add-a-home `footer`
- Test: `frontend/src/lib/rank-text.test.ts`

- [ ] **Step 1: Write the failing tests** in `rank-text.test.ts`:
  - `diamondAsksForAYear`: a Diamond rank with params `{spendingMultiple: "1", target: "24000.00"}` reads "invest a year of your spending ($24,000.00)". Use the existing `money` formatting, whatever its exact output.
  - `masterAsksForFiveYears`: "invest 5 years of your spending …".
  - `diamondAtRiskIsInvested`: the at-risk line for Diamond says "invested", not "in net worth".
  - Update the existing Legend requirement test to "invest 25 years of your spending …".
- [ ] **Step 2: Run** `cd frontend && npx vitest run src/lib/rank-text.test.ts`. Expected: FAIL.
- [ ] **Step 3: Implement.**
- [ ] **Step 4: Run** `cd frontend && npx vitest run && npx tsc --noEmit -p . && npm run format && npm run lint`. Expected: all pass.
- [ ] **Step 5: Commit** `feat(web): describe diamond to legend in years of spending`
