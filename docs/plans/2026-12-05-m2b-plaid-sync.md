# Milestone 2b: Plaid sync behind the provider interface — Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** The owner links Sandbox banks through Plaid Link. Accounts, balances, liabilities, and transactions then sync from verified webhooks through a `sync_jobs` queue. Broken logins are fixed through Link update mode. A linked account can replace a matching manual one without double counting.

**Architecture:** `sync/` defines the `DataProvider` interface (ADR 0007), and `sync/plaid` implements it by calling Plaid's JSON API with Spring's `RestClient` instead of the SDK (ADR 0018). Every Plaid value is converted at that boundary: the sign is flipped so positive means money in (ADR 0019), money is rounded `HALF_EVEN` to cents, subtypes are mapped to `AccountKind`, and masks are checked. Webhooks are verified and turned into `ProviderEvent`s, and each "new data" event queues at most one `sync_jobs` row per connection. A worker claims rows with `SKIP LOCKED`, and `ConnectionSyncer` runs one full sync under a `FOR UPDATE` lock on the connection row (ADR 0020). Nothing outside `sync/` sees a Plaid type. Everything else reads `connections`, `accounts`, `transactions`, and `balance_snapshots`.

**Tech Stack:** as in M2a, plus Spring's `RestClient` and `MockRestServiceServer`, Nimbus JOSE + JWT (Apache-2.0) for webhook signatures, `@Scheduled` for the worker, and `react-plaid-link` (MIT) on the frontend. `cloudflared` delivers webhooks in dev.

**Testing:** follow the Testing section of `CLAUDE.md`. Test first for money conversion, webhook verification, the subtype map, the APR rule, duplicate matching, pending-to-posted replacement, the cursor and lock rules, the backoff schedule, reconnect status, and no tokens in logs. Nothing else gets tests: layout, plumbing, and copy are checked by running the app. Every SQL statement runs against real Postgres in at least one test. Mock Plaid only at the `DataProvider` interface, or at HTTP with `MockRestServiceServer` inside `sync/plaid`'s own tests.

**Spec:** `docs/design.md` (Constraints, Sync, Data sources, Data model, How the numbers are read, all updated Dec 5, 2026). `docs/adr/0007-swappable-data-providers.md`. `docs/spikes/2026-12-05-plaid-sandbox.md`, which has the shapes, codes, and Sandbox ids used here. The grill decisions of Nov 28 and Dec 5, 2026, recorded in design.md and in this plan.

## Global Constraints

- **Plaid: Sandbox only.** `PLAID_ENV=production` refuses to start unless `PLAID_ALLOW_PRODUCTION=true`.
- **Banned calls:** `/transactions/refresh` and `/accounts/balance/get` never appear in `src/main` (a test checks this). Sandbox tooling uses `/sandbox/transactions/create`.
- **Signs and rounding:** positive means money in, flipped from Plaid in `sync/plaid` only. Debt balances stay positive. Money is rounded `HALF_EVEN` to 2 decimals at the boundary and never later. APRs are rounded `HALF_EVEN` to 3 decimals (`numeric(6,3)`).
- Plaid dates (`date`, `authorized_date`) are `LocalDate`s with no time-zone conversion. "Today" (for snapshots, closing dates) is the owner's zone from the injected `Clock`.
- **Secrets:** Plaid's client id and secret go in the `PLAID-CLIENT-ID` / `PLAID-SECRET` headers, never in a body or a log. Access tokens are stored only through `TokenCipher`. `ProviderCredential.toString()` and `PlaidProperties.toString()` redact. Plaid's `error_message` never reaches our problem details; map `error_code` to our `ErrorCode`.
- Every query takes the user id and filters on it. Two exceptions, both in `ConnectionRepository`: `findByExternalId` (a webhook carries only Plaid's id; the row then supplies the user id) and `dueForCatchUp` (a background job for every connection).
- **Matching:** matching is by provider id only (accounts, transactions, pending to posted), never by amount, date, or description. A duplicate match only ever asks, never merges on its own.
- **Counting:** an account with `possible_duplicate_of` set doesn't count. M3 and M4 read totals from the `counted_accounts` view, never from `accounts` directly. Hidden is still display-only.
- Error codes are append-only (ADR 0014). New ones: `provider_not_configured` (404), `connection_limit_reached` (409), `duplicate_connection` (409), `provider_unavailable` (503), `link_failed` (502).
- **New environment variables:**
  - `PLAID_CLIENT_ID`, `PLAID_SECRET`: Plaid is configured only when both are set.
  - `PLAID_ENV` (`sandbox` by default, or `production`) and `PLAID_ALLOW_PRODUCTION`.
  - `PLAID_WEBHOOK_URL`: required when Plaid is configured.
  - `PLAID_REDIRECT_URI`: optional; needed for OAuth institutions.
  - `PLAID_ITEM_LIMIT`: optional.

  `ENCRYPTION_KEY` becomes required when Plaid is configured.
- **Keys:** the Sandbox keys live in `~/.plaid-sandbox.env`. Load them with `set -a; source ~/.plaid-sandbox.env; set +a` in your own terminal. Never paste them into a chat or a Claude Code `!` command.
- **No CSP header exists yet.** When one is added (deploy checklist), it must allow `https://cdn.plaid.com` in `script-src` and `frame-src`.

## Review Focus

1. **A webhook arrives for an Item we just removed, or never had.** The response must be `200` with nothing written and no id in the log, or Plaid retries forever. Pinned in Task 7: `webhookForAnUnknownItemIsOkAndIgnored`.
2. **A sync fails halfway, after accounts were written but before transactions finished.** No account, snapshot, transaction, or cursor change may survive. Otherwise the next run skips the missing pages. Pinned in Task 6: `failedRunChangesNothing`.
3. **The owner renames a linked account or changes its kind, and the next sync arrives.** Both changes must survive. Pinned in Task 6: `ownerNameAndKindSurviveASync`.
4. **A card is overpaid, so Plaid reports a negative `current` for a debt.** It's stored as-is (a negative debt is a credit), never flipped and never rejected. Pinned in Task 5: `negativeDebtBalanceIsKept`.
5. **Two syncs of one connection start at once** (a webhook job and a reconnect). The second must wait for the first and then run from the cursor the first one saved. Pinned in Task 6: `secondSyncWaitsForTheFirst`.

---

## File Structure

New and changed paths only.

```
docs/adr/0018-plaid-over-http.md  0019-amount-sign-convention.md  0020-sync-jobs.md

backend/src/main/java/com/rankedfinance/
  accounts/   Account.java (mask + new fields)  DuplicateAccountMatcher.java  AccountRepository.java
              AccountMerge.java  AccountHealth.java  AccountService.java  AccountController.java
              SameAsRequest.java  (request/response records gain the new fields)
  sync/       DataProvider.java  ProviderCredential.java  ConnectMode.java  NewConnection.java
              ProviderAccount.java  ProviderTransaction.java  TransactionBatch.java  ProviderEvent.java
              ProviderException.java
              Connection.java  ConnectionRepository.java  TransactionRepository.java  SyncJobRepository.java
              LinkedAccountPlanner.java  ConnectionSyncer.java  SyncOutcome.java
              SyncBackoff.java  SyncWorker.java  WebhookController.java  WebhookEvents.java
              DuplicateItemCheck.java  ConnectionService.java  ConnectionController.java  (records)
  sync/plaid/ PlaidProperties.java  PlaidConfig.java  PlaidClient.java  PlaidApiException.java
              PlaidUnavailableException.java  PlaidJson.java (request/response records)
              PlaidMoney.java  PlaidAccountKinds.java  PlaidMasks.java  PlaidLiabilities.java
              PlaidTransactions.java  PlaidWebhookVerifier.java  PlaidVerificationKeys.java
              PlaidWebhookParser.java  PlaidDataProvider.java
  errors/ErrorCode.java  config/SecurityConfig.java  config/SchedulingConfig.java
backend/src/main/resources/db/migration/V7__account_mask.sql  V8__provider_sync.sql
backend/src/test/resources/plaid/*.json      fixtures shaped like the spike's responses, values made up
backend/src/test/java/com/rankedfinance/sync/plaid/SandboxTool.java   Sandbox-only helper (Task 11)

frontend/src/
  features/connections/    new feature: api.ts text.ts ConnectionCard.tsx ConnectBankButton.tsx
                           ReviewLinkedAccountsDialog.tsx DisconnectDialog.tsx ItemLimitCard.tsx PlaidOAuthPage.tsx
  features/accounts/       badges and the Last 4 field
  app/pages/SettingsAccountsPage.tsx, app router (adds /plaid/oauth), .oxlintrc.json (new feature override)
```

---

### Task 1: `last4` becomes `mask`, and the linked-account matching rule

**Files:**
- Create: `V7__account_mask.sql`
- Modify: `accounts/Account.java`, `AccountRepository.java`, `DuplicateAccountMatcher.java`, `CreateManualAccountRequest.java`, `UpdateAccountRequest.java`, `AccountResponse.java`, `AccountService.java`
- Test: `accounts/DuplicateAccountMatcherTest.java`, `AccountRepositoryTest.java`, `AccountControllerTest.java`, `AccountBuilder.java`

**Interfaces:**
- Produces:
  - V7: `alter table accounts rename column last4 to mask`. Then drop the old check (Postgres named it `accounts_last4_check`; confirm with `\d accounts`) and add `check (mask ~ '^[A-Za-z0-9]{1,4}$')`.
  - `Account.mask` replaces `Account.last4`. `AccountResponse` gains `String mask`. `CreateManualAccountRequest` and `UpdateAccountRequest` gain an optional `String mask`, which for manual accounts must be exactly 4 digits (`validation_failed` on field `mask` otherwise). The UI labels it "Last 4".
  - `DuplicateAccountMatcher.matches(candidate, existing)`. Both accounts must have the same kind and be open (unchanged). Then:
    - **Provider vs manual (either order):** the normalized institutions must be equal and non-empty. If both have a mask, the masks must also be equal; if either mask is null, institution and kind are enough.
    - **Provider vs provider:** never a match. Duplicate Items are caught before the exchange (Task 8).
    - **Manual vs manual:** unchanged (institution + mask when both have them, otherwise the name).

- [ ] **Step 1: Write the failing tests.**
  - Matcher: rename `institutionAndLast4Match` to `institutionAndMaskMatch`. Add `linkedMatchesManualByInstitutionAndMask`, `linkedMatchesManualAtTheSameInstitutionWhenAMaskIsMissing`, `linkedWithADifferentMaskDoesNotMatch`, `linkedNeverMatchesManualAtAnotherInstitution`, and `linkedNeverMatchesLinked`.
  - Repository: `letterMaskIsStored` (`"ab12"`), `fiveCharacterMaskIsRejected` (`DataIntegrityViolationException`).
  - Controller: `manualMaskMustBeFourDigits` (`"12a4"` → `400`, `$.errors[0].field == "mask"`).
- [ ] **Step 2: Run them to make sure they fail.** Run: `./mvnw test -Dtest='DuplicateAccountMatcherTest,AccountRepositoryTest,AccountControllerTest'`. Expected: compilation failure (no `mask`).
- [ ] **Step 3: Write V7, rename through the code, and implement the rule.**
- [ ] **Step 4: Run the suite.** Run: `./mvnw spotless:apply && ./mvnw verify`. Expected: all pass. Then `npm run gen:api` with the backend running, and rename the field in `features/accounts`. Add the optional "Last 4" field to the add and edit dialogs (text in `text.ts`).
- [ ] **Step 5: Commit.** `git commit -am "refactor(accounts): rename last4 to mask and match linked accounts by mask"`

### Task 2: Schema and repositories for connections, transactions, and jobs

**Files:**
- Create: `V8__provider_sync.sql`, `sync/Connection.java`, `sync/ConnectionRepository.java`, `sync/TransactionRepository.java`, `sync/SyncJobRepository.java`, `accounts/AccountMerge.java`
- Modify: `accounts/Account.java`, `accounts/AccountRepository.java`
- Test: `sync/ConnectionRepositoryTest.java`, `sync/TransactionRepositoryTest.java`, `sync/SyncJobRepositoryTest.java`, `accounts/AccountMergeTest.java`, `accounts/AccountRepositoryTest.java`

**Interfaces:**
- Produces V8:
  - `connections`:
    - Add `external_id text` (Plaid's `item_id`), `institution_id text`, `sync_cursor text`, `disconnect_at timestamptz`, `new_accounts_available boolean not null default false`, `last_sync_attempt_at timestamptz`.
    - Add `unique (provider, external_id)`.
    - Replace the status check with `('active','needs_reconnect','revoked','removed')`.
  - `accounts`:
    - Add `provider_account_id text`, `raw_type text`, `raw_subtype text`, `kind_confirmed boolean not null default true`, `kind_set_by_owner boolean not null default false`, `closed_by_provider boolean not null default false`, `possible_duplicate_of uuid references accounts(id) on delete set null`, `last_statement_balance numeric(14,2)`, `last_payment_amount numeric(14,2)`, `last_statement_interest numeric(14,2)`.
    - Add `unique (connection_id, provider_account_id)` and `check (source <> 'provider' or provider_account_id is not null)`.
  - `transactions`:
    - Columns: `id uuid primary key`, `user_id uuid not null references users(id)`, `account_id uuid not null references accounts(id) on delete cascade`, `provider_transaction_id text`, `date date not null`, `authorized_date date`, `amount numeric(14,2) not null`, `currency text not null check (currency in ('USD','CAD'))`, `pending boolean not null`, `description text not null`, `merchant text`, `provider_category text`, `created_at timestamptz not null default now()`.
    - `unique (user_id, provider_transaction_id)`.
    - Indexes `(account_id, date desc)` and `(user_id, date desc)`.
  - `sync_jobs`:
    - Columns: `id uuid primary key`, `user_id`, `connection_id uuid not null references connections(id)`, `state text not null check (state in ('queued','running','failed'))`, `attempts int not null default 0`, `run_after timestamptz not null`, `last_error text`, `created_at`.
    - `create unique index sync_jobs_one_queued on sync_jobs (connection_id) where state = 'queued'`.
    - Index `(state, run_after)`.
  - `create view counted_accounts as select * from accounts where possible_duplicate_of is null`. V4's default privileges cover views.
- Produces the Java side. Every method takes `UUID userId` first unless noted.
  - `Account` gains `UUID connectionId, String connectionStatus, String providerAccountId, boolean kindConfirmed, boolean kindSetByOwner, boolean closedByProvider, UUID possibleDuplicateOf, String possibleDuplicateName`. `findAll` and `findById` join `connections` for the status and self-join for the duplicate's name.
  - `record Connection(UUID id, UUID userId, String provider, String externalId, String institutionId, String institutionName, byte[] encryptedCredential, String status, String syncCursor, Instant lastSuccessfulUpdate, Instant disconnectAt, boolean newAccountsAvailable, Instant lastSyncAttemptAt)`. Its `toString()` omits `encryptedCredential`.
  - `ConnectionRepository`:
    - `UUID insert(userId, String provider, String externalId, String institutionId, String institutionName, byte[] encryptedCredential)`
    - `List<Connection> findAll(userId)`, `Optional<Connection> findById(userId, id)`
    - `Optional<Connection> findByExternalId(String provider, String externalId)` (no user id: a webhook carries only Plaid's id)
    - `Optional<Connection> lockForSync(userId, id)` (`select … for update`)
    - `saveSyncResult(userId, id, String cursor, Instant lastSuccessfulUpdate)`: also sets status `active` and clears `disconnect_at`
    - `setStatus(userId, id, String)`, `setDisconnectAt(userId, id, Instant)`, `setNewAccountsAvailable(userId, id, boolean)`, `markSyncAttempt(userId, id, Instant)`
    - `int countAll(userId, String provider)`: every row, removed included
    - `List<Connection> dueForCatchUp(Instant attemptedBefore)`: status `active` or `needs_reconnect`, last attempt null or before the cutoff
  - `TransactionRepository`:
    - `upsert(userId, UUID accountId, ProviderTransaction t)`: `on conflict (user_id, provider_transaction_id) do update`
    - `int deleteByProviderIds(userId, Collection<String>)`
    - `List<StoredTransaction> findByAccount(userId, accountId)`: for tests and M3, with `record StoredTransaction(UUID id, String providerTransactionId, LocalDate date, BigDecimal amount, boolean pending)`
  - `SyncJobRepository`:
    - `enqueue(userId, connectionId, Instant runAfter)`: `insert … on conflict (connection_id) where state = 'queued' do nothing`
    - `Optional<SyncJob> claimNext(Instant now)`: `update sync_jobs set state = 'running' where id = (select id … where state = 'queued' and run_after <= :now order by run_after for update skip locked limit 1) returning *`
    - `record SyncJob(UUID id, UUID userId, UUID connectionId, int attempts)`
    - `complete(UUID jobId)` (deletes), `retry(UUID jobId, int attempts, Instant runAfter, String error)`, `fail(UUID jobId, int attempts, String error)`, `int resetRunning()`
  - `AccountRepository` additions:
    - `Optional<Account> findByProviderAccount(userId, connectionId, providerAccountId)`
    - `List<Account> findByConnection(userId, connectionId)`
    - `UUID insertLinked(userId, NewLinkedAccount)`, with `record NewLinkedAccount(UUID connectionId, String providerAccountId, String name, String institutionName, String mask, String rawType, String rawSubtype, AccountKind kind, boolean kindConfirmed, String currency, BigDecimal apr, BigDecimal minimumPayment, BigDecimal lastStatementBalance, BigDecimal lastPaymentAmount, BigDecimal lastStatementInterest, UUID possibleDuplicateOf)`
    - `updateLinked(userId, id, LinkedAccountUpdate)`, with `record LinkedAccountUpdate(String mask, String rawType, String rawSubtype, AccountKind kindOrNull, Boolean kindConfirmedOrNull, BigDecimal aprOrNull, BigDecimal minimumPaymentOrNull, BigDecimal lastStatementBalanceOrNull, BigDecimal lastPaymentAmountOrNull, BigDecimal lastStatementInterestOrNull)`. A null field leaves the column as it is; the planner decides which fields to send.
    - `List<ConnectionFlags> connectionFlags(userId)`: reads `connections` (not removed), with `record ConnectionFlags(String status, boolean disconnectSoon, boolean newAccountsAvailable)`, defined in `accounts` so health needs no `sync` type
    - `setPossibleDuplicateOf(userId, id, UUID orNull)`
    - `closeByProvider(userId, id, LocalDate)`, `reopenByProvider(userId, id)`
    - `convertToManual(userId, id)`: source `manual`; clears `connection_id`, `provider_account_id`, `closed_on`, `closed_by_provider`; sets reminder `monthly`
    - `setKindByOwner(userId, id, AccountKind)`: sets `kind_set_by_owner` and `kind_confirmed`
  - `AccountMerge.mergeLinkedIntoManual(UUID userId, UUID linkedId, UUID manualId)` (`@Transactional`, Spring's wrap-in-BEGIN/COMMIT annotation), in this order:
    1. Move the linked account's transactions to the manual one.
    2. Upsert each linked snapshot onto the manual account (linked wins on the same date).
    3. Copy `connection_id`, `provider_account_id`, mask, raw types, institution, and card fields, plus the APR only when the linked one has one; set source `provider`; clear `possible_duplicate_of`.
    4. Delete the linked row. The manual account keeps its id, name, hidden flag, and history.

- [ ] **Step 1: Write the failing tests** (`@JdbcTest`, `replace = NONE`, owner per test):
  - `ConnectionRepositoryTest`: `externalIdIsUniquePerProvider`; `countIncludesRemovedConnections`; `catchUpSkipsRemovedAndRevoked`; `catchUpSkipsRecentlyAttempted`; `syncResultClearsNeedsReconnectAndDisconnectDate`.
  - `TransactionRepositoryTest`: `upsertBySameProviderIdUpdatesInPlace` (replay → one row, new amount); `deleteRemovesOnlyTheGivenIds`.
  - `SyncJobRepositoryTest`: `burstOfEnqueuesQueuesOneJob` (3 enqueues → 1 queued row); `aRunningJobDoesNotBlockANewQueuedOne`; `jobIsNotClaimedBeforeItsRunAfter`; `twoWorkersNeverClaimTheSameJob`. That last one runs two threads, each claiming in its own transaction; mark the test `@Transactional(propagation = Propagation.NOT_SUPPORTED)` and clean up after. Expect exactly one claimer to get the job.
  - `AccountMergeTest`: `mergeKeepsTheManualAccountsIdAndHistory` (manual snapshots Nov 1 and Nov 20 plus a linked one on Dec 5 → three rows on the manual id, source `provider`, linked row gone); `linkedBalanceWinsOnTheSameDay`; `transactionsMoveToTheManualAccount`; `typedAprIsKeptWhenTheLinkedAccountHasNone`.
  - `AccountRepositoryTest`: `possibleDuplicateIsLeftOutOfCountedAccounts`; `clearingThePossibleDuplicateCountsIt`; `convertToManualKeepsTheBalanceAndHistory`.
- [ ] **Step 2: Run them to make sure they fail.** Run: `./mvnw test -Dtest='ConnectionRepositoryTest,TransactionRepositoryTest,SyncJobRepositoryTest,AccountMergeTest,AccountRepositoryTest'`. Expected: compilation failure.
- [ ] **Step 3: Write V8 and implement the repositories and `AccountMerge`.** `ProviderTransaction` comes from Task 5's interface; define that record now in `sync/` exactly as Task 5 lists it.
- [ ] **Step 4: Run the full suite.** Run: `./mvnw verify`. Expected: all pass, including `ModularityTest`.
- [ ] **Step 5: Commit.** `git commit -am "feat(sync): add tables for connections, transactions, and sync jobs"`

### Task 3: Plaid over HTTP, converted at the boundary (ADR 0018, 0019)

**Files:**
- Create: `sync/plaid/PlaidProperties.java`, `PlaidClient.java`, `PlaidJson.java`, `PlaidApiException.java`, `PlaidUnavailableException.java`, `PlaidMoney.java`, `PlaidAccountKinds.java`, `PlaidMasks.java`, `PlaidLiabilities.java`, `PlaidTransactions.java`, `docs/adr/0018-plaid-over-http.md`, `docs/adr/0019-amount-sign-convention.md`
- Modify: `CLAUDE.md` (stack: "Plaid over its HTTP API with `RestClient` (ADR 0018)" replaces "Plaid Java SDK"), `docs/adr/README.md`
- Test: `sync/plaid/PlaidMoneyTest.java`, `PlaidTransactionsTest.java`, `PlaidAccountKindsTest.java`, `PlaidMasksTest.java`, `PlaidLiabilitiesTest.java`, `PlaidClientTest.java`

**Interfaces:**
- Produces:
  - `PlaidClient(RestClient.Builder builder, PlaidProperties props)`. The base URL is `https://sandbox.plaid.com` or `https://production.plaid.com`, and the credentials go in headers. It uses its own Jackson mapper with `USE_BIG_DECIMAL_FOR_FLOATS`, and every money field in `PlaidJson` is a `BigDecimal`.
  - `PlaidClient` methods, one per endpoint: `linkTokenCreate`, `publicTokenExchange`, `itemGet`, `institutionsGetById`, `accountsGet`, `liabilitiesGet`, `transactionsSync(accessToken, String cursorOrNull, int count)`, `itemRemove`, `webhookVerificationKeyGet(kid)`. Request and response records live in `PlaidJson`, with only the fields the spike lists.
  - A non-2xx response with Plaid's error body → `PlaidApiException(int status, String errorType, String errorCode, String requestId)`, whose message never includes `error_message`. A timeout, I/O error, or 5xx without a body → `PlaidUnavailableException`.
  - `PlaidMoney.cents(BigDecimal): BigDecimal` (`HALF_EVEN`, scale 2; null stays null). `PlaidMoney.apr(BigDecimal)` (scale 3).
  - `PlaidTransactions.toProvider(PlaidJson.Transaction): ProviderTransaction`:
    - `amount` = `cents(-plaidAmount)`
    - `replacesPendingId` = `pending_transaction_id`
    - `providerCategory` = `primary + "/" + detailed`, or null
    - `description` = `name`, `merchant` = `merchant_name`
  - `PlaidAccountKinds.map(String type, String subtype): MappedKind(AccountKind kind, boolean confirmed)`:

    | Plaid type/subtype | Kind | Confirmed |
    | --- | --- | --- |
    | depository: checking, savings, money market, cash management, cd | `CASH` | yes |
    | depository: hsa | `HSA` | yes |
    | other depository | `CASH` | yes |
    | investment: brokerage, non-taxable brokerage account, tfsa, stock plan | `INVESTMENT` | yes |
    | investment: 401a, 401k, 403B, 457b, ira, roth, roth 401k, sep ira, simple ira, sarsep, keogh, pension, profit sharing plan, retirement, rrsp, rrif, lira, lrif, lrsp, lif, prif, rlif, rdsp, sipp, thrift savings plan | `RETIREMENT` | yes |
    | investment: crypto exchange | `CRYPTO` | yes |
    | investment: hsa | `HSA` | yes |
    | any other investment subtype, and type `other` | `RETIREMENT` | no |
    | credit, loan | `DEBT` | yes |

    Comparison ignores case.
  - `PlaidMasks.normalize(String): String`: the mask unchanged if it matches `^[A-Za-z0-9]{1,4}$`, otherwise null.
  - `PlaidLiabilities.terms(PlaidJson.LiabilitiesResponse): Map<String, DebtTerms>` keyed by Plaid account id, with `record DebtTerms(BigDecimal apr, BigDecimal minimumPayment, BigDecimal lastStatementBalance, BigDecimal lastPaymentAmount, BigDecimal lastStatementInterest)`. A missing array and an empty one are treated the same.
    - **Credit and HELOC APR:** the highest `apr_percentage` whose `balance_subject_to_apr` is above 0, counting `special`. If no entry reports a balance, use `purchase_apr`. Otherwise null.
    - **Card fields:** `last_statement_balance`, `last_payment_amount`, and the sum of non-null `interest_charge_amount` (null when all are null).
    - **Other loans:** student `interest_rate_percentage`; mortgage, auto, and consumer loans `interest_rate.percentage`; a HELOC with no `aprs` uses `interest_rate.percentage`.
    - **Minimum payment:** credit, student, and HELOC `minimum_payment_amount`; mortgage `next_monthly_payment`; loan `next_payment_amount`.
    - Every amount goes through `PlaidMoney`.
- [ ] **Step 1: Write the failing tests** (plain JUnit, except `PlaidClientTest`):
  - `PlaidMoneyTest`: `roundsHalfEven` (`12.205 → 12.20`, `12.215 → 12.22`, `23631.9805 → 23631.98`, `483.2307484 → 483.23`, `12.202726 → 12.20`); `aprRoundsToThreePlaces` (`24.9995 → 25.000`); `nullStaysNull`.
  - `PlaidTransactionsTest`: `purchaseBecomesNegative` (Plaid `12.202726` → `-12.20`); `depositBecomesPositive` (`-500` → `500.00`); `postedCarriesThePendingIdItReplaces`; `categoryIsPrimarySlashDetailed`; `datesStayLocalDates` (`"2026-12-05"` → `LocalDate.of(2026,12,5)`).
  - `PlaidAccountKindsTest`: a `@ParameterizedTest` over the table above, including `tfsaIsInvestment`, `cryptoExchangeIsCrypto`, `investmentHsaIsHsa`, `a529DefaultsToUnconfirmedRetirement`, `unknownTypeDefaultsToUnconfirmedRetirement`, `subtypeCaseIsIgnored`.
  - `PlaidMasksTest`: `fourDigitsKept`; `lettersKept` (`"ab12"`); `nullStaysNull`; `fiveCharactersBecomeNull`; `symbolsBecomeNull` (`"**34"`).
  - `PlaidLiabilitiesTest`: `highestAprWithABalanceWins` (purchase 24 with $200, special 0 with $5,000 → 24); `cardEntirelyOnPromoIsZero`; `noBalancesFallBackToPurchaseApr`; `noAprsIsNull`; `statementInterestIsTheSumOfCharges`; `missingArraysMeanNoTerms`; `studentLoanUsesItsInterestRate`; `mortgageMinimumIsNextMonthlyPayment`.
  - `PlaidClientTest` (`MockRestServiceServer` bound to the builder): `credentialsGoInHeadersNotTheBody`; `subCentAmountsAreReadExactly` (`12.202726` arrives as that `BigDecimal`); `plaidErrorKeepsItsCodeButNotItsMessage`; `serverErrorIsUnavailable`.
- [ ] **Step 2: Run them to make sure they fail.** Run: `./mvnw test -Dtest='Plaid*Test'`. Expected: compilation failure.
- [ ] **Step 3: Implement the client and the converters.** Bind `PlaidProperties` (`@ConfigurationProperties("app.plaid")`) here, with no checks yet (Task 5 adds them).
- [ ] **Step 4: Write ADR 0018 and ADR 0019.**
  - **0018:** plaid-java 48.0.0 types money as `Double`, and it depends on `org.json` (the JSON License, which FSF calls non-free), which conflicts with AGPL. We call about 12 endpoints, so we use `RestClient` and our own records. Consequence: we track Plaid's API changes ourselves; pin the `Plaid-Version` header to the version the spike used.
  - **0019:** positive means money in, flipped once in `sync/plaid`; debt balances positive; imports normalize to the same rule.

  Add both to `docs/adr/README.md`.
- [ ] **Step 5: Run the suite.** Run: `./mvnw spotless:apply && ./mvnw verify`. Expected: all pass.
- [ ] **Step 6: Commit.** `git commit -am "feat(sync): call plaid over http and convert values at the boundary"`

### Task 4: Webhook verification

**Files:**
- Create: `sync/plaid/PlaidWebhookVerifier.java`, `PlaidVerificationKeys.java`, `PlaidWebhookParser.java`
- Modify: `backend/pom.xml` (`com.nimbusds:nimbus-jose-jwt`; first run `./mvnw dependency:tree | grep nimbus` and use the managed version if one is already there)
- Test: `sync/plaid/PlaidWebhookVerifierTest.java`, `PlaidVerificationKeysTest.java`, `PlaidWebhookParserTest.java`

**Interfaces:**
- Consumes: `PlaidClient.webhookVerificationKeyGet` (Task 3), `ProviderEvent` (define it now in `sync/` as Task 5 lists it).
- Produces:
  - `interface VerificationKeys { Optional<VerificationKey> byKid(String kid); }`, with `record VerificationKey(ECKey key, Instant expiredAt)`. `PlaidVerificationKeys` caches by `kid` and fetches an unknown `kid` once.
  - `PlaidWebhookVerifier(VerificationKeys keys, Clock clock).verify(byte[] rawBody, String plaidVerificationHeader): boolean`. It follows the spike's five steps:
    1. Only `ES256`.
    2. Look the key up by `kid`, rejecting an expired one.
    3. Check the signature.
    4. `iat` no more than 5 minutes old.
    5. Hex SHA-256 of the raw bytes equals `request_body_sha256`, compared with `MessageDigest.isEqual`.

    Any parse failure returns false.
  - `PlaidWebhookParser.parse(byte[] verifiedBody): ProviderEvent`:
    - `TRANSACTIONS/{SYNC_UPDATES_AVAILABLE, INITIAL_UPDATE, HISTORICAL_UPDATE, DEFAULT_UPDATE}`, `LIABILITIES/DEFAULT_UPDATE`, and `ITEM/LOGIN_REPAIRED` → `SyncAvailable`
    - `ITEM/ERROR` with `error.error_code = ITEM_LOGIN_REQUIRED` → `LoginRequired`
    - `ITEM/PENDING_DISCONNECT` and `PENDING_EXPIRATION` → `DisconnectSoon(at)`, from `disconnect_time` or `consent_expiration_time`
    - `ITEM/USER_PERMISSION_REVOKED` and `USER_ACCOUNT_REVOKED` → `Revoked`
    - `ITEM/NEW_ACCOUNTS_AVAILABLE` → `NewAccountsAvailable`
    - anything else → `Ignored(type + "/" + code)`

    A body that isn't JSON throws `IllegalArgumentException`.

- [ ] **Step 1: Write the failing tests.** Each test makes a P-256 key with Nimbus and signs its own JWS; nothing calls Plaid.
  - `PlaidWebhookVerifierTest`: `validWebhookIsAccepted`; `algNoneIsRejected`; `hs256IsRejected`; `unknownKidIsRejected`; `expiredKeyIsRejected`; `iatOlderThanFiveMinutesIsRejected` (5 m 1 s); `iatJustUnderFiveMinutesIsAccepted`; `changedBodyIsRejected` (one extra space); `missingHeaderIsRejected`; `garbageHeaderIsRejected`.
  - `PlaidVerificationKeysTest`: `unknownKidIsFetchedOnceThenCached`.
  - `PlaidWebhookParserTest`: a `@ParameterizedTest` over every row above, plus `otherItemErrorIsIgnored` and `notJsonThrows`.
- [ ] **Step 2: Run them to make sure they fail.** Run: `./mvnw test -Dtest='PlaidWebhook*Test,PlaidVerificationKeysTest'`. Expected: compilation failure.
- [ ] **Step 3: Implement the verifier, the key cache, and the parser.**
- [ ] **Step 4: Run them to make sure they pass.** Same command. Expected: PASS.
- [ ] **Step 5: Commit.** `git commit -am "feat(sync): verify plaid webhook signatures"`

### Task 5: The `DataProvider` interface and Plaid's implementation

**Files:**
- Create: `sync/DataProvider.java`, `ProviderCredential.java`, `ConnectMode.java`, `NewConnection.java`, `ProviderAccount.java`, `ProviderTransaction.java` (if Task 2 didn't), `TransactionBatch.java`, `ProviderEvent.java` (if Task 4 didn't), `ProviderException.java`, `sync/plaid/PlaidDataProvider.java`, `sync/plaid/PlaidConfig.java`, `backend/src/test/resources/plaid/*.json`
- Modify: `application.yaml` (the `app.plaid` block, one comment per variable), `sync/plaid/PlaidProperties.java`, `sync/EncryptionProperties.java`
- Test: `sync/plaid/PlaidDataProviderTest.java`, `sync/plaid/PlaidPropertiesTest.java`

**Interfaces:**
- Produces the spike's draft, amended by the grill:
  - `interface DataProvider`:
    - `String id()`
    - `String startConnect(UUID userId, ConnectMode mode)`
    - `NewConnection completeConnect(String oneTimeCode)`
    - `void disconnect(ProviderCredential c)`
    - `List<ProviderAccount> listAccounts(ProviderCredential c)`
    - `TransactionBatch syncTransactions(ProviderCredential c, String cursorOrNull)`
    - `Instant lastSuccessfulUpdate(ProviderCredential c)`: null when unknown
    - `Optional<ProviderEvent> parseWebhook(byte[] rawBody, Map<String,String> headers)`: empty means verification failed
  - `sealed interface ConnectMode { record New(); record Reconnect(ProviderCredential c); record AddAccounts(ProviderCredential c); }`
  - `record ProviderCredential(String secret)`, whose `toString()` returns `"ProviderCredential[redacted]"`.
  - `record NewConnection(String externalId, String institutionId, String institutionName, ProviderCredential credential)`.
  - `record ProviderAccount(String providerAccountId, String name, String rawType, String rawSubtype, AccountKind kind, boolean kindConfirmed, String mask, String currency, BigDecimal currentBalance, BigDecimal apr, BigDecimal minimumPayment, BigDecimal lastStatementBalance, BigDecimal lastPaymentAmount, BigDecimal lastStatementInterest)`. Nullable fields are null, not `Optional`, to match `Account`.
  - `record ProviderTransaction(String providerTransactionId, String providerAccountId, LocalDate date, LocalDate authorizedDate, BigDecimal amount, String currency, boolean pending, String replacesPendingId, String description, String merchant, String providerCategory)`.
  - `record TransactionBatch(List<ProviderTransaction> added, List<ProviderTransaction> modified, List<String> removedIds, String nextCursor)`.
  - `sealed interface ProviderEvent`, with records `SyncAvailable(String externalId)`, `LoginRequired(String externalId)`, `DisconnectSoon(String externalId, Instant at)`, `Revoked(String externalId)`, `NewAccountsAvailable(String externalId)`, `Ignored(String reason)`.
  - `ProviderException(Kind kind) extends RuntimeException`, with `enum Kind { LOGIN_REQUIRED, REVOKED, NOT_FOUND, UNAVAILABLE, FAILED }`. Plaid mapping:
    - `ITEM_LOGIN_REQUIRED` → `LOGIN_REQUIRED`
    - `USER_PERMISSION_REVOKED`, `USER_ACCOUNT_REVOKED`, `ACCESS_NOT_GRANTED` → `REVOKED`
    - `ITEM_NOT_FOUND` → `NOT_FOUND`
    - `PlaidUnavailableException` → `UNAVAILABLE`
    - anything else → `FAILED`
  - `PlaidDataProvider` behavior:
    - **`startConnect(New)`:** `client_name "Ranked Finance"`, `user.client_user_id` = the user id, `products: ["transactions"]`, `required_if_supported_products: ["liabilities"]`, `additional_consented_products: ["investments"]`, `transactions.days_requested: 730`, `country_codes: ["US","CA"]`, `language: "en"`, `webhook`, and `redirect_uri` when set.
    - **`Reconnect`:** `access_token` and no products.
    - **`AddAccounts`:** `access_token` and `update.account_selection_enabled: true`.
    - **`completeConnect`:** exchange, then `/item/get` and `/institutions/get_by_id` for the institution id and name.
    - **`listAccounts`:** `/accounts/get` plus `/liabilities/get`, merged by account id. `PRODUCTS_NOT_SUPPORTED` and `NO_LIABILITY_ACCOUNTS` from liabilities mean no terms, not an error.
    - **`syncTransactions`:** `count` 500, every page until `has_more` is false; returns `next_cursor` from the last page. On `TRANSACTIONS_SYNC_MUTATION_DURING_PAGINATION` it throws away the pages so far and restarts from the starting cursor, at most 3 restarts, then `FAILED`.
    - **`disconnect`:** `ITEM_NOT_FOUND` counts as success.
    - **`lastSuccessfulUpdate`:** `/item/get` `status.transactions.last_successful_update`.
  - `PlaidProperties(String clientId, String secret, String env, boolean allowProduction, String webhookUrl, String redirectUri, Integer itemLimit)`, `@Validated`. `configured()` is true when both the client id and the secret are set. Startup fails when:
    - `env` is `production` and `allowProduction` is false
    - Plaid is configured and `webhookUrl` is blank
    - Plaid is configured and `ENCRYPTION_KEY` is blank (checked in `PlaidConfig`)

    `toString()` never includes the secret.
  - `PlaidConfig` creates the `PlaidDataProvider` bean only when `configured()`. Services take `ObjectProvider<DataProvider>` (Spring's "maybe there's a bean", like an optional import), and a missing bean means `provider_not_configured`.

- [ ] **Step 1: Write the failing tests.**
  - `PlaidDataProviderTest` (`MockRestServiceServer`, fixtures in `src/test/resources/plaid/`):
    - `pagesUntilHasMoreIsFalse` (two pages → both pages' rows, the last cursor)
    - `mutationRestartsFromTheStartingCursor` (the requests' `cursor` after the error equals the original, and only the restarted run's rows come back)
    - `givesUpAfterThreeRestarts`
    - `liabilitiesMergeIntoTheirAccounts`
    - `liabilitiesNotSupportedStillListsAccounts`
    - `negativeDebtBalanceIsKept` (`/accounts/get` `current: -12.50` on a credit card → `-12.50`)
    - `unofficialCurrencyAccountIsReportedWithItsCode` (a null `iso_currency_code` uses `unofficial_currency_code`, which the planner then skips as another currency)
    - `loginRequiredBecomesAProviderError`
    - `removingAnItemThatIsAlreadyGoneSucceeds`
    - `newLinkTokenAsksForTheAgreedProducts` (asserts the request JSON)
    - `reconnectLinkTokenSendsNoProducts`
    - `addAccountsLinkTokenEnablesAccountSelection`
  - `PlaidPropertiesTest`: `productionNeedsTheAllowFlag`; `webhookUrlIsRequiredWhenConfigured`; `encryptionKeyIsRequiredWhenConfigured`; `unconfiguredPlaidNeedsNothing`; `secretIsNeverInToString`.
- [ ] **Step 2: Run them to make sure they fail.** Run: `./mvnw test -Dtest='PlaidDataProviderTest,PlaidPropertiesTest'`. Expected: compilation failure.
- [ ] **Step 3: Implement the interface, the provider, and the config.**
- [ ] **Step 4: Run the suite.** Run: `./mvnw spotless:apply && ./mvnw verify`. Expected: all pass.
- [ ] **Step 5: Commit.** `git commit -am "feat(sync): add the data provider interface with plaid as its first implementation"`

### Task 6: `ConnectionSyncer`: one full sync under one lock

**Files:**
- Create: `sync/LinkedAccountPlanner.java`, `sync/ConnectionSyncer.java`, `sync/SyncOutcome.java`
- Test: `sync/LinkedAccountPlannerTest.java`, `sync/ConnectionSyncerTest.java`, `sync/FakeDataProvider.java` (test helper)

**Interfaces:**
- Consumes: the repositories (Task 2), `DataProvider` (Task 5), `DuplicateAccountMatcher` (Task 1), `TokenCipher` (M2a), `UserRepository.timeZone` and `homeCurrency` (M2a), `Clock`.
- Produces:
  - `LinkedAccountPlanner.plan(List<Account> onConnection, List<ProviderAccount> incoming, List<Account> openManual, String homeCurrency, LocalDate today): AccountPlan`. It's pure, and `AccountPlan` holds `inserts` (each with `possibleDuplicateOf`, or null), `updates`, `closes`, `reopens`, and `skipped` (name and currency). The rules:
    - **New and in the home currency:** insert. `possibleDuplicateOf` = the first `DuplicateAccountMatcher` match among open manual accounts.
    - **New in another currency:** skip it, and report it.
    - **Known and still returned:** update the mask, raw types, today's balance, and the card fields when non-null. The APR changes only when Plaid's is non-null. The minimum payment changes only when non-null. The kind and `kind_confirmed` change only when `kind_set_by_owner` is false. **The name is never overwritten.**
    - **Known, open, and missing:** close it, with `closed_by_provider` and `closed_on = today`.
    - **Known, closed by the provider, and returned again:** reopen it.
  - `ConnectionSyncer`:
    - `SyncOutcome sync(UUID userId, UUID connectionId)`
    - `SyncOutcome importAccounts(UUID userId, UUID connectionId)`: the accounts step only, for the screen straight after Link
  - `enum SyncOutcome { SYNCED, LOGIN_REQUIRED, REVOKED, REMOVED, UNAVAILABLE, FAILED }`.
  - `sync` runs in one `TransactionTemplate` transaction (Spring's programmatic BEGIN/COMMIT):
    1. `lockForSync`. A missing or `removed` connection returns `REMOVED`.
    2. Decrypt the credential.
    3. `listAccounts`, then apply the plan.
    4. Upsert today's snapshot (owner's zone) for every inserted and updated account.
    5. `syncTransactions(cursor)`. Delete `removedIds`; delete each `replacesPendingId`; upsert `added` and `modified`, skipping any whose account isn't known (a skipped currency).
    6. `lastSuccessfulUpdate`, then `saveSyncResult`, which sets `active`, clears `disconnect_at`, and saves the cursor.

    A `ProviderException` rolls everything back. Then, in a new transaction: `LOGIN_REQUIRED` → `needs_reconnect`; `REVOKED` and `NOT_FOUND` → `revoked`; `UNAVAILABLE` and `FAILED` change nothing. The outcome is returned.
  - Pending carry-over: the posted row replaces the pending one by id. No owner-set transaction fields exist until M3's categories; M3 adds the carry-over of the category and its test.

- [ ] **Step 1: Write the failing tests.**
  - `LinkedAccountPlannerTest` (plain JUnit): `newAccountIsInserted`; `newAccountMatchingAManualOneIsHeldAsAPossibleDuplicate`; `accountInAnotherCurrencyIsSkipped`; `missingAccountIsClosedByTheProviderToday`; `returningAccountIsReopened`; `ownerSetKindIsKept`; `plaidAprReplacesATypedApr`; `missingPlaidAprKeepsTheTypedApr`; `nameIsNeverOverwritten`.
  - `ConnectionSyncerTest` (`@JdbcTest`, `replace = NONE`, importing the syncer and repositories, with `FakeDataProvider` holding canned accounts and batches, and `FixedClock` at `2026-12-06T07:30:00Z` with the owner in `America/Los_Angeles`):
    - `balanceIsDatedTodayInTheOwnersZone` (snapshot on `2026-12-05`)
    - `secondSyncTheSameDayOverwritesTodaysSnapshot`
    - `postedTransactionReplacesPending`
    - `removedTransactionsAreDeleted`
    - `replayedBatchIsHarmless`
    - `failedRunChangesNothing` (the fake throws `UNAVAILABLE` from `syncTransactions` after `listAccounts` succeeded → no accounts, snapshots, or transactions, and the cursor and status are unchanged)
    - `loginRequiredMarksNeedsReconnect`
    - `revokedMarksRevoked`
    - `unavailableLeavesTheStatusAlone`
    - `successClearsNeedsReconnectAndTheDisconnectDate`
    - `ownerNameAndKindSurviveASync`
    - `transactionsForASkippedAccountAreIgnored`
    - `secondSyncWaitsForTheFirst`: `@Transactional(propagation = NOT_SUPPORTED)`. The fake's first `listAccounts` blocks on a latch, and a second thread's `sync` must not reach the provider until the first commits. Then the second thread's `syncTransactions` receives the cursor the first one saved.
- [ ] **Step 2: Run them to make sure they fail.** Run: `./mvnw test -Dtest='LinkedAccountPlannerTest,ConnectionSyncerTest'`. Expected: compilation failure.
- [ ] **Step 3: Implement the planner and the syncer.**
- [ ] **Step 4: Run them to make sure they pass.** Same command. Expected: PASS.
- [ ] **Step 5: Commit.** `git commit -am "feat(sync): sync a connection's accounts, liabilities, and transactions in one transaction"`

### Task 7: The job queue, the catch-up sync, and the webhook endpoint (ADR 0020)

**Files:**
- Create: `sync/SyncBackoff.java`, `sync/SyncWorker.java`, `sync/WebhookController.java`, `sync/WebhookEvents.java`, `config/SchedulingConfig.java`, `docs/adr/0020-sync-jobs.md`
- Modify: `config/SecurityConfig.java`, `docs/adr/README.md`, `application.yaml` (`app.sync.worker-enabled: true`; the test config sets it false)
- Test: `sync/SyncBackoffTest.java`, `sync/SyncWorkerTest.java`, `sync/WebhookControllerTest.java`

**Interfaces:**
- Consumes: `SyncJobRepository`, `ConnectionRepository` (Task 2), `ConnectionSyncer` (Task 6), `DataProvider.parseWebhook` (Task 5).
- Produces:
  - `SyncBackoff.delayAfterFailure(int attempts): Optional<Duration>`: 1 → 1 m, 2 → 5 m, 3 → 30 m, 4 → 2 h, 5–7 → 6 h, 8 or more → empty (give up).
  - `SyncWorker`:
    - **`drain()`:** `@Scheduled(fixedDelay = 5s)`, only when `app.sync.worker-enabled`. It claims a job, calls `markSyncAttempt` (its own transaction), runs `ConnectionSyncer.sync`, and then:
      - `SYNCED`, `LOGIN_REQUIRED`, `REVOKED`, `REMOVED` → `complete`
      - `UNAVAILABLE`, `FAILED` → `retry` with the backoff, or `fail` when it gives up

      It repeats until nothing is claimable.
    - **`onStartup()`:** on `ApplicationReadyEvent`, `resetRunning()` and then catch-up.
    - **`catchUp()`:** `@Scheduled(cron = "0 0 * * * *")` hourly. It enqueues every `dueForCatchUp(now − 24 h)` connection.
  - `WebhookEvents.handle(ProviderEvent)`:
    - `SyncAvailable` → `enqueue`
    - `LoginRequired` → `needs_reconnect`
    - `DisconnectSoon` → `setDisconnectAt`
    - `Revoked` → `revoked`
    - `NewAccountsAvailable` → `setNewAccountsAvailable(true)`
    - `Ignored` → nothing

    An unknown external id logs `"Webhook for an unknown connection ignored"` with no id, and does nothing.
  - `WebhookController`: `POST /api/v1/webhooks/plaid`, `@Hidden`. It reads the body as bytes, up to 65,536; anything larger → `400 validation_failed`. The responses:
    - Plaid isn't configured → `404 provider_not_configured`
    - `parseWebhook` returns empty → `401 unauthenticated`, with the fixed detail `"Webhook signature is not valid."`
    - the parser throws → `400 validation_failed`
    - otherwise → handle the event, then `200` with an empty body
  - `SecurityConfig`: `permitAll()` for `POST /api/v1/webhooks/plaid`, and `csrf.ignoringRequestMatchers` for that path only.
- [ ] **Step 1: Write the failing tests.**
  - `SyncBackoffTest`: `scheduleIsOneFiveThirtyMinutesTwoHoursThenSixHours`; `givesUpAtEightAttempts`.
  - `SyncWorkerTest` (`@SpringBootTest` with the real syncer and a `FakeDataProvider` bean set to throw the needed `ProviderException`, or to succeed; it calls `drain()` directly): `unavailableIsRetriedAfterAMinute`; `loginRequiredIsNotRetried`; `eighthFailureMarksTheJobFailed`; `catchUpQueuesConnectionsNotTriedForADay`; `startupRequeuesJobsLeftRunning`.
  - `WebhookControllerTest` (`@SpringBootTest` + MockMvc, with a fake `DataProvider` whose `parseWebhook` returns a set result):
    - `unsignedWebhookIs401`
    - `webhookNeedsNoSessionOrCsrf`
    - `webhookForAnUnknownItemIsOkAndIgnored` (`200`, no rows written, and the captured log has no Plaid id)
    - `syncWebhookQueuesOneJob` (three in a row → one queued row)
    - `loginRequiredWebhookFlagsTheConnection`
    - `disconnectSoonStoresTheDate`
    - `oversizedBodyIs400`
    - `unconfiguredPlaidIs404`
- [ ] **Step 2: Run them to make sure they fail.** Run: `./mvnw test -Dtest='SyncBackoffTest,SyncWorkerTest,WebhookControllerTest'`. Expected: compilation failure.
- [ ] **Step 3: Implement the worker, the events, the endpoint, and the security change.**
- [ ] **Step 4: Write ADR 0020.** It covers:
  - webhooks only queue jobs (respond within 10 s)
  - at most one queued job per connection instead of message-id dedupe
  - `SKIP LOCKED` claiming, and the `FOR UPDATE` lock on the connection row
  - polling every 5 s instead of `LISTEN/NOTIFY`, since Plaid updates 1–4 times a day
  - the backoff schedule and giving up after 8 attempts
  - the hourly catch-up of connections not tried for 24 h

  Considered and rejected: a message broker (an extra service for self-hosters), and in-memory queues (lost on restart). Add it to the README.
- [ ] **Step 5: Run the suite.** Run: `./mvnw spotless:apply && ./mvnw verify`. Expected: all pass.
- [ ] **Step 6: Commit.** `git commit -am "feat(sync): queue syncs from verified plaid webhooks"`

### Task 8: Connections API, the accounts additions, and health

**Files:**
- Create: `sync/DuplicateItemCheck.java`, `sync/ConnectionService.java`, `sync/ConnectionController.java` (and request/response records), `accounts/SameAsRequest.java`
- Modify: `errors/ErrorCode.java` (5 codes), `accounts/AccountService.java`, `AccountController.java`, `AccountResponse.java`, `UpdateAccountRequest.java`, `AccountHealth.java`, `frontend/src/lib/errors.ts` (messages for the new codes)
- Test: `sync/DuplicateItemCheckTest.java`, `sync/ConnectionControllerTest.java`, `accounts/AccountHealthTest.java`, `accounts/AccountControllerTest.java`

**Interfaces:**
- Consumes: everything above.
- Produces (all under `/api/v1`, owner only, CSRF-protected, money as decimal strings):
  - `DuplicateItemCheck.isDuplicate(String institutionId, List<LinkAccount> incoming, List<LinkedAccountRef> existing): boolean`, with `record LinkAccount(String name, String mask)` and `record LinkedAccountRef(String institutionId, String name, String mask)`. True when the institution ids are equal and some incoming account equals an existing one by normalized name and equal non-null mask. `existing` holds open linked accounts on connections that aren't removed.
  - **`GET /connections`** → `ConnectionsResponse(boolean plaidConfigured, Integer itemLimit, int itemsUsed, List<ConnectionResponse> connections)`, where `ConnectionResponse(UUID id, String provider, String institutionName, String status, Instant lastSuccessfulUpdate, Instant disconnectAt, boolean newAccountsAvailable)`. Removed connections are left out of the list but counted in `itemsUsed`.
  - **`POST /connections/link-token`** → `LinkTokenResponse(String linkToken)`. `409 connection_limit_reached` when `itemLimit` is set and `itemsUsed >= itemLimit`.
  - **`POST /connections/{id}/link-token`** with `LinkTokenRequest(String mode)` (`"reconnect"` or `"add_accounts"`) → `LinkTokenResponse`. An unknown id → `404`.
  - **`POST /connections`** with `ExchangeRequest(@NotBlank String publicToken, @NotBlank String institutionId, List<LinkAccount> accounts)`:
    1. A duplicate → `409 duplicate_connection`, without exchanging.
    2. An exchange failure → `502 link_failed`.
    3. Otherwise: insert the connection with the encrypted credential, run `importAccounts`, and `enqueue` the first full sync.
    4. Respond `201 LinkedConnectionResponse(ConnectionResponse connection, List<AccountResponse> accounts, List<SkippedAccount> skipped)`.
  - **`POST /connections/{id}/reconnected`**: runs `sync` inline. On `SYNCED` it clears `new_accounts_available`. It always returns `200 ConnectionResponse` with the status that results, including `needs_reconnect`. An unknown id → `404`.
  - **`DELETE /connections/{id}?accounts=keep|close`** (default `keep`):
    1. `disconnect`. `UNAVAILABLE` → `503 provider_unavailable`, with nothing changed.
    2. Then status `removed`.
    3. Then each open account: `convertToManual` (`keep`) or close it today (`close`).
    4. Respond `204`.
  - Any `ProviderException(UNAVAILABLE)` from the link-token or exchange endpoints → `503 provider_unavailable`.
  - `AccountResponse` gains `mask`, `connectionId`, `connectionStatus`, `kindConfirmed`, `possibleDuplicate` (`AccountMatch`, or null), `closedByProvider`, and `needsApr` (an open debt with a null APR).
  - **`POST /accounts/{id}/same-as`** with `SameAsRequest(UUID manualAccountId)`. Null means "not the same": it clears `possible_duplicate_of`. Otherwise it calls `AccountMerge.mergeLinkedIntoManual`, which needs a linked `{id}` and an open manual account of the same kind; anything else → `409 conflict`. The response is `200 AccountResponse` of the account that's left.
  - **`PATCH /accounts/{id}`** for a linked account accepts `name`, `kind` (→ `setKindByOwner`), `apr`, and `hidden`, and rejects balance and reminder fields with `409 conflict`. Manual accounts are unchanged.
  - **`POST /accounts/{id}/reopen`** for an account with `closed_by_provider` → `convertToManual` (it keeps its last balance). Other accounts are unchanged.
  - `AccountHealth.summarize(List<Account> accounts, List<ConnectionFlags> connections, LocalDate today)`. Each connection that's `needs_reconnect` or `revoked`, or has `disconnect_at` or `new_accounts_available`, adds 1 to `needsAttention`. Each open account with `!kindConfirmed`, a `possibleDuplicateOf`, or `needsApr` adds 1, **hidden or not**. Manual reminders keep their M2a rule (hidden ones don't count). An account counts once even with several flags. `AccountService` passes in `AccountRepository.connectionFlags(userId)` (Task 2), so `accounts` never imports from `sync`.
- [ ] **Step 1: Write the failing tests.**
  - `DuplicateItemCheckTest`: `sameInstitutionNameAndMaskIsADuplicate`; `nameIgnoresCaseAndSpaces`; `sameMaskWithADifferentNameIsNot`; `anotherInstitutionIsNot`; `nullMasksNeverMatch`.
  - `ConnectionControllerTest` (`@SpringBootTest` + MockMvc, fake `DataProvider`, `TestOwner`):
    - `reconnectingAnUnknownConnectionIsNotFound`
    - `reconnectNeedsCsrf`
    - `reconnectReportsStillBrokenAsOk` (fake → `LOGIN_REQUIRED` → `200`, `$.status == "needs_reconnect"`)
    - `reconnectMarksHealthyOnlyAfterASuccessfulSync`
    - `reconnectLeavesTheStatusWhenPlaidIsDown`
    - `linkTokenIsRefusedAtTheItemLimit` (limit 2, one active and one removed row → `409 connection_limit_reached`)
    - `duplicateItemIsNotExchanged` (`409`, and the fake's `completeConnect` was never called)
    - `exchangeStoresOnlyTheEncryptedToken` (`encrypted_credential` doesn't contain the fake's token bytes)
    - `disconnectKeepsAccountsAsManualByDefault`
    - `disconnectWithCloseClosesThemToday`
    - `unconfiguredPlaidIs404`
  - `AccountHealthTest`: `brokenConnectionFlagsEvenWhenItsAccountsAreHidden`; `unconfirmedKindNeedsAttention`; `debtWithoutAnAprNeedsAttention`; `possibleDuplicateNeedsAttentionEvenWhenHidden`; `accountWithTwoFlagsCountsOnce`.
  - `AccountControllerTest`: `answeringNoCountsTheAccount`; `sameAsMergesIntoTheManualAccount`; `sameAsAnAccountOfAnotherKindIsAConflict`; `reopeningAnAccountClosedByTheBankKeepsItAsManual`; `ownerKindChangeOnALinkedAccountIsKept`.
- [ ] **Step 2: Run them to make sure they fail.** Run: `./mvnw test -Dtest='DuplicateItemCheckTest,ConnectionControllerTest,AccountHealthTest,AccountControllerTest'`. Expected: compilation failure.
- [ ] **Step 3: Implement the codes, the service, the controller, and the accounts changes.**
- [ ] **Step 4: Run the suite.** Run: `./mvnw spotless:apply && ./mvnw verify`. Expected: all pass, including `ErrorCodeContractTest` with the 5 new codes. Then `npm run gen:api` and add the messages to `lib/errors.ts` (`npx tsc -b` fails until every code has one).
- [ ] **Step 5: Commit.** `git commit -am "feat(sync): add the connections api with link, reconnect, and disconnect"`

### Task 9: No tokens in logs, and no banned calls

**Files:**
- Test: `NoSecretsInLogsTest.java` (in the root test package), `sync/BannedCallsTest.java`, `sync/ProviderCredentialTest.java`

**Interfaces:**
- Consumes: the app as a whole. The test config binds `MockRestServiceServer` to the `RestClient.Builder` that `PlaidClient` uses, so real `PlaidDataProvider` code runs against canned Plaid responses.

- [ ] **Step 1: Write the tests.**
  - `NoSecretsInLogsTest` (`@SpringBootTest`, `@ExtendWith(OutputCaptureExtension.class)`, `logging.level.com.rankedfinance=DEBUG`, `logging.level.org.springframework.web.client=DEBUG`):
    - **Setup:** plant `PLAID_SECRET=0123456789abcdef0123456789abcd` and a known `ENCRYPTION_KEY`.
    - **Flow:** link-token, exchange, run a sync, post a webhook through the real verifier (sign it with a test key served by the mock server), reconnect, and a Plaid error response.
    - **Assert** the captured output contains:
      - no match for `(access|public|link)-(sandbox|development|production)-[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}`
      - not the planted secret
      - not the encryption key
      - not the fixture's 37-character `item_id`
  - `BannedCallsTest.mainCodeNeverForcesARefresh`: walks `src/main` and fails, naming the file, if any file contains `transactions/refresh` or `accounts/balance/get`.
  - `ProviderCredentialTest.toStringIsRedacted`.
- [ ] **Step 2: Run them.** Run: `./mvnw test -Dtest='NoSecretsInLogsTest,BannedCallsTest,ProviderCredentialTest'`. Expected: PASS. If `NoSecretsInLogsTest` passes the first time, temporarily add `log.info("token {}", accessToken)` in `PlaidDataProvider.completeConnect`, check it fails, then remove the line. Report both runs: new tests have to be seen failing.
- [ ] **Step 3: Commit.** `git commit -am "test(sync): check that plaid secrets never reach the logs"`

### Task 10: Settings & accounts: connect, review, reconnect, disconnect

**Files:**
- Create: `frontend/src/features/connections/` (`api.ts`, `text.ts`, `ConnectionCard.tsx`, `ConnectBankButton.tsx`, `ReviewLinkedAccountsDialog.tsx`, `DisconnectDialog.tsx`, `ItemLimitCard.tsx`, `PlaidOAuthPage.tsx`)
- Modify: `frontend/package.json` (`react-plaid-link`), `.oxlintrc.json` (an override for the new feature), `features/accounts/AccountCard.tsx` and its dialogs (the badges), `app/pages/SettingsAccountsPage.tsx`, the router (`/plaid/oauth`, behind `RequireAuth`)
- Test: none (layout and plumbing, per CLAUDE.md). Checked against the mockups in Step 4.

**Interfaces:**
- Consumes: the Task 8 endpoints through the generated types.
- Produces the screens:
  - **`ConnectBankButton`:** "Connect an account" offers "Bank (Plaid)" when `plaidConfigured`, next to Manual. It fetches a link token and opens `usePlaidLink`. Before opening, it stores the token in `sessionStorage` so `/plaid/oauth` can resume an OAuth bank with `receivedRedirectUri: window.location.href`. On success it posts `{ publicToken, institutionId: metadata.institution.institution_id, accounts: metadata.accounts.map(({name, mask}) => …) }`, then opens the review dialog. `duplicate_connection` and `connection_limit_reached` show their messages from `lib/errors.ts`.
  - **`ReviewLinkedAccountsDialog`:** one row per account, showing name, mask, balance, and a kind select (shown as "Confirm type" when `!kindConfirmed`). When `possibleDuplicate` is set: "Is this the same as {name}?" with Yes and No. Every row also has "Same as…", a picker of open manual accounts of the same kind. Skipped accounts are listed with "Accounts in {currency} arrive with currency support." Closing the dialog keeps any unanswered question on the account card.
  - **`ConnectionCard`:** one card per connection, with its accounts under it. Status badge and action:
    - `needs_reconnect` → "Reconnect" (reconnect link token, Link, `POST …/reconnected`, then show the new status)
    - `disconnectAt` → "Reconnect before {date}"
    - `newAccountsAvailable` → "New accounts available" + "Add" (`add_accounts` mode, then `reconnected`)
    - `revoked` → "Access was turned off at the bank" + "Link again" and "Disconnect"

    It shows "Updated {relative time}" from `lastSuccessfulUpdate`, and a menu item "Disconnect" opens `DisconnectDialog`.
  - **`DisconnectDialog`:** two choices, "Keep the accounts with their last balances" (default) and "Close the accounts"; then `DELETE`.
  - **`ItemLimitCard`:** shown only when `itemLimit` is set: "{used} of {limit} bank connections used".
  - **Account card badges:**
    - "Confirm type" (kind select)
    - "Is this the same as {name}?" (Yes / No)
    - "Enter APR" (opens edit with the APR field)
    - "Closed by bank {date}" with Reopen, which explains that it keeps the account as hand-entered
  - **Health line:** uses the new `needsAttention` count, with no other change.
  - All text goes in each feature's `text.ts`. Money and dates are formatted with `Intl`.
- [ ] **Step 1: Add the dependency and the lint override.** Run: `npm install react-plaid-link`; confirm its license is MIT in `node_modules/react-plaid-link/package.json`.
- [ ] **Step 2: Build the feature, the badges, and the OAuth route.**
- [ ] **Step 3: Run the frontend checks.** Run: `npx vitest run && npx tsc -b && npm run lint && npm run format:check`. Expected: all pass.
- [ ] **Step 4: Check against the mockups** (`design/images/05-…` at desktop width and `23-settings-accounts.png` at 390px; the 390px check is still open from M2a). Tab through the dialogs: each is reachable by keyboard, with visible focus, and Escape closes it.
- [ ] **Step 5: Commit.** `git commit -am "feat(web): link, review, reconnect, and disconnect banks on settings and accounts"`

### Task 11: Sandbox end to end

No new tests: this checks real Plaid Sandbox behavior, which the earlier tasks faked. Every finding that disagrees with the plan is fixed with a failing test first, or reported back if it changes a decision.

**Files:**
- Create: `backend/src/test/java/com/rankedfinance/sync/plaid/SandboxTool.java`: a `main` that refuses to run unless `PLAID_ENV=sandbox`. It reads one connection's token from the database (decrypting it with `ENCRYPTION_KEY`) and runs one of `reset-login`, `create-transactions`, `fire-webhook <code>`, or `item-get` (printing `products`, `billed_products`, and `error`, never the token).
- Modify: `docs/spikes/2026-12-05-plaid-sandbox.md` (an "Answered in M2b" note under the two checks the spike left open)

- [ ] **Step 1: Start everything.** In your own terminal: `set -a; source ~/.plaid-sandbox.env; set +a`; `cloudflared tunnel --url http://localhost:8080`; set `PLAID_WEBHOOK_URL=<tunnel>/api/v1/webhooks/plaid` and `PLAID_REDIRECT_URI=http://localhost:5173/plaid/oauth` (register it in the Plaid dashboard's allowed redirect URIs); run the backend (`dev`) and the frontend. The SandboxTool runs with `./mvnw -q test-compile exec:java -Dexec.classpathScope=test -Dexec.mainClass=com.rankedfinance.sync.plaid.SandboxTool -Dexec.args="<command> <connection-id>"`.
- [ ] **Step 2: Link and sync.**
  - Add a manual credit card at "First Platypus Bank" with no last 4.
  - Link First Platypus Bank as `user_transactions_dynamic`.
  - **Check:** the accounts show in the review dialog. The card asks "Is this the same as …?". After the webhooks, `sync_jobs` drains with no queued rows left, and transactions are in the table with spending negative.
  - Answer Yes: the manual card's history stays.
- [ ] **Step 3: Incremental sync.** Run `create-transactions`. **Check:** one job runs, and the new transactions arrive with no duplicates.
- [ ] **Step 4: Broken login.**
  - Run `reset-login`. **Check:** the card shows Reconnect within seconds.
  - Reconnect through Link. **Check:** the status is healthy, and only after the sync ran.
  - Run `fire-webhook PENDING_DISCONNECT`. **Check:** "Reconnect before {date}".
  - Run `fire-webhook USER_PERMISSION_REVOKED`. **Check:** the revoked card.
- [ ] **Step 5: The spike's open checks.**
  - Link Tattersall Federal Credit Union in browser Link. **Check:** it succeeds without liabilities.
  - Link Platypus OAuth Bank. **Check:** the OAuth redirect resumes.
  - Run `item-get` on a new Item. If `billed_products` includes `investments`, remove `additional_consented_products` from the link token (and fix `newLinkTokenAsksForTheAgreedProducts` first). Record the answer in the spike notes.
- [ ] **Step 6: Disconnect.** Disconnect one bank with "keep". **Check:** its accounts are manual at their last balances, and a later webhook for that Item returns `200` and changes nothing.
- [ ] **Step 7: Run everything.** Run: `cd backend && ./mvnw verify`, then `cd frontend && npx vitest run && npx tsc -b && npm run lint && npm run format:check`. Expected: all pass. Then use `superpowers:requesting-code-review`, starting with CLAUDE.md's Security and "Rules that must not break".
- [ ] **Step 8: Commit and open the one PR for the milestone.** `git commit -am "test(sync): add the plaid sandbox tool and record the end-to-end checks"`, then push and open the PR with the template filled in (closes nothing; release PR #27 is cut after this merges).
