# Accounts Page and Add-Account Pop-Up Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Split "Settings & accounts" into an Accounts page (a fifth sidebar item) and a Settings page (behind the gear). Add a Wealthfront-style pop-up, opened from Home's card links and from the Accounts page, that links a bank with Plaid or adds an account manually without leaving the page.

**Architecture:**
- **Routes.** `/accounts` renders today's page, renamed `AccountsPage`. `/settings` renders a new small `SettingsPage`, and it redirects old `?add=` and `#connection-` URLs to `/accounts`.
- **The Plaid flow becomes a hook.** Its logic moves out of `ConnectBankButton` into a hook the connections feature owns, `useBankLink()`.
- **The pop-up is composed in `app/`.** An app-level provider (`app/add-account/AddAccountProvider.tsx`, mounted in `AppShell`) combines that hook with the accounts feature's manual form.
- **How features reach it.** Features can't import `@/app`, so they open the pop-up through a context defined in `lib/add-account.ts`.

**Tech Stack:** React 19, React Router 8, TanStack Query, Tailwind v4, `lucide-react`, `react-plaid-link` (already used by `PlaidLinkOpener`), and Vitest with Testing Library and `user-event`. Frontend only, so no backend change.

**Spec:** `docs/superpowers/specs/2026-12-10-accounts-page-and-add-account-dialog-design.md`. Read its "Settled details" section; those are binding.

## Global Constraints

- **Feature folders never import each other, and never import `@/app`** (Oxlint `no-restricted-imports` in `frontend/.oxlintrc.json`). Code shared across features goes in `@/components` or `@/lib`. A new `app/` file may import any feature.
- **Navigation order:** Home, Plan, Money, **Accounts**, Ranks. Accounts is `{ to: "/accounts", label: "Accounts", icon: Wallet }` in `app/shell/nav.ts`, and the phone menu reads the same list.
- **Page titles:** the Accounts page is titled "Accounts", and the Settings page "Settings". The gear (`app/shell/HeaderIcons.tsx`) keeps pointing at `/settings`.
- **Pop-up copy:**
  - Title by kind: cash → "Add a cash account", investment → "Add an investment", debt → "Add a liability", none → "Add an account".
  - Option 1: **Link with Plaid** / "Connect your bank securely. Balances and transactions update on their own."
  - Option 2: **Add manually** / "Enter the account and its balance yourself. You update it when it changes."
- **Without Plaid** (`connections.data?.plaidConfigured` false), `openAddAccount` opens the manual form directly.
- **Item limit:** when `itemLimit != null && itemsUsed >= itemLimit`, the Plaid option is disabled and shows `text.limit.used(itemsUsed, itemLimit)` from `features/connections/text.ts`. Add manually still works.
- **After a successful exchange,** the net-worth query (`netWorthQueryKey` in `lib/query-keys.ts`) is also invalidated, so Home's total and cards refresh.
- **Old URLs:**
  - `/settings?add=<kind>` → `/accounts?add=<kind>`
  - `/settings#connection-<id>` → `/accounts#connection-<id>`
  - `/accounts?add=<kind>` opens the pop-up on that kind, then removes `add` (replace, not push).
- **Links that now go to `/accounts`:** `lib/connection-link.ts` (`connectionHref`), `features/connections/PlaidOAuthPage.tsx` (`SETTINGS`), and the two `/settings` links in `features/accounts/AccountDetailPage.tsx`.
- **The pop-up** uses the existing `components/Modal` (it provides the focus trap, Escape and focus return). The two options are `<button>`s, each with a visible label and description, and visible focus. It fits a 360 px screen.
- **UI copy** lives in one place per folder: `features/*/text.ts`, and `app/add-account/text.ts` for the pop-up.
- **No new dependencies.** Prettier formats, Oxlint lints, and both must be clean.

## Review Focus

1. **Opening the pop-up while a Plaid link is already in flight** (a double click on "Link with Plaid", or opening it again from another card). Only one link-token request goes out, and a second pop-up can't start a parallel flow. Pinned by `bankLinkStartsOnce` (Task 2) and `plaidOptionDisabledWhileLinking` (Task 3).
2. **A link-token request that fails** (Plaid misconfigured, or the server refuses at the item limit). The error shows inside the pop-up, and the pop-up stays open. Pinned by `linkTokenErrorShowsInThePopUp` (Task 3).
3. **An old bookmark to `/settings?add=debt`** lands on Accounts with the pop-up open on Liabilities, and a refresh doesn't reopen it. Pinned by `settingsAddRedirects` (Task 1) and `addParamOpensThePopUpOnce` (Task 4).
4. **The rank warning's reconnect link** (`/accounts#connection-<id>`) still scrolls to and focuses that bank's card. Pinned by the updated `Ladder.test.tsx` href and `settingsHashRedirects` (Task 1).
5. **Plaid not configured.** Every entry point goes straight to the manual form on the right kind, and nothing tries to create a link token. Pinned by `withoutPlaidOpensTheManualForm` (Task 3).

---

### Task 1: Accounts and Settings pages, nav, redirects, and moved links

**Files:**
- Move and rename: `frontend/src/app/pages/SettingsAccountsPage.tsx` → `frontend/src/app/pages/AccountsPage.tsx` (export `AccountsPage`). Leave its `?add=` handling as is for now; Task 4 replaces it.
- Create: `frontend/src/app/pages/SettingsPage.tsx`, `frontend/src/app/pages/text.ts`
- Modify:
  - `frontend/src/app/router.tsx`
  - `frontend/src/app/shell/nav.ts`
  - `frontend/src/lib/connection-link.ts`
  - `frontend/src/features/connections/PlaidOAuthPage.tsx`
  - `frontend/src/features/accounts/AccountDetailPage.tsx`
  - `frontend/src/features/accounts/text.ts`: `page.title` becomes "Accounts", and the "Settings & accounts" wording in it goes away.
  - `frontend/src/features/home/AccountGroupCard.tsx`: its link becomes `/accounts?add=...`. Task 4 turns it into a button.
  - `frontend/src/features/ranks/Ladder.test.tsx`: the expected href becomes `/accounts#connection-c1`.
- Test: `frontend/src/app/routes.test.tsx` (new). Render with `createMemoryRouter(routes, { initialEntries })`, stubbing the API calls the shell makes, following `app/App.test.tsx`.

**Interfaces:**
- Produces: route `/accounts` → `AccountsPage`; route `/settings` → `SettingsRoute`, which redirects or renders `SettingsPage`.
- `connectionHref(id)` returns `/accounts#connection-<id>`.

**Page details:**
- **`SettingsPage`:**
  - heading "Settings"
  - the paragraph "More settings are on the way: about you, appearance, time zone, and AI."
  - a line "Looking for your accounts? They're on the Accounts page.", where "Accounts page" is a `Link` to `/accounts`
- **`SettingsRoute`:** reads `useLocation()`. If the search has `add`, or the hash starts with `#connection-`, it returns `<Navigate replace to={"/accounts" + search + hash} />`. Otherwise it renders `<SettingsPage />`.

- [ ] **Step 1: Write the failing tests** in `routes.test.tsx`:
  - `settingsAddRedirects`: the `/settings?add=debt` entry ends at pathname `/accounts` with search `?add=debt`.
  - `settingsHashRedirects`: `/settings#connection-c1` ends at `/accounts` with hash `#connection-c1`.
  - `settingsShowsTheSettingsPage`: `/settings` shows the heading "Settings" and a link named "Accounts page" with `href="/accounts"`.
  - `accountsIsInTheNav`: on `/`, the navigation has links in order Home, Plan, Money, Accounts, Ranks, and Accounts has `href="/accounts"`.
  - `accountsShowsTheAccountsPage`: `/accounts` shows a heading containing "Accounts".

  Also update `Ladder.test.tsx`'s expected href.

- [ ] **Step 2: Run them to verify they fail**

Run: `cd frontend && npx vitest run src/app/routes.test.tsx src/features/ranks/Ladder.test.tsx`
Expected: FAIL. There's no `/accounts` route, and the href is still `/settings…`.

- [ ] **Step 3: Implement it.** Do the rename, routes, nav item, `SettingsPage`/`SettingsRoute`, moved links and copy. Update the doc comment at the top of `AccountsPage` and `connection-link.ts`, which still say "Settings page".

- [ ] **Step 4: Run the full frontend checks**

Run: `cd frontend && npx vitest run && npx tsc --noEmit -p . && npm run format && npm run lint`
Expected: all pass, no lint warnings. Grep `frontend/src` for `"/settings` and confirm the only matches are the gear link, the route and the redirect.

- [ ] **Step 5: Commit**

```bash
git add -A frontend/src
git commit -m "feat(web): split accounts into its own page and add a settings page"
```

### Task 2: `useBankLink`, the Plaid flow as a hook

**Files:**
- Create: `frontend/src/features/connections/use-bank-link.tsx`
- Modify:
  - `frontend/src/features/connections/ConnectBankButton.tsx`: uses the hook. Its behavior is unchanged for now, and Task 4 removes the menu.
  - `frontend/src/features/connections/api.ts`: `useExchange`'s `onSuccess` also invalidates `netWorthQueryKey`.
- Test: `frontend/src/features/connections/use-bank-link.test.tsx`

**Interfaces:**
- Produces:

  ```ts
  export function useBankLink(): {
    start: () => void;              // asks for a link token, then opens Plaid Link
    busy: boolean;                  // token request, Link open, or exchange running
    error: string | null;           // messageFor(...) text, or errorMessages.link_failed
    clearError: () => void;
    element: ReactNode;             // <PlaidLinkOpener/> while Link is open, plus
                                    // <ReviewLinkedAccountsDialog/> after an exchange; render it once
  };
  ```

  The logic comes straight from today's `ConnectBankButton`, including the `busy` guard (`if (busy) return`), `saveLinkSession` / `clearLinkSession`, and `toExchangeRequest`.

- [ ] **Step 1: Write the failing tests.** Render a tiny component that calls the hook, shows `error`, and has a button calling `start`. Stub `fetch` the way `AddManualAccountDialog.test.tsx` does, with the CSRF cookie set. The tests:
  - `bankLinkStartsOnce`: hold the link-token POST open and click `start` twice. Exactly one request to the link-token endpoint. Use the path `useCreateLinkToken` calls, read from `api.ts`.
  - `linkTokenErrorIsReported`: the link-token POST returns a 503 problem. `error` equals `messageFor` of that problem, and `busy` is false again.
  - `exchangeRefreshesNetWorth`: call the exchange mutation's `onSuccess` path. You can drive `useExchange` directly with a `QueryClient` spy. `netWorthQueryKey` is invalidated.

  Don't test Plaid Link itself. `PlaidLinkOpener` wraps `react-plaid-link`, so mock that module in the test the way any existing test does, or leave the token step out.

- [ ] **Step 2: Run them to verify they fail**

Run: `cd frontend && npx vitest run src/features/connections/use-bank-link.test.tsx`
Expected: FAIL, because the module isn't found.

- [ ] **Step 3: Implement the hook and switch `ConnectBankButton` to it.** The button keeps rendering its error and the hook's `element`.

- [ ] **Step 4: Run the full frontend checks**

Run: `cd frontend && npx vitest run && npx tsc --noEmit -p . && npm run format && npm run lint`
Expected: all pass.

- [ ] **Step 5: Commit**

```bash
git add -A frontend/src/features/connections
git commit -m "refactor(web): move the plaid link flow into a reusable hook"
```

### Task 3: The add-account pop-up and its provider

**Files:**
- Create:
  - `frontend/src/lib/add-account.ts`
  - `frontend/src/app/add-account/AddAccountProvider.tsx`
  - `frontend/src/app/add-account/AddAccountDialog.tsx`
  - `frontend/src/app/add-account/text.ts`
- Modify: `frontend/src/app/shell/AppShell.tsx`, so `AddAccountProvider` wraps the shell's content.
- Test: `frontend/src/app/add-account/AddAccountDialog.test.tsx`

**Interfaces:**
- Produces in `lib/add-account.ts`:

  ```ts
  export type AddAccountKind = "cash" | "investment" | "debt";
  export const AddAccountContext: React.Context<((kind?: AddAccountKind) => void) | null>;
  export function useAddAccount(): (kind?: AddAccountKind) => void; // throws if no provider
  ```

- **The provider** holds `{ open: boolean; kind?: AddAccountKind; manual: boolean }`. It renders:
  - `AddAccountDialog` while open and not manual
  - `AddManualAccountDialog` (from `@/features/accounts/AddManualAccountDialog`, with `initialKind={kind ?? "cash"}`) while manual
  - the `useBankLink().element`, always
- **`openAddAccount(kind)`:** when `plaidConfigured` is false (from `useConnections()`), it sets `manual: true` directly.
- **The dialog's Plaid option:**
  - calls `bankLink.start()`; the pop-up closes once the token request succeeds (Link opens)
  - stays open with `bankLink.error` shown when the request fails
  - is disabled while `bankLink.busy` or at the item limit (limit text shown under it)

- [ ] **Step 1: Write the failing tests.** Render `AddAccountProvider` around a test button that calls `useAddAccount()("debt")`. Stub `fetch` for `GET` connections (`plaidConfigured`, `itemLimit`, `itemsUsed`, empty `connections`) and the link-token POST. The tests:
  - `opensTitledForTheKind`: dialog heading "Add a liability", with buttons "Link with Plaid" and "Add manually".
  - `manualOpensTheFormOnTheKind`: click "Add manually". The manual form shows with Liabilities, the debt kind, selected. Assert on the form's kind control the way `AddManualAccountDialog.test.tsx` does.
  - `withoutPlaidOpensTheManualForm`: `plaidConfigured: false`, open. The manual form shows directly, with no "Link with Plaid" and no link-token request.
  - `linkTokenErrorShowsInThePopUp`: the link-token POST returns 503. An alert shows inside the dialog, and "Link with Plaid" is visible again.
  - `plaidOptionDisabledWhileLinking`: hold the link-token POST open and click "Link with Plaid". The button is disabled, and one request was sent.
  - `plaidDisabledAtTheItemLimit`: `itemLimit: 10, itemsUsed: 10`. "Link with Plaid" is disabled, the text "10 of 10" is visible (use the actual `text.limit.used` output), and "Add manually" is enabled.
  - `escapeCloses`: open, press Escape. No dialog.

- [ ] **Step 2: Run them to verify they fail**

Run: `cd frontend && npx vitest run src/app/add-account/AddAccountDialog.test.tsx`
Expected: FAIL, because the module isn't found.

- [ ] **Step 3: Implement it.** Do `lib/add-account.ts`, the provider, the dialog and the copy, and mount the provider in `AppShell`. Each option is a full-width button with a 36 px icon tile (`Landmark` for Plaid, `PencilLine` for manual) and a `ChevronRight` at the end.

- [ ] **Step 4: Run the full frontend checks**

Run: `cd frontend && npx vitest run && npx tsc --noEmit -p . && npm run format && npm run lint`
Expected: all pass. The lint is the boundary check: `lib/add-account.ts` imports nothing from features.

- [ ] **Step 5: Commit**

```bash
git add -A frontend/src/lib/add-account.ts frontend/src/app
git commit -m "feat(web): add a pop-up to link a bank or add an account by hand"
```

### Task 4: Open the pop-up from Home and Accounts, and update the design doc

**Files:**
- Modify:
  - `frontend/src/features/home/AccountGroupCard.tsx`: the cash, investments and liabilities link becomes a `<button>` with the same text and class, calling `useAddAccount()(addKinds[key])`. Type `addKinds` as `Record<string, AddAccountKind>`. Property cards keep `onAddAsset`.
  - `frontend/src/app/pages/AccountsPage.tsx`: the Connect button calls `useAddAccount()()`. Replace the `?add=` handling with an effect that calls `openAddAccount(kind)` once, then `setParams({}, { replace: true })`. The page no longer renders `AddManualAccountDialog` itself.
  - `frontend/src/features/connections/ConnectBankButton.tsx`: becomes a plain button, with no Bank/Manual menu, that calls an `onClick` prop. Or delete it and render the button in `AccountsPage`, whichever leaves less code. Its label copy stays.
  - `docs/design.md`. Record the split (decided Dec 10, 2026):
    - in "V1 is a desktop web app with six pages…", the page list now has Accounts and Settings
    - item 5 "Settings & accounts (behind the gear)" becomes an Accounts page (sidebar) plus a Settings page (gear)
    - "Navigation": five sidebar items, Home, Plan, Money, Accounts, Ranks
    - every other "Settings & accounts" mention becomes "Accounts", where it's about accounts
    - a bullet describing the add-account pop-up and its three entry points
  - `CLAUDE.md` "Design tokens": "Sticky sidebar (Home, Plan, Money, Ranks)" becomes "(Home, Plan, Money, Accounts, Ranks)".
- Test: `frontend/src/app/pages/AccountsPage.test.tsx` (new) and `frontend/src/features/home/AccountGroupCard.test.tsx` (new). Render `AccountGroupCard` inside a test `AddAccountContext.Provider` whose value is a `vi.fn()`.

**Interfaces:**
- Consumes: `useAddAccount`, `AddAccountKind` and `AddAccountContext` (Task 3); `AccountsPage` (Task 1).

- [ ] **Step 1: Write the failing tests:**
  - `AccountGroupCard.test.tsx`, `cardLinkOpensThePopUpOnItsKind`: clicking "+ Add a liability" on the liabilities card calls the context function with `"debt"`. Clicking "+ Add a cash account" on the cash card calls it with `"cash"`. Neither card is a link anymore: no link named that.
  - `AccountsPage.test.tsx`:
    - `connectOpensThePopUp`: clicking "Connect an account" calls the context function with no kind.
    - `addParamOpensThePopUpOnce`: rendered at `/accounts?add=investment`, the context function is called once with `"investment"`, and the location's search is empty afterwards.

  Stub the page's API calls as the routes test does.

- [ ] **Step 2: Run them to verify they fail**

Run: `cd frontend && npx vitest run src/features/home/AccountGroupCard.test.tsx src/app/pages/AccountsPage.test.tsx`
Expected: FAIL. The cards are still links, and the page still opens its own form.

- [ ] **Step 3: Implement the wiring, then edit `docs/design.md` and `CLAUDE.md`.**

- [ ] **Step 4: Run the full frontend checks**

Run: `cd frontend && npx vitest run && npx tsc --noEmit -p . && npm run format && npm run lint`
Expected: all pass.

- [ ] **Step 5: Check it in the browser.** Start the backend and `npm run dev`. Check:
  - On Home, "+ Add a cash account" opens the pop-up. "Add manually" shows the form on Cash, and saving it adds the account to the Cash card without leaving Home.
  - "Link with Plaid" (with Sandbox keys set) opens Plaid Link. The review dialog appears over Home after linking, and Home's total updates.
  - The sidebar shows Accounts. The gear opens Settings.
  - At 360 px wide the pop-up fits and the phone menu lists Accounts.

  If the backend can't run, say so in the report.

- [ ] **Step 6: Commit**

```bash
git add -A frontend/src docs/design.md CLAUDE.md
git commit -m "feat(web): open the add-account pop-up from home and the accounts page"
```
