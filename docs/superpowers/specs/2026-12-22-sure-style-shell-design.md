# Sure-Style App Shell: Design

**Date:** Dec 22, 2026
**Status:** Approved approach (A). This document is waiting for the maintainer's review.
**Branch:** `feature/accounts-by-type`. Nothing on it is merged yet. This design reshapes that branch's Accounts work before its PR.

## Intent and why

The maintainer wants Ranked Finance to feel like **Sure** (sure.am, the community fork of Maybe Finance) for everyday money, and to combine that with **Keeping Up**'s "where do you stand". Ranks and the plan stay on top of both. The first step is Sure's layout:
- a fixed icon rail;
- accounts in their own panel beside it, always one glance away;
- Settings as its own area with its own section list, where account management lives.

The maintainer liked this setup in Sure. Today's version, a collapsible sidebar with Accounts as one page among six, makes accounts a destination. In this design they become a constant reference.

Sure's layout, from its source (`we-promise/sure`, `app/views/layouts/application.html.erb`, `accounts/_account_sidebar_tabs`, `settings/_settings_nav`):
- An 84px rail of icons with their labels underneath, and no expand button.
- A left panel that can be hidden and resized (at most 320px), with All / Assets / Debts tabs. Accounts are grouped by type in collapsible groups with balances, and each tab has a "+ New asset" or "+ New debt" button.
- A right sidebar for the AI assistant.
- On phones, the panel becomes a slide-out sheet.
- Settings has its own layout with a sectioned nav (General: Accounts, Bank sync, Preferences, Appearance, Profile, Security; then Transactions, Advanced and Other). On Settings pages that nav replaces the accounts panel.

## Goals

- **The rail:** a fixed rail with labels under the icons: Home, Plan, Reports, Money, Ranks. No expand or collapse. The theme button stays at its foot.
- **The accounts panel:** beside the rail on every page except Settings. It starts open, and a button hides it when you want room; the browser remembers that choice.
- **Settings:** its own section list in the panel's place. **Settings → Accounts** manages every account (including hidden and closed), and **Settings → Institutions** holds the bank logins.
- **Home:** net worth first, then its chart with the type filter (moved from today's Accounts page), then Road to Legend.
- **Phones:** the same pieces. The accounts panel opens as a sheet from the top bar, and the nav menu stays as it is.

## Non-goals

- Resizing the panel by dragging (Sure has it; not now).
- Sorting accounts by hand in the panel (Sure has a sort mode; not now).
- The AI assistant becoming a docked right sidebar. Ask keeps its current slide-in panel, which already sits on the right.
- New Settings sections. Only Accounts and Institutions exist, because both have content. Others come with the Settings milestone. **Nothing ships as a placeholder.**
- "How you compare", and comparing by city or industry. That's the next project, brainstormed separately after this one.

## Anti-goals (a failure even if it works)

- The panel's numbers disagreeing with Home or Reports. Subtotals come from the server (`/api/v1/net-worth` groups), never added up in the browser.
- Reports becoming unusable on a laptop because of the panel. Hiding the panel must give the width back at once, and Reports must still work at its narrowest with the panel open (about 880px of page on a 1280px screen).
- Losing a path to something that exists today: adding accounts, hidden and closed accounts, permanent delete, reconnecting a bank, or the duplicate question.
- Breaking keyboard use: every panel control reachable by Tab, with visible focus, and the hide button saying what it does.

## Constraints

- CLAUDE.md:
  - "Accessible and locale-ready", "Speed is a requirement", "Every subtotal from the server".
  - Feature folders never import each other, and the shell composes them.
  - The design-tokens line changes with this design to: "Fixed icon rail with labels (Home, Plan, Reports, Money, Ranks); an accounts panel beside it, open by default and hideable; Ask, bell, gear top right; phone width uses a top bar with a menu, never bottom tabs". That edit is part of the work, because the maintainer decided it here.
  - "Net worth is always first on Home" still holds.
- **Reports isn't merged.** `feature/reports-page` is a separate, unmerged branch, and this branch is cut from `main`, which has no Reports. The rail lists Reports once both are merged. Whichever PR lands second adds or keeps the Reports item and resolves the conflict in `nav.ts`.
- **Permanent delete is planned separately.** `docs/plans/2026-12-22-permanent-account-delete.md` isn't started yet. It must use Account detail's menu and Settings → Accounts; this design keeps both.

## Approaches

- **A. One shell with a side-panel slot (picked).** The shell renders the rail, the side panel and the page. Ordinary routes get the accounts panel. Routes under `/settings` sit under a Settings layout route that fills the slot with the Settings section list instead. This matches how Sure lets a page replace its default sidebar. It's one rail, one top bar and one phone menu, and a new Settings section is just a new child route.
- **B. Two shells** (the app and Settings), each with its own rail and top bar. Simpler at first, but everything shared gets built twice and drifts apart. Not picked.
- **C. The panel as a drawer over the page.** Saves width, but an always-open drawer covers content, which works against "open on every page". Dropped.

## What the maintainer decided (Dec 22, 2026)

1. Like Sure: accounts get their own panel, Settings gets its own sidebar, and the expand/collapse sidebar goes away.
2. Option A for the full Accounts page: the panel replaces it. Settings → Accounts becomes a management list, and the type-filter chart moves to Home.
3. The panel starts open on every page and can be hidden when you want room.
4. Layout first, then "How you compare" moved earlier, with city and industry.
5. Ranked Finance is essentially a combination of Sure and Keeping Up. This goes into `docs/design.md`.

## The design

### Shell (desktop, 900px and wider)

```
┌──────┬────────────────────┬──────────────────────────────┐
│  ⌂   │ All  Assets  Debts │ top bar: [panel] … Ask 🔔 ⚙  │
│ Home │ + Add asset        │                              │
│  ◎   │ ▾ Cash    $12,400  │  page                        │
│ Plan │   Checking  $3,100 │                              │
│  ◔   │   Savings   $9,300 │                              │
│Reports ▾ Investments $88k │                              │
│  $   │ ▸ Property  $310k  │                              │
│Money │                    │                              │
│  ♛   │                    │                              │
│Ranks │                    │                              │
│  ◐   │                    │                              │
└──────┴────────────────────┴──────────────────────────────┘
```

- **Rail.** It's 72px wide; today's collapsed width already fits the labels. The wordmark sits at the top, in a compact form that fits the rail (builder's call). Each item is an icon over its name, the active one tinted, with the theme cycle button at the foot. The rail sticks to the window, and its expand toggle is removed.
- **Side panel slot.** It's about 300px wide (builder's call, 280–320) with a border on its right, and it sticks to the window and scrolls on its own. The top bar gets a "Hide accounts" / "Show accounts" icon button at its left. It has `aria-expanded` and `aria-controls` the panel, and it's shown only when the slot holds the accounts panel. The choice is saved in `localStorage` under one key, read with try/catch; if storage is missing, the panel is open. When hidden, the slot takes no width.
- **Page.** Unchanged, apart from being narrower when the panel is open.

### Accounts panel

- **Tabs** (a segmented control, the shared `SegmentedControl`), in this order: **All**, **Assets** (cash, investments, property & other) and **Debts** (credit cards, loans). The default tab is All (order set by the maintainer, Dec 22, 2026). The chosen tab is remembered in `localStorage`.
- **Top of each tab:** "+ Add asset" on Assets, "+ Add debt" on Debts, and both on All. Each opens the existing add-account pop-up:
  - Add asset offers cash, investment, or "home, car, or other" (the asset dialog). The builder decides whether that's a small chooser or the pop-up's existing first step.
  - Add debt opens the pop-up on kind debt.
- **Groups:** the server's groups in their order (cash, investments, credit_cards, loans, property), filtered by tab.
  - Each group header is a button with `aria-expanded`, the group name and its server subtotal. It starts open, and the open or closed state is remembered per group in `localStorage`.
  - A group with no accounts isn't shown, unless its total is non-zero (the hidden-accounts rule from the final review).
- **Account rows:** name, balance (debts black with a minus sign, as everywhere), and one status line only when there's a warning ("Needs reconnect", "Entered by hand · 3 weeks ago" past its reminder, "Not in net worth until…"). Each row is a link to `/accounts/<id>`. The current account's row is highlighted and marked `aria-current="page"`.
- **Empty state** (no accounts at all): "No accounts yet", with both add buttons.
- **Hidden and closed accounts** aren't in the panel. They're in Settings → Accounts.

### Settings

- `/settings` redirects to `/settings/accounts`.
- The Settings layout route fills the slot with the section list. The headings follow Sure's pattern; only the sections that exist are shown:
  - **General:** Accounts (`/settings/accounts`), Institutions (`/settings/institutions`).
- **Settings → Accounts:** every account in one list grouped by type, with hidden and closed accounts in their own group at the end and labeled. Each row links to its Account detail page, where the actions live. The page has the Connect / add button. Permanent delete comes from that plan, through Account detail.
- **Settings → Institutions:** today's Institutions section (bank login cards, Reconnect and Disconnect, the Plaid connection count, the empty and error states), moved to its own route. `connectionHref` becomes `/settings/institutions#connection-<id>`.
- The phone version of the Settings list is builder's call: a list page at `/settings`, or a sheet. Sure uses a list.

### Home

Net worth (the total and this week's change) comes first. Then the chart, with today's Accounts-page type filter (All, Cash, Investments, Credit cards, Loans, Property & other), the range buttons, and "Show as table". Then Road to Legend. The filter state lives in the URL (`?type=`), as on today's Accounts page.

### Phones (below 900px)

- The top bar keeps its Menu (the nav list) and gains an **Accounts** button that opens the accounts panel as a sheet. It uses the same bottom-sheet pattern as other phone dialogs, with focus moved in and Escape to close.
- In Settings, that button opens the Settings section list instead.
- There's no rail at phone width, and never bottom tabs.

### Routes and old links

| Old | New |
|---|---|
| `/accounts` (with or without `?type=`) | `/settings/accounts` |
| `/accounts?add=<kind>` | opens the add pop-up on that kind, then `/settings/accounts` |
| `/accounts?account=<id>` | `/accounts/<id>` (kept) |
| `/accounts?view=bank`, `/accounts#connection-<id>` | `/settings/institutions#connection-<id>` (or `#…` only when an id is given) |
| `/settings#connection-<id>`, `/settings#institutions` | `/settings/institutions` with the same hash |
| `/settings?add=<kind>` | opens the add pop-up (kept) |

`/accounts/<id>` stays as it is: Account detail, with the panel beside it.

### What happens to this branch's Accounts work

- **Removed:** the Accounts page as a destination (`app/pages/AccountsPage.tsx`, `AccountSections`, `AccountsSummary`, the rail's Accounts item).
- **Moved:** the net worth card with its type filter goes to Home (`AccountsNetWorth` becomes part of Home, through the shared chart and lib). Hidden and closed goes into Settings → Accounts.
- **Kept:** Account detail and its actions, Settings → Institutions, the server's credit-cards and loans split, history by group, the add pop-up titles, `AccountGroupCard`'s row and status logic (reused by the panel rows).

## Calls made after the builder check (Claude's, for the maintainer to check)

1. **Where shared pieces live.**
   - The type filter (`accounts-filter`), the net-worth summary query and the net worth card's text move to `lib/` and `components/`.
   - Home renders the card from there, and Home and the panel read the same `/api/v1/net-worth` query.
   - Home never imports `features/accounts`; the Oxlint feature-boundary rules stay as they are.
2. **Panel code.**
   - `AccountsPanel` lives in `features/accounts`, and the shell (`app/shell`, which may compose features) renders it.
   - A shared `AccountRow` (name, balance, warning line) is extracted inside `features/accounts`. The panel and Settings → Accounts use it.
   - `AccountGroupCard` and `AccountSections` go away.
   - The panel owns the "Add asset" chooser and the `AddAssetDialog` state, as `AccountSections` does today.
3. **Settings → Accounts** is a plain list grouped by type, using `AccountRow`. Hidden and closed accounts come last, in their own labeled group, using today's `HiddenAndClosed` content. One Connect / add button sits at the top, with no per-group Add.
   - Today's Assets/Liabilities summary card (`AccountsSummary`) is dropped. The panel's group subtotals and Assets/Debts tabs carry that information.
4. **Where the panel shows.**
   - On every page outside `/settings`, including Account detail, Notifications, Plaid's OAuth return, and Ranks.
   - On a hidden or closed account's detail page, no row is highlighted.
5. **Old links.**
   - A small redirect component in `app/pages` handles `/accounts` and keeps today's `?add=` effect: open the pop-up once, drop the param, then go to `/settings/accounts`.
   - `/settings?add=<kind>` forwards to `/settings/accounts?add=<kind>`, which opens it the same way.
   - On desktop, `/settings` redirects to `/settings/accounts`. On phones, `/settings` is the section list page, and each section has a Back link to it.
6. **Branch.** More commits on `feature/accounts-by-type`, with the same PR. The commits this design supersedes, like the collapsed-sidebar labels and the Accounts page, stay in history; there's no rewrite.
7. **Phone top bar.** It keeps what it has: Menu with the nav list and Ask, and the bell and gear through `HeaderIcons`. It gains one button that opens the accounts panel sheet, or the Settings section list inside Settings. The gear is how you reach Settings on a phone, as it is today.

## Left to the builder

- The exact panel width (280–320px), the compact wordmark, the icons for the panel button and for Settings sections, and the phone Settings list form.
- How Add asset lets you choose cash, investment, or property.
- Test structure: shell behavior (hide/show is remembered, `aria-expanded`, the Settings slot swap), the old-link redirects, and that panel subtotals are the server's strings.
- `docs/design.md`:
  - rewrite **Navigation** and Screens 1 and 5;
  - add the Dec 22 positioning line (Sure + Keeping Up + ranks and plan);
  - mark the Dec 11 collapse decision as replaced.
- `ROADMAP.md`: move "How you compare" from after 1.0 to right after 5R. Its milestone design comes from the next brainstorm.
