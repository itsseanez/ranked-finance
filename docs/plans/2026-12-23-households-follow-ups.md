# Households follow-ups Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task.

**Goal:** Fix the 5H features that didn't make sense once the maintainer used them (Dec 23, 2026), on branch `feature/households` before it merges.

**Decisions (maintainer, Dec 23, 2026):**
- Belonging to several households stays, but is an advanced feature: the switcher shows only when a person is in two or more households; "New household" also lives in Settings → Household.
- Nobody loses their own private accounts by leaving, being removed, or being demoted to guest: they move to a new one-person household of that person's own.
- Private accounts count toward their owner: Home gets the same Household | Just me switch as Reports. Just me is the accounts the viewer owns (their private accounts plus the shared ones they own). The household rank stays shared-only and is the same in both views. (Chosen as the pattern couples apps and requests converge on: a shared view plus a private personal view.)
- Account detail remembers who added an account ("Added by Sam", or "Added by a former member" after Sam leaves), separately from the owner, which can pass to an admin.

**Spec:** `docs/superpowers/specs/2026-12-22-households-design.md`, ADR 0030, and the decisions above. Record each decision in `docs/design.md` (Households section) in the task that builds it.

## Global Constraints
- Branch `feature/households`. Migration V41 belongs to Task 3; no other task adds a migration. Never edit V1–V40.
- Same rules as the 5H plan: every query scoped to the household and parameterized; account reads use `Visibility`; household totals and the rank stay shared-only; RLS stays on (V37); API additive under `/api/v1/`; Problem Details; generated API types via a throwaway backend on :8081 (never hand-edit `api-schema.d.ts`); `ModularityTest` passes; feature folders never import each other; UI text in each feature's text file; accessibility rules; no attribution lines in commits; Conventional Commits.
- Pages stay under 500 ms with the demo seed. Just me net worth reads snapshots filtered by owned accounts over an indexed range (allowed, Dec 13 rule); never sums all history per request.

---

### Task 1: Switcher only for two or more households
**Files:** `frontend/src/features/households/HouseholdSwitcher.tsx`, `HouseholdSettingsPage.tsx`, `text.ts`; `app/shell/Sidebar.tsx`, `PhoneBar.tsx` if they need a conditional wrapper.
- The rail and phone-menu switcher render nothing when `me.households` has fewer than two entries (no empty bordered slot in the rail).
- Settings → Household gets a "New household" button (any signed-in person, guests included, per spec) opening the existing `NewHouseholdDialog`.
- Tests: `switcherHiddenWithOneHousehold`, `switcherShownWithTwo`, `settingsOffersNewHousehold`.
- Commit `feat(web): show the household switcher only with two or more households`.

### Task 2: Private accounts go with their owner
**Files:** `households/PeopleService.java` (+ controller/request if needed), `frontend/src/features/households/LeaveDialog.tsx`, `HouseholdSettingsPage.tsx`, `text.ts`, `docs/design.md`.
- On leave (without `movePrivateTo`), removal, and demotion to guest: if the person owns private accounts in that household, create a household named with the existing default ("{displayName}'s household"), same home currency and time zone as the one they're leaving, the person as its admin, and move every one of their private accounts there with `AccountMove` (same locks, recomputes, rank rules). With `movePrivateTo`, move there instead (as today). No private accounts → no new household.
- Private-only banks: their connection can't move households (connections stay where linked). Keep today's Task 12 rule (the leaver stays linker; no new accounts are added in the old household), and moved accounts keep syncing through it. If that's not possible for a case, say so in the report rather than deleting.
- Their current household after leaving/removal: the new one if created, else the usual fallback.
- The leave dialog and remove confirmation say where private accounts go ("Your private accounts move to a new household of your own" / "Their private accounts move to a new household of their own"), replacing the deletion warnings.
- Demotion to guest: same move; the role-change confirmation says so when the person has private accounts (the server decides; the UI copy may be generic).
- Tests (backend, test-first): `leavingMovesPrivateAccountsToANewOwnHousehold`, `removalMovesPrivateAccountsToTheirOwnHousehold`, `demotionToGuestMovesPrivateAccounts`, `noPrivateAccountsNoNewHousehold`, `movePrivateToStillWins`, plus the existing net-worth/rank-history-unchanged checks for the household left behind. Update tests that asserted deletion.
- design.md: replace "Their private accounts in that household are deleted" and the demoted-guest ruling.
- Commit `feat(user): keep private accounts with their owner when they leave`.

### Task 3: Remember who added an account
**Files:** `backend/src/main/resources/db/migration/V41__account_added_by.sql`, `accounts/` repository/response, `frontend` Account detail.
- V41: `accounts.added_by_user_id uuid references users(id)` backfilled from `owner_user_id`; not null after backfill. New accounts set it to the creator (hand entry) or the connection's linker (sync). It never changes on ownership handover, merge keeps the surviving account's value, move keeps it.
- `AccountResponse` adds `addedBy: {id, displayName | null, formerMember}` (additive; keep `owner`). Former member = no membership in this household. Never reveals another household's data.
- Account detail shows "Added by {name}" / "Added by a former member" for shared accounts, replacing "Linked by …".
- Tests: migration test (backfill), `addedBySurvivesHandover`, `addedByShowsFormerMember`, a frontend label test only if it protects the user (else none).
- Commit `feat(accounts): remember who added an account`.

### Task 4: Just me on Home
**Files:** `networth/` (controller, service, repository), frontend `features/home/`, shared `lib/net-worth.ts` as needed.
- `GET /api/v1/net-worth`, `/history`, `/sparklines` accept `scope=household|me` (default household; anything else 400 `validation_failed` naming `scope`; guest + me → 400), matching Reports. `me` = accounts the viewer owns (`owner_user_id = viewer`), private included; totals, groups, history and sparklines all follow it. Household scope unchanged.
- Home: a Household | Just me segmented control at the top (same component and storage pattern as Reports: URL `scope`, browser key `home-scope`, try/catch), hidden for guests. The rank badge and Road to Legend stay the household's in both views, labelled "Household rank" in Just me. Net worth card, history chart and accounts groups follow the scope.
- The "Keep this account private" hint becomes: "Only you see it. It counts in your Just me view, not toward the household's net worth or rank."
- Timing: add the me-scope net worth and history to `DemoSeederFullSizeTest`; must stay under budget.
- Tests: backend `justMeNetWorthIncludesMyPrivateAccounts`, `justMeExcludesOthersAccounts`, `householdNetWorthUnchanged`, `guestCannotAskForJustMeNetWorth`; frontend scope round-trip and guest hiding.
- Regenerate API types (throwaway backend on :8081).
- Commit `feat(networth): add a just me view of net worth on home`.
