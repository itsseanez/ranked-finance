# Reports Layout and Saved Reports Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Reports sections can be reordered and hidden. Your layout is remembered on the server, and named saved reports store the period, filters, order, hidden sections, and views.

**Architecture:**
- A pure `ReportSetups` class validates and reconciles one setup shape (JSON).
- Two tables (V32) store your default layout and your saved reports. The `reports` package serves `/api/v1/reports/layout` and `/api/v1/reports/saved`.
- The frontend keeps period, filters, and the Spending view in the URL (as today) and holds section order, hidden sections, and the other views in page state. It saves the default layout automatically and compares the current state with the stored setup to show "Unsaved changes".

**Tech Stack:** Java 25, Spring Boot 4, `JdbcClient`, Jackson 3 (`tools.jackson`), Flyway, JUnit + Testcontainers; React 19, TanStack Query, `@dnd-kit/core` 6.3.1 + `@dnd-kit/sortable` 10.0.0 (already used by Plan, ADR 0027), Vitest + Testing Library.

**Spec:** `docs/superpowers/specs/2026-12-22-reports-layout-and-saved-reports-design.md` (approved Dec 22, 2026). Read it before any task. Branch `feature/reports-saved-views`, stacked on `feature/reports-page` (PR #69).

## Global Constraints

- **Section keys and default order:** `cash_flow`, `spending`, `income_spending`, `net_worth`. The rank line is not a section.
- **Views:** Spending `bars | donut | table` (default `bars`). The other sections use `chart | table` (default `chart`).
- **Setup JSON:**
  - `{"sections":[{"key","hidden","view"}…], "period"?, "filters"?}`.
  - `period` is `{"kind":"relative","unit":"month|quarter|year"}` or `{"kind":"fixed","range":"<ReportRange string>"}`.
  - `filters` is `{"accounts":[uuid…],"categories":[key…],"merchants":[key…]}`.
  - The default layout has no `period` or `filters`.
- **Reconcile on read:**
  - drop unknown keys;
  - append missing known keys at the end, shown;
  - an unknown view falls back to the default;
  - drop account ids the user doesn't have, and count how many were dropped;
  - never drop category or merchant keys.
- **Validate on write:**
  - known keys, no duplicates, valid views;
  - a valid period (a fixed range must parse with `ReportRange`);
  - account ids belong to the user;
  - category and merchant keys are non-blank and at most 200 characters.
  - Refuse with `VALIDATION_FAILED`.
- **Names and limits:**
  - A name is 1–60 characters after trimming, unique per user ignoring case. A clash returns `CONFLICT` with the message "You already have a report called '<name>'".
  - At most 50 saved reports per user; the 51st returns `CONFLICT` "You can save up to 50 reports".
- **Migration:** next free Flyway number, **V32** today. Renumber before merge if another branch takes it and V32 hasn't run anywhere shared. Grants follow ADR 0015.
- **Rules:**
  - every query is scoped by `user_id` and parameterized;
  - every SQL statement runs in a `@JdbcTest`;
  - the API stays under `/api/v1/`;
  - regenerate types against a throwaway backend (Task 3);
  - Problem Details for errors.
- **Frontend:**
  - UI text lives in `features/reports/text.ts`;
  - the feature imports no other feature;
  - keyboard-usable with visible focus;
  - pop-ups use `Modal` (× close, `hints`);
  - no layout tests.
- **Exact copy:**
  - "Saved reports", "Save", "Update", "Save as new", "Unsaved changes".
  - "Reports (your layout)", "Rename", "Delete".
  - "Move up", "Move down", "Hide section", "Show".
  - Hidden line: "`<n>` hidden: `<names>`".
  - "Keep the current period", "Opens to the current month" / "… quarter" / "… year", "Always `<period label>`".
  - "Leave without saving?" with "Save" / "Leave".
  - "1 filter no longer applies" / "`<n>` filters no longer apply".
  - Drag announcements: "Picked up `<section>`. Position `<i>` of `<n>`." / "`<section>` moved to position `<i>` of `<n>`." / "`<section>` dropped at position `<i>` of `<n>`."
- **Process:**
  - Conventional Commits, no attribution lines, never `--no-verify`.
  - Never commit `backend/mvnw.cmd`, `build/`, or `docs/plans/2026-12-22-permanent-account-delete.md`.
  - Never name another finance app.
  - Processes: start only your own on :8081 and a throwaway Postgres container on another port. Stop exactly those PIDs and containers. Never use pkill, killall, or `-f`. Never touch :8080, :5173, or :5432.
- **Verify:**
  - Backend: `cd backend && ./mvnw spotless:apply && ./mvnw test`.
  - Frontend: `cd frontend && npm run format && npx vitest run && npx tsc -b && npm run lint && npx prettier --check src && npm run build`.

## Review Focus

1. **A saved report from before a section existed** opens with every current section, the new one last and shown. Task 1 tests it.
2. **A saved report filtering a deleted account** opens without that filter and says "1 filter no longer applies". It doesn't fail. Tasks 1 and 5 test it.
3. **Another user's saved report id** (guessed or pasted) returns 404 on get, update, and delete, never their data. Task 2 tests it.
4. **Renaming to a name that differs only in case** ("monthly" vs "Monthly") from another report is refused with the clear message. Renaming a report to its own name in a new case is allowed. Tasks 2 and 3 test it.
5. **Reloading an open saved report after changing the period** keeps the change and still shows "Unsaved changes". It does not revert or silently save. Task 5 tests it.

---

### Task 1: The setup shape, validation, and reconciliation (pure)

**Files:**
- Create: `backend/src/main/java/com/rankedfinance/reports/ReportSetup.java` (records), `backend/src/main/java/com/rankedfinance/reports/ReportSetups.java` (pure logic)
- Test: `backend/src/test/java/com/rankedfinance/reports/ReportSetupsTest.java`

**Interfaces:**
- Produces:
  - `record ReportSetup(List<SectionSetup> sections, PeriodSetup period, FilterSetup filters)`, where `period` and `filters` may be null.
  - `record SectionSetup(String key, boolean hidden, String view)`.
  - `record PeriodSetup(String kind, String unit, String range)`.
  - `record FilterSetup(List<UUID> accounts, List<String> categories, List<String> merchants)`.
  - `static final List<String> ReportSetups.SECTION_KEYS` (the default order).
  - `static ReportSetup ReportSetups.defaultLayout()`.
  - `static ReportSetup ReportSetups.validate(ReportSetup setup, Set<UUID> userAccountIds, LocalDate today)`. It returns a normalized copy, or throws `ApiException(VALIDATION_FAILED, message)`.
  - `record Reconciled(ReportSetup setup, int droppedFilters)`.
  - `static Reconciled ReportSetups.reconcile(ReportSetup stored, Set<UUID> userAccountIds)`.

- [ ] **Step 1: Write the failing tests** (plain JUnit):
  - `defaultLayoutListsTheFourSectionsShown`: keys `[cash_flow, spending, income_spending, net_worth]`, all `hidden=false`, views `chart, bars, chart, chart`.
  - `reconcileAppendsAMissingSectionShownAtTheEnd`: stored `[net_worth, spending]` gives `[net_worth, spending, cash_flow, income_spending]`, the appended ones `hidden=false`.
  - `reconcileDropsAnUnknownKey`: stored `[old_thing, spending, …]` no longer contains `old_thing`.
  - `reconcileFallsBackForAnUnknownView`: spending `"heatmap"` becomes `"bars"`.
  - `reconcileDropsAccountsTheUserNoLongerHas`: filters `[a1, gone]` with user accounts `{a1}` give `[a1]` and `droppedFilters == 1`. Categories and merchants are untouched.
  - `validateRefusesDuplicatesUnknownKeysAndBadViews`: three cases, each throwing `VALIDATION_FAILED`.
  - `validateRefusesAnotherUsersAccount`: an account id outside `userAccountIds` is refused.
  - `validatePeriod`:
    - accepted: `relative/month`, `relative/quarter`, `relative/year`, `fixed/"month:2026-11"`, `fixed/"custom:2026-01-01..2026-03-31"`;
    - refused: `relative/week`, `fixed/"month:2099-01"` (future, via `ReportRange`), `fixed/"nonsense"`.
  - `validateRefusesBlankOrLongFilterKeys`: `""` and a 201-character key are refused.
- [ ] **Step 2: Run** `cd backend && ./mvnw test -Dtest=ReportSetupsTest`. Expected: compile failure.
- [ ] **Step 3: Implement** both files.
  - `validate` parses fixed ranges through the existing `ReportRange` parsing, with `today` passed in.
  - Reconciliation keeps the stored order of known keys.
  - Explain records in one comment line the first time they appear: "a record is an immutable data class, like a frozen JS object with a fixed shape".
- [ ] **Step 4: Run** the same command. Expected: PASS.
- [ ] **Step 5: Commit** `feat(reports): validate and reconcile report setups`.

### Task 2: Tables and repository

**Files:**
- Create: `backend/src/main/resources/db/migration/V32__report_layouts_and_saved_reports.sql`, `backend/src/main/java/com/rankedfinance/reports/ReportSetupRepository.java`, `docs/adr/0029-report-setups-as-json.md`
- Test: `backend/src/test/java/com/rankedfinance/reports/ReportSetupRepositoryTest.java` (`@JdbcTest`, shared Testcontainers Postgres, like the other repository tests)

**Interfaces:**
- Consumes: `ReportSetup` (Task 1).
- Produces:
  - `Optional<ReportSetup> layout(UUID userId)` and `void saveLayout(UUID userId, ReportSetup setup)` (an upsert);
  - `record SavedReportRow(UUID id, String name, ReportSetup setup, Instant updatedAt)`;
  - `List<SavedReportRow> list(UUID userId)`, ordered by `lower(name)`;
  - `Optional<SavedReportRow> find(UUID userId, UUID id)`;
  - `UUID create(UUID userId, String name, ReportSetup setup)`;
  - `boolean update(UUID userId, UUID id, String name, ReportSetup setup)`, false when not found;
  - `boolean delete(UUID userId, UUID id)`;
  - `int count(UUID userId)`;
  - `boolean nameTaken(UUID userId, String name, UUID exceptId)`.
  - The setup is stored as `jsonb` (`cast(:setup as jsonb)`) and mapped with the app's `JsonMapper`.

- [ ] **Step 1: Write the failing tests:**
  - `layoutRoundTripsAndUpserts`: save twice; the second wins; another user sees empty.
  - `savedReportCrudIsScopedToTheUser`: create for user A. User B's `find`, `update` and `delete` on A's id return empty, false and false, and A's row is unchanged (Review Focus 3).
  - `listIsOrderedByNameIgnoringCase`: "b", "A", "c" are listed as A, b, c.
  - `nameTakenIgnoresCaseAndCanExcludeItself`: "Monthly" exists, so "monthly" is taken. Excluding its own id, it isn't (Review Focus 4).
  - `uniqueIndexRefusesASecondNameDifferingOnlyInCase`: inserting "monthly" after "Monthly" for the same user throws `DuplicateKeyException`, and the same name for another user is fine.
  - `countCountsOnlyTheUsersReports`.
- [ ] **Step 2: Run** `./mvnw test -Dtest=ReportSetupRepositoryTest`. Expected: FAIL.
- [ ] **Step 3: Write V32:**
  - `report_layouts(user_id uuid primary key references users(id) on delete cascade, setup jsonb not null, updated_at timestamptz not null default now())`.
  - `saved_reports(id uuid primary key, user_id uuid not null references users(id) on delete cascade, name text not null, setup jsonb not null, created_at timestamptz not null default now(), updated_at timestamptz not null default now())`.
  - `create unique index saved_reports_user_name on saved_reports (user_id, lower(name))`.
  - Grants to `${app_role}` as earlier migrations do.

  Then implement the repository, and ADR 0029: one `jsonb` setup column instead of child tables, because the shape is UI state that's validated in code and read whole. Alternatives considered: section rows plus filter rows.
- [ ] **Step 4: Run** the same command. Expected: PASS.
- [ ] **Step 5: Commit** `feat(reports): store report layouts and saved reports`.

### Task 3: Service and endpoints

**Files:**
- Create: `backend/src/main/java/com/rankedfinance/reports/ReportSetupService.java`, `ReportSetupController.java`, and request/response records in `ReportSetupApi.java`
- Modify: `frontend/src/lib/api-schema.d.ts` (regenerated only)
- Test: `backend/src/test/java/com/rankedfinance/reports/ReportSetupServiceTest.java` (`@JdbcTest` with the service imported, fixed `Clock`), `ReportSetupControllerTest.java` (follow `ReportControllerTest`'s setup)

**Interfaces:**
- Consumes: Tasks 1–2; the user's account ids through the `accounts` module's public API (whatever `ReportService` uses for the account filter); the user's today as `ReportService` gets it.
- Produces:
  - `GET /api/v1/reports/layout` returns `SetupView{ setup, droppedFilters }`. `PUT /api/v1/reports/layout` takes `{ setup }` and returns 204.
  - `GET /api/v1/reports/saved` returns `[{ id, name, updatedAt }]`.
  - `POST /api/v1/reports/saved` takes `{ name, setup }` and returns 201 with `{ id, name, updatedAt }`.
  - `GET /api/v1/reports/saved/{id}` returns `{ id, name, setup, droppedFilters }`.
  - `PUT /api/v1/reports/saved/{id}` takes `{ name?, setup? }` and returns `{ id, name, updatedAt }`. `DELETE /api/v1/reports/saved/{id}` returns 204.
  - Unknown or another user's id returns `NOT_FOUND`.
  - A layout `PUT` with `period` or `filters` is refused.

- [ ] **Step 1: Write the failing tests:**
  - `layoutDefaultsToTheFourSectionsWhenNoneSaved`.
  - `saveRefusesABlankOrTooLongName` (0 characters after trim, 61 characters).
  - `saveRefusesACaseOnlyClashWithTheMessage`: the message is exactly "You already have a report called 'Monthly'".
  - `renamingToItsOwnNameInANewCaseIsAllowed`.
  - `the51stSavedReportIsRefused`.
  - `getReconcilesAndCountsDroppedFilters`: save with account a1, delete a1 (or remove it from the user's accounts through the test fixture), then `get` returns no a1 and `droppedFilters == 1`.
  - `controllerReturnsProblemDetailsFor404And409`.
  - `controllerScopesToTheSignedInUser`.
- [ ] **Step 2: Run** `./mvnw test -Dtest='ReportSetup*'`. Expected: FAIL.
- [ ] **Step 3: Implement.** Trim names. Map a `DuplicateKeyException` that slips past `nameTaken` (a race) to the same `CONFLICT`.
- [ ] **Step 4: Run** the backend verify. Expected: PASS, and `ModularityTest` green.
- [ ] **Step 5: Regenerate types.** Start a throwaway Postgres container on a free port, mounting `db/init` so the roles exist. Then run the backend on :8081 with `DB_URL` pointed at it and `--spring.docker.compose.enabled=false`. Run `cd frontend && npx openapi-typescript http://localhost:8081/v3/api-docs -o src/lib/api-schema.d.ts && npx prettier --write src/lib/api-schema.d.ts`. Stop exactly that PID and container.
- [ ] **Step 6: Commit** `feat(reports): serve report layouts and saved reports` (backend plus schema).

### Task 4: Reorder and hide on the page, with your layout saved

**Files:**
- Create: `frontend/src/features/reports/layout.ts` (pure helpers), `frontend/src/features/reports/SortableSections.tsx`, `frontend/src/features/reports/HiddenSections.tsx`
- Modify: `frontend/src/features/reports/ReportsPage.tsx`, `SectionCard.tsx` (handle, ⋯ menu via `components/Menu.tsx`, controlled view), `api.ts` (`useReportLayout`, `useSaveReportLayout`), `text.ts`
- Test: `layout.test.ts`, `ReportsPage.test.tsx` additions

**Interfaces:**
- Consumes: Task 3 endpoints, generated types.
- Produces:
  - `type SectionKey = "cash_flow" | "spending" | "income_spending" | "net_worth"`;
  - `type SectionState = { key: SectionKey; hidden: boolean; view: string }`;
  - in `layout.ts`: `move(sections, key, toIndex): SectionState[]`, `setHidden(sections, key, hidden)`, `setView(sections, key, view)`, `sameLayout(a, b): boolean`;
  - `useReportLayout()`, with query key `["reports", "layout"]`;
  - `useSaveReportLayout()`, which sends the PUT and updates the query cache.
  - `SectionCard` gains `view` / `onViewChange` (controlled for every section), `dragHandle?: ReactNode`, and `menu?: ReactNode` props.

- [ ] **Step 1: Write the failing tests:**
  - `layout.test.ts`: `move` reorders and keeps the others' relative order; `setHidden` and `setView` are immutable; `sameLayout` compares order, hidden and views.
  - `menuMovesASectionUpAndDown`: Spending's ⋯ → Move up puts it first. Move up is disabled on the first section and Move down on the last.
  - `keyboardDragMovesASection`: focus Spending's handle, press Space, ArrowDown, Space. The order changes and the live region reads "Spending dropped at position 3 of 4." (exact copy).
  - `hideAndShowASection`: Hide section removes Cash flow from the list. The line reads "1 hidden: Cash flow". Show → Cash flow puts it back at its old position.
  - `layoutChangesAreSavedOnce`: two quick menu moves send one PUT with the final order (fake timers, a 500 ms debounce).
  - `aFailedLayoutSaveKeepsTheChangeAndOffersRetry`.
  - `spendingViewInTheUrlBeatsTheLayout`: layout spending `donut` plus `?view=table` shows the table.
- [ ] **Step 2: Run** `npx vitest run src/features/reports`. Expected: FAIL.
- [ ] **Step 3: Implement.**
  - Sections render from `SectionState[]`, with the layout from `useReportLayout()` when no saved report is open.
  - Use `@dnd-kit/sortable` with `PointerSensor` and `KeyboardSensor` (`sortableKeyboardCoordinates`) and the announcements in `text.ts`. Copy the Plan page's setup (`features/plan`) without importing it.
  - Print skips hidden sections and follows the order.
- [ ] **Step 4: Run** the frontend verify. Expected: PASS.
- [ ] **Step 5: Commit** `feat(web): reorder and hide report sections`.

### Task 5: Saved reports

**Files:**
- Create: `frontend/src/features/reports/SavedReportsMenu.tsx`, `SaveReportDialog.tsx`, `saved.ts` (pure: `toSetup(state)`, `fromSetup(setup)`, `isDirty(current, stored)`)
- Modify: `ReportsPage.tsx`, `url-state.ts` (the `report` param), `api.ts` (`useSavedReports`, `useSavedReport(id)`, create, update and delete mutations), `text.ts`, `docs/design.md` (Reports section)
- Test: `saved.test.ts`, `ReportsPage.test.tsx` additions

**Interfaces:**
- Consumes:
  - Tasks 3–4;
  - `Period` / `ShownPeriod` from `period.ts`: a relative period is `{kind:"period", unit, at:null}`; a fixed one is `{kind:"period", unit, at}` or `{kind:"custom", from, to}`;
  - `describePeriod` for the "Always …" label.
- Produces:
  - `isDirty(current: {period, filters, sections}, stored: ReportSetup): boolean`. A relative period counts as equal when the current period is that unit's current period.
  - The URL param `report=<uuid>`.

- [ ] **Step 1: Write the failing tests:**
  - `saved.test.ts`:
    - `toSetup` / `fromSetup` round trip;
    - `isDirty` is false right after opening, and true after a period step, a filter change, a move, a hide, or a view change;
    - a relative-month report stays clean as the calendar moves.
  - `savingOpensWithTheRightPeriodDefault`:
    - on the current month, the "Keep the current period" choice defaults to relative and reads "Opens to the current month";
    - on November 2026 (past), it defaults to fixed and reads "Always November 2026";
    - on custom dates, it defaults to fixed.
  - `saveAddsItToTheMenuAndOpensIt`: Save → name "Monthly check-in" → Enter. The menu lists it with a check, and the URL has `report=`.
  - `openingASavedReportAppliesEverything`: period, filters, order, hidden sections and views all match the stored setup.
  - `unsavedChangesUpdateAndSaveAsNew`: change the period and "Unsaved changes" appears. Update sends a PUT and the label clears. Save as new asks for a name and creates a second report.
  - `reloadKeepsUnsavedChanges` (Review Focus 5): render with `?report=X&period=month&at=2026-11` while stored is relative month. "Unsaved changes" shows and nothing is saved.
  - `droppedFilterNotice` (Review Focus 2): `droppedFilters: 1` shows "1 filter no longer applies".
  - `renameAndDelete`: rename refuses the server's 409 message inline. Delete confirms in the standard confirm pop-up, then returns to "Reports (your layout)".
  - `leaveWithoutSavingAsks`: choosing another report from the menu while dirty asks "Leave without saving?" with Save / Leave.
- [ ] **Step 2: Run** `npx vitest run src/features/reports`. Expected: FAIL.
- [ ] **Step 3: Implement.**
  - Opening a saved report writes its period, filters and Spending view into the URL and puts its sections into page state.
  - With a saved report open, layout changes don't go to `/layout`.
  - Add a `beforeunload` prompt only while dirty.
  - Print adds the saved report's name to the printed title.
  - Update `docs/design.md`'s Reports section (reordering, hiding, your layout, saved reports) as decided Dec 22, 2026.
- [ ] **Step 4: Run** the frontend verify and the backend verify. Expected: PASS.
- [ ] **Step 5: Commit** `feat(web): save and open named reports` and `docs: record report layouts and saved reports`.

### Task 6: Browser check with the maintainer

Not dispatched. Restart the maintainer's :8080 backend on this branch (V32 runs on the local database). Then check:
- dragging with a mouse and with the keyboard;
- Hide and Show;
- the layout following to a second browser;
- saving relative and fixed reports and reopening them next to a period change;
- Unsaved changes with Update and Save as new;
- Rename and Delete;
- print with hidden sections;
- phone width;
- light and dark.
