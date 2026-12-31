# Customizable Cards on Home and Reports (Design)

**Date:** Dec 25, 2026
**Status:** Approved (Dec 30, 2026), as written for Home and four Reports tabs. Two things shipped after this was drafted and stay as they are: the Income tab (Dec 29) keeps its single card, with no Customize button, and Transactions and Summary stay fixed below the cards on Cash flow, Spending, and Income. Guests get no Customize button, since the server refuses their writes.
**Replaces:** "Customizable Home, later" in `docs/design.md` (it ships now, together with Reports). Builds on [Reports tabs](2026-12-24-reports-tabs-design.md) and saved reports (ADR 0029).
**Size:** a project. One new table and endpoint, an additive field on report setups, a shared Customize panel, Home and four Reports tabs.

## Intent and why

The maintainer wants Reports and Home to be editable by each person: "it should be simple for the end user." The Reports tabs stay fixed; inside each tab, and on Home, a person chooses which cards show and in what order. The model is Monarch's dashboard: a **Customize** button, a toggle per card, drag to reorder, separate web and phone layouts ([Monarch help](https://help.monarch.com/hc/en-us/articles/360058127551-Customizing-Your-Dashboard)). People expect a saved report to remember everything they set up; Quicken and Simplifi users complain when saved reports forget their customizations, and Monarch's saved reports keep "chart type, grouping, filters, timeframe, and all".

## Decided (the maintainer, Dec 25, 2026)

- **Home and Reports both**, built as one system (approach A below).
- **Tabs stay the same.** Only the cards inside a tab move or hide.
- **Exactly like Monarch:** a Customize button, an on/off toggle per card, drag to reorder.
- **Saved reports remember their cards** (order and hidden), so opening a saved report shows exactly the cards chosen for it.

## Goals

- Every card listed below can be hidden or moved within its page.
- A layout follows the person to any computer (stored on the server), separately for web and phone.
- Fully usable with a keyboard and a screen reader.
- Reset layout returns a page to its default.

## Non-goals

- Moving a card to another tab or between Home and Reports.
- Resizing cards, side-by-side grids, or adding new card types.
- Customizing the cards' insides (views like Bars / Donut already exist and are unchanged).
- Household-shared layouts.

## Anti-goals (failure even if it works)

- A stray drag rearranging the page while someone is just reading (editing happens only in the panel).
- Drag as the only way to reorder (WCAG 2.1.1).
- Saved reports that silently forget a layout, or a layout change that silently overwrites a saved report.
- A hidden card that can't be found again.

## The cards

| Page | Cards, in default order |
|---|---|
| Home | Net worth (with the rank badge), Road to Legend, How you compare |
| Reports · Cash flow | Where your money went, Income and spending |
| Reports · Spending | Where it went, Top merchants, Spending pace, Compared with households like yours |
| Reports · Net worth | Net worth chart, Assets, Debt |
| Reports · Compare | Your rank, Wealth, Income & spending, Debt |

A peer comparison that sits inside a card (Net worth's, Income and spending's) moves and hides with that card. Spending's comparison is its own card. Every card can be hidden, Net worth on Home included; "net worth is always first on Home" becomes the default order instead of a rule (CLAUDE.md's Design tokens line and `docs/design.md` change with it). A card that has nothing to show today (no peers data, Canada) still appears in the panel so its place is kept.

## Approaches

- **A. One card-layout system for Home and every Reports tab (chosen).** A new per-person table holds a layout per page and device; one shared Customize panel; each page lists its cards. Home and Reports behave identically and later pages get it for free. Costs a new endpoint and migration.
- **B. Extend the Reports layout, plus a separate Home table.** Less new API at first, but tabs don't map to sections (Net worth is three sections) and Home and Reports would be two systems that drift.
- **C. Browser storage only.** Doesn't follow the person to another computer; the Home plan already required server storage. Dropped.

## Design

### Customize (the maintainer's call: Monarch's flow)

- A **Customize** button (toolbar style, a sliders or layout icon plus the word) at the top right of Home and of each Reports tab. On Reports it sits at the right end of the tab row, since the header toolbar is about the whole report.
- It opens a panel titled "Customize {page}" ("Customize Spending", "Customize Home"): a modal dialog on phone width, a right-side panel (non-modal sheet, focus moved into it) on wider screens. It lists the page's cards in their current order. Each row: a drag handle, the card's name, **Move up** / **Move down** icon buttons (named "Move Top merchants up"), and an on/off switch ("Show Top merchants"). The first row's Move up and the last row's Move down are disabled.
- Changes apply to the page immediately behind the panel. **Done** closes it; Escape closes it too. **Reset layout** (a text button at the panel's foot) restores the default order with everything shown.
- Moves are announced through a live region ("Top merchants moved to position 2 of 4"; "Top merchants hidden").
- The page itself never enters an edit mode; cards stay usable and unchanged while the panel is open.

### Where a layout comes from

- **Home:** your layout for the current device, else the default.
- **Reports, no saved report open:** your layout for that tab and the current device, else the default.
- **Reports, a saved report open:** the saved report's cards for that tab (one layout for every device), else your layout. Customizing marks the report changed ("Unsaved changes", **Update** / **Save as new**) like a filter change does today; leaving with unsaved changes asks, as today.
- **Saving a new report** stores the cards currently shown on every tab.
- **Device:** "phone" is the phone-width layout (the shell's top-bar breakpoint); "web" is everything wider. Resizing across the breakpoint switches layouts.

### Saved reports in detail

- **Update saves every tab** (builder's call, Dec 25): after customizing, Update writes the cards currently shown on all four tabs, the same as Save, because Update means "save what I'm looking at". `cards` may still be partial or absent in stored reports (every report saved before this ships has none); each tab reads "the report's cards for this tab, else your layout".
- **Reset layout with a saved report open** (builder's call): resets that report's cards for the tab to the default and marks the report changed. It never touches your personal layout; no API call until Update.
- **The "Unsaved changes" comparison** includes the cards as shown, per tab.

### Links to a hidden card (the maintainer, Dec 25)

Links that jump to a card (Home's How you compare card, the Compare tab's "See Debt →", old `#report-section-*` bookmarks) still open the card's tab. When the card is hidden, the tab shows a quiet line at its top, "Debt is hidden on this tab", with a **Show** button that turns the card back on (in your layout, or in the open saved report, marking it changed). The line goes away when the card is shown or the tab is left. Nothing changes until Show is pressed.

### Print and export (builder's call)

Print shows the cards that are showing, in their order, like the screen. A hidden card has no export button to press.

### Reconciling with the code's card list

Stored layouts list card keys. On read, unknown keys are dropped and cards missing from the stored list (a card added in a later release) are inserted at their default position, shown. This happens on the client from each page's card list; the server stores what it's given after validating keys and shape.

### Data and API (additive to v1)

- **New table** `card_layouts`: `user_id uuid references users on delete cascade`, `page text` (`home`, `reports.cash_flow`, `reports.spending`, `reports.net_worth`, `reports.compare`), `device text` (`web` | `phone`), `cards jsonb` (ordered `[{ "key": "merchants", "hidden": false }]`), `updated_at timestamptz`; primary key `(user_id, page, device)`. Personal data on `user_id` like `report_layouts` (CLAUDE.md); no household policy, like `report_layouts` (V37).
- **Endpoints:** `GET /api/v1/card-layouts` returns all of the person's layouts (a handful of small rows, one request per session, cached by TanStack Query); `PUT /api/v1/card-layouts/{page}/{device}` replaces one; `DELETE /api/v1/card-layouts/{page}/{device}` is Reset (the page falls back to the default). Unknown page or device, an unknown card key for the page, duplicates, or more than 20 entries: 400 Problem Details.
- **Saved reports:** `ReportSetup` gains optional `cards: { [tabKey]: [{ key, hidden }] }`. Absent means "use your layout" (every existing saved report). The server validates it with the same per-page card lists. The everyday `report_layouts` setup does not use this field (personal card layouts live in `card_layouts`, split by device).
- The card keys per page are defined once on the server (for validation) and once in the frontend (for rendering), with a test on each side pinning the list so they can't drift silently.

### Saving

Like your Reports layout today: changes save once they pause (debounced), with a quiet Retry when a save fails; the page shows the change immediately either way.

## Tests (TDD)

- Pure reconciliation: unknown keys dropped, new keys inserted at their default index, hidden kept, order kept.
- Move up / down and toggle reducers; first/last edges.
- Backend: `card_layouts` upsert/read/delete per user and device (`@JdbcTest`), validation 400s, another user's layout never read; `ReportSetup.cards` round-trips and rejects unknown keys.
- Pages render cards in layout order and skip hidden ones; an all-hidden tab shows "All cards on this tab are hidden" with a Customize button.
- Saved report open: customizing marks it changed; Update stores `cards`; a saved report without `cards` uses your layout.
- Panel: keyboard Move up/down moves focus with the row and announces it; Escape closes and returns focus to Customize.
- A link to a hidden card opens its tab with "… is hidden on this tab" and Show; Show turns it on (marking an open saved report changed).
- Reset with a saved report open changes the report's cards, not your layout.
- No tests for the panel's look or the drag animation (checked in the browser).

## Left to the builder

- The drag library (it must be MIT/Apache and keyboard-accessible, or drag is pointer-only alongside the buttons; an ADR if a new dependency is added).
- The panel's exact look within the design tokens, and the icon for Customize.
- The debounce interval (match the Reports layout's).
