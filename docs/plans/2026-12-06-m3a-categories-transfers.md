# Milestone 3a: Categories, transfers, and the demo person — Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Every transaction gets a category from one pipeline (your choice, your rules, starter rules, then Plaid's category mapped), so spending and income are right. Transfers between your own accounts are matched for you to confirm, and stale pending rows are dropped. Monthly totals are precomputed. You fix categories and confirm transfers in a Review list on the Money page. A dev-only command seeds a demo person with 10 years of history at full size.

**Architecture:**
- Milestone 3 is split in two (decided Dec 6, 2026). M3a builds the money-correctness layer. M3b (daily snapshots, net worth, Home, Account detail, property and other assets, the performance check) is planned once M3a and the seed exist.
- A new `categories` module owns the category list, the rules, the pipeline, transfer matching, monthly totals, and the Review API. It reads the normalized `transactions` and `accounts` tables only, never a provider type.
- `sync` publishes a `TransactionsChanged` event inside its sync transaction. `categories` handles it before commit, so categorization, transfer suggestions, and totals commit or roll back with the sync (ADR 0021).
- The category list, the starter rules, and the provider-category map are JSON data files loaded at startup. They're content, not code.

**Tech Stack:** as in M2b, plus Spring's `@TransactionalEventListener` and `JdbcClient` batch inserts for the seed. No new dependencies.

**Testing:** follow the Testing section of `CLAUDE.md`. Test first for:
- the category order (user, user rule, starter rule, provider)
- merchant keys and rule matching
- the Plaid mapping, including payments arriving on a debt account
- transfer matching
- refunds as negative spending
- the totals rules (pending, splits, transfers, loan payments)
- pending-to-posted carrying a hand-set category
- dropping pending rows after 14 days in the owner's zone
- the demo generator's invariants

No tests for the Review page layout or copy. Every SQL statement runs against real Postgres in at least one test.

**Spec:**
- `docs/design.md`: Categories and transfers (including the Dec 6, 2026 M3 grill decisions), Ranks ("Spending excludes money that isn't spent"), Performance, Self-hosting (Demo data), Data model (categories, category_rules, transactions).
- `docs/adr/0007-swappable-data-providers.md`, `docs/adr/0020-sync-jobs.md`.

## Global Constraints

- Money is `BigDecimal` / `numeric(14,2)`, and crosses the API as a decimal string (ADR 0017). Positive means money in (ADR 0019).
- **Kinds:** a category's group has a kind: `spending`, `income`, or `transfer`.
  - **Spending** for a month = −(sum of amounts in spending-kind categories). Money in under a spending category lowers it (refunds).
  - **Income** = the sum of amounts in income-kind categories.
  - **Transfers** count as neither.
- **What totals ignore:** pending transactions; a transaction that has split lines (its lines count instead); rows of a closed account dated after its close date.
- **Loan payments are bills:** `housing.mortgage`, `transport.car_payment`, `debt.student_loan`, and `debt.personal_loan` are spending even when matched to a tracked loan. Only card payments and moves between your own cash or investment accounts are transfers.
- **The category order is fixed:** `user` > `user_rule` > `starter_rule` > `provider` > `none`.
  - A row whose `category_source` is `user` is never changed by the pipeline or by a new rule.
  - `ai` is reserved for 1.0 and never written in M3a.
- **The category list is fixed in v1:** no endpoint creates, renames, or deletes categories.
- **User scoping:** every query on `transactions`, `category_rules` (user rows), `transfer_suggestions`, and `monthly_totals` takes the user id and filters on it. Starter rows (`categories`, starter `category_rules`) are shared content with no user id, like `rank_definitions`.
- **Matching:** transfer matches never confirm themselves. They use exact cents, opposite signs, two different accounts of the same user, dates within 5 days, and neither side pending or already paired.
- "Today" (for the 14-day pending rule) is the owner's zone from the injected `Clock`. Transaction dates are `LocalDate`s and never time-zone converted.
- **Performance:** totals are recomputed only for the months a change touches, never across all history per request. Lists are keyset-paginated by `(date desc, id desc)`.
- Error codes: no new ones. Use `not_found`, `validation_failed`, `conflict`.
- **Demo seed:** dev profile only. It refuses when the owner already has any account. It uses no real names, institutions you could mistake for a real login, or real account numbers.

## Review Focus

1. **Plaid modifies a transaction you recategorized by hand** (a pending tip settles, a merchant name is corrected). Your category must survive the upsert and the re-run of the pipeline. Pinned in Task 3: `handSetCategorySurvivesAProviderUpdate`.
2. **A pending transaction you recategorized posts under a new id.** The posted row must keep your category. M2b deferred this here. Pinned in Task 3: `postedRowKeepsTheCategoryYouSetOnItsPendingRow`.
3. **A mortgage payment leaves checking and arrives on the tracked mortgage account.** Spending must count the payment once: checking's side is `housing.mortgage`, and the loan's side never cancels it. Pinned in Task 2: `paymentArrivingOnADebtAccountIsNotSpending`. Pinned in Task 4: `mortgagePaymentCountsOnceWhenBothSidesAreTracked`.
4. **Two $500 transfers in the same week.** Each outflow gets both inflows as candidates. Confirming one pair removes the other suggestions involving either side, and the remaining pair can still be confirmed. Pinned in Task 5: `confirmingOnePairLeavesTheOtherPairConfirmable`.
5. **A sync removes a transaction from last month.** That month's totals must be recomputed, even though the row is gone before categorization runs. Pinned in Task 4: `removedTransactionsMonthIsRecomputed`.

---

## File Structure

New and changed paths only.

```
docs/adr/0021-categorize-in-the-sync-transaction.md

backend/src/main/resources/db/migration/V9__categories.sql
backend/src/main/resources/categories/categories.json        groups and categories (the list below)
backend/src/main/resources/categories/starter-rules.json     merchant patterns → category key
backend/src/main/resources/categories/provider-map.json      "plaid": PRIMARY default + DETAILED overrides

backend/src/main/java/com/rankedfinance/
  categories/  Category.java  CategoryKind.java  CategorySource.java  CategoryRepository.java
               StarterData.java (loads the JSON at startup)  MerchantKey.java  CategoryRule.java
               CategoryRuleRepository.java  ProviderCategoryMap.java  Categorizer.java
               CategorizationService.java  TransactionsChangedListener.java  CategoryBackfill.java
               MonthlyTotalsRepository.java  TransferMatcher.java  TransferSuggestionRepository.java
               TransferService.java  ReviewService.java  ReviewController.java  (request/response records)
  sync/        TransactionsChanged.java  TransactionRepository.java (category columns, deletes return
               dates, carry-over)  ConnectionSyncer.java (publishes the event)  PendingCleanup.java
  demo/        DemoPersona.java  DemoSeeder.java  (new module: dev profile only)
backend/src/test/java/com/rankedfinance/categories/  demo/  sync/   (tests named in each task)

frontend/src/features/money/  api.ts  text.ts  MoneyPage.tsx  ReviewList.tsx  UncategorizedRow.tsx
                              TransferSuggestionCard.tsx  ReviewCount.tsx
frontend/src/app/shell/Sidebar.tsx   (shows ReviewCount next to the health line)
CLAUDE.md   (adds `demo` to the package list and the `--seed-demo` command)
```

### The category list (`categories.json`)

Keys are stable identifiers, and names are what the UI shows. The group's kind applies to every category in it.

| Group (kind) | Categories (key: name) |
| --- | --- |
| `income` Income (income) | `income.paycheck` Paycheck · `income.interest` Interest · `income.dividends` Dividends · `income.tax_refund` Tax refund · `income.other` Other income |
| `transfer` Transfers (transfer) | `transfer.between_accounts` Between your accounts · `transfer.card_payment` Credit card payment · `transfer.investment` Money invested · `transfer.payment_received` Payment received · `transfer.loan_received` Loan received |
| `housing` Housing | `housing.rent` Rent · `housing.mortgage` Mortgage · `housing.hoa` HOA dues · `housing.maintenance` Home maintenance · `housing.property_tax` Property tax |
| `utilities` Utilities | `utilities.electric_gas` Electricity and gas · `utilities.water` Water · `utilities.internet` Internet and cable · `utilities.phone` Phone · `utilities.other` Other utilities |
| `food` Food and dining | `food.groceries` Groceries · `food.restaurants` Restaurants · `food.coffee` Coffee · `food.alcohol` Bars and alcohol |
| `transport` Transportation | `transport.car_payment` Car payment · `transport.gas` Gas · `transport.parking_tolls` Parking and tolls · `transport.transit` Transit · `transport.rideshare` Rideshare and taxis · `transport.car_maintenance` Car maintenance |
| `insurance` Insurance | `insurance.auto` Auto · `insurance.home` Home and renters · `insurance.health` Health · `insurance.life` Life · `insurance.other` Other insurance |
| `health` Health and fitness | `health.medical` Doctor and hospital · `health.pharmacy` Pharmacy · `health.dental_vision` Dental and vision · `health.fitness` Gym and fitness |
| `debt` Debt payments | `debt.student_loan` Student loan payment · `debt.personal_loan` Personal loan payment · `debt.interest_fees` Interest and fees |
| `shopping` Shopping | `shopping.general` General merchandise · `shopping.clothing` Clothing · `shopping.electronics` Electronics · `shopping.home` Home goods |
| `entertainment` Entertainment | `entertainment.subscriptions` Streaming and subscriptions · `entertainment.events` Events and activities · `entertainment.hobbies` Hobbies and games |
| `travel` Travel | `travel.flights` Flights · `travel.lodging` Lodging · `travel.other` Other travel |
| `personal` Personal care | `personal.care` Hair and beauty |
| `family` Family and pets | `family.childcare` Childcare · `family.education` Education · `family.pets` Pets |
| `giving` Gifts and giving | `giving.donations` Donations · `giving.gifts` Gifts |
| `gov` Taxes and government | `gov.taxes` Taxes · `gov.fees` Government fees |
| `services` Services | `services.general` Other services |
| `uncategorized` Uncategorized | `uncategorized` Uncategorized |

Every group without a kind in parentheses is `spending`.

---

### Task 1: Schema, the category data, and its loader

**Files:**
- Create: `V9__categories.sql`, the three JSON files, `categories/Category.java`, `CategoryKind.java`, `CategorySource.java`, `CategoryRepository.java`, `StarterData.java`, `CategoryRule.java`, `CategoryRuleRepository.java`
- Test: `categories/StarterDataTest.java`, `categories/CategoryRepositoryTest.java`, `categories/CategoryRuleRepositoryTest.java`

**Interfaces:**
- Produces V9:
  - `categories`:
    - Columns: `id uuid primary key`, `key text not null unique`, `name text not null`, `parent_id uuid references categories(id)`, `kind text not null check (kind in ('spending','income','transfer'))`, `position int not null`.
    - Groups have `parent_id` null. A category's `kind` repeats its group's.
  - `category_rules`:
    - Columns: `id uuid primary key`, `user_id uuid references users(id)` (null for starter rules), `pattern text not null`, `match text not null check (match in ('contains','exact'))`, `category_id uuid not null references categories(id)`, `priority int not null`, `created_at timestamptz not null default now()`.
    - `unique (user_id, pattern)`.
    - Index `(user_id)`.
  - `transactions` gains:
    - `category_id uuid references categories(id)`
    - `category_source text check (category_source in ('user','user_rule','starter_rule','provider','ai','none'))`
    - `category_confirmed boolean not null default true`
    - `transfer_pair_id uuid references transactions(id) on delete set null`
    - `parent_transaction_id uuid references transactions(id) on delete cascade`
    - Indexes `(user_id, category_id, date desc)`, `(parent_transaction_id)`, and `(transfer_pair_id)`.
  - `transfer_suggestions`:
    - Columns: `id uuid primary key`, `user_id uuid not null references users(id)`, `out_transaction_id uuid not null references transactions(id) on delete cascade`, `in_transaction_id uuid not null references transactions(id) on delete cascade`, `state text not null check (state in ('open','dismissed'))`, `created_at timestamptz not null default now()`.
    - `unique (out_transaction_id, in_transaction_id)`.
    - Index `(user_id, state)`.
  - `monthly_totals`:
    - Columns: `user_id uuid not null references users(id)`, `month date not null` (the 1st), `category_id uuid not null references categories(id)`, `amount numeric(14,2) not null`.
    - `primary key (user_id, month, category_id)`.
  - V9 doesn't change `accounts`, so `counted_accounts` isn't recreated here.
- Produces Java:
  - `record Category(UUID id, String key, String name, UUID parentId, CategoryKind kind, int position)`
  - `enum CategoryKind { SPENDING, INCOME, TRANSFER }`
  - `enum CategorySource { USER, USER_RULE, STARTER_RULE, PROVIDER, AI, NONE }`, stored lowercase.
  - `CategoryRepository`: `List<Category> findAll()`, `Optional<Category> findByKey(String key)`, `Category uncategorized()`.
  - `record CategoryRule(UUID id, UUID userIdOrNull, String pattern, Match match, UUID categoryId, int priority)` with `enum Match { CONTAINS, EXACT }`.
  - `CategoryRuleRepository`: `List<CategoryRule> starterRules()`, `List<CategoryRule> userRules(UUID userId)`, `CategoryRule saveUserRule(UUID userId, String merchantKey, UUID categoryId)` (exact match, priority 0, upsert on `(user_id, pattern)`).
  - `StarterData`: an `ApplicationReadyEvent` listener that upserts `categories.json` by `key` and replaces the starter rules (`user_id is null`) from `starter-rules.json`, in one transaction. A category whose key is gone from the file is kept (rows may point at it). A failure logs a fixed message and doesn't stop startup. `provider-map.json` is read by Task 2's `ProviderCategoryMap`, not stored.
- **`starter-rules.json`** holds about 60 `{ "pattern", "category" }` entries. Each pattern is a case-insensitive substring of the merchant key. Cover these:
  - **Payroll:** `PAYROLL`, `DIRECT DEP`, `ADP`, `GUSTO`, `PAYCHEX` → `income.paycheck`
  - **Mortgage servicers:** `ROCKET MORTGAGE`, `MR COOPER`, `PENNYMAC`, `HOME MTG` → `housing.mortgage`
  - **Auto lenders:** `TOYOTA FINANCIAL`, `HONDA FINANCIAL`, `ALLY AUTO`, `AUTO LOAN` → `transport.car_payment`
  - **Student loans:** `NAVIENT`, `NELNET`, `MOHELA` → `debt.student_loan`
  - **Utilities (US and Canada):** `PG&E`, `CON ED`, `DUKE ENERGY`, `HYDRO ONE` → `utilities.electric_gas`; `COMCAST`, `XFINITY`, `ROGERS` → `utilities.internet`; `VERIZON`, `T-MOBILE`, `BELL MOBILITY` → `utilities.phone`
  - **Groceries:** `KROGER`, `SAFEWAY`, `TRADER JOE`, `WHOLE FOODS`, `LOBLAWS`, `SOBEYS` → `food.groceries`
  - **Gas:** `SHELL`, `CHEVRON`, `EXXON`, `PETRO-CANADA` → `transport.gas`
  - **Subscriptions:** `NETFLIX`, `SPOTIFY`, `HULU` → `entertainment.subscriptions`
  - **Card payments:** `AUTOPAY`, `CREDIT CARD PAYMENT` → `transfer.card_payment`

  More are fine. Each rule is content, and an editor can change it without touching code.

- [ ] **Step 1: Write the failing tests.**
  - `StarterDataTest` (`@SpringBootTest`, real Postgres):
    - `everyCategoryInTheFileIsLoaded` (18 groups; `food.groceries` has parent `food` and kind `SPENDING`)
    - `loadingTwiceChangesNothing`
    - `everyStarterRuleNamesAKnownCategory`
    - `everyProviderMapTargetIsAKnownCategory`
  - `CategoryRuleRepositoryTest`: `savingTheSameMerchantTwiceKeepsOneRule` (second category wins); `userRulesAreScopedToTheirUser`.
  - `CategoryRepositoryTest`: `uncategorizedExists`.
- [ ] **Step 2: Run them to make sure they fail.** Run: `cd backend && ./mvnw test -Dtest='StarterDataTest,CategoryRepositoryTest,CategoryRuleRepositoryTest'`. Expected: compilation failure.
- [ ] **Step 3: Write V9, the JSON files, the records, the repositories, and `StarterData`.**
- [ ] **Step 4: Run the suite.** Run: `./mvnw spotless:apply && ./mvnw verify`. Expected: all pass, including `ModularityTest`.
- [ ] **Step 5: Commit.** `git add` the new files, then `git commit -m "feat(categories): add the category list, starter rules, and their tables"`.

### Task 2: The pipeline: merchant keys, the provider map, and `Categorizer`

**Files:**
- Create: `categories/MerchantKey.java`, `ProviderCategoryMap.java`, `Categorizer.java`
- Test: `categories/MerchantKeyTest.java`, `ProviderCategoryMapTest.java`, `CategorizerTest.java`

**Interfaces:**
- Consumes: `Category`, `CategoryRule`, `CategorySource` (Task 1).
- Produces:
  - **`MerchantKey.of(String merchantOrNull, String description): String`.** It uses the merchant when present, otherwise the description, then:
    - uppercases it
    - removes the prefixes `SQ *`, `TST*`, `POS `, `PAYPAL *`, `DEBIT CARD PURCHASE `
    - removes `#` followed by digits, and any run of 3 or more digits
    - turns every character that isn't a letter, digit, `&`, or `-` into a space
    - collapses spaces and trims

    Examples: `"SQ *BLUE BOTTLE #123"` → `"BLUE BOTTLE"`; `"Trader Joe's 552"` → `"TRADER JOE S"`.
  - **`ProviderCategoryMap.categoryKey(String provider, String providerCategory, boolean moneyInOnDebtAccount): Optional<String>`.** `providerCategory` is stored as `PRIMARY/DETAILED`. The lookup tries the DETAILED override, then the PRIMARY default, then empty. One special case: when `moneyInOnDebtAccount` is true and PRIMARY is `LOAN_PAYMENTS` or `TRANSFER_IN`, the result is `transfer.payment_received`. `provider-map.json` (`plaid` only):

    | PRIMARY → default | DETAILED overrides |
    | --- | --- |
    | `INCOME` → `income.other` | `INCOME_WAGES` → `income.paycheck`, `INCOME_INTEREST_EARNED` → `income.interest`, `INCOME_DIVIDENDS` → `income.dividends`, `INCOME_TAX_REFUND` → `income.tax_refund` |
    | `TRANSFER_IN` → `transfer.between_accounts` | |
    | `TRANSFER_OUT` → `transfer.between_accounts` | `TRANSFER_OUT_INVESTMENT_AND_RETIREMENT_FUNDS` → `transfer.investment` |
    | `LOAN_DISBURSEMENTS` → `transfer.loan_received` | |
    | `LOAN_PAYMENTS` → `debt.personal_loan` | `LOAN_PAYMENTS_CREDIT_CARD_PAYMENT` → `transfer.card_payment`, `LOAN_PAYMENTS_CAR_PAYMENT` → `transport.car_payment`, `LOAN_PAYMENTS_MORTGAGE_PAYMENT` → `housing.mortgage`, `LOAN_PAYMENTS_STUDENT_LOAN_PAYMENT` → `debt.student_loan` |
    | `BANK_FEES` → `debt.interest_fees` | |
    | `ENTERTAINMENT` → `entertainment.events` | `ENTERTAINMENT_TV_AND_MOVIES`, `ENTERTAINMENT_MUSIC_AND_AUDIO` → `entertainment.subscriptions`; `ENTERTAINMENT_VIDEO_GAMES` → `entertainment.hobbies` |
    | `FOOD_AND_DRINK` → `food.restaurants` | `FOOD_AND_DRINK_GROCERIES` → `food.groceries`, `FOOD_AND_DRINK_COFFEE` → `food.coffee`, `FOOD_AND_DRINK_BEER_WINE_AND_LIQUOR` → `food.alcohol` |
    | `GENERAL_MERCHANDISE` → `shopping.general` | `GENERAL_MERCHANDISE_CLOTHING_AND_ACCESSORIES` → `shopping.clothing`, `GENERAL_MERCHANDISE_ELECTRONICS` → `shopping.electronics`, `GENERAL_MERCHANDISE_PET_SUPPLIES` → `family.pets` |
    | `HOME_IMPROVEMENT` → `housing.maintenance` | `HOME_IMPROVEMENT_FURNITURE` → `shopping.home` |
    | `MEDICAL` → `health.medical` | `MEDICAL_PHARMACIES_AND_SUPPLEMENTS` → `health.pharmacy`, `MEDICAL_DENTAL_CARE`, `MEDICAL_EYE_CARE` → `health.dental_vision` |
    | `PERSONAL_CARE` → `personal.care` | `PERSONAL_CARE_GYMS_AND_FITNESS_CENTERS` → `health.fitness` |
    | `GENERAL_SERVICES` → `services.general` | `GENERAL_SERVICES_INSURANCE` → `insurance.other`, `GENERAL_SERVICES_EDUCATION` → `family.education`, `GENERAL_SERVICES_CHILDCARE` → `family.childcare`, `GENERAL_SERVICES_AUTOMOTIVE` → `transport.car_maintenance` |
    | `GOVERNMENT_AND_NON_PROFIT` → `gov.fees` | `GOVERNMENT_AND_NON_PROFIT_DONATIONS` → `giving.donations`, `GOVERNMENT_AND_NON_PROFIT_TAX_PAYMENT` → `gov.taxes` |
    | `TRANSPORTATION` → `transport.transit` | `TRANSPORTATION_GAS` → `transport.gas`, `TRANSPORTATION_PARKING`, `TRANSPORTATION_TOLLS` → `transport.parking_tolls`, `TRANSPORTATION_TAXIS_AND_RIDE_SHARES` → `transport.rideshare` |
    | `TRAVEL` → `travel.other` | `TRAVEL_FLIGHTS` → `travel.flights`, `TRAVEL_LODGING` → `travel.lodging` |
    | `RENT_AND_UTILITIES` → `utilities.other` | `RENT_AND_UTILITIES_RENT` → `housing.rent`, `RENT_AND_UTILITIES_GAS_AND_ELECTRICITY` → `utilities.electric_gas`, `RENT_AND_UTILITIES_WATER` → `utilities.water`, `RENT_AND_UTILITIES_INTERNET_AND_CABLE` → `utilities.internet`, `RENT_AND_UTILITIES_TELEPHONE` → `utilities.phone` |

    Detailed values Plaid adds later fall back to their PRIMARY. If Plaid's taxonomy CSV is reachable, check the DETAILED spellings against it; a misspelled override just falls back, so it's never wrong, only less specific.
  - **`Categorizer`** is pure, built with `(List<Category>, List<CategoryRule> starterRules, ProviderCategoryMap)`. Its method is `Assignment categorize(TransactionFacts t, List<CategoryRule> userRules)`.
    - `record TransactionFacts(String merchant, String description, BigDecimal amount, String provider, String providerCategory, AccountKind accountKind, CategorySource currentSource, UUID currentCategoryId)`
    - `record Assignment(UUID categoryId, CategorySource source)`
    - The order:
      1. `currentSource == USER` keeps the current category.
      2. A user rule whose pattern equals the merchant key → `USER_RULE`.
      3. The highest-priority starter rule whose pattern is contained in the merchant key (ties go to the longest pattern) → `STARTER_RULE`.
      4. The provider map → `PROVIDER`.
      5. Otherwise Uncategorized → `NONE`.
    - `moneyInOnDebtAccount` = `accountKind == DEBT && amount > 0`.

- [ ] **Step 1: Write the failing tests** (plain JUnit).
  - `MerchantKeyTest`:
    - `squarePrefixAndStoreNumberAreRemoved`
    - `descriptionIsUsedWhenThereIsNoMerchant`
    - `punctuationBecomesSpaces`
    - `sameMerchantDifferentStoresGetOneKey` (`"SHELL OIL 57444"` and `"SHELL OIL 12093"` give the same key)
  - `ProviderCategoryMapTest`:
    - `detailedOverrideWins`
    - `unknownDetailedFallsBackToPrimary`
    - `unknownPrimaryIsEmpty`
    - `cardPaymentIsATransfer`
    - `mortgagePaymentIsHousing`
    - `paymentArrivingOnADebtAccountIsNotSpending` (`LOAN_PAYMENTS/LOAN_PAYMENTS_MORTGAGE_PAYMENT`, +1500.00 on a DEBT account → `transfer.payment_received`)
  - `CategorizerTest`:
    - `handSetCategoryIsNeverChanged`
    - `userRuleBeatsStarterRule`
    - `starterRuleBeatsProvider`
    - `providerIsUsedWhenNoRuleMatches`
    - `nothingMatchingIsUncategorized`
    - `longestStarterPatternWinsATie`
    - `refundKeepsItsSpendingCategory` (+25.00 `FOOD_AND_DRINK/FOOD_AND_DRINK_GROCERIES` on checking → `food.groceries`)
- [ ] **Step 2: Run them to make sure they fail.** Run: `./mvnw test -Dtest='MerchantKeyTest,ProviderCategoryMapTest,CategorizerTest'`. Expected: compilation failure.
- [ ] **Step 3: Implement the three classes.** Load the map from `provider-map.json` with Jackson.
- [ ] **Step 4: Run them to make sure they pass.** Same command. Expected: PASS.
- [ ] **Step 5: Commit.** `git commit -m "feat(categories): categorize transactions in a fixed order"`

### Task 3: Categorize inside the sync transaction (ADR 0021)

**Files:**
- Create: `sync/TransactionsChanged.java`, `categories/CategorizationService.java`, `categories/TransactionsChangedListener.java`, `categories/CategoryBackfill.java`, `docs/adr/0021-categorize-in-the-sync-transaction.md`
- Modify: `sync/TransactionRepository.java`, `sync/ConnectionSyncer.java`, `docs/adr/README.md`
- Test: `categories/CategorizationServiceTest.java`, `sync/ConnectionSyncerTest.java` (two tests), `categories/CategoryBackfillTest.java`

**Interfaces:**
- Consumes: `Categorizer` (Task 2), the repositories (Task 1).
- Produces:
  - `record TransactionsChanged(UUID userId, Set<UUID> transactionIds, Set<YearMonth> months)`, public in `sync`. `months` covers the dates of every added, modified, and removed row.
  - `TransactionRepository` changes:
    - `upsert` returns the row's id and never writes the category or transfer columns.
    - `deleteByProviderIds` returns `List<LocalDate>` (`returning date`).
    - `carryCategory(UUID userId, String fromProviderId, UUID toId)` copies `category_id`/`category_source` when the source is `user`. `ConnectionSyncer` calls it, before the pending row is deleted, for each posted row that has a `replacesPendingId`. Upsert the posted row first, carry, then delete the pending row.
  - `ConnectionSyncer.saveTransactions` publishes `TransactionsChanged` through `ApplicationEventPublisher` inside its `TransactionTemplate`.
  - `CategorizationService`:
    - `void categorize(UUID userId, Set<UUID> transactionIds)`: loads the facts in one query that joins `accounts` (kind) and `connections` (provider; `manual` when there's no connection), then writes changed assignments in a batch.
    - `Set<YearMonth> applyNewRule(UUID userId, String merchantKey)`: re-categorizes the user's rows with that merchant key whose source isn't `user`, and returns their months.
    - `void recategorizeAll(UUID userId)`.
  - `TransactionsChangedListener`: `@TransactionalEventListener(phase = BEFORE_COMMIT)`. It runs `categorize`, then Task 5's transfer suggestions, then Task 4's `recompute(months)`. Until Tasks 4 and 5 exist, it only categorizes.
  - `CategoryBackfill`: on `ApplicationReadyEvent`, categorizes rows with `category_id is null` for each user, in batches of 1,000, and recomputes their months. A failure logs a fixed message and never stops startup.
  - **ADR 0021:**
    - **Decision:** categorize before the sync commits, so a sync never leaves uncategorized rows and a failure rolls both back.
    - **Considered and rejected:** an after-commit async listener (rows briefly uncategorized, plus an event-publication registry to make it reliable), and calling `categories` from `sync` directly (a module cycle).
    - **Consequence:** categorization time adds to the sync transaction. That's fine at 500 rows per page.

- [ ] **Step 1: Write the failing tests.**
  - `CategorizationServiceTest` (`@JdbcTest` + imports):
    - `newRowsGetCategories`
    - `handSetCategorySurvivesAProviderUpdate` (set `user`, upsert the same provider id with a new amount, categorize → still the hand-set category)
    - `newRuleRecategorizesPastRowsButNotHandSetOnes`
    - `manualAccountRowsUseRulesOnly`
  - `ConnectionSyncerTest`: `postedRowKeepsTheCategoryYouSetOnItsPendingRow`; `syncedRowsAreCategorizedBeforeCommit` (read inside the same test after `sync` returns → `category_id` is not null).
  - `CategoryBackfillTest`: `rowsSyncedBeforeCategoriesExistedGetOne`.
- [ ] **Step 2: Run them to make sure they fail.** Run: `./mvnw test -Dtest='CategorizationServiceTest,ConnectionSyncerTest,CategoryBackfillTest'`. Expected: compilation failure.
- [ ] **Step 3: Implement the event, the service, the listener, the backfill, and the repository changes. Write ADR 0021.**
- [ ] **Step 4: Run the suite.** Run: `./mvnw spotless:apply && ./mvnw verify`. Expected: all pass. `ModularityTest` allows `categories → sync` and has no `sync → categories` dependency.
- [ ] **Step 5: Commit.** `git commit -m "feat(categories): categorize synced transactions before the sync commits"`

### Task 4: Monthly totals

**Files:**
- Create: `categories/MonthlyTotalsRepository.java`
- Modify: `categories/TransactionsChangedListener.java`, `CategorizationService.java` (rules recompute their months)
- Test: `categories/MonthlyTotalsRepositoryTest.java`

**Interfaces:**
- Produces:
  - `MonthlyTotalsRepository.recompute(UUID userId, Set<YearMonth> months)`: one transaction that deletes those months' rows for the user, then inserts `sum(amount)` grouped by month and category from `transactions`.
    - Excluded: `pending = false` is required; rows that have a split line (`exists (select 1 from transactions c where c.parent_transaction_id = t.id)`) are left out; and rows where `a.closed_on is not null and t.date > a.closed_on` are left out.
    - Included: rows of possible-duplicate accounts, because transactions move to the manual account on merge. Totals read `transactions`, not `counted_accounts`.
  - `List<MonthTotal> forMonth(UUID userId, YearMonth month)`, with `record MonthTotal(String categoryKey, CategoryKind kind, BigDecimal amount)`.
  - `record SpendingAndIncome(BigDecimal spending, BigDecimal income)` from `summary(UUID userId, YearMonth month)`. Spending = −sum over SPENDING kinds; income = sum over INCOME kinds.

- [ ] **Step 1: Write the failing tests** (`@JdbcTest`, real Postgres).
  - `spendingIsMoneyOutInSpendingCategories`: −40 groceries + −60 restaurants → spending 100.00.
  - `refundLowersSpending`: −80 and +30 in `shopping.clothing` → spending 50.00, income 0.00.
  - `pendingNeverCounts`.
  - `transfersCountAsNeither`.
  - `splitParentIsReplacedByItsLines`: parent −100 groceries, lines −70 groceries and −30 `shopping.home` → groceries 70, home goods 30, total 100.
  - `mortgagePaymentCountsOnceWhenBothSidesAreTracked`: −1500 `housing.mortgage` on checking and +1500 `transfer.payment_received` on the mortgage account → spending 1500.00.
  - `removedTransactionsMonthIsRecomputed`: delete a row, then `recompute` its month → the total drops.
  - `rowsAfterAnAccountClosedDontCount`.
- [ ] **Step 2: Run them to make sure they fail.** Run: `./mvnw test -Dtest='MonthlyTotalsRepositoryTest'`. Expected: compilation failure.
- [ ] **Step 3: Implement the repository and wire `recompute` into the listener and `applyNewRule`.**
- [ ] **Step 4: Run the suite.** Run: `./mvnw spotless:apply && ./mvnw verify`. Expected: all pass.
- [ ] **Step 5: Commit.** `git commit -m "feat(categories): precompute monthly spending and income"`

### Task 5: Transfer matching

**Files:**
- Create: `categories/TransferMatcher.java`, `TransferSuggestionRepository.java`, `TransferService.java`
- Modify: `categories/TransactionsChangedListener.java`
- Test: `categories/TransferMatcherTest.java`, `categories/TransferServiceTest.java`

**Interfaces:**
- Produces:
  - **`TransferMatcher.match(List<Candidate> changed, List<Candidate> nearby): List<Pair>`** is pure.
    - `record Candidate(UUID id, UUID accountId, LocalDate date, BigDecimal amount, CategoryKind kind, String categoryKey)`
    - `record Pair(UUID outId, UUID inId)`
    - A pair needs `out.amount == in.amount.negate()`, `out.amount < 0`, different accounts, and `|date difference| <= 5` days.
    - **Eligible:** a category whose kind is TRANSFER, or one of the four loan-payment bills, or `uncategorized`. Ordinary spending (−50 groceries against +50 somewhere) is never proposed.
    - Pairs come out sorted by date distance, closest first.
  - `TransferSuggestionRepository`:
    - `saveOpen(UUID userId, List<Pair>)`: skips pairs already open or dismissed.
    - `List<TransferSuggestion> open(UUID userId)`, `dismiss(UUID userId, UUID id)`.
    - `deleteOpenInvolving(UUID userId, UUID transactionId)`.
  - `TransferService`:
    - `suggest(UUID userId, Set<UUID> changedIds)`: loads "nearby" candidates (same user, ±5 days of the changed rows' dates, not pending, `transfer_pair_id is null`) and saves the matcher's pairs. The listener calls it after `categorize`.
    - **`confirm(UUID userId, UUID suggestionId)`:**
      - Sets `transfer_pair_id` on both rows.
      - Sets the inflow to `transfer.payment_received` (source `user`) when the outflow's category is one of the four loan-payment bills. Otherwise sets both rows to `transfer.between_accounts` (source `user`), unless they're already in a TRANSFER-kind category.
      - Deletes the other open suggestions involving either row and recomputes both months.
      - Anything not open, or a row already paired → `409 conflict`.
    - `dismiss(UUID userId, UUID suggestionId)`.

- [ ] **Step 1: Write the failing tests.**
  - `TransferMatcherTest` (plain JUnit):
    - `exactOppositeAmountsWithinFiveDaysMatch`
    - `sixDaysApartDontMatch`
    - `sameAccountNeverMatches`
    - `oneCentOffNeverMatches`
    - `ordinarySpendingIsNeverProposed`
    - `twoCandidatesAreBothProposedClosestFirst`
  - `TransferServiceTest` (`@JdbcTest`):
    - `confirmingPairsBothRowsAndTakesThemOutOfSpending`
    - `confirmingALoanPaymentKeepsItAsSpending`
    - `confirmingOnePairLeavesTheOtherPairConfirmable`: two −500 outflows (A on day 1, B on day 2) and two +500 inflows (C on day 1, D on day 2). Suggestions: A–C, A–D, B–C, B–D. Confirm A–C → only B–D stays open, and it can be confirmed.
    - `dismissedPairIsNeverProposedAgain`
    - `confirmingTwiceIsAConflict`
- [ ] **Step 2: Run them to make sure they fail.** Run: `./mvnw test -Dtest='TransferMatcherTest,TransferServiceTest'`. Expected: compilation failure.
- [ ] **Step 3: Implement the matcher, the repository, and the service, and call `suggest` from the listener.**
- [ ] **Step 4: Run the suite.** Run: `./mvnw spotless:apply && ./mvnw verify`. Expected: all pass.
- [ ] **Step 5: Commit.** `git commit -m "feat(categories): suggest transfer matches for the owner to confirm"`

### Task 6: Drop pending transactions after 14 days

**Files:**
- Create: `sync/PendingCleanup.java`
- Modify: `sync/TransactionRepository.java`
- Test: `sync/PendingCleanupTest.java`

**Interfaces:**
- Produces:
  - `TransactionRepository.deletePendingBefore(UUID userId, LocalDate cutoff): List<LocalDate>`, which deletes `pending = true and date < :cutoff` and returns the dates.
  - `PendingCleanup.run()`: `@Scheduled(cron = "0 15 * * * *")`, only when `app.sync.worker-enabled`. For each user: `today = LocalDate.now(clock.withZone(timeZone))`, `cutoff = today.minusDays(14)`, delete, then publish `TransactionsChanged` with the deleted months in one `TransactionTemplate`. A failure logs a fixed message.
- [ ] **Step 1: Write the failing tests** (`@JdbcTest` + imports; `FixedClock` at `2026-12-06T07:30:00Z`, owner in `America/Los_Angeles`, so today is `2026-12-05`):
  - `pendingFifteenDaysOldIsDropped` (dated `2026-11-20`)
  - `pendingFourteenDaysOldIsKept` (`2026-11-21`)
  - `postedRowsAreNeverDropped`
  - `cutoffUsesTheOwnersZone`: with the clock at `2026-12-06T07:30Z`, the cutoff is `2026-11-21`, not the UTC date's `2026-11-22`.
- [ ] **Step 2: Run them to make sure they fail.** Run: `./mvnw test -Dtest='PendingCleanupTest'`. Expected: compilation failure.
- [ ] **Step 3: Implement it.**
- [ ] **Step 4: Run them to make sure they pass.** Same command. Expected: PASS.
- [ ] **Step 5: Commit.** `git commit -m "feat(sync): drop pending transactions that never posted after 14 days"`

### Task 7: The Review API

**Files:**
- Create: `categories/ReviewService.java`, `ReviewController.java`, request/response records
- Test: `categories/ReviewControllerTest.java`

**Interfaces:**
- Produces (all under `/api/v1`, owner only, CSRF-protected, money as decimal strings):
  - **`GET /categories`** → `List<CategoryGroupResponse>`: `CategoryGroupResponse(String key, String name, CategoryKind kind, List<CategoryResponse> categories)`, with `CategoryResponse(String key, String name)`, in `position` order.
  - **`GET /review/count`** → `ReviewCountResponse(int uncategorized, int transfers)`. Uncategorized counts non-pending rows in `uncategorized`; transfers counts distinct outflows with an open suggestion.
  - **`GET /review/uncategorized?before=&limit=`** → `TransactionPage(List<TransactionRow> items, String next)`.
    - `before`/`next` is an opaque cursor encoding `(date, id)`. `limit` defaults to 50 (max 200).
    - `TransactionRow(UUID id, UUID accountId, String accountName, LocalDate date, String amount, String description, String merchant, String merchantKey, String categoryKey, CategorySource categorySource, boolean pending)`.
  - **`GET /review/transfers`** → `List<TransferGroupResponse>`: `TransferGroupResponse(TransactionRow out, List<TransferCandidate> candidates)`, with `TransferCandidate(UUID suggestionId, TransactionRow in)`, closest date first.
  - **`PATCH /transactions/{id}/category`** with `CategoryChangeRequest(@NotBlank String categoryKey, boolean alwaysForMerchant)` → `TransactionRow`.
    - Sets the category with source `user`. With `alwaysForMerchant`, it saves a user rule for the row's merchant key and runs `applyNewRule`, then recomputes the affected months.
    - An unknown category key → `400 validation_failed` on field `categoryKey`. An unknown id → `404`.
  - **`POST /transfers/{suggestionId}/confirm`** and **`POST /transfers/{suggestionId}/dismiss`** → `204`. A conflict → `409`.
- [ ] **Step 1: Write the failing tests** (`ReviewControllerTest`, `@SpringBootTest` + MockMvc, `TestOwner`):
  - `uncategorizedListIsPagedByDate` (3 rows, `limit=2` → 2 rows and a cursor; the cursor → the third row)
  - `pendingRowsAreNotInTheReviewList`
  - `alwaysForMerchantRecategorizesTheOthers` (two Uncategorized rows from `BLUE BOTTLE`; PATCH one with `always` → both `food.coffee`, the other with source `user_rule`)
  - `unknownCategoryIsRejected`
  - `changingACategoryNeedsCsrf`
  - `anotherUsersTransactionIsNotFound` (insert a row whose `user_id` doesn't match the session → `404`)
  - `confirmingATransferTakesItOutOfTheCount`
- [ ] **Step 2: Run them to make sure they fail.** Run: `./mvnw test -Dtest='ReviewControllerTest'`. Expected: compilation failure.
- [ ] **Step 3: Implement the service and the controller.**
- [ ] **Step 4: Run the suite, then regenerate the types.** Run: `./mvnw spotless:apply && ./mvnw verify`. Expected: all pass. Then, with the backend running in the dev profile: `cd frontend && npm run gen:api`.
- [ ] **Step 5: Commit.** `git commit -m "feat(categories): add the review api for categories and transfers"`

### Task 8: The Review list on the Money page

**Files:**
- Create: `frontend/src/features/money/api.ts`, `text.ts`, `ReviewList.tsx`, `UncategorizedRow.tsx`, `TransferSuggestionCard.tsx`, `ReviewCount.tsx`
- Modify: `features/money/MoneyPage.tsx`, `app/shell/Sidebar.tsx` (renders `ReviewCount` under the health line; `app` may compose features)
- Test: none (layout and plumbing, per CLAUDE.md). Check it by running the app.

**Interfaces:**
- Consumes: Task 7's endpoints through the generated types.
- Produces:
  - **`MoneyPage`:** the heading "Money", then the "Review" section.
    - The section shows "Nothing to review" when both counts are 0.
    - Otherwise it has two groups: "Uncategorized" (with infinite loading of the cursor pages) and "Possible transfers".
  - **`UncategorizedRow`:** date, description, account name, and amount (`Intl` currency, with spending shown with a minus and never by color alone), plus a category `<select>` grouped by `<optgroup>` from `GET /categories`. Picking a category shows a checkbox, "Always do this for {merchant}", and a Save button. Saving invalidates the review queries.
  - **`TransferSuggestionCard`:** the outflow on top.
    - One candidate: "Is this the transfer to {account}?" with Confirm and Not a transfer.
    - Several candidates: radio buttons, closest date first, then Confirm and None of these. "None of these" dismisses all of them.
  - **`ReviewCount`:** "{n} to review", linking to `/money`, hidden at 0, `n = uncategorized + transfers`.
  - All text lives in `features/money/text.ts`. Money and dates are formatted with `Intl`. The page is keyboard-usable with visible focus. `money` doesn't import from another feature; if the category select is needed again in M3b, it moves to `components/` then.
- [ ] **Step 1: Build the components and wire the page and the sidebar.**
- [ ] **Step 2: Run the frontend checks.** Run: `cd frontend && npm run format && npx vitest run && npx tsc -b && npm run lint && npm run format:check`. Expected: all pass.
- [ ] **Step 3: Check it in the browser** against linked Sandbox data or the Task 9 seed:
  - change a category with "Always do this"
  - confirm a transfer
  - pick among two candidates
  - tab through everything: focus is visible, and the selects and radios work by keyboard
- [ ] **Step 4: Commit.** `git commit -m "feat(web): review uncategorized transactions and transfers on the money page"`

### Task 9: The demo person

**Files:**
- Create: `demo/DemoPersona.java`, `demo/DemoSeeder.java`
- Modify: `CLAUDE.md` (adds `demo` to the package list, and `cd backend && ./mvnw spring-boot:run -Dspring-boot.run.profiles=dev -Dspring-boot.run.arguments=--seed-demo` to Commands)
- Test: `demo/DemoPersonaTest.java`, `demo/DemoSeederTest.java`

**Interfaces:**
- Consumes: `AccountRepository.insertManual`, a batch insert for snapshots (add `AccountRepository.insertSnapshots(UUID userId, UUID accountId, Map<LocalDate, BigDecimal> balances)`; one row per day for 15 accounts over 10 years is about 55,000 rows, too many for `upsertSnapshot` one at a time), a batch insert for transactions (add `TransactionRepository.insertBatch(UUID userId, List<NewTransaction>)` with `record NewTransaction(UUID accountId, String sourceId, LocalDate date, BigDecimal amount, String currency, String description, String merchant)`), `CategorizationService.recategorizeAll`, `TransferService.suggest`, `MonthlyTotalsRepository.recompute`.
- Produces:
  - **`DemoPersona.generate(long seed, LocalDate today, int years): DemoData`** is pure and deterministic. `DemoData` holds accounts, daily balances, and transactions. The person (no real names; institutions are made up, e.g. "Harbor Credit Union" and "Northwind Bank"):
    - **Cash:** checking, savings (the intended emergency fund; the flag comes in M4), and a high-yield savings account.
    - **Cards:**
      - Card A is paid in full monthly.
      - Card B carries a balance-transfer balance at 0% APR that's being paid down. It stays under 8%, so the person is at Silver.
      - An old card was closed in 2021.
    - **Loans:** a car loan at 4.9% being paid down; a mortgage since 2022 (rent before that). The home itself is added in M3b.
    - **Investments:** a 401(k), a Roth IRA, a taxable brokerage, an HSA, and a small crypto account.
    - **Hidden:** one old savings account worth $3.
    - That's 15 accounts.
    - **Transactions:** about 13 a day over `years` years (around 50,000 at 10 years):
      - biweekly payroll (`ACME PAYROLL`)
      - rent, then mortgage payments with a matching inflow on the mortgage account
      - groceries, gas, utilities, subscriptions, and restaurants, all using merchant names that hit the starter rules
      - card spending on the cards, and monthly card payments from checking with matching inflows
      - transfers to savings
      - about one refund a month
      - about 1% Uncategorized
    - **Balances:** cash, card, and loan balances are running sums of their transactions. Investment balances follow a seeded random walk with monthly contributions.
    - **Target numbers:** at `today`, the emergency fund plus brokerage holds about 2.6 months of median monthly spending (about 85% to Gold).
  - **`DemoSeeder`:** an `ApplicationRunner`, `@Profile("dev")`, which acts only when the args contain `--seed-demo`.
    - It refuses (logs a message and exits non-zero) when the owner has any account.
    - Otherwise it writes `generate(42, today in the owner's zone, 10)` with batch inserts in one transaction, using source `manual` and update reminder `never`. Snapshots are written per account per day.
    - Then it runs `recategorizeAll`, `suggest` over all ids, and `recompute` over all months.
    - It logs counts and elapsed time, and must finish in under 2 minutes on a laptop.

- [ ] **Step 1: Write the failing tests.**
  - `DemoPersonaTest` (plain JUnit):
    - `sameSeedSameData`
    - `tenYearsIsAboutFiftyThousandTransactions` (45,000–55,000)
    - `fifteenAccounts`
    - `cashBalancesAreRunningSumsOfTransactions` (each cash account's last balance equals its opening balance plus its transaction sum)
    - `everyCardPaymentHasAMatchingInflow`
    - `cardBStaysUnderEightPercent`
    - `emergencyFundIsAboutEightyFivePercentOfGold` (between 75% and 95% of 3 × the median of the last 6 months' spending)
  - `DemoSeederTest` (`@SpringBootTest`, dev profile, `years = 1` through a package-private overload): `seedsAccountsTransactionsAndTotals`; `refusesWhenTheOwnerHasAccounts`.
- [ ] **Step 2: Run them to make sure they fail.** Run: `./mvnw test -Dtest='DemoPersonaTest,DemoSeederTest'`. Expected: compilation failure.
- [ ] **Step 3: Implement the generator, the batch insert, and the seeder. Update CLAUDE.md.**
- [ ] **Step 4: Run the suite and seed for real.** Run: `./mvnw spotless:apply && ./mvnw verify`. Expected: all pass. Then, on a fresh local database owner, run the seed command:
  - **Check:** the log shows ~50,000 transactions in under 2 minutes.
  - **Check:** `/money` loads its Review list.
  - **Check:** `EXPLAIN ANALYZE` of the review-uncategorized query and of `summary(month)` each run under 50 ms.

  Record the timings in the commit body.
- [ ] **Step 5: Commit.** `git commit -m "feat(demo): seed a demo person with ten years of history"`

---

Plan complete. At the end, use `superpowers:requesting-code-review`, starting with CLAUDE.md's Security and "Rules that must not break", then open one PR for M3a.
