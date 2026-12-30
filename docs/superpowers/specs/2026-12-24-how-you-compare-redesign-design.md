# How You Compare: Hero and Grouped Rows (Design)

**Date:** Dec 24, 2026
**Status:** Approved by the maintainer, Dec 24, 2026.
**Stage:** 4 of [Reports: Tabs, Transactions, and Income](2026-12-24-reports-tabs-design.md) ("Compare's new look").
**Size:** a small change: one section's presentation. No API, data, or rule changes.

## Intent and why

The How you compare scorecard is a grid of identical bordered tiles, each with a big number and three or four lines of words. The maintainer: "you basically packed a ton of facts in a big box." Nothing leads, every fact weighs the same, and reading it means reading all of it. With Debt and Assets moved to the Net worth tab (Dec 24, 2026), the card is the only thing on the Compare tab.

The maintainer looked at how other apps present comparisons (a hero fact like Wrapped, you-vs-them bars like Status Money, a range with "you are here" like salary sites, short verdicts with details on tap like Apple Health) and chose **direction A: a hero, then grouped rows**, drawn as **A2, soft panels**, "to match the card style we already have" (browser mockup, Dec 24, 2026).

## Goals

- **One thing leads:** the rank hero at the top.
- **The rank is said once:** the hero absorbs the rank card ("You hold Silver", its rarity, and the rank changes in the period), which shows at the top of the Compare tab since Dec 24, 2026. On Compare the separate rank card goes away.
- **Each kind of number has one look:** percentiles get a range strip; amounts and ratios get you-vs-group bars.
- **Few words up front:** each row is one line: name, its visual, a short verdict. The full sentence opens on demand.
- **Grouped by topic**, each group a light tinted panel inside the existing card.

## Non-goals

- New comparisons, new surveys, or any server change. The same rows that can be computed today show; a row with no figure is still left out.
- Changing Debt or Assets sections (they keep their own look on the Net worth tab).
- Home's How you compare card.

## Anti-goals

- Color as the only signal: every verdict has words ("12% less", "Higher than 52%").
- Hiding the survey sources or the group: both stay visible without a click.
- Bars or strips that imply precision the data doesn't have (see Strips and bars).

## Approaches

1. **Hero + grouped rows (chosen).** Scannable and calm, one clear lead; the full sentences move behind a click.
2. **Story cards** (one comparison per big card, stepped through). Memorable and phone-friendly, but nothing at a glance and lots of clicking on desktop.
3. **One shared 0–100 "where you stand" chart.** Most distinctive, but spending compares with an average rather than a percentile, so it needs a second row style anyway; more abstract.
4. **Verdict list** (label + chip, no visuals). Calmest, but hides how far ahead or behind.

Within 1, **A2 (soft panels)** over A1 (open list with dividers), to match the existing card style.

## Decided

```
┌ How you compare ─────────────────────── Couples, 35–44 · household ┐
│ ┌ hero (accent tint) ───────────────────────────────────────────┐ │
│ │ (GOLD)  You hold Gold · rarer than 79% of households like yours│ │
│ │         Only 21% of couples 35–44 have reached Gold.          │ │
│ │         This period: (S) Earned Silver Mar 3 · (G) Earned Gold │ │
│ └───────────────────────────────────────────────────────────────┘ │
│ ┌ WEALTH ───────────────────────────────────────────────────────┐ │
│ │ Net worth     ├──────│───●──┤        68th percentile    ⌄    │ │
│ │ Cash          ├──────│─────●┤        72nd percentile    ⌄    │ │
│ └───────────────────────────────────────────────────────────────┘ │
│ ┌ INCOME & SPENDING ────────────────────────────────────────────┐ │
│ │ Income        ├──────●──────┤        52nd percentile    ⌄    │ │
│ │ Spending      You ███ $3,410 / Avg ████ $3,900   12% less ⌄   │ │
│ │ Saved last yr                         Yes · like 61%      ⌄    │ │
│ └───────────────────────────────────────────────────────────────┘ │
│ ┌ DEBT ─────────────────────────────────────────────────────────┐ │
│ │ Total debt / Debt-to-income / Debt payments  (bars)           │ │
│ └───────────────────────────────────────────────────────────────┘ │
│ ● You  │ Middle of the group · Sources: SCF · SIPP · CPS · CE      │
└────────────────────────────────────────────────────────────────────┘
```

- **Hero** (merged with the rank card, the maintainer's call, Dec 24, 2026): on the accent tint, the rank medal and "You hold Gold" (or "No rank yet"), linking to Ranks; the rarity ("rarer than 79% of households like yours") and the share sentence when the peers data has them (U.S. only, as today); and the rank changes inside the report's period as today's rank card lists them (medal, "Earned Gold Mar 3", a drop in debt red), or "No rank changes in this range." The hero always shows, since the rank card always did; only the rarity parts drop out when there's no share. In Canada (`usOnly`) the hero shows, then today's one U.S.-only line instead of the groups. The held rank and the changes come from the report's `rank` line (they follow the period and the Household / Just me view, as the rank card's do); the rarity comes from `GET /api/v1/peers`, like the rest of the card. The page passes the report's rank line into the Compare section and no longer renders the separate rank card there; with that, `RankLine` has no other use, so its parts move into the hero.
- **Groups and rows**, in this order, each group shown only if it has a row:
  - **Wealth:** Net worth (percentile strip), then one row per asset item the server compares (Cash, Retirement, Investments, Home equity; strip from its standing; "owners only" in the detail).
  - **Income & spending:** Income after tax (strip), Compared spending (you vs average bars), Saved last year (verdict only, no visual).
  - **Debt:** Total debt, Debt-to-income, Debt payments (you vs median bars).
- **A row** is: name · visual · verdict (value on top, a few words under it) · a chevron. The verdict is colored gain / debt / neutral and always says it in words.
- **Opening a row** (click, Enter, or Space; it's a disclosure button with `aria-expanded`) shows the sentence today's tile carries, its survey, and a link to the tab behind it ("See Net worth →"), using the tab switch and scroll the scorecard tiles use today. One row open at a time is not required; each toggles on its own.
- **Footer:** the key (● you, │ middle of the group), the dollar month, and the survey list, as today.
- **Phone width:** the visual moves under the name and verdict; groups stay stacked.

### Revised after the first build (the maintainer, Dec 24, 2026)

- **No purple tint:** the hero and the groups are plain cards with a border, not on the accent tint or a wash.
- **Separate cards:** "How you compare" and the group are a heading over separate cards (the rank, Wealth, Income & spending, Debt), not panels inside one card. The surveys line sits under the last card.
- **Markers on the strip:** "You" over the dot and "Median" under the tick, on the strip itself; the footer key is gone. Each label carries its amount when known ("You $20,000", "Median $8,000"); net worth and income have only the median amount, since `GET /api/v1/peers` doesn't carry the household's own figure for them. A $0 median keeps no tick and no amount.

### Strips and bars

- A **strip** spans the group from low to high with a tick at the median (only when the server marks the median as showable, as today) and your dot at your position (`trackPosition` / the percentile).
- **Bars** compare your amount with the group's average or median on one scale (the larger of the two sets the width). A ratio row with no median shows the verdict only.
- Every row keeps a text equivalent: the visual is `aria-hidden` and the row's accessible name reads its verdict ("Net worth, 68th percentile"). The table behind the scorecard, if any, stays (CLAUDE.md: a data table behind every chart).

## Left to the builder

- Component split (hero, group panel, row, strip, bars) and their tests, including the hero with and without a rank, with and without a share, and with rank changes and none: TDD for the row grouping and order, which rows appear with partial data (no rank, Canada / `usOnly`, too few months), the verdict wording and its good/bad classification, and the disclosure behavior. No tests for styling.
- Exact spacing and colors within the design tokens; the panel tint is a light accent wash like the mockup.
- UI text in `features/reports/text.ts` (`compare` block), replacing tile wording that no longer appears.

## Build

Its own branch and PR, stacked on `feature/reports-tabs`, after that PR. `docs/design.md`'s How you compare description is updated in the same PR.
