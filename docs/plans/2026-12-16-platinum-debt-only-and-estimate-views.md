# Platinum Is Debt Only, and Three Estimate Views — Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Build the two rank changes decided Dec 12, 2026 (#57). Platinum stops asking for 15% of income invested and becomes debt only. Projected dates on Plan, Ranks, and Home use one of three estimate views (conservative 5%, standard 7%, generous 9% a year after inflation), switched with a toggle on the Ranks page. The choice is saved per user, and Plan and Home follow it.

**Architecture:**
- **Two PRs, in order.** Part 1 (`feature/platinum-debt-only`, Tasks 1–4) removes the investing rule end to end. Part 2 (`feature/estimate-views`, Tasks 5–9) branches from `main` after Part 1 merges, because both touch `RankPaceService`, `PlanService`, and `lib/rank-text.ts`.
- **Part 1 deletes rather than disables.** Nothing else reads Platinum's investing window, so `RankFacts.HabitWindow`, `investedShare`, the `Parts` progress, the `calendar_month` / `rolling_ratio` measures, and the `invest_share` plan step all go. `RankFactsRepository.investedByDay` and `monthlyContributions` stay: Diamond–Legend's pace and the plan's growing assets still use them.
- **Part 2: the rates are data, the choice is a user column.** `ranks.json` carries the three rates on Legend, replacing `annualGrowth`. The choice is `users.estimate_view`, so it follows the user across browsers, and the server reads it when it computes dates. The API never takes a rate or a view as a query parameter. The choice travels in `RankToday`, so the pace fallback and the plan's waterfall always use the same rate.
- `EstimateView` lives in `user`: `ranks` and `plan` already depend on `user`, and `user` depends on neither, so `ModularityTest` stays green.

**Tech Stack:** as in M5a. No new dependencies.

**Spec:**
- `docs/design.md`, "Decided Dec 12, 2026, not built yet" (under the Platinum rules). **It rules wherever older lines disagree**: the 15% rule in the rank table, "Position and behavior are measured differently", "Platinum's 15% needs income", "Rank steps are personalized", "Projected dates", "Platinum's investing part", "The waterfall's assumptions", and the income lines under "How the numbers are read".
- `docs/plans/2026-12-11-m5a-plan-steps.md`, for the plan's step and waterfall rules this changes.
- `CLAUDE.md`, "Rules that must not break": rank thresholds are data; plans may use estimates, ranks use only real numbers.

## Global Constraints

- **Platinum** is met when `RankEvaluator.platinumDebt(...)` is empty: all non-mortgage debt paid off, or under `coverBelowApr` and covered. Nothing about income or investing. Its stale and `enter_apr` handling stays as it is today.
- **Platinum's row in `ranks.json`:** `"measure": "current"`, `"params": { "coverBelowApr": "5.000" }`. `RankRules.checkPolicy` allows only `CURRENT` for Platinum.
- **Platinum's progress** is `Remaining(count, amount)`, the same shape Silver uses. The `parts` kind leaves the API. The API is pre-1.0 (not public until API tokens), so changing `/api/v1` in place is allowed.
- **Lost lockedReasons:** `needs_income` and `needs_investing_history` are removed from the evaluator, the plan, and the frontend text.
- **The plan's waterfall** reserves nothing for investing. Once Platinum's steps are done, all free money flows on to Diamond through Legend.
- **Rates in `ranks.json`,** on Legend, replacing `annualGrowth`: `"conservativeGrowth": "0.05"`, `"standardGrowth": "0.07"`, `"generousGrowth": "0.09"`. `RankRules` fails loudly ("The rank definitions are incomplete.") when one is missing, at or below `-1`, or when they aren't in order (conservative ≤ standard ≤ generous).
- **`EstimateView`:** `CONSERVATIVE`, `STANDARD`, `GENEROUS`. API keys `conservative`, `standard`, `generous`. `STANDARD` is the default.
- **Estimates never touch a rank.** The view changes only `Projection` dates. Rank outcomes, held rank, risk, and stored rank days are identical under every view.
- **Date note copy:** `assumes 7% a year investment return, after inflation (standard)`. The percent and view name come from the chosen view.
- **The toggle** is one `SegmentedControl`, ordered worst case to best: `Conservative · 5%`, `Standard · 7%`, `Generous · 9%`, with the percent from the API. Legend: `Estimated dates`.
  - **On the Ranks page** (`features/ranks/text.ts`), it sits on the same row as the Ladder / How you compare tabs, pushed to the right. It wraps below them at phone width. It has no help paragraph; its accessible description is `Worst case to best. Your rank never uses an estimate.`
  - **Choosing saves the choice.** Plan and Home follow it.
  - **Not on the Settings page.** Settings gets its full set of settings in a separate piece of work.
- **Writes** take `UserWriteLock.lock(userId)` and are scoped by `user_id`. Errors are Problem Details with `validation_failed` for a bad field and no new `ErrorCode`.
- **Speed:** `GET /api/v1/ranks` stays ≤ 100 ms and `GET /api/v1/plan` ≤ 150 ms at full demo size. The view is one more column on a user read that already happens, not a new query per rank.
- **Migration:** one new file, the next free number (V30 at the time of writing; if 5R-a's migration lands first, take the one after it).

## Review Focus

1. **A user with no income and no debt** (retired, or living on savings). Was "needs income", now Platinum must simply be met. Pinned in Task 2: `platinumIsMetWithNoIncome`.
2. **An existing database whose `rank_definitions` row still says `calendar_month` and `investedShare`.** Startup must rewrite it from `ranks.json` before anything reads the rules. Rank evaluation must not throw on the old measure name. Pinned in Task 2: `startupReplacesTheOldPlatinumRow` (`RankDefinitionsTest`).
3. **A held Platinum that was at risk only because of investing.** Its at-risk state must clear on the next evaluation, with no drop. Pinned in Task 2: `investingNoLongerPutsPlatinumAtRisk` (`RankServiceTest`).
4. **Switching the view must not change a rank.** Only dates move, and generous is never later than standard, which is never later than conservative. Pinned in Task 7: `theViewChangesDatesNotRanks` and `datesOrderByView`.
5. **An unknown or missing view sent to the API** (`"aggressive"`, `null`, `""`) gets a 400 `validation_failed` on `estimateView` and changes nothing. Pinned in Task 6: `unknownViewIsRejected`.

---

## File Structure

```
backend/src/main/resources/ranks/ranks.json                       (Platinum row; Legend's three rates)
backend/src/main/resources/db/migration/V30__estimate_view.sql

backend/src/main/java/com/rankedfinance/
  ranks/  RankRules  Measure  RankEvaluator  RankResult  ProgressView  RankFacts  RankFactsService
          RankPaceService  RankService  RankToday  RanksResponse  EstimatesView (new)
  plan/   PlanSteps  PlanStep  PlanViews  PlanStepView  PlanService  PlanWaterfall
  user/   EstimateView (new)  UserRepository  MeController  MeResponse  EstimateViewRequest (new)

frontend/src/
  lib/rank-text.ts  lib/plan-text.ts  lib/ranks.ts  lib/estimates.ts (new)
  features/ranks/text.ts  features/plan/text.ts
  features/ranks/EstimateToggle.tsx (new)  features/ranks/RanksPage.tsx
docs/design.md
```

---

## Part 1: Platinum is debt only (`feature/platinum-debt-only`)

### Task 1: The plan drops the investing step

The plan goes first because it consumes the ranks types that Task 2 deletes.

**Files:**
- Modify: `plan/PlanSteps.java`, `plan/PlanStep.java` (doc), `plan/PlanViews.java`, `plan/PlanStepView.java`, `plan/PlanService.java`, `plan/PlanWaterfall.java`
- Test: `plan/PlanStepsTest.java`, `plan/PlanWaterfallTest.java`, `plan/PlanServiceTest.java`

**Interfaces:**
- `PlanWaterfall.WaterfallInputs` loses `investingMetLastMonth` and `investedShare`: `(Optional<FreeMoney> free, BigDecimal growingAssets, BigDecimal otherLivable, BigDecimal monthlyContributions, BigDecimal annualGrowth)`.
- `PlanStepView` loses `investedShareLastMonth`. `PlanViews` stops taking `Optional<HabitWindow>`.
- `PlanService` stops reading `today.facts().investing()` and `rules.investedShare()`. It still reads `rules.annualGrowth()` until Task 7.

- [ ] **Step 1: Write the failing tests:**
  - `PlanStepsTest.platinumIsOnlyItsDebtSteps`: a user with one 6.9% loan has Platinum steps `[platinum:pay_off_debt:<id>]`, `partCount` 1, and no `invest_share` step anywhere in the route.
  - `PlanWaterfallTest.nothingIsReservedAfterPlatinum`: Platinum's last debt is done in month 3, free money is 1,000, and Diamond needs 5,000 more with growth 0. Diamond lands in month 8 (all 1,000 a month goes on).
  - Delete `investingIsDoneTheMonthItsTurnComes` and every `invest_share` / `needs_income` case. Update the remaining `WaterfallInputs` constructions.
- [ ] **Step 2: Run** `cd backend && ./mvnw test -Dtest='Plan*Test'`. Expected: FAIL (still an `invest_share` step; still a reserve).
- [ ] **Step 3: Implement.** Remove the `invest_share` branch in `PlanSteps`, the reserve in `PlanWaterfall`, and the now-unused inputs.
- [ ] **Step 4: Run** `./mvnw verify`. Expected: PASS.
- [ ] **Step 5: Commit** `feat(plan): drop the invest 15% step and the waterfall's investing reserve`

---

### Task 2: Platinum's rule is debt only

**Files:**
- Modify: `ranks.json`, `ranks/RankRules.java`, `ranks/Measure.java`, `ranks/RankEvaluator.java`, `ranks/RankResult.java`, `ranks/ProgressView.java`, `ranks/RankFacts.java`, `ranks/RankFactsService.java`, `ranks/RankPaceService.java`
- Test: `RankEvaluatorTest`, `RankEvaluatorInvariantsTest`, `RankRulesTest`, `RankDefinitionsTest`, `RankFactsServiceTest`, `RankFactsBuilder`, `RankPaceServiceTest`, `RankServiceTest`

**Interfaces:**
- `RankFacts` loses `investing` (and the nested `HabitWindow`). `RankRules` loses `investedShare()`. `Measure` loses `CALENDAR_MONTH` and `ROLLING_RATIO`. `RankEvaluator` loses `NEEDS_INCOME`, `NEEDS_INVESTING_HISTORY`, and `investedEnough`. `RankResult.Parts` goes.
- `RankFactsService.Context` stops loading Platinum's window. `investedByDay` is still loaded where `RankPaceService` needs it.
- `RankPaceService`: Platinum's own projection is its debt part only. `investingFloor` and `raiseToFloor` go.

- [ ] **Step 1: Write the failing tests:**
  - `RankEvaluatorTest.platinumIsMetWithNoIncome` (Review Focus 1): no debts, no income, nothing invested gives `MET`, progress `Remaining(0, 0.00)`, no `lockedReason`.
  - `RankEvaluatorTest.platinumIgnoresInvesting`: one uncovered 6% loan of 4,000.00 gives `FAILED`, `Remaining(1, 4000.00)`, whatever was invested.
  - `RankDefinitionsTest.startupReplacesTheOldPlatinumRow` (Review Focus 2): insert Platinum as `calendar_month` with `investedShare`, run the startup load, then `rules()` gives `measure(PLATINUM) == CURRENT` and `params(PLATINUM)` has only `coverBelowApr`.
  - `RankRulesTest.platinumAcceptsOnlyCurrent`: `withMeasure(PLATINUM, ROLLING_AVERAGE, 30)` throws.
  - `RankServiceTest.investingNoLongerPutsPlatinumAtRisk` (Review Focus 3): held Platinum, no debt, and stored days where Platinum failed. After today's evaluation, `atRisk` is null and Platinum is still held.
  - `RankPaceServiceTest.platinumDateIsItsDebtPart`: debts falling 500 a month from 1,500 put Platinum at `today.plusMonths(3)`, with no end-of-month floor.
  - Delete the investing, `needs_income`, `needs_investing_history`, and `Parts` cases. Drop `investing(...)` from `RankFactsBuilder`.
- [ ] **Step 2: Run** `./mvnw test -Dtest='Rank*Test'`. Expected: FAIL.
- [ ] **Step 3: Implement.** Change `ranks.json`, then follow the compiler.
- [ ] **Step 4: Run** `./mvnw verify`. Expected: PASS, including `ModularityTest` and `DemoSeederTest`.
- [ ] **Step 5: Commit** `feat(ranks)!: platinum is debt only, without the 15% investing rule`

---

### Task 3: The web without the investing rule

**Files:**
- Modify: `lib/api-schema.d.ts` (generated), `lib/rank-text.ts`, `lib/plan-text.ts`, `lib/ranks.ts` (the `parts` type, if declared there), `features/ranks/text.ts`, `features/plan/text.ts`
- Test: `lib/rank-text.test.ts`, `lib/ranks.test.ts`, `features/plan/text.test.ts`, `features/home/text.test.ts`, `features/home/RoadToLegend.test.tsx`

- [ ] **Step 1: Regenerate:** `cd frontend && npm run gen:api` (backend running on :8080). `npx tsc -b` now fails on every `parts`, `invest_share`, `investedShareLastMonth`, `investedShare`, `needs_income`, and `needs_investing_history` use. That list is the work.
- [ ] **Step 2: Update the tests:**
  - Platinum's requirement reads `pay off debt besides your mortgage`.
  - Platinum's ladder line reads `Only a mortgage left`.
  - Platinum's progress uses the same remaining-debt text as Silver.
  - Delete the `parts`, `invest_share`, and the two lockedReason cases.
- [ ] **Step 3: Implement** until the tests pass.
- [ ] **Step 4: Verify:** `npx vitest run && npx tsc -b && npm run format && npm run lint && npm run build`. Expected: all pass.
- [ ] **Step 5: Commit** `feat(web): show platinum as debt only`

---

### Task 4: Design doc and browser check for Part 1

- [ ] **Step 1: Update `docs/design.md`:**
  - Move the Platinum bullet out of "Decided Dec 12, 2026, not built yet" into the rules as built (dated Dec 12, 2026).
  - Rewrite the rank table's Platinum row.
  - Delete or rewrite every 15% line listed under **Spec** above. The income definition stays wherever "Money free for your plan" uses it.
  - Leave the estimate-views bullet under "not built yet".
- [ ] **Step 2: Browser check (with the maintainer, not a subagent):**
  - The demo person's Ranks page: Platinum reads as debt only.
  - The Plan page has no investing step, and Diamond's date moved earlier.
  - Home's band and Account detail still load.
  - Dark mode and phone width.
- [ ] **Step 3: Commit** `docs(ranks): record platinum as debt only`, then superpowers:requesting-code-review (check CLAUDE.md "Security" and "Rules that must not break" first), and open the PR `feat(ranks)!: platinum is debt only, without the 15% investing rule`.

---

## Part 2: Three estimate views (`feature/estimate-views`, from `main` after Part 1 merges)

### Task 5: The three rates as data

**Files:**
- Create: `user/EstimateView.java`
- Modify: `ranks.json`, `ranks/RankRules.java`, `ranks/RankPaceService.java`, `plan/PlanService.java`
- Test: `ranks/RankRulesTest.java`, `ranks/RankDefinitionsTest.java`

**Interfaces:**
- `public enum EstimateView { CONSERVATIVE, STANDARD, GENEROUS; public String key(); public static Optional<EstimateView> of(String key); }`. `key()` is the lowercase name. `of` gives empty for null or unknown input, never throws.
- `RankRules`: `public BigDecimal annualGrowth(EstimateView view)` replaces `annualGrowth()`.
- Until Task 7, `RankPaceService` and `PlanService` call `annualGrowth(EstimateView.STANDARD)`, so dates don't change in this task.

- [ ] **Step 1: Write the failing tests** (`RankRulesTest`):
  - `shippedRatesAreFiveSevenNine`: `shipped().annualGrowth(CONSERVATIVE/STANDARD/GENEROUS)` equals `0.05`, `0.07`, `0.09`.
  - `aMissingRateFailsLoudly`: one test for each of the three params.
  - `ratesOutOfOrderFailLoudly`: conservative `0.08` with standard `0.07`.
  - `aRateAtMinusOneFailsLoudly`: the existing `-1` case, moved onto `generousGrowth`.
  - Remove `annualGrowth` from `TestRankRules` callers and rewrite the existing growth cases onto the views.
- [ ] **Step 2: Run** `./mvnw test -Dtest='RankRulesTest,RankDefinitionsTest'`. Expected: FAIL.
- [ ] **Step 3: Implement.**
- [ ] **Step 4: Run** `./mvnw verify`. Expected: PASS. Every pace and plan test that pinned 7% still passes unchanged.
- [ ] **Step 5: Commit** `feat(ranks): store conservative, standard, and generous growth rates`

---

### Task 6: Saving the choice

**Files:**
- Create: `V30__estimate_view.sql`, `user/EstimateViewRequest.java`
- Modify: `user/UserRepository.java`, `user/MeController.java`, `user/MeResponse.java`
- Test: `user/UserRepositoryTest.java`, `user/MeControllerTest.java`

**Interfaces:**
- Migration: `alter table users add column estimate_view text not null default 'standard' check (estimate_view in ('conservative', 'standard', 'generous'));`
- `UserRepository`: `public EstimateView estimateView(UUID userId)` and `public void updateEstimateView(UUID userId, EstimateView view)`.
- `MeResponse` gains `String estimateView`.
- `PUT /api/v1/me/estimate-view`, body `record EstimateViewRequest(String estimateView)`, returns 204.

- [ ] **Step 1: Write the failing tests:**
  - `UserRepositoryTest.estimateViewDefaultsToStandardAndCanBeSet`.
  - `MeControllerTest.setsTheEstimateView`: PUT `generous` gives 204, then `GET /me` has `estimateView: "generous"`.
  - `MeControllerTest.unknownViewIsRejected` (Review Focus 5): `"aggressive"`, `null`, and `""` each give 400 with `validation_failed` on `estimateView`, and the stored view stays `standard`.
  - `MeControllerTest.estimateViewNeedsSignInAndCsrf`: 401 without a session, 403 without the CSRF token.
- [ ] **Step 2: Run** `./mvnw test -Dtest='UserRepositoryTest,MeControllerTest'`. Expected: FAIL.
- [ ] **Step 3: Implement.** The PUT takes `UserWriteLock.lock(userId)` first.
- [ ] **Step 4: Run** `./mvnw verify`. Expected: PASS.
- [ ] **Step 5: Commit** `feat(user): save the estimate view per user`

---

### Task 7: Dates follow the chosen view

**Files:**
- Create: `ranks/EstimatesView.java`
- Modify: `ranks/RankToday.java`, `ranks/RankService.java`, `ranks/RankPaceService.java`, `ranks/RanksResponse.java`, `plan/PlanService.java`
- Test: `ranks/RankServiceTest.java`, `ranks/RankPaceServiceTest.java`, `plan/PlanServiceTest.java`

**Interfaces:**
- `RankToday` gains a last component, `EstimateView estimateView`. `RankService.today()` reads it with `UserRepository.estimateView`.
- `RankPaceService.project(UUID userId, RankFacts facts, RankResult result, LocalDate today, BigDecimal annualGrowth)`. `RankService` passes `rules.annualGrowth(today.estimateView())`. `PlanService` passes the same rate into `WaterfallInputs.annualGrowth`.
- `public record EstimatesView(String chosen, List<Option> options) { public record Option(String view, String annualGrowth) {} }`. The options are all three, in conservative → generous order, rates as decimal strings.
- `RanksResponse` gains `EstimatesView estimates`. Home and the Plan page already read `/ranks`, so the plan response doesn't need it.

- [ ] **Step 1: Write the failing tests:**
  - `RankServiceTest.theViewChangesDatesNotRanks` (Review Focus 4): the same user under each view has an identical `rank`, `atRisk`, ladder `state` and `progress`, and `history`. Diamond's `date` differs.
  - `RankServiceTest.datesOrderByView`: Diamond's date is generous ≤ standard ≤ conservative, and strictly earlier at generous when Diamond is more than a year away.
  - `RankServiceTest.estimatesNameTheChoice`: `estimates.chosen` is `"standard"` by default, and the options are `0.05`, `0.07`, `0.09`.
  - `PlanServiceTest.planDatesFollowTheChosenView`: with the view set to `conservative`, the plan's Diamond date equals the waterfall run at 0.05.
  - `RankPaceServiceTest`: update the callers to pass the rate. Add no new pace cases, since the math is unchanged.
- [ ] **Step 2: Run** `./mvnw test -Dtest='RankServiceTest,RankPaceServiceTest,PlanServiceTest'`. Expected: FAIL.
- [ ] **Step 3: Implement.**
- [ ] **Step 4: Run** `./mvnw verify`, then the speed check: `./mvnw test -Dtest=DemoSeederFullSizeTest -Ddemo.fullSize=true`. Expected: PASS, with `/ranks` ≤ 100 ms and `/plan` ≤ 150 ms.
- [ ] **Step 5: Commit** `feat(ranks): date projections with the chosen estimate view`

---

### Task 8: The estimate toggle on the Ranks page

**Files:**
- Create: `lib/estimates.ts`, `features/ranks/EstimateToggle.tsx`
- Modify: `lib/api-schema.d.ts` (generated), `lib/rank-text.ts`, `features/ranks/RanksPage.tsx`, `features/ranks/text.ts`
- Test: `lib/rank-text.test.ts`, `features/home/RoadToLegend.test.tsx` (fixtures only)

**Interfaces:**
- `lib/estimates.ts`: `useSetEstimateView(): UseMutationResult<void, Error, EstimateView>`. It PUTs `/api/v1/me/estimate-view`. On success, it invalidates the `me`, `ranks`, and `plan` query keys, so every page's dates change at once.
- `features/ranks/EstimateToggle.tsx`: `EstimateToggle({ estimates }: { estimates: EstimatesView })`. It wraps `SegmentedControl` and `useSetEstimateView`, with its text from `features/ranks/text.ts`. The mutation stays in `lib/estimates.ts`, so a later Settings page can reuse it.
- `lib/rank-text.ts`: the growth note reads `ranks.estimates` (the chosen option's rate and view) instead of Legend's `params.annualGrowth`.

- [ ] **Step 1: Regenerate** with `npm run gen:api`, then update the tests:
  - `rank-text.test.ts`: with `estimates.chosen = "conservative"`, Diamond's note is `Around June, 2027 on current pace · assumes 5% a year investment return, after inflation (conservative)`. Bronze has no note.
  - `RoadToLegend.test.tsx` fixtures: move `annualGrowth` from Legend's params to `estimates`.
- [ ] **Step 2: Run** `npx vitest run`. Expected: FAIL.
- [ ] **Step 3: Implement:**
  - The growth note.
  - `EstimateToggle`, on the Ranks page beside the tabs.
  - While the PUT is pending, the control shows the new choice. On error, it returns to the saved choice and shows the request's Problem Details message, as other forms do.
- [ ] **Step 4: Verify:** `npx vitest run && npx tsc -b && npm run format && npm run lint && npm run build`. Expected: all pass.
- [ ] **Step 5: Commit** `feat(web): toggle conservative, standard, or generous estimates on the ranks page`

---

### Task 9: Design doc and browser check for Part 2

- [ ] **Step 1: Update `docs/design.md`:**
  - Move the estimate-views bullet into "Projected dates" as built. Replace the single-7% wording and `annualGrowth`.
  - Delete the now-empty "Decided Dec 12, 2026, not built yet" heading.
  - Under Screen 5 (Settings), note that the estimate view is chosen on the Ranks page, not in Settings. Settings will get the full set of settings in its own milestone (Dec 16, 2026).
  - Record two decisions made here:
    - The choice is stored on the server per user (unlike the theme, which is per browser), so every device and the API see the same dates.
    - A toggle on the Ranks page lets you flip from worst case to best (Dec 16, 2026). The choice is saved per user, and Plan and Home follow it. Each date's note names the view.
- [ ] **Step 2: Browser check (with the maintainer):**
  - On the Ranks page, Generous moves every ladder date earlier without a reload, and the notes say `9% … (generous)`. Plan and Home show the same dates.
  - At phone width, the toggle wraps under the tabs without a horizontal scroll.
  - Conservative moves them later.
  - The rank and badges never change.
  - The choice survives sign-out and a second browser.
  - Keyboard: arrow keys move through the control with visible focus.
  - Dark mode and phone width.
- [ ] **Step 3: Commit** `docs(ranks): record the three estimate views`, then superpowers:requesting-code-review (CLAUDE.md "Security" and "Rules that must not break" first), and open the PR `feat(ranks): conservative, standard, and generous estimate views`.
