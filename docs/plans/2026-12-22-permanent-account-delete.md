# Permanent Account Delete Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Any account can be deleted permanently from its own page: the account, its transactions, and its balance history are removed. A deleted linked account never comes back on sync. Disconnecting a bank gains a third choice: delete its accounts permanently.

**Architecture:**
- `AccountService.delete` drops today's limits (manual accounts only, at most one real balance). The deletion runs in one database transaction:
  1. Record the months the account's transactions touch.
  2. For a linked account, write a tombstone row (`deleted_provider_accounts`) so sync skips that provider account from then on.
  3. Delete the account row. Existing foreign keys cascade to transactions, snapshots, transfer suggestions, and plan links. They set null on goal links, the linked loan, possible duplicates, and the other half of a matched transfer.
  4. Publish `AccountDeleted(userId, months)`. Before commit, `categories` recomputes those months of `monthly_totals`. After commit, `AccountsChanged` re-evaluates the rank, as every account change already does.
- Disconnect's `accounts` parameter accepts `delete` alongside `keep` and `close`.
- The frontend's Delete is always in the account menu. The dialog asks you to type the account's name before it deletes.

**Tech Stack:** Spring Boot 4, Java 25, `JdbcClient`, Flyway, Spring Modulith events, Testcontainers; React 19, TypeScript, TanStack Query, Vitest.

**Spec:** `docs/design.md`. The maintainer decided on Dec 22, 2026 to make account deletion permanent. Task 1 records the rules below in design.md (Screen 5 and a dated entry). Deleting an account removes its transactions and balance history permanently. Disconnecting offers to keep the accounts as static (hand-entered) or delete them permanently.

## Global Constraints

- Work on branch `feature/permanent-account-delete`, created from `main` (59b94d5), in the main checkout.
- Schema changes are a new Flyway file: `V33__deleted_provider_accounts.sql` (V32 is taken by the saved-reports work on `feature/reports-page`, PR #69; merge this after #69, or renumber if V32 hasn't run anywhere shared). Never edit an existing migration. Migrations only grant to the app role, as the others do (ADR 0015).
- Every query is scoped to `user_id` and parameterized. Every new or changed SQL statement runs in a test against real Postgres.
- Rank history (`rank_history`) is never rewritten. Past ranks stay as they were earned, and only today's evaluation sees the deletion.
- After a delete, `monthly_totals` must equal what a full recompute would give for every affected month. Never sum all history per request.
- A transfer whose other half is deleted keeps its transfer category. It never becomes spending or income.
- `ModularityTest` must pass. `accounts` must not call into `categories`; the recompute is an event listener in `categories`.
- API stays under `/api/v1/`. Errors are RFC 9457 Problem Details. Regenerate `api-schema.d.ts` with gen:api against :8081. Never hand-edit it.
- Copy: the menu item is "Delete". The dialog title is "Delete {name}?". The body is "This permanently deletes {name}, its transactions, and its balance history. Your net worth chart will no longer include it. Your past ranks stay as they were. This can't be undone." For a linked account, add "It won't come back when {institution} syncs." The confirm field is labeled "Type {name} to confirm", and the button is "Delete permanently". The button stays disabled until the typed text equals the name exactly (case-sensitive, trimmed).
- The disconnect dialog has three choices: "Keep its accounts (they become hand-entered)" (the default), "Keep them and mark them closed", and "Delete its accounts permanently". The last one shows the same can't-be-undone line, plus the list of the accounts that will be deleted.
- Conventional Commits with no Claude attribution lines.

## Review Focus

1. **A sync that runs after a delete** must not recreate the account or import its transactions, including an initial sync already in progress when the delete commits. The delete takes the same per-connection lock that disconnect uses (`lockForSync`), and sync checks the tombstone inside that lock. Task 2 tests it.
2. **Deleting one half of a matched transfer:** the other half keeps its transfer category, stays out of spending and income, and its month's `monthly_totals` don't change. Task 1 tests it.
3. **Accounts other rows point at:** a property whose linked loan is deleted, a goal linked to the deleted account, the emergency-fund account, and the account a possible duplicate points at. Each must stay valid. The FKs set null; the plan and the "same account?" question must cope. Task 1 tests the goal and duplicate cases.
4. **Deleting the last account on a connection** leaves the connection in place. It still counts toward Plaid's item limit, and Settings still shows its card ("No accounts"). Task 2 tests that sync keeps skipping.
5. **Typing the name:** surrounding spaces are trimmed, and case is not ignored. Names with emoji or accents compare exactly. Task 3 tests it.

---

### Task 1: Delete any account permanently (backend)

**Files:**
- Create: `backend/src/main/resources/db/migration/V33__deleted_provider_accounts.sql`, `accounts/AccountDeleted.java`, `categories/AccountDeletedListener.java`
- Modify: `accounts/AccountService.java:478-515` (`delete`, `canDelete`), `accounts/AccountRepository.java:734-741` (`delete`, plus `transactionMonths` and `tombstone`), `accounts/AccountResponse.java` (`canDelete` stays and is always true; note it in the doc comment)
- Modify: `docs/design.md`, Screen 5 and a Dec 22 entry "Permanent account delete", with the rules in this plan's Global Constraints
- Test: `accounts/AccountServiceTest` (or the existing delete tests: find them with `grep -rn "canDelete\|delete(" backend/src/test`), `categories/AccountDeletedListenerTest`, `accounts/AccountRepositoryTest`

**Interfaces:**
- Produces: the migration creates `deleted_provider_accounts(user_id uuid not null references users(id), connection_id uuid not null references connections(id), provider_account_id text not null, deleted_at timestamptz not null default now(), primary key (connection_id, provider_account_id))`, with an index on `(user_id)` and grants as in the other migrations.
- Produces: `public record AccountDeleted(UUID userId, Set<YearMonth> months)` in `accounts`.
- Produces: `AccountRepository.transactionMonths(UUID userId, UUID accountId): Set<YearMonth>`, `AccountRepository.tombstone(UUID userId, UUID connectionId, String providerAccountId)`, and `AccountRepository.isTombstoned(UUID userId, UUID connectionId, String providerAccountId): boolean`.
- Produces: `AccountService.delete(UUID userId, UUID id)`. It works for every account, open or closed, manual or linked, and returns 404 for another user's account. A linked account takes the connection's sync lock first.

- [ ] **Step 1: Write the failing tests:**
  - `aManualAccountWithHistoryIsDeleted`: its snapshots and transactions are gone, and net worth history no longer includes it.
  - `aLinkedAccountIsDeletedAndTombstoned`.
  - `deletingRecomputesThatMonthsTotals`: `monthly_totals` for the touched months equal a fresh `recompute`.
  - `theOtherHalfOfATransferStaysATransfer`: its category kind is still transfer, `transfer_pair_id` is null, and its month's totals are unchanged.
  - `aGoalLinkedToTheAccountBecomesUnlinked`.
  - `aPossibleDuplicateOfTheAccountIsNoLongerAsked`.
  - `rankHistoryIsUnchanged`.
  - `anotherUsersAccountIsNotFound`.
- [ ] **Step 2: Run them and see them fail.** Run `cd backend && ./mvnw -q test -Dtest='Account*Test,AccountDeletedListenerTest'`.
- [ ] **Step 3: Implement.** The listener is `@TransactionalEventListener(phase = BEFORE_COMMIT)`, like `networth/AccountsMergedListener`, and calls `MonthlyTotalsRepository.recompute(userId, months)`. Also publish `AccountsChanged(userId)` so ranks re-evaluate after commit. If the account is the source of derived history (`DerivedHistory`), nothing else is needed: its rows cascade.
- [ ] **Step 4: Run** `./mvnw -q verify`. Expected: exit 0, and ModularityTest passes.
- [ ] **Step 5: Commit** as `feat(accounts): delete any account permanently` and `docs(plan): record permanent account delete`.

### Task 2: Sync skips deleted accounts, and disconnect can delete

**Files:**
- Modify: the sync code that creates or updates provider accounts and imports transactions (find it with `grep -rn "findByProviderAccount\|insertLinked" backend/src/main/java/com/rankedfinance/sync`). Also `sync/ConnectionService.java:181-230` (`disconnect`) and `sync/ConnectionController.java:72-83`.
- Test: the existing sync tests that use the fake `DataProvider` (find them next to `ConnectionSyncer`), `sync/ConnectionControllerTest`, `sync/ConnectionServiceTest`.

**Interfaces:**
- Consumes: `AccountRepository.isTombstoned`, and `AccountService.delete`, or a repository-level method the service shares that runs inside an existing transaction and lock.
- Produces: `DELETE /api/v1/connections/{id}?accounts=keep|close|delete`. Anything else returns 400 `validation_failed` naming `accounts`, with the detail "Use keep, close, or delete."
- Produces: `ConnectionService.disconnect(UUID userId, UUID connectionId, DisconnectAccounts mode)`, where `enum DisconnectAccounts { KEEP, CLOSE, DELETE }` replaces the boolean.

- [ ] **Step 1: Write the failing tests:**
  - `syncSkipsATombstonedAccount`: the fake provider still returns the account and its transactions. After sync, there's no account row and no transactions for it, and the other accounts sync normally.
  - `deleteWaitsForARunningSync`: a delete started while the connection is locked for sync completes after it, and the next sync doesn't recreate the account. Use the existing lock test pattern, if there is one; otherwise assert on the lock being taken.
  - `disconnectWithDeleteRemovesEveryAccount`: the accounts, transactions, and snapshots are gone, `monthly_totals` are recomputed, and the connection is marked removed.
  - `unknownAccountsModeIsValidationFailed`.
- [ ] **Step 2: Run them and see them fail.**
- [ ] **Step 3: Implement.** The tombstone check sits where sync decides to insert or update an account, and wherever transactions are matched to accounts by provider account id. For `DELETE`, disconnect at the provider first, exactly as today, then delete each account inside the same transaction.
- [ ] **Step 4: Run** `./mvnw -q verify`. Expected: exit 0. Run gen:api against :8081 and commit the change if the schema changed.
- [ ] **Step 5: Commit** as `feat(sync): skip deleted accounts and delete them on disconnect`.

### Task 3: Delete from Account detail, and the disconnect choice (frontend)

**Files:**
- Modify: `frontend/src/features/accounts/AccountActions.tsx:19-34` (`menuActions`: always offer `delete`), `features/accounts/DeleteAccountDialog.tsx`, `features/accounts/text.ts`
- Modify: `features/connections/DisconnectDialog.tsx`, `features/connections/api.ts` (the disconnect mutation's `accounts` value), `features/connections/text.ts`
- Test: `features/accounts/DeleteAccountDialog.test.tsx` (new or existing), `features/accounts/AccountDetailPage.test.tsx`, `features/connections/DisconnectDialog.test.tsx`

**Interfaces:**
- Consumes: `DELETE /api/v1/accounts/{id}` (unchanged path) and `DELETE /api/v1/connections/{id}?accounts=delete`.
- After a successful delete, the cache refreshes every key a delete affects: accounts, account health, net worth (with its history), ranks, plan, connections, and the report and money keys that read transactions. Look at `invalidateAccounts` in `features/accounts/api.ts` and `lib/categories.ts` to find the transaction-derived keys, and add them.

- [ ] **Step 1: Write the failing tests:**
  - `deleteIsInTheMenuForAnAccountWithHistory`.
  - `deleteIsInTheMenuForALinkedAccount`.
  - `confirmStaysDisabledUntilTheNameMatches`: "savings" doesn't match "Savings", and " Savings " does.
  - `linkedAccountWarnsItWontComeBack`.
  - `deleteFromDetailLandsOnAccounts`: the existing test still passes.
  - `disconnectOffersDeleteAndListsTheAccounts`: choosing it sends `accounts=delete`.
- [ ] **Step 2: Run them and see them fail.**
- [ ] **Step 3: Implement.**
- [ ] **Step 4: Run** `cd frontend && npx vitest run && npx tsc -b && npm run lint && npx prettier --check src && npm run build`. Expected: pass.
- [ ] **Step 5: Commit** as `feat(web): delete an account permanently from its page`.

### Task 4: Browser check with the maintainer

- [ ] Run the backend from this branch, then check:
  - Delete a hand-entered account with history.
  - Delete a linked Sandbox account, then let a sync run; it must not come back.
  - Disconnect with each of the three choices.
  - Check the net worth chart, Reports, and Money after a delete.
  - Keyboard only, at phone width.
- [ ] Record any look decisions in `docs/design.md` and commit as `docs(plan): record the account delete browser check`.
