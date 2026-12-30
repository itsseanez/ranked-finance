# Income and Spending by Day, Week, or Month (Design)

**Date:** Dec 24, 2026
**Status:** Waiting for the maintainer's review.
**Size:** a small change: one section's buckets and chart, plus one additive API field and one query.

## Intent and why

On the Cash flow tab, "Income and spending by month" shows one bar pair per month. For a month view that is a single pair, and for a quarter three: too coarse to see anything. The maintainer: it should go **by day for the month view and by week for the quarter view** (Dec 24, 2026).

A savings rate per day or week means little (most days have no income), so the maintainer asked how other apps handle it. Monarch shows the savings rate once for the whole range; YNAB stays monthly; Copilot and Rocket Money show a running total within a month rather than daily bars, because single days are spiky. The maintainer chose (Dec 24, 2026): **bars per day or week, a running "saved so far" line, and no per-bucket savings rate** (the rate belongs to the period, in the Cash flow tab's stat row the tabs design plans). Year view stays monthly with its savings rate.

## Goals

- Buckets follow the period: **month → days, quarter → weeks, year → months.** Custom dates: up to 31 days → days; up to 92 days → weeks; longer → months. The legacy "last 12 months" link → months.
- **Day and week views:** an income bar and a spending bar per bucket, and a **"Saved so far"** line (income minus spending, added up through the period) that ends at the period's total saved. No savings rate per bucket.
- **Month view** (year, long custom ranges): unchanged, savings rate per month included.
- Title **"Income and spending"** with **"By day" / "By week" / "By month"** under it.

## Non-goals

- The Cash flow tab's stat row (Income, Spending, Saved, Savings rate) is the tabs design's stage 2 work, not this.
- Changing the flow diagram, the Spending section's running total, or the income peer comparison inside this section.

## Anti-goals

- Numbers that disagree: the buckets' income and spending always add up to the report's `CashFlow.income` and `CashFlow.spending` for the same period, filters, and view.
- Summing all history per request: the per-day read covers only the period's days (at most 92), over the indexed date range.
- A line or bar for days after today: in the current period they're empty, and the line stops at today.

## Constraints

- CLAUDE.md's spending rules: pending never counts, refunds are negative spending, matched transfers are neither income nor spending, AI categories count only once confirmed, dates in the household's time zone. Income is net, as `CashFlow.income` is (an income category that went negative lowers it). Filters (accounts, categories, merchants) and Household / Just me apply exactly as they do to the rest of the report.
- The API is v1: additions only. `incomeSpending.months` keeps its meaning (one row per month) for existing clients.
- Accessibility: a data table behind the chart; tooltips list series in chart order (Dec 22, 2026 rule).

## Approaches

1. **A per-day read over the period's transactions, bucketed in pure Java (chosen).** One query returns income and spending per day for the range (same filters and rules as the report's edge-month read); a pure function groups days into days or weeks and computes the running line. Small, testable, inside the speed rule (≤ 92 days, indexed range).
2. **A precomputed daily totals table**, like `monthly_totals`. Faster reads, but a new table, upkeep on every sync, and a migration for a view that already reads at most 92 days. Not worth it.
3. **Bucketing in the browser** from the transactions list. Breaks "numbers computed on the server" and would page through every transaction. Rejected.

Only 1 is sensible.

## Decided

- **API (additive):** `ReportResponse.incomeSpending` gains `unit` (`day` | `week` | `month`) and `buckets`: a list of `{ start, end, income, spending, saved, savedSoFar }` with dates as `YYYY-MM-DD` and amounts as strings like the rest of the API (`saved` = income − spending; `savedSoFar` the running sum). Buckets after today in the current period have null amounts. For `unit: month` the buckets are the months (`start` the 1st, `end` the last day, or the period's edges) and `savedSoFar` is still filled; `months` stays as today, savings rate included.
- **Weeks start on Monday.** The first and last weeks are cut at the period's edges ("Oct 1–5"), so a quarter has 13 or 14 buckets.
- **Chart, day and week:** grouped income and spending bars per bucket and a "Saved so far" line on the same money axis (it can go below zero). Ticks on calendar days (the Net worth tick rules: weekly from the first day for a month; for a quarter, the 1st and 15th). **Month:** today's chart.
- **Table:** Day (or Week, as "Oct 6–12") · Income · Spending · Saved · Saved so far. Month view keeps today's table with Savings rate.
- **CSV** (`/income_spending.csv`): follows the buckets with the same columns as the table.
- **Text:** title "Income and spending", subtitle by unit; the card title clash note from the tabs design (it was "Income and spending by month") goes.

## Left to the builder

- The query (one `@JdbcTest` covering pending, refunds, transfers, a time-zone boundary, a filter, and Just me), and any index it needs.
- Test-first: bucketing (day, Monday weeks cut at edges, months), the running line, days after today, and buckets summing to `CashFlow` figures.
- Chart and table components, reusing the existing income-spending section, `date-ticks.ts`, and `tooltip-order.ts`.

## Build

Its own branch and PR after the tabs PR (stage 1). `docs/design.md`'s Income vs spending bullet is updated in the same PR.
