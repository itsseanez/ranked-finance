# Merchant Logos and Category Icons Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Every transaction row on Account detail starts with a colored tile: the merchant's logo when Plaid supplied one, otherwise an icon for the row's category.

**Architecture:** Step 1 is frontend only: a `TransactionMark` tile with a category-group color and a `lucide-react` icon. Step 2 adds merchant logos: Plaid's `logo_url` travels through the normalized `ProviderTransaction`, sync publishes a `MerchantLogosOffered` event, and a listener in `categories` (which already owns `merchant_key`) downloads each new merchant's PNG after the sync commits, works out its tile color, and stores both in `merchant_logos`. Transaction rows carry `merchantLogoId` and `merchantLogoColor`; the PNG is served from `/api/v1/merchant-logos/{id}`.

**Tech Stack:** Java 25, Spring Boot 4, `JdbcClient`, Flyway, `java.net.http.HttpClient`, `javax.imageio.ImageIO`; React 19, Tailwind v4, `lucide-react`, Vitest.

**Spec:** `docs/superpowers/specs/2026-12-10-merchant-logos-design.md`

## Global Constraints

- The browser never loads an image from a third party; logos are served only from `/api/v1/`.
- A logo download never delays, fails, or rolls back a sync: it runs after the sync's transaction commits, and every failure is caught and logged.
- Downloads: `https` only; host must be in `app.merchant-logos.allowed-hosts` (env `MERCHANT_LOGO_HOSTS`, default `plaid-merchant-logos.plaid.com`); no redirects; 5-second timeout; at most 262144 bytes; must start with the PNG signature.
- A failed download stores a row with a null image and is not retried for 30 days.
- Logs name no URL and no exception message (fixed messages only, as `AccountsChangedListener` does).
- Every query is scoped to `user_id`; SQL is parameterized.
- Providers are swappable (ADR 0007): no Plaid field outside `sync/plaid`; `sync` must not import `categories` (that would be a module cycle; `ModularityTest` fails).
- Tile: 36 px (`size-9 rounded-lg`), the same box as `InstitutionMark`'s `md`; `aria-hidden`; the category is always written as text beside it.
- Category-group icons are drawn in white or near-black (`#0A0A0A`), whichever contrasts more with the group color, and the contrast is at least 3:1.
- Logo tile color: the most-used opaque color. If at least half the logo's border pixels are opaque, use it as is; if the logo is a mark on a transparent background, use a light tint (12% color, 88% white). A logo with no opaque pixels has no color (null), and the frontend uses the neutral tile.
- Schema change is a new Flyway file: `V24__merchant_logos.sql`. Grants come from V4's default privileges; don't add any.
- No new dependencies.
- API types are regenerated with `npm run gen:api`, never hand-edited.

## Review Focus

1. **A merchant appears many times in one sync** (Plaid's first pull: hundreds of Kroger rows). Expect one download per merchant key, not one per transaction. Pinned in Task 5 (`offersForTheSameMerchantDownloadOnce`).
2. **A first sync with hundreds of new merchants.** Expect at most 100 downloads per event; the rest are tried the next time that merchant shows up. Pinned in Task 5 (`downloadsAtMostOneHundredPerEvent`).
3. **A merchant whose logo download failed last week shows up again.** Expect no retry until 30 days have passed, then one retry. Pinned in Task 5 (`failedLogoIsRetriedOnlyAfterThirtyDays`).
4. **Another user's logo id is requested.** Expect 404, the same as a missing one. Pinned in Task 6 (`anotherUsersLogoIsNotFound`).
5. **A category key the icon map doesn't know** (a category added later). Expect its group's icon and color, then the generic tag icon on neutral. Pinned in Task 1 (`unknownCategoryFallsBackToItsGroup`, `unknownGroupFallsBackToGeneric`).

---

### Task 1: Category icon tile

**Files:**
- Create: `frontend/src/components/category-icons.ts`
- Create: `frontend/src/components/TransactionMark.tsx`
- Test: `frontend/src/components/category-icons.test.ts`
- Modify: `frontend/src/features/accounts/TransactionList.tsx` (put the tile between the date and the merchant column)

**Interfaces:**
- Produces: `categoryLook(categoryKey: string | null | undefined): { Icon: LucideIcon; background: string; foreground: string }`, plus `contrastRatio(a: string, b: string): number` (WCAG relative-luminance formula, hex in).
- Produces: `<TransactionMark categoryKey={...} />`. Task 7 adds `merchantLogoId` and `merchantLogoColor` props.

- [ ] **Step 1: Write the failing tests** in `category-icons.test.ts`:

```ts
test("exact category key wins", () => {
  expect(categoryLook("food.groceries").Icon).not.toBe(categoryLook("food.restaurants").Icon);
});
test("unknownCategoryFallsBackToItsGroup", () => {
  expect(categoryLook("food.not_a_real_key")).toEqual(categoryLook("food"));
});
test("unknownGroupFallsBackToGeneric", () => {
  const generic = categoryLook("nope.nothing");
  expect(generic).toEqual(categoryLook(null));
  expect(generic.Icon).toBe(Tag);
});
test("uncategorized is neutral with a question mark", () => {
  expect(categoryLook("other.uncategorized").Icon).toBe(CircleHelp);
});
test.each(GROUP_KEYS)("%s icon contrasts at least 3:1", (key) => {
  const { background, foreground } = categoryLook(key);
  expect(contrastRatio(background, foreground)).toBeGreaterThanOrEqual(3);
});
```

`GROUP_KEYS` is the 19 group keys from `backend/src/main/resources/categories/categories.json`: `income, transfer, housing, utilities, food, transport, insurance, health, debt, shopping, entertainment, travel, personal, family, giving, gov, services, cash, other`. Check the real category keys in that file for the first and fourth tests (use real keys from two different `food.*` categories, and the actual uncategorized key).

- [ ] **Step 2: Run them to verify they fail**

Run: `cd frontend && npx vitest run src/components/category-icons.test.ts`
Expected: FAIL, module not found.

- [ ] **Step 3: Implement `category-icons.ts`**

- One entry per group (color plus icon), and per-category icons where a category has a clearer one than its group.
- `foreground` is whichever of `#FFFFFF` and `#0A0A0A` gives the higher `contrastRatio` with the background.
- Groups that sit next to each other in the list (income and transfer, food and shopping) get visibly different colors.
- The generic fallback and uncategorized use a neutral gray tile.

- [ ] **Step 4: Implement `TransactionMark.tsx` and use it in `TransactionList.tsx`**

The tile is `grid size-9 shrink-0 place-items-center rounded-lg` with an inline `style` background and foreground, and the icon at `size-5`. Add no copy and no test for the markup.

- [ ] **Step 5: Run the tests, format, lint**

Run: `cd frontend && npx vitest run && npm run format && npm run lint`
Expected: all pass, no lint errors.

- [ ] **Step 6: Check it in the browser** against `design/images/07-desktop-account-detail.png`. Rows keep their layout, with the tile added on the left, in light and dark mode.

- [ ] **Step 7: Commit**

```bash
git add frontend/src/components frontend/src/features/accounts/TransactionList.tsx
git commit -m "feat(web): show a category icon tile on each transaction"
```

### Task 2: Logo tile color

**Files:**
- Create: `backend/src/main/java/com/rankedfinance/categories/LogoTileColor.java`
- Test: `backend/src/test/java/com/rankedfinance/categories/LogoTileColorTest.java`

**Interfaces:**
- Produces: `static Optional<String> LogoTileColor.of(BufferedImage image)` returns `#rrggbb` in lowercase, or empty when no pixel is opaque.

- [ ] **Step 1: Write the failing tests**

Build each image in the test with `new BufferedImage(w, h, TYPE_INT_ARGB)`.

| test | image | expected |
|---|---|---|
| `opaqueBackgroundIsUsedAsIs` | 20×20 solid `#cc0000`, centre 6×6 white | `#cc0000` |
| `transparentMarkGetsALightTint` | 20×20 transparent, centre 10×10 `#cc0000` | `#f9e0e0` (12% of `#cc0000` mixed with white, rounded) |
| `antiAliasedShadesCountAsOneColor` | 20×20, the top 60% split between `#1a73e8` and `#1c75ea`, the bottom 40% white | the blue average, within 2 per channel of `#1b74e9` |
| `fullyTransparentHasNoColor` | 10×10 all alpha 0 | empty |
| `halfTransparentPixelsAreIgnored` | 20×20 alpha 100 `#00ff00`, centre 4×4 opaque `#0000ff` | the light tint of `#0000ff` |

- [ ] **Step 2: Run them to verify they fail**

Run: `cd backend && ./mvnw test -Dtest=LogoTileColorTest`
Expected: compile failure, `LogoTileColor` missing.

- [ ] **Step 3: Implement `LogoTileColor.of`**

- A pixel counts as opaque when alpha ≥ 128.
- Bucket each channel by `(c + 16) / 32`.
- Pick the most common bucket and report the average of the real pixels in it.
- The border is the outermost ring of pixels. If at least half of it is opaque, return the average as is; otherwise return `round(c * 0.12 + 255 * 0.88)` per channel.

Add a one-line Javadoc comparing `BufferedImage` to a canvas `ImageData` for the maintainer.

- [ ] **Step 4: Run the tests to verify they pass**

Run: `cd backend && ./mvnw test -Dtest=LogoTileColorTest`
Expected: PASS (5 tests).

- [ ] **Step 5: Commit**

```bash
git add backend/src/main/java/com/rankedfinance/categories/LogoTileColor.java backend/src/test/java/com/rankedfinance/categories/LogoTileColorTest.java
git commit -m "feat(categories): work out a logo's tile color"
```

### Task 3: Safe logo download

**Files:**
- Create: `backend/src/main/java/com/rankedfinance/categories/MerchantLogoProperties.java`
- Create: `backend/src/main/java/com/rankedfinance/categories/LogoDownloader.java`
- Modify: `backend/src/main/resources/application.yaml` (under `app:`):

```yaml
merchant-logos:
  allowed-hosts: ${MERCHANT_LOGO_HOSTS:plaid-merchant-logos.plaid.com} # comma-separated
```

- Test: `backend/src/test/java/com/rankedfinance/categories/LogoDownloaderTest.java`

**Interfaces:**
- Produces: `@ConfigurationProperties("app.merchant-logos") record MerchantLogoProperties(List<String> allowedHosts)`.
- Produces: `class LogoDownloader` with:
  - `boolean allowed(String url)`: true only for a parseable `https` URL whose host equals an allowed host, ignoring case. No subdomain matching, no user-info, and the default port only.
  - `Optional<byte[]> download(URI uri)`: no allowlist check here, so a test can point it at a local server. It returns the bytes only when the status is 200, the body is at most 262144 bytes, and the body starts with the 8-byte PNG signature. Otherwise it returns empty. It never throws.
  - `Optional<byte[]> fetch(String url)`: `allowed(url) ? download(URI.create(url)) : Optional.empty()`.
- Uses `HttpClient` with `followRedirects(NEVER)`, a 5-second connect timeout and a 5-second request timeout. The body is read as an `InputStream` and reading stops after 262145 bytes.

- [ ] **Step 1: Write the failing tests**

- `allowed`: true for `https://plaid-merchant-logos.plaid.com/walmart_1100.png`. False for:
  - `http://plaid-merchant-logos.plaid.com/a.png`
  - `https://evil.example/a.png`
  - `https://plaid-merchant-logos.plaid.com.evil.example/a.png`
  - `https://user@plaid-merchant-logos.plaid.com/a.png`
  - `https://plaid-merchant-logos.plaid.com:8443/a.png`
  - `not a url`
  - `null`
- `download` against a JDK `com.sun.net.httpserver.HttpServer` on port 0. Explain it in a comment as the JDK's built-in equivalent of a tiny Express server.
  - `returnsAPng`: serves a real 1×1 PNG written by `ImageIO`. Expect the same bytes.
  - `refusesNonPng`: serves `<html>`. Expect empty.
  - `refusesOversized`: serves the PNG signature plus 262144 more bytes. Expect empty.
  - `doesNotFollowRedirects`: a 302 to a path that serves a PNG. Expect empty.
  - `refusesNon200`: 404. Expect empty.
  - `slowServerTimesOut`: the handler sleeps 6 s. Expect empty. To keep the suite fast, the timeout is constructor-injected: 200 ms in the test (handler sleeps 1 s), 5 s in production.

- [ ] **Step 2: Run them to verify they fail**

Run: `cd backend && ./mvnw test -Dtest=LogoDownloaderTest`
Expected: compile failure.

- [ ] **Step 3: Implement `MerchantLogoProperties` and `LogoDownloader`** (a `@Component`, with the timeout overridable through a package-private constructor). Register the properties the same way the existing `@ConfigurationProperties` records are (see `RentCastProperties`).

- [ ] **Step 4: Run the tests to verify they pass**

Run: `cd backend && ./mvnw test -Dtest=LogoDownloaderTest`
Expected: PASS.

- [ ] **Step 5: Commit**

```bash
git add backend/src/main/java/com/rankedfinance/categories/MerchantLogoProperties.java backend/src/main/java/com/rankedfinance/categories/LogoDownloader.java backend/src/main/resources/application.yaml backend/src/test/java/com/rankedfinance/categories/LogoDownloaderTest.java
git commit -m "feat(categories): download merchant logos only from allowed hosts"
```

### Task 4: Logo URL through sync

**Files:**
- Modify: `backend/src/main/java/com/rankedfinance/sync/ProviderTransaction.java` (add `String merchantLogoUrl` as the last component)
- Modify: `backend/src/main/java/com/rankedfinance/sync/plaid/PlaidJson.java`. Add to `Transaction`:
  - `String logoUrl`
  - `List<Counterparty> counterparties`
  - a new `record Counterparty(String name, String logoUrl)`
- Modify: `backend/src/main/java/com/rankedfinance/sync/plaid/PlaidTransactions.java` (`logoUrl`, otherwise the first counterparty with a non-null `logoUrl`, otherwise null)
- Create: `backend/src/main/java/com/rankedfinance/sync/MerchantLogosOffered.java`
- Modify: `backend/src/main/java/com/rankedfinance/sync/ConnectionSyncer.java` (`saveTransactions`)
- Modify: every `new ProviderTransaction(` call in main and test code (pass `null`)
- Test: `backend/src/test/java/com/rankedfinance/sync/plaid/PlaidTransactionsTest.java`, `backend/src/test/java/com/rankedfinance/sync/ConnectionSyncerTest.java`

**Interfaces:**
- Produces: `public record MerchantLogosOffered(UUID userId, List<OfferedLogo> logos)` with a nested `public record OfferedLogo(String merchant, String description, String url)`. The list is copied, as `TransactionsChanged` does.
- `saveTransactions` publishes it right after `TransactionsChanged`, only when at least one saved row (account not skipped) has a non-null `merchantLogoUrl`. There's one entry per such row, and duplicates are fine because Task 5 groups them by merchant key.

- [ ] **Step 1: Write the failing tests**

- `PlaidTransactionsTest`:
  - `usesTheTransactionLogo`: `logoUrl` set, so `merchantLogoUrl` equals it.
  - `fallsBackToTheFirstCounterpartyLogo`: `logoUrl` null, counterparties `[ {name:"a", logoUrl:null}, {name:"b", logoUrl:"https://…/b.png"} ]`, so the result is the `b` URL.
  - `noLogoIsNull`.
- `ConnectionSyncerTest`:
  - `offersLogosForSavedRows`: the fake provider returns two rows with URLs (one on a skipped account) and one without. Expect exactly one `MerchantLogosOffered` with a single entry whose `merchant`, `description` and `url` match the saved row.
  - `noLogosNoEvent`: no URLs, so `events.stream(MerchantLogosOffered.class)` is empty.

- [ ] **Step 2: Run them to verify they fail**

Run: `cd backend && ./mvnw test -Dtest='PlaidTransactionsTest,ConnectionSyncerTest'`
Expected: compile failure.

- [ ] **Step 3: Implement the record changes, the Plaid mapping, the event and the publish**

- [ ] **Step 4: Run the tests to verify they pass, plus the module check**

Run: `cd backend && ./mvnw test -Dtest='PlaidTransactionsTest,ConnectionSyncerTest,PlaidDataProviderTest,TransactionRepositoryTest,PendingCleanupTest,ModularityTest'`
Expected: PASS.

- [ ] **Step 5: Commit**

```bash
git add -A backend/src
git commit -m "feat(sync): pass the provider's merchant logo along with each transaction"
```

### Task 5: Store logos after sync

**Files:**
- Create: `backend/src/main/resources/db/migration/V24__merchant_logos.sql`
- Create: `backend/src/main/java/com/rankedfinance/categories/MerchantLogoRepository.java`
- Create: `backend/src/main/java/com/rankedfinance/categories/MerchantLogos.java` (the service)
- Create: `backend/src/main/java/com/rankedfinance/categories/MerchantLogosListener.java`
- Test: `backend/src/test/java/com/rankedfinance/categories/MerchantLogoRepositoryTest.java` (`@JdbcTest`)
- Test: `backend/src/test/java/com/rankedfinance/categories/MerchantLogosTest.java`

The migration:

```sql
-- A merchant's logo as its provider supplied it, one per merchant per user, shown on each of that
-- merchant's transactions. image is null when the download failed; attempted_at says when, so a
-- failed logo is retried only after 30 days.
create table merchant_logos (
  id           uuid primary key,
  user_id      uuid not null references users(id) on delete cascade,
  merchant_key text not null,
  image        bytea check (octet_length(image) <= 262144),
  tile_color   text check (tile_color ~ '^#[0-9a-f]{6}$'),
  attempted_at timestamptz not null,
  unique (user_id, merchant_key)
);
```

**Interfaces:**
- Consumes: `LogoDownloader.fetch(String)` (Task 3), `LogoTileColor.of(BufferedImage)` (Task 2), `MerchantLogosOffered` (Task 4), and the existing `MerchantKey.of(String merchantOrNull, String description)`.
- Produces from `MerchantLogoRepository`:
  - `Map<String, Instant> attempts(UUID userId, Collection<String> merchantKeys)`
  - `void save(UUID userId, String merchantKey, byte[] imageOrNull, String tileColorOrNull, Instant attemptedAt)` (an upsert on `(user_id, merchant_key)`; a new id only on insert)
  - `Optional<byte[]> image(UUID userId, UUID id)` (empty when it isn't this user's or the image is null)
- Produces from `MerchantLogos`:
  - `void store(UUID userId, List<OfferedLogo> logos)`
  - Inject a `Clock`.
  - Group by merchant key and keep the first URL per key.
  - Skip blank keys, and keys attempted less than 30 days ago.
  - Take at most 100 keys.
  - For each one, `fetch`. On bytes, decode with `ImageIO.read`; if that returns null, count it as a failure. Then save the image and color, or save a failure.
  - Each save runs in its own `REQUIRES_NEW` transaction, the same reason as in `AccountsChangedListener`. That class has the comment explaining why.
- `MerchantLogosListener`: `@TransactionalEventListener(phase = AFTER_COMMIT)` calls `store`. Catch `RuntimeException` and log a fixed message, as `AccountsChangedListener` does.

- [ ] **Step 1: Write the failing tests**

- `MerchantLogoRepositoryTest`:
  - `saveThenReadBack`
  - `saveTwiceUpdatesInPlace` (same id, new image, new `attempted_at`)
  - `imageIsScopedToTheUser` (user B gets empty for user A's id)
  - `failedRowHasNoImage`
  - `attemptsOnlyForThisUser`
- `MerchantLogosTest`: a `@JdbcTest` with `MerchantLogos`, the repository, a fixed `Clock`, and a `LogoDownloader` subclass test double that overrides `fetch` and records the URLs it was asked for. The downloader is the outside-world boundary, like `DataProvider`.
  - `offersForTheSameMerchantDownloadOnce`: three offers for `KROGER #123`, one fetch.
  - `downloadsAtMostOneHundredPerEvent`: 150 distinct merchants, 100 fetches.
  - `failedLogoIsRetriedOnlyAfterThirtyDays`: a failure saved at `now - 29 days` gets no fetch; at `now - 31 days` it gets one.
  - `storedLogoIsNotFetchedAgain`
  - `notAPngImageIsStoredAsAFailure`: the fake returns PNG-signature bytes that `ImageIO` can't decode, so the row has a null image and `attempted_at = now`.
  - `savesTheTileColor`: the fake returns a solid `#cc0000` 4×4 PNG, so the row has `tile_color = '#cc0000'`.

- [ ] **Step 2: Run them to verify they fail**

Run: `cd backend && ./mvnw test -Dtest='MerchantLogoRepositoryTest,MerchantLogosTest'`
Expected: compile failure.

- [ ] **Step 3: Implement the migration, repository, service and listener**

- [ ] **Step 4: Run the tests to verify they pass, plus the module check**

Run: `cd backend && ./mvnw test -Dtest='MerchantLogoRepositoryTest,MerchantLogosTest,ModularityTest'`
Expected: PASS.

- [ ] **Step 5: Commit**

```bash
git add -A backend/src
git commit -m "feat(categories): store each merchant's logo and tile color after sync"
```

### Task 6: Serve logos with transaction rows

**Files:**
- Modify: `backend/src/main/java/com/rankedfinance/categories/TransactionRow.java` (add `UUID merchantLogoId` and `String merchantLogoColor` at the end)
- Modify: `backend/src/main/java/com/rankedfinance/categories/ReviewRepository.java`:
  - `SELECT` adds `ml.id as merchant_logo_id, ml.tile_color as merchant_logo_color`, with `left join merchant_logos ml on ml.user_id = t.user_id and ml.merchant_key = t.merchant_key and ml.image is not null`.
  - `ROW_MAPPER` maps the two new columns.
- Create: `backend/src/main/java/com/rankedfinance/categories/MerchantLogoController.java`
- Test: `backend/src/test/java/com/rankedfinance/categories/AccountTransactionsRepositoryTest.java`, `backend/src/test/java/com/rankedfinance/categories/MerchantLogoControllerTest.java`

**Interfaces:**
- Produces: `GET /api/v1/merchant-logos/{id}` returns `image/png` with `Cache-Control: private, max-age=86400`. When the logo is missing, belongs to another user, or has no image, it returns 404 Problem Details via `ApiException(ErrorCode.NOT_FOUND, "Logo not found.")`. Copy the shape of `ConnectionController.logo`.
- Produces: `TransactionRow.merchantLogoId` and `merchantLogoColor`, which are null when the merchant has no stored image.

- [ ] **Step 1: Write the failing tests**

- `AccountTransactionsRepositoryTest`:
  - `rowCarriesItsMerchantsLogo`: a transaction whose `merchant_key` has a stored logo gets that logo's id and color.
  - `failedLogoIsNotShown`: a row with a null image gives null fields.
  - `anotherUsersLogoForTheSameMerchantIsNotShown`
- `MerchantLogoControllerTest` (same setup style as `ConnectionControllerTest`'s logo tests):
  - `logoIsServedAsAPng` (content type and cache header)
  - `missingLogoIsNotFound`
  - `anotherUsersLogoIsNotFound`
  - `signedOutIs401`

- [ ] **Step 2: Run them to verify they fail**

Run: `cd backend && ./mvnw test -Dtest='AccountTransactionsRepositoryTest,MerchantLogoControllerTest'`
Expected: compile failure.

- [ ] **Step 3: Implement the record change, the join and the controller.** Update every other `new TransactionRow(` call site.

- [ ] **Step 4: Run the full backend suite** (the join changes a query that several screens share)

Run: `cd backend && ./mvnw spotless:apply && ./mvnw test`
Expected: BUILD SUCCESS.

- [ ] **Step 5: Commit**

```bash
git add -A backend/src
git commit -m "feat(categories): serve merchant logos with transaction rows"
```

### Task 7: Show logos, and record the decision

**Files:**
- Modify: `frontend/src/lib/api-schema.d.ts` (regenerated only)
- Modify: `frontend/src/components/TransactionMark.tsx`
- Modify: `frontend/src/features/accounts/TransactionList.tsx`
- Modify: `docs/design.md`. Add a "Merchant logos (decided Dec 10, 2026)" bullet right after "Bank logos" summarizing the spec's design. Note that each Account detail row now starts with a tile, which the mockup doesn't show.
- Create: `docs/adr/0025-store-merchant-logos-on-the-server.md` (from `docs/adr/template.md`). Context: logo URLs from providers. Decision: the server fetches from allowlisted hosts and stores the images. Rejected options: the browser loading them directly, and a logo lookup service. Consequences: storage, plus the allowlist must be updated if a provider's host changes.
- Modify: `docs/adr/README.md` (add 0025 to its list)

**Interfaces:**
- Consumes: `TransactionRow.merchantLogoId: string | null` and `merchantLogoColor: string | null` (Task 6), and `categoryLook` (Task 1).
- `<TransactionMark categoryKey merchantLogoId merchantLogoColor />`:
  - With a logo id, it shows `<img src="/api/v1/merchant-logos/{id}" alt="" loading="lazy" class="size-full object-contain">` on `merchantLogoColor`, or on the neutral tile when the color is null.
  - On `onError` it switches to the category look, the same switch `InstitutionMark` uses.

- [ ] **Step 1: Regenerate the API types** with the backend running in the `dev` profile.

Run: `cd frontend && npm run gen:api`
Expected: `api-schema.d.ts` gains `merchantLogoId` and `merchantLogoColor` on the transaction row, plus the new path.

- [ ] **Step 2: Implement the logo branch in `TransactionMark` and pass the fields from `TransactionList`.** Add no new test, because this is layout. The fallback logic it reuses is tested in Task 1.

- [ ] **Step 3: Write the design.md bullet, ADR 0025 and the README line**

- [ ] **Step 4: Run all the checks**

Run: `cd frontend && npx tsc --noEmit -p . && npx vitest run && npm run format && npm run lint`
Expected: all pass.

- [ ] **Step 5: Check it in the running app against Plaid Sandbox**

- Link a Sandbox bank, let it sync, and open Account detail.
- Plaid merchants show logos on colored tiles. Other rows show category tiles.
- Check `merchant_logos` has rows with `tile_color` set.
- If no logos arrive, read one Sandbox transaction's raw `logo_url` and correct the default host in `application.yaml` and ADR 0025.

- [ ] **Step 6: Commit**

```bash
git add frontend/src docs/design.md docs/adr
git commit -m "feat(web): show merchant logos on transaction rows"
```
