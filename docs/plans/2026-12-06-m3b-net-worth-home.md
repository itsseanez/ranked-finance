# Milestone 3b: Snapshots, net worth, Home, and Account detail — Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Every account has a closing balance for every day, including history worked back from transactions for cash and credit accounts. Home shows live net worth, the change this week, a chart (30D / 1Y / All), and the Cash, Investments, Liabilities, and Property & other cards. You can add a home (valued by address when RentCast is configured) or a car. Account detail lists an account's transactions by month, with search and inline category changes. Applying "Always do this" is fast, and the demo person has a home and a car. Everything stays under 500 ms at full demo size.

**Architecture:**
- **A new `networth` module** owns the daily snapshot fill, derived history, and the net worth API.
  - It reads `accounts`, `counted_accounts`, `balance_snapshots`, and `transactions`, never a provider type.
  - Derived history listens to `sync.TransactionsChanged` before commit, like `categories` does (ADR 0021).
- **`accounts` gains the two asset kinds** (`property`, `other_asset`), the `PropertyValuer` interface with its optional RentCast implementation, and `GET /accounts/{id}`.
- **`categories` serves Account detail's transaction list.** It already owns the transaction row with its category, and the keyset cursor. It also gains the stored merchant key.
- **Frontend:**
  - `features/home` gets the net worth header, chart, cards, and the Add an asset dialog.
  - `features/accounts` gets the Account detail page at `/accounts/:id`.
  - The category select moves from `features/money` to `components/`.

**Tech Stack:** as in M3a, plus Recharts (charts; ADR 0022 in Task 8) and `@tanstack/react-virtual` (Account detail list). Both are MIT. RentCast is reached over `RestClient`, the same way as Plaid (ADR 0018); it adds no SDK.

**Testing:** follow the Testing section of `CLAUDE.md`. Test first for:
- the snapshot schedule and fill in the owner's time zone
- derived balances (cash and debt signs, splits, pending)
- net worth sums (debts subtracted, closed, duplicate, and other-currency accounts, hidden accounts counted)
- the week change
- the merchant-key apply
- the RentCast mapping and the "no key" path
- the hand-entered currency rule
- the Account detail cursor and month totals
- the demo generator's new invariants

Frontend: one test for the chart's data table and keyboard scrubbing (accessibility). No tests for layout or copy. Every SQL statement runs against real Postgres in at least one test.

**Spec:**
- `docs/design.md`:
  - "Net worth, Home, and Account detail (M3b, decided Dec 6, 2026)"
  - Screens 1 and 4
  - Sync (daily snapshot, manual accounts, hiding, closed vs stale, no double counting)
  - Gaps closed (assets, history before linking, stale balances)
  - Performance
  - Accessibility and formatting
  - Region (currency)
  - Data model
- Mockups `design/images/01-desktop-home.png`, `07-desktop-account-detail.png`, `13-desktop-add-a-home-address-lookup.png`, `15-desktop-home-dark-mode.png`, `16-web-app-on-a-phone-home.png`. The images are git-ignored; ask the maintainer for a screenshot if they're missing.
- `docs/adr/0007-swappable-data-providers.md`, `0017` (money as strings), `0019` (sign convention), `0021`.

## Global Constraints

- **Money:**
  - Money is `BigDecimal` / `numeric(14,2)` and crosses the API as a decimal string (ADR 0017).
  - In `transactions`, positive means money in (ADR 0019).
  - Debts are stored as positive balances and subtracted in net worth.
  - The frontend never adds money up; every total comes from the server.
- **Net worth:**
  - Net worth = Σ balances of counted accounts, with `debt` accounts subtracted. `property` and `other_asset` are added, like cash.
  - **Counted** means: in `counted_accounts` (no open duplicate question), in the owner's home currency (`users.home_currency`), and not closed on that day (`closed_on is null or date < closed_on`).
  - Hidden accounts are counted.
  - An account in the other currency is shown on Home with the note "Not in net worth until currency support" and is left out of every total.
- **Live vs history:**
  - "Now" is the latest snapshot of each counted account, so a balance change shows at once.
  - History is the daily rows.
  - Today's point on the chart is the live total.
- **Snapshots:**
  - One row per account per day. `derived = false` for real and filled rows, `true` for history worked back from transactions.
  - A real write (sync, hand-entered balance, fill) always wins over a derived row on the same day.
  - A derived row never overwrites a real one.
- **Time zone:** "today" and the 6:00 AM fill time are in the owner's zone (`UserRepository.timeZone`), from the injected `Clock`. Never call `now()` without the clock, and never use the server's zone.
- **Card groups:**
  - Cash = `cash`
  - Investments = `investment`, `retirement`, `hsa`, `crypto`
  - Liabilities = `debt`
  - Property & other = `property`, `other_asset`
- **User scoping:** every query takes the user id and filters on it. SQL is parameterized.
- **Locking:** every per-user write transaction calls `UserWriteLock.lock(userId)` first, before any row write or lock (see its javadoc).
- **Logging and privacy:**
  - Nothing logs an address, an API key, a token, or an account number.
  - Failures log a fixed message.
  - The RentCast key comes only from `RENTCAST_API_KEY`.
- Error codes: no new ones. Use `not_found`, `validation_failed`, `conflict`, `provider_not_configured`, `provider_unavailable`.
- **Speed:** every Home and Account detail request stays under 500 ms at full demo size. Nothing sums all transaction history per request; Home reads snapshots.
- **Frontend:**
  - All text lives in each feature's `text.ts`.
  - Money and dates are formatted with `Intl` (`lib/money.ts`).
  - Keyboard-usable, with a visible focus ring and WCAG AA contrast in light and dark.
  - Color is never the only signal: debts carry a minus sign.
  - A feature never imports another feature.
- **Migrations:** schema changes are new Flyway files (V10, V11, V12). Any migration that changes `accounts` drops and recreates `counted_accounts` (Data model note).

## Review Focus

1. **The owner is in Los Angeles and the server runs in UTC.** At 11:30 PM local, the fill must not write tomorrow's row. At 5:59 AM local, it must not write today's row. Pinned in Task 1: `fillUsesTheOwnersDateAndSixAm`.
2. **The app was down for three days.** On startup, each missed day gets the last balance, and a real row written meanwhile (say a hand-entered balance yesterday) is kept. Pinned in Task 1: `missedDaysAreFilledWithoutOverwritingRealRows`.
3. **Plaid delivers a transaction from three months before the account was linked.** The derived days before linking are recomputed; real days are untouched. Pinned in Task 2: `lateTransactionRecomputesDerivedDaysOnly`.
4. **An account was closed last month.** It counts in history until the day before it closed, then as $0, and the fill writes nothing for it after that. Pinned in Task 1: `fillStopsTheDayBeforeAnAccountCloses`. Pinned in Task 3: `closedAccountCountsUntilItsCloseDate`.
5. **A linked account waits on "Is this the same as X?", and a hand-entered CAD account exists on a USD install.** Neither counts. The CAD account is still listed on Home with its note, and a hidden account still counts. Pinned in Task 3: `onlyCountedAccountsAddUp`.

---

## File Structure

New and changed paths only.

```
docs/adr/0022-charts-with-recharts.md

backend/src/main/resources/db/migration/
  V10__daily_snapshots.sql        balance_snapshots.derived
  V11__merchant_key.sql           transactions.merchant_key + index
  V12__assets.sql                 property / other_asset kinds, valuation columns, linked loan; recreate counted_accounts

backend/src/main/java/com/rankedfinance/
  networth/   SnapshotSchedule.java (pure)  SnapshotFill.java  DerivedHistory.java
              DerivedHistoryListener.java  NetWorthMath.java (pure)  NetWorthRepository.java
              NetWorthService.java  NetWorthController.java  (response records)
  accounts/   AccountKind.java (+PROPERTY, OTHER_ASSET)  PropertyValuer.java  PropertyEstimate.java
              RentCastPropertyValuer.java  RentCastProperties.java  AssetService.java
              AssetController.java  PropertyRefresh.java  (request/response records)
              AccountRepository.java / AccountMerge.java (derived column)  AccountService.java (get, currency rule)
  categories/ CategorizationService.java (merchant key)  MerchantKeyBackfill.java
              AccountTransactionsController.java  AccountTransactionsRepository.java  (records)
  demo/       DemoPersona.java / DemoSeeder.java (home and car)

frontend/src/
  components/CategorySelect.tsx              moved from features/money
  features/home/      api.ts  text.ts  HomePage.tsx  NetWorthHeader.tsx  NetWorthChart.tsx
                      NetWorthChart.test.tsx  AccountGroupCard.tsx  AddAssetDialog.tsx
  features/accounts/  AccountDetailPage.tsx  TransactionList.tsx  (api.ts, text.ts additions)
  app/router.tsx                             accounts/:id
```

---

### Task 1: Daily snapshots

**Files:**
- Create: `backend/src/main/resources/db/migration/V10__daily_snapshots.sql`
- Create: `networth/SnapshotSchedule.java`, `networth/SnapshotFill.java`
- Modify: `accounts/AccountRepository.java` (`UPSERT_SNAPSHOT`, `insertSnapshots`), `accounts/AccountMerge.java` (copy `derived`)
- Test: `networth/SnapshotScheduleTest.java` (plain JUnit), `networth/SnapshotFillTest.java` (`@JdbcTest` or `@SpringBootTest` with Testcontainers, as the existing repository tests do)

**Interfaces:**
- Produces: `balance_snapshots.derived boolean not null default false`.
- Produces: `SnapshotSchedule.through(Instant now, ZoneId zone, LocalTime fillAt) -> LocalDate`. It returns today in `zone` when the local time is at or after `fillAt`, otherwise yesterday. `SnapshotSchedule.FILL_AT = LocalTime.of(6, 0)`.
- Produces: `SnapshotFill.fillThrough(UUID userId, LocalDate through) -> int` (rows written).
  - It covers every account of the user that has at least one snapshot, duplicates included (counting filters later).
  - It writes each day from the day after the account's latest snapshot through `min(through, closed_on - 1)`, at that latest balance, with `derived = false`.
  - It never touches an existing row (`on conflict do nothing`).
  - It is one set-based statement (`generate_series` + a lateral latest row), inside a transaction that takes `UserWriteLock` first.
- Produces: `SnapshotFill.run()` for every user: on `ApplicationReadyEvent` (`@Order(3)`, after `CategoryBackfill` and the merchant-key backfill) and `@Scheduled(cron = "0 */15 * * * *")`. One user's failure is logged with a fixed message and never stops the others (same shape as `PendingCleanup.run`).

- [ ] **Step 1: Write the failing tests**
  - `SnapshotScheduleTest`:
    - `fillUsesTheOwnersDateAndSixAm`: zone `America/Los_Angeles`.
      - `2026-12-07T07:30:00Z` (11:30 PM Dec 6 local) → `2026-12-05`.
      - `2026-12-07T13:59:00Z` (5:59 AM Dec 7) → `2026-12-06`.
      - `2026-12-07T14:00:00Z` (6:00 AM) → `2026-12-07`.
    - `dstMorningStillUsesLocalSixAm`: zone `America/New_York`, `2027-03-14T10:00:00Z` (6:00 AM EDT) → `2027-03-14`.
  - `SnapshotFillTest`:
    - `missedDaysAreFilledWithoutOverwritingRealRows`: an account with rows on Dec 1 ($100) and a hand-entered Dec 3 ($150). `fillThrough(Dec 5)` writes Dec 2 = 100, Dec 4 = 150, Dec 5 = 150 and leaves Dec 1 and Dec 3 as they were.
    - `fillStopsTheDayBeforeAnAccountCloses`: `closed_on = Dec 4`, latest row Dec 1. `fillThrough(Dec 10)` writes Dec 2 and Dec 3 only.
    - `accountsWithNoSnapshotAreSkipped` and `otherUsersAreUntouched`.
    - `realWriteReplacesADerivedRow`: a derived row on Dec 2, then `AccountRepository.upsertSnapshot(Dec 2, 75)` leaves balance 75 and `derived = false`.
    - `fillingTwiceWritesNothingNew`.

- [ ] **Step 2: Run them and watch them fail**
  Run: `cd backend && ./mvnw test -Dtest='SnapshotScheduleTest,SnapshotFillTest'`
  Expected: compile errors or failures (no `networth` classes, no `derived` column).

- [ ] **Step 3: Implement**
  - The migration adds the column.
  - `UPSERT_SNAPSHOT` sets `derived = false` on conflict.
  - `AccountMerge` copies `derived` with the balance.
  - Write `SnapshotSchedule` and `SnapshotFill` as specified. The scheduled run computes `through` per user from `users.timeZone(userId)` and the injected `Clock`.

- [ ] **Step 4: Run the tests, then the whole suite**
  Run: `cd backend && ./mvnw test -Dtest='SnapshotScheduleTest,SnapshotFillTest' && ./mvnw verify`
  Expected: PASS. `ModularityTest` passes (`networth` may depend on `accounts`, `user`, `common`, and `sync` events).

- [ ] **Step 5: Commit** `feat(networth): fill a closing balance for every account every day`

---

### Task 2: History before linking

**Files:**
- Create: `networth/DerivedHistory.java`, `networth/DerivedHistoryListener.java`
- Test: `networth/DerivedHistoryTest.java`

**Interfaces:**
- Consumes: `balance_snapshots.derived` (Task 1); `sync.TransactionsChanged(userId, transactionIds, months)`.
- Produces: `DerivedHistory.rebuild(UUID userId, UUID accountId) -> int` (rows written).
  - For an account of kind `cash` or `debt` only. Its anchor is the first real snapshot: date `F`, balance `B`.
  - It deletes the account's derived rows and writes one derived row for each day from its earliest transaction date `E` through `F - 1`.
  - Cash: `balance(D) = B − Σ amount`. Debt: `balance(D) = B + Σ amount`. The sum runs over the account's transactions with `D < date ≤ F`, `pending = false`, and `parent_transaction_id is null` (a split's lines are never counted on top of the parent).
  - It writes nothing when `E ≥ F` or there's no real snapshot.
  - It is set-based: daily sums, then a running sum backward. Never one query per day.
- Produces: `DerivedHistory.rebuildAffected(UUID userId, Set<YearMonth> months)`. It rebuilds each cash or debt account of the user whose anchor month `YearMonth.from(F)` is on or after the earliest month in `months`.
- Produces: `DerivedHistoryListener`, a `@TransactionalEventListener(phase = BEFORE_COMMIT)` on `TransactionsChanged` that calls `rebuildAffected`.
- Produces: a startup backfill (`@Order(4)`) that calls `rebuild` for every cash or debt account with transactions before its first real snapshot and no derived rows yet. It runs in a transaction that takes `UserWriteLock` first.

- [ ] **Step 1: Write the failing tests**
  - `cashBalancesAreWorkedBackFromTransactions`: real snapshot Dec 10 = 1,000.00. Transactions on Dec 8 (−200.00), Dec 9 (+50.00), and Dec 10 (−30.00), and a pending Dec 9 (−999.00). Derived: Dec 9 = 1,030.00, Dec 8 = 880.00. Rows start at the earliest transaction date (Dec 8) and stop at Dec 9.
  - `debtBalancesMoveTheOtherWay`: a card with real Dec 10 = 500.00 (owed) and a purchase on Dec 10 of −40.00. Dec 9 = 460.00.
  - `splitLinesAreNotCountedTwice`: a parent of −100.00 with two lines of −60.00 and −40.00. The derived balance moves by 100.00 once.
  - `investmentsGetNoDerivedHistory`.
  - `lateTransactionRecomputesDerivedDaysOnly`: after the first rebuild, insert a transaction dated two months before `F` and publish `TransactionsChanged` inside a transaction. Derived days now start at that date and reflect it; every real row (`derived = false`) is unchanged.
  - `recentChangesDontRebuild`: a change only in a month after the anchor month writes nothing (row count and values unchanged).

- [ ] **Step 2: Run them and watch them fail**
  Run: `cd backend && ./mvnw test -Dtest=DerivedHistoryTest`

- [ ] **Step 3: Implement `DerivedHistory`, the listener, and the startup backfill as specified**

- [ ] **Step 4: Run the tests, then `./mvnw verify`.** Expected: PASS.

- [ ] **Step 5: Commit** `feat(networth): work cash and card history back from transactions before linking`

---

### Task 3: Net worth API

**Files:**
- Create: `networth/NetWorthMath.java` (pure), `networth/NetWorthRepository.java`, `networth/NetWorthService.java`, `networth/NetWorthController.java`, plus the records `NetWorthResponse`, `NetWorthGroup`, `NetWorthAccount`, `NetWorthHistoryResponse`, `NetWorthPoint`, and the enum `NetWorthRange`
- Test: `networth/NetWorthMathTest.java` (plain JUnit), `networth/NetWorthRepositoryTest.java`, `networth/NetWorthControllerTest.java` (`@WebMvcTest`, auth and 400s only)

**Interfaces:**
- Consumes: snapshots (Tasks 1–2). `accounts` columns, including `property` and `other_asset` once Task 5 adds them. Group the kinds by name as strings, so this task doesn't wait on Task 5.
- Produces `GET /api/v1/net-worth` → `NetWorthResponse(String total, String changeThisWeek, String currency, List<NetWorthGroup> groups)`.
  - `changeThisWeek` = live total minus the total on today − 7 days, or `null` when no account has a row that day.
  - `groups` always holds four entries, in order `cash`, `investments`, `liabilities`, `property`.
- `NetWorthGroup(String key, String total, int accountCount, List<NetWorthAccount> accounts)`:
  - `total` is the group's signed contribution (negative for liabilities).
  - `accounts` lists open, non-hidden accounts, other-currency ones included.
  - `accountCount = accounts.size()`.
- `NetWorthAccount(UUID id, String name, String kind, String balance, String currency, LocalDate balanceAsOf, boolean needsUpdate, String connectionStatus, boolean inNetWorth, String equity)`:
  - `balance` is as stored (debts positive), the same as `AccountResponse`.
  - `needsUpdate` comes from the same rule as `AccountResponse.needsUpdate`.
  - `inNetWorth = false` for other-currency or duplicate-pending accounts.
  - `equity` is non-null only for a `property` with a linked loan, once Task 5 adds that column (null until then).
- Produces `GET /api/v1/net-worth/history?range=30d|1y|all` → `NetWorthHistoryResponse(String range, List<NetWorthPoint> points)`, where `NetWorthPoint(LocalDate date, String value, boolean derived)`.
  - `30d`: daily from today − 29. `1y`: daily from today − 364. `all`: every 7th day counting back from yesterday, to the first day any counted account has a row.
  - The last point is always today, with the live total.
  - `derived` is true when any counted account's row that day is derived.
  - Days with no counted rows are omitted.
  - A bad `range` → `validation_failed`.
- Produces: `NetWorthMath.signed(String kind, BigDecimal balance) -> BigDecimal` (debt negated) and `NetWorthMath.group(String kind) -> String`, both pure.
- SQL: history is one `group by date` over `balance_snapshots` joined to `counted_accounts`, using the existing `(user_id, date)` index. Add no new table unless the Task 10 measurement fails.

- [ ] **Step 1: Write the failing tests**
  - `NetWorthMathTest`:
    - `debtsAreSubtracted`
    - `assetKindsAreAddedAndGrouped` (property and other_asset → `property`, hsa and crypto → `investments`)
  - `NetWorthRepositoryTest`:
    - `onlyCountedAccountsAddUp`: checking 2,000.00, hidden savings 500.00, card owing 300.00, a duplicate-pending linked account 2,000.00, and a CAD hand-entered account 1,000.00 on a USD install.
      - `total` = 2,200.00.
      - The CAD row is listed with `inNetWorth = false`.
      - The hidden account isn't listed, but its 500.00 is in the cash total.
    - `closedAccountCountsUntilItsCloseDate`: history on the day before `closed_on` includes it; on and after `closed_on`, it doesn't.
    - `liveTotalUsesTheLatestRowPerAccount`: one account last updated three days ago and one today. Both latest balances count.
    - `weekChangeComparesWithSevenDaysAgo` and `weekChangeIsNullWithoutHistory`.
    - `allRangeIsWeeklyAndEndsToday`: 30 days of rows give points on yesterday, yesterday − 7, … plus today.
    - `derivedDaysAreFlagged`.
    - `anotherUsersAccountsNeverCount`.
  - `NetWorthControllerTest`: 401 without a session; `range=week` → 400 `validation_failed`.

- [ ] **Step 2: Run them and watch them fail**
  Run: `cd backend && ./mvnw test -Dtest='NetWorthMathTest,NetWorthRepositoryTest,NetWorthControllerTest'`

- [ ] **Step 3: Implement.** Money becomes strings with `toPlainString()` at scale 2, like `AccountResponse`. "Today" is the owner's date.

- [ ] **Step 4: Run the tests, then `./mvnw verify`, then `cd frontend && npm run gen:api`.** Expected: PASS, and the regenerated types include `/api/v1/net-worth`.

- [ ] **Step 5: Commit** `feat(networth): serve live net worth, card totals, and history`

---

### Task 4: Stored merchant key

**Files:**
- Create: `backend/src/main/resources/db/migration/V11__merchant_key.sql`, `categories/MerchantKeyBackfill.java`
- Modify: `categories/CategorizationService.java` (`categorize`, `applyNewRule`), `categories/ReviewRepository.java` (read the column instead of computing it, if it does now)
- Test: `categories/CategorizationServiceTest.java`, `categories/MerchantKeyBackfillTest.java`

**Interfaces:**
- Produces: `transactions.merchant_key text` (nullable) and `create index transactions_user_merchant_key on transactions (user_id, merchant_key)`.
- Produces: `categorize(userId, ids)` writes `merchant_key = MerchantKey.of(merchant, description)` for every id it's given, hand-set rows included. It's computed in Java; `sync` never imports `categories`.
- Produces: `MerchantKeyBackfill.run()`, on startup (`@Order(2)`, after `StarterData` (0) and `CategoryBackfill` (1)) and callable from tests. It fills null keys per user in batches of 5,000, each batch in a transaction that takes `UserWriteLock` first.
- Produces: `applyNewRule(userId, merchantKey)` selects candidates with `where user_id = :userId and merchant_key = :merchantKey and category_source is distinct from 'user'`. The Java scan is gone; the return value is unchanged.

- [ ] **Step 1: Write the failing tests**
  - `syncedRowsGetTheirMerchantKey`: rows published through `TransactionsChanged` have `merchant_key` equal to `MerchantKey.of(...)`.
  - `backfillFillsMissingKeys`: rows inserted with `merchant_key = null` get keys after `run()`; rows of another user are untouched.
  - `newRuleAppliesThroughTheStoredKey`: three STARBUCKS rows (one hand-set) and one other. Apply the rule: the two non-hand-set STARBUCKS rows change, the months come back, and the hand-set row keeps its category.
  - `rowWithoutAKeyIsNotMatched` documents that the backfill must run first.

- [ ] **Step 2: Run them and watch them fail**
  Run: `cd backend && ./mvnw test -Dtest='CategorizationServiceTest,MerchantKeyBackfillTest'`

- [ ] **Step 3: Implement as specified.** The demo seeder's rows get keys through the categorize call it already makes, or through the backfill; check `DemoSeederTest` still passes.

- [ ] **Step 4: Run the tests, then `./mvnw verify`.** Expected: PASS.

- [ ] **Step 5: Commit** `perf(categories): apply a new rule through a stored, indexed merchant key`

---

### Task 5: Homes, cars, and other assets (backend)

**Files:**
- Create: `backend/src/main/resources/db/migration/V12__assets.sql`
- Create: `accounts/PropertyValuer.java`, `accounts/PropertyEstimate.java`, `accounts/RentCastProperties.java`, `accounts/RentCastPropertyValuer.java`, `accounts/AssetService.java`, `accounts/AssetController.java`, `accounts/PropertyRefresh.java`, plus the records `CreateAssetRequest`, `EstimateRequest`, `PropertyEstimateResponse`, `AssetOptionsResponse`
- Modify: `accounts/AccountKind.java` (+`PROPERTY`, `OTHER_ASSET`), `accounts/AccountService.java` (currency rule; a balance entry on a property sets `valuation_source = 'manual'`), `accounts/AccountResponse.java` (+`address`, `valuationSource`, `valueLow`, `valueHigh`, `valuedOn`, `linkedLoanId`), `accounts/UpdateAccountRequest.java` (+`linkedLoanId`), `UpdateReminders` (defaults), `networth/NetWorthRepository.java` (`equity`), `frontend/src/lib/account-kinds.ts` (labels; `KindSelect` keeps offering only the six existing kinds)
- Test: `accounts/RentCastPropertyValuerTest.java` (`MockRestServiceServer`, like `PlaidClient`'s tests), `accounts/AssetServiceTest.java`, `accounts/AssetControllerTest.java`, `accounts/AccountControllerTest.java` (currency rule)

**Interfaces:**
- **V12:**
  - Replace the kind check with one that adds `'property','other_asset'`. The V5 check is unnamed, so Postgres named it `accounts_kind_check`; confirm in a test database before writing the drop.
  - Add `address text`, `valuation_source text check (valuation_source in ('estimate','manual'))`, `value_low numeric(14,2)`, `value_high numeric(14,2)`, `valued_on date`, `linked_loan_id uuid references accounts(id) on delete set null`.
  - Add `check (address is null or kind = 'property')`.
  - Drop and recreate `counted_accounts` exactly as V8 defines it.
- `PropertyValuer { Optional<PropertyEstimate> estimate(String address); }`, with `PropertyEstimate(BigDecimal value, BigDecimal low, BigDecimal high)`.
- **`RentCastPropertyValuer`:**
  - Exists only when `rentcast.api-key` is set: `RENTCAST_API_KEY` in `application.yml`, read by `RentCastProperties(apiKey, baseUrl = "https://api.rentcast.io/v1")`.
  - Calls `GET {baseUrl}/avm/value?address=<address>` with header `X-Api-Key`, and maps `price`, `priceRangeLow`, and `priceRangeHigh`. Check the field names against https://developers.rentcast.io/reference/value-estimate before writing the mapping, and record what you found in the report. Also confirm RentCast covers only US addresses; the US-only rule is in design.md.
  - A 404 or a missing `price` → `Optional.empty()`. A 5xx, 429, or timeout → `ApiException(PROVIDER_UNAVAILABLE)` with a fixed message.
  - The address and key never appear in logs or errors.
- **Endpoints:**
  - `GET /api/v1/accounts/assets/options` → `AssetOptionsResponse(boolean addressLookup)`.
  - `POST /api/v1/accounts/assets/estimate` with `EstimateRequest(String address)` → `PropertyEstimateResponse(String value, String low, String high)`.
    - No valuer → `provider_not_configured`. No estimate → `not_found` ("We couldn't find an estimate for that address. Enter a value instead.").
  - `POST /api/v1/accounts/assets` with `CreateAssetRequest(String kind, String name, String address, String value, UUID linkedLoanId)` → `AccountResponse`.
    - `kind` is `property` or `other_asset`.
    - A `property` with an address and no value is valued by the lookup (`valuation_source = 'estimate'`, `valued_on` = today, range stored). With a typed value, it's `manual`.
    - `other_asset` requires a value. `linkedLoanId` must be the user's open `debt` account.
    - It writes today's snapshot. Currency = the home currency. `source = 'manual'`.
  - `POST /api/v1/accounts/{id}/revalue` re-runs the lookup for a property with an address and sets `valuation_source = 'estimate'` (to return from an override).
- **`PropertyRefresh`:** `@Scheduled(cron = "0 30 * * * *")`. It revalues each `estimate` property whose `valued_on` is 30 or more days ago in the owner's zone, writes today's snapshot, and logs failures with a fixed message.
- **Equity** (Task 3's `NetWorthAccount.equity`) = property balance − the linked loan's latest balance.
- **Reminders:** an `estimate` property → `never`. A `manual` property and an `other_asset` → `quarterly`.
- **Currency rule:** `POST /api/v1/accounts/manual` and `POST /api/v1/accounts/assets` with a currency other than `users.home_currency` → `validation_failed` ("Hand-entered accounts use your home currency until currency support arrives.").

- [ ] **Step 1: Write the failing tests**
  - `RentCastPropertyValuerTest`:
    - `mapsTheEstimateAndRange` (sends `X-Api-Key` and the encoded address)
    - `noMatchIsEmpty`
    - `serverErrorIsProviderUnavailable`
    - `keyAndAddressNeverAppearInTheMessage`
  - `AssetServiceTest`:
    - `homeByAddressIsValuedByTheLookup`: a fake `PropertyValuer` (a test class implementing the interface, not a mock framework) returns 420,000 / 400,000 / 440,000. The account, today's snapshot, and the range are stored.
    - `typedValueIsAManualOverride`
    - `revalueReturnsToTheEstimate`
    - `refreshRevaluesOnlyStaleEstimates`: 31 days old is revalued, 29 days and manual aren't.
    - `linkedLoanMustBeYourOpenDebt` → `validation_failed`.
    - `equityIsValueMinusTheLinkedLoan` (through `GET /api/v1/net-worth`).
    - `assetsCountInNetWorthUnderProperty`.
  - `AssetControllerTest`: `estimateWithoutAKeyIsProviderNotConfigured`, and the options endpoint says `addressLookup=false`.
  - `AccountControllerTest`: `manualAccountInTheOtherCurrencyIsRejected`.

- [ ] **Step 2: Run them and watch them fail**
  Run: `cd backend && ./mvnw test -Dtest='RentCastPropertyValuerTest,AssetServiceTest,AssetControllerTest,AccountControllerTest'`

- [ ] **Step 3: Implement as specified.** Inject the valuer as `Optional<PropertyValuer>` (Spring supplies `Optional.empty()` when no bean exists). Add `RENTCAST_API_KEY` to `.env.example` or the equivalent config docs, if the repo has one.

- [ ] **Step 4: Run the tests, then `./mvnw verify`, then `npm run gen:api`.** Expected: PASS.

- [ ] **Step 5: Commit** `feat(accounts): add homes valued by address, cars, and other assets`

---

### Task 6: Account detail API

**Files:**
- Create: `categories/AccountTransactionsController.java`, `categories/AccountTransactionsRepository.java`, plus the records `AccountTransactionPage`, `MonthFlow`
- Modify: `accounts/AccountController.java` + `AccountService.java` (`GET /api/v1/accounts/{id}`)
- Test: `categories/AccountTransactionsRepositoryTest.java`, `categories/AccountTransactionsControllerTest.java`, `accounts/AccountControllerTest.java`

**Interfaces:**
- Produces: `GET /api/v1/accounts/{id}` → `AccountResponse`. Another user's id or an unknown id → `not_found`.
- Produces: `GET /api/v1/accounts/{id}/transactions?cursor=&q=&limit=` → `AccountTransactionPage(List<TransactionRow> items, List<MonthFlow> months, String nextCursor)`.
  - `limit` defaults to 50, max 100.
  - Keyset `(date desc, id desc)`, with the same opaque base64url cursor format as the Review lists. Reuse their encoder; don't copy it.
  - Pending rows are included and flagged. Split lines are shown, not their parent.
  - `q`, when present, is a case-insensitive contains-match on `merchant` or `description`. `%`, `_`, and `\` are escaped, and it's bound as a parameter.
  - `months` holds a `MonthFlow(String month /* "2026-11" */, String moneyIn, String moneyOut, int count)` for every month that appears in `items`, over the whole month for that account, ignoring `q`. Pending rows are excluded; `moneyOut` is a positive amount; split parents are counted once (lines excluded).
  - Unknown or another user's account → `not_found`.

- [ ] **Step 1: Write the failing tests**
  - `pagesNewestFirstWithAStableCursor`: 120 rows, including same-date ties, page through with no duplicates or gaps.
  - `monthFlowsCoverTheWholeMonth`: the page shows 3 of November's 10 rows, but November's `moneyIn` and `moneyOut` and `count = 10` cover all 10.
  - `pendingIsListedButNotInTheTotals`.
  - `searchMatchesMerchantOrDescriptionAndEscapesWildcards`: `q = "50%"` matches only the row containing "50%".
  - `anotherUsersAccountIsNotFound`.
  - `GET /accounts/{id}`: found, and `not_found` for another user's account.

- [ ] **Step 2: Run them and watch them fail**
  Run: `cd backend && ./mvnw test -Dtest='AccountTransactionsRepositoryTest,AccountTransactionsControllerTest,AccountControllerTest'`

- [ ] **Step 3: Implement.** Use the existing index on transactions by account and date. Check the plan with `EXPLAIN` on the full-size data in Task 10.

- [ ] **Step 4: Run the tests, then `./mvnw verify`, then `npm run gen:api`.** Expected: PASS.

- [ ] **Step 5: Commit** `feat(categories): list an account's transactions by month with search`

---

### Task 7: The demo person's home and car

**Files:**
- Modify: `demo/DemoPersona.java`, `demo/DemoData.java` (if `Account` needs `valuationSource` or `linkedLoanKey`), `demo/DemoSeeder.java`, `CLAUDE.md` (account count in the seed command)
- Test: `demo/DemoPersonaTest.java`, `demo/DemoSeederTest.java`

**Interfaces:**
- **Home:** a `property` account, key `home`, named "Home", typed-in (`valuation_source = 'manual'`, no address), linked to the `mortgage` account.
  - Its daily balance starts at 405,000.00 on `MORTGAGE_OPENED` (2022-04-15) and grows 1% a year, linearly per day, rounded to cents. It's about 422,000 by late 2026.
- **Car:** an `other_asset` account, key `car`, named "Car".
  - Its daily balance starts at `CAR_LOAN_PRINCIPAL + 3,000.00` on `CAR_LOAN_OPENED` and declines linearly to exactly 18,000.00 on `today`.
- Both have no transactions; balances only. Both are counted, not hidden, and in the home currency.

- [ ] **Step 1: Write the failing tests**
  - `homeIsWorthAboutFourTwentyKAndLinkedToTheMortgage`: today's value is between 418,000 and 426,000, and `linkedLoanKey = "mortgage"`.
  - `carIsWorthEighteenThousandToday`.
  - `assetsHaveADailyBalanceFromTheirStart`.
  - `seederWritesTheHomeWithItsLinkedLoan`: after seeding, `linked_loan_id` points at the seeded mortgage, and `GET /api/v1/net-worth` lists both under `property`.
  - The existing invariants still hold: the persona is still "Silver, close to Gold" per `DemoPersonaTest`; update the account count assertions from 15 to 17.

- [ ] **Step 2: Run them and watch them fail**
  Run: `cd backend && ./mvnw test -Dtest='DemoPersonaTest,DemoSeederTest'`

- [ ] **Step 3: Implement as specified**

- [ ] **Step 4: Run the tests, then `./mvnw verify`.** Expected: PASS.

- [ ] **Step 5: Commit** `feat(demo): give the demo person their home and car`

---

### Task 8: Home — net worth and chart (frontend)

**Files:**
- Create: `docs/adr/0022-charts-with-recharts.md`
- Create: `frontend/src/features/home/api.ts`, `text.ts`, `NetWorthHeader.tsx`, `NetWorthChart.tsx`, `NetWorthChart.test.tsx`
- Modify: `frontend/src/features/home/HomePage.tsx`, `frontend/package.json` (`recharts`, an exact version at least two weeks old), `frontend/src/lib/query-keys.ts`
- Test: `NetWorthChart.test.tsx`

**Interfaces:**
- Consumes: `GET /api/v1/net-worth`, `GET /api/v1/net-worth/history?range=` (Task 3, generated types).
- **ADR 0022:** records the decision already made (design.md decision log). Considered: Recharts, Visx, Chart.js, hand-built SVG. Chosen: Recharts, because it fits React, is MIT, and is small enough. The cost: the accessibility layer (data table and keyboard scrubbing) is ours to build. Use `docs/adr/template.md`.
- **`NetWorthHeader`:** the label "Net worth"; the live total (large); the change ("+$1,240 this week" in gain green with a plus sign, a minus sign and debt red when negative, hidden when `null`).
- **`NetWorthChart({ points, range, onRangeChange })`:**
  - A Recharts line, accent `#5B3FD6`, with no grid and no axes except the start and end dates underneath.
  - Range buttons 30D, 1Y, All are a radio group (`aria-pressed` or `role="radio"`).
  - **Scrubbing:** dragging or hovering shows the amount and date at that point. The chart is focusable (`tabIndex=0`); Left and Right move one point, Home and End jump to the ends, and the shown value is announced in an `aria-live="polite"` region.
  - Derived points carry a note in the readout ("worked out from transactions").
  - A data table of every point (date, value) sits behind it: visually hidden, reachable by screen readers, with a "Show as table" toggle that makes it visible.
- **`HomePage`:** the header and chart card at the top (the cards come in Task 9). Loading and error states use the existing patterns. Nothing renders for rank, Road to Legend, or This month.

- [ ] **Step 1: Write the failing test** (`NetWorthChart.test.tsx`, Vitest + Testing Library)
  - `rendersADataTableOfEveryPoint`: 3 points → 3 table rows with `Intl`-formatted dates and values.
  - `arrowKeysMoveTheReadout`: focus the chart, press End then ArrowLeft → the live region shows the second-to-last point's value and date.

- [ ] **Step 2: Run it and watch it fail.** Run: `cd frontend && npx vitest run src/features/home`

- [ ] **Step 3: Write the ADR, install `recharts`, and implement as specified.** Match `01-desktop-home.png` (light) and `15-desktop-home-dark-mode.png` (dark), and check phone width against `16-web-app-on-a-phone-home.png`.

- [ ] **Step 4: Verify.** Run: `cd frontend && npx vitest run && npm run format && npm run lint && npm run build`. Expected: all pass.

- [ ] **Step 5: Commit** `feat(web): show live net worth and its history on home`

---

### Task 9: Home — account cards and Add an asset (frontend)

**Files:**
- Create: `frontend/src/features/home/AccountGroupCard.tsx`, `AddAssetDialog.tsx`
- Modify: `frontend/src/features/home/HomePage.tsx`, `api.ts`, `text.ts`

**Interfaces:**
- Consumes: `GET /api/v1/net-worth` groups (Task 3); `GET /api/v1/accounts/assets/options`, `POST /api/v1/accounts/assets/estimate`, `POST /api/v1/accounts/assets` (Task 5); `GET /api/v1/accounts` (the debt accounts for "Link a loan").
- **`AccountGroupCard({ group })`:** a header with the group name, "N accounts", and the signed subtotal (liabilities red with a minus sign). One row per account:
  - name
  - the status line: "Updated {relative}", amber "Entered by hand · {relative}" when `needsUpdate`, amber "Needs reconnect" when the connection status says so, "Not in net worth until currency support" when `!inNetWorth`, or "Equity $X" for a home with a loan
  - the balance
  - a chevron

  Each row is a link to `/accounts/:id`.
- **The Property & other card when empty:** a dashed border, the copy from the mockup ("Your car, home, or valuables. They count toward net worth and ranks."), and "+ Add an asset".
- **`AddAssetDialog`:** uses the shared `Modal`. It has two tabs, Home and Car or other.
  - **Home:** an address field and an "Estimated value" panel. When `addressLookup`, the estimate is fetched on blur or submit of the address and shows the value, the range, and "from nearby sales · updated monthly". Without lookup, or when no estimate is found, a value field shows instead.
  - "Mortgage on this home: Link a loan" is a select of open debt accounts.
  - **Car or other:** name and value.
  - Errors use `lib/errors.ts` messages. On success it invalidates the net worth, history, and accounts queries.

- [ ] **Step 1:** No tests for layout. Check the dialog's validation messages by running the app (Task 11).
- [ ] **Step 2: Implement as specified**, matching `01-desktop-home.png` and `13-desktop-add-a-home-address-lookup.png`.
- [ ] **Step 3: Verify.** Run: `cd frontend && npx vitest run && npm run format && npm run lint && npm run build`. Expected: all pass.
- [ ] **Step 4: Commit** `feat(web): show account cards on home and add homes, cars, and other assets`

---

### Task 10: Account detail (frontend) and the full-size performance check

**Files:**
- Create: `frontend/src/components/CategorySelect.tsx` (moved from `features/money`; update its imports there), `frontend/src/features/accounts/AccountDetailPage.tsx`, `TransactionList.tsx`
- Modify: `frontend/src/app/router.tsx` (`accounts/:id`), `frontend/src/features/accounts/api.ts`, `text.ts`, `AccountCard.tsx` (the account name links to its detail page), `frontend/package.json` (`@tanstack/react-virtual`, an exact version at least two weeks old)
- Modify: `backend/src/test/java/com/rankedfinance/demo/DemoSeederFullSizeTest.java`

**Interfaces:**
- Consumes: `GET /api/v1/accounts/{id}`, `GET /api/v1/accounts/{id}/transactions` (Task 6), `GET /api/v1/net-worth` (for "part of your $X net worth"), `GET /api/v1/categories` and `PATCH /api/v1/transactions/{id}/category` (M3a).
- **`AccountDetailPage`:**
  - A back link to Home, then the header: the name (with institution), a status badge ("Connected", "Needs reconnect", "Entered by hand", "Closed"), and the updated label.
  - "Account settings" links to `/settings`.
  - The balance card: "Counted in {group} · part of your {total} net worth", or "Not in net worth until currency support".
  - For a property: the estimate range, "valued {date}", equity, and "Use the estimate again" (`revalue`) when the value is an override.
  - A search box, debounced 300 ms, which resets the list.
- **`TransactionList`:**
  - `useInfiniteQuery` over the cursor, rendered with `@tanstack/react-virtual`'s window virtualizer.
  - Month header rows show "In {moneyIn} · Out {moneyOut}" from `months`.
  - Each row shows the date, merchant (or description), the inline `CategorySelect`, a "Pending" tag, and the amount (gain green with a plus sign for money in).
  - The next page loads when the last rendered row is within 10 rows of the end.
  - A category change invalidates this list, the Review queries, and net worth.
- **Performance check** (`DemoSeederFullSizeTest`, opt-in with `-Ddemo.fullSize=true`): after the seed, time (median of 5) and print `EXPLAIN (ANALYZE, BUFFERS)` for each query, and assert it stays under its budget:

  | Query | Budget |
  | --- | --- |
  | `NetWorthService.summary` | 100 ms |
  | history `30d` | 100 ms |
  | history `1y` | 150 ms |
  | history `all` | 200 ms |
  | Account detail first page for checking | 100 ms |
  | search `q=STARBUCKS` | 200 ms |
  | `applyNewRule(STARBUCKS)` | 500 ms |
  | `SnapshotFill.fillThrough(today)` when nothing is missing | 100 ms |

  A miss gets an index or a query fix (a new migration), not a raised budget.

- [ ] **Step 1: Extend `DemoSeederFullSizeTest` with the timings and budgets.** Run it: `cd backend && ./mvnw test -Dtest=DemoSeederFullSizeTest -Ddemo.fullSize=true`. Expected: every budget met, timings printed. Paste them into the report.
- [ ] **Step 2: Implement the frontend as specified**, matching `07-desktop-account-detail.png`. Leave out the "In your plan" and "Recurring" cards (M5).
- [ ] **Step 3: Verify.** Run: `cd frontend && npm run gen:api && npx vitest run && npm run format && npm run lint && npm run build`, and `cd backend && ./mvnw verify`. Expected: all pass.
- [ ] **Step 4: Commit** `feat(web): add account detail with transactions by month and search` (and, if Step 1 needed fixes, a separate `perf(...)` commit before it).

---

### Task 11: Browser check (with the maintainer)

Not a subagent task. After Task 10, the controller asks the maintainer before doing anything destructive.
- **Option A (needs explicit consent):** `docker compose down -v`, first-run setup again, then the seed (`--seed-demo`). Check Home (number, chart scrubbing by mouse and keyboard, 30D/1Y/All, four cards, Add an asset), Account detail (months, search, category change, scrolling through 10 years), and the M3a Money page, in light, dark, and at phone width.
- **Option B:** check against the existing Sandbox data only.
Findings become fix commits on the branch before the PR.
