# 0028. Reports read monthly totals or a filtered range

- **Status:** Accepted
- **Date:** 2026-12-21

## Context

The Reports page shows spending and income by month and category, top merchants, and money invested, for ranges of up to ten years and with optional account, category, and merchant filters. Every report has to answer in under 500 ms on the demo seed, and CLAUDE.md forbids summing all history per request. `monthly_totals` already holds one row per user, month, and category, but not per account or merchant.

Options considered:

- **Wider rollup table** (month by category by account by merchant). Fast for every filter, but every recategorize, transfer match, and import would have to keep it in step, and the table would be large.
- **Query `transactions` for everything.** Always correct, but a 10-year view would sum about 50,000 rows on every request.
- **Hybrid.** Read the narrow rollup when it can answer, and sum an indexed date range when it can't.

## Decision

Unfiltered or category-only views read `monthly_totals` for every month wholly inside the range. A partly covered month at either end (a start that isn't the 1st, an end that isn't the month's last day, including the current month when the range ends today) is summed from `transactions` over only its in-range days, and the parts are joined by month (they never overlap). Account and merchant filters sum `transactions` over the whole range. Every transactions read is an indexed date range (`date >= :from and date <= :to` on the raw column). All paths use one shared fragment, `MonthlyTotalsRepository.COUNTED_ROWS`, for which rows count (not pending, not a split parent, not after the account closed, home currency only), so they can't drift.

Two reads stay on `transactions` even unfiltered, as the plan's global constraints allow:

- **Top merchants** is an indexed range scan of the selected range, because `monthly_totals` has no merchant column. On the full demo seed (Dec 22, 2026) the worst case, all 10 years unfiltered, explains at about 27 ms (Postgres chooses a sequential scan, since the range covers the whole table), and the whole 10-year unfiltered report takes a median of 49 ms against its 500 ms budget.
- **Invested** sums `transfer.investment` outflows over the range. It joins `accounts`, as `monthly_totals` does, not `counted_accounts` as ranks' `RankFactsRepository.investedByDay` does, so the Reports figure stays consistent with the page's income and spending. The cost: a transfer from an account marked as a possible duplicate counts here but not in the rank figure, so the two can differ until the duplicate is resolved.

## Consequences

No new table and no extra write-side upkeep. There are two code paths, and tests prove they agree: `ReportTotalsTest.bothPathsAgreeOnWholeMonths` for whole months, and `midMonthRangeSplitAgreesWithTransactions` for a mid-month to mid-month range read through the split. A long mid-month range costs one small `monthly_totals` read plus at most two edge-month range queries, never a sum over all its history. Filtered views cost an indexed range query, which CLAUDE.md allows (Reports, Dec 13, 2026). If a filtered 10-year view ever gets too slow, a rollup can be added later without changing the API.
