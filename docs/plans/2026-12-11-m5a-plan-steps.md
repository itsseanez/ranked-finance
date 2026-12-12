# Milestone 5a: Plan Steps — Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** A Plan page that is your route up the ladder. Rank steps are generated from your real accounts, one per action and locked in ladder order. You can add personal goals and drag them between rank groups. There is a payoff-order toggle, a recovery step when a rank slips, and a covered-loan route choice. Every step gets a date from a money waterfall, and those dates are also the rank dates on the Ranks page and Home.

**Architecture:**
- **A new `plan` module** that depends on `ranks` and `accounts`, and that nothing depends on.
  - `ranks` gets a small public seam: `RankToday`, today's evaluated snapshot, and a `RankDates` interface. `plan` implements `RankDates`, so `RankService` can show plan dates without importing `plan`. Spring finds the implementation as a bean, so the dependency points one way and `ModularityTest` stays green.
- **Pure core, thin shell** (as in M4):
  - `PlanSteps` turns today's rank snapshot and the stored choices into ordered sections.
  - `FreeMoney` works out the monthly amount free for the plan.
  - `PlanWaterfall` simulates months and returns a date per step and per rank.
  - `PlanService` gathers the inputs. `PlanController` serves them.
- **Stored:** only goals, the payoff order, and each low-rate loan's route (ADR 0026). Rank steps are generated on every read.
- **Frontend:** `features/plan` for the page, `lib/plan.ts` for the hook (Account detail and Home read it too), and dnd-kit for keyboard-accessible dragging (ADR 0027).

**Tech Stack:** as in M4, plus `@dnd-kit/core` 6.3.1 and `@dnd-kit/sortable` 10.0.0 (MIT).

**Spec:**
- `docs/design.md`:
  - "How plans work with ranks", including "How the plan is built (M5, decided Dec 11, 2026)". **That section rules where the two disagree.**
  - "Rank steps from Diamond to Legend": "Projected dates" and "Every rank you haven't reached shows an estimated date"
  - "How the numbers are read": low-rate debt cover and the two routes
  - Screen 2, Screen 4 ("the goal or rule it funds"), Screen 1 (the band's "step 1 of your plan")
  - Data model (`plan_goals`, `plan_settings`, `plan_loan_routes`)
- Mockups `design/images/02-desktop-plan.png` and `11-desktop-plan-example-two-credit-cards.png` (git-ignored; ask if missing). M5a leaves out the "How you get paid" card (M5b), and the "Notes for the AI" and "Suggested change" cards (M6).
- `CLAUDE.md`, "Rules that must not break": rank steps are generated and locked; plans may use estimates, ranks use only real numbers.

## Global Constraints

- **Money:** money is `BigDecimal` / `numeric(14,2)` and crosses the API as a decimal string. No `double` except the monthly growth factor, as `RankProjection` already does.
- **Ranks are untouched by the plan.** Nothing in `plan` changes a rank, a rank rule, or a stored rank day. Only the dates on `RankView` come from the plan.
- **Today** is the owner's date (`UserRepository.timeZone`, injected `Clock`). Pure classes take `LocalDate today`.
- **Rank steps, in ladder order** (built only for ranks not yet reached, plus held ranks whose rule fails today):
  - **Iron:** `add_account` when there is no counted account.
  - **Bronze:**
    - `choose_emergency_fund` when no account is marked.
    - Otherwise `save_emergency_fund` with a target of `emergencyFund` (1,000.00).
  - **Silver:**
    - One `pay_off_debt` per debt over `maxApr` that has a balance and `isDebt`, in payoff order.
    - One `enter_apr` per debt with a balance and no APR.
  - **Gold:**
    - `save_emergency_fund` with a target of `RankEvaluator.goldTarget`.
    - With no spending history, the step carries `lockedReason = needs_spending_history` and has no target.
  - **Platinum:**
    - One `pay_off_debt` per debt in `RankEvaluator.platinumDebt` (non-mortgage, at or over `coverBelowApr`, or under it and not covered), in payoff order.
    - A low-rate loan (under `coverBelowApr`) whose route is `build_cover` becomes a `build_cover` step instead. Its target is the Gold target plus that loan's balance.
    - A covered low-rate loan gets a `covered` step that is already done ("Covered: keeping it is your choice").
    - Then `invest_share`. It carries `needs_income` / `needs_investing_history` from the evaluator when present.
  - **Diamond, Master, Grandmaster, Legend:** one `reach_livable` step each. Its target is `RankEvaluator.livableTarget`, and it carries the rank's hint (`choose_primary_residence`, `link_rental_loan`).
  - `partIndex` / `partCount` number a rank's steps ("Unlocks Platinum · 1 of 2").
- **Step ids are stable strings:** `<rank>:<action>` or `<rank>:<action>:<accountId>`. Goals use their UUID.
- **Payoff order:**
  - `highest_apr` (the default): APR descending, then balance ascending, then account id.
  - `smallest_balance`: balance ascending, then APR descending, then account id.
  - A null APR always goes last.
- **Sections:** the route is an ordered list of rank sections (rank key + steps) and goal gaps (`afterRank`, null = before every rank, + goals in `position` order).
  - Goal gaps after a reached rank merge into the first gap, before the first unfinished rank. Their relative order holds: earlier ranks' gaps first.
  - Recovery steps lead the route, above every goal.
- **Recovery:**
  - A rank is in recovery when it's `RankBuffer.atRisk(...).rank()` (tag `keeps`, with `daysLeft`), or when it's the rank of the latest `dropped` history entry and still above the held rank (tag `earns_back`).
  - The tag goes on the failing steps of the rank that is the cause: `atRisk.causeRank()`, or the lowest unmet rank at or below the dropped one.
- **Free money:**
  - Monthly income is the Income categories without `income.interest`, `income.dividends`, and `income.tax_refund`, from `monthly_totals`.
  - Monthly expenses is `SpendingMonths.spending(month, Set.of())`.
  - Both are averaged over the months from `SpendingMonths.eligible(current, earliest, averageMonths)`, with at least `minMonths` months, or there is none.
  - `free = income − expenses`, to cents. It can be ≤ 0.
- **Waterfall** (pure; up to 600 months; month 0 is "now"):
  - Each month's available money is `free`, minus `investedShare × income` once the investing step is done.
  - It goes to steps in route order. Money left over after finishing a step moves on to the next step in the same month.
  - **Current debt:** `balance × (1 + apr/1200)`, rounded to cents HALF_UP, minus the payment. A debt that isn't the current step stays where it is.
  - **Emergency fund, `build_cover`, and goals:** filled up to their target.
  - **Action steps** (`add_account`, `choose_emergency_fund`, `enter_apr`, a step with a `lockedReason`): take no money and have no date. A rank with one gets `unknown`.
  - **`invest_share`:** done at the end of the month its turn comes, or at month 0 when last month already met the share.
  - **Growing assets** (today's `growingAssets` from `LegendAssets`) grow every month by `(1+annualGrowth)^(1/12) − 1`. Each month they also receive the monthly contributions and, once the investing step is done, the reserved share.
  - **`reach_livable`:** done when growing plus the other livable assets reach the target. During its turn, all available money goes to growing.
  - **Outcomes:** a step that never finishes is `no_pace`. The steps after it still run, because the waterfall moves on only when a step finishes. Everything after a `no_pace` money step is `no_pace`.
  - **Per rank:** `REACHED` if met today. Otherwise the month its last step finishes; `UNKNOWN` if any of its steps is an action step or free money is unknown; `NO_PACE` if any of its steps is `no_pace`. Then `RankProjection.stack(own, today)`.
  - **Dates** are `today.plusMonths(n)`, the existing convention.
- **API:** everything lives under `/api/v1/plan`. Errors are Problem Details, with no new `ErrorCode` (field errors use `validation_failed`). Every write takes `UserWriteLock.lock(userId)` first. Every query is scoped by `user_id`.
- **Speed:** `GET /api/v1/plan` ≤ 150 ms at full demo size, and `GET /api/v1/ranks` stays ≤ 100 ms. Neither ever reads more than the existing fact windows.
- **Frontend:**
  - Text lives in `features/plan/text.ts`; money and dates go through `lib/money.ts` and `Intl`.
  - Every state has a word ("Now", "Next", "Later", "Not started", "Done"), never color alone.
  - Drag also works by keyboard.
  - A feature never imports another feature: shared code goes in `lib/plan.ts`.
- **Migrations:** a new file only, V29. Grants come from the default privileges in V4.

## Review Focus

1. **Spending more than you bring in** (free ≤ 0): every money step and every unreached rank reads "Not at your current pace". The plan must not crash, loop, or show a past date. Pinned in Task 5: `noFreeMoneyMeansNoPace`.
2. **A card whose interest outgrows the payment** (a $20,000 card at 29.99% with $300 free a month): `no_pace` within 600 months, never a hang. Pinned in Task 5: `interestFasterThanPaymentIsNoPace`.
3. **A goal sitting after a rank you've just reached, or after one you've just lost.** It must lead the route in the first case. In the second, the recovery step must stay above it. Pinned in Task 3: `aGoalAfterAReachedRankLeadsTheRoute` and `recoveryGoesAboveGoals`.
4. **Debts that tie, or have no APR.** The order must be the same on every read, so steps don't jump around between page loads. Pinned in Task 3: `tiesAndMissingAprsOrderTheSameEveryTime`.
5. **The linked account disappears** (deleted hand-entered account, closed account). The goal stays, unlinked or counting the closed account at 0, and the page still loads. Pinned in Task 2: `deletingTheLinkedAccountKeepsTheGoal`, and in Task 6: `aClosedLinkedAccountCountsZero`.

---

## File Structure

```
docs/adr/0026-generate-rank-steps-on-read.md
docs/adr/0027-drag-and-drop-with-dnd-kit.md
backend/src/main/resources/db/migration/V29__plan.sql

backend/src/main/java/com/rankedfinance/
  ranks/  RankToday.java  RankDates.java  (RankService.java: today(), dates seam)
  plan/   PlanRepository.java  PlanGoal.java  PayoffOrder.java  LoanRoute.java
          PlanSteps.java  PlanStep.java  PlanSection.java
          FreeMoney.java  PlanFactsRepository.java
          PlanWaterfall.java  WaterfallResult.java
          PlanService.java  PlanRankDates.java  PlanController.java
          (requests/responses: PlanResponse, PlanSectionView, PlanStepView, GoalRequest, GoalMoveRequest,
           PayoffOrderRequest, LoanRouteRequest)
  demo/   DemoPersona.java  DemoSeeder.java   (one personal goal)

frontend/src/
  lib/plan.ts                     usePlan, types, mutations
  features/plan/   PlanPage.tsx  PlanRoute.tsx  StepCard.tsx  GoalCard.tsx  GoalDialog.tsx
                   ReachedLine.tsx  PayoffOrderToggle.tsx  text.ts  text.test.ts  GoalDialog.test.tsx
  features/accounts/AccountDetailPage.tsx  (plan card)
  features/home/RoadToLegend.tsx           (step 1 link)
```

---

### Task 1: The ranks seam

**Files:**
- Create: `ranks/RankToday.java`, `ranks/RankDates.java`
- Modify: `ranks/RankService.java`
- Test: `ranks/RankServiceTest.java`

**Interfaces:**
- `public record RankToday(LocalDate today, RankFacts facts, RankResult result, RankRules rules, Optional<Rank> held, Optional<RankBuffer.AtRisk> atRisk, Optional<Rank> droppedFrom, String currency)`
  - `droppedFrom` is the rank of the newest `dropped` history row, when the held rank is still below it. Otherwise it's empty.
- `public interface RankDates { Optional<Map<Rank, Projection>> datesFor(UUID userId, RankToday today); }`
  - Empty means "no plan dates; use the pace".
- `RankService`:
  - New `public RankToday today(UUID userId)`. It does what `ranks()` does now, up to the evaluation.
  - `ranks()` calls `today()`, then `dates.datesFor(...)`. On empty or an exception, it falls back to `RankPaceService.project`, with the existing failure logging.
  - The constructor takes `ObjectProvider<RankDates>`. That's Spring's lazy, optional injection, like an optional import resolved at runtime, so `ranks` starts with no `plan` bean.

- [ ] **Step 1: Write the failing tests** (`RankServiceTest`):
  - `datesComeFromRankDatesWhenItAnswers`: a stub returns Gold `PROJECTED` on 2027-03-01, and the Gold view carries that date.
  - `paceDatesWhenRankDatesIsEmpty`.
  - `paceDatesWhenRankDatesThrows`: a stub throws `IllegalStateException`, and the response still has dates.
  - `droppedFromIsTheLatestDropStillAboveTheHeldRank`: history `earned gold`, `dropped silver`. Held Silver gives `droppedFrom` Gold; held Gold gives empty.
- [ ] **Step 2: Run** `cd backend && ./mvnw test -Dtest=RankServiceTest`. Expected: FAIL (no `RankToday`).
- [ ] **Step 3: Implement.**
- [ ] **Step 4: Run** `./mvnw verify`. Expected: PASS, with `ModularityTest` and the existing rank tests unchanged.
- [ ] **Step 5: Commit** `refactor(ranks): expose today's rank snapshot and a seam for plan dates`

---

### Task 2: Goals, payoff order, and loan routes (storage and API)

**Files:**
- Create: `docs/adr/0026-generate-rank-steps-on-read.md`, `V29__plan.sql`, `plan/PlanRepository.java`, `plan/PlanGoal.java`, `plan/PayoffOrder.java`, `plan/LoanRoute.java`, `plan/PlanController.java` (write endpoints only), and the request records
- Modify: `docs/adr/README.md`
- Test: `plan/PlanRepositoryTest.java` (`@JdbcTest` + Testcontainers), `plan/PlanControllerTest.java`

**Interfaces:**
- **ADR 0026:**
  - **Decision:** rank steps are generated from today's rank snapshot on every read. Only user choices are stored: goals, the payoff order, and loan routes.
  - **Considered:** a `plan_steps` table holding rank steps. Rejected because it would need syncing on every account change, and because a stale row could show a step for a paid-off debt.
  - **Consequences:** steps can't carry history; goals anchor to rank gaps, not step ids.
- **V29:**
  - `plan_settings (user_id uuid primary key references users(id) on delete cascade, payoff_order text not null default 'highest_apr' check (payoff_order in ('highest_apr','smallest_balance')))`
  - `plan_goals (id uuid primary key, user_id uuid not null references users(id) on delete cascade, name text not null check (length(name) between 1 and 80), target_amount numeric(14,2) not null check (target_amount > 0), target_date date, account_id uuid references accounts(id) on delete set null, after_rank text references rank_definitions(key), position int not null check (position >= 0), created_at timestamptz not null default now())`, with an index on `(user_id, after_rank, position)`.
  - `plan_loan_routes (user_id uuid not null references users(id) on delete cascade, account_id uuid not null references accounts(id) on delete cascade, route text not null check (route in ('pay_off','build_cover')), primary key (user_id, account_id))`
- `enum PayoffOrder { HIGHEST_APR, SMALLEST_BALANCE }`, `enum LoanRoute { PAY_OFF, BUILD_COVER }`. Both carry a `key()` that's the lower-case wire value.
- `record PlanGoal(UUID id, String name, BigDecimal targetAmount, LocalDate targetDate, UUID accountId, Rank afterRank /* nullable */, int position)`
- `PlanRepository`:
  - `goals(userId) -> List<PlanGoal>`, in `afterRank` ladder order (null first), then `position`.
  - `insertGoal`, `updateGoal`, `deleteGoal`, `moveGoal(userId, goalId, Rank afterRank, int index)`.
    - `moveGoal` renumbers both gaps so positions are 0..n−1. The index is clamped.
  - `payoffOrder(userId)`: the default when there is no row. `setPayoffOrder`.
  - `routes(userId) -> Map<UUID, LoanRoute>`. `setRoute`, `clearRoute`.
- **Endpoints** (all 401 without a session):
  - `POST /api/v1/plan/goals` with `GoalRequest(String name, String targetAmount, LocalDate targetDate, UUID accountId, String afterRank)` → 201 with the goal id. The goal goes at the end of its gap.
  - `PATCH /api/v1/plan/goals/{id}`: the same fields; null = unchanged. `clearAccount` / `clearTargetDate` booleans unset those.
  - `DELETE /api/v1/plan/goals/{id}` → 204. 404 `not_found` for a goal that isn't yours.
  - `PUT /api/v1/plan/goals/{id}/position` with `GoalMoveRequest(String afterRank, int index)` → 204.
  - `PUT /api/v1/plan/payoff-order` with `PayoffOrderRequest(String payoffOrder)` → 204.
  - `PUT /api/v1/plan/loans/{accountId}/route` with `LoanRouteRequest(String route)` → 204.
- **Validation** (`validation_failed` on the field):
  - `name`: 1–80 characters after trimming.
  - `targetAmount` > 0.
  - `accountId` must be one of your open accounts, not a debt, and not marked `emergency_fund`. The message is "A goal can't use your emergency fund or a debt."
  - `afterRank` must be a known key or null.
  - A route only applies to one of your open debts with an APR under `coverBelowApr`. Otherwise the error is on field `route`: "Only a loan under 5% can be covered." The number comes from the rules.

- [ ] **Step 1: Write the failing tests**
  - `PlanRepositoryTest`:
    - `goalsComeBackInGapThenPositionOrder`
    - `movingAGoalRenumbersBothGaps`
    - `deletingTheLinkedAccountKeepsTheGoal`: `account_id` becomes null.
    - `payoffOrderDefaultsToHighestApr`
    - `anotherUsersGoalsAreInvisible`
  - `PlanControllerTest`:
    - `createGoalAndReadItsId`
    - `goalNeedsANameAndAPositiveAmount`
    - `goalCantUseTheEmergencyFundOrADebt`
    - `routeOnlyForLowRateLoans`
    - `unauthenticatedIs401`
- [ ] **Step 2: Run** `./mvnw test -Dtest='PlanRepositoryTest,PlanControllerTest'`. Expected: FAIL.
- [ ] **Step 3: Implement.**
- [ ] **Step 4: Run** `./mvnw verify`. Expected: PASS.
- [ ] **Step 5: Commit** `feat(plan): store personal goals, payoff order, and loan routes`

---

### Task 3: Generating the steps

**Files:**
- Create: `plan/PlanStep.java`, `plan/PlanSection.java`, `plan/PlanLayout.java`, `plan/PlanSteps.java`, `test/.../plan/PlanInputsBuilder.java`
- Test: `plan/PlanStepsTest.java` (plain JUnit)

**Interfaces:**
- Consumes: `RankToday` (Task 1). `RankFactsBuilder` (existing test builder) for facts. `PlanGoal`, `PayoffOrder`, and `LoanRoute` (Task 2). The package-private `RankEvaluator` helpers are made `public static`: `silverDebt`, `platinumDebt`, `goldTarget`, `livableTarget`, `investedEnough`.
- `record PlanStep(String id, Rank rank, String action, int partIndex, int partCount, UUID accountId, BigDecimal current, BigDecimal target, BigDecimal apr, String lockedReason, String hint, UUID hintAccountId, boolean done, String recovery /* "keeps" | "earns_back" | null */, Integer daysLeft, String route /* "pay_off" | "build_cover" | null for loans that offer no route */, PlanGoal goal /* only for action "goal" */)`
  - For debts, `current` is the balance and `target` is 0.
- `sealed interface PlanSection permits RankSection, GoalGap`.
  - `record RankSection(Rank rank, List<PlanStep> steps)`.
  - `record GoalGap(Rank afterRank, List<PlanStep> goals)`.
- `record PlanLayout(List<Rank> reached, List<PlanStep> reachedSteps, List<PlanSection> route)`
- `PlanSteps.build(RankToday today, List<PlanGoal> goals, Map<UUID, BigDecimal> goalBalances, PayoffOrder order, Map<UUID, LoanRoute> routes) -> PlanLayout`. It's pure and follows the Global Constraints exactly.
  - `reached` holds the held rank and every rank below it whose rule is met today.
  - A held rank whose rule fails today is in the route, under recovery.
  - A low-rate loan with no stored route gets `route = "pay_off"` and offers both choices.

- [ ] **Step 1: Write the failing tests** (`PlanStepsTest`):
  - `nothingReachedStartsWithAddAccount`.
  - `noEmergencyFundAsksToChooseOne`.
  - `twoCardsMakeTwoSilverStepsHighestAprFirst`: Capital One at 29.99% / 1,520.00 and Discover at 24.99% / 1,180.00, with parts 1 of 2 and 2 of 2. This is the mockup.
  - `smallestBalanceFirstSwapsThem`.
  - `tiesAndMissingAprsOrderTheSameEveryTime`: two debts with equal APR and balance order by account id, and a null-APR debt is last. The result is identical across 3 builds with shuffled input.
  - `aDebtWithNoAprIsAnEnterAprStep`.
  - `goldStepTargetsThreeMonths`, and `goldWithoutHistoryIsLocked`.
  - `platinumHasDebtStepsThenInvesting`, with parts numbered across both.
  - `aCoveredLoanIsADoneStep`.
  - `buildCoverReplacesPayOff`: target = Gold target + the loan's balance.
  - `aMortgageNeverMakesAStep`.
  - `diamondToLegendAreOneStepEach`, carrying a `choose_primary_residence` hint.
  - `reachedRanksFoldIntoOneLine`: held Silver, so `reached` is Iron, Bronze, Silver and the route starts at Gold.
  - `aGoalAfterAReachedRankLeadsTheRoute`: a goal after Bronze, held Silver. The first section is a `GoalGap` holding that goal.
  - `goalsKeepTheirGapAndOrder`.
  - `atRiskStepsLeadTaggedKeeps`: held Gold, Bronze at risk with 9 days left. The first step is Bronze `save_emergency_fund` with `recovery = "keeps"` and `daysLeft = 9`.
  - `recoveryGoesAboveGoals`: the same, plus a goal before every rank. Recovery comes first.
  - `afterADropStepsAreTaggedEarnsBack`.
- [ ] **Step 2: Run** `./mvnw test -Dtest=PlanStepsTest`. Expected: FAIL.
- [ ] **Step 3: Implement**, with one private method per rank, as in `RankEvaluator`.
- [ ] **Step 4: Run** `./mvnw verify`. Expected: PASS.
- [ ] **Step 5: Commit** `feat(plan): generate rank steps from your accounts`

---

### Task 4: Money free for your plan

**Files:**
- Create: `plan/FreeMoney.java`, `plan/PlanFactsRepository.java`
- Test: `plan/FreeMoneyTest.java` (plain JUnit), `plan/PlanFactsRepositoryTest.java` (Testcontainers)

**Interfaces:**
- `PlanFactsRepository.incomeByMonth(UUID userId, YearMonth from, YearMonth to) -> Map<YearMonth, BigDecimal>`.
  - It reads from `monthly_totals` joined to `categories`, `kind = 'income'`, leaving out the three keys.
  - If `MonthlyTotalsRepository.forMonths` already returns income-kind rows, compute this from those in `PlanService` and drop this class. Say which in the report.
- `record FreeMoney(BigDecimal income, BigDecimal expenses, BigDecimal free, int months)`.
- `static Optional<FreeMoney> FreeMoney.of(List<YearMonth> eligible, Map<YearMonth, BigDecimal> income, Map<YearMonth, List<MonthTotal>> totals, int minMonths)`.
  - Both averages use `SpendingMonths.average`.
  - A month with no income row counts as 0.

- [ ] **Step 1: Write the failing tests**
  - `FreeMoneyTest`:
    - `freeIsIncomeMinusExpenses`: income 5,000 / 5,200 and expenses 3,000 / 3,400 give 5,100.00 − 3,200.00 = 1,900.00. This matches the mockup's "about $1,900 a month".
    - `oneMonthIsNotEnough`.
    - `aMonthWithNoIncomeCountsAsZero`.
    - `freeCanBeNegative`.
    - `refundsLowerExpenses`.
  - `PlanFactsRepositoryTest`:
    - `incomeLeavesOutInterestDividendsAndTaxRefunds`
    - `anotherUsersIncomeNeverCounts`
- [ ] **Step 2: Run** them. Expected: FAIL.
- [ ] **Step 3: Implement.**
- [ ] **Step 4: Run** `./mvnw verify`. Expected: PASS.
- [ ] **Step 5: Commit** `feat(plan): work out the money free for your plan`

---

### Task 5: The waterfall

**Files:**
- Create: `plan/PlanWaterfall.java`, `plan/WaterfallResult.java`
- Test: `plan/PlanWaterfallTest.java` (plain JUnit)

**Interfaces:**
- Consumes: `PlanLayout` (Task 3), `FreeMoney` (Task 4), `RankProjection` / `OwnProjection` / `Projection` (existing).
- `record WaterfallInputs(Optional<FreeMoney> free, BigDecimal growingAssets, BigDecimal otherLivable, BigDecimal monthlyContributions, boolean investingMetLastMonth, BigDecimal annualGrowth, BigDecimal investedShare)`
- `record StepDate(ProjectionOutcome outcome, Integer months, BigDecimal monthlyAmount /* the money it gets in its first month as current; null when none */)`
- `record WaterfallResult(Map<String, StepDate> steps /* by step id */, Map<Rank, Projection> ranks)`
- `static WaterfallResult PlanWaterfall.run(PlanLayout layout, Map<Rank, Outcome> todayOutcomes, WaterfallInputs in, LocalDate today)`. It's pure and follows the Global Constraints.

- [ ] **Step 1: Write the failing tests:**
  - `emergencyFundFillsAtFreeMoney`: 8,200 of 10,000 with 1,000 free gives 2 months. Gold is `PROJECTED` at `today.plusMonths(2)`.
  - `leftoverRollsToTheNextStepInTheSameMonth`: an emergency fund 500 short, 1,900 free, then an 8,450.00 loan at 6.9%. The loan's first month gets 1,400 + 0.
  - `aDebtAccruesInterestWhileItIsCurrent`: 1,520.00 at 29.99% with 300 free. The months equal a hand-computed amortization (assert the exact month count).
  - `aDebtWaitsAtItsBalanceUntilItsTurn`.
  - `interestFasterThanPaymentIsNoPace` (Review Focus 2). Everything after it is `NO_PACE`.
  - `noFreeMoneyMeansNoPace` (Review Focus 1): free −200, so every unreached rank is `NO_PACE` and no date lands before today.
  - `unknownFreeMoneyMeansUnknown`.
  - `anActionStepMakesItsRankUnknown`: `enter_apr` makes Silver and everything above it `UNKNOWN`, while a goal before Silver still gets a date.
  - `investingIsDoneTheMonthItsTurnComes`, then reserves 15% of income.
  - `growthAloneCanReachDiamond`: free 0 after debts, invested 100,000 at 7%, target 110,000. About 17 months, ±1.
  - `aGoalDelaysTheRanksAfterIt`: a 6,000 goal after Gold at 1,000 a month pushes Platinum 6 months later.
  - `ranksStackThroughRankProjection`: a Diamond already met with Gold unmet gives Diamond the Gold date and `unlocksWith` Gold.
- [ ] **Step 2: Run** `./mvnw test -Dtest=PlanWaterfallTest`. Expected: FAIL.
- [ ] **Step 3: Implement** with one loop over months, ≤ 600, and `MathContext.DECIMAL64` as in `RankProjection`.
- [ ] **Step 4: Run** `./mvnw verify`. Expected: PASS.
- [ ] **Step 5: Commit** `feat(plan): date each step with a money waterfall`

---

### Task 6: The plan API and plan dates on Ranks

**Files:**
- Create: `plan/PlanService.java`, `plan/PlanRankDates.java`, and the records `PlanResponse`, `PlanSectionView`, `PlanStepView`
- Modify: `plan/PlanController.java` (`GET`)
- Test: `plan/PlanServiceTest.java` (Testcontainers), `plan/PlanControllerTest.java`, `ranks/RankControllerTest.java` (one added case)

**Interfaces:**
- Consumes:
  - `RankService.today` (Task 1).
  - `PlanRepository` (Task 2), `PlanSteps` (Task 3), `FreeMoney` / `PlanFactsRepository` (Task 4), `PlanWaterfall` (Task 5).
  - The growing and other livable totals, from `LegendAssets` / `RankFactsService.balances`. Make the needed method public, or add `RankToday.livable()` in `ranks` if that's cleaner.
- `PlanService.plan(UUID userId) -> PlanResponse` and `PlanService.dates(UUID userId, RankToday today) -> Optional<Map<Rank, Projection>>`.
  - `dates` is empty when free money is unknown.
  - Both share one private `compute(userId, RankToday)`, so `/ranks` doesn't evaluate twice.
- `PlanRankDates implements RankDates` and delegates to `PlanService.dates`.
- `GET /api/v1/plan` returns `PlanResponse(String currency, String payoffOrder, String freePerMonth /* nullable */, String income, String expenses, Integer months, List<String> reached, List<PlanStepView> reachedSteps, List<PlanSectionView> route)`.
  - `PlanSectionView(String kind /* "rank" | "goals" */, String rank, String afterRank, List<PlanStepView> steps)`.
  - `PlanStepView(String id, String kind /* "rank" | "goal" */, int number /* 1.. along the route */, String rank, String action, int partIndex, int partCount, UUID accountId, String accountName, String institutionName, String current, String target, Integer percent, String apr, String lockedReason, String hint, UUID hintAccountId, String status /* "now" | "next" | "later" | "done" | "not_started" */, String recovery, Integer daysLeft, String route, String projection, LocalDate projectedOn, LocalDate targetDate, boolean reachable, String monthlyAmount, String investedShareLastMonth /* for invest_share */, String name /* goals */)`.
  - `status`: the first unfinished step is `now`, the second is `next`, the rest are `later`. A goal with no linked account and nothing in it is `not_started`. Done steps are `done`.
  - `percent` = floor(100 × current ÷ target), capped at 100, for emergency-fund, cover, goal, and livable steps. It's null for debts: steps aren't stored, so there's no starting balance to measure from (the mockup's "of $2,340 · 35%" waits for one).
  - `reachable` is false when `targetDate` is set and `projectedOn` is after it, or when the projection is `no_pace`.

- [ ] **Step 1: Write the failing tests**
  - `PlanServiceTest`:
    - `aSilverPersonsPlanStartsAtGold`
    - `goalBalanceComesFromItsAccount`
    - `aClosedLinkedAccountCountsZero`
    - `unreachableGoalIsFlagged`
    - `stepNumbersRunAlongTheRoute`
    - `datesAreEmptyWithoutTwoMonthsOfHistory`
  - `PlanControllerTest`: `getPlanReturnsSections`, `unauthenticatedIs401`.
  - `RankControllerTest`: `rankDatesComeFromThePlan`. With seeded income and expenses, Gold's `projectedOn` equals the plan's Gold step date.
- [ ] **Step 2: Run** them. Expected: FAIL.
- [ ] **Step 3: Implement.**
- [ ] **Step 4: Run** `./mvnw verify`, then `cd ../frontend && npm run gen:api` with the backend running. Expected: PASS, and the new types are generated.
- [ ] **Step 5: Commit** `feat(plan): serve the plan and use its dates for ranks`

---

### Task 7: The demo person's plan and speed

**Files:**
- Modify: `demo/DemoPersona.java`, `demo/DemoSeeder.java`, `demo/DemoSeederTest.java`, `demo/DemoSeederFullSizeTest.java`

**Interfaces:**
- The persona gets one goal, "Move-out fund": 6,000.00 by about 10 months after the seed's today, in the gap after Gold, linked to no account.
- **Story** (seed 42): the plan's route starts with Gold's emergency-fund step, Gold has a date, and the move-out goal sits after Gold.
- **Full-size budgets** (median of 5): `PlanService.plan` ≤ 150 ms, and `RankService.ranks` ≤ 100 ms (now including plan dates).

- [ ] **Step 1: Write the failing tests:** `demoPlanStartsAtGoldWithADate`, `demoHasAMoveOutGoalAfterGold`.
- [ ] **Step 2: Run** them. Expected: FAIL.
- [ ] **Step 3: Implement**, then run `./mvnw test -Dtest=DemoSeederFullSizeTest -Ddemo.fullSize=true` and paste the timings. A missed budget gets a query fix, not a raised budget.
- [ ] **Step 4: Run** `./mvnw verify`. Expected: PASS.
- [ ] **Step 5: Commit** `feat(demo): give the demo person a personal goal`

---

### Task 8: The Plan page (read and choose)

**Files:**
- Create: `frontend/src/lib/plan.ts`, `features/plan/PlanRoute.tsx`, `StepCard.tsx`, `GoalCard.tsx`, `ReachedLine.tsx`, `PayoffOrderToggle.tsx`, `text.ts`, `text.test.ts`
- Modify: `features/plan/PlanPage.tsx`, `frontend/src/lib/query-keys.ts`, and `frontend/.oxlintrc.json` (only if `plan` has no override)

**Interfaces:**
- `lib/plan.ts`:
  - `usePlan()`.
  - The generated types re-exported.
  - `useSetPayoffOrder()` and `useSetLoanRoute()`. Each invalidates the plan and ranks queries.
  - Every existing mutation that invalidates the ranks query (grep `queryKeys.ranks`) also invalidates the plan query, so steps update after any account change.
- **`PlanPage`**, matching `02-desktop-plan.png` without the M5b and M6 cards:
  - The title "Your plan" and its subtitle.
  - An "Add a personal goal" button (it opens the dialog from Task 9).
  - "YOUR ROUTE UP THE LADDER".
  - The `ReachedLine`, a disclosure button that expands to show the reached steps.
  - Sections, with rank headers that use the medal and the rank's sentence from `lib/rank-text.ts`.
  - On the right, a "How steps are made" card, and a "Free for your plan" card with "$1,900 a month: $5,100 income − $3,200 expenses, average of 12 months". With no data, the card reads "Needs 2 months of history".
- **`StepCard`:**
  - The number circle, title, "Rank step" with a lock icon, and the "Unlocks Gold · 1 of 2" pill.
  - The status word, with the percent for `now`.
  - A progress bar when `percent` is set.
  - A detail line with real numbers, and the date ("Around Dec 8", via the existing `projectionText`) or "Not at your current pace".
  - A recovery tag ("Keeps Gold · 9 days left" / "Earns back Gold") at the top of the card, in the warning color, with words.
  - A low-rate loan shows a two-option segmented control ("Pay it off" / "Build the cover") using the shared segmented control.
- **`PayoffOrderToggle`:** the shared segmented control ("Highest APR first" / "Smallest balance first") on each Silver and Platinum header that has 2 or more debt steps.
- **`text.ts`** builds every step title and detail from `action` and its numbers, for example:
  - "Pay off the Capital One card", "$1,520 left · 29.99% APR"
  - "Emergency fund to $6,900", "$1,000 saved in Ally Savings"
  - "Invest 15% of your income", "You're at 6%"
  - "Reach $45,000 you could live off"
  - "Enter the APR on Discover"
  - "Choose your emergency fund account"
  - "Covered: keeping it is your choice"
  - `monthlyAmount` adds "about $1,900 a month after step 1" for a step that isn't first.

- [ ] **Step 1: Write the failing tests** (`text.test.ts`):
  - `debtStepTitleNamesTheAccount`
  - `emergencyFundStepNamesTheTarget`
  - `investingShowsLastMonthsShare`
  - `recoveryTagLeadsWithDaysLeft`
  - `laterStepsSayWhatTheyGetAfterThePreviousStep`
  - `noPaceSaysSo`
- [ ] **Step 2: Run** `cd frontend && npx vitest run src/features/plan`. Expected: FAIL.
- [ ] **Step 3: Implement.**
- [ ] **Step 4: Verify:** `npx vitest run && npx tsc -b && npm run format && npm run lint && npm run build`. Expected: all pass.
- [ ] **Step 5: Commit** `feat(web): show your plan with rank steps, payoff order, and loan routes`

---

### Task 9: Personal goals on the page (add, edit, drag)

**Files:**
- Create: `docs/adr/0027-drag-and-drop-with-dnd-kit.md`, `features/plan/GoalDialog.tsx`, `GoalDialog.test.tsx`
- Modify: `frontend/package.json` (`@dnd-kit/core@6.3.1`, `@dnd-kit/sortable@10.0.0`), `features/plan/PlanRoute.tsx`, `GoalCard.tsx`, `text.ts`, `lib/plan.ts` (`useCreateGoal`, `useUpdateGoal`, `useDeleteGoal`, `useMoveGoal`), `docs/adr/README.md`

**Interfaces:**
- **ADR 0027:**
  - **Decision:** dnd-kit, for its keyboard sensor and screen-reader announcements.
  - **Considered:** native HTML drag-and-drop. It has no keyboard or touch support.
  - **Considered:** move-up/down buttons only. They're accessible but clumsy across many gaps. They're kept as the menu fallback.
- **`GoalDialog`** (add and edit, with a bottom sheet on phones like other dialogs):
  - Fields: name, target amount, target date (optional), and "Keep it in" (optional; lists accounts that aren't debts and aren't the emergency fund).
  - "Where in your plan": a select of "Before everything" / "After Gold" / … over the unreached ranks. It defaults to after the first unfinished rank.
  - Errors are shown on their fields from the Problem Details response.
- **`GoalCard`:**
  - A dashed border, the "Personal goal" pill, and the status ("Not started" / percent).
  - "By Oct 2027", or "Not reachable at this pace" in the warning color with the word.
  - A drag handle, and a "…" menu with Edit, Move up, Move down, and Delete.
- **Dragging:**
  - Only goals drag. Rank steps are not draggable and not drop targets.
  - Every goal gap (including empty gaps between rank sections, shown as a slim dashed drop zone while dragging) accepts a drop.
  - A drop calls `PUT /goals/{id}/position` with `afterRank` and `index`, optimistically, and rolls back on error.
  - Keyboard: focus the handle, then Space to lift, arrows to move, Space to drop, Escape to cancel. dnd-kit's announcements are set from `text.ts`.

- [ ] **Step 1: Write the failing tests** (`GoalDialog.test.tsx`):
  - `nameAndAmountAreRequired`.
  - `serverFieldErrorShowsOnTheField`: a mocked 400 with `accountId` shows "A goal can't use your emergency fund or a debt.".
  - `moveDownSendsTheNextPosition`: the menu's Move down on the first of two goals in a gap sends `index: 1`.
- [ ] **Step 2: Run** them. Expected: FAIL.
- [ ] **Step 3: Implement.**
- [ ] **Step 4: Verify:** `npx vitest run && npx tsc -b && npm run format && npm run lint && npm run build`.
- [ ] **Step 5: Commit** `feat(web): add, edit, and drag personal goals`

---

### Task 10: The plan on Account detail and Home

**Files:**
- Modify: `features/accounts/AccountDetailPage.tsx`, `features/accounts/text.ts`, `features/home/RoadToLegend.tsx`, `features/home/text.ts`

**Interfaces:**
- Consumes: `usePlan()` from `lib/plan.ts` (Task 8).
- **Account detail:** a "Funds" line for every route or reached step whose `accountId` is this account, or goal linked to it: "Funds: Gold · Emergency fund to $6,900 · step 1 of your plan", or "Funds: Move-out fund". It links to `/plan`. No line when nothing matches.
- **Home band:** when the in-progress rank's first unfinished step is step 1 of the route, the "To reach Gold" panel ends with "Step 1 of your plan ›", linking to `/plan`. Remove that exclusion from the M4 comment.
- No new tests (display wiring). Verify by running the app.

- [ ] **Step 1: Implement.**
- [ ] **Step 2: Verify:** `npx vitest run && npx tsc -b && npm run format && npm run lint && npm run build`.
- [ ] **Step 3: Commit** `feat(web): show which plan step an account funds`

---

### Task 11: Browser check (with the maintainer)

This is not a subagent task. The controller asks before anything destructive. The local database holds the demo person, who has no goals yet. Either re-seed (`docker compose down -v`, first-run setup, `--seed-demo`, **only with explicit consent**), or add a goal by hand.

Check, against `02-desktop-plan.png` and `11-desktop-plan-example-two-credit-cards.png`:
- The route starts at the right step, and the reached line expands.
- Switching the payoff order reorders the debt steps, and the dates change.
- Adding a goal, dragging it with the mouse and with the keyboard, then editing and deleting it.
- A goal placed after Gold delays Platinum's date on the Ranks page as well.
- A low-rate loan's route switch.
- Making a held rank at risk (unmark the emergency fund). The recovery tag leads, above goals.
- The Account detail "Funds" line, Home's "Step 1 of your plan", dark mode, and phone width.

Findings become fix commits before the PR. Then superpowers:requesting-code-review, checking CLAUDE.md "Security" and "Rules that must not break" first.
