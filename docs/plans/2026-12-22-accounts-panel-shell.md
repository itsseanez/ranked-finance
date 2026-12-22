# Accounts Panel Shell Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** The app gets a rail, an accounts panel, and a page column:
- a fixed icon rail with labels under the icons;
- an accounts panel beside it on every page, open by default and hideable;
- Settings with its own section list (Accounts and Institutions);
- Home gains the net worth chart's type filter;
- the Accounts page as a destination goes away.

**Architecture:**
- The shell renders three columns: rail, side-panel slot, and page. Ordinary routes put `AccountsPanel` in the slot. Routes under `/settings` sit under a `SettingsLayout` route that puts the Settings section list there instead.
- Shared pieces (the net worth query, the type filter, the net worth card) move to `lib/` and `components/`, so Home and the panel read one query and no feature imports another.

**Tech Stack:** React 19, TypeScript, React Router (data router), TanStack Query, Tailwind v4, Vitest + Testing Library, Oxlint.

**Spec:** `docs/superpowers/specs/2026-12-22-accounts-panel-shell-design.md`, approved Dec 22, 2026. Read it, including "Calls made after the builder check", before any task.

## Global Constraints

- Branch: `feature/accounts-by-type` (more commits, same PR). Frontend only; no backend changes. Never hand-edit `api-schema.d.ts`.
- Feature folders never import each other. `app/` composes features. `lib/` and `components/` never import features or `app/`. These are the Oxlint rules in `frontend/.oxlintrc.json`; don't loosen them.
- Every subtotal and balance shown is the server's string, formatted with `formatMoney`, never added up in the browser. A zero or sign check on the string is fine.
- Keyboard-usable with visible focus. Color is never the only signal. Toggle buttons carry `aria-expanded` and `aria-controls`. The current account row carries `aria-current="page"`. A data table sits behind every chart; NetWorthChart's "Show as table" stays.
- UI text lives in the feature's `text.ts`, or in a shared component's own text file (as `components/net-worth-chart-text.ts` does).
- `localStorage` reads and writes are wrapped in try/catch. With storage missing, the panel is open, the tab is All, and every group is open.
- In-page URL writes use `{ replace: true, preventScrollReset: true }`.
- Exact copy and values:
  - Rail items, in order: Home, Plan, Money, Ranks. Reports joins between Plan and Money when `feature/reports-page` merges; whichever PR lands second resolves `nav.ts`.
  - Panel tabs, in this order: "All", "Assets", "Debts", with All as the default (the maintainer's order, Dec 22, 2026). Assets covers cash, investments and property; Debts covers credit_cards and loans.
  - Panel buttons: "Add asset" and "Add debt". The top-bar toggle reads "Hide accounts" or "Show accounts".
  - Panel empty state: "No accounts yet".
  - Settings section heading: "General"; items "Accounts" (`/settings/accounts`) and "Institutions" (`/settings/institutions`).
  - Settings → Accounts hidden/closed group title: "Hidden and closed".
- Widths: the rail is 72px; the panel is 300px.
- `localStorage` keys: `accounts-panel-open`, `accounts-panel-tab`, `accounts-panel-groups` (a JSON array of closed group keys).
- Conventional Commits with no Claude attribution lines. Never use `--no-verify`.
- Verify with `cd frontend && npx vitest run && npx tsc -b && npm run lint && npx prettier --check src && npm run build`.

## Review Focus

1. **Old links** must land: `/accounts`, `/accounts?type=…`, `/accounts?add=cash`, `/accounts?account=<id>`, `/accounts?view=bank`, `/accounts#connection-<id>`, `/settings`, `/settings?add=debt`, `/settings#connection-<id>`, and the rank warning's `connectionHref`. Each `?add=` opens the pop-up exactly once, including under StrictMode. Task 4 tests each one.
2. **Hiding the panel** must give the width back at once, and stay hidden across reloads and route changes. Task 3 tests it.
3. **The panel and Home must agree:** both read `/api/v1/net-worth` through one query key, so adding an account or changing a balance updates both. Tasks 1–2 assert the shared key.
4. **Phones:** the accounts sheet traps focus, closes on Escape, and returns focus to its button. Inside Settings, the same button opens the section list. Task 3 tests Escape and focus return.
5. **Hidden or closed accounts:** viewing one's detail page with the panel open must not crash or highlight a wrong row. Task 2 tests it.

---

### Task 1: Net worth card with the type filter on Home

**Files:**
- Move: `features/accounts/AccountsNetWorth.tsx` → `components/NetWorthCard.tsx`, with its text in `components/net-worth-card-text.ts`.
- Move: `features/accounts/accounts-filter.ts` (and its test) → `lib/net-worth-filter.ts`, keeping `accountGroupKeys`, `assetGroupKeys`, `liabilityGroupKeys`, `parseAccountsFilter`, `withAccountsFilter`, `useAccountsFilter`, and `withoutAdd`.
- Modify: `lib/net-worth.ts`. Add `useNetWorth()` (moved from `features/home/api.ts`) and the `NetWorth`, `NetWorthGroup` and `NetWorthAccount` types.
- Modify:
  - `features/home/HomePage.tsx`, which renders `<NetWorthCard />` in place of its own header and chart, then Road to Legend;
  - `features/home/api.ts` (delete it if empty);
  - `features/accounts/api.ts`, where `useNetWorthSummary` becomes a re-export of `useNetWorth` or is replaced at its call sites;
  - every importer.
- Modify: `docs/design.md`. Screen 1 (Home) gets the type filter. Add the Dec 22 positioning line ("Ranked Finance combines an everyday money app with Keeping Up's 'where do you stand', with ranks and the plan on top"). Move "How you compare" in `ROADMAP.md` from "After 1.0" to a new row right after 5R ("Its design comes from its own brainstorm").
- Test: `components/NetWorthCard.test.tsx` (moved from today's Accounts page tests), `lib/net-worth-filter.test.ts`, `features/home/HomePage.test.tsx` (new or existing).

**Interfaces:**
- Produces:
  - `useNetWorth(): UseQueryResult<NetWorth>` with key `netWorthQueryKey`.
  - `NetWorthCard(): JSX.Element`, which reads `?type=` through `useAccountsFilter`.
  - `lib/net-worth-filter.ts` exports as listed above.

- [ ] **Step 1: Write the failing tests.**
  - `homeShowsTheTypeFilterAndKeepsTheRange`: on `/`, choose "Loans". The URL becomes `/?type=loans`, the history fetch has `group=loans`, and the chosen range is kept.
  - `homeAndAccountsShareOneNetWorthQuery`: render both hooks under one QueryClient, and see one fetch of `/api/v1/net-worth`.
- [ ] **Step 2: Run them and see them fail.**
- [ ] **Step 3: Move the files and update the importers.** The Accounts page keeps working: it imports the card from `components/` until Task 4 removes the page.
- [ ] **Step 4: Run the verify command.** Expected: pass.
- [ ] **Step 5: Commit** as `feat(web): add the type filter to home's net worth chart` and `docs(plan): record the keeping up direction`.

### Task 2: Account rows and the accounts panel

**Files:**
- Create:
  - `features/accounts/AccountRow.tsx`: the row and `statusLine` logic extracted from `AccountGroupCard.tsx`;
  - `features/accounts/AccountsPanel.tsx`;
  - `features/accounts/panel-state.ts` (+ `.test.ts`), the `localStorage`-backed tab and closed-groups state.
- Modify: `features/accounts/text.ts` (the `panel` copy from Global Constraints), `features/accounts/AccountGroupCard.tsx` (uses `AccountRow` until Task 4 deletes it).
- Test: `features/accounts/AccountsPanel.test.tsx`, `features/accounts/panel-state.test.ts`.

**Interfaces:**
- Consumes: `useNetWorth` and the group key lists from Task 1, `useAddAccount` from `lib/add-account.ts` (with its `{ liability }` preset), and `AddAssetDialog`.
- Produces:
  - `AccountRow({ account, currency, current }: { account: NetWorthAccount; currency: string; current?: boolean })`, a `<Link>` to `/accounts/<id>`.
  - `AccountsPanel({ id }: { id: string })`. The `id` is for `aria-controls`. It reads the current account id from the route (`useParams` / `useMatch("/accounts/:id")`).
  - `usePanelTab(): [tab, setTab]` and `useClosedGroups(): [Set<string>, toggle(key)]`.
- The "Add asset" button opens a small menu offering "Cash account", "Investment", and "Home, car, or other". The first two call `openAddAccount("cash" | "investment")`; the third opens `AddAssetDialog`. "Add debt" calls `openAddAccount("debt")`.

- [ ] **Step 1: Write the failing tests:**
  - `panelGroupsByTabWithServerSubtotals`: on Assets, the Cash, Investments and Property groups show `group.total` formatted. On Debts, Credit cards and Loans.
  - `allIsTheDefaultTabAndTheTabIsRemembered`.
  - `aGroupCollapsesAndStaysCollapsed`: `aria-expanded` goes false and survives a remount.
  - `aGroupWithOnlyHiddenAccountsStillShowsItsTotal`: `accountCount` 0 with total "40000.00" stays visible.
  - `theCurrentAccountIsMarked`: at `/accounts/a1`, the a1 row has `aria-current="page"`.
  - `aHiddenAccountsDetailMarksNothing`.
  - `warningsShowAndNormalRowsDont`: a row with "Needs reconnect" shows it; a normal row shows no status line.
  - `addAssetOffersThreeKinds` and `addDebtOpensDebt`.
  - `emptyStateOffersBothAdds`.
  - `storageThrowingFallsBackToDefaults`.
- [ ] **Step 2: Run them and see them fail.**
- [ ] **Step 3: Implement.**
- [ ] **Step 4: Run the verify command.** Expected: pass.
- [ ] **Step 5: Commit** as `feat(web): add the accounts panel`.

### Task 3: The shell: fixed rail, panel slot, hide button, phone sheet

**Files:**
- Modify:
  - `app/shell/AppShell.tsx`: the three columns on desktop, plus the phone sheet.
  - `app/shell/Sidebar.tsx`: becomes the fixed rail. Remove the collapse toggle, its key and its text. Show the compact wordmark and the labels under the icons, as today's collapsed look.
  - `app/shell/nav.ts`: remove Accounts, and add the panel text.
  - `app/shell/TopBar.tsx`: the hide/show button at its left.
  - `app/shell/PhoneBar.tsx`: add the panel button.
- Create: `app/shell/SidePanel.tsx`. It takes the slot content from a context or route handle: `AccountsPanel` by default, and whatever `SettingsLayout` supplies under `/settings` (Task 4). It also holds the open state and the `accounts-panel-open` storage.
- Modify:
  - `CLAUDE.md`, the design-tokens line, replacing "Sticky sidebar (Home, Plan, Reports, Money, Accounts, Ranks) on desktop" with "Fixed icon rail with labels (Home, Plan, Reports, Money, Ranks) and an accounts panel beside it, open by default and hideable, on desktop".
  - `docs/design.md` **Navigation**: rewrite it to the new shell, and mark the Dec 11 collapse decision as replaced on Dec 22, 2026.
- Test: `app/shell/AppShell.test.tsx` (new).

**Interfaces:**
- Consumes: `AccountsPanel({ id })` from Task 2.
- Produces: `useSidePanel(): { open: boolean; setOpen(open: boolean): void; content: ReactNode; label: string }` and `SidePanelContent({ label, children })`. Task 4's `SettingsLayout` renders `SidePanelContent` to replace the slot; `label` names the phone button and the panel landmark ("Accounts" or "Settings").

- [ ] **Step 1: Write the failing tests:**
  - `railHasNoCollapseButtonAndShowsLabels`.
  - `panelIsOpenByDefault`.
  - `hideGivesTheWidthBackAndIsRemembered`: after Hide, the panel's region is gone, the button reads "Show accounts" with `aria-expanded="false"`, and it's still hidden after a remount and a route change.
  - `phoneSheetOpensClosesOnEscapeAndReturnsFocus`.
  - `railHasNoAccountsItem`.
- [ ] **Step 2: Run them and see them fail.**
- [ ] **Step 3: Implement.** The panel column is `sticky top-0 h-screen overflow-y-auto`, like the rail. The page column keeps `min-w-0`.
- [ ] **Step 4: Run the verify command.** Expected: pass.
- [ ] **Step 5: Commit** as `feat(web): fixed rail with an accounts panel beside it`.

### Task 4: Settings with its own section list, and old links

**Files:**
- Create:
  - `app/pages/SettingsLayout.tsx`: the section list in the slot, with an `<Outlet/>`.
  - `app/pages/SettingsAccountsPage.tsx`: the plain list grouped by type using `AccountRow`, "Hidden and closed" last (today's `HiddenAndClosed` content), and one Connect/add button.
  - `app/pages/SettingsInstitutionsPage.tsx`: today's Institutions section from `SettingsPage.tsx`, moved.
  - `app/pages/SettingsIndex.tsx`: the section list page on phones; a redirect to `/settings/accounts` on desktop.
  - `app/pages/AccountsRedirect.tsx`: handles `/accounts` and its old params.
- Modify:
  - `app/router.tsx`: `settings` becomes a layout route with children `index`, `accounts`, `institutions`; `accounts` becomes `AccountsRedirect`.
  - `app/pages/SettingsRoute.tsx`: delete it, folding its logic into the redirects.
  - `app/pages/text.ts`.
  - `lib/connection-link.ts`: `connectionHref` → `/settings/institutions#connection-<id>`.
  - `docs/design.md`, Screen 5: rewrite it to Settings → Accounts and Institutions, and the panel.
- Delete: `app/pages/AccountsPage.tsx` (+ test, with its still-relevant cases moved to `AccountsRedirect.test.tsx`), `app/pages/SettingsPage.tsx` (+ test, moved to `SettingsInstitutionsPage.test.tsx`), `features/accounts/AccountSections.tsx`, `AccountsSummary.tsx` (+ test), `AccountGroupCard.tsx` (+ test, with row cases kept in the AccountRow tests), and `HiddenAndClosed.tsx` once its content is in the Settings page.
- Test: `app/pages/AccountsRedirect.test.tsx`, `SettingsLayout.test.tsx`, `SettingsAccountsPage.test.tsx`, `SettingsInstitutionsPage.test.tsx`, plus `routes.test` updates.

**Interfaces:**
- Consumes: `SidePanelContent` from Task 3, `AccountRow` from Task 2, and `withoutAdd` from Task 1.
- The redirect table is the spec's "Routes and old links" table, verbatim.

- [ ] **Step 1: Write the failing tests:**
  - One test per Review Focus 1 link: the final URL, and for each `?add=`, that the pop-up opened exactly once.
  - `settingsShowsItsListInThePanelSlot`: under `/settings/accounts`, the slot holds "General", "Accounts" and "Institutions", and the accounts panel isn't rendered.
  - `settingsAccountsListsHiddenAndClosedLast`.
  - `institutionsKeepsReconnectAndErrors`: the moved Task 4 cases from the previous plan.
  - `phoneSettingsIndexIsTheSectionList`.
- [ ] **Step 2: Run them and see them fail.**
- [ ] **Step 3: Implement, and delete the dead files.**
- [ ] **Step 4: Run the verify command.** Expected: pass. Also grep for `"/accounts"` links in non-test source: each must point at a new route or `/accounts/<id>`.
- [ ] **Step 5: Commit** as `feat(web): settings with its own section list` and `docs(plan): record settings and the accounts panel`.

### Task 5: Browser check with the maintainer

- [ ] Check every rail item with the panel open and hidden at 1280px and 1600px, Reports included once it merges. Check the panel tabs, collapsing groups and Add flows. Check Settings → Accounts and Institutions, the old links, phone width, light and dark, and keyboard only.
- [ ] Record look decisions in `docs/design.md` and commit as `docs(plan): record the shell browser check`.
