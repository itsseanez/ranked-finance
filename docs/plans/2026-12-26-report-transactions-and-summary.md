# Reports Tabs: Stage 2, Transactions and Summary — Implementation Plan

## Open questions for the maintainer

The spec leaves these open, or was written before the Dec 24–25 changes to the tabs. Each has a recommendation, and the tasks below follow it. Changing an answer changes only the task named.

1. **What does a day heading's total add up?** The spec says "each day heading with that day's total" and no more. On Spending it could be spending (a positive number, as the chart shows it); on Cash flow a day can mix pay, groceries, and money invested. *Recommended: the signed sum of the rows under it on every tab, formatted like the rows (−$84.20, +$3,000.00), so a heading always matches what is listed.* (Task 2)
2. **Should Summary have a "Total invested" line on Cash flow?** That list includes invested money, but the spec's five figures don't show it, so Total income and Total spending won't account for every row counted. *Recommended: yes, shown only when the list holds invested rows. It is a sixth figure the spec doesn't have.* (Tasks 3 and 5)
3. **Do invested rows count in Largest and Average transaction?** The spec says Summary describes "exactly the listed transactions", so a $5,000 brokerage transfer would be Cash flow's largest. *Recommended: yes, follow the spec.* (Task 3)
4. **Should clicking a chart scroll to the list?** Cash flow now stacks two charts and Spending has four cards, so the list is often off screen and a click could seem to do nothing. *Recommended: yes, scroll to the Transactions heading and move focus there (instantly with reduced motion).* (Task 6)
5. **What happens to a row whose category you change in the list?** Today the drill-down keeps it until the panel closes, but this list never closes. *Recommended: the row stays, with its "Always do this" offer and focus, until the period, filters, tab, or narrowing changes. The report and Summary refresh at once, so until then they can differ from the listed rows by that change.* (Tasks 4 and 6)
6. **Where does the list go on Spending?** The spec says "under the chart", and the tab now has four cards, the last being the household comparison. *Recommended: after all four, so each tab ends with its list.* (Task 6)
7. **Should rows have the screenshot's chevron?** There is no transaction page for one to open; rows change their category in place. *Recommended: no chevron until there is something to open.* (Task 4)
8. **Should a narrowed list survive a reload or go into a saved report?** *Recommended: no. It is page state, like the drill-down panel today.* (Task 6)

---

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** List the transactions behind the open report tab under its charts, with a Summary beside them, and let a chart click narrow both in place of the drill-down panel.

**Architecture:** `GET /api/v1/reports/transactions` gains two combined `flow` values and a total per day; a new `/transactions/summary` takes the same parameters and runs one aggregate query over the same rows. On the page, each tab has a base list (its flow); a chart click produces the same `Drill` object as today, which now narrows the list instead of opening a panel.

**Tech Stack:** Java 25, Spring Boot 4, `JdbcClient`, PostgreSQL 19, Testcontainers; React 19, TypeScript, TanStack Query and Virtual, Tailwind v4, Vitest.

**Spec:** `docs/superpowers/specs/2026-12-24-reports-tabs-design.md`, stage 2 of its build order. Read its "Changed Dec 24" note first: there is no Sankey tab, and Cash flow holds the flow diagram and then income and spending over time.

**Depends on:** `feature/panel-scrolling`, which makes the desktop content column scroll by itself and adds `usePageVirtualizer` (`frontend/src/lib/page-scroll.ts`). Start after it merges: `useWindowVirtualizer` would not follow that column.

## Global Constraints

- The API is v1: additions only. Existing `flow` values, `month`, and response fields keep their meaning.
- Lists by tab: Cash flow → income, spending, and invested; Spending → spending. Net worth and Compare have no list. Income gets its list in stage 3.
- Same rows as the report: pending never counts, split parents and other-currency accounts are left out, refunds are negative spending, matched transfers are never income or spending, dates in the household's time zone.
- Every number (day totals and Summary) is computed on the server; amounts are decimal strings; money is `BigDecimal`.
- Every query is scoped by `household_id` and by what the viewer may see, and is parameterized. Under 500 ms on the demo seed.
- Lists are paginated on the server and virtualized on screen.
- Summary labels, exactly: "Total transactions", "Largest transaction", "Average transaction", "Total income", "Total spending". Empty list: "No transactions in this period", with each figure "–".
- Print shows the open tab's chart, table, and Summary, never the list.
- Phone width: Summary above the transactions. Desktop: beside them.
- UI text lives in `features/reports/text.ts`. Every SQL statement runs in a test against real Postgres.

## Review Focus

1. A day whose rows span two pages: its heading shows the whole day's total from the first page on. → Task 2, `aDaySplitAcrossPagesHasItsWholeTotalOnBoth`.
2. A brokerage deposit's matching inflow on the investment account must not appear in the Cash flow list or double Total invested. → Task 1, `cashFlowListsInvestedOnceAndNoOtherTransfers`.
3. A month with only a refund: Total spending is negative, not zero or an error. → Task 3, `aRefundLowersTotalSpending`.
4. Changing the period or tab while narrowed: the chip goes and the list is the new tab's, not an empty leftover. → Task 6, `changingThePeriodOrTabClearsTheNarrowing`.
5. Another person's private account: its rows never reach the list, the day totals, or Summary. → Tasks 2 and 3, `…NeverCountsAnotherPersonsPrivateAccount`.

## Files

| File | Responsibility |
|---|---|
| `backend/…/reports/ReportTransactionsRepository.java` | Combined flows, day totals, summary query |
| `backend/…/reports/ReportTransactionPage.java` (new) | A page of rows plus the total of each day on it |
| `backend/…/reports/TransactionSummary.java` (new) | Summary's figures |
| `backend/…/reports/ReportService.java`, `ReportController.java` | Pass-through and the new endpoint |
| `frontend/…/reports/transaction-days.ts` (new) | Pure: pages → day headings and rows |
| `frontend/…/reports/ReportTransactions.tsx` (new) | The list |
| `frontend/…/reports/TransactionSummary.tsx` (new) | The Summary card |
| `frontend/…/reports/drill.ts` | Each tab's base list |
| `frontend/…/reports/ReportsPage.tsx` | Holds the narrowing; lays the two out |
| `frontend/…/reports/IncomeSpendingSection.tsx` | Clicking an income or spending bar narrows the list |
| `frontend/…/reports/DrillDown.tsx` | Deleted in Task 6 |

`…` is `src/main/java/com/rankedfinance` and `src/features`.

---

### Task 1: Combined flows

**Files:**
- Modify: `ReportTransactionsRepository.java` (`page`, `pageSql`, `DrillDown` Javadoc), `ReportController.java` (Javadoc)
- Test: `ReportTransactionsRepositoryTest.java`

**Interfaces:**
- Produces: `flow` also accepts `cash_flow` (income, spending, and invested) beside `income`, `spending`, `invested`. A private static `flowCondition(String flow)` returns the outer SQL condition; Task 3 reuses it.

- [ ] **Step 1: Write the failing test** `cashFlowListsInvestedOnceAndNoOtherTransfers`: in November add pay (+3000.00), groceries (−40.00), an uncategorized row (−9.00), `transfer.investment` −500.00 on checking and +500.00 on the brokerage account, and `transfer.card_payment` −200.00. `flow = "cash_flow"` returns exactly the pay, groceries, uncategorized, and −500.00 rows.
- [ ] **Step 2:** Run `cd backend && ./mvnw test -Dtest=ReportTransactionsRepositoryTest`. Expected: FAIL, "Pick income, spending, or invested."
- [ ] **Step 3: Implement.** `cash_flow` can't use `INVESTED_INNER` (an inner condition would drop income and spending), so its condition is all on the outside: `c.kind in ('income', 'spending')`, or `c.key = 'transfer.investment'` together with `ReportTotals.INVESTED_OUTER`'s test. Parenthesize the `or`. The error becomes "Pick income, spending, invested, or cash_flow."
- [ ] **Step 4:** Run the same command, including the existing `unknownFlowIsRejected`. Expected: PASS.
- [ ] **Step 5: Commit** `feat(reports): list everything cash flow covers in one request`

### Task 2: A total for each day

**Files:**
- Create: `ReportTransactionPage.java`
- Modify: `ReportTransactionsRepository.java`, `ReportService.java`, `ReportController.java`
- Test: `ReportTransactionsRepositoryTest.java`; add the query to `DemoSeederFullSizeTest`
- Regenerate: `frontend/src/lib/api-schema.d.ts`

**Interfaces:**
- Produces: `record ReportTransactionPage(List<TransactionRow> items, List<DayTotal> days, String next)` with `record DayTotal(LocalDate date, String total)`; `repo.page(...)` returns it. `days` holds each date in `items` once, newest first. `TransactionPage` is shared with other features and doesn't change.

- [ ] **Step 1: Write the failing tests:**
  - `aDaySplitAcrossPagesHasItsWholeTotalOnBoth`: three rows on Nov 5 (−10.00, −20.00, +5.00), `limit` 2. Both pages have `days == [Nov 5, "-25.00"]`.
  - `dayTotalsFollowTheNarrowing`: groceries −10.00 and rent −900.00 on one day, `groupKey = "food"` → `"-10.00"`.
  - `dayTotalsNeverCountAnotherPersonsPrivateAccount`: a second person's private row on the same day changes neither the rows nor the total.
- [ ] **Step 2:** Run `./mvnw test -Dtest=ReportTransactionsRepositoryTest`. Expected: compile failure on `days()`.
- [ ] **Step 3: Implement** `dayTotalsSql(ReportFilter filter, DrillDown target)`: `r.date, sum(r.amount)` over the same `countedRows` and conditions as `pageSql`, grouped by date, bounded to the page's oldest and newest dates (as `AccountTransactionsRepository.months` does for its months). Move the shared conditions and their parameters into one private helper so the two can't drift. An empty page runs no second query.
- [ ] **Step 4:** Run the tests. Expected: PASS. Then run the full-size demo test (`./mvnw test -Dtest=DemoSeederFullSizeTest -Ddemo.fullSize=true`) with a `cash_flow` page over all years added beside the groceries one. Expected: under its limit, using the `(household_id, date)` index.
- [ ] **Step 5:** With the backend running, `cd frontend && npm run gen:api && npx tsc -b`. Expected: `days` in the schema and no type errors.
- [ ] **Step 6: Commit** `feat(reports): total each day in the report's transactions`

### Task 3: The Summary endpoint

**Files:**
- Create: `TransactionSummary.java`
- Modify: `ReportTransactionsRepository.java`, `ReportService.java`, `ReportController.java`
- Test: `ReportTransactionsRepositoryTest.java`, `ReportControllerTest.java`; add the query to `DemoSeederFullSizeTest`
- Regenerate: `api-schema.d.ts`

**Interfaces:**
- Consumes: Task 1's `flowCondition`, Task 2's shared conditions helper.
- Produces: `GET /api/v1/reports/transactions/summary` with the list's parameters except `cursor` and `limit`. `record TransactionSummary(int count, Largest largest, String average, String income, String spending, String invested)` with `record Largest(UUID id, String merchant, LocalDate date, String amount)`. `largest` and `average` are null when `count` is 0. `average` is the mean absolute amount rounded half up to cents. `spending` and `invested` are positive for money out. `Largest.merchant` falls back to the description, as rows do; ties go to the newest, then the highest id.

- [ ] **Step 1: Write the failing tests:**
  - `summaryDescribesTheListedRows`: pay +3000.00, groceries −40.00 and −60.01, invested −500.00, `flow = "cash_flow"` → count 4, largest +3000.00, average `"900.00"` (3600.01 ÷ 4 = 900.0025), income `"3000.00"`, spending `"100.01"`, invested `"500.00"`; count equals the number of rows across every page.
  - `aRefundLowersTotalSpending`: a lone groceries refund +20.00 with `flow = "spending"` → spending `"-20.00"`, income `"0.00"`.
  - `summaryLeavesOutPendingRows`: a pending −75.00 changes nothing.
  - `anEmptySummaryHasNoLargestOrAverage`: count 0, both null, totals `"0.00"`.
  - `summaryNeverCountsAnotherPersonsPrivateAccount`.
  - In `ReportControllerTest`: the path is 401 signed out (add it to the existing list of endpoints), and an unknown `groupKey` is a `validation_failed` on `groupKey`.
- [ ] **Step 2:** Run `./mvnw test -Dtest='ReportTransactionsRepositoryTest,ReportControllerTest'`. Expected: compile failure.
- [ ] **Step 3: Implement** one aggregate query, `summarySql(ReportFilter, DrillDown)`, using `filter (where …)` for each total and `(array_agg(r.id order by abs(r.amount) desc, r.date desc, r.id desc))[1]` for the largest, joined back to `transactions` by id and `household_id` for its name. Move `ReportService.transactions`' group check into a private method that both calls use.
- [ ] **Step 4:** Run the tests, then the full-size demo test with a `cash_flow` summary over all years. Expected: PASS, under its limit.
- [ ] **Step 5:** `npm run gen:api && npx tsc -b`.
- [ ] **Step 6: Commit** `feat(reports): summarize the transactions behind a report`

### Task 4: The list

**Files:**
- Create: `transaction-days.ts`, `transaction-days.test.ts`, `ReportTransactions.tsx`
- Modify: `api.ts`, `text.ts`; `frontend/src/components/TransactionRowView.tsx` only if its props need renaming for a day group (`lastInMonth` → `lastInGroup`, updating Account detail)

**Interfaces:**
- Consumes: `days` (Task 2), `usePageVirtualizer` (`feature/panel-scrolling`).
- Produces:
  - `type DayItem = { type: "day"; date: string; total: string } | { type: "row"; row: TransactionRow; lastInGroup: boolean }`
  - `dayItems(pages: ReportTransactionPage[]): DayItem[]`
  - `ReportTransactions({ params, target, currency }: { params: ReportParams; target: DrillTarget; currency: string })`
  - `DrillTarget["flow"]` gains `"cash_flow"`.

- [ ] **Step 1: Write the failing tests** for `dayItems`:
  - `groupsRowsUnderTheirDay`: rows on Nov 5, 5, and 3 → day, row, row, day, row, with `lastInGroup` on the second and third rows.
  - `aDayAcrossTwoPagesGetsOneHeading`: page 1 ends and page 2 starts on Nov 5 → one Nov 5 heading, with the server's total.
- [ ] **Step 2:** Run `npx vitest run src/features/reports/transaction-days.test.ts`. Expected: FAIL, no such module.
- [ ] **Step 3: Implement** `dayItems`, then `ReportTransactions` from `DrillDown.tsx`'s `TransactionsBehind`: same row component, page loading, and "Always do this" handling, but scrolling with the page through `usePageVirtualizer` rather than in its own box. A heading shows the date and the signed total. `useReportTransactions` keeps its query key outside `reportsQueryKey`, so an edited row stays put (question 5).
- [ ] **Step 4:** Run `npx vitest run src/features/reports src/features/accounts && npx tsc -b`. Expected: PASS.
- [ ] **Step 5: Commit** `feat(web): list a report's transactions by day`

### Task 5: The Summary card

**Files:**
- Create: `TransactionSummary.tsx`, `TransactionSummary.test.tsx`
- Modify: `api.ts`, `text.ts`

**Interfaces:**
- Produces: `useReportSummary(params: ReportParams, target: DrillTarget)`, keyed under `reportsQueryKey` so a category change refreshes it; `TransactionSummary({ params, target, currency })`.

- [ ] **Step 1: Write the failing tests:**
  - `showsTheFiveFigures`: the five labels from Global Constraints with formatted values; the largest also shows its merchant and date.
  - `showsDashesWhenThereAreNone`: count 0 → each figure is "–".
  - `showsInvestedOnlyWhenThereIsSome`: `invested: "500.00"` adds "Total invested"; `"0.00"` leaves it out.
- [ ] **Step 2:** Run `npx vitest run src/features/reports/TransactionSummary.test.tsx`. Expected: FAIL.
- [ ] **Step 3: Implement** as a `<dl>` in a card. Errors use `messageFor`, as the list's do.
- [ ] **Step 4:** Run the test. Expected: PASS.
- [ ] **Step 5: Commit** `feat(web): summarize a report's transactions`

### Task 6: Put them under the charts and drop the panel

**Files:**
- Modify: `ReportsPage.tsx`, `IncomeSpendingSection.tsx`, `drill.ts`, `drill.test.ts`, `text.ts`, `docs/design.md`
- Delete: `DrillDown.tsx`
- Test: `ReportsPage.test.tsx` (rewrite the tests that open the panel), `IncomeSpendingSection.test.tsx` (new)

**Interfaces:**
- Consumes: Tasks 4 and 5.
- Produces: `tabFlow(tab: TabKey): "cash_flow" | "spending" | null` in `drill.ts` (null = no list). `Drill` and `OnDrill` don't change, so existing chart drill handlers stay as they are; `IncomeSpendingSection.tsx` adds click handlers to its two `<Bar>` series (reusing `bucketFlowDrill`), which today only drill from the table.

- [ ] **Step 1: Write the failing tests:**
  - In `drill.test.ts`, `eachTabListsItsFlow`: `cash_flow` → `"cash_flow"`, `spending` → `"spending"`, `net_worth` and `compare` → `null`.
  - In `IncomeSpendingSection.test.tsx`, `clickingAnIncomeOrSpendingBarCallsOnDrill`: stub `ResponsiveContainer` with a fixed size so Recharts draws the bars in jsdom, click a bucket's income bar and then its spending bar, and assert `onDrill` receives the same `bucketFlowDrill` payload as the table (`flow: "income"` / `"spending"`, bucket dates clamped to `report.to`, and formatted title and total); a future bucket with null values doesn't call `onDrill`.
  - In `ReportsPage.test.tsx`:
    - `cashFlowListsItsTransactionsAndSummary`: both requests carry `flow=cash_flow` and the page's `range`.
    - `netWorthAndCompareHaveNoList`.
    - `clickingAGroupNarrowsTheListAndShowsAChip`: both requests gain `groupKey=food&flow=spending`; a "Food and dining" chip appears; no dialog opens; focus is on the Transactions heading.
    - `removingTheChipWidensTheList`: back to the tab's flow, and focus returns to the heading.
    - `changingThePeriodOrTabClearsTheNarrowing`; the same for a filter.
    - `aRefusedPeriodAsksForNoTransactions`: with the report in error, neither request is made.
- [ ] **Step 2:** Run `npx vitest run src/features/reports`. Expected: the new tests FAIL.
- [ ] **Step 3: Implement.** `drill` state becomes the narrowing: the list and Summary take `drill?.params ?? params` and `drill?.target ?? { flow: tabFlow(tab) }`. Store the params and tab it was made from and ignore it when either no longer matches, rather than clearing it in an effect. Both mount only once the report has loaded, below the tab's sections in the same tab panel. Lay them out by container width (`@container`), Summary first in the DOM so phones and screen readers meet it first, and placed on the right when wide. The chip's button is named "Remove Food and dining". The list gets `print:hidden`; Summary doesn't. In `IncomeSpendingSection.tsx`, extract a helper around `bucketFlowDrill` shared by `flowCell` and both `<Bar>` series (`dataKey="income"` and `dataKey="spending"`), and attach `onClick` (looking up `data[index]` and `buckets[index]`, guarding against missing buckets or null future values) plus pointer cursor styling to both `<Bar>` elements, passing `"income"` or `"spending"`. The table's `flowCell` buttons stay the keyboard route to the same narrowing (don't make the SVG bars tabbable).
- [ ] **Step 4:** Delete `DrillDown.tsx` and the text only it used. Run `npx tsc -b && npm run lint && npx vitest run src/features/reports`. Expected: PASS.
- [ ] **Step 5:** Check with the demo seed at desktop and phone width, light and dark: scroll the list past several pages, narrow from the flow diagram, an Income and spending bar and its table, and a merchant, edit a category, print. Tab switches must not refetch the report.
- [ ] **Step 6:** In `docs/design.md`'s Reports section, replace the drill-down panel with the list, Summary, and chip, and record the answers to the questions above.
- [ ] **Step 7:** Run `cd backend && ./mvnw verify`, and in `frontend` `npm run format:check && npm run lint && npx tsc -b && npx vitest run`. Expected: all pass.
- [ ] **Step 8: Commit** `feat(web): show a report's transactions under its charts`

## Not in this plan

The Income tab and its list (stage 3), Compare's new look (stage 4), editing several rows at once, sorting, and a download from Summary (the spec's non-goals).
