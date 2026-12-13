# Milestone 5R-a: The Reports Page — Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** A Reports page in the sidebar, between Plan and Money, covering any date range and filterable by account, category, and merchant. It has cash flow (a Sankey), spending by category and merchant with comparisons and a heatmap, income vs spending with savings rate, net worth by type, your rank at the top, a table behind every chart, CSV export, and a drill-down into the matching transactions.

**Milestone 5R is three plans**, each ending with software you can run:
- **5R-a (this plan):** the Reports page.
- **5R-b:** tags. It adds the tag filter to this page and a page for each tag.
- **5R-c:** monthly and yearly recaps, built on this plan's report functions.

5R-b and 5R-c are written when this one is done.

**Architecture:**
- **A new `reports` module** that reads `categories`, `networth`, `ranks`, `accounts`, and `user` through their public classes. Nothing depends on `reports`.
- **The hybrid read (ADR 0028):**
  - `ReportTotals` returns month × category totals. It reads `monthly_totals` when the view has no account or merchant filter and the range is whole months. Otherwise it sums `transactions` in the range through indexes, with exactly the exclusions `monthly_totals` uses.
- **Pure core, thin shell** (as in M4 and M5a): `ReportRange` and `ReportMath` are plain classes. `ReportService` gathers the inputs, and `ReportController` serves JSON and CSV.
- **Frontend:** `features/reports`, with range and filters in the URL, Recharts 3.11 (already a dependency) for every chart, and a table toggle per section. Account detail's transaction row moves to `components/`, so the drill-down can reuse it.

**Tech Stack:** as in M5a. No new dependencies.

**Spec:**
- `docs/superpowers/specs/2026-12-13-reports-and-tags-design.md`: Goals, the Reports page, Speed, and Tests that matter. Recaps and tags belong to 5R-b and 5R-c.
- `docs/design.md`: "Reports and monthly and yearly recaps", "Categories and transfers", Navigation.
- `CLAUDE.md`: "Rules that must not break", especially the speed rule's filtered-query line.
- No mockup exists for Reports. Use the `frontend-design` skill for the page, inside the design tokens.

## Global Constraints

- **Money:** money is `BigDecimal` and crosses the API as a decimal string (ADR 0017). Money out is negative in storage (ADR 0019). Spending is reported as a positive number, and a refund lowers it.
- **What counts** (the same as `MonthlyTotalsRepository.insertSql`):
  - Left out: pending rows, split parents (their lines count), rows dated after their account closed, and accounts outside the home currency.
  - A row with no category counts as `uncategorized`.
  - Spending is the categories of kind `spending`; income is kind `income`. Kind `transfer` is neither.
- **Income in reports is every Income-group category.** Interest, dividends, and tax refunds are included, each shown as its own source. This differs from free money and Platinum, which leave those three out. *(Flagged for the maintainer at handoff.)*
- **Invested** uses the same measure as `RankFactsRepository.investedByDay`: outflows categorized `transfer.investment` from an account whose kind isn't `investment`, `retirement`, or `hsa`, shown as a positive number. Entered monthly contributions are not added, and a line says payroll contributions aren't shown.
- **Kept in cash** = income − spending − invested. When that is below zero, a `from_savings` source carries its absolute value, and Kept in cash is 0 and not drawn.
- **Saved** = income − spending. The savings rate is saved ÷ income, rounded to a whole percent HALF_UP, and null when income ≤ 0.
- **Today** is the owner's date (`UserRepository.timeZone`, injected `Clock`). Pure classes take `LocalDate today`.
- **Ranges:**
  - `this_month` runs from the 1st to today.
  - `last_month` is the whole previous month.
  - `ytd` runs from Jan 1 to today.
  - `last_12_months` is the 12 whole months before the current one. It's the default.
  - `year:YYYY` is the whole year, up to today for the current year.
  - `custom:YYYY-MM-DD..YYYY-MM-DD` takes any two dates. `from` must be ≤ `to` and `to` ≤ today, or the error is `validation_failed` on field `range`: "Pick a start date on or before the end date, and no later than today."
  - **Previous period** is the same number of days ending the day before `from`.
- **Months in a range** are the calendar months it touches. A partial month counts as one when working out per-month averages.
- **12-month average:** the average month over the 12 complete months ending with the last complete month on or before `to`, or fewer if that's all the history there is. It's null with fewer than 2 months, matching Gold's rule.
- **Filters apply to every section except Net worth.** Income is whatever income matches the filters. A section with no matching income returns `noIncome: true` instead of chart data.
- **Speed:** every report endpoint returns in under 500 ms on the full demo seed. Unfiltered whole-month month × category totals read `monthly_totals`. Merchant breakdowns and filtered views are indexed range queries, which CLAUDE.md allows.
- **API:** everything lives under `/api/v1/reports`, returns 401 without a session, and is scoped to the user. Types reach the frontend only through `npm run gen:api`.
- **UI:**
  - Every chart has a "Table" toggle, and color is never the only signal: the heatmap prints its amounts.
  - Money and dates are formatted with `Intl` (`lib/money.ts`).
  - Copy lives in `features/reports/text.ts`.

## Review Focus

1. **A range with nothing in it** (a custom range before the first transaction, or a filter that matches nothing). Every section shows an empty state, not a crash or a $0 Sankey. Pinned in Task 3: `emptyRangeGivesEmptySections`, and Task 6: `aRangeBeforeAnyDataIsEmptyNotAnError`.
2. **Spending plus investing above income** (a month of big bills). The Sankey must still balance through `from_savings`, never with a negative flow. Pinned in Task 3: `spendingAboveIncomeBalancesFromSavings`.
3. **A month boundary in the user's time zone.** A transaction dated the 1st belongs to that month, and "this month" starts on the user's 1st, not the server's. Pinned in Task 1: `thisMonthStartsOnTheUsersFirst`.
4. **An account filter with a transfer to an unselected account.** It must not show as income or spending. Pinned in Task 2: `transfersStayOutWhenOneSideIsFilteredOut`.
5. **A refund larger than the month's purchases in a category.** That category's spending goes negative and lowers the total. It's never shown as income. Pinned in Task 3: `aNetRefundLowersSpendingAndIsNeverIncome`.

---

## File Structure

```
docs/adr/0028-reports-read-totals-or-filtered-ranges.md
backend/src/main/resources/db/migration/V30__report_indexes.sql   (only if Task 7's plans need it)

backend/src/main/java/com/rankedfinance/
  reports/  ReportRange.java  ReportFilter.java
            ReportTotals.java  MonthCategoryTotal.java  MerchantTotal.java
            ReportMath.java  (CashFlow, SpendingReport, IncomeSpending records)
            NetWorthByType.java  ReportRankLine.java
            ReportService.java  ReportController.java  ReportCsv.java
            ReportTransactionsRepository.java
            (responses: ReportResponse, CashFlowView, SpendingView, IncomeSpendingView,
             NetWorthView, RankLineView, MerchantOption)
  ranks/    RankRepository.java   (historyBetween)
  networth/ NetWorthRepository.java (byTypeBetween)

frontend/src/
  components/TransactionRowView.tsx           (moved from features/accounts/TransactionList.tsx)
  app/shell/nav.ts  app/router.tsx  app/routes.test.tsx
  features/reports/  ReportsPage.tsx  api.ts  url-state.ts  url-state.test.ts
                     RangePicker.tsx  FilterBar.tsx  RankLine.tsx  SectionCard.tsx
                     CashFlowSection.tsx  SpendingSection.tsx  IncomeSpendingSection.tsx
                     NetWorthSection.tsx  DrillDown.tsx  text.ts
  .oxlintrc.json   (features/reports override)
```

---

### Task 1: Ranges and filters

**Files:**
- Create: `reports/ReportRange.java`, `reports/ReportFilter.java`
- Test: `reports/ReportRangeTest.java` (plain JUnit)

**Interfaces:**
- `public record ReportRange(String key, LocalDate from, LocalDate to)`
  - `static ReportRange parse(String value, LocalDate today)`. Null or blank gives `last_12_months`. Errors are as in Global Constraints.
  - `ReportRange previous()`
  - `boolean wholeMonths()`: `from` is a 1st and `to` is a month's last day, or `to` is today within the current month.
  - `List<YearMonth> months()`
- `public record ReportFilter(Set<UUID> accountIds, Set<String> categoryKeys, Set<String> merchantKeys)`
  - `boolean readsMonthlyTotals()`: true when `accountIds` and `merchantKeys` are empty.
  - `boolean isEmpty()`.

- [ ] **Step 1: Write the failing tests:**
  - `defaultIsTheLast12WholeMonths`: today 2026-12-13 gives 2025-12-01..2026-11-30.
  - `thisMonthStartsOnTheUsersFirst`: today 2026-12-01 gives 2026-12-01..2026-12-01.
  - `ytdAndYear`: `ytd` gives 2026-01-01..2026-12-13. `year:2025` gives the whole year. `year:2026` ends 2026-12-13.
  - `customValidates`: `custom:2026-03-05..2026-03-01` and a `to` after today throw `ApiException` with field `range`.
  - `previousIsTheSameLengthBefore`: 2026-03-01..2026-03-31 gives 2026-01-29..2026-02-28.
  - `wholeMonthsDetectsPartialRanges`: `custom:2026-03-05..2026-04-30` is false. `this_month` is true.
- [ ] **Step 2: Run** `cd backend && ./mvnw test -Dtest=ReportRangeTest`. Expected: FAIL (no class).
- [ ] **Step 3: Implement.**
- [ ] **Step 4: Run** the same. Expected: PASS.
- [ ] **Step 5: Commit** `feat(reports): parse report ranges and filters`

---

### Task 2: Report totals (the hybrid read)

**Files:**
- Create: `docs/adr/0028-reports-read-totals-or-filtered-ranges.md`, `reports/ReportTotals.java`, `reports/MonthCategoryTotal.java`, `reports/MerchantTotal.java`
- Modify: `docs/adr/README.md`
- Test: `reports/ReportTotalsTest.java` (`@JdbcTest` + Testcontainers)

**Interfaces:**
- **ADR 0028:**
  - **Decision:** unfiltered or category-only views over whole months read `monthly_totals`. Account and merchant filters, partial-month ranges, and merchant breakdowns sum `transactions` over an indexed date range.
  - **Rejected:** a wider rollup table (write-side upkeep on every recategorize, transfer match, and import), and querying transactions for everything (sums all history for 10-year views).
  - **Consequence:** two paths that a test proves agree.
- `public record MonthCategoryTotal(YearMonth month, String categoryKey, CategoryKind kind, BigDecimal amount)`. The amount is signed as stored.
- `public record MerchantTotal(String merchantKey, String merchant, BigDecimal spending, int count)`. Spending is positive.
- `ReportTotals`:
  - `List<MonthCategoryTotal> byMonthAndCategory(UUID userId, ReportRange range, ReportFilter filter)`
  - `List<MerchantTotal> topMerchants(UUID userId, ReportRange range, ReportFilter filter, int limit)`: spending kinds only, ordered by spending descending, then merchant key.
  - `Map<YearMonth, BigDecimal> investedByMonth(UUID userId, ReportRange range, ReportFilter filter)`: the Invested measure from Global Constraints, using the `(user_id, category_id, date)` index.
  - The transactions path filters `date >= :from and date <= :to` on the raw column. The WHERE clause copies the exclusions from `MonthlyTotalsRepository.insertSql`. Extract that shared fragment into a package-visible constant in `categories` (`MonthlyTotalsRepository.COUNTED_ROWS`) and use it from both, so they can't drift.

- [ ] **Step 1: Write the failing tests.** Seed each with the existing test builders: two accounts (checking, credit card), plus one CAD account on a USD install.
  - `bothPathsAgreeOnWholeMonths`: seed purchases, a refund, income, a pending charge, a split parent with two lines, an uncategorized outflow, a matched transfer, and a CAD purchase. Totals from the monthly-totals path equal totals from the transactions path (forced through a package-private `fromTransactions(...)`).
  - `accountFilterCountsOnlyThatAccount`
  - `transfersStayOutWhenOneSideIsFilteredOut`: filter to checking only. A checking → savings transfer appears in neither spending nor income.
  - `merchantFilterAndTopMerchants`: three merchants. The top 2 come in spending order, and a refund at a merchant lowers its total.
  - `partialMonthRangeReadsTransactions`: `custom:2026-03-05..2026-03-20` counts only those days.
  - `investedCountsOnlyMovesFromNonInvestmentAccounts`: checking → brokerage counts. Brokerage → IRA doesn't.
  - `anotherUsersRowsAreInvisible`
- [ ] **Step 2: Run** `./mvnw test -Dtest=ReportTotalsTest`. Expected: FAIL.
- [ ] **Step 3: Implement**, including the `COUNTED_ROWS` extraction. `MonthlyTotalsRepositoryTest` must still pass unchanged.
- [ ] **Step 4: Run** `./mvnw test -Dtest='ReportTotalsTest,MonthlyTotalsRepositoryTest'`. Expected: PASS.
- [ ] **Step 5: Commit** `feat(reports): read report totals from monthly totals or a filtered range`

---

### Task 3: Report math

**Files:**
- Create: `reports/ReportMath.java`
- Test: `reports/ReportMathTest.java` (plain JUnit)

**Interfaces:**
- `public record CashFlow(List<Flow> sources, List<Flow> uses, BigDecimal income, BigDecimal spending, BigDecimal invested, BigDecimal saved, BigDecimal keptInCash, BigDecimal fromSavings, Integer savingsRate, boolean noIncome)`
  - `record Flow(String key, BigDecimal amount)`
  - `sources` are the income categories, plus `from_savings` when it's above 0.
  - `uses` are the spending category groups, then `invested`, then `kept_in_cash` when it's above 0. A group with net spending ≤ 0 is left out of `uses` but still lowers `spending`.
- `public record SpendingReport(List<Line> groups, List<MonthRow> months, BigDecimal total, BigDecimal previousTotal, BigDecimal monthlyAverage)`
  - `record Line(String key, BigDecimal amount, BigDecimal previous, BigDecimal monthlyAverage, List<Line> categories)`
  - `record MonthRow(YearMonth month, Map<String, BigDecimal> byGroup, BigDecimal total)`
  - `monthlyAverage` is null with fewer than 2 complete months.
- `public record IncomeSpending(List<Month> months, boolean noIncome)`, with `record Month(YearMonth month, BigDecimal income, BigDecimal spending, BigDecimal saved, Integer savingsRate)`
- `public final class ReportMath`:
  - `static CashFlow cashFlow(List<MonthCategoryTotal> totals, Map<YearMonth, BigDecimal> invested, Map<String, String> groupOfCategory)`
  - `static SpendingReport spending(List<MonthCategoryTotal> current, List<MonthCategoryTotal> previous, List<MonthCategoryTotal> averageWindow, int averageMonths, Map<String, String> groupOfCategory)`
  - `static IncomeSpending incomeSpending(List<MonthCategoryTotal> totals, List<YearMonth> months)`: every month in the range appears, with zeros for a month with no rows.

- [ ] **Step 1: Write the failing tests:**
  - `cashFlowBalances`: income 6,000, spending 4,000, invested 1,500 gives kept in cash 500, saved 2,000, rate 33, and sources sum = uses sum.
  - `spendingAboveIncomeBalancesFromSavings`: income 3,000, spending 3,800, invested 500 gives from_savings 1,300 and no `kept_in_cash` flow.
  - `noIncomeFlagsTheSection`: spending only gives `noIncome` true and `savingsRate` null.
  - `aNetRefundLowersSpendingAndIsNeverIncome`: shopping −200 net (refund larger than purchases) lowers total spending by 200. `income` is unchanged, and shopping isn't a use.
  - `spendingComparesWithPreviousAndAverage`: exact totals, previous, and average per group and category.
  - `averageNeedsTwoMonths`: one month of window gives a null `monthlyAverage`.
  - `incomeSpendingFillsEmptyMonths`
  - `emptyRangeGivesEmptySections`: no totals gives empty lists, `noIncome` true, and zeros, with no exception.
- [ ] **Step 2: Run** `./mvnw test -Dtest=ReportMathTest`. Expected: FAIL.
- [ ] **Step 3: Implement.** Round money to cents HALF_UP only at the end.
- [ ] **Step 4: Run** the same. Expected: PASS.
- [ ] **Step 5: Commit** `feat(reports): compute cash flow, spending comparisons, and savings rate`

---

### Task 4: Net worth by type and rank changes in a range

**Files:**
- Modify: `networth/NetWorthRepository.java`, `ranks/RankRepository.java`
- Create: `reports/NetWorthByType.java`, `reports/ReportRankLine.java`
- Test: `networth/NetWorthRepositoryTest.java`, `ranks/RankRepositoryTest.java` (both `@JdbcTest`), `reports/NetWorthByTypeTest.java` (plain JUnit)

**Interfaces:**
- `NetWorthRepository.byTypeBetween(UUID userId, String currency, LocalDate from, LocalDate to, boolean monthEnds) -> List<TypeDay>`
  - `record TypeDay(LocalDate date, String group, BigDecimal value)`. The group is `AccountKind.group()` (cash, investments, liabilities, property), and liabilities are negative, as Home signs them.
  - Uses the same `counted_accounts` / currency / `closed_on` rules as `HISTORY`.
  - `monthEnds` keeps each month's last day plus `to`. Use it when the range is longer than 366 days; otherwise every day.
- `RankRepository.historyBetween(UUID userId, LocalDate from, LocalDate to) -> List<HistoryEntry>`, in date order.
- `NetWorthByType.of(List<TypeDay>) -> NetWorthView(List<Point> points, Map<String, BigDecimal> change)`
  - `record Point(LocalDate date, Map<String, BigDecimal> byGroup, BigDecimal total)`
  - `change` is last − first per group. For liabilities, a positive change means debt went down.
- `ReportRankLine.of(Optional<Rank> held, List<HistoryEntry> inRange) -> RankLineView(String held, List<RankChange> changes)`, with `record RankChange(LocalDate date, String rank, String kind)`, leaving out `started`.

- [ ] **Step 1: Write the failing tests:**
  - `byTypeMatchesHomesGroups`: one account of each kind. Values match `NetWorthService.netWorth` group totals on the last day.
  - `monthEndsKeepsLastDayOfEachMonthAndTheEnd`
  - `closedAccountDropsAfterItsCloseDate`
  - `historyBetweenIsBoundedAndOrdered`
  - `changePerTypeIncludingDebtPaidDown`: liabilities −10,000 → −8,000 gives a change of +2,000.
- [ ] **Step 2: Run** `./mvnw test -Dtest='NetWorthRepositoryTest,RankRepositoryTest,NetWorthByTypeTest'`. Expected: FAIL.
- [ ] **Step 3: Implement.**
- [ ] **Step 4: Run** the same. Expected: PASS.
- [ ] **Step 5: Commit** `feat(reports): read net worth by type and rank changes over a range`

---

### Task 5: Drill-down transactions and merchant options

**Files:**
- Create: `reports/ReportTransactionsRepository.java`
- Test: `reports/ReportTransactionsRepositoryTest.java` (`@JdbcTest`)

**Interfaces:**
- `TransactionPage page(UUID userId, ReportRange range, ReportFilter filter, DrillDown target, String cursor, int limit)`
  - `record DrillDown(String categoryKey, String groupKey, String merchantKey, YearMonth month, String flow)`. All fields are nullable and combine with AND. `flow` is one of `income`, `spending`, `invested`.
  - Returns the existing `TransactionRow` / `TransactionPage`, newest first, with keyset paging via `PageCursor` as `AccountTransactionsRepository` does.
  - Counts exactly the rows `ReportTotals` counts, through `COUNTED_ROWS`. Pending rows are left out here, unlike Account detail.
- `List<MerchantOption> merchants(UUID userId, String q, int limit)`, with `record MerchantOption(String merchantKey, String merchant, int count)`
  - Prefix and substring match on `merchant_key` (upper-cased `q`), ordered by count descending, limit 20.

- [ ] **Step 1: Write the failing tests:**
  - `drillDownTotalsMatchReportTotals`: summing every page for category `food.groceries` in a range equals that category's `ReportTotals` amount.
  - `pagesAreStableAcrossTwoCalls`
  - `merchantSearchFindsBySubstring`
  - `pendingRowsAreNotInDrillDown`
- [ ] **Step 2: Run** `./mvnw test -Dtest=ReportTransactionsRepositoryTest`. Expected: FAIL.
- [ ] **Step 3: Implement.**
- [ ] **Step 4: Run** the same. Expected: PASS.
- [ ] **Step 5: Commit** `feat(reports): list the transactions behind a report total`

---

### Task 6: The reports API and CSV

**Files:**
- Create: `reports/ReportService.java`, `reports/ReportController.java`, `reports/ReportCsv.java`, and the response records
- Test: `reports/ReportControllerTest.java` (`@WebMvcTest`), `reports/ReportServiceTest.java` (`@SpringBootTest`, one happy path over seeded data), `reports/ReportCsvTest.java` (plain JUnit)

**Interfaces:**
- `GET /api/v1/reports?range=&accountId=&categoryKey=&merchantKey=` returns `ReportResponse(String range, LocalDate from, LocalDate to, String currency, RankLineView rank, CashFlowView cashFlow, SpendingView spending, IncomeSpendingView incomeSpending, NetWorthView netWorth)`. The views are the Task 3 and 4 records, with money as strings.
  - `categoryKey` also accepts a group key, which expands to its categories.
  - Unknown account ids, category keys, or merchant keys give `validation_failed`.
- `GET /api/v1/reports/{section}.csv` (sections: `cash-flow`, `spending`, `income-spending`, `net-worth`) takes the same parameters.
  - Returns `text/csv; charset=utf-8` with `Content-Disposition: attachment; filename="ranked-finance-<section>-<from>-<to>.csv"`.
  - Amounts are plain decimals (`-1234.56`), never formatted. The header row is fixed in `ReportCsv`.
  - A cell starting with `=`, `+`, `-` (non-numeric), or `@` is prefixed with `'` to stop CSV formula injection in merchant names.
- `GET /api/v1/reports/transactions?…&categoryKey=&groupKey=&merchantKey=&month=&flow=&cursor=&limit=` returns `TransactionPage`.
- `GET /api/v1/reports/merchants?q=` returns `List<MerchantOption>`.
- `ReportService.report(UUID userId, ReportRange range, ReportFilter filter)` is the one function recaps and Ask will call later.

- [ ] **Step 1: Write the failing tests:**
  - `ReportControllerTest`:
    - `unauthenticatedIs401`
    - `badRangeIs400OnFieldRange`
    - `unknownAccountIs400`
    - `csvHasHeaderAndAttachmentName`
  - `ReportCsvTest`:
    - `formulaCellsAreEscaped`: the merchant `=HYPERLINK("x")` becomes `'=HYPERLINK("x")`, and `-12.50` stays numeric.
  - `ReportServiceTest`:
    - `aRangeBeforeAnyDataIsEmptyNotAnError`
    - `reportSectionsAgreeWithEachOther`: cash-flow spending = spending total = the sum of income-vs-spending spending, for the same range.
- [ ] **Step 2: Run** `./mvnw test -Dtest='ReportControllerTest,ReportCsvTest,ReportServiceTest'`. Expected: FAIL.
- [ ] **Step 3: Implement.**
- [ ] **Step 4: Run** `./mvnw verify`. Expected: PASS, including `ModularityTest`.
- [ ] **Step 5: Run** `cd frontend && npm run gen:api` and commit the regenerated schema with the backend.
- [ ] **Step 6: Commit** `feat(reports): serve reports, csv exports, and drill-downs`

---

### Task 7: Speed at full size

**Files:**
- Modify: `demo/DemoSeederFullSizeTest.java`
- Create: `V30__report_indexes.sql`, only if a plan shows a sequential scan on `transactions`

**Interfaces:** none new. Each timing uses the existing `time(name, budgetMillis, run, explain…)` pattern, with SQL read from the class that runs it.

- [ ] **Step 1: Add timings:**
  - `Reports last 12 months, unfiltered`: 300 ms, and its plan must show `monthly_totals`.
  - `Reports all 10 years, unfiltered`: 500 ms.
  - `Reports 10 years filtered to one merchant (STARBUCKS)`: 500 ms.
  - `Reports last 12 months filtered to checking`: 300 ms.
  - `Drill-down first page, groceries, 10 years`: 100 ms.
- [ ] **Step 2: Run** `cd backend && ./mvnw test -Dtest=DemoSeederFullSizeTest -Ddemo.fullSize=true`. Expected: every budget met. A miss gets an index (a new `V30`) or a query fix, never a raised budget.
- [ ] **Step 3: Commit** `perf(reports): time reports against the full demo seed`

---

### Task 8: The Reports page: route, nav, range, filters, rank line

**Files:**
- Create: `features/reports/ReportsPage.tsx`, `api.ts`, `url-state.ts`, `url-state.test.ts`, `RangePicker.tsx`, `FilterBar.tsx`, `RankLine.tsx`, `SectionCard.tsx`, `text.ts`
- Modify: `app/shell/nav.ts` (Reports after Plan, lucide `ChartColumn` icon), `app/router.tsx` (`reports`), `app/routes.test.tsx` (nav order), `frontend/.oxlintrc.json` (a `features/reports` override like `features/money`'s), `lib/query-keys.ts` (`reportsQueryKey`)

**Interfaces:**
- `url-state.ts`:
  - `parseReportParams(search: URLSearchParams): ReportParams`
  - `toSearch(params: ReportParams): URLSearchParams`
  - `type ReportParams = { range: string; accountIds: string[]; categoryKeys: string[]; merchantKeys: string[] }`
  - Repeated keys (`accountId=a&accountId=b`), and the default range is omitted from the URL.
- `api.ts`: `useReport(params)`, `useReportTransactions(params, target)` (infinite), `useMerchantOptions(q)`, and `reportCsvUrl(section, params)`.
- `SectionCard` takes `title`, `chart`, `table`, `csvSection`, and `note?`. The "Table" toggle is a `SegmentedControl` (Chart / Table), and "Export CSV" is a plain link to `reportCsvUrl`.

- [ ] **Step 1: Write the failing tests:**
  - `url-state.test.ts`: `roundTripsEveryFilter`, `defaultRangeIsOmitted`, and `unknownParamsAreIgnored`.
  - `routes.test.tsx`: the nav order becomes Home, Plan, Reports, Money, Accounts, Ranks.
- [ ] **Step 2: Run** `cd frontend && npx vitest run src/features/reports src/app/routes.test.tsx`. Expected: FAIL.
- [ ] **Step 3: Implement.**
  - The page shows the rank line at the top (the held rank's medal, plus "Earned Gold on Mar 4" for changes in range), then the range picker and filters, then four `SectionCard` placeholders filled in by Task 9.
  - The filters are multi-selects: accounts from `useAccounts`, categories grouped by group from `lib/categories.ts`, and merchants via search.
  - When filters are on, "Clear filters" appears.
- [ ] **Step 4: Run** the same. Expected: PASS.
- [ ] **Step 5: Run** `npm run format && npm run lint && npx tsc -b`. Expected: clean.
- [ ] **Step 6: Commit** `feat(web): add the reports page with range, filters, and rank line`

---

### Task 9: The four sections and the drill-down

**Files:**
- Create: `features/reports/CashFlowSection.tsx`, `SpendingSection.tsx`, `IncomeSpendingSection.tsx`, `NetWorthSection.tsx`, `DrillDown.tsx`
- Move: Account detail's transaction row from `features/accounts/TransactionList.tsx` to `components/TransactionRowView.tsx`. Account detail imports it from there, with no visual change.

**Interfaces:** consumes `ReportResponse` (generated types), `useReportTransactions`, and `TransactionRowView`.

- **Cash flow:**
  - A Recharts `Sankey`, sources on the left and uses on the right. Nodes are labeled with name and amount, and the colors come from the category-group palette in `category-icons.ts`.
  - The line under it reads "You saved $2,000 (33%): $1,500 invested, $500 kept in cash" (the copy is in `text.ts`), plus the payroll-contributions note.
  - `noIncome` shows "No income matches these filters" in place of the chart.
- **Spending:**
  - A groups table that expands to categories (amount, previous, change, average/month), then a top-merchants table.
  - Then a heatmap of months × groups: CSS grid cells, shade by amount within the visible max, the amount printed in each cell, and the AA text color chosen per shade.
  - Then a monthly total line chart.
- **Income vs spending:** a Recharts bar pair per month, with the savings rate as a labeled line on a second axis and "—" when null. `noIncome` shows the same one line.
- **Net worth:**
  - A stacked area by group, with liabilities below zero, plus a change row per group ("Debt paid down $2,000" / "New debt $500").
  - When filters are on: "Net worth always covers all your accounts."
- **Drill-down:**
  - Clicking a table row, heatmap cell, Sankey node, or merchant opens a side panel (the existing `Modal` pattern on phones).
  - The panel lists the matching transactions with `TransactionRowView`, server-paginated and virtualized with `@tanstack/react-virtual`.
  - A category changed inline there refetches the report.

- [ ] **Step 1: Implement** the sections and the move. Layout and styling get no tests (CLAUDE.md). The behavior that protects the user is covered by the API tests.
- [ ] **Step 2: Run** `npx vitest run` and `npx tsc -b`. Expected: PASS, including Account detail's existing tests unchanged after the move.
- [ ] **Step 3: Run** `npm run format && npm run lint`. Expected: clean.
- [ ] **Step 4: Commit** `feat(web): draw cash flow, spending, income, and net worth reports`

---

### Task 10: Browser check (with the maintainer)

- [ ] **Step 1:** Seed the demo person (`--seed-demo`), run the backend and `npm run dev`, and open `/reports` on desktop and at phone width, in light and dark.
- [ ] **Step 2:** Check the following with the maintainer:
  - Every range preset.
  - An account filter and a merchant filter, and a filter with no income (the one-line notes).
  - The table toggles.
  - Each CSV opens in a spreadsheet.
  - A drill-down's total matches the row it came from.
  - Keyboard-only use, with visible focus.
  - The page loads in under 500 ms (network tab).
- [ ] **Step 3:** Record any look decisions in `docs/design.md` under the Reports section ("Look, from the 5R-a browser check"), and fix what the maintainer asks for.
- [ ] **Step 4: Commit** `docs(plan): record the reports page browser check`
