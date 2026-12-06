# Plaid Sandbox spike (M2a Task 10)

- **Date:** 2026-12-05
- **Environment:** Plaid **Sandbox** only (`https://sandbox.plaid.com`, hard-coded in the harness). No production keys were used.
- **Harness:** a throwaway Maven project (`spike/plaid/`, on the unmerged branch `chore/plaid-sandbox-spike`) with raw JSON calls, a webhook receiver behind `cloudflared tunnel`, and a small local page that opens browser Link. Raw responses stayed in a local scratch folder; nothing from them is copied here except shapes.
- **Purpose:** input for the M2b plan. Nothing here is a decision until M2b's plan or an ADR records it.

## Summary: what changes M2b

1. **Don't use the plaid-java SDK's models for money; probably don't use the SDK at all.** Every money field in plaid-java 48.0.0 is a `java.lang.Double`, including `Transaction.getAmount()`, both balances (`getCurrent()`, `getAvailable()`), and `APR.getAprPercentage()`. That breaks the BigDecimal rule. The SDK also pulls in `org.json:json:20140107`, which is under "The JSON License" ("shall be used for Good, not Evil"). FSF and Debian treat that license as non-free, so it's a problem for an AGPL project. Its other dependencies are the Kotlin stdlib, OkHttp 4, Retrofit, Gson, and the retired Apache Oltu. **Recommendation:** call Plaid's JSON API with Spring's `RestClient`, map responses into our own records, and configure Jackson with `USE_BIG_DECIMAL_FOR_FLOATS`. We only use about 12 endpoints. This needs an ADR in M2b.
2. **Amounts and balances have more than 2 decimal places.** Examples: `amount: 12.202726`, `balances.current: 23631.9805`, `balances.available: 483.2307484`. 39 of 410 transactions for the dynamic test user had sub-cent amounts. `numeric(14,2)` needs an explicit rounding rule (suggestion: `HALF_EVEN` at the provider boundary, never later). It also needs a test.
3. **Plaid's sign is the opposite of a ledger's.** A positive `amount` is money **out** (a purchase); a negative one is money in. Credit card and loan `balances.current` are positive amounts owed, which matches our "debts are stored positive" rule.
4. **Pending to posted works as planned.** The pending transaction arrives in `removed`. In the same `/transactions/sync` response, the posted one arrives in `added` with `pending_transaction_id` pointing at it. `modified` was empty in every run.
5. **Webhook verification works with Nimbus JOSE + JWT** (Apache-2.0), end to end on every real webhook.
6. **Liabilities cover more than design.md assumed, but not everything.** `/liabilities/get` returns five arrays: `credit`, `student`, `mortgage`, `loan` (auto and consumer loans), and `line_of_credit` (HELOC). Coverage is still partial: a second credit card had no liability entry, a card's `minimum_payment_amount` can be `null`, and whole arrays can be missing from the response. The manual-APR fallback (ADR 0007) is needed.
7. **Optional products are billed once attached.** With `optional_products: ["investments"]`, both browser-linked Items listed investments in `billed_products`. Whether to request investments at all is a product and cost question (see Open questions).

## 1. Link: `/link/token/create`

All requests used `country_codes: ["US","CA"]`, `language: "en"`, and a `webhook`. Link tokens expire after **4 hours**.

| Settings | Result |
| --- | --- |
| `products: [transactions]`, `required_if_supported_products: [liabilities]`, `optional_products: [investments]`, `transactions.days_requested: 730` | Accepted |
| `products: [transactions, liabilities]`, 730 days | Accepted |
| `products: [transactions]`, `optional_products: [liabilities, investments]` | Accepted |
| `products: [transactions]`, `required_if_supported_products: [liabilities, investments]` | Accepted |
| `products: [liabilities]`, `optional_products: [transactions]` | Accepted (surprising) |
| `products: [transactions]`, `additional_consented_products: [liabilities, investments]` | Accepted |
| `days_requested: 731` | `INVALID_FIELD`: "transactions.days_requested must be in the interval [1, 730]" |
| A product in two arrays | `INVALID_PRODUCT`: "a product may not appear in more than one product array" |

**Investments can be optional.** Requiring liabilities (`products: [transactions, liabilities]`) blocks every institution that doesn't offer liabilities. In Sandbox, `/sandbox/public_token/create` at Tattersall FCU with `[transactions, liabilities]` returned `PRODUCTS_NOT_SUPPORTED` ("the following products are not supported by this institution: ["liabilities"]"). **Use `required_if_supported_products: [liabilities]`.**

**Browser check** with the first row's settings, run twice (First Gingham Credit Union and Tartan Bank; credentials `user_good` / `pass_good`):
- Both Items ended with `products` and `billed_products` = `[investments, liabilities, transactions]`.
- `consented_products` listed about ten products we never requested (`assets`, `identity`, `income_verification`, `signal`, and others), probably from dashboard-level consent defaults. We don't rely on it.
- Link added a phone/OTP step (`SUBMIT_PHONE`, `SUBMIT_OTP`, `VERIFY_PHONE`) before success.
- `onSuccess` metadata lists every selected account with `subtype` and `mask`, plus a `link_session_id`.
- `/transactions/sync` returned exactly 730 days of history (2024-12-05 to 2026-12-05).
- **Not covered:** the browser run never picked an institution without liabilities, so "required if supported" skipping liabilities in browser Link wasn't observed directly. Check it during M2b's Link work.

**Sandbox institutions** (`/institutions/get_by_id`). `/institutions/get` in Sandbox mirrors the real catalog of about 4,500 institutions, so use these ids:

| id | Name | Country | Liabilities | Investments | Notes |
| --- | --- | --- | --- | --- | --- |
| `ins_109508` | First Platypus Bank | US | yes | yes | |
| `ins_109509` | First Gingham Credit Union | US | yes | yes | |
| `ins_109510` | Tattersall Federal Credit Union | US | **no** | **no** | for the "liabilities not supported" path |
| `ins_109511` | Tartan Bank | US | yes | yes | |
| `ins_109512` | Houndstooth Bank | US | yes | yes | |
| `ins_116834` | Flexible Platypus Bank | US | no | no | |
| `ins_127287` | Platypus OAuth Bank | US | yes | yes | OAuth |
| `ins_43` | Tartan-Dominion Bank of Canada | CA | yes | yes | CAD balances; TFSA and RRSP subtypes |

**Test users:**
- `user_good` / `pass_good` returns 14 accounts: every type, including a business credit card. Its liabilities data is old (due dates in 2019–2020).
- `user_transactions_dynamic` (any password) returns 7 accounts and about 390 transactions over 730 days, including pending ones. `/transactions/refresh` posts some of the pending transactions and adds new ones, which made it the user for testing pending to posted.

## 2. Webhooks after linking

Observed timing, relative to Item creation:

| Path | What arrived |
| --- | --- |
| `/sandbox/public_token/create` | `TRANSACTIONS/INITIAL_UPDATE` after about 2–5 s, then `TRANSACTIONS/HISTORICAL_UPDATE` 0–2 s later |
| Browser Link | **Nothing until the public token was exchanged.** Then `INITIAL_UPDATE` (+3 s), `HISTORICAL_UPDATE` (+9 s), `INVESTMENTS_TRANSACTIONS/HISTORICAL_UPDATE` (+16 s) |
| `/transactions/refresh` with new data | `TRANSACTIONS_REMOVED`, `DEFAULT_UPDATE`, `SYNC_UPDATES_AVAILABLE` within 6 s, in varying order; `LIABILITIES/DEFAULT_UPDATE` about 25 s later |
| Link update mode finished | `LIABILITIES/DEFAULT_UPDATE` only; **no `ITEM/LOGIN_REPAIRED`** |

- **`SYNC_UPDATES_AVAILABLE` only arrives after the first `/transactions/sync` call for that Item.** Before that, only the legacy `INITIAL_UPDATE` / `HISTORICAL_UPDATE` codes arrive. M2b should run the first sync on `INITIAL_UPDATE` or straight after the exchange, and treat all three codes as "sync this Item".
- `SYNC_UPDATES_AVAILABLE` body: `{webhook_type, webhook_code, item_id, initial_update_complete, historical_update_complete, environment, webhook_message_id}`.
- Every body carries **`webhook_message_id`** (`whmsg_…`). Use it to dedupe retried webhooks.
- Webhook types we'll receive but don't use yet: `INVESTMENTS_TRANSACTIONS`, `LIABILITIES`. The receiver must return 200 and ignore unknown types and codes.
- Real webhooks come from `User-Agent: Go-http-client/2.0` with `Content-Type: application/json`. A browser opening the tunnel URL produced unsigned GET-style hits. Reject anything without a valid `Plaid-Verification` header.

**`/sandbox/item/fire_webhook`:**
- **Fired:** `SYNC_UPDATES_AVAILABLE`, `LOGIN_REPAIRED`, `PENDING_DISCONNECT`, and `USER_PERMISSION_REVOKED`.
- **Rejected:** `DEFAULT_UPDATE` without a `webhook_type` ("webhook_type must be specified"), `NEW_ACCOUNTS_AVAILABLE` (`SANDBOX_ACCOUNT_SELECT_V2_NOT_ENABLED`), and `ERROR` (`SANDBOX_PRODUCT_NOT_ENABLED`, the assets product).
- **A fired webhook only simulates the message.** After firing `USER_PERMISSION_REVOKED`, `/accounts/get` on that Item still worked. To actually break an Item, use `/sandbox/item/reset_login`.

## 3. Webhook verification

Verified on every real webhook (27 signed webhooks, all `OK`):

1. Parse `Plaid-Verification` as a compact JWS. Require `alg = ES256` and reject anything else, including `none`.
2. Read `kid` from the header. Fetch the key with `POST /webhook_verification_key/get {key_id}`. The response's `key` is a JWK with `alg: ES256`, `crv: P-256`, `kty: EC`, `use: sig`, `x`, `y`, `kid`, `created_at`, and `expired_at` (`null` while active). Cache it by `kid`, refetch for an unknown `kid`, and reject a key whose `expired_at` has passed. One `kid` signed everything during the spike.
3. Verify the signature (`ECDSAVerifier`).
4. Check `iat`: it was 0–1 s old on arrival. Reject anything older than 5 minutes.
5. SHA-256 the **raw request bytes** (hex) and compare them with the `request_body_sha256` claim in constant time. Hash before any JSON parsing. In Spring that means reading the body as `byte[]` or `String`, not as a deserialized object.

**Library:** Nimbus JOSE + JWT 10.11 (Apache-2.0). It's already familiar from Spring Security, and the code is about 25 lines. Spring Security's `spring-security-oauth2-jose` depends on Nimbus, so a direct dependency may not even be new. Check with `./mvnw dependency:tree` in M2b.

## 4. `/transactions/sync`

- `count` must be between **1 and 500** (`INVALID_FIELD`: "count must be in the interval [1, 500]"). The default is 100.
- Response fields: `added[]`, `modified[]`, `removed[]`, `has_more`, `next_cursor`, `transactions_update_status` (`HISTORICAL_UPDATE_COMPLETE` once ready), and `accounts[]`.
- **The `accounts[]` in a sync response changes from page to page** (5, 2, 3, 2 accounts on four pages of the same Item). It seems to include only accounts touched on that page. Don't use it as the account list; call `/accounts/get`.
- **The cursor** is an opaque base64 string of about 90–115 characters. A sync without a cursor returns the full current history. Store `next_cursor` only after the whole run (every page until `has_more: false`) is saved, in the same database transaction as the rows. *(The harness had exactly this bug: it saved the cursor from the wrong page, and the "incremental" sync re-sent everything. Re-sent rows reuse their `transaction_id`, so upserting by provider transaction id makes a replay harmless.)*
- **`removed[]` items are just `{transaction_id, account_id}`.**
- **Pending to posted:** after `/transactions/refresh` on `user_transactions_dynamic`, one incremental sync returned `added: 36` (18 still pending, 18 posted with `pending_transaction_id`), `removed: 18` (the old pending ids), and `modified: 0`. Matching is by id, never by amount, date, or description.
- **Mutation during pagination:** reproduced by paging with `count: 10`, calling `/transactions/refresh`, then continuing. The next page returned `TRANSACTIONS_SYNC_MUTATION_DURING_PAGINATION` ("Underlying transaction data changed since last page was fetched. Please restart pagination from last update."). Recovery: throw away the pages fetched so far and restart from the cursor the run began with, the last stored one.
- **Transaction fields we'd use:** `transaction_id`, `account_id`, `amount`, `iso_currency_code` (and `unofficial_currency_code`), `date` (posted date, `YYYY-MM-DD`, no time zone), `authorized_date` (always present here), `datetime` and `authorized_datetime` (null in Sandbox), `pending`, `pending_transaction_id`, `name`, `merchant_name`, `payment_channel`, and `personal_finance_category {primary, detailed, confidence_level, version: "v2"}`. The legacy `category[]` and `category_id` are still sent; ignore them. The `date` values are institution dates, not instants, so store them as `LocalDate` with no time-zone conversion.
- **`personal_finance_category` v2 primaries seen:** `BANK_FEES`, `ENTERTAINMENT`, `FOOD_AND_DRINK`, `GENERAL_MERCHANDISE`, `GENERAL_SERVICES`, `GOVERNMENT_AND_NON_PROFIT`, `INCOME`, `LOAN_DISBURSEMENTS`, `LOAN_PAYMENTS`, `MEDICAL`, `PERSONAL_CARE`, `TRANSFER_IN`, `TRANSFER_OUT`, `TRANSPORTATION`, `TRAVEL`. This is the "provider" step in the category pipeline. `TRANSFER_IN` and `TRANSFER_OUT` are hints for transfer matching, not proof of a transfer.

## 5. Accounts and liabilities

**`/accounts/get` types seen, and a proposed mapping to `AccountKind`:**

| Plaid `type/subtype` | Proposed kind |
| --- | --- |
| `depository/checking`, `savings`, `money market`, `cash management`, `cd` | `CASH` |
| `depository/hsa` | `HSA` |
| `investment/401k`, `ira`, `rrsp` | `RETIREMENT` |
| `investment/tfsa` | `RETIREMENT` or `INVESTMENT` (product question) |
| other `investment/*` | `INVESTMENT` |
| `credit/credit card` | `DEBT` |
| `loan/student`, `mortgage`, `auto`, `consumer`, `line of credit`, `home equity` | `DEBT` |
| anything unknown | Don't guess: import the account flagged for the owner to classify, or default by `type` (product question) |

- **`mask`** was always present and always 4 digits in Sandbox (`0000`, `1111`, …). Plaid's API reference documents it as nullable and up to 4 characters, so the duplicate check must handle a missing mask. Our `accounts.last4` check (`^[0-9]{4}$`) would reject a non-digit mask: store null instead, and don't fail the sync.
- **Balances:** `current`, `available` (null for CDs, investments, and most loans), `limit` (cards and HELOCs), and `iso_currency_code` (`CAD` for `ins_43`). Sub-cent values exist (see Summary 2).
- **`holder_category`**: `personal`, `business`, or absent. `user_good` has a **business credit card** (mask `9999`, $5,020). Whether business accounts count toward net worth is a product question.
- The dynamic user's accounts had placeholder balances (`current: 500` on several loans), so don't trust Sandbox balances for math tests. Use our own fixtures.

**`/liabilities/get` (`user_good`):**
- `credit[]`: `aprs[]`, each `{apr_type, apr_percentage, balance_subject_to_apr, interest_charge_amount}`. `apr_type` is one of `purchase_apr`, `cash_apr`, `balance_transfer_apr`, or `special` (a 0% promo). The dynamic user's card had only `purchase_apr` and `cash_apr`, with nulls for the balances. The card also has `minimum_payment_amount` (nullable), `last_statement_balance`, `next_payment_due_date`, and `is_overdue`.
  - **Which APR to use for our single `apr`:** `purchase_apr`. If it's missing, use the highest APR with a non-zero `balance_subject_to_apr`. If there's no APR at all, ask the owner (the manual fallback). Keep `special` out of it.
- `student[]`: `interest_rate_percentage`, `minimum_payment_amount`, `outstanding_interest_amount`, `expected_payoff_date`, …
- `mortgage[]`: `interest_rate {percentage, type: fixed|variable}`, `next_monthly_payment`, `escrow_balance`, …
- `loan[]` (auto): `interest_rate {percentage, type}`, `next_payment_amount`, `principal_balance`, `payoff_amount`, `loan_term_months`, …
- `line_of_credit[]` (HELOC): `interest_rate`, `aprs[]`, `minimum_payment_amount`, `credit_limit`, …
- **Gaps:** the business card (`9999`) had no `credit` entry. The dynamic Item's response had no `loan` or `line_of_credit` keys at all, not even empty arrays. Treat a missing key and an empty array the same way.
- APRs fit `numeric(6,3)`.
- A `LIABILITIES/DEFAULT_UPDATE` webhook lists `account_ids_with_new_liabilities` and `account_ids_with_updated_liabilities {account_id: [field names]}`. That's enough to refresh only what changed.

## 6. Broken logins and update mode

- `/sandbox/item/reset_login` → about 1.5 s later, an **`ITEM/ERROR`** webhook arrives with `error.error_code: "ITEM_LOGIN_REQUIRED"`. The webhook code is `ERROR`; there's no separate `LOGIN_REQUIRED` code, so read `error.error_code`.
- After that, `/accounts/get`, `/transactions/sync`, and `/liabilities/get` all return HTTP 400 `ITEM_ERROR` / `ITEM_LOGIN_REQUIRED`. `/item/get` still works and shows `item.error.error_code = ITEM_LOGIN_REQUIRED`, plus `status.transactions.last_failed_update`.
- **Update mode:** call `/link/token/create` with `access_token` and **no `products`**. Browser Link opened the institution directly, and `onSuccess` returned a public token that **doesn't need exchanging**: the access token stays the same. Afterwards the Item worked, and `item.error` was `null`.
  - No `LOGIN_REPAIRED` webhook arrived; only `LIABILITIES/DEFAULT_UPDATE`. M2b should mark the connection healthy from the frontend's `onSuccess` (`POST /api/v1/connections/{id}/reconnected`), then run a sync. It shouldn't wait for a webhook.
- `PENDING_DISCONNECT` body: `{reason: "INSTITUTION_MIGRATION", disconnect_time: <7 days out>}`. Show it as "reconnect before {date}".
- `USER_PERMISSION_REVOKED` body carries `error.error_code: "USER_PERMISSION_REVOKED"`. Treat it as disconnected: the owner has to link again.

## 7. Removing an Item

- `/item/remove` returns `{request_id}` and takes effect immediately. Every later call for that access token returns `ITEM_NOT_FOUND` (HTTP 400, `ITEM_ERROR`): `accounts/get`, `transactions/sync`, `item/get`, a second `item/remove`, `fire_webhook`, and `transactions/refresh`.
- **Our disconnect must treat `ITEM_NOT_FOUND` from `/item/remove` as success**, so a retried disconnect doesn't fail.
- Webhooks from before the removal (`INITIAL_UPDATE` and `HISTORICAL_UPDATE`, sent within the same few seconds) arrived. Nothing arrived afterwards over the next ~10 minutes. A late webhook for a removed Item must still return 200 and be ignored: look up the Item, find no connection, log the event without the id, and stop.

## 8. What tokens and ids look like (for the no-tokens-in-logs test)

| Value | Format | Secret? |
| --- | --- | --- |
| Access token | `access-sandbox-` + a lowercase UUID (8-4-4-4-12 hex). Production is `access-production-…` | **Yes** |
| Public token | `public-sandbox-` + UUID; single use, expires in 30 min | Short-lived; don't log |
| Link token | `link-sandbox-` + UUID; expires in 4 h | Don't log |
| Item id | 37 characters, `[A-Za-z0-9]` | No, but keep it out of logs anyway |
| Account id, transaction id | 37 characters, `[A-Za-z0-9]` | No |
| Sync cursor | Base64, about 90–115 characters | No |
| Webhook message id | `whmsg_` + about 14 base62 characters | No |
| Request id | 15 hex characters | No; useful in logs |

Regex for the log-scanning test: `(access|public|link)-(sandbox|development|production)-[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}`. The client secret is 30 hex characters; test it by planting a known value in the test config.

Plaid error bodies are `{error_type, error_code, error_message, display_message, documentation_url, request_id, suggested_action}`. They contain no tokens. Still, don't copy `error_message` into our problem details. Map `error_code` to our own `ErrorCode`.

## Draft: M2b `DataProvider` interface

The method list from ADR 0007, shaped by what the spike showed. The types are ours; nothing Plaid-specific escapes `sync/`.

```java
package com.rankedfinance.sync;

/** One bank-data source (Plaid now, SimpleFIN later). Implementations live in sync/<provider>. */
public interface DataProvider {

  ProviderId id(); // PLAID, SIMPLEFIN

  // --- connect ---------------------------------------------------------------------------

  /** Plaid: a link token (4 h). SimpleFIN: instructions for pasting a setup token. */
  ConnectStart startConnect(UserId user, ConnectMode mode); // mode: NEW or RECONNECT(connectionId)

  /** Plaid: exchange the public token. SimpleFIN: claim the setup token. Returns the encrypted credential. */
  NewConnection completeConnect(UserId user, String oneTimeCode);

  /** Plaid: /item/remove; ITEM_NOT_FOUND counts as success. */
  void disconnect(StoredCredential credential);

  // --- read ------------------------------------------------------------------------------

  /** /accounts/get + /liabilities/get, merged per account. */
  List<ProviderAccount> listAccounts(StoredCredential credential);

  /**
   * One complete page run: every page until has_more is false, or a restart from {@code cursor}
   * on a mutation-during-pagination error (bounded retries). The caller saves the rows and the
   * new cursor in one transaction.
   */
  TransactionBatch syncTransactions(StoredCredential credential, Optional<String> cursor);

  ConnectionStatus status(StoredCredential credential); // /item/get

  // --- push (Plaid only) -----------------------------------------------------------------

  /** Verifies the signature and maps the body; never trusts an unverified body. */
  Optional<ProviderEvent> parseWebhook(byte[] rawBody, Map<String, String> headers);
}

record ProviderAccount(
    String providerAccountId,   // 37-char Plaid account_id
    String name,
    String rawType, String rawSubtype, // kept for display and re-mapping
    AccountKind kind,           // mapped in sync/plaid, see section 5
    Optional<String> last4,     // null unless 4 digits
    String currency,
    BigDecimal currentBalance,  // rounded HALF_EVEN to 2 dp at this boundary
    Optional<BigDecimal> availableBalance,
    Optional<BigDecimal> creditLimit,
    Optional<BigDecimal> apr,   // purchase_apr rule; empty → manual fallback
    Optional<BigDecimal> minimumPayment,
    boolean business) {}

record TransactionBatch(
    List<ProviderTransaction> added,
    List<ProviderTransaction> modified,
    List<RemovedTransaction> removed,  // {providerTransactionId, providerAccountId}
    String nextCursor) {}

record ProviderTransaction(
    String providerTransactionId,
    String providerAccountId,
    LocalDate date,                    // institution date; no zone conversion
    Optional<LocalDate> authorizedDate,
    BigDecimal amount,                 // OUR sign: positive = money in; flipped from Plaid
    String currency,
    boolean pending,
    Optional<String> replacesPendingId, // Plaid pending_transaction_id
    String description, Optional<String> merchant,
    Optional<String> providerCategory) {} // e.g. "FOOD_AND_DRINK/FOOD_AND_DRINK_GROCERIES"

sealed interface ProviderEvent {
  record SyncAvailable(String externalConnectionId, String messageId) implements ProviderEvent {}  // INITIAL/HISTORICAL/DEFAULT_UPDATE, SYNC_UPDATES_AVAILABLE
  record LoginRequired(String externalConnectionId, String messageId) implements ProviderEvent {}  // ITEM/ERROR + ITEM_LOGIN_REQUIRED
  record DisconnectSoon(String externalConnectionId, Instant at, String messageId) implements ProviderEvent {}
  record Revoked(String externalConnectionId, String messageId) implements ProviderEvent {}        // USER_PERMISSION_REVOKED, USER_ACCOUNT_REVOKED
  record LiabilitiesChanged(String externalConnectionId, Set<String> accountIds, String messageId) implements ProviderEvent {}
  record Ignored(String reason) implements ProviderEvent {} // known but unused, e.g. INVESTMENTS_TRANSACTIONS
}
```

Notes on the draft:
- **Sign convention:** whether `amount` uses our sign or Plaid's has to be decided once and written down (ADR or design.md). The draft flips at the boundary so nothing outside `sync/` sees Plaid's convention.
- `parseWebhook` takes raw bytes because the body hash must be checked before parsing.
- There's no `syncBalances` method. Plaid's balances come from `/accounts/get`, which we'd call after each transaction sync and on `LIABILITIES/DEFAULT_UPDATE`. `/accounts/balance/get` (live balances, billed separately) isn't needed, and design.md already rules out "sync now".
- `ConnectMode.RECONNECT` covers update mode: same access token, no exchange, and the frontend reports success.

## Open questions for M2b (product, not technical)

1. **Investments:** request them as an optional product? They're billed once attached, and we don't use holdings or investment transactions until a later milestone. Balances for investment accounts come from `/accounts/get` with transactions alone.
2. **Business accounts** (`holder_category: business`): include them in net worth and ranks, exclude them, or ask the owner per account?
3. **TFSA:** `RETIREMENT` or `INVESTMENT`?
4. **Unknown Plaid subtypes:** default by `type`, or hold the account for the owner to classify?
5. **Rounding:** confirm `HALF_EVEN` to 2 dp at the provider boundary for amounts and balances.

## Answered in M2b (Sandbox end to end, Dec 5, 2026)

Checked against the M2b code with real Sandbox Items, browser Link, and webhooks through `cloudflared`.

- **Investments with `additional_consented_products`:** an Item linked with `products: [transactions]`, `required_if_supported_products: [liabilities]`, and `additional_consented_products: [investments]` (Tattersall FCU) reported `products` and `billed_products` as `["transactions"]` only. Consent alone doesn't bill investments, unlike `optional_products` (Summary 7), so the link token keeps asking for that consent.
- **Liabilities not supported:** Tattersall FCU links in browser Link with `required_if_supported_products: [liabilities]`. Its accounts import and sync with no liabilities terms.
- **OAuth redirect:** Platypus OAuth Bank links and returns to `/plaid/oauth`, which resumes Link with the stored link token. The redirect URI has to be on the dashboard's Allowed redirect URIs list first. Otherwise every `/link/token/create` call that sends `redirect_uri` is refused, including for non-OAuth banks.
- **Webhooks arrive in pairs:** Plaid can send two webhooks within the same second. The verification-key lookup lets the second one wait for the first one's key fetch rather than rejecting it.
- **Disconnect warnings:** `PENDING_DISCONNECT` is resolved only by update-mode Link. Syncs keep succeeding until the cutoff, so only a successful reconnect clears the warning (design.md, Sync).
