# Peer Strips With Real Numbers (Design)

**Date:** Dec 24, 2026
**Status:** Approved by the maintainer, Dec 24, 2026 (choices below).
**Builds on:** [How you compare: hero and grouped rows](2026-12-24-how-you-compare-redesign-design.md).
**Size:** small. Additive fields on `GET /api/v1/peers`, then How you compare's strips read them.

## Intent and why

How you compare's percentile strips (net worth, income, each asset) show a dot and a median tick, but no numbers on the axis, and net worth and income can't say "You $292,605". The maintainer asked whether the stats really can't be had, and wants every row to show the group's number to compare against.

They can. The survey pipeline already stores every cut point, p1 to p99, for net worth (SIPP), after-tax income (CPS), total debt, debt-to-income, debt payments, and each asset (SCF), per group (`peer_benchmarks`, `tools/peer-data/METHODS.md`). The API sends only p50. The server also knows the household's own net worth and income, since it computes the percentile from them.

## Decided (the maintainer, Dec 24, 2026)

- **Axis labels: 10th · median · 90th.** Each strip reads the group's amount at the 10th percentile, the median, and the 90th, at those positions on the strip, with "10th", "Median", "90th" under them. Not p1 and p99: they're extreme (net worth's p1 is about −$240,000) and would stretch what the strip seems to say.
- **"You $X" on every strip** over the dot, including net worth and income.
- **A $0 median shows** as "Median $0" with its tick, on How you compare. It's the true median, and the 90th label beside it gives the context. (This reverses, for How you compare only, the 5C rule that hid a $0 median; other peer parts keep it.)
- **One strip for every row** (the maintainer, Dec 24, 2026: "there's no consistency between charts and graphs"). Net worth, income, each asset, total debt, debt-to-income, and debt payments all use the same strip: your dot with "You $X" over it, and the 10th · median · 90th amounts under it (percents for the ratios). Compared spending uses the same strip on a $0-to-max scale (the larger of you and the average, plus a quarter, so neither sits at the end) with "$0" at the left and an "Average" tick, because the CE survey publishes averages only. Saved last year keeps its Yes/No words with no visual. The you-vs-group bars are gone. This replaces the redesign spec's "percentiles get a range strip; amounts and ratios get you-vs-group bars".
- **The same strip everywhere you're compared** (the maintainer, Dec 25, 2026): the peer parts inside Net worth, Income, and Spending, the Debt and Assets sections, and Home's How you compare card, not only the Compare tab. Rows with one group figure and no spread (CE spending groups, debt holder medians) use the $0-to-max strip with that figure's tick ("Average", "Median (holders)"). The paired bars and the payments meter go.
- **Shares are words, no chart** ("45% of couples 35–44 carry card debt", "62% own their home"). The Debt and Assets donuts show the household's own split by type, not a comparison, so they stay.
- **Its own branch** (`feature/peer-cut-points`), stacked on `feature/compare-redesign`.

## API (additive; v1 stays compatible)

- `PercentileCardView` (net worth, income) gains `mine` (the household's value the percentile was computed from, money string), `low` (p10), and `high` (p90).
- `PeerStandingView` (total debt, both ratios, each asset) gains `low` (p10) and `high` (p90): dollars for debt and assets, percent for the ratios, like `median`.
- Values are strings with two decimals, like `median`. No field is removed or changes meaning.

## How you compare

- Every row with a visual has one strip: your position, "You $X" when known, and labelled ticks. Percentile rows tick the 10th, median, and 90th at 10%, 50%, 90%; spending ticks $0 at the left and the average where it falls on the scale. The group's figure (median or average) is the strong tick.
- `PeerTrack` gains optional labelled ticks, drawn only, `aria-hidden`; the row's accessible name and open detail carry the same figures in words ("You $20,000; median $8,000; 10th $0, 90th $95,000", or "You $3,410; average $3,900").

## Non-goals

- The Spending section's own category bars and the donuts (not comparisons with other households).
- New survey rows or pipeline changes.

## Tests (TDD)

- Backend: `Cuts.low()` / `high()` pick p10 / p90; the controller returns `mine`, `low`, `high` on the cards and `low`, `high` on standings (`PeerControllerTest`).
- Frontend: `compare-rows` puts the four amounts on strips (a $0 median included) and the same figures in words; no tests for the axis's styling.
