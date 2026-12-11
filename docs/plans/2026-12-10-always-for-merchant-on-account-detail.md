# "Always Do This" on Account Detail Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** After a category change on an Account detail row, offer "Always do this" for that merchant.

**Architecture:**
- **One new component.** The category cell of an Account detail row (picker, error line and the new prompt) moves out of `TransactionList.tsx` into `features/accounts/TransactionCategory.tsx`, so it can be tested on its own.
- **One prompt at a time.** `TransactionList` holds which row is prompted, as `promptedId: string | null`.
- **No backend change.** "Always do this" re-sends the same category with `alwaysForMerchant: true` through the existing `useSetCategory()`.

**Tech Stack:** React 19, TanStack Query, Vitest + Testing Library + `user-event`.

**Spec:** `docs/superpowers/specs/2026-12-10-always-for-merchant-on-account-detail-design.md`

## Global Constraints

- **When the prompt shows:** only after a successful change, on a row whose `merchantKey` isn't blank. It reads `Do this for every “<name>”?` with an **Always do this** button and a **✕** button labelled `Dismiss`. `<name>` is the row's displayed name: the merchant, or else the description.
- **After Always do this succeeds:** the prompt turns into `Done: every “<name>” is now <category name>.`
- **On failure:** the existing error line (`messageFor(error)`) shows.
- **While the request runs:** the button is disabled.
- **Only one prompt, on the last-changed row.** It goes away when another row changes, on ✕, or when the row unmounts (virtualized).
- **Accessibility:** the prompt line has `role="status"`, and the buttons are real `<button>`s with visible focus (`focus-visible:outline-accent`).
- **Copy:** all text lives in `features/accounts/text.ts` under `transactions`.
- No backend change and no new dependencies.

## Review Focus

1. **A row with no merchant key** (a blank `merchantKey`). No prompt appears, so it can't trigger the API's "no merchant" error. Pinned by `noPromptWithoutAMerchantKey`.
2. **A category change that fails.** No prompt appears; only the error line shows. Pinned by `noPromptWhenTheChangeFails`.
3. **Always do this fails.** The error line shows, and the prompt stays so you can retry. Pinned by `alwaysFailureShowsTheErrorAndKeepsThePrompt`.
4. **A double click on Always do this.** It sends one request, because the button is disabled while the request runs. Pinned by `alwaysSendsOneRequest`.
5. **Changing a second row** moves the prompt there. Pinned by `secondRowChangeMovesThePrompt`.

---

### Task 1: Prompt "Always do this" after a change

**Files:**
- Create: `frontend/src/features/accounts/TransactionCategory.tsx`
- Test: `frontend/src/features/accounts/TransactionCategory.test.tsx`
- Modify: `frontend/src/features/accounts/TransactionList.tsx`. `Row` renders `<TransactionCategory>` instead of the inline `CategorySelect` and error block; the list holds `promptedId`.
- Modify: `frontend/src/features/accounts/text.ts`. Add to `transactions`:
  - `alwaysPrompt: (name) => \`Do this for every “${name}”?\``
  - `always: "Always do this"`
  - `dismiss: "Dismiss"`
  - `alwaysDone: (name, category) => \`Done: every “${name}” is now ${category}.\``

**Interfaces:**
- Produces: `TransactionCategory`, with these props:
  - `row: TransactionRow`
  - `categories: CategoryGroup[]`
  - `prompted: boolean`
  - `onChanged: () => void`, called after a successful change
  - `onDismiss: () => void`
- Consumes: `CategorySelect` (unchanged props), `useSetCategory()` from `@/lib/categories`, and `messageFor` from `@/lib/errors`.
- Getting the category name for the done message: look up `row.categoryKey` in `categories` after the refetch. Or keep the name of the category just picked, which is simpler: store it when you pick.

- [ ] **Step 1: Write the failing tests** in `TransactionCategory.test.tsx`

Stub `fetch` the same way as `AddManualAccountDialog.test.tsx`: record every call, and return 200 with the row as JSON for `PATCH /api/v1/transactions/t1/category`. Wrap in a `QueryClientProvider`.

Fixture:
- the row: `{ id: "t1", merchant: "AUTOMATIC PAYMENT - THANK", merchantKey: "AUTOMATIC PAYMENT - THANK", categoryKey: "debt.personal_loan", ... }`
- the categories:
  - `transfer` (Transfers), with `transfer.card_payment` (Credit card payment) and `transfer.between_accounts`
  - `debt` (Debt payments), with `debt.personal_loan` (Personal loan)

A harness in the test renders the component, or two of them for the last test, sharing `promptedId` state the way `TransactionList` does.

| test | does | asserts |
|---|---|---|
| `promptsAfterAChange` | pick Transfers → Credit card payment | one PATCH with `{categoryKey:"transfer.card_payment", alwaysForMerchant:false}`; status text `Do this for every “AUTOMATIC PAYMENT - THANK”?` |
| `alwaysSendsTheSameCategoryWithAlways` | after the change, click **Always do this** | second PATCH body `{categoryKey:"transfer.card_payment", alwaysForMerchant:true}`; status text `Done: every “AUTOMATIC PAYMENT - THANK” is now Credit card payment.` |
| `alwaysSendsOneRequest` | after the change, double-click **Always do this** | exactly one PATCH with `alwaysForMerchant:true` |
| `dismissHidesThePromptWithoutARequest` | after the change, click **Dismiss** | no status text; only the first PATCH was sent |
| `noPromptWithoutAMerchantKey` | row with `merchantKey: ""`; pick a category | no "Do this for every" text |
| `noPromptWhenTheChangeFails` | PATCH returns 409 problem JSON; pick a category | an alert shows; no "Do this for every" text |
| `alwaysFailureShowsTheErrorAndKeepsThePrompt` | first PATCH 200, second 409 | an alert shows; the prompt text is still present |
| `secondRowChangeMovesThePrompt` | two rows (t1 and t2, different merchants); change t1, then t2 | the prompt names only t2's merchant |

- [ ] **Step 2: Run them to verify they fail**

Run: `cd frontend && npx vitest run src/features/accounts/TransactionCategory.test.tsx`
Expected: FAIL, because the module isn't found.

- [ ] **Step 3: Implement `TransactionCategory` and wire it into `TransactionList`**

- Use `mutate` with `onSuccess` to call `onChanged` (and to record the picked category's name), because the prompt depends on that one call succeeding.
- When the prompt is shown, the **Always do this** button calls `mutate({ id, categoryKey: picked, alwaysForMerchant: true })` and is disabled while `isPending`.
- Keep the done state in local component state, cleared when `prompted` turns false.

- [ ] **Step 4: Run the tests, the full frontend suite, and the checks**

Run: `cd frontend && npx vitest run && npx tsc --noEmit -p . && npm run format && npm run lint`
Expected: all pass, with no lint warnings.

- [ ] **Step 5: Commit**

```bash
git add frontend/src/features/accounts
git commit -m "feat(web): offer always do this after changing a category on account detail"
```
