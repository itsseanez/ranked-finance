# Accounts Panel Like Sure Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** The accounts panel gets Sure's details: a sliding hide arrow, a 30-day line and percent on every account and group, a "+ New account" button with Expand all / Collapse all, a "+ New …" button per group, and a two-step add pop-up.

**Architecture:**
- A new `GET /api/v1/net-worth/sparklines` in the `networth` package returns 31 daily points and a server-computed percent per visible account and per group. The percent and series-filling logic are pure classes; two SQL reads on `balance_snapshots` feed them.
- The frontend reads it with `useSparklines()` under `netWorthQueryKey` and draws an inline-SVG `Sparkline`. The add pop-up gains a type-list step in front of today's "Link with Plaid / Add manually" step.

**Tech Stack:** Java 25, Spring Boot 4, `JdbcClient`, JUnit + Testcontainers (`@JdbcTest`, `@WebMvcTest`); React 19, TypeScript, TanStack Query, Tailwind v4, Vitest + Testing Library.

**Spec:** `docs/superpowers/specs/2026-12-22-panel-like-sure-design.md`, approved Dec 22, 2026. Read it, including "Calls made after the builder check", before any task. It builds on `docs/superpowers/specs/2026-12-22-sure-style-shell-design.md`.

## Global Constraints

- Branch `feature/accounts-by-type`, more commits, same PR. Conventional Commits, no Claude attribution lines, never `--no-verify`, never commit `backend/mvnw.cmd`, `build/`, or `docs/plans/2026-12-22-permanent-account-delete.md`.
- Money is `BigDecimal` / strings with two decimals on the wire; the percent is a string with one decimal (`"-24.0"`), or `null`. Nothing is summed or divided in the browser.
- Period: the last 30 days in the user's time zone, 31 daily points from today − 30 through today; the last point is today's live balance.
- Percent: `(last − first) / |first| × 100`, `RoundingMode.HALF_UP` to one decimal. `null` when fewer than two points, or `first` is zero and `last` isn't. Both zero → `"0.0"`.
- Account series: each account `/api/v1/net-worth` lists (visible, open), its own balance in its own currency, raw (debts positive). A missing day carries the previous day forward; days before the first snapshot are left out.
- Group series: per group per day, the sum of raw (positive, debts too) balances of the accounts `/history` counts (`counted_accounts`, home currency, not closed that day), ending with today's live sum of the same accounts' raw balances. One query for all groups. Group keys and order: cash, investments, credit_cards, loans, property.
- Every query is scoped by `user_id` and parameterized; every SQL statement runs in a `@JdbcTest` against real Postgres. API types are regenerated with `npm run gen:api` (backend on :8081), never hand-edited.
- Frontend: feature folders never import each other; `lib/` and `components/` never import features or `app/`. UI text in the feature's `text.ts` (or the shared component's own text file). `localStorage` in try/catch. Keyboard-usable with visible focus; color never the only signal.
- Exact copy:
  - Hide/show: "Hide accounts", "Show accounts".
  - Button row: All "New account", Assets "New asset", Debts "New debt"; "Expand all", "Collapse all".
  - Per-group: "New cash account", "New investment", "New credit card", "New loan", "New property".
  - Pop-up step 1 titles: "New account", "New asset", "New debt". Rows: Assets "Cash", "Investment", "Property", "Vehicle", "Other asset"; Debts "Credit card", "Loan". Step 2 title: "How would you like to add it?"; its options stay "Link with Plaid" and "Add manually". Back button: "Back".
  - Row accessible name: "<name>, <balance>, up|down <n>% in 30 days" (omit the trend part when the percent is null; "no change in 30 days" for zero).
- Sizes: sparkline 32×20px; panel 300px; hide animation `transition-[width] duration-200 ease-out motion-reduce:transition-none`.
- Colors: up is `text-gain` and down is `text-debt` for assets, swapped for debt groups/accounts (credit_cards, loans); zero `text-muted`.
- Backend verify: `cd backend && ./mvnw spotless:apply && ./mvnw test`. Frontend verify: `cd frontend && npm run format && npx vitest run && npx tsc -b && npm run lint && npx prettier --check src && npm run build`.

## Review Focus

1. **A brand-new account** (one snapshot, today only): one point, percent null, the row shows no line and no percent, no crash. Task 1 and Task 3 test it.
2. **A non-home-currency account**: its own row line in its own currency; it's not in any group series (as `/history`). Task 2 tests it.
3. **A hidden or closed account** never appears in the sparklines response. Task 2 tests it.
4. **Day boundaries in the user's time zone**: a user in `America/Vancouver` at 23:30 local on Dec 22 gets a series ending Dec 22, not Dec 23. Task 2 tests it with a fixed `Clock`.
5. **The add pop-up reached by `?add=cash` or Settings → Institutions** still lands on "How would you like to add it?" with no Back button. Task 4 tests it.

---

### Task 1: Sparkline math (pure)

**Files:**
- Create: `backend/src/main/java/com/rankedfinance/networth/Sparklines.java`
- Test: `backend/src/test/java/com/rankedfinance/networth/SparklinesTest.java`

**Interfaces:**
- Produces:
  - `static String Sparklines.percent(List<BigDecimal> points)`: the Global Constraints rule; returns `null` or a one-decimal string.
  - `static List<BigDecimal> Sparklines.fill(LocalDate from, LocalDate to, NavigableMap<LocalDate, BigDecimal> snapshots, BigDecimal live)`: daily values from the first snapshot date on or after `from` (or the last snapshot before `from`, carried in as the `from` value) through `to − 1`, carrying forward gaps, then `live` as the value for `to`. Empty map and null `live` → empty list.

- [ ] **Step 1: Write the failing tests** (plain JUnit, no Spring):
  - `risingIsPositive`: `[100.00, 112.30]` → `"12.3"`.
  - `fallingIsNegative`: `[3100.00, 2356.00]` → `"-24.0"`.
  - `debtPaidDownIsNegative`: `[3000.00, 2000.00]` → `"-33.3"`.
  - `flatIsZero`: `[50.00, 50.00]` → `"0.0"`.
  - `firstZeroIsNull`: `[0.00, 10.00]` → `null`.
  - `bothZeroIsZero`: `[0.00, 0.00]` → `"0.0"`.
  - `negativeFirstUsesAbsolute`: `[-200.00, -100.00]` → `"50.0"`.
  - `roundsHalfUp`: `[1000.00, 1000.50]` → `"0.1"` (0.05 rounds up).
  - `onePointIsNull`: `[5.00]` → `null`.
  - `fillCarriesForwardGaps`: from Dec 1 to Dec 4, snapshots `{Nov 28: 10, Dec 2: 20}`, live 30 → `[10, 20, 20, 30]`.
  - `fillStartsAtFirstSnapshotWhenAccountIsNew`: from Dec 1 to Dec 4, `{Dec 3: 7}`, live 8 → `[7, 8]`.
  - `fillWithOnlyLiveIsOnePoint`: empty map, live 5 → `[5]`.
- [ ] **Step 2: Run** `cd backend && ./mvnw test -Dtest=SparklinesTest`. Expected: compile failure (class missing).
- [ ] **Step 3: Implement** `Sparklines` as a final class with the two static methods.
- [ ] **Step 4: Run** the same command. Expected: PASS.
- [ ] **Step 5: Commit** `feat(networth): add sparkline percent and fill math`.

### Task 2: The sparklines endpoint

**Files:**
- Modify: `backend/src/main/java/com/rankedfinance/networth/NetWorthRepository.java` (two queries), `NetWorthService.java` (`sparklines(UUID)`), `NetWorthController.java` (`@GetMapping("/sparklines")`).
- Create: `SparklinesResponse.java` (records `SparklinesResponse(LocalDate from, LocalDate to, List<AccountSparkline> accounts, List<GroupSparkline> groups)`, `AccountSparkline(UUID accountId, List<String> points, String percent)`, `GroupSparkline(String key, List<String> points, String percent)`).
- Modify: `frontend/src/lib/api-schema.d.ts` via `npm run gen:api` only.
- Test: `NetWorthRepositoryTest.java` (it already runs the SQL through `NetWorthService` under `@JdbcTest` with a fixed `Clock`; add the service-level cases there too, or in a sibling `NetWorthSparklinesTest.java` with the same `@Import` and `Config`), `NetWorthControllerTest.java`.

**Interfaces:**
- Consumes: `Sparklines.percent`, `Sparklines.fill` (Task 1).
- Produces: `GET /api/v1/net-worth/sparklines` → `SparklinesResponse`; generated TS type `components["schemas"]["SparklinesResponse"]`.
- Repository: `Map<UUID, NavigableMap<LocalDate, BigDecimal>> accountSnapshots(UUID userId, LocalDate from, LocalDate to)` (also returns each account's last snapshot before `from`, for carry-in; one query, e.g. a `union all` with `distinct on (account_id)`), and `Map<String, NavigableMap<LocalDate, BigDecimal>> groupDays(UUID userId, String currency, LocalDate from, LocalDate to)` (one query reusing `GROUP_SQL`, raw balances, `group by date, group key`).

- [ ] **Step 1: Write the failing tests:**
  - `@JdbcTest accountSnapshotsReadsTheRangeAndOneCarryIn`: snapshots Nov 1, Nov 20, Dec 5 for one account; range Nov 22–Dec 22 → `{Nov 20, Dec 5}`. Another user's account is absent.
  - `@JdbcTest groupDaysSumsRawBalancesPerGroup`: a card at 3000 and another at 1000 on Dec 1 → `credit_cards` Dec 1 = `4000.00` (positive); a CAD account under a USD home is absent; a closed account stops on its close date.
  - `sparklinesListOnlyVisibleOpenAccounts` (service): a hidden and a closed account aren't in `accounts`.
  - `sparklinesEndOnTheUsersToday`: fixed `Clock` at 2026-12-23T07:30Z with zone `America/Vancouver` → `to` = 2026-12-22, `from` = 2026-11-22.
  - `aNewAccountHasOnePointAndNoPercent`.
  - `groupLiveSumUsesRawBalances`: the last `credit_cards` point equals the sum of today's card balances, positive.
  - `@WebMvcTest sparklinesReturnsTheShape`: 200, `$.accounts[0].percent` is `"-24.0"`, `$.groups[*].key` in server order.
- [ ] **Step 2: Run** `./mvnw test -Dtest='NetWorthRepositoryTest,NetWorthControllerTest,NetWorthSparklines*'`. Expected: FAIL.
- [ ] **Step 3: Implement.** The service reuses `netWorth(userId)`'s visible/open/counted rules (extract a helper if needed, no copy of the loop) and `today(userId)`.
- [ ] **Step 4: Check the plan** on the demo seed: `./mvnw test -Dtest=DemoSeederFullSizeTest -Ddemo.fullSize=true` prints plans; add the two queries to what it explains. Expected: index scans on `balance_snapshots_user_date`. Add a Flyway migration only if a sequential scan shows.
- [ ] **Step 5: Run** the backend verify. Expected: PASS. Then regenerate types: start the backend on :8081 and run `cd frontend && npm run gen:api`.
- [ ] **Step 6: Commit** `feat(networth): add 30-day sparklines for accounts and groups` (backend + regenerated schema).

### Task 3: Lines and percents in the panel

**Files:**
- Modify: `frontend/src/lib/net-worth.ts` (`useSparklines`), `features/accounts/AccountRow.tsx`, `features/accounts/AccountsPanel.tsx` (group headers), `features/accounts/text.ts`.
- Create: `frontend/src/components/Sparkline.tsx` (+ `sparkline-text.ts` if it holds text), `frontend/src/lib/percent.ts` (`formatPercent(value: string, locale?: string): string`).
- Test: `components/Sparkline.test.tsx` (only behavior: null percent, color class swap), `lib/percent.test.ts`, `features/accounts/AccountsPanel.test.tsx` additions.

**Interfaces:**
- Consumes: `SparklinesResponse` (Task 2).
- Produces:
  - `useSparklines(): UseQueryResult<Sparklines>`, key `[...netWorthQueryKey, "sparklines"]`.
  - `Sparkline({ points, percent, debt }: { points: string[]; percent: string | null; debt: boolean })`: `aria-hidden` SVG polyline 32×20 plus the percent text; renders nothing when `points.length < 2`.
  - `formatPercent("-24.0")` → `"-24.0%"`, `formatPercent("12.3")` → `"12.3%"` (no plus), via `Intl.NumberFormat(locale, { style: "percent", minimumFractionDigits: 1, maximumFractionDigits: 1 })` on `value / 100`.

- [ ] **Step 1: Write the failing tests:**
  - `formatsPercentWithOneDecimalAndNoPlus`.
  - `rowShowsTheServersPercent`: sparklines mock gives a1 `"-24.0"` → the a1 row shows "-24.0%" and its link name is "Checking, $3,100.00, down 24.0% in 30 days".
  - `debtDownIsGain`: a card with `"-33.3"` → percent has `text-gain`; a cash account with `"-33.3"` → `text-debt`.
  - `newAccountShowsNoLine`: one point, null percent → no percent text, no svg.
  - `groupHeaderShowsItsLine`: `credit_cards` group `"5.0"` → header shows "5.0%".
  - `sparklinesFailingLeavesBalances`: sparklines 500 → balances still render, no percent.
  - `panelAndSparklinesShareTheNetWorthKey`: invalidating `netWorthQueryKey` refetches `/api/v1/net-worth/sparklines`.
- [ ] **Step 2: Run** `cd frontend && npx vitest run src/features/accounts src/components/Sparkline.test.tsx src/lib/percent.test.ts`. Expected: FAIL.
- [ ] **Step 3: Implement.** Row layout per spec: name left; right column balance, then `flex justify-end gap-1` line + percent (`font-mono text-xs`). Nothing per-row while loading.
- [ ] **Step 4: Run** the frontend verify. Expected: PASS.
- [ ] **Step 5: Commit** `feat(web): show 30-day lines and percents in the accounts panel`.

### Task 4: The two-step add pop-up

**Files:**
- Modify: `frontend/src/lib/add-account.ts`, `app/add-account/AddAccountProvider.tsx`, `app/add-account/AddAccountDialog.tsx`, `app/add-account/text.ts`, `features/accounts/AddAssetDialog.tsx` (open on a given tab, optional name placeholder), `app/pages/SettingsAccountsPage.tsx` (its add button opens the type list).
- Test: `app/add-account/AddAccountDialog.test.tsx`, `app/pages/SettingsAccountsPage.test.tsx`, `app/pages/AccountsRedirect.test.tsx` (unchanged behavior check).

**Interfaces:**
- Produces:
  - `type AddAccountPreset = { liability?: "card" | "loan"; chooseType?: "all" | "asset" | "debt" }`. `openAddAccount(undefined, { chooseType })` opens step 1; any call without `chooseType` behaves as today (step 2).
  - `AddAssetContext` value becomes `(options?: { tab?: "home" | "other"; namePlaceholder?: string }) => void`; `useAddAsset()` returns it.
- Step 1 rows map: Cash → step 2 kind "cash"; Investment → "investment"; Credit card → "debt" + `{ liability: "card" }`; Loan → "debt" + `{ liability: "loan" }`; Property → asset dialog `{ tab: "home" }`; Vehicle → `{ tab: "other", namePlaceholder: "Car" }`; Other asset → `{ tab: "other" }`. Asset rows close the pop-up first; only one `Modal` is ever open.

- [ ] **Step 1: Write the failing tests:**
  - `chooseTypeAllListsSevenTypesInOrder`: title "New account"; buttons Cash, Investment, Property, Vehicle, Other asset, Credit card, Loan.
  - `chooseTypeDebtListsOnlyDebts`: title "New debt"; Credit card, Loan.
  - `cashGoesToHowWouldYouLikeToAddItWithBack`: click Cash → heading "How would you like to add it?", focus on it, "Back" returns to the list.
  - `creditCardPresetsTheCard`: Credit card → Add manually → the manual form's debt type is card.
  - `vehicleOpensTheOtherTabWithCarPlaceholder`.
  - `addParamStillOpensStepTwoWithoutBack` (Review Focus 5): `?add=cash` → "How would you like to add it?", no "Back".
  - `institutionsButtonStillOpensStepTwo`.
  - `settingsAccountsButtonOpensTheTypeList`.
- [ ] **Step 2: Run** `npx vitest run src/app/add-account src/app/pages`. Expected: FAIL.
- [ ] **Step 3: Implement.** Step state lives in `AddAccountProvider`; `AddAccountDialog` renders step 1 or step 2 inside the same `Modal`, moving focus to the step heading on change.
- [ ] **Step 4: Run** the frontend verify. Expected: PASS.
- [ ] **Step 5: Commit** `feat(web): add a type list in front of the add pop-up`.

### Task 5: Button row, Expand all, per-group add, and the hide arrow

**Files:**
- Modify: `features/accounts/AccountsPanel.tsx`, `features/accounts/panel-state.ts` (`setAll(keys: string[], closed: boolean)`), `features/accounts/text.ts`, `app/shell/TopBar.tsx`, `app/shell/AppShell.tsx` and/or `app/shell/SidePanel.tsx`, `docs/design.md` (panel section, Screen 5).
- Test: `features/accounts/AccountsPanel.test.tsx`, `features/accounts/panel-state.test.ts`, `app/shell/AppShell.test.tsx`.

**Interfaces:**
- Consumes: `openAddAccount(undefined, { chooseType })`, `useAddAsset()({ tab })` (Task 4); `onAddStart` (closes the phone sheet, existing).
- Produces: `useClosedGroups(): [Set<string>, (key: string) => void, (keys: string[], closed: boolean) => void]`.
- The panel's hide button is inside `AccountsPanel`'s header only when an `onHide` prop is passed (the shell passes it on desktop, not in the phone sheet). The top bar shows "Show accounts" (`ChevronsRight`) only while hidden.

- [ ] **Step 1: Write the failing tests:**
  - `newButtonLabelFollowsTheTab`: All "New account", Assets "New asset", Debts "New debt"; clicking on Debts calls `openAddAccount(undefined, { chooseType: "debt" })`.
  - `expandAllOpensEveryGroupThenCollapseAllClosesThem`: one group closed → "Expand all" opens all, label becomes "Collapse all"; click → all closed; survives a remount.
  - `expandAllHiddenWithNoGroups`.
  - `eachOpenGroupEndsWithItsAddButton`: Cash group has "New cash account" → `openAddAccount("cash")`; Credit cards "New credit card" → `openAddAccount("debt", { liability: "card" })`; Property "New property" → `useAddAsset()({ tab: "home" })`. A closed group shows no add button.
  - `addButtonsCloseThePhoneSheetFirst` (existing behavior kept for the new buttons).
  - `hideArrowSlidesThePanelAway`: desktop, click "Hide accounts" in the panel → panel column has `w-0` and `inert`, the top bar shows "Show accounts" with `aria-expanded="false"`; click it → `w-[300px]`; remembered after remount.
  - `hiddenPanelTakesNoFocus`: while hidden, Tab from the top bar never lands inside the panel.
- [ ] **Step 2: Run** `npx vitest run src/features/accounts src/app/shell`. Expected: FAIL.
- [ ] **Step 3: Implement.** The panel column stays mounted and animates width (`overflow-hidden`, `inert` when hidden); the arrow icon rotates 180° with `transition-transform duration-200 motion-reduce:transition-none`. Remove "Add asset" menu and "Add debt" button. Update `docs/design.md`.
- [ ] **Step 4: Run** the frontend verify. Expected: PASS.
- [ ] **Step 5: Commit** `feat(web): new account button, expand all, and per-group add like sure` and `docs(plan): record the sure-like panel`.

### Task 6: Browser check with the maintainer

Folded into the shell plan's Task 5 check: also check the lines and percents against Account detail's chart on the demo seed, the hide animation, the pop-up steps by keyboard, phone width, light and dark.
