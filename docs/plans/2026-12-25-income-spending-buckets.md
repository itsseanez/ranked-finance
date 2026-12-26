# Income and Spending Buckets Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** The Cash flow tab's income and spending chart shows days for a month, weeks for a quarter, months for a year, and years for very long custom dates, with a running "Saved so far" line by day and week.

**Architecture:** A pure `IncomeSpendingBuckets` picks the unit from a `ReportRange` and turns amounts into buckets. Days and weeks come from one new per-day query (at most 92 days); months and years reuse the month totals the report already reads. The API gains `unit` and `buckets` beside today's `months`. The browser draws them and does no sums.

**Tech Stack:** Java 25, Spring Boot 4, `JdbcClient`, Testcontainers; React 19, TypeScript, Recharts, Vitest, Testing Library.

**Spec:** `docs/superpowers/specs/2026-12-24-income-spending-buckets-design.md` (approved Dec 25, 2026).

**Branch:** `feature/income-spending-buckets`, stacked on `feature/peer-curves` (PR #79).

## Global Constraints

- Units: month → day; quarter → week; year and last 12 months → month; custom ≤ 31 days → day, ≤ 92 days → week, ≤ 36 calendar months touched → month, longer → year.
- Weeks start on Monday, cut at the period's edges. Years are calendar years.
- Additive API only. `incomeSpending.months` and `noIncome` keep their meaning.
- Buckets add up to `CashFlow.income` and `CashFlow.spending` for the same range, filters, and view.
- Money is `BigDecimal`, summed exactly and rounded HALF_UP to cents only on the way out.
- The per-day query runs only for day and week units, through the `(household_id, date)` index. No migration.
- Pending never counts, refunds lower spending, matched transfers are neither: use `ReportTotals.countedRows`.
- A running period's buckets go on to its calendar end; those starting after today have null amounts.
- UI text lives in `features/reports/text.ts`, with no semicolons. Dates and money use `Intl`.
- Generate API types from this branch's backend. Type-check with `npx tsc -b`. No tests for looks.

## Review Focus

1. The 5th of the month, before payday: spending bars show instead of "No income in this period." → Task 3 `spendingShowsByDayBeforeAnyIncome`.
2. Clicking this week's amount: the drill-down ends today, since the server refuses later dates. → Task 3 `thisWeeksDrillStopsAtToday`.
3. A refund larger than the day's purchases: spending is negative and Saved so far rises. → Task 1 `aRefundDayRaisesSavedSoFar`.
4. A ten-year custom range starting mid-year: the first year holds only the days in range, and the totals still match. → Task 2 `bucketsAddUpToCashFlowForEveryUnit`.
5. A range exactly at a cutoff (31, 92 days, 36 months) stays on the finer unit. → Task 1 `customRangesPickTheUnitByLength`.

---

### Task 1: Buckets and the per-day read

**Files:**
- Create: `backend/src/main/java/com/rankedfinance/reports/IncomeSpendingBuckets.java`, `DayFlow.java` (same package)
- Modify: `reports/ReportTotals.java`; `reports/SpendingPace.java` (only if `periodOf` or `fullPeriod` need wider access; both are already visible in the package)
- Test: `reports/IncomeSpendingBucketsTest.java` (plain JUnit), `reports/ReportTotalsTest.java`

**Interfaces:**
- Produces:
  - `enum IncomeSpendingBuckets.Unit { DAY, WEEK, MONTH, YEAR }`
  - `record IncomeSpendingBuckets.Bucket(LocalDate start, LocalDate end, BigDecimal income, BigDecimal spending, BigDecimal saved, BigDecimal savedSoFar, Integer savingsRate)`
  - `static Unit unitOf(ReportRange range)`
  - `static List<Bucket> fromDays(ReportRange range, List<DayFlow> days)` for DAY and WEEK
  - `static List<Bucket> fromMonths(ReportRange range, List<MonthCategoryTotal> totals)` for MONTH and YEAR
  - `record DayFlow(LocalDate date, BigDecimal income, BigDecimal spending)`
  - `List<DayFlow> ReportTotals.flowByDay(UUID householdId, ReportRange range, ReportFilter filter)` and `static String flowByDaySql(ReportFilter filter)`

- [ ] **Step 1: Write the failing bucket tests.** Ranges are built with `ReportRange.parse(key, today)`, today = 2026-12-25 unless said.
  - `eachPeriodPicksItsUnit`: `this_month`, `last_month`, `month:2026-11` → DAY; `this_quarter`, `quarter:2026-Q3` → WEEK; `ytd`, `year:2025`, `last_12_months` → MONTH.
  - `customRangesPickTheUnitByLength`: from 2026-01-01, 31 days → DAY, 32 → WEEK, 92 → WEEK, 93 → MONTH; 2023-01-01..2025-12-31 (36 months) → MONTH; 2023-01-01..2026-01-01 (37) → YEAR.
  - `weeksStartOnMondayAndAreCutAtTheEdges`: `this_quarter` → 14 buckets; first 2026-10-01..2026-10-04, second 2026-10-05..2026-10-11, last 2026-12-28..2026-12-31.
  - `daysAfterTodayAreEmpty`: `this_month` → 31 buckets; the 25th has amounts ("0" when nothing happened); the 26th on has null income, spending, saved, savedSoFar.
  - `theWeekHoldingTodayCounts`: in `this_quarter`, 2026-12-21..2026-12-27 has amounts, 2026-12-28 has nulls.
  - `savedSoFarAddsUpAcrossBuckets`: `last_month`; Nov 2 income 100, Nov 3 spending 30, Nov 5 spending 90 → savedSoFar 100, 70, 70, −20 for Nov 2–5.
  - `aRefundDayRaisesSavedSoFar`: a day with spending −25 → saved 25, savedSoFar up 25.
  - `yearsAddUpTheirMonths`: 2022-06-15..2026-12-25 → 5 buckets, first 2022-06-15..2022-12-31, last 2026-01-01..2026-12-25; 2023 with income 1000 and 3000 in two months and spending 1000 → savingsRate 75; a year with no income → null.
  - `daysAndWeeksHaveNoSavingsRate`.
- [ ] **Step 2: Run** `cd backend && ./mvnw test -Dtest=IncomeSpendingBucketsTest`. Expected: fails to compile.
- [ ] **Step 3: Implement.** Bucket edges come from `SpendingPace.fullPeriod(range)`, so a running month or quarter reaches its calendar end; for MONTH and YEAR, use the range itself (today's behavior). A bucket is null when its start is after `range.to()`. Share `ReportMath`'s rate and rounding helpers (make them package-private) instead of copying them.
- [ ] **Step 4: Run it again.** Expected: PASS.
- [ ] **Step 5: Write the failing query test** in `ReportTotalsTest`: `flowByDayCountsWhatTheReportCounts`. On Nov 10 add salary 3000, groceries −200, a grocery refund +50, a pending −99, and a `transfer.investment` −500; on Nov 30 and Dec 1 add groceries −10 each. For `NOV_RANGE` expect exactly Nov 10 (income 3000, spending 150) and Nov 30 (0, 10). Second test `flowByDayFollowsTheFilterAndTheView`: a merchant filter returns only that merchant's days; Just me returns an owned private account's row and the household view doesn't.
- [ ] **Step 6: Run** `./mvnw test -Dtest=ReportTotalsTest`. Expected: fails to compile.
- [ ] **Step 7: Implement `flowByDay`** beside `spendingByDay`: one grouped read using `sum(...) filter (where c.kind = ...)`, zero when a day has only one side, days with neither left out. Add its SQL to the plans `DemoSeederFullSizeTest` explains, next to `spendingByDaySql`.
- [ ] **Step 8: Run both test classes.** Expected: PASS.
- [ ] **Step 9: Commit** `feat(reports): split income and spending into days, weeks, months, or years`

### Task 2: API and CSV

**Files:**
- Modify: `reports/IncomeSpending.java`, `ReportService.java`, `ReportResponse.java`, `ReportCsv.java`, `frontend/src/lib/api-schema.d.ts` (generated)
- Test: `reports/ReportServiceTest.java`, `reports/ReportCsvTest.java`

**Interfaces:**
- Consumes: Task 1's `unitOf`, `fromDays`, `fromMonths`, `flowByDay`.
- Produces: `incomeSpending.unit` (`"day" | "week" | "month" | "year"`) and `incomeSpending.buckets: { start, end, income, spending, saved, savedSoFar, savingsRate }[]`; dates `YYYY-MM-DD`, amounts strings or null.

- [ ] **Step 1: Write the failing tests.**
  - `ReportServiceTest.bucketsAddUpToCashFlowForEveryUnit`: with rows spread over several years (a refund and an income reversal among them), for `last_month`, `this_quarter`, `ytd`, and a custom range of over 36 months starting mid-month: the buckets' income and spending sum to `cashFlow().income()` and `.spending()`, the last non-null `savedSoFar` equals income − spending, and `unit` is day, week, month, year. Repeat `this_quarter` with a merchant filter.
  - `ReportCsvTest.incomeSpendingFollowsTheUnit`, header rows: day `day,income,spending,saved,saved_so_far`; week `week_start,week_end,income,spending,saved,saved_so_far`; month `month,income,spending,saved,savings_rate` (unchanged); year `year,income,spending,saved,savings_rate`. Buckets after today are left out.
- [ ] **Step 2: Run** `./mvnw test -Dtest='ReportServiceTest,ReportCsvTest'`. Expected: FAIL.
- [ ] **Step 3: Implement.** `IncomeSpending` gains `Unit unit` and `List<Bucket> buckets`. `ReportService` calls `flowByDay` only for DAY and WEEK. The view writes the unit in lower case.
- [ ] **Step 4: Run the full backend suite:** `./mvnw test`. Expected: PASS.
- [ ] **Step 5: Regenerate types** from this branch's backend, then `npx tsc -b`. Expected: only `incomeSpending` fields added.
- [ ] **Step 6: Check speed:** `./mvnw test -Dtest=DemoSeederFullSizeTest -Ddemo.fullSize=true`. Expected: reports under 500 ms and the new read using the date index.
- [ ] **Step 7: Commit** `feat(reports): send income and spending buckets and export them`

### Task 3: Chart, table, and docs

**Files:**
- Create: `frontend/src/features/reports/income-spending-rows.ts` and its `.test.ts`
- Modify: `IncomeSpendingSection.tsx`, `drill.ts`, `text.ts`, `SectionCard.tsx` (only if it has no subtitle slot), `docs/design.md`
- Test: `income-spending-rows.test.ts`, `drill.test.ts`, `ReportsPage.test.tsx`

**Interfaces:**
- Consumes: `incomeSpending.unit`, `incomeSpending.buckets`, `report.to`.
- Produces: `bucketLabel(bucket, unit): string`; `bucketFlowDrill(params, { start, end }, reportTo, flow, shown): Drill`, which narrows `params.period` to a custom range (`from` = start, `to` = the earlier of end and `reportTo`) and replaces `monthFlowDrill`.

- [ ] **Step 1: Write the failing tests.**
  - `bucketLabelsNameTheirDates` (en-US): day "Dec 8"; week "Oct 5 – 11" and "Oct 26 – Nov 1" through `Intl.DateTimeFormat.formatRange` (assert with whitespace normalized); a one-day week as that day; month "December 2026"; year "2024".
  - `drill.test.ts` `thisWeeksDrillStopsAtToday`: bucket 2026-12-21..2026-12-27 with report to 2026-12-25 → period custom 2026-12-21..2026-12-25, flow kept, account and merchant filters kept.
  - `ReportsPage.test.tsx` `spendingShowsByDayBeforeAnyIncome`: unit day, `noIncome: true`, one spending bucket → the chart is there and "No income in this period." isn't. With unit month the message still shows.
  - `ReportsPage.test.tsx` `theTableFollowsTheUnit`: unit week → headers Week, Income, Spending, Saved, Saved so far, with no row for a null bucket; unit year → Year … Savings rate.
- [ ] **Step 2: Run** `npx vitest run src/features/reports`. Expected: FAIL.
- [ ] **Step 3: Implement.** Month and year keep today's chart, drawn from buckets. Day and week draw the two bars plus an `ACCENT` "Saved so far" line on the money axis, with a zero line; no rate axis; null amounts draw nothing. Day ticks use `dateTicks`; the others use `equidistantPreserveStart`. The tooltip uses `byPlottedValue`. Text: title "Income and spending"; subtitles "By day", "By week", "By month", "By year"; "Saved so far"; a chart label per unit.
- [ ] **Step 4: Run** `npx tsc -b && npm run lint && npx vitest run`. Expected: PASS.
- [ ] **Step 5: Look at it** with the `.superpowers/preview/` harness: day, week, month, and year, in light and dark, at desktop and phone width. Show the maintainer the pictures. Delete the harness files from `frontend/` afterwards.
- [ ] **Step 6: Update `docs/design.md`:** the "Income vs spending over time" bullet gets the units, the cutoffs, and the Saved so far line; the tooltip bullet says the savings rate line is by month and year only.
- [ ] **Step 7: Commit** `feat(web): show income and spending by day, week, month, or year`

### Finish

- [ ] Restart the maintainer's backend with `.superpowers/restart-backend.sh`.
- [ ] Whole-branch review (superpowers:requesting-code-review), checking CLAUDE.md's "Security" and "Rules that must not break" first.
- [ ] Ask before pushing. The PR goes to `main` after #79 merges.
