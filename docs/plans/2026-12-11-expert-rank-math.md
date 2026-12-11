# Expert Rank Math Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Bring three rank measurements in line with how financial planners calculate them:
- yearly expenses from a 12-month average;
- Platinum's 15% counting payroll contributions and the employer match;
- pre-tax retirement money counting at 85% toward Diamond through Legend.

**Architecture:**
- **Expenses:** `SpendingMonths` averages instead of taking the median, over a window read from `ranks.json`.
- **Payroll contributions:** the existing `accounts.monthly_contribution` is redefined as contributions outside your bank. Linked accounts may now carry it, and it's added to both sides of Platinum's share.
- **Pre-tax discount:**
  - A new `accounts.tax_treatment` (`pre_tax` | `roth`) is derived from the provider subtype at sync time, defaults by kind, and can be edited.
  - `LegendAssets` discounts pre-tax retirement balances by `preTaxDiscount` from `ranks.json`.

**Tech Stack:** Java 25, Spring Boot 4, `JdbcClient`, Flyway, JUnit and Testcontainers; React 19, Vitest.

**Spec:** `docs/design.md` (Dec 11, 2026):
- "Expenses for Gold and for Diamond through Legend"
- "Pre-tax retirement money counts at 85% toward Diamond through Legend"
- "Contributions outside your bank" (under Platinum's "15% of income")

## Global Constraints

- **Expenses:**
  - Use the mean of the most recent complete calendar months, up to `averageMonths` = 12 (Gold param in `ranks.json`, replacing `medianMonths`).
  - Need at least `minMonths` = 2, or expenses are unknown.
  - Do the money math in `BigDecimal` with `RoundingMode.HALF_EVEN` to 2 decimals.
  - Debt-payment exclusion for Diamond through Legend is unchanged.
- **Pre-tax:**
  - Column `tax_treatment text check (tax_treatment in ('pre_tax','roth'))`, nullable, meaning "use the default".
  - The default: `RETIREMENT` is `pre_tax`. Every other kind counts in full and ignores the column.
  - Plaid subtypes:
    - containing `roth` (e.g. `roth`, `roth 401k`) map to `roth`;
    - `401k`, `403b`, `457b`, `ira`, `sep ira`, `simple ira`, `keogh`, `pension`, `profit sharing plan`, `thrift savings plan` map to `pre_tax`;
    - anything else maps to null.
  - The user can set `taxTreatment` through `PATCH /api/v1/accounts/{id}` for retirement accounts only. Other kinds get a 400 on `taxTreatment` with "Only a retirement account has a tax treatment."
  - `preTaxDiscount` is `"0.15"`, a Legend param in `ranks.json`. `RankRules` rejects values outside `[0, 1)` at load.
  - The discount applies to Diamond through Legend's counted total and to the growing part used by projections.
  - Net worth, Home, and every other rank are unchanged.
- **Contributions outside the bank:**
  - `monthlyContribution` is allowed on linked and hand-entered `INVESTMENT`, `RETIREMENT` and `HSA` accounts.
  - Platinum's window gets: invested = detected transfers + entered contributions; income = income deposits + entered contributions.
  - Projections (`RankPaceService`) already add `monthlyContributions` to additions. Leave that as it is.
  - UI copy: label "Monthly contribution from your paycheck or employer"; hint "Payroll deductions and employer match that don't pass through your bank. Leave transfers from your bank out; they're counted already."
- **General:**
  - Money is `BigDecimal`. Rank rules are test-first and pure.
  - Every SQL statement runs in at least one test against real Postgres. Every query is scoped by `user_id`.
  - The schema change is a new Flyway file, `V27__tax_treatment.sql`.
  - API types come from `npm run gen:api`. API changes are additive to v1.

## Review Focus

1. **One expensive month.** An annual $1,200 insurance premium in one of 12 months raises yearly expenses by exactly $1,200, so monthly expenses go up $100. The median would have ignored it. Pinned by `anAnnualPremiumCountsInTheAverage` (Task 1).
2. **A Roth 401(k) counts in full.** A linked account with subtype `roth 401k` gets `roth` and full value. Pinned by `rothSubtypesCountInFull` (Task 2).
3. **The discount touches only Diamond through Legend.** Net worth and the emergency fund are unchanged, and the stacked ranks below Diamond don't move. Pinned by `preTaxDiscountLeavesNetWorthAlone` (Task 2).
4. **A payroll saver passes Platinum.** Take-home of $5,000, nothing transferred from the bank, and a 401(k) carrying a $900 monthly contribution gives 900 ÷ 5,900 ≈ 15.25%, which is met. Pinned by `payrollContributionsCountTowardPlatinum` (Task 3).
5. **No double counting.** A brokerage funded by a detected $500 bank transfer, with no entered contribution, counts $500 once, and income is unchanged. Pinned by `bankTransfersCountOnce` (Task 3).

---

### Task 1: Expenses are a 12-month average

**Files:**
- Modify:
  - `backend/src/main/java/com/rankedfinance/ranks/SpendingMonths.java`: `median(...)` becomes `average(List<BigDecimal> monthly, int minMonths)`. `eligible` takes the window length.
  - `ranks/RankRules.java`: `averageMonths()` replaces `medianMonths()`.
  - `backend/src/main/resources/ranks/ranks.json`: in Gold's params, `"averageMonths": 12` replaces `"medianMonths": 6`.
  - `ranks/RankFactsService.java`: the callers.
- Test: `SpendingMonthsTest.java`, `RankRulesTest.java`, plus any `RankFactsServiceTest` and `RankScenarioTest` cases whose expected spending was a median. Change only their numbers, and name each one in the report.

- [ ] **Step 1: Write the failing tests:**
  - `averagesTheMonths`: 3,000, 3,100 and 3,200 give 3,100.00.
  - `anAnnualPremiumCountsInTheAverage`: eleven months of 3,000.00 plus one of 4,200.00 give 3,100.00.
  - `fewerThanTwoMonthsIsUnknown`: one month gives empty.
  - `atMostTwelveMonths`: 14 eligible months use only the latest 12.
  - `RankRulesTest`: the shipped `averageMonths` is 12.
- [ ] **Step 2: Run** `cd backend && ./mvnw test -Dtest='SpendingMonthsTest,RankRulesTest'`. Expected: FAIL.
- [ ] **Step 3: Implement.**
- [ ] **Step 4: Run** `./mvnw test`. Expected: PASS.
- [ ] **Step 5: Commit** `fix(ranks): measure expenses as a 12-month average`

### Task 2: Pre-tax retirement money counts at 85%

**Files:**
- Create: `backend/src/main/resources/db/migration/V27__tax_treatment.sql`
- Modify:
  - `accounts/Account.java` (`String taxTreatment`, nullable), `AccountRepository.java` (select it, and `setTaxTreatment`), `UpdateAccountRequest.java`, `AccountResponse.java` (the effective value: column, or default by kind, or null for non-retirement), and `AccountService.java` (validation).
  - `sync/plaid/PlaidAccountKinds.java` (or wherever a synced account's fields are set): derive `tax_treatment` from the subtype when the account is first created. Never overwrite a value the user set.
  - `ranks/LegendAssets.java`: pre-tax `RETIREMENT` balances count at `(1 − preTaxDiscount)` in `total` and in the growing part.
  - `ranks/RankRules.java`: `preTaxDiscount()`, validated.
  - `ranks.json`: Legend gets `"preTaxDiscount": "0.15"`.
  - `ranks/RankFactsService.java` and `ranks/RankPaceService.java`: pass the discount wherever `LegendAssets` totals are computed.
  - `frontend/src/features/accounts/EditAccountDialog.tsx` and `text.ts`: a "Roth (after-tax)" checkbox for retirement accounts, with the hint "Roth money is already taxed, so it counts in full toward your rank; other retirement money counts at 85% for the tax due when you take it out."
- Test: `LegendAssetsTest`, `PlaidAccountKindsTest` (or the sync test that maps subtypes), `AccountControllerTest`, `RankRulesTest`, `RankFactsServiceTest`, and `EditAccountDialog.test.tsx`.

- [ ] **Step 1: Write the failing tests:**
  - `preTaxRetirementCountsAt85Percent`: a pre-tax 401(k) of 100,000 plus cash of 10,000 gives a Legend total of 95,000.00.
  - `rothSubtypesCountInFull`: subtypes `roth` and `roth 401k` map to `roth`; `401k` and `ira` map to `pre_tax`; `brokerage` maps to null. A `roth` account of 100,000 counts 100,000.00.
  - `preTaxDiscountLeavesNetWorthAlone`: with that 401(k), `RankFacts` net worth and the emergency fund are unchanged.
  - `aUserCanMarkARetirementAccountRoth`: PATCH `{"taxTreatment":"roth"}` gives 200, and GET shows `"roth"`. On a cash account it gives a 400 with the message from Global Constraints.
  - `aSyncDoesNotOverwriteTheUsersChoice`.
  - `RankRulesTest`: `preTaxDiscount` of 1.0 or −0.1 fails to load.
  - Frontend: a retirement account shows the Roth checkbox, and checking it sends `taxTreatment: "roth"`. A cash account doesn't show it.
- [ ] **Step 2: Run** the focused backend and frontend tests. Expected: FAIL.
- [ ] **Step 3: Implement.** Run `npm run gen:api` against the running backend.
- [ ] **Step 4: Run** `cd backend && ./mvnw test` and `cd frontend && npx vitest run && npx tsc --noEmit -p . && npm run format && npm run lint`. Expected: PASS.
- [ ] **Step 5: Commit** `feat(ranks): count pre-tax retirement money at 85% toward financial independence`

### Task 3: Payroll contributions count toward Platinum

**Files:**
- Modify:
  - `accounts/AccountService.java`: allow `monthlyContribution` on linked `INVESTMENT`, `RETIREMENT` and `HSA` accounts, in the `updateLinked` path as well as the manual one.
  - `ranks/RankFactsService.java` (`investing`): add the entered contributions to income as well as to invested.
  - `frontend/src/features/accounts/EditAccountDialog.tsx` and `text.ts`: show the contribution field for linked investing accounts too, with the label and hint from Global Constraints.
- Test: `RankFactsServiceTest` (real Postgres), `AccountControllerTest`, `EditAccountDialog.test.tsx`.

- [ ] **Step 1: Write the failing tests:**
  - `payrollContributionsCountTowardPlatinum`: income deposits 5,000 last month, no investment transfers, and a 401(k) with `monthly_contribution` 900. The `HabitWindow` has invested 900.00 and income 5,900.00, and Platinum's investing part is met.
  - `bankTransfersCountOnce`: a detected 500 transfer and no entered contribution give invested 500.00 and income unchanged.
  - `aLinkedRetirementAccountTakesAContribution`: PATCH `monthlyContribution` on a linked retirement account gives 200.
  - Frontend: the field shows for a linked retirement account, with the new label.
- [ ] **Step 2: Run** the focused tests. Expected: FAIL.
- [ ] **Step 3: Implement.**
- [ ] **Step 4: Run** the full backend and frontend checks. Expected: PASS.
- [ ] **Step 5: Commit** `fix(ranks): count payroll contributions toward platinum's 15%`
