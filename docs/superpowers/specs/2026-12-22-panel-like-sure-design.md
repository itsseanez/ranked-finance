# Accounts Panel Like Sure: Design

**Date:** Dec 22, 2026
**Status:** Waiting for the maintainer's review.
**Branch:** `feature/accounts-by-type` (more commits, same PR), on top of the Sure-style shell (`docs/superpowers/specs/2026-12-22-sure-style-shell-design.md`), which is built but not browser-checked yet.

## Intent and why

The shell gave Ranked Finance Sure's layout. The maintainer used Sure's accounts sidebar and wants ours to feel the same in four places:
1. Hiding the panel uses the arrow animation of the old collapsible sidebar, which they liked better than the panel just disappearing.
2. Each account shows a tiny 30-day line and its percent change under the balance, as Sure does.
3. One "+ New account" button and a type-picker pop-up replace "Add asset" and "Add debt", with an Expand all / Collapse all button beside it.
4. Each group has its own add button that goes straight to "How would you like to add it?".

Sure's behavior below was read from its source (`we-promise/sure`, main: `views/accounts/_account_sidebar_tabs.html.erb`, `_accountable_group.html.erb`, `sparkline.html.erb`, `models/account/chartable.rb`, `models/trend.rb`, `views/accounts/new.html.erb`, `new/_method_selector.html.erb`).

## Goals

- **Hide arrow (an edge tab).** One `ChevronsLeft` button, a tab attached to the outside of the panel's right edge, level with the panel's header, hides and shows it. The tab shares the panel's border color and card background, has rounded outer corners and no border on the side touching the panel, so it reads as a drawer handle. The panel's width slides from 300px to 0 over 200ms ease-out (`transition-[width]`, `motion-reduce:transition-none`), as the old sidebar did (commit 19a30ec, `app/shell/Sidebar.tsx`); the tab slides with it and ends up against the rail, and its icon turns 180° on the same timing. The tab sits outside the panel's column, so it's never clipped or made inert with it, and focus stays on it after each press. Its label is "Hide accounts" while the panel is open and "Show accounts" while it's hidden, with `aria-expanded` and `aria-controls`. The top bar has no hide/show button. The choice is still stored under `accounts-panel-open`. (The maintainer's change on Dec 22, 2026, after the build: the first build had the hide arrow inside the panel's header and a separate "Show accounts" arrow in the top bar; one tab on the edge makes it one consistent animation.)
- **Sparklines.** Every visible account row and every group header shows a 32×20px line of the last 30 days and the percent change beside it.
- **Button row.** At the top of each tab: one ghost "+" button and an "Expand all" / "Collapse all" button.
- **Per-group add.** Each open group ends with a full-width ghost "+ New …" button.
- **Pop-up.** A type list, then "How would you like to add it?" where it applies.

## Non-goals

- Crypto, Other liability, and Import accounts in the type list (Sure has them; we have no flow behind them). Sure's sort mode and drag-resize stay out, as in the shell design.
- A user setting for the sparkline period. Sure has none.
- Sparklines anywhere other than the panel.

## Anti-goals

- A percent or a line worked out in the browser. Numbers are computed on the server (CLAUDE.md).
- Home getting slower. `/api/v1/net-worth` stays as it is.
- Color as the only signal. The sign of the percent carries the meaning; color only adds to it.
- Summing all history per request. The endpoint reads 31 days of `balance_snapshots` by an indexed date range.

## Constraints

- CLAUDE.md: money is `BigDecimal`, the API lives under `/api/v1/` and its TS types are generated (`npm run gen:api`), every SQL statement runs in a test against real Postgres, money math is test-first, dates are in the user's time zone, a data table behind every chart.
- Feature folders never import each other; `app/` composes them.
- Every query is scoped by `user_id`.

## Approaches

- **A. A separate sparklines endpoint (picked by the maintainer).** `GET /api/v1/net-worth/sparklines` returns every visible account's and group's 30-day series and percent. The panel renders names and balances at once and the lines fill in after, as in Sure. A slow or failed request only leaves the lines out. Its query key sits under `netWorthQueryKey`, so every mutation that refreshes net worth refreshes the lines too.
- **B. The lines inside `/api/v1/net-worth`.** One request, but every Home load pays for ~600 extra rows Home never shows. Not picked.
- **C. One request per account** (Sure's per-row frames). 22 requests per page with the demo seed. Dropped.

## The design

### Backend: `GET /api/v1/net-worth/sparklines`

In the `networth` package (controller, service, repository, records), next to `/history`.

Response:
```
{
  "from": "2026-11-22", "to": "2026-12-22",
  "accounts": [ { "accountId": uuid, "points": ["3100.00", …], "percent": "-24.0" | null } ],
  "groups":   [ { "key": "cash", "points": [...], "percent": "2.1" | null } ]
}
```
- **Period:** the last 30 days in the user's time zone: 31 daily points, from today − 30 through today, the last being today's live balance (as `/history` ends with the live total). Sure: `Period.last_30_days`.
- **Accounts:** each account the panel shows (visible, open, the same set `/api/v1/net-worth` lists). Points are the account's own balance in its own currency, raw (debts positive, the way the row shows its balance with a minus sign through `formatMoney`). A day with no snapshot carries the previous day's value forward; days before the account's first snapshot are left out (the series starts later), so a new account has a short line.
- **Groups:** the accounts `/history?group=` counts (home-currency, `counted_accounts`), summed per group per day over 30 days at step 1, ending with the live group total. **Balances stay positive in every group, debts included** (Claude's call after the builder check): the Credit cards and Loans lines are positive like their account rows, so a card paid down reads as a negative percent in both the header and its rows, and the debt color swap applies to both. This is a new group query, not `HISTORY` reused (which negates debts for net worth). One query for all groups (`group by date, group key`), not five.
- **Percent** (Sure's `Trend#percent`): `(last − first) / |first| × 100`, rounded half-up to one decimal, as a string. `null` when the series has fewer than two points, or `first` is zero (Sure hides non-finite percents). Both zero → `"0.0"`. Pure function in `NetWorthMath` (or a new `Sparklines` class), test-first: rising, falling, flat, first zero, both zero, a debt balance going down (negative percent), rounding at .x5.
- **Queries:** one per kind of series (accounts, groups), each a date-range read on `balance_snapshots` with `user_id` and the existing index on `(account_id, date)`/`(user_id, date)`; the plan checks the index covers it and adds one in a new Flyway file only if `EXPLAIN` shows a sequential scan on the demo seed. Each runs in a `@JdbcTest`.
- **Speed:** under 500 ms with the demo seed (17 accounts) in the full-size seed test's query plans.

### Frontend: sparklines

- `useSparklines()` in `lib/net-worth.ts`, key `[...netWorthQueryKey, "sparklines"]`.
- A `Sparkline` component in `components/` draws an inline SVG polyline (no chart library) 32×20px, with `aria-hidden` on the SVG; the percent text beside it is the accessible part: `font-mono text-xs`, `text-right`, formatted from the server's string with `Intl.NumberFormat` as a percent with one decimal and a minus sign when negative, no plus sign (Sure: "-24.0%", "12.3%").
- **Color** (Sure's `Trend#color`): up is gain-green and down is debt-red for assets; for debts it swaps (a debt going down is green). Zero is muted gray. The percent text and the line take the same color, and both meet WCAG AA against the card.
- **Accessible name:** the row link reads "Checking, $3,100.00, down 24.0% in 30 days" (text in `features/accounts/text.ts`), so screen readers don't read a bare "-24.0%".
- **Data table:** the panel's lines are decoration on top of a number already shown as text (the percent), so they need no extra table; Account detail keeps its chart with "Show as table".
- **Row layout** (Sure): name on the left; on the right, the balance, and under it a `flex justify-end` row of the line then the percent. While loading or on error, the second line is empty (no spinner per row). A null percent shows the line alone; no series shows nothing.
- **Group header:** name and chevron on the left; on the right, the total and under it its line and percent.

### Frontend: the button row

- **"+" button**, ghost style, text by tab (Sure): All "New account", Assets "New asset", Debts "New debt". It opens the pop-up's type list, limited to that tab's side.
- **Expand all / Collapse all** beside it (Sure's `DS::ExpandToggle`): if any group in the current tab is closed, a click opens all of them; otherwise it closes all. Its label is "Collapse all" only when every group shown is open, else "Expand all". Hidden when the tab has no groups. It writes the same `accounts-panel-groups` storage the group headers use.
- The empty state ("No accounts yet") shows the "New account" button.

### Frontend: per-group add

- Each open group ends with a full-width ghost button: "New cash account", "New investment", "New credit card", "New loan", "New property" (text in `features/accounts/text.ts`).
- Cash, investment, credit card, and loan open the pop-up at "How would you like to add it?" for that type (credit card and loan with the existing `{ liability }` preset). Property opens the existing `AddAssetDialog` on its Home tab (there's no Plaid for property, so no method step).

### Frontend: the pop-up

`app/add-account/AddAccountDialog.tsx` gains a first step.

- **Step 1, type list** (title "New account"; "New asset" / "New debt" when limited to a side). Rows in this order, with an icon each, using the existing `Option` row style:
  - Assets: Cash, Investment, Property, Vehicle, Other asset.
  - Debts: Credit card, Loan.
- **Step 2, "How would you like to add it?"** (Sure's method selector), for Cash, Investment, Credit card and Loan: today's two options, "Link with Plaid" and "Add manually", with today's Plaid limit note and errors. A back arrow returns to step 1 when step 1 was shown (see below).
- Property, Vehicle and Other asset skip step 2 and open `AddAssetDialog`: Property on its Home tab; Vehicle and Other asset on its "Car or other" tab (Vehicle with the name field's placeholder "Car"). The asset dialog is unchanged otherwise.
- `useAddAccount()` keeps today's behavior for every existing call: with a kind (`?add=` links), step 2 for that kind; with no arguments, today's generic step 2 (Settings → Institutions' "connect a bank" button stays that way). Step 1 opens only through a new explicit option, `openAddAccount(undefined, { chooseType: "all" | "asset" | "debt" })` (exact shape the builder's call), used by the panel's "+" button and **Settings → Accounts' add button, which switches to the type list** like Sure's "New account" (Claude's call after the builder check).
- Focus moves to the step's heading when the step changes; Escape closes the whole pop-up; the stack-aware `Modal` stays one modal (the steps swap content inside it).
- **Header, keys and hints** (the maintainer's change on Dec 22, 2026, after the build, "like sure.am"). The text Back button became an icon-only back arrow (`ArrowLeft`, named "Back") at the top left of the header, before the title, on step 2 and on the manual form when the type list came first; it never shows for `?add=` links or Settings → Institutions. An icon-only X (named "Close") at the top right closes the pop-up in place of Cancel buttons, on both steps, the manual form, and the asset form. In both option lists, Up and Down move between the options and wrap at the ends, Home and End jump to them, and the first Down from the heading reaches the first option (`components/OptionList.tsx`). A row of keys at the bottom reads "↑ ↓ to navigate", "Enter to select", "Esc to close"; it's hidden at phone width, where there are no arrow keys. The same day every other `Modal` got the X, the hint row (the keys that work there), and no Cancel button; see `docs/design.md`.

### Phones

The same panel in the sheet. The "+" and per-group buttons close the sheet before the pop-up opens, as the add buttons do today. The edge tab isn't shown in the sheet (the sheet has its own close, the X in its header).

## What changes from the shell build

- `AccountsPanel`: "Add asset" menu and "Add debt" button → the button row; groups gain the bottom button; rows and headers gain lines.
- `TopBar` hide/show button → removed; one edge tab on the panel's right edge, rendered by the shell outside the panel's column, hides and shows it (Dec 22, 2026, the maintainer's change; first built as a hide arrow inside the panel plus a show arrow in the top bar).
- `AppShell`/`SidePanel`: the panel column animates its width instead of unmounting at once. Hidden, it's `w-0` with `overflow-hidden` and `inert`, so nothing in it can take focus.
- `lib/add-account.ts`: the open function accepts "no kind" and a side.
- `docs/design.md`: the panel section and Screen 5 get the new buttons, lines and pop-up.

## Calls made after the builder check (Claude's, for the maintainer to check)

1. Debt group lines are positive, like the debt rows, so a header and its rows always agree on sign and color.
2. Existing no-argument callers of the add pop-up keep today's "Link with Plaid / Add manually" step; the type list opens only through a new option. Settings → Accounts' add button moves to the type list; Settings → Institutions' doesn't.

## Left to the builder

- Icons for the type list rows (lucide), the exact gray for zero.
- Whether the percent formatting helper lives in `lib/money.ts` or a new `lib/percent.ts`.
- Test structure, within CLAUDE.md's rules (percent math and SQL test-first; no layout tests).
