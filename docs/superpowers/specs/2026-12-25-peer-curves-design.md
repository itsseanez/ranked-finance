# Peer Curves from Real Percentiles (Design)

**Date:** Dec 25, 2026
**Status:** Draft, awaiting the maintainer's approval.
**Builds on:** [Peer strips with real numbers](2026-12-24-peer-cut-points-design.md) (the shared strip) and [Spending cards](2026-12-25-spending-cards-design.md).
**Size:** a project. One additive API field; a pure curve builder; PeerTrack draws a curve; every percentile strip switches.
**Branch:** `feature/peer-curves`, stacked on `feature/spending-cards`.

## Intent and why

Every comparison with other households draws one strip today: your dot and the group's 10th · median · 90th, spaced by percentile (10th at 10%, median at 50%, 90th at 90%). That spacing hides the shape of the group: a median of $135,000 with a 90th of $1,200,000 looks as balanced as a symmetric one. The maintainer wants the comparisons built on medians to show the group's **real distribution**, a curve drawn from the survey's actual percentile points, never an assumed normal (bell) curve.

## Decided (the maintainer, Dec 25, 2026)

- **Rows built on percentiles switch to a curve:** net worth, income after tax, total debt, debt-to-income, debt payments to income, and each asset item. (The individual debt types have no percentiles, only a holder median, so they stay lines; see Not changing.) The curve comes from the group's real p1–p99 cut points.
- **Rows built on an average keep today's line** (the `figureStrip`: CE spending averages, the compared-spending total on Home).
- **No averages on the curves.** The survey files would allow a weighted mean, but we can't give every row one (CE has no percentiles; holder medians have no spread), so none show.
- **Same size:** the curve and the line take exactly the same box, so both fit every view the strip is in today: How you compare's rows, Home's card, the Ranks page's Where you stand cards, the Net worth / Income / Spending peer parts, the Debt and Assets sections.
- **Approach 1** (of three): the API sends the cut points and the browser shapes the curve. Approach 2 (the server sends a ready-made curve) was dropped because a drawing format would be frozen into a public API and every look change would need a backend release; approach 3 (Recharts area charts) was dropped as too heavy for a dozen small charts per page against the 500 ms rule.

## Not changing

- **"Median (holders)"** (debt holder medians) stays a line: one figure, no spread.
- The numbers, the standings, the sentences, the verdicts, the tables, the drill-downs. The figures read in words for screen readers stay ("You $292,605; median $135,000; 10th $4,800, 90th $1,200,000").
- The Debt and Assets donuts and the Spending section's own charts.

## Design

### API (additive to v1)

- `PeerStandingView` and `PercentileCardView` gain `cuts`: the group's p1–p99 cut points as 99 decimal strings in order (index 0 is p1), in the same unit as `median` (dollars, or percent for the two ratios). Null where there are no cut points. No field is removed or changes meaning.
- They come from the same `Cuts.p1to99()` each standing is already computed from: no new query.
- Size: about 15 standings × 99 short strings per `/api/v1/peers` response, a few KB; the response is already cached per household by TanStack Query.

### The curve (pure, `lib/peer-curve.ts`)

`peerCurve(cuts, mine, format)` turns the cut points into what PeerTrack draws, all positions 0–100 along the box:

- **A dollar axis, not a percentile axis.** On curve rows your dot and the 10th / median / 90th ticks sit where their amounts fall. (A curve drawn on a percentile axis is flat by definition.)
- **Axis range:** from the smaller of p1 and your amount to p95 (or your amount, if that's lower than p95 but above p1). Past p95 the far tail is left off, so one billionaire doesn't flatten the curve; a dot beyond the right end sits at the end, the same way the strip keeps a dot between 1 and 99. Negative values (net worth) are on the axis like any other.
- **Shape from the real points:** density between neighbouring cut points is 1% ÷ (their gap). The steps are smoothed (for example, a monotone curve through the cumulative points, then its slope) so the drawn line is a smooth hill, never a staircase and never a fitted bell. *(The maintainer, Dec 25, after the build:)* the hill rises to its true peak (no cap), and heights are the square root of the density so a lopsided group's tail stays visible on the dollar axis; positions are unchanged, a log axis was declined.
- **Zeros:** many groups hold $0 of a debt or asset (p1…p40 all 0 is common). That share is a point, not a hill: it is drawn as a short marked bar at $0, with the rest of the curve after it. A group where everyone below the 90th is $0 shows mostly the bar. *(Builder's call, Dec 25:)* the bar is only for a run of exact-zero cut points **starting at p1**. Where p1 is negative (net worth, home equity), $0 is inside the hill and a run of zero cut points there is joined like any equal cut points, with no bar. A $0 median still shows its tick (on the bar), as the peer-cut-points spec decided.
- **Equal cut points elsewhere** (rounded survey values) are joined, not divided by zero.
- Ticks and "You $X" labels follow the existing strip rules: amount over caption, the 10th / 90th labels aligned inward, a label dropped when two would collide (the strip's collision rules apply to the new positions). *(The maintainer, Dec 25, after the build:)* the payments row has **no 40% mark**, on the curve or the line; the over-40% sentence says it in words, and `over40Position` stays in the API for v1 but isn't drawn.

### Drawing (`components/PeerTrack.tsx`)

- PeerTrack gains a curve mode: the hill as a filled area under a line in the accent colour (the track's light accent for the fill, the accent for the line, so it passes 3:1 against the card in both themes), your dot on the baseline, tick lines from the baseline, labels under it as today.
- **One box for both:** the track band grows from 16px to a shared height (about 32px) in both modes; the line mode draws its track centred in that band. The "You $X" row above and the labels row below are unchanged, so a curve row and a line row are the same height everywhere and line up in How you compare's lists.
- Inline SVG, `aria-hidden` like the strip; nothing new for screen readers (the words carry the figures).
- Print: the same SVG prints.

### Where it switches

Every `percentileStrip` caller (Home's net worth and total debt, the Ranks cards, How you compare's percentile and ratio rows, the Net worth and Income peer parts, the Debt section's total-debt row and its two ratio tiles, the Assets rows) passes `cuts` and gets the curve; when `cuts` is null it falls back to today's strip. `figureStrip` callers don't change.

## Tests (TDD)

- Backend: `cuts` is present with 99 entries in order on a card and a standing (`PeerControllerTest`), null where there are no cut points.
- `peerCurve`: 40% past the axis end leaves the mark off; zero cut points in the middle of a net worth curve draw no bar; a skewed group (median near the left, long right tail) draws its peak left of centre and the median tick left of the axis midpoint; a symmetric group draws a centred peak; a zero share draws the $0 bar and its size follows the share; the axis ends at p95 and a dot above it sits at the end; equal neighbouring cut points don't produce Infinity or NaN; negative net worth places the dot left of $0.
- Each switched view: with `cuts` it renders the curve, without it the strip (one test per caller family, not per screen); the words for screen readers are unchanged.
- No tests for the curve's look, colours, or spacing; the maintainer checks those in the browser.

## Left to the builder

- The smoothing method, as long as it goes through the real points and can't overshoot into negative density.
- The exact shared band height, within "fits every view the strip fits today".
- How the $0 bar is drawn (width, cap), as long as it reads as a share at one amount, not as part of the hill.
