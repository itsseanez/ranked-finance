# Residence Choice Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** You can tell the app which property you live in or that you don't own your home, each loan links to only one property, a loan can be linked after the property is created, and Legend's hints say what to fix and link to it.

**Architecture:**
- **The answer.** A new `users.owns_no_home` column sits beside the existing `accounts.primary_residence` flag (#48). A new `PUT /api/v1/accounts/residence` sets either answer and clears the other in one transaction. The existing PATCH `primaryResidence: true` clears `owns_no_home` too.
- **The rule.** `ranks/LegendAssets` gets `residenceAnswered` (a flag, or "I don't own"). With "I don't own", every property is a rental.
- **The hints.** They carry the account to act on (`hintAccountId`), and the Ladder turns that into a link to `/accounts?account=<id>` (#49).

**Builds on:** PR #48 (`feature/legend-counts-other-property`) and PR #49 (merged). Start from `main` once #48 is merged, or rebase onto it.

**Tech Stack:** Java 25, Spring Boot 4, `JdbcClient`, Flyway, Postgres, JUnit with Testcontainers; React 19, TanStack Query, Vitest.

**Spec:** `docs/design.md`, under "Rank steps from Diamond to Legend": "Which property is your residence" and "Rentals and their loans" (Dec 11, 2026). Also the Home bullet under "A home" ("Link a loan").

## Global Constraints

- **Answers:** a property flagged `primary_residence`, or `users.owns_no_home = true`, or neither (unanswered). Setting one clears the other in the same transaction. The PUT body is explicit: `{"accountId":"<uuid>"}` or `{"ownsNoHome":true}`, never an empty body. Unanswered means no property counts toward Legend (unchanged from #48).
- **"I don't own my home":** every counted property is a rental, so its value minus its linked loan counts.
- **One loan, one property:** linking a loan already linked to another of the user's properties is a 400 problem on field `linkedLoanId` with the message `This loan is already linked to <that property's name>.` Re-saving a property with its own current loan is allowed. Check this on write only. Don't add a unique index, because existing rows may already break it.
- **Hint codes and copy (verbatim):**
  - `choose_primary_residence`: shown when there's at least one counted property and no answer. The text is "Which property do you live in? Legend leaves your home out and counts the equity in your other property." It has two actions: a link "Choose your home" to `/accounts?account=<hintAccountId>` (the first counted property), and a button "I don't own my home".
  - `link_rental_loan`: the condition is unchanged from #48, except it uses `residenceAnswered`. The text is "A mortgage isn't linked to a property. Link each mortgage to its property so Legend counts only your equity." It has one action: a link "Link a loan" to `/accounts?account=<hintAccountId>` (the first counted rental with no linked loan).
  - The two hints can't both be true, because `link_rental_loan` needs an answer. If they somehow were, `choose_primary_residence` wins.
- **Edit details, for a property:** a "Mortgage" select listing the user's open debt accounts that no *other* property links to, plus the property's current loan. Before one is linked, its first option is "Choose a loan". Unlinking is out of scope, because the PATCH treats null as "unchanged".
- **The add-a-home loan picker** (`features/home/AddAssetDialog.tsx`) leaves out loans another property already links to.
- Money is `BigDecimal`. Every SQL statement runs in at least one test against real Postgres. Every query is scoped by `user_id`. Schema changes are a new Flyway file, `V26__owns_no_home.sql`. API types come from `npm run gen:api`. The API change is additive to v1.
- Rank rules are test-first, and the logic lives in the pure class `LegendAssets`.

## Review Focus

1. **"I don't own my home" while a property is flagged.** The flag is cleared, and every property counts as a rental. Pinned by `ownsNoHomeClearsTheFlag` (Task 1) and `ownsNoHomeCountsEveryProperty` (Task 3).
2. **Flagging a property after answering "I don't own".** `owns_no_home` goes back to false, through both the PUT and the PATCH. Pinned by `flaggingAPropertyClearsOwnsNoHome` and `patchPrimaryResidenceClearsOwnsNoHome` (Task 1).
3. **Saving a property with the loan it already has, or a different loan.** Neither is refused as "already linked", because the check leaves out the property itself. Pinned by `relinkingItsOwnLoanIsAllowed` (Task 2).
4. **A user with no property, or only a closed one.** No `choose_primary_residence` hint. Pinned by `noCountedPropertyNoChooseHint` (Task 3).
5. **The PUT with an account that isn't the user's, isn't a property, or is closed.** It returns a 400 on `accountId` and changes nothing. Pinned by `residenceMustBeAnOpenProperty` (Task 1).

---

### Task 1: Owns-no-home and the residence endpoint

**Files:**
- Create:
  - `backend/src/main/resources/db/migration/V26__owns_no_home.sql`: `alter table users add column owns_no_home boolean not null default false;`
  - `backend/src/main/java/com/rankedfinance/accounts/ResidenceRequest.java`: `record ResidenceRequest(UUID accountId, Boolean ownsNoHome)`. Exactly one is given: an id, or `ownsNoHome` true
- Modify:
  - `user/UserRepository.java`: `boolean ownsNoHome(UUID userId)` and `void setOwnsNoHome(UUID userId, boolean value)`. Leave the `User` record unchanged.
  - `accounts/AccountRepository.java`: `void clearPrimaryResidence(UUID userId)`
  - `accounts/AccountService.java`:
    - `@Transactional void setResidence(UUID userId, ResidenceRequest request)`. It first rejects a body that isn't exactly one answer (400 on `accountId`, nothing written), then calls `startWrite` (so `AccountsChanged` fires and ranks recompute), then either:
      - an id (with no `ownsNoHome`): require an open property of the user's, then `setPrimaryResidence(userId, id, true)` and `setOwnsNoHome(userId, false)`; or
      - `ownsNoHome` true: `clearPrimaryResidence` and `setOwnsNoHome(userId, true)`.
    - `applyFacts`: when `primaryResidence` is true, also call `setOwnsNoHome(userId, false)`.
  - `accounts/AccountController.java`: `PUT /api/v1/accounts/residence`, which returns 204
  - `demo/DemoSeeder.java`: after inserting the persona's property (kind `PROPERTY`), flag it with `accounts.setPrimaryResidence(owner, id, true)`
- Test:
  - `backend/src/test/java/com/rankedfinance/accounts/AccountControllerTest.java`
  - `user/UserRepositoryTest.java` (or the existing user repository test)
  - the demo seeder's existing test

**Interfaces:**
- Produces: `UserRepository.ownsNoHome(UUID)`, `setOwnsNoHome(UUID, boolean)`, and `PUT /api/v1/accounts/residence` with body `{"accountId": "<uuid>"}` or `{"ownsNoHome": true}`. Neither, both, or `ownsNoHome` false alone is a 400 on `accountId` ("Choose a property or say you don't own your home.") and writes nothing.

- [ ] **Step 1: Write the failing tests** in `AccountControllerTest`. Read `owns_no_home` back with `UserRepository.ownsNoHome`.
  - `ownsNoHomeClearsTheFlag`: flag property A, then PUT `{"ownsNoHome":true}`. The response is 204, GET A gives `primaryResidence` false, and `ownsNoHome` is true.
  - `flaggingAPropertyClearsOwnsNoHome`: PUT `{"ownsNoHome":true}`, then PUT `{"accountId":A}`. A is flagged and `ownsNoHome` is false.
  - `patchPrimaryResidenceClearsOwnsNoHome`: PUT `{"ownsNoHome":true}`, then PATCH A with `{"primaryResidence":true}`. `ownsNoHome` is false.
  - `residenceMustBeAnOpenProperty`: PUT with a cash account's id, a closed property's id, and a random UUID. Each gives a 400 problem on field `accountId` with the message "Choose one of your open properties.", and `ownsNoHome` and the flags are unchanged.
  - In the demo seeder's test: the seeded property has `primaryResidence` true.
- [ ] **Step 2: Run** `cd backend && ./mvnw test -Dtest='AccountControllerTest,DemoSeederTest'`. Use the seeder test's real class name. Expected: FAIL (404 on the endpoint, unknown column).
- [ ] **Step 3: Implement** the files above.
- [ ] **Step 4: Run** the same tests, then `./mvnw test`. Expected: PASS, including `ModularityTest`.
- [ ] **Step 5: Commit** `feat(accounts): answer i don't own my home`

### Task 2: One loan per property, and linking from Edit details

**Files:**
- Modify:
  - `accounts/AccountRepository.java`: `Optional<Account> findPropertyLinkedTo(UUID userId, UUID loanId)`
  - `accounts/AccountService.java`: rename `requireOpenDebt(userId, loanId)` to `requireLinkableLoan(UUID userId, UUID loanId, UUID propertyId)`. `propertyId` is null when creating. It keeps the open-debt check, and adds the one-property check, skipping `propertyId` itself.
  - `accounts/AssetService.java`: call the renamed method with `null`
  - `frontend/src/features/accounts/EditAccountDialog.tsx`: the "Mortgage" select for property. Its options come from `useAccounts()`, filtered as described in Global Constraints. It sends `linkedLoanId` only when changed.
  - `frontend/src/features/accounts/text.ts`: `form.linkedLoan: "Mortgage"`, `form.chooseLoan: "Choose a loan"`
  - `frontend/src/features/home/api.ts` (`useOpenLoans`) or `AddAssetDialog.tsx`: leave out loans that another account's `linkedLoanId` points to
- Test:
  - `AccountControllerTest.java`
  - the asset creation test (`AssetControllerTest` or wherever POST of a home with `linkedLoanId` is tested)
  - `AccountRepositoryTest.java`
  - `frontend/src/features/accounts/EditAccountDialog.test.tsx`

**Interfaces:**
- Consumes: `Account.linkedLoanId()` (existing).
- Produces: `AccountRepository.findPropertyLinkedTo(UUID, UUID)`.

- [ ] **Step 1: Write the failing tests:**
  - `secondPropertyCantLinkTheSameLoan` (controller): property A is linked to loan L. Then PATCH property B with `{"linkedLoanId":L}`. The result is a 400 on `linkedLoanId` with "This loan is already linked to A's name." B is unchanged.
  - `newHomeCantLinkALinkedLoan` (asset creation): the same case, but L is used when creating a home.
  - `relinkingItsOwnLoanIsAllowed` (controller): PATCH A with its own loan L gives 200.
  - `findPropertyLinkedTo` (repository): it returns A for L, empty for an unlinked loan, and empty for another user's loan id.
  - `EditAccountDialog.test.tsx`:
    - `propertyCanLinkALoan`: a property, with an open loan that no property links to and a loan linked to another property. Only the free loan is offered. Choosing it and saving sends `linkedLoanId`.
    - A cash account shows no "Mortgage" select.
- [ ] **Step 2: Run** `cd backend && ./mvnw test -Dtest='AccountControllerTest,AccountRepositoryTest,<asset test>'` and `cd frontend && npx vitest run src/features/accounts/EditAccountDialog.test.tsx`. Expected: FAIL.
- [ ] **Step 3: Implement** the files above.
- [ ] **Step 4: Run** `cd backend && ./mvnw test`, and `cd frontend && npx vitest run && npx tsc --noEmit -p . && npm run format && npm run lint`. Expected: PASS.
- [ ] **Step 5: Commit** `feat(accounts): link a loan to only one property, and from edit details`

### Task 3: Legend reads the answer, and its hints point at an account

**Files:**
- Modify:
  - `ranks/LegendAssets.java`:
    - Replace `residenceFlagged(List<Account> allAccounts)` with `residenceAnswered(boolean ownsNoHome, List<Account> allAccounts)`, and rename the boolean parameter of `total` and `counting` to `residenceAnswered`. The flagged property is still never a rental.
    - Replace `rentalLoanUnlinked(...)` with `Optional<UUID> unlinkedRental(boolean residenceAnswered, List<Account> counted)`. It has the same condition, and returns the first counted rental with no linked loan.
    - Add `Optional<UUID> unchosenProperty(boolean residenceAnswered, List<Account> counted)`, which returns the first counted property when the residence is unanswered.
  - `ranks/RankFactsService.java`: read `users.ownsNoHome(userId)` once into the `Context`, and fill the two new facts from today's counted accounts
  - `ranks/RankFacts.java`: replace `boolean rentalLoanUnlinked` with `UUID unchosenPropertyId` and `UUID unlinkedRentalId`. Both are nullable and computed from that day's counted accounts.
  - `ranks/RankResult.java`: `Status` gains `UUID hintAccountId` next to `hint`. `withHint(String hint, UUID accountId)`.
  - `ranks/RankEvaluator.java`: Legend's status takes `choose_primary_residence` with `unchosenPropertyId`, else `link_rental_loan` with `unlinkedRentalId`
  - `ranks/RankView.java` and `RankService`: `UUID hintAccountId` after `hint`
- Test:
  - `LegendAssetsTest.java`, `RankEvaluatorTest.java`, `RankControllerTest.java`
  - `RankFactsServiceTest.java`
  - Update `RankFactsBuilder`

**Interfaces:**
- Consumes: `UserRepository.ownsNoHome(UUID)` (Task 1).
- Produces: JSON `hint` and `hintAccountId` on each rank in `GET /api/v1/ranks`.

- [ ] **Step 1: Write the failing tests:**
  - `LegendAssetsTest`:
    - `ownsNoHomeCountsEveryProperty`: no flag, `residenceAnswered(true, …)`, a property worth 400,000 linked to a loan of 300,000, plus cash 1,000. The total is 101,000.00.
    - `unchosenPropertyWhenUnanswered`: it returns the property's id when unanswered, and empty when answered.
    - `noCountedPropertyNoChooseHint`: it returns empty with no property in the counted list.
    - Update the existing `rentalLoanUnlinked…` cases to `unlinkedRental`, asserting the rental's id.
  - `RankEvaluatorTest.legendHintsCarryTheAccount`:
    - facts with `unchosenPropertyId` P give `hint` `choose_primary_residence` and `hintAccountId` P;
    - facts with only `unlinkedRentalId` R give `link_rental_loan` and R;
    - neither gives both null;
    - every other rank's hint is null.
  - `RankFactsServiceTest.ownsNoHomeMakesARentalCount`: a property and a linked mortgage with snapshots, and `setOwnsNoHome(user, true)`. The property's equity counts in `investedAssets`, and `unchosenPropertyId` is null.
  - `RankControllerTest`: the Legend entry's JSON has `"hint":"choose_primary_residence"` and `"hintAccountId":"<property id>"` for an owner with one property and no answer.
- [ ] **Step 2: Run** `cd backend && ./mvnw test -Dtest='LegendAssetsTest,RankEvaluatorTest,RankFactsServiceTest,RankControllerTest'`. Expected: FAIL (compile).
- [ ] **Step 3: Implement** the files above.
- [ ] **Step 4: Run** `./mvnw test`. Expected: PASS, including the unchanged Legend cases in `RankScenarioTest` and `RankEvaluatorInvariantsTest`.
- [ ] **Step 5: Commit** `feat(ranks): ask where you live and point legend's hints at the account`

### Task 4: Hint actions on the Ladder

**Files:**
- Modify:
  - Run `cd frontend && npm run gen:api` with the backend running on the dev profile.
  - `frontend/src/lib/rank-text.ts`: the `hints` record maps each code to its text and action labels (copy from Global Constraints). Export the shape so `Ladder.tsx` can render the actions.
  - `frontend/src/lib/ranks.ts`: `useAnswerNoHome()`, a mutation that PUTs `{"ownsNoHome":true}` to `/api/v1/accounts/residence`, then invalidates `ranksQueryKey`, `accountsQueryKey` and `netWorthQueryKey`
  - `frontend/src/features/ranks/Ladder.tsx`: under the hint text, a `Link` to `/accounts?account=${rank.hintAccountId}` with the action label. For `choose_primary_residence`, add the "I don't own my home" button too, disabled while pending and showing the error message on failure.
- Test: `frontend/src/features/ranks/Ladder.test.tsx`

**Interfaces:**
- Consumes: `hint` and `hintAccountId` on `RankView` (Task 3), and `PUT /api/v1/accounts/residence` (Task 1).

- [ ] **Step 1: Write the failing tests** in `Ladder.test.tsx`:
  - `chooseResidenceHintLinksToTheProperty`: a Legend rank with `hint: "choose_primary_residence"` and `hintAccountId: "p1"` shows the hint text, and a link "Choose your home" with `href` `/accounts?account=p1`.
  - `iDontOwnMyHomeSendsTheAnswer`: clicking "I don't own my home" sends a PUT to `/api/v1/accounts/residence` with body `{"ownsNoHome":true}`.
  - `rentalLoanHintLinksToTheRental`: `link_rental_loan` with `r1` shows the new copy and a link "Link a loan" to `/accounts?account=r1`. The existing `showsTheRentalLoanHint` test is updated to the new copy.
- [ ] **Step 2: Run** `cd frontend && npx vitest run src/features/ranks/Ladder.test.tsx`. Expected: FAIL.
- [ ] **Step 3: Implement** the files above.
- [ ] **Step 4: Run** `cd frontend && npx vitest run && npx tsc --noEmit -p . && npm run format && npm run lint`. Expected: all pass.
- [ ] **Step 5: Check it in the browser** with the demo seed, or by hand-entering a property:
  - With no answer, the Legend row asks where you live.
  - "Choose your home" opens Accounts on that property.
  - "I don't own my home" swaps the hint and moves Legend's progress.
  - Linking a loan from Edit details clears `link_rental_loan`.

  If you can't sign in, say so in the report.
- [ ] **Step 6: Commit** `feat(web): act on legend's residence and loan hints`
