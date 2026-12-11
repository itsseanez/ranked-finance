# Legend Counts Other Property Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Legend counts the equity in property other than your primary residence, set by a new Primary residence flag on property accounts. The Ladder asks you to link a rental's mortgage when one looks unlinked.

**Architecture:**
- **The flag.** A new `primary_residence` column on `accounts` (property only, at most one per user) is set through the existing `PATCH /api/v1/accounts/{id}` like `emergencyFund`.
- **One pure rule.** A new pure class `ranks/LegendAssets` decides what Legend counts for one day's balances. It replaces the two copies of the kind switch in `RankFactsService` (the `factsFor` switch and `countsAsInvestedAsset`), and it also decides which accounts' staleness matters to Legend.
- **The hint.** A new nullable `hint` code on the Legend rank carries "link your rental's loan" to the Ladder.

**Tech Stack:** Java 25, Spring Boot 4, `JdbcClient`, Flyway, Postgres, JUnit with Testcontainers; React 19, TanStack Query, Vitest.

**Spec:** `docs/design.md`, the Legend rows (the rank table line for Legend, "A stale account only affects the rules that read its balance", and "Rank steps from Diamond to Legend" → Legend and "Which property is your residence"). Decided Dec 10, 2026.

## Global Constraints

- **Legend counts:** cash, investment, retirement, HSA and crypto balances, plus, for each counted property that is **not** the primary residence, its value minus its linked loan's balance that day. Left out: the primary residence, `other_asset` (cars, belongings), and debts. A debt counts only as a linked loan on a rental.
- **No flag, no property.** If no counted property has `primary_residence = true`, every property is left out of Legend.
- **Equity may be negative.** An underwater rental (loan above value) lowers Legend's total.
- **The target is unchanged:** 25× yearly spending without debt payments, with mortgage payments kept in.
- **The flag:** column `primary_residence boolean not null default false`. Only `kind = 'property'` may have it, and at most one per user. Setting it on one property clears it from the user's other properties in the same transaction. A kind change away from property clears it, like `emergency_fund` in `FACTS_FOLLOW_KIND`.
- **Staleness for Legend:** the stale accounts that matter are the kinds Legend counts, plus a rental's linked loan.
- **Hint code** `link_rental_loan`, shown on Legend when both are true: the user has a counted, open debt with `debt_type = 'mortgage'` that no property links to, **and** a counted rental (a non-residence property, with a residence flagged) with no linked loan. Copy: "If your rental has a mortgage, link it to the property so Legend counts only your equity."
- **UI label:** "Primary residence", with the hint "Where you live. Legend leaves it out, and counts the equity in your other property."
- Money is `BigDecimal`. Every SQL statement runs in at least one test against real Postgres. API types come from `npm run gen:api`. Schema changes are a new Flyway file, `V25__primary_residence.sql`.
- Rank rules are test-first (CLAUDE.md Testing). The logic lives in a pure class: data and the date go in, a result comes out.

## Review Focus

1. **A second property gets flagged.** The first loses its flag. There's no unique-index error and no two residences. Pinned by `settingPrimaryResidenceClearsTheOther` (Task 1).
2. **A loan linked to the residence.** It must not come off anything: the residence isn't counted, so its mortgage isn't either. Pinned by `residenceAndItsLoanAreLeftOut` (Task 2).
3. **A rental whose linked loan is closed or has no balance that day.** The full value counts, and nothing crashes on the missing balance. Pinned by `rentalWithLoanMissingThatDayCountsFullValue` (Task 2).
4. **Legend's 30-day average across the day the flag was set.** The flag is read as it is now for every day in the window, the same way the emergency-fund flag is today. Pinned by `averageUsesTodaysFlag` (Task 2).
5. **A stale Plaid mortgage linked to a rental** makes Legend unverified. A stale mortgage on the residence doesn't. Pinned by `staleRentalLoanMakesLegendUnverified` (Task 2).

---

### Task 1: The Primary residence flag

**Files:**
- Create: `backend/src/main/resources/db/migration/V25__primary_residence.sql`
- Modify:
  - `backend/src/main/java/com/rankedfinance/accounts/Account.java`: a `boolean primaryResidence` component next to `emergencyFund`
  - `accounts/AccountRepository.java`: select it, add a `FACTS_FOLLOW_KIND` line, and add `setPrimaryResidence(UUID userId, UUID id, boolean value)`, which clears the user's other flags first in the same transaction
  - `accounts/UpdateAccountRequest.java` (`Boolean primaryResidence`)
  - `accounts/AccountResponse.java`
  - `accounts/AccountService.java` (`applyFacts`, or a sibling step after it)
- Test: `backend/src/test/java/com/rankedfinance/accounts/AccountControllerTest.java`, `AccountRepositoryTest.java`; extend `AccountBuilder` with `.primaryResidence(boolean)`

**Interfaces:**
- Produces: `Account.primaryResidence()`; JSON field `primaryResidence` on account responses and the PATCH body.

**Migration:**

```sql
alter table accounts add column primary_residence boolean not null default false;
alter table accounts add constraint accounts_primary_residence_is_property
    check (not primary_residence or kind = 'property');
create unique index accounts_one_primary_residence on accounts (user_id) where primary_residence;
```

- [ ] **Step 1: Write the failing tests:**
  - `settingPrimaryResidenceClearsTheOther`: two properties. PATCH A with `{"primaryResidence":true}`, then B the same. B's response is true, and GET A is false.
  - `primaryResidenceOnlyForProperty`: PATCH a cash account with `{"primaryResidence":true}` gives a 400 problem with field `primaryResidence` and the message "Only a property can be your primary residence."
  - `kindChangeClearsPrimaryResidence` (repository): a flagged manual property changed to `other_asset` ends with `primary_residence = false`.
- [ ] **Step 2: Run** `cd backend && ./mvnw test -Dtest='AccountControllerTest,AccountRepositoryTest'`. Expected: FAIL (unknown field or column).
- [ ] **Step 3: Implement** the migration and the fields above. A linked account can't be a property today, but don't special-case that: the kind check covers it.
- [ ] **Step 4: Run** the same tests, then `./mvnw test`. Expected: PASS, including `ModularityTest`.
- [ ] **Step 5: Commit** `feat(accounts): add a primary residence flag to property`

### Task 2: Legend counts rental equity

**Files:**
- Create: `backend/src/main/java/com/rankedfinance/ranks/LegendAssets.java`
- Modify:
  - `ranks/RankFactsService.java`: both sums call `LegendAssets.total`, and `FactAccount` gets `countsTowardLegend`
  - `ranks/RankFacts.java`: `FactAccount(UUID id, AccountKind kind, boolean emergencyFund, boolean countsTowardLegend, boolean stale)`, plus `boolean rentalLoanUnlinked` on `RankFacts`
  - `ranks/RankEvaluator.java` (`legend`): stale predicate = `FactAccount::countsTowardLegend`
- Test: `backend/src/test/java/com/rankedfinance/ranks/LegendAssetsTest.java` (plain JUnit), `RankFactsServiceTest.java`, `RankEvaluatorTest.java`; extend `RankFactsBuilder` for the new fields

**Interfaces:**
- Consumes: `Account.primaryResidence()`, `Account.linkedLoanId()`, `Account.debtType()` (Task 1 and existing).
- Produces:

  ```java
  final class LegendAssets {
      /** Whether any of the user's accounts, in any state, is a property flagged as the residence. */
      static boolean residenceFlagged(List<Account> allAccounts);
      /** Legend's total for one day: counted accounts only, balances raw (debts positive). */
      static BigDecimal total(boolean residenceFlagged, List<Account> counted, Map<UUID, BigDecimal> balances);
      /** Ids whose balance feeds the total: counted kinds, rentals, and rentals' linked loans. */
      static Set<UUID> counting(boolean residenceFlagged, List<Account> counted);
      /** The link_rental_loan condition from Global Constraints. */
      static boolean rentalLoanUnlinked(boolean residenceFlagged, List<Account> counted);
  }
  ```

  The caller computes `residenceFlagged` once from all the user's accounts (`context.accounts()`, any state), so a sold residence, one in another currency, one with an open "same as" question, or a day before the residence's first snapshot still lets the rentals count; the flagged residence itself never counts. For the other three, the caller passes only accounts that `NetWorthCounting.counted(...)` keeps for that day, and resolves today's missing rows to `account.balance()` before calling, as the two current sums do.

- [ ] **Step 1: Write the failing tests** in `LegendAssetsTest`. Build `Account`s with `AccountBuilder`; balances are a `Map`.
  - `countsLiquidKinds`: cash 1,000 + investment 2,000 + retirement 3,000 + HSA 400 + crypto 50 → 6,450.00
  - `noResidenceFlaggedLeavesPropertyOut`: cash 1,000 + property 300,000 (unflagged) → 1,000.00
  - `rentalEquityCounts`: residence 500,000 (flagged), rental 400,000 linked to a mortgage of 300,000, cash 1,000 → 101,000.00
  - `residenceAndItsLoanAreLeftOut`: residence 500,000 linked to a mortgage of 450,000, plus cash 1,000 → 1,000.00
  - `underwaterRentalLowersTotal`: rental 200,000 with a linked loan of 250,000, a residence flagged, cash 100,000 → 50,000.00
  - `rentalWithLoanMissingThatDayCountsFullValue`: the linked loan has no entry in `balances` → full rental value
  - `otherAssetsAndDebtsLeftOut`: `other_asset` 40,000, an unlinked auto debt 10,000, cash 1,000 → 1,000.00
  - `rentalLoanUnlinkedWhenMortgageAndBareRental`: a residence flagged, a rental with no `linkedLoanId`, an open mortgage that no property links to → true. The same with the mortgage linked to the residence → false. With no residence flagged → false.
- [ ] **Step 2: Write the failing service and evaluator tests:**
  - `RankFactsServiceTest.averageUsesTodaysFlag`: a rental flagged today with 30 days of snapshots. `investedAssetsAverage` includes the rental's equity on every day.
  - `RankEvaluatorTest.staleRentalLoanMakesLegendUnverified`: facts with a stale `FactAccount` that `countsTowardLegend` → Legend `UNVERIFIED` with `reconnect_account`. A stale account with `countsTowardLegend` false (the residence's mortgage) leaves Legend decided by the numbers.
- [ ] **Step 3: Run** `cd backend && ./mvnw test -Dtest='LegendAssetsTest,RankFactsServiceTest,RankEvaluatorTest'`. Expected: FAIL (no `LegendAssets`).
- [ ] **Step 4: Implement** `LegendAssets` and switch both sums in `RankFactsService` to it. Delete `countsAsInvestedAsset` and the `CASH`/`INVESTMENT`/`RETIREMENT, HSA, CRYPTO` additions to `investedAssets`; the emergency-fund and brokerage sums stay. Set `countsTowardLegend` from `LegendAssets.counting(...)` and `rentalLoanUnlinked` from today's counted accounts. Update `RankFacts`' Javadoc for `investedAssets`.
- [ ] **Step 5: Run** `./mvnw test`. Expected: PASS. That includes the existing Legend cases in `RankScenarioTest` and `RankEvaluatorInvariantsTest` unchanged: with no property involved, the totals don't move.
- [ ] **Step 6: Commit** `feat(ranks): count rental equity toward legend`

### Task 3: The link-your-loan hint and the flag in the UI

**Files:**
- Modify:
  - Backend:
    - `ranks/RankResult.java`: add a nullable `String hint` to `Status`; the existing constructors pass `null`
    - `ranks/RankEvaluator.java`: Legend's status carries `"link_rental_loan"` when `facts.rentalLoanUnlinked()`
    - `ranks/RankView.java`: a nullable `hint` after `lockedReason`
    - the place that builds `RankView` from a `Status` (`RankService`)
  - Frontend:
    - run `npm run gen:api`
    - `frontend/src/lib/rank-text.ts`: a `hints` record and an exported `rankHint(rank)`
    - `frontend/src/features/ranks/Ladder.tsx`: renders the hint under the rank's progress
    - `frontend/src/features/accounts/EditAccountDialog.tsx`: a checkbox for property, following the emergency-fund checkbox
    - `frontend/src/features/accounts/text.ts`: `form.primaryResidence` and `form.primaryResidenceHint`, with the copy from Global Constraints
- Test: `backend/.../ranks/RankControllerTest.java`, `RankEvaluatorTest.java`; `frontend/src/features/ranks/Ladder.test.tsx`, `frontend/src/features/accounts/EditAccountDialog.test.tsx`

**Interfaces:**
- Consumes: `RankFacts.rentalLoanUnlinked()` (Task 2), and `primaryResidence` on the account API (Task 1).
- Produces: JSON `hint` on each rank in `GET /api/v1/ranks` (null except Legend with the condition). This is additive to v1, so no `/v2`.

- [ ] **Step 1: Write the failing tests:**
  - `RankEvaluatorTest.legendHintsAtUnlinkedRentalLoan`: facts with `rentalLoanUnlinked` true → Legend's status `hint` is `"link_rental_loan"`. Every other rank's is null.
  - `RankControllerTest`: the Legend entry's JSON has `"hint":"link_rental_loan"` for that case, and `null` otherwise.
  - `Ladder.test.tsx`, `showsTheRentalLoanHint`: a Legend rank with `hint: "link_rental_loan"` shows the hint copy from Global Constraints.
  - `EditAccountDialog.test.tsx`, `propertyCanBePrimaryResidence`: for a property account, the "Primary residence" checkbox is shown, and checking it then saving sends `{"primaryResidence":true}`. For a cash account, it isn't shown.
- [ ] **Step 2: Run** `cd backend && ./mvnw test -Dtest='RankEvaluatorTest,RankControllerTest'` and `cd frontend && npx vitest run src/features/ranks/Ladder.test.tsx src/features/accounts/EditAccountDialog.test.tsx`. Expected: FAIL.
- [ ] **Step 3: Implement** the backend fields, then `npm run gen:api`, then the frontend.
- [ ] **Step 4: Run** `cd backend && ./mvnw test` and `cd frontend && npx vitest run && npx tsc --noEmit -p . && npm run format && npm run lint`. Expected: all pass.
- [ ] **Step 5: Check it in the browser** with the demo seed, or a manual home plus a manual rental and mortgage:
  - flagging the home moves the Legend progress by the rental's equity
  - the hint shows until the mortgage is linked to the rental
  - the checkbox is keyboard-usable with visible focus

  If you can't sign in, say so in the report.
- [ ] **Step 6: Commit** `feat(ranks): ask to link a rental's loan and set the primary residence`
