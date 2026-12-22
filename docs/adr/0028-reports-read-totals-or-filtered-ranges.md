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

Unfiltered or category-only views over whole months read `monthly_totals`. Account and merchant filters, partial-month ranges, and merchant breakdowns sum `transactions` over an indexed date range (`date >= :from and date <= :to` on the raw column). Both paths use one shared fragment, `MonthlyTotalsRepository.COUNTED_ROWS`, for which rows count (not pending, not a split parent, not after the account closed, home currency only), so they can't drift.

## Consequences

No new table and no extra write-side upkeep. There are two code paths, and a test (`ReportTotalsTest.bothPathsAgreeOnWholeMonths`) proves they return the same totals for whole months. Filtered views cost an indexed range query, which CLAUDE.md allows (Reports, Dec 13, 2026). If a filtered 10-year view ever gets too slow, a rollup can be added later without changing the API.
