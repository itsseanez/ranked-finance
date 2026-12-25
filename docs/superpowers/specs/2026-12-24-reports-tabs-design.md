# Reports: Tabs, Transactions, and Income (Design)

**Date:** Dec 24, 2026
**Status:** Waiting for the maintainer's review.
**Replaces:** the reorder and hide parts of [Your layout and saved reports](2026-12-22-reports-layout-and-saved-reports-design.md). Saved reports stay, with a tab added.

## Intent and why

The Reports page is a dashboard of seven cards in one long scroll. The maintainer tried two-column layouts and didn't like them: cards of uneven heights never fit the screen neatly. They looked at how other finance apps do it and chose Monarch's pattern, with YNAB's ideas where Monarch's are unknown: **one report at a time, full width, chosen from tabs**, with **the transactions behind the chart listed underneath** and **a Summary beside them**. They asked for it "exactly like YNAB and Monarch", so structure and behavior follow Monarch's Reports screen (a screenshot the maintainer supplied, Dec 24, 2026). Our colors, fonts, and tokens stay; no Monarch branding.

What the screenshot shows, and this design copies:
1. One header line: the title "Reports", the tabs inline beside it (active tab underlined in the accent), and at the right a grouping dropdown and the date range.
2. A full-width chart card: a small uppercase label ("SPENDING BY CATEGORY"), the date range under it, a view switch at its top right, the chart, and a legend grid (dot, name, amount) beside a donut with the total in its middle.
3. Under the chart, two columns: **Transactions** (wide; grouped by day with each day's total; merchant, category with icon, amount, chevron) and **Summary** (narrow; Total transactions, Largest transaction, Average transaction, Total income, Total spending).

## Goals

- **Changed Dec 24, 2026 (maintainer, after trying stage 1):** there is **no Sankey tab**. The flow diagram ("Where your money went") sits on the Spending tab under the spending section, so the tabs are **Cash flow · Spending · Income · Net worth · Compare**, and the tab key `sankey` doesn't exist (old `#report-section-cash_flow` links open Spending). Debt and Assets moved to the Net worth tab (Assets above Debt; "Savings & assets" renamed "Assets"), Compare holds How you compare alone, the period sits on its own line above the tabs, and the rank line shows only on Compare. Where the text below says Sankey tab, read the Spending tab's diagram. *Builder's call for stage 2:* the Spending tab's transactions list shows spending; a click on the diagram's income or Invested part narrows the list to that flow.
- **Six tabs** (as first designed), fixed order: **Cash flow · Spending · Income · Sankey · Net worth · Compare.**
  - Cash flow shows today's *Income vs spending* section (income and spending by month), like Monarch's Cash Flow tab.
  - Sankey shows today's *Cash flow* section (the flow diagram), renamed as Monarch does.
  - Spending and Net worth are today's sections.
  - Income is new (below).
  - Compare holds the How you compare scorecard, then Debt, then Savings & assets, stacked as they are today. Its look is redesigned in stage 4 (the maintainer doesn't like the current card).
- **One header line:** title, Saved reports ▾ beside it, tabs, and at the right **Filters ▾** and the period. Filters ▾ opens a popover holding everything the filter row has today: Household / Just me, accounts, categories, merchants. Active filters show as a count on the button ("Filters · 2") and as removable chips under the header line.
- **Transactions under each chart** (Cash flow, Spending, Income, Sankey): the transactions the chart covers, from the existing paginated `GET /api/v1/reports/transactions`, grouped by day with each day's total. Clicking a bar, slice, or flow narrows the list to it and shows a chip ("Food and dining ×"); clicking the chip's × widens it again. This replaces today's separate drill-down panel.
- **Summary beside the transactions**, always describing exactly the listed transactions (so it follows a click on the chart): **Total transactions, Largest transaction, Average transaction, Total income, Total spending.**
- **An Income tab** that mirrors Spending (below).
- **Saved reports remember the tab**, along with the period, filters, and each tab's view, as today.

## Non-goals

- Reordering or hiding tabs. Monarch's and YNAB's tabs are fixed; the drag handles, ⋯ menus, and the "2 hidden: … Show" line go away.
- Monarch's "Edit multiple", "Sort ▾", the "Total amounts | Change" switch, and Summary's Download link. Export CSV stays on each chart card.
- Treemap and the other chart types Monarch offers that we don't have. Each tab keeps the views its section has today, plus Income's.
- A Sankey grouping switch (category / group / both).
- New report sections beyond Income.

## Anti-goals

- Numbers that disagree between tabs: for the same period and filters, Income's total equals the Cash flow tab's income (`CashFlow.income`, net of any income category that went negative), and equals the Sankey's income sources minus its "Income reversed" flow.
- A page that recomputes everything on a tab switch: switching tabs never waits on the network.
- Summing all history per request (the speed rule).
- Losing anyone's saved reports or layout: old setups open, with their views intact.

## Constraints

- CLAUDE.md's rules hold: numbers computed on the server; spending rules (pending never counts, refunds are negative spending, matched transfers are never income or spending, AI categories count only once confirmed, dates in the household's time zone); every query scoped to the household and to what the viewer may see; the API is v1, so changes are additions only.
- **Speed:** pages under 500 ms with the demo seed. Transaction lists are paginated on the server and virtualized on screen.
- **Accessibility:** the tabs follow the WAI-ARIA tabs pattern (`tablist`, arrow keys move between tabs, each tab's content is a `tabpanel`), visible focus, a data table behind every chart, color never the only signal.
- **Phone width:** the tabs scroll sideways on their own line under the title; Summary sits above the transactions instead of beside them.

## Approaches

1. **Keep the one report request and add to it (chosen).** The page keeps calling `GET /api/v1/reports`, which already computes every section. Tabs only choose what to show, so switching is instant. The response gains an `income` part; the transactions endpoint gains a summary. Additive, so v1 is unchanged.
2. **One request per tab** (`/reports/cash-flow`, …). Less work per request, but it splits an API already under the speed budget, adds endpoints to test, and makes each tab switch wait on the network. Rejected.
3. **Tabs that scroll to sections on the one long page.** Cheapest, but it isn't one report at a time, which is the point. Rejected.

The maintainer chose 1 on Dec 24, 2026.

## Decided

### Header line

```
Reports  Saved ▾   Cash flow  Spending  Income  Sankey  Net worth  Compare     [Filters ▾] [Period ▾] [Save]
```

- The period control is today's PeriodPicker. **Changed Dec 24, 2026 (maintainer):** it sits on its own line above the tabs, not on the header line, because it changes every tab; the header line keeps the title, Saved reports ▾, Filters ▾, Save, and Print, and the tabs sit under the period and the filter chips. The rank line shows only on the Compare tab, at its top.
- Tab keys (in the URL and saved setups): `cash_flow`, `spending`, `income`, `sankey`, `net_worth`, `compare`. These are tab keys, not section keys: the `cash_flow` tab shows the `income_spending` section, and the `sankey` tab shows the `cash_flow` section. The section keys, the layout API's section list, and the CSV section names don't change.
- The open tab is in the URL as `?tab=`. With no `tab`, the page opens on the saved report's tab, else the tab this browser last showed, else Cash flow.

### Links into the page

- `/reports#report-section-<key>` (Home's How you compare card, older links) opens the tab that holds that section, then scrolls to it if it's not at the top: `compare`, `debt`, `assets` → Compare; `income_spending` → Cash flow; `cash_flow` → Sankey; `spending`, `net_worth` → their tabs. New links from `lib/peers.ts` use `?tab=` plus the hash.
- The scorecard's tiles keep linking to their sections: a tile for Debt or Savings & assets scrolls within Compare; a tile for another section switches to its tab.

### Chart cards

Each tab's chart card follows the screenshot: the uppercase label naming what the chart shows, the date range under it, the view switch and Export CSV at its top right, then the chart. Views per tab:

| Tab | Views | Grouping |
|---|---|---|
| Cash flow | Chart (bars by month) · Table | none |
| Spending | Bars · Donut · Table (as today) | as today |
| Income | Bars · Donut · Table | By category · By payer |
| Sankey | Chart · Table (as today) | none |
| Net worth | Chart · By type · Table (as today) | none |
| Compare | (scorecard, Debt, Savings & assets) | none |

- The Cash flow tab has a stat row above its chart: Income, Spending, Saved, Savings rate, from the `CashFlow` figures the report already returns.
- Net worth has no transactions list (it's balances, not transactions); its card is the whole tab.
- The peer comparisons that sit inside sections today stay with them, except the income comparison, which moves to the Income tab.

### Transactions and Summary

- **List:** `GET /api/v1/reports/transactions` with the page's period and filters, plus the tab's flow (Cash flow: income and spending; Sankey: income, spending, and invested, because the diagram draws Invested; Spending: spending; Income: income). The endpoint has no value for these combinations today (with no `flow` it also returns other transfers), so it gains them as new `flow` values, an addition to v1 *(builder's call: names and shape)* and whatever the chart click selected (`groupKey`, `month`, `flow`, or a category or merchant). Grouped by day, each day heading with that day's total; rows show merchant, category with its icon, and amount, and open what today's drill-down rows open. Virtualized; the next page loads near the end.
- **Summary** (new): `GET /api/v1/reports/transactions/summary` with exactly the list's parameters, one aggregate query over the same indexed date range. Returns: count; largest (the transaction with the largest absolute amount: its merchant, date, and amount); average (mean absolute amount); total income; total spending. Amounts as strings like the rest of the API; spending and income follow the same rules as the report, so a refund lowers Total spending.
- With nothing in the list: "No transactions in this period" and an empty Summary (figures shown as "–").

### Income tab

- **What counts:** categories in the Income group (Paycheck, Interest, Dividends, Tax refund, Other income, and any income category someone adds), with the report's rules.
- **The total is net** *(designer's call)*: the sum of every income category, negatives included, which is `CashFlow.income`, the same figure as the Cash flow tab's stat row. The donut's middle shows it. When a category or payer nets negative, the legend and table show it with its negative amount, and a note under the donut says why the slices add up to more than the middle.
- **Income with no merchant** (interest or dividends often have none) goes in a **"No payer"** line in By payer, so both groupings add up to the same net total.
- **By category | By payer:** the Income group is one group, so grouping by group would be one slice. By payer groups by merchant (employer, bank), like YNAB's income by payee.
- **Views:** Bars (income by month, stacked), Donut (total in its middle, legend grid beside it), Table.
- **A category or payer that nets negative** (a reversed paycheck) can't be a slice: it shows in the legend and table with its negative amount (see the note above). Netting is per line in each grouping, so By category and By payer can show different negative lines, but both always total the same net income.
- **Server:** an `income` part in `ReportResponse` with lines by category (from the month × category totals the report already reads) and by payer (one more query: income by merchant over the indexed date range, like Spending's top merchants), each with month rows for the bars. CSV export: a new `income` section in `/{section}.csv`.

### Saved reports and your layout

- `ReportSetup` gains an optional `tab` (one of the six tab keys). Saving stores it; opening a saved report opens its tab. Old setups without one open on Cash flow. Validation refuses an unknown tab.
- The setup's section list keeps storing each section's view. Its order and hidden flags are still accepted and kept (so v1 clients and old rows still work) but no longer drive the page. Income's view is a new entry in the list (`income`, views `bars | donut | table`; default `bars`), added on read like any missing section.
- **Browsing tabs is not an edit** *(designer's call)*: "Unsaved changes" compares the period, filters, and views, not the tab; order and hidden no longer count. **Save** and **Update** store the tab that's open at that moment.
- **Your layout doesn't store a tab** *(designer's call)*. The last tab opened (with no saved report open) is remembered in the browser only, as a per-viewer convenience, so a tab switch never writes to the server. A missing or unreadable value opens Cash flow.

### Print

The open tab only: its chart, its table, and the Summary. No transactions list (it can run to thousands of rows).

### Build order (one PR each)

1. **Tab shell:** header line, Filters ▾ popover, the five existing tabs, `?tab=` and old-link mapping, `tab` in setups, fixed tabs (drag, ⋯ menu, and hidden line removed), print. Removes the uncommitted column-balancing work from Dec 24 (`balance.ts`, the column layout in `SortableSections.tsx`); keeps cards laying out by their own width (`@container` on the cards) and the Sankey's two-line labels.
2. **Transactions and Summary** under the charts; chart clicks narrow the list; the drill-down panel goes.
3. **Income tab.**
4. **Compare's new look:** its own design first (the maintainer will bring examples or say what they dislike about the current card).

`docs/design.md` is updated in stage 1 to replace the reorder/hide text and the Dec 24 "Columns" paragraph with this design.

## Left to the builder

- Component structure, the tab component, and how the header line wraps between phone and desktop.
- The exact SQL for the summary and income-by-payer queries, and any index they need (each gets an `@JdbcTest`).
- Test-first where CLAUDE.md requires it: the income rules and the totals matching (Income net = `CashFlow.income` = Sankey sources − Income reversed; By category and By payer, with "No payer", add up to the same net), the summary figures (refunds, pending, transfers, invested on the Sankey list), setup validation of `tab`, the old-link mapping.
- What a click on a chart part with no transactions behind it does (a Sankey node like "Kept in cash"): nothing, as today.
- Where the income peer comparison sits until stage 3 builds the Income tab (stays on Cash flow until then).
- Styling of the stat row, chips, and Summary within the design tokens.
