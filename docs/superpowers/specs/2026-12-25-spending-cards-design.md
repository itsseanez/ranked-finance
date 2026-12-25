# Spending in Cards, a Merchants Donut, the 40% Mark, and Ranks on the Strip (Design)

**Date:** Dec 25, 2026
**Status:** Draft, awaiting the maintainer's approval.
**Builds on:** [How you compare redesign](2026-12-24-how-you-compare-redesign-design.md) (separate cards) and [Peer strips with real numbers](2026-12-24-peer-cut-points-design.md) (the shared strip).
**Size:** small to medium. Two additive API changes (the 40% position; the merchants view in report setups); the rest is the frontend.
**Branch:** `feature/spending-cards`, stacked on `feature/peer-cut-points`.

## Intent and why

The Spending tab is one big card: a Bars | Donut | Table switch, then the group breakdown, top merchants, spending pace, and the comparison with other households stacked in one box. The maintainer wants it split into labelled cards the way How you compare was (Dec 25, 2026). Three related asks ride along:

- **Top merchants get a donut**, like the group breakdown.
- **The 40% mark comes back** on the debt payments strip. The old payments meter marked 40% of income (the share lenders treat as stretched); the shared strip dropped it because the server had no position for 40%.
- **The Ranks page's "Where you stand" cards use the shared strip**, so net worth and income look the same on Ranks, Reports, and Home (the reason for the strip work: "there's no consistency between charts and graphs").

## Decided (the maintainer, Dec 25, 2026)

- **Spending is four separate cards** under the tab, border-only, no purple tint, in this order:
  1. **Where it went:** the group breakdown with the **Bars | Donut | Table** switch on this card. It keeps the switch's existing value in the URL (`?spendingView=` as today) and in saved reports and the layout, so nothing stored changes meaning.
  2. **Top merchants:** its own **Bars | Donut | Table** switch, **remembered like Where it went** (the maintainer, Dec 25, 2026): in the URL, your layout, and saved reports.
  3. **Spending pace:** the running total against the previous period, with a "Show table" button (as Debt and Assets have).
  4. **Compared with households like yours:** the existing comparison (CE averages on the shared strip).
- **One switch at the top for every card was considered and dropped:** "Donut" would change only some cards.
- **The 40% mark goes back on the payments strip**, on the Compare tab's Debt payments row and in the Debt section.
- **Ranks' "Where you stand" cards** (net worth, income) draw the shared strip: "You $X" over the dot, the 10th · median · 90th under it.

## How other apps do merchants (checked Dec 25, 2026)

- Monarch's Spending report groups by merchant and offers a donut (Pie), bars, or treemap, each merchant's share of the total ([help](https://help.monarch.com/hc/en-us/articles/21846787088916-Using-Reports)).
- Quicken Simplifi's Spending report breaks down by payee; its graph shows the top 11 plus an **"Everything Else"** slice ([help](https://support.simplifi.quicken.com/en/articles/4592676-using-reports-in-quicken-simplifi)).
- YNAB has no native payee chart; the Lumy companion app's payee pie shows each payee's percent of total spend ([App Store](https://apps.apple.com/us/app/lumy-for-ynab/id6454931849)).

So the merchants donut is **out of all spending**: the top 10 merchants plus a grey **"Everything else"** slice (all other spending, including transactions with no merchant), total spending in the centre. It reads the same as the group donut, which is also out of all spending.

## Design

### Spending cards

- The `spending` section's frame stays one section (`csvSection="spending"`, one layout entry); inside it renders the four cards instead of one. Each card has an `h3` heading and is labelled by it (`aria-labelledby`), as the Compare groups are.
- **Where it went** takes the section's view (`bars | donut | table`) exactly as today.
- **Top merchants' switch** is remembered the same way as Where it went, and wins in the same order: the URL (`?merchantsView=bars|donut|table`), then the open saved report's, then your layout's, else Bars. Bars: the existing merchant bars. Donut: the new merchants donut. Table: the existing merchants table.
- **Merchants donut:** slices for the top merchants with a positive net amount, plus "Everything else" = total spending (the sum of the groups) − the merchants shown, when positive. A merchant with a net refund (≤ $0) is left out of the slices and named in a "left out" line, as the group donut does. Clicking a merchant slice or legend row drills to its transactions, as the bars do; "Everything else" doesn't drill. With no merchants, the empty line shows.
- **Spending pace** keeps its chart, with its table behind "Show table".
- **Print and CSV** unchanged: every chart prints with its table; the CSV is the same.

### Remembering the merchants switch (API, additive)

- A report setup's section (`SectionSetup`, stored in the `setup` jsonb of `report_layouts` and `saved_reports`, ADR 0029) gains an optional `cardViews` map: card key → view. Only the `spending` section accepts it, with one key, `merchants`, and the values `bars | donut | table`; anything else is refused on save and dropped on read (as an unknown view is today). Missing means Bars. jsonb, so **no migration**; older clients that don't send it keep working, and older stored setups read as Bars.
- Saving follows the existing rules: the layout saves once changes pause; a saved report remembers it when saved.

### The 40% mark (API, additive)

- `RatiosView` (debts.ratios) gains `over40Position` (int, 0–99, nullable): `PeerPercentiles.standing(paymentToIncomeCuts, 40)`, the percentile whose cut point is at or below 40% for the ratios' group. Null when there's no payments standing. No field is removed or changes meaning.
- The payments strip adds a non-strong tick at that position, amount "40%", caption "Stretched".
- **Crowding:** when the 40% tick lands within 10 of the 10th, median, or 90th tick, only its tick line draws (no label). At or past 99 it sits at the right end. The over-40 sentence stays in words either way, so nothing is lost to a screen reader.

### Ranks cards

- `PercentileCard` (Ranks page) replaces its median-only track with the shared strip (`percentileStrip` + `PeerTrack ticks`), whole dollars, with the strip's figures in its sr-only text. Its sentences stay.

## Non-goals

- No change to the numbers, the drill-downs, the filters, or the period.
- The Spending section's own category bars and the group donut look as they do now.

## Tests (TDD)

- Backend: `ReportSetups` accepts `cardViews.merchants` on `spending` only, refuses an unknown key or value, and drops one on read (unit tests); a layout and a saved report round-trip it (`@JdbcTest` or controller test).
- Backend: `over40Position` in `PeerControllerTest` (a ratio fixture where 40% falls between known cut points), and null with no payments standing.
- Frontend: the merchants donut slices (top merchants + "Everything else", a net-refund merchant left out, nothing when empty) as a pure function; the payments strip's 40% tick (present, label dropped when crowded); Spending renders four labelled cards (`region` by name) and the merchants switch shows the donut; `?merchantsView=` is read and written, and beats the layout's; the Ranks card's text holds the strip figures. No tests for spacing or styling.

## Left to the builder

- Card spacing, and exact heading wording (kept in `text.ts`).
- Whether the merchants donut reuses the group `Donut` component with a slice builder passed in, or a small shared donut.
