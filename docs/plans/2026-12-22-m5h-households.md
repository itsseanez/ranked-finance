# Households (5H) Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Several people sign in with their own passkeys and climb one household rank together. A person can be in several households, with a role in each. Each account belongs to exactly one household and is shared or private. Postgres row-level security keeps every household's rows to itself.

**Architecture:**
- **New tables.** `households` and `household_members` are added. Household-owned tables gain `household_id`; `user_id` is made nullable while the code moves over, and is dropped at the end.
- **One feature per task.** Each task moves one feature from `userId` scoping to `householdId` scoping, so every task stays green.
- **Who is asking.** `CurrentUser` carries the person, their current household, and their role there. The role is read from the database on every request.
- **Visibility.** One SQL rule decides which accounts a person sees: shared ones, plus their own private ones. Household totals use shared accounts only.
- **Row-level security last.** A `HouseholdContext` puts the household on each pooled connection. The policies switch on only in Task 10, once every request and job sets it.
- **Just me.** Reports' "Just me" view is the existing account filter, limited to the accounts the viewer owns, so it needs no new query path.

**Tech Stack:** Spring Boot 4, Java 25, Spring Security (passkeys), `JdbcClient`, Flyway, Spring Modulith, Testcontainers; React 19, TypeScript, TanStack Query, Vitest.

**Spec:** `docs/superpowers/specs/2026-12-22-households-design.md` and `docs/adr/0030-households-own-the-data-with-row-level-security.md`. Read both first. Where this plan is silent, the spec decides.

## Global Constraints

- Branch `feature/households` from `main`, after the docs PR from `chore/households-design` merges.
- Migrations are new files, numbered in task order: V34 (Task 1), V35 (Task 3), V36 (Task 7), V37 (Task 10), V38 (Task 11), V39 (Task 13), V40 (Task 16). Never edit V1–V33; they have run locally. Migrations grant to the app role as the others do (ADR 0015). They never create roles.
- Every query is scoped to the current household and parameterized. Account reads also apply the visibility rule. Every new or changed SQL statement runs in a test against real Postgres.
- Household totals use **shared accounts only**: net worth, Home cards, rank facts, plan inputs, `monthly_totals`, Reports' Household view, and the recaps.
- A move between a private and a shared account is a transfer, never spending or income. Others see "Moved to a private account" or "From a private account", with no account name or balance.
- Stored rank history and past `rank_days` are never rewritten, whether by a visibility change, an account move, or a removal. Only today is re-evaluated.
- Roles: `ROLE_ADMIN`, `ROLE_MEMBER`, `ROLE_GUEST` replace `ROLE_OWNER`. `ROLE_SETUP` stays, and `ROLE_INVITE` is new. A guest gets a 403 Problem Details response on every non-GET request except their own profile, passkeys, household switch, leaving, and sign-out.
- Every household always has at least one admin.
- Invite tokens are 32 random bytes, base64url. Only the SHA-256 hash is stored. They expire 3 days after creation, are single use, and never appear in logs (`NoSecretsInLogsTest` covers them).
- API under `/api/v1/`, with additive changes only. Errors are RFC 9457 Problem Details using `ErrorCode`. Regenerate `api-schema.d.ts` with `npm run gen:api` against a throwaway backend on :8081. Never hand-edit it.
- `ModularityTest` passes. Use a new backend package `households` and a frontend `features/households/` folder, with its Oxlint override in `frontend/.oxlintrc.json`. `user` must not depend on `households`.
- Explain each new Spring concept in one sentence in its doc comment. The maintainer knows JavaScript better than Java.
- The demo seed still meets 500 ms per page in 1 GB of RAM.
- Conventional Commits. No Claude attribution lines in commits or PRs.

## Review Focus

1. **The household setting leaking across pooled connections.** A connection that a job used for household A goes back to the pool and is handed to a request for B. Expect B to see only B. Task 4 tests that the setting is reset on return.
2. **Private rows reached through side doors.** Reports' drill-down list, the merchant search, the CSV export, the transfer-suggestion list, and Account detail by URL must never show another person's private account. Expect 404, or the row simply missing. Tasks 5, 6 and 9 each test their path.
3. **A removed person's open session.** Their next request, in a tab still open, must not reach that household. Expect 403, then a switch to another of their households, or to "Create a household". Task 2 tests it.
4. **A household where everything is private, or that is brand new.** Expect the starting rank (unranked or Iron, per the current rules), empty Reports, and no 500s. Task 8 tests it.
5. **An invite link opened while signed in as someone else.** Expect it to be refused, with "Sign out first", and the invite stays unused. Task 11 tests it.

---

### Task 1: Households and memberships

**Files:**
- Create: `backend/src/main/resources/db/migration/V34__households.sql`, `households/Household.java`, `households/HouseholdRepository.java`, `user/Role.java`, `user/MembershipRepository.java`
- Modify: `user/UserRepository.java`, which reads time zone and home currency through `households` from now on (`timeZone`, `homeCurrency`, `updateTimeZone`), and `auth/FirstRunSetup.java`, which creates the household and the admin membership
- Test: `households/HouseholdRepositoryTest`, `user/MembershipRepositoryTest`, `user/UserRepositoryTest`, `auth/FirstRunSetupTest`

**Interfaces:**
- Produces: in V34:
  - `households(id uuid pk, name text not null, time_zone text, home_currency text not null check in ('USD','CAD'), created_at timestamptz not null default now())`
  - `household_members(household_id, user_id, role text check in ('admin','member','guest'), joined_at, primary key (household_id, user_id))`, with an index on `(user_id)`
  - `users.current_household_id uuid references households`
  - Backfill: each existing user gets one household named "{display_name}'s household", with their `time_zone` and `home_currency` copied, an admin membership, and `current_household_id` set.
  - Drop index `users_single_owner`.
- Produces: `public record Household(UUID id, String name, ZoneId timeZone /*nullable*/, String homeCurrency)`, and `HouseholdRepository` with:
  - `create(String name, String homeCurrency): UUID`
  - `find(UUID id): Optional<Household>`
  - `allIds(): List<UUID>`
  - `rename(UUID id, String name)`
  - `setTimeZone(UUID id, String zone)`
- Produces: `enum Role { ADMIN, MEMBER, GUEST }`, and `MembershipRepository` with:
  - `add(UUID householdId, UUID userId, Role role)`
  - `role(UUID householdId, UUID userId): Optional<Role>`
  - `householdsOf(UUID userId): List<Membership>`, where `record Membership(UUID householdId, String name, Role role)`
  - `members(UUID householdId): List<Member>`
  - `setRole(UUID householdId, UUID userId, Role role)`
  - `remove(UUID householdId, UUID userId)`
  - `adminCount(UUID householdId): int`
- `UserRepository.timeZone(userId)` and `homeCurrency(userId)` keep their signatures for now. They read the user's current household. Task 16 removes them.

- [ ] **Step 1: Write the failing tests:**
  - `migrationGivesTheOwnerAHouseholdAsAdmin`: run against a database that has a V33 owner row.
  - `firstRunSetupCreatesHouseholdAndAdmin`
  - `timeZoneIsReadAndWrittenOnTheCurrentHousehold`
  - `aPersonCanBeInTwoHouseholdsWithDifferentRoles`
  - `adminCountCountsOnlyAdmins`
- [ ] **Step 2: Run them and see them fail.** Run `cd backend && ./mvnw -q test -Dtest='HouseholdRepositoryTest,MembershipRepositoryTest,UserRepositoryTest,FirstRunSetupTest'`.
- [ ] **Step 3: Implement.** Write the migration and the repositories.
- [ ] **Step 4: Run** `./mvnw -q verify`. Expected: exit 0.
- [ ] **Step 5: Commit** as `feat(user): add households and memberships`.

### Task 2: The current household on every request

**Files:**
- Create: `households/HouseholdController.java` (switch and create), `user/CurrentHouseholdFilter.java`
- Modify:
  - `user/CurrentUser.java`, `user/CurrentUserArgumentResolver.java`, `user/OwnerPrincipal.java` (rename to `PersonPrincipal`)
  - `auth/Roles.java`, `auth/OwnerSignIn.java`, `auth/OwnerUserDetailsService.java`, `config/SecurityConfig.java`
  - `user/MeController.java`, `user/MeResponse.java`
  - `TestOwner.java`: add `asAdmin`, `asMember`, `asGuest`, and `inHousehold(UUID)`
- Test: `config/SecurityTest`, `user/CurrentHouseholdFilterTest`, `households/HouseholdControllerTest`, `user/MeControllerTest`

**Interfaces:**
- Produces: `public record CurrentUser(UUID id, UUID householdId, Role role)`.
  - Controllers keep taking `CurrentUser`, and still pass `user.id()` until their feature task moves them over.
  - `householdId` is null only when the person has no household. Such a person is limited to `GET /api/v1/me`, `POST /api/v1/households`, invite acceptance, passkeys, and sign-out. Every other request gets 409 with the code `no_household`.
- Produces: `CurrentHouseholdFilter` runs after authentication on every request.
  - It loads the session's household (session attribute `householdId`, falling back to `users.current_household_id`).
  - It loads the person's role from `household_members` and puts the matching `ROLE_*` authority on the request.
  - If the membership is gone, it switches to another of the person's households (or none) and answers 403 with the code `household_access_ended`.
  - A deleted user gets 401.
- Produces:
  - `POST /api/v1/households/current {householdId}` switches. A household you aren't in gets 403.
  - `POST /api/v1/households {name, homeCurrency, timeZone}` (the creator's browser time zone) creates a household, makes you its admin, and switches to it.
  - `GET /api/v1/me` adds `household: {id, name} | null`, `role`, and `households: [{id, name, role}]`.
- Guest rule: a `SecurityConfig` matcher denies non-GET requests for `ROLE_GUEST`, except the paths in Global Constraints.

- [ ] **Step 1: Write the failing tests:**
  - `guestPostIsForbidden`
  - `guestMayLeaveAndSwitch`
  - `roleChangeTakesEffectOnNextRequest`
  - `removedPersonGets403ThenFallsBack`
  - `switchingToAHouseholdYouAreNotInIs403`
  - `createHouseholdMakesYouAdminAndCurrent`
  - `personWithNoHouseholdGetsNoHouseholdOnOtherEndpoints`
  - `meListsHouseholdsAndRole`
- [ ] **Step 2: Run them and see them fail.**
- [ ] **Step 3: Implement.** Add the filter with `http.addFilterAfter(..., AuthorizationFilter.class)`; check against `SecurityTest` whether `SecurityContextHolderFilter` is the better anchor. Replace every `hasRole(OWNER)` with `hasAnyRole(ADMIN, MEMBER, GUEST)`. Update every test that used `TestOwner.asOwner`; it becomes `asAdmin`.
- [ ] **Step 4: Run** `./mvnw -q verify`. Expected: exit 0.
- [ ] **Step 5: Commit** as `feat(auth): scope each request to the current household`.

### Task 3: household_id on household-owned tables

**Files:**
- Create: `backend/src/main/resources/db/migration/V35__household_ids.sql`
- Test: `households/HouseholdIdsMigrationTest`

**Interfaces:**
- Produces: `household_id uuid not null references households(id)` on every household table in the spec's table, filled from each row's `user_id` through that user's only household. The tables are:
  - connections, accounts, deleted_provider_accounts, transactions, balance_snapshots
  - monthly_totals, transfer_suggestions, category_rules (user rows only; starter rules stay null), plan_settings, plan_goals, plan_loan_routes
  - rank_days, rank_state, rank_history, saved_reports, sync_jobs, merchant_logos
- Produces: on those tables, `user_id` becomes nullable. Every index that leads with `user_id` gets a twin that leads with `household_id`, with the same other columns. Unique constraints and primary keys keyed on `user_id` are recreated on `household_id`: `monthly_totals`, `rank_state`, `plan_settings`, `category_rules (household_id, pattern)`, `merchant_logos (household_id, merchant_key)`, and `saved_reports (household_id, lower(name))`.
- Produces: `accounts.owner_user_id uuid not null references users(id)` (backfilled from `user_id`) and `accounts.visibility text not null default 'shared' check in ('shared','private')`. `connections.user_id` is renamed to `linked_by_user_id`.
- Produces: `counted_accounts` dropped and recreated `with (security_invoker = true)` as `select * from accounts where possible_duplicate_of is null`.

- [ ] **Step 1: Write the failing test** `everyRowGetsItsUsersHousehold`: seed one row per table at V34 (Flyway's `target`), migrate, and assert every `household_id` matches. Also `countedAccountsIsSecurityInvoker`, which reads `pg_class.reloptions`.
- [ ] **Step 2: Run it and see it fail.**
- [ ] **Step 3: Write the migration.** Code that reads `connections.user_id` reads `linked_by_user_id` from now on: `sync/ConnectionRepository`, plus the uses `grep -rn "connections" backend/src/main/java` finds.
- [ ] **Step 4: Run** `./mvnw -q verify`. Expected: exit 0.
- [ ] **Step 5: Commit** as `feat(db): add household ids to household data`.

### Task 4: Household context, write lock, and jobs per household

**Files:**
- Create: `common/HouseholdContext.java`, `config/HouseholdDataSource.java` (a `BeanPostProcessor` that wraps the `DataSource`), `common/HouseholdWriteLock.java`
- Delete: `common/UserWriteLock.java`. Every caller from the earlier grep moves to `HouseholdWriteLock`.
- Modify: `ranks/RankDaily`, `networth/SnapshotFill`, `sync/PendingCleanup`, `accounts/PropertyRefresh`, and `user/CurrentHouseholdFilter`. The filter wraps the rest of the chain in `HouseholdContext.run`.
- Test: `config/HouseholdDataSourceTest`, `common/HouseholdWriteLockTest`, plus the existing tests for each job

**Interfaces:**
- Produces: `HouseholdContext` with `static void run(UUID householdId, Runnable work)`, `static <T> T call(UUID householdId, Supplier<T> work)`, and `static Optional<UUID> current()`. It's a `ThreadLocal`, the Java version of a per-request variable.
- Produces: `HouseholdDataSource`. On `getConnection()` it runs `select set_config('app.household_id', ?, false)` with the current value, or `''` when there is none. On the connection's `close()` it runs `reset app.household_id` before handing the connection back.
- Produces: `HouseholdWriteLock.lock(UUID householdId)`. It is `pg_advisory_xact_lock(hashtextextended(:householdId::text, 0))` with `Propagation.MANDATORY`, and keeps the doc comment's rule ("first, before any row write").
- Jobs: each one loops `HouseholdRepository.allIds()` and calls `HouseholdContext.run(id, ...)` per household. Their per-user bodies take `householdId` in their feature tasks; until then they look up the household's admin user. Use a small private helper and delete it in the job's feature task.

- [ ] **Step 1: Write the failing tests:**
  - `connectionCarriesTheCurrentHousehold`
  - `settingIsResetWhenTheConnectionReturns`: borrow with A, return it, borrow with no household, and expect `current_setting('app.household_id', true)` to be empty.
  - `twoWritersOfOneHouseholdSerialize`
  - `rankDailyRunsOncePerHousehold`: use two people in one household and expect one `rank_days` row per day.
- [ ] **Step 2: Run them and see them fail.**
- [ ] **Step 3: Implement.**
- [ ] **Step 4: Run** `./mvnw -q verify`. Expected: exit 0.
- [ ] **Step 5: Commit** as `feat(common): carry the household on every connection`.

### Task 5: Accounts and net worth by household, with visibility

**Files:**
- Create: `common/Visibility.java`
- Modify: everything in `accounts/` and `networth/` that takes `userId` (`AccountRepository`, `AccountService`, `AssetService`, `AccountMerge`, `NetWorthRepository`, `NetWorthService`, `DerivedHistory`, `SnapshotFill`, `PropertyRefresh`, plus the listeners), and the events `AccountsChanged`, `AccountsMerged`, `AccountDeleted`, which carry `householdId`. Update consumers in other packages only as far as their signatures need.
- Modify: `AccountResponse`, which adds `visibility`, `owner: {id, displayName}`, and `ownedByYou`
- Test: the existing `accounts/` and `networth/` tests, plus `accounts/AccountVisibilityTest`

**Interfaces:**
- Produces: `Visibility` with:
  - `public static final String VISIBLE_TO_VIEWER = "(a.visibility = 'shared' or a.owner_user_id = :viewerId)"`
  - `public static final String SHARED_ONLY = "a.visibility = 'shared'"`

  Both use the alias `a` for `accounts` or `counted_accounts`.
- Produces: account list and detail reads take `(UUID householdId, UUID viewerId)`. Totals (net worth, Home cards, history) take `householdId` and use `SHARED_ONLY`.
- Produces: `AccountService.create...` methods take `CurrentUser`, set the owner to `user.id()` and the household to `user.householdId()`, and take `visibility` from the request (default `shared`).

- [ ] **Step 1: Write the failing tests:**
  - `aPrivateAccountIsListedOnlyForItsOwner`
  - `accountDetailOfSomeoneElsesPrivateAccountIs404`
  - `netWorthIgnoresPrivateAccounts`
  - `accountsOfAnotherHouseholdAreNotVisible`
  - `newAccountIsSharedAndOwnedByTheCreator`
  - Every existing test, moved from user scoping to household scoping.
- [ ] **Step 2: Run them and see them fail.**
- [ ] **Step 3: Implement.** Swap `user_id = :userId` for `household_id = :householdId` throughout. New rows set `household_id`, and `user_id` is left null.
- [ ] **Step 4: Run** `./mvnw -q verify`. Expected: exit 0.
- [ ] **Step 5: Commit** as `feat(accounts): scope accounts and net worth to the household`.

### Task 6: Categories, transfers, and monthly totals by household

**Files:**
- Modify:
  - `categories/` repositories and services that take `userId`: `MonthlyTotalsRepository`, `TransferService`, `TransferSuggestionRepository`, `ReviewService`, `ReviewRepository`, `CategorizationService`, `CategoryRuleRepository`, `AccountTransactionsRepository`, `MerchantLogoRepository`, the backfills, and the listeners
  - `TransactionResponse`, or whatever Account detail and Review return. Find it from `AccountTransactionsRepository`. It adds `transferCounterpart: "private" | null`.
- Test: the existing `categories/` tests, plus `categories/PrivateTransferTest`

**Interfaces:**
- Produces: `monthly_totals` holds shared accounts only. `COUNTED_ROWS` adds `Visibility.SHARED_ONLY` and reads `home_currency` from `households`. `recompute(UUID householdId, Set<YearMonth> months)`.
- Produces: transfer matching runs over every account in the household, private ones included. A matched pair is a transfer whatever the visibility.
  - Shown to anyone but the private account's owner, the shared side carries `transferCounterpart = "private"`. The other side is never returned to them.
  - A suggestion that touches a private account is listed and answerable only by that account's owner. Until then the shared side is an ordinary uncategorized outflow in everyone's Review.
  - Pairing by hand is allowed only when the viewer owns the private side.

- [ ] **Step 1: Write the failing tests:**
  - `monthlyTotalsExcludePrivateAccounts`
  - `sharedToPrivateMoveIsATransferNotSpending`
  - `othersSeeMovedToAPrivateAccountWithoutItsName`
  - `crossLineSuggestionIsListedOnlyForThePrivateOwner`
  - `othersCannotAnswerACrossLineSuggestion`: expect 404.
  - `handPairingRequiresOwningThePrivateSide`
  - `merchantLogosArePerHousehold`
  - The existing tests, moved over.
- [ ] **Step 2: Run them and see them fail.**
- [ ] **Step 3: Implement.**
- [ ] **Step 4: Run** `./mvnw -q verify`. Expected: exit 0.
- [ ] **Step 5: Commit** as `feat(categories): scope categories and transfers to the household`.

### Task 7: Sync by household

**Files:**
- Create: `backend/src/main/resources/db/migration/V36__household_lookups.sql`
- Modify:
  - `sync/` files that take `userId`: `ConnectionRepository`, `ConnectionService`, `ConnectionSyncer`, `LinkedAccountPlanner`, `TransactionRepository`, `SyncJobRepository`, `SyncWorker`, `PendingCleanup`, `WebhookEvents`, `TransactionsChanged`, `MerchantLogosOffered`, `plaid/PlaidDataProvider`
  - The Link token and exchange endpoints, which take `visibility` for the new accounts
- Test: the existing `sync/` tests, plus `sync/HouseholdLookupTest`

**Interfaces:**
- Produces, in V36. Both are `SECURITY DEFINER` functions owned by the migration role with `set search_path = public`, granted `execute` to the app role. A definer function runs with its owner's rights, which is how it sees past row-level security.
  - `household_for_connection(p_provider text, p_external_id text) returns uuid`
  - `claim_next_sync_job(p_now timestamptz) returns table(id uuid, household_id uuid, connection_id uuid, attempts int)`. It keeps today's `for update skip locked` claim, moved into the function.
- Produces: `SyncWorker` claims through the function, then runs the job inside `HouseholdContext.run(job.householdId(), ...)`. The webhook resolves its household through `household_for_connection` before queuing. `SyncJobRepository.enqueue(UUID householdId, UUID connectionId, Instant runAfter)`.
- Produces: accounts created by a sync belong to the connection's household. Their owner is the connection's `linked_by_user_id`, and their visibility is the one chosen when the bank was linked. That choice is stored on the connection as `default_visibility`, added in V36.

- [ ] **Step 1: Write the failing tests:**
  - `webhookFindsItsHouseholdWithNoContext`
  - `workerSyncsEachJobInItsOwnHousehold`
  - `syncedAccountsTakeTheLinkersOwnershipAndChosenVisibility`
  - `aRemovedLinkersConnectionKeepsSyncing`
  - The existing sync tests, moved over.
- [ ] **Step 2: Run them and see them fail.**
- [ ] **Step 3: Implement.**
- [ ] **Step 4: Run** `./mvnw -q verify`. Expected: exit 0.
- [ ] **Step 5: Commit** as `feat(sync): scope sync to the household`.

### Task 8: Ranks and plan by household

**Files:**
- Modify:
  - `ranks/`: `RankRepository`, `RankFactsRepository`, `RankFactsService`, `RankService`, `RankDaily`, `RankPaceService`, `RankDates`, `AccountsChangedListener`
  - `plan/`: `PlanRepository`, `PlanService`, `PlanRankDates`
  - Their controllers
- Test: the existing `ranks/` and `plan/` tests, plus `ranks/HouseholdRankTest`

**Interfaces:**
- Produces: every rank and plan read and write takes `householdId`. Rank facts (balances, debts, spending, emergency fund) use `Visibility.SHARED_ONLY`. A private account can't be chosen as the emergency fund or linked to a goal; trying gets 400 `validation_failed`.

- [ ] **Step 1: Write the failing tests:**
  - `twoPeopleShareOneRank`
  - `privateSavingsDoNotCountTowardTheEmergencyFund`
  - `allPrivateHouseholdIsUnrankedWithoutError`: Review Focus 4.
  - `newEmptyHouseholdHasNoRankAndNoPlanErrors`
  - `privateAccountCannotBeEmergencyFund`
  - The existing tests, moved over.
- [ ] **Step 2: Run them and see them fail.**
- [ ] **Step 3: Implement.**
- [ ] **Step 4: Run** `./mvnw -q verify`. Expected: exit 0.
- [ ] **Step 5: Commit** as `feat(ranks): rank the household`.

### Task 9: Reports by household, with Just me

**Files:**
- Modify:
  - `reports/`: `ReportService`, `ReportTotals`, `ReportTransactionsRepository`, `ReportSetupService`, `ReportSetupRepository`, and the controller
  - The saved-report setup JSON (ADR 0029), which gains `scope`
- Test: the existing `reports/` tests, plus `reports/JustMeTest`

**Interfaces:**
- Produces: a `scope=household|me` query parameter on every report, transactions, merchants, and CSV endpoint. It defaults to `household`; anything else gets 400 `validation_failed` naming `scope`.
  - `household`: `monthly_totals` as today, or `SHARED_ONLY` for filtered reads.
  - `me`: the account filter becomes the requested accounts intersected with `owner_user_id = viewer`, or all of those when none were requested. It always uses the filtered-range path (ADR 0028) and never `monthly_totals`.
  - A guest asking for `me` gets 400.
- Produces: saved reports are household-wide (`household_id`) and store `scope`. A shared `me` report shows each viewer their own accounts. `report_layouts` stays keyed by `user_id`.
- Produces: the account filter's allowed accounts are the viewer's visible accounts, and a private one counts only for its owner.

- [ ] **Step 1: Write the failing tests:**
  - `justMeCountsOnlyAccountsYouOwn`
  - `justMeIncludesYourPrivateAccounts`
  - `householdViewNeverIncludesPrivateRows`: check totals, drill-down, merchants, and CSV (Review Focus 2).
  - `filteringBySomeoneElsesPrivateAccountIsValidationFailed`
  - `savedReportsAreSharedAndKeepTheirScope`
  - `layoutsStayPerPerson`
  - `guestCannotAskForJustMe`
  - The existing tests, moved over.
  - A timing check: the `me` scope over the full demo seed in `DemoSeederFullSizeTest` prints its query plan and stays on the indexed path.
- [ ] **Step 2: Run them and see them fail.**
- [ ] **Step 3: Implement.**
- [ ] **Step 4: Run** `./mvnw -q verify`. Expected: exit 0.
- [ ] **Step 5: Commit** as `feat(reports): add household and just me views`.

### Task 10: Turn on row-level security

**Files:**
- Create: `backend/src/main/resources/db/migration/V37__row_level_security.sql`, and a test helper `TestHousehold.java` next to `TestOwner.java`
- Modify: tests that read or write outside a request (`@JdbcTest` slices and repository tests). They wrap their work in `TestHousehold.run(householdId, ...)`, or use a JUnit extension that sets the household for the test method.
- Test: `config/RowLevelSecurityTest`

**Interfaces:**
- Produces: for each household table, `alter table ... enable row level security` and `create policy household_only on ... using (household_id = nullif(current_setting('app.household_id', true), '')::uuid) with check (same)`. `households`, `household_members`, `users`, and the install tables get no policy. `category_rules` admits `household_id is null` rows (starter rules) for reading only.
- `TestDatabase.deleteAllRows` keeps working, because `TRUNCATE` isn't subject to row-level security.

- [ ] **Step 1: Write the failing tests:**
  - `noHouseholdSetSeesNoRows`: check every policy table.
  - `householdASeesNoRowsOfB`
  - `insertIntoAnotherHouseholdIsRejected`
  - `starterRulesAreVisibleToEveryHousehold`
  - `ownerRoleBypassesForMigrations`
- [ ] **Step 2: Run them and see them fail.**
- [ ] **Step 3: Write the migration.** Then run the full suite and fix every path that ran without a household, by setting it, never by weakening a policy.
- [ ] **Step 4: Run** `./mvnw -q verify`. Expected: exit 0. Also run `cd backend && ./mvnw -q test -Dtest=DemoSeederFullSizeTest -Ddemo.fullSize=true` and confirm the plans still use the `household_id` indexes.
- [ ] **Step 5: Commit** as `feat(db): enforce households with row-level security`.

### Task 11: Invites

**Files:**
- Create:
  - `backend/src/main/resources/db/migration/V38__invitations.sql`
  - `households/InviteController.java`, `households/InviteService.java`, `households/InviteRepository.java`
  - `auth/InviteSession.java`, modeled on `SetupSession`
  - `auth/AttemptLimiter.java`
- Modify: `auth/Roles.java` (`INVITE`), `config/SecurityConfig.java`
- Test: `households/InviteServiceTest`, `households/InviteControllerTest`, `auth/AttemptLimiterTest`, and `NoSecretsInLogsTest`, which gains an invite token case

**Interfaces:**
- Produces: `invitations(id, household_id, role, name text null, token_hash bytea unique, created_by, created_at, expires_at, used_at, revoked_at)`, with row-level security like the other household tables.
- Produces:
  - `POST /api/v1/household/invites {role, name?}`, admin only. Returns `{id, url}`, where `url` = `{app base}/invite#{token}`. The token sits in the fragment so it never reaches server logs.
  - `GET /api/v1/household/invites` lists pending invites, with no tokens.
  - `DELETE /api/v1/household/invites/{id}` revokes one.
- Produces: `POST /api/v1/invites/accept {token, displayName, email}`.
  - Not signed in, new email: starts an invite session (`ROLE_INVITE`: passkey registration and `/logout` only), stores the membership to create, and creates the user and membership when registration succeeds.
  - Not signed in, email that already belongs to a person: answers `{signInFirst: true}`.
  - Signed in as that person: adds the membership and switches to it.
  - Signed in as anyone else: 409 `sign_out_first` (Review Focus 5).
  - Invalid, expired, used, or revoked: 400 `invite_invalid`, with one message for all of them.
  - Each successful step rotates the session ID and CSRF token.
- Produces: `AttemptLimiter.allow(String key): boolean`, kept in memory, allowing 10 failures per IP per 15 minutes. Over the limit: 429 `too_many_attempts`.

- [ ] **Step 1: Write the failing tests:**
  - `tokenIsStoredOnlyAsAHash`
  - `inviteExpiresAfterThreeDays`: use `FixedClock`.
  - `inviteIsSingleUse`
  - `revokedInviteIsInvalid`
  - `inviteSessionCanOnlyRegisterAPasskey`
  - `newPersonJoinsWithTheInvitedRole`
  - `existingPersonJoinsAfterSigningIn`
  - `signedInAsSomeoneElseIsSignOutFirst`
  - `invalidReasonsShareOneMessage`
  - `limiterBlocksAfterTenFailures`
  - `tokenNeverLogged`
  - `onlyAdminsCreateInvites`
- [ ] **Step 2: Run them and see them fail.**
- [ ] **Step 3: Implement.**
- [ ] **Step 4: Run** `./mvnw -q verify`. Expected: exit 0.
- [ ] **Step 5: Commit** as `feat(auth): invite people to a household`.

### Task 12: People and household settings

**Files:**
- Create: `households/PeopleService.java`
- Modify: `households/HouseholdController.java`
- Test: `households/PeopleServiceTest`, `households/HouseholdControllerTest`

**Interfaces:**
- Produces:
  - `GET /api/v1/household` returns `{id, name, timeZone, homeCurrency, people: [{id, displayName, role, you}]}`, for anyone in the household.
  - `PATCH /api/v1/household {name?, timeZone?}`, admin only. Home currency isn't editable.
  - `PATCH /api/v1/household/people/{id} {role}`, admin only.
  - `DELETE /api/v1/household/people/{id}`, admin only.
  - `POST /api/v1/household/leave {movePrivateTo?: householdId}`
  - `DELETE /api/v1/household {confirmName}` deletes the household. Only its only member, who is an admin, may do it.
- Rules, from the spec:
  - The last admin can't be demoted or removed, and can't leave while anyone else is in the household: 409 `last_admin`.
  - Removing or leaving reassigns that person's shared accounts and connections to the removing admin, or, on leave, to the admin who joined first.
  - Their private accounts in the household are deleted through `AccountService.delete`, unless `movePrivateTo` names another of their households. In that case they move with Task 13's move.
  - Their membership row is deleted, and the "Former member" label comes from `owner_user_id` having no membership.
  - Deleting the household requires `confirmName` equal to its name, trimmed and case-sensitive. It deletes every household row and then the household.

- [ ] **Step 1: Write the failing tests:**
  - `lastAdminCannotBeDemotedOrRemoved`
  - `lastAdminCannotLeaveWithOthersPresent`
  - `onlyMemberMayDeleteTheHousehold`
  - `removalKeepsSharedAccountsUnderTheAdmin`
  - `removalDeletesPrivateAccounts`
  - `leaveCanMovePrivateAccountsToAnotherHousehold`
  - `removalLeavesNetWorthAndRankHistoryUnchanged`
  - `formerMemberLabelOnLinkedBy`
  - `deleteHouseholdNeedsTheExactName`
  - `homeCurrencyIsNotEditable`
- [ ] **Step 2: Run them and see them fail.**
- [ ] **Step 3: Implement.**
- [ ] **Step 4: Run** `./mvnw -q verify`. Expected: exit 0.
- [ ] **Step 5: Commit** as `feat(user): manage the people in a household`.

### Task 13: Change visibility and move an account

**Files:**
- Create: `backend/src/main/resources/db/migration/V39__move_account.sql`, `accounts/AccountMove.java`
- Modify: `accounts/AccountService.java`, `accounts/AccountController.java`, `categories/AccountDeletedListener.java` (or a sibling listener for the new events)
- Test: `accounts/AccountVisibilityChangeTest`, `accounts/AccountMoveTest`

**Interfaces:**
- Produces:
  - `PATCH /api/v1/accounts/{id}/visibility {visibility}`, owner only, otherwise 404. It publishes `AccountVisibilityChanged(householdId, months)`, and `categories` recomputes those months before commit.
  - `POST /api/v1/accounts/{id}/move {householdId}`. The owner must be a member or admin of both households, and not a guest; otherwise 404 or 403. It takes both households' write locks in id order, then moves the account, its transactions, snapshots, and suggestions by updating their `household_id`, run as the definer function `move_account(p_account uuid, p_to uuid)` created in `V39__move_account.sql`. The definer sees both households past row-level security and checks nothing itself; the service checks membership first. A suggestion with a side left behind is dropped. A matched pair split by the move keeps its transfer category on both sides. Both households' totals are recomputed for the months the account touches, and both get `AccountsChanged`.
  - A private account that is the emergency fund or linked to a goal can't exist (Task 8), so making an account private first unlinks it, with a 409 `account_in_use` that names the goal. The frontend explains it.

- [ ] **Step 1: Write the failing tests:**
  - `makingPrivateRemovesItsHistoryFromHouseholdTotals`
  - `makingPrivateLeavesPastRankDaysAlone`
  - `onlyTheOwnerCanChangeVisibility`
  - `moveCarriesTransactionsAndSnapshots`
  - `moveRecomputesBothHouseholds`
  - `moveRequiresMembershipInBoth`
  - `splitTransferStaysATransferOnBothSides`
- [ ] **Step 2: Run them and see them fail.**
- [ ] **Step 3: Implement.**
- [ ] **Step 4: Run** `./mvnw -q verify`. Expected: exit 0.
- [ ] **Step 5: Commit** as `feat(accounts): change visibility and move accounts between households`.

### Task 14: Frontend: switcher, household settings, invites

**Files:**
- Create: `frontend/src/features/households/` with:
  - `HouseholdSwitcher.tsx`, `NewHouseholdDialog.tsx`, `NoHouseholdPage.tsx`, `InvitePage.tsx`
  - `HouseholdSettingsPage.tsx`, `ProfileSettingsPage.tsx`
  - `api.ts`, `text.ts`
- Create: the Oxlint override for `src/features/households/**` in `frontend/.oxlintrc.json`
- Modify:
  - `app/router.tsx`: add `settings/household`, `settings/profile`, and the `invite` route outside the signed-in shell
  - `app/shell/Sidebar.tsx`, `app/shell/PhoneBar.tsx`: the switcher at the top of the rail, and in the phone menu
  - `app/pages/SettingsLayout.tsx`: the Household and Profile sections
  - `lib/` auth handling: a 409 `no_household` goes to `NoHouseholdPage`; a 403 `household_access_ended` refetches `me` and invalidates every query
- Test: `features/households/InvitePage.test.tsx` and `features/households/HouseholdSwitcher.test.tsx`. These are auth and protective behavior, so they're tested.

**Interfaces:**
- Consumes: the endpoints from Tasks 2, 11 and 12, through generated types (`npm run gen:api`).
- Behavior to test:
  - The invite page reads the token from `location.hash` and clears it from the address bar at once. It shows "Sign out first" on `sign_out_first` and the single invalid message on `invite_invalid`.
  - Switching households invalidates every TanStack Query cache and returns to Home.
  - `household_access_ended` lands on the next household with a notice.
- Copy (in `text.ts`):
  - "New household", "Invite someone", "Copy link", "This link works once and expires in 3 days."
  - "Leave household"
  - The delete-household dialog: "Delete {name}? This permanently deletes its accounts, transactions, and history for everyone in it. This can't be undone." Its field is "Type {name} to confirm", with the button "Delete permanently".
  - The no-household page: "You're not in a household yet. Create one, or open an invite link."

- [ ] **Step 1: Write the failing tests.**
- [ ] **Step 2: Run** `cd frontend && npx vitest run src/features/households`. Expected: FAIL.
- [ ] **Step 3: Implement.** Match existing Settings pages and the rail's look. There's no mockup for the switcher; keep it a compact menu under the wordmark using the existing menu component.
- [ ] **Step 4: Run** `npx vitest run && npx tsc -b && npm run lint`. Expected: all pass.
- [ ] **Step 5: Commit** as `feat(web): switch households, invite people, manage the household`.

### Task 15: Frontend: private accounts, Just me, and guests

**Files:**
- Modify:
  - The accounts panel row (`features/accounts/`): a "Private" label, plus "Not in household totals" as its warning line
  - Account detail: "Linked by {name}" or "Linked by a former member"; menu items "Make private" / "Share with household" and "Move to another household…", shown only when owned by you
  - `app/add-account/AddAccountDialog.tsx`, and the Plaid Link start: a "Keep this account private" switch
  - The transaction row: the "Moved to a private account" / "From a private account" label when `transferCounterpart` is set
  - `features/reports/ReportsPage.tsx`, `url-state.ts`, `saved.ts`: a Household | Just me `SegmentedControl` above the filters, kept in the URL (`scope`) and remembered in the browser (`reports-scope`), and hidden for guests
  - Every editing control: hidden for guests. Use a `useCanEdit()` hook in `lib/` that reads `me.role`.
- Test: `features/reports/url-state.test.ts` (scope round-trips), and `lib/` `useCanEdit` test. Guest hiding counts as protecting the user.

**Interfaces:**
- Consumes: Tasks 5, 6, 9, and 13 through generated types.

- [ ] **Step 1: Write the failing tests:**
  - `scopeRoundTripsInTheUrl`
  - `savedReportRestoresScope`
  - `guestsCannotEdit`
  - `membersCanEdit`
- [ ] **Step 2: Run them and see them fail.**
- [ ] **Step 3: Implement.** Check it in the browser against the demo seed. Cover a second invited person in a private window, a private account, Just me, and guest view.
- [ ] **Step 4: Run** `npx vitest run && npx tsc -b && npm run lint`. Expected: all pass.
- [ ] **Step 5: Commit** as `feat(web): show private accounts, just me reports, and guest view`.

### Task 16: Drop user_id, seed per household, docs

**Files:**
- Create: `backend/src/main/resources/db/migration/V40__drop_household_user_ids.sql`
- Modify:
  - `demo/DemoSeeder.java`: seeds the current household, and refuses when that household has any account
  - `user/UserRepository.java`: remove `timeZone`, `homeCurrency`, and `allIds` if they're unused, and `users.time_zone`/`home_currency` if nothing reads them
  - `CLAUDE.md`: "Single user for v1" becomes households; "Every query is scoped to the logged-in user's `user_id`" becomes "to the current household's `household_id`, and account reads to what the viewer may see"; the seed command note becomes per household
  - `docs/design.md`: Screens and Settings mention the switcher, Household, and Profile
- Test: `demo/DemoSeederTest`, `ApplicationSmokeTest`

- [ ] **Step 1: Write the failing test** `seedRefusesWhenTheHouseholdHasAccounts`.
- [ ] **Step 2: Write V40.** It drops `user_id` (and its old indexes) from every household table. Confirm nothing references them with `grep -rn "user_id" backend/src/main/java`: only `users`, `household_members`, passkeys, `report_layouts`, `owner_user_id`, and `linked_by_user_id` remain.
- [ ] **Step 3: Run** `./mvnw -q verify`, then `cd frontend && npx vitest run && npx tsc -b && npm run lint`. Expected: all pass. Also run the full-size seed test and confirm the 500 ms target.
- [ ] **Step 4: Commit** as `refactor(db): drop user ids from household data` and `docs: describe households in the project rules`.
