# Accounts Like Monarch Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** The Accounts page works like Monarch's. Net worth and its chart sit at the top, with a type filter. Below them is one list of collapsible sections by type (Cash, Investments, Credit cards, Loans, Property & other) and a summary by type. Bank connections move to Settings, and each account's actions move to its own page.

**Architecture:**
- The server splits the `liabilities` group into `credit_cards` and `loans`.
- `/api/v1/net-worth/history` takes an optional `group`.
- The net-worth chart and its history hook move to shared `components/` and `lib/`, so Home and Accounts both use them.
- The per-account controls in today's per-bank list are extracted into one `AccountActions` component, which Account detail renders.
- Settings gets an Institutions section built from the connections feature.

**Tech Stack:** Spring Boot 4, Java 25, `JdbcClient`, JUnit/Testcontainers; React 19, TypeScript, TanStack Query, React Router, Tailwind v4, Vitest.

**Spec:** `docs/design.md`, Screens 1 (Home) and 5 (Accounts and Settings), plus the Dec 22, 2026 entries. Task 1 records the decisions below in design.md first. The decisions:
- Accounts follows Monarch: net worth and chart at the top with a type filter, one collapsible list by type, and a summary by type.
- Liabilities split into Credit cards and Loans.
- The By bank view goes away. Bank logins (Reconnect, Disconnect, the Plaid connection count) move to Settings → Institutions.
- The account menu, the balance field, and the "same account?" and APR prompts move to Account detail.

## Global Constraints

- Branch: `feature/accounts-by-type`. It continues the commits `377f5a7` and `063ba94`.
- Every endpoint stays under `/api/v1/`. The API isn't public until 1.0, so changing group keys in v1 is allowed.
- Money is `BigDecimal` on the server and decimal strings on the wire. Every subtotal shown comes from the server; never add money in the browser.
- Every query is scoped to `user_id` and parameterized. Every new or changed SQL statement runs in a test against real Postgres.
- Group keys, in this order: `cash`, `investments`, `credit_cards`, `loans`, `property`.
- Labels: "Cash", "Investments", "Credit cards", "Loans", "Property & other".
- Add buttons:
  - "Add a cash account" (opens kind `cash`)
  - "Add an investment" (kind `investment`)
  - "Add a credit card" (kind `debt`)
  - "Add a loan" (kind `debt`)
  - "Add an asset" (opens AddAssetDialog)
- A debt account is in `credit_cards` when `debt_type = 'card'`. It is in `loans` otherwise, including when `debt_type` is null.
- Keyboard-usable with visible focus. Color is never the only signal. A data table sits behind every chart (NetWorthChart already has "Show as table").
- UI text lives in the feature's `text.ts`, or in the shared component's own text object.
- A feature never imports another feature; `app/pages/*` composes features.
- In-page URL writes use `{ replace: true, preventScrollReset: true }`.
- Run `npm run gen:api` against a backend on :8081 (`SERVER_PORT=8081`) so the maintainer's :8080 is untouched. Never hand-edit `api-schema.d.ts`.
- Conventional Commits, with no Claude attribution lines.

## Review Focus

1. **A debt with no `debt_type`** (hand-entered, or a provider that sends none) must land in Loans, never vanish from the list or the totals. Task 1's tests pin this.
2. **Hidden and closed accounts** must stay reachable once By bank is gone. Accounts gets a collapsed "Hidden and closed" section (Task 5), and Account detail can Show or Reopen them (Task 3).
3. **Old links still land somewhere sensible:**
   - `/accounts?account=<id>` redirects to `/accounts/<id>`.
   - `/accounts?view=bank` and `/accounts#connection-<id>` go to `/settings#connection-<id>` (or `#institutions`).
   - The rank warning's reconnect link (`connectionHref`) points at Settings.
   - `/accounts?add=<kind>` still opens the pop-up.
   Tasks 4 and 5 test these.
4. **The type filter and the chart range together.** Changing either keeps the other and keeps the scroll position. With a filter on, the "today" point is that group's live total, not the overall total (Task 2 backend, Task 5 UI).
5. **Phone width:** the summary drops below the list, sections stay one column, and Add buttons keep their labels for screen readers. Checked in the browser after Task 5.

---

### Task 1: Split liabilities into credit cards and loans

**Files:**
- Create: `backend/src/main/java/com/rankedfinance/accounts/AccountGroups.java`
- Modify: `accounts/AccountKind.java` (remove `group()`), `accounts/AccountService.java:549`, `networth/NetWorthMath.java:18-20`, `networth/NetWorthService.java:24-25,102`, `networth/NetWorthGroup.java` (doc comment: "One type of account on Accounts")
- Modify (frontend): `features/accounts/text.ts` (`typeGroups`, `typeCard.add`, and the `groups` used by Account detail), `features/accounts/AccountGroupCard.tsx` (`addKinds`)
- Modify: `docs/design.md`, Screen 5 and the Dec 22 entries: record this plan's decisions and replace the "By type / By bank" text
- Test: `backend/src/test/java/com/rankedfinance/accounts/AccountGroupsTest.java`, `networth/NetWorthMathTest.java`, and the existing `NetWorthService` and controller tests that assert `liabilities`

**Interfaces:**
- Produces: `public static String AccountGroups.of(AccountKind kind, DebtType debtType)`, which returns one of the five keys. `public static final List<String> AccountGroups.KEYS`, in the order above. `NetWorthMath.group(String kind, String debtType)`.
- Produces: `/api/v1/net-worth` `groups[].key` and `/api/v1/accounts` `group` use the new keys.

- [ ] **Step 1: Write the failing tests.** In `AccountGroupsTest`:
  - `cardDebtIsCreditCards`: `of(DEBT, CARD)` is `"credit_cards"`.
  - `otherDebtIsLoans`: `of(DEBT, MORTGAGE)` is `"loans"`.
  - `debtWithNoTypeIsLoans`: `of(DEBT, null)` is `"loans"`.
  - `nonDebtIgnoresDebtType`: `of(CASH, null)` is `"cash"`, `of(RETIREMENT, null)` is `"investments"`, and `of(OTHER_ASSET, null)` is `"property"`.
  - `keysInOrder`: `KEYS` equals `List.of("cash","investments","credit_cards","loans","property")`.
  - Add a NetWorthService-level test: a card and a mortgage go to separate groups, each with its own negative subtotal, and the total is unchanged.
- [ ] **Step 2: Run them and see them fail.** Run `cd backend && ./mvnw -q test -Dtest='AccountGroupsTest,NetWorthMathTest'`. Expected: compilation failure or FAIL.
- [ ] **Step 3: Implement `AccountGroups`.** Remove `AccountKind.group()`. Point `NetWorthMath`, `NetWorthService` (`GROUP_KEYS` becomes `AccountGroups.KEYS`, and the account's `debtType` is passed in) and `AccountService` at it. Update every test that asserted `"liabilities"`.
- [ ] **Step 4: Run the backend suite.** Run `cd backend && ./mvnw -q verify`. Expected: exit 0. `ModularityTest` passes; `AccountGroups` is public in `accounts`, as `AccountKind` is.
- [ ] **Step 5: Update the frontend.** Run `gen:api`. Update the frontend text and `addKinds` (`credit_cards` and `loans` both map to `"debt"`). Update the design.md entries.
- [ ] **Step 6: Run the frontend checks.** Run `cd frontend && npx vitest run && npx tsc -b && npm run lint`. Expected: pass.
- [ ] **Step 7: Commit.**
  - `feat(networth): split liabilities into credit cards and loans`
  - `docs(plan): record accounts like monarch`

### Task 2: Net worth history for one group

**Files:**
- Modify: `networth/NetWorthController.java:24-26`, `networth/NetWorthService.java:166-183`, `networth/NetWorthRepository.java` (HISTORY)
- Test: `networth/NetWorthRepositoryTest.java`, `networth/NetWorthControllerTest.java`

**Interfaces:**
- Consumes: `AccountGroups.KEYS`, `AccountGroups.of`.
- Produces: `GET /api/v1/net-worth/history?range=<30d|ytd|1y|all>&group=<key>`. `group` is optional. An unknown group returns 400 Problem Details `validation_failed` naming `group`.
- Produces: `NetWorthRepository.history(UUID userId, String currency, LocalDate from, LocalDate anchor, int step, String group)`. A null group means all.
- Produces: `NetWorthService.history(UUID userId, NetWorthRange range, String group)`. Its last point is the group's live total from `netWorth(userId)`, or the overall total when the group is null.

- [ ] **Step 1: Write the failing tests.** In `NetWorthRepositoryTest`, seed snapshots for a cash account, a card debt, a mortgage, and a debt with a null `debt_type`. Then:
  - `historyForCreditCardsCountsOnlyCards`: every day's value is minus the card balance.
  - `historyForLoansIncludesDebtWithNoType`.
  - `historyWithNoGroupIsUnchanged`: same values as before.
  - In `NetWorthControllerTest`, add `unknownGroupIsValidationFailed`.
- [ ] **Step 2: Run them and see them fail.** Run `./mvnw -q test -Dtest='NetWorthRepositoryTest,NetWorthControllerTest'`.
- [ ] **Step 3: Implement the filter.**
  - Add one parameterized predicate to HISTORY that computes the group in SQL from `a.kind` and `a.debt_type`, with the same rule as `AccountGroups.of`. For example, `(cast(:group as text) is null or <group expression> = :group)`, where the group expression is a `case` over kind and debt_type.
  - Keep the rule's two copies in sync with a test that runs every `AccountKind` × `DebtType` (plus null) through both the SQL and `AccountGroups.of`.
  - Validate `group` against `AccountGroups.KEYS` in the controller.
- [ ] **Step 4: Run `./mvnw -q verify`.** Expected: exit 0.
- [ ] **Step 5: Commit** as `feat(networth): filter net worth history by account group`.

### Task 3: Account actions on Account detail

**Files:**
- Create: `frontend/src/features/accounts/AccountActions.tsx`
- Modify: `features/accounts/AccountCard.tsx` (AccountRow uses AccountActions until Task 4 deletes the file), `features/accounts/AccountDetailPage.tsx:291-294` (remove the "Account settings" link and render `<AccountActions account={data} />` in the header), `features/accounts/text.ts`
- Test: `features/accounts/AccountDetailPage.test.tsx`

**Interfaces:**
- Produces: `AccountActions({ account }: { account: Account })`. It renders, for one account:
  - the AccountMenu: rename, edit details, close or reopen, delete, Show for a hidden account;
  - the ManualBalanceForm for a hand-entered account that's open;
  - the "same account?" question when `possibleDuplicate` is set;
  - the APR prompt when `needsApr` is set;
  - all their dialogs.
  These move unchanged from `AccountRow`.

- [ ] **Step 1: Write the failing tests** in `AccountDetailPage.test.tsx`:
  - `detailHasTheAccountMenu`: a "More actions for <name>" button (the AccountMenu's existing label) opens a menu with Rename.
  - `manualAccountShowsTheBalanceField`.
  - `duplicateQuestionIsOnDetail`: an account with `possibleDuplicate` shows the two answer buttons. Use the labels from `text.card` that AccountRow uses today.
  - `noAccountSettingsLink`: no link to `/accounts?account=`.
- [ ] **Step 2: Run** `cd frontend && npx vitest run src/features/accounts/AccountDetailPage.test.tsx`. Expected: FAIL.
- [ ] **Step 3: Extract `AccountActions`** from `AccountRow`, and use it in both places.
- [ ] **Step 4: Run** `npx vitest run && npx tsc -b && npm run lint`. Expected: pass.
- [ ] **Step 5: Commit** as `feat(web): manage an account from its own page`.

### Task 4: Institutions in Settings

**Files:**
- Modify: `frontend/src/app/pages/SettingsPage.tsx`, `app/pages/SettingsRoute.tsx`, `app/pages/text.ts`, `lib/connection-link.ts`
- Delete: `features/accounts/AccountList.tsx`, `features/accounts/AccountCard.tsx`, along with `groupAccounts`/`AccountGroup` in `features/accounts/api.ts` if nothing else uses them
- Modify: `app/pages/AccountsPage.tsx` (drop the By bank branch, ItemLimitCard and the connection cards; Task 5 rebuilds the page)
- Test: `app/pages/SettingsPage.test.tsx` (new), `app/pages/AccountsPage.test.tsx`

**Interfaces:**
- Consumes: `ConnectionCard({ connection, children })`, `ItemLimitCard({ used, limit })`, `useConnections()` from `features/connections`, and `useAccounts()` from `features/accounts`.
- Produces: Settings has a section `<section id="institutions" aria-labelledby=…>` titled "Institutions". It contains one ConnectionCard per connection, including connections with no accounts. Each card's children are its accounts' names and balances as links to `/accounts/<id>`. It also contains the ItemLimitCard when `itemLimit != null`.
- Produces: `connectionHref(id)` returns `/settings#connection-<id>`.
- Produces: SettingsRoute stops redirecting `#connection-` to `/accounts`. `?add=` still redirects to `/accounts`.

- [ ] **Step 1: Write the failing tests:**
  - `settingsListsEachBankLogin`: with two mocked connections, there are two cards and a Reconnect button for the one with `needs_reconnect`.
  - `connectionWithNoAccountsStillHasACard`.
  - `connectionHrefPointsAtSettings`.
  - `settingsAnchorStaysOnSettings`: `/settings#connection-c1` renders Settings.
- [ ] **Step 2: Run them and see them fail.**
- [ ] **Step 3: Implement.** Move the "connection with no accounts" logic from AccountsPage into SettingsPage. Delete the dead files.
- [ ] **Step 4: Run** `npx vitest run && npx tsc -b && npm run lint`. Expected: pass.
- [ ] **Step 5: Commit** as `feat(web): move bank connections to settings`.

### Task 5: The Accounts page, like Monarch

**Files:**
- Move: `features/home/NetWorthChart.tsx` and its test to `components/NetWorthChart.tsx`. Move `features/home/chart-index.ts` and its test to `lib/chart-index.ts`. The chart's text moves with it as `netWorthChartText` in `components/NetWorthChart.tsx`.
- Move: `useNetWorthHistory` and `HistoryRange` from `features/home/api.ts` to `lib/net-worth.ts`, with a new optional `group`.
- Create: `features/accounts/AccountSections.tsx`, `features/accounts/AccountsSummary.tsx`, `features/accounts/HiddenAndClosed.tsx`, `features/accounts/accounts-filter.ts` (+ `.test.ts`)
- Delete: `features/accounts/AccountsByType.tsx`, `features/accounts/accounts-view.ts` (+ test). `AccountGroupCard.tsx` becomes the section body in `AccountSections`; keep its row and status logic.
- Modify: `app/pages/AccountsPage.tsx`, `features/home/HomePage.tsx` (new imports), `features/accounts/text.ts`
- Test: `app/pages/AccountsPage.test.tsx`, `features/accounts/accounts-filter.test.ts`

**Interfaces:**
- Consumes: Task 1's group keys, Task 2's `group` parameter, Task 3's `AccountActions` (not used here; rows link to detail), and Task 4's empty By bank.
- Produces:
  - `useNetWorthHistory(range: HistoryRange, group?: string)`, with query key `[...netWorthQueryKey, "history", range, group ?? "all"]`.
  - `parseAccountsFilter(search): string | null`: a valid group key or null.
  - `withAccountsFilter(search, group: string | null): URLSearchParams`, using URL key `type`.
- Layout, top to bottom (two columns from 1200px, with the summary in the right column; one column below that):
  1. Header: "Accounts" and the Connect button, as today.
  2. A net worth card: the total and this week's change (the `/net-worth` response); a type filter (SegmentedControl, or a select at phone width) with All plus the five groups; NetWorthChart for the chosen range and group.
  3. Sections: one per group with accounts or an Add button. The header is a button with `aria-expanded`, the group name, the account count and the server subtotal, and an Add button beside it. All sections start open. With a filter on, only that group's section shows.
  4. Summary (right column): "Assets" (cash, investments, property) and "Liabilities" (credit cards, loans), each group with its server subtotal. Groups with no accounts are left out.
  5. "Hidden and closed" (collapsed by default, shown only when there are any): accounts from `useAccounts()` with `hidden` or `closedOn`, each a link to `/accounts/<id>` with a "Hidden" or "Closed" label.
- Redirects:
  - `?account=<id>` replaces the URL with `/accounts/<id>`.
  - `?view=bank` replaces it with `/settings#institutions`.
  - A `#connection-<id>` hash replaces it with `/settings#connection-<id>`.
  - `?add=` behaves as today and keeps `type`.

- [ ] **Step 1: Write the failing tests:**
  - `accounts-filter.test.ts`: defaults to null; an unknown value is null; `type=loans` is `"loans"`; writing null removes `type`; writing keeps other params.
  - `AccountsPage.test.tsx`:
    - `showsNetWorthAndASectionPerType`: the total is shown, and there are "Cash" and "Loans" section buttons with `aria-expanded="true"`.
    - `filterNarrowsChartAndList`: choose "Loans"; the URL is `?type=loans`; the history fetch URL contains `group=loans`; the "Cash" section is gone.
    - `sectionCollapses`.
    - `summarySplitsAssetsAndLiabilities`.
    - `hiddenAndClosedAreReachable`.
    - `accountParamRedirectsToDetail`.
    - `viewBankRedirectsToSettings`.
    - `addParamOpensThePopUpOnceAndKeepsType`.
- [ ] **Step 2: Run them and see them fail.**
- [ ] **Step 3: Move the chart and hook.** Update HomePage's imports. Home still shows 30D/YTD/1Y/All with no filter.
- [ ] **Step 4: Build the page,** then delete `AccountsByType` and `accounts-view`.
- [ ] **Step 5: Run** `npx vitest run && npx tsc -b && npm run lint && npm run build`. Expected: pass. Also run `npx prettier --check src`.
- [ ] **Step 6: Commit** as `feat(web): lay out accounts like monarch`.

### Task 6: Browser check with the maintainer

- [ ] Restart the backend on this branch, then check:
  - Home: net worth, the chart, Road to Legend.
  - Accounts: every filter, collapsing sections, Add buttons, the summary, Hidden and closed.
  - Account detail: the menu, the balance field, the duplicate question.
  - Settings: Institutions, Reconnect.
  - Old links.
  - Phone width, light and dark, keyboard only.
- [ ] Record look decisions in `docs/design.md`, Screen 5, and commit as `docs(plan): record the accounts browser check`.
