# Reports Tabs: Stage 1, the Tab Shell — Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Turn the Reports page from a sortable stack of cards into fixed tabs (Cash flow · Spending · Sankey · Net worth · Compare) under one header line, with the tab in the URL and in saved reports.

**Architecture:** The page keeps its one `GET /api/v1/reports` call; tabs only choose which existing sections render. A pure `tabs.ts` maps tabs ↔ sections and old links; the tab rides in the URL (`?tab=`) beside the period and filters, the way the Spending view already does. Saved reports gain an optional `tab` in `ReportSetup`; your layout never stores one (the browser remembers the last tab). Drag, the ⋯ menu, and hidden sections go.

**Tech Stack:** React 19, TypeScript, React Router, TanStack Query, Tailwind v4, Vitest + Testing Library; Java 25 / Spring Boot 4, JUnit.

**Spec:** `docs/superpowers/specs/2026-12-24-reports-tabs-design.md` (stage 1 of its build order). Read it first.

## Global Constraints

- Tab keys, exactly: `cash_flow`, `spending`, `sankey`, `net_worth`, `compare` (stage 3 adds `income`; the backend accepts it from this stage so stage 3 needs no API change). Order on screen: Cash flow · Spending · Sankey · Net worth · Compare (Income goes after Spending in stage 3).
- Tab → sections: `cash_flow` → `income_spending`; `spending` → `spending`; `sankey` → `cash_flow`; `net_worth` → `net_worth`; `compare` → `compare`, `debt`, `assets` (in that order).
- No `?tab=` → the saved report's tab, else the tab this browser last showed, else `cash_flow`.
- Switching tabs never writes to the server and never marks a saved report as changed.
- Section keys, the layout API's section list, CSV section names: unchanged. The API changes by addition only (`/api/v1/`).
- WAI-ARIA tabs: `role="tablist"` / `tab` / `tabpanel`, `aria-selected`, `aria-controls`, roving `tabIndex`, ←/→/Home/End move and activate.
- UI text lives in `features/reports/text.ts`. Commits: Conventional Commits, no Claude attribution lines.

## Review Focus

1. A saved report saved before tabs (no `tab`) opens on Cash flow, not on whatever tab the browser last showed. → Task 4 test `openingAnOldSavedReportOpensCashFlow`.
2. An unknown `?tab=nope` in a link opens the default tab instead of an empty page. → Task 3 test `parseTabIgnoresUnknownValues`.
3. Home's "How you compare" link (`/reports#report-section-compare`, also old bookmarks with `#report-section-cash_flow`) lands on the right tab. → Task 3 `tabForHashMapsEverySection`, Task 5 `oldSectionLinkOpensItsTab`.
4. Changing the period or a filter keeps the open tab (and the tab keeps the period). → Task 4 `setParamsKeepsTheTab`.
5. A browser that refuses storage (private mode) still opens Cash flow and switches tabs. → Task 3 `rememberedTabFallsBackWithoutStorage`.

---

### Task 1: Drop the column experiment, keep the card fixes

The working tree has uncommitted Dec 24 changes. Keep: `@container` on `SectionCard.tsx` and `PeerSectionCard.tsx`; the Sankey's two-line labels in `CashFlowSection.tsx` (`LABEL_ROOM = 172`, `min-w-[520px]`). Drop the rest.

**Files:**
- Restore from HEAD: `frontend/src/features/reports/SortableSections.tsx`, `frontend/src/features/reports/ReportsPage.test.tsx`, `docs/design.md`
- Delete: `frontend/src/features/reports/balance.ts`, `frontend/src/features/reports/balance.test.ts`

- [ ] **Step 1:** `git restore frontend/src/features/reports/SortableSections.tsx frontend/src/features/reports/ReportsPage.test.tsx docs/design.md && rm frontend/src/features/reports/balance.ts frontend/src/features/reports/balance.test.ts`
- [ ] **Step 2:** Run `cd frontend && npx tsc -b && npx vitest run src/features/reports`. Expected: all pass.
- [ ] **Step 3: Commit**
```bash
git add frontend/src/features/reports/SectionCard.tsx frontend/src/features/reports/PeerSectionCard.tsx frontend/src/features/reports/CashFlowSection.tsx
git commit -m "feat(web): fit the cash flow diagram and report cards to narrower widths"
```

---

### Task 2: `tab` in the report setup (backend)

**Files:**
- Modify: `backend/src/main/java/com/rankedfinance/reports/ReportSetup.java`, `ReportSetups.java`, `ReportSetupService.java`
- Test: `backend/src/test/java/com/rankedfinance/reports/ReportSetupsTest.java`, `ReportSetupServiceTest.java`
- Regenerate: `frontend/src/lib/api-schema.d.ts` (`npm run gen:api`)

**Interfaces:**
- Produces: `record ReportSetup(List<SectionSetup> sections, PeriodSetup period, FilterSetup filters, String scope, String tab)`; `ReportSetups.TAB_KEYS = List.of("cash_flow", "spending", "income", "sankey", "net_worth", "compare")`. OpenAPI `ReportSetup.tab?: string`.

- [ ] **Step 1: Write the failing tests** in `ReportSetupsTest`:
  - `validateKeepsAKnownTabAndAcceptsNone`: `validate(setupWithTab("sankey"), …).tab()` is `"sankey"`; with `null`, `tab()` is `null`.
  - `validateRefusesAnUnknownTab`: `setupWithTab("nope")` → `VALIDATION_FAILED` (use `assertRefused`).
  - `reconcileKeepsAKnownTabAndDropsAnUnknownOne`: stored `"compare"` → `"compare"`; stored `"nope"` → `null`.
  
  In `ReportSetupServiceTest`:
  - `layoutNeverStoresOrReturnsATab`: `saveLayout` with `tab = "sankey"` (no period/filters/scope) succeeds, and `layout(viewer).setup().tab()` is `null`.
  - `aSavedReportKeepsItsTab`: create a saved report with `tab = "net_worth"`; reading it back gives `"net_worth"`.
- [ ] **Step 2:** Run `cd backend && ./mvnw test -Dtest='ReportSetupsTest,ReportSetupServiceTest'`. Expected: compile failure (no 5-arg constructor), then the new tests fail.
- [ ] **Step 3: Implement.** Add `String tab` as the record's last component (Javadoc: one of `TAB_KEYS` or null; a layout never has one). `validate`: null passes, else must be in `TAB_KEYS` or `refuse("Unknown tab.")`. `reconcile`: keep if in `TAB_KEYS`, else null. `defaultLayout()` and `ReportSetupService.layout`/`saveLayout` pass `null` for `tab` (a layout's tab is dropped silently, not refused, so the browser's own memory is the only one). Update the other constructor calls (14 in main + tests) with `null` where they don't care.
- [ ] **Step 4:** Run `./mvnw test -Dtest='ReportSetup*'`. Expected: PASS.
- [ ] **Step 5:** With the backend running (`./mvnw spring-boot:run -Dspring-boot.run.profiles=dev`), run `cd frontend && npm run gen:api`; `api-schema.d.ts` gains `tab?: string` on `ReportSetup`. `npx tsc -b` passes.
- [ ] **Step 6:** `./mvnw spotless:apply`, then commit:
```bash
git commit -am "feat(reports): remember the open tab in saved reports"
```

---

### Task 3: `tabs.ts`, the pure tab rules (frontend)

**Files:**
- Create: `frontend/src/features/reports/tabs.ts`, `frontend/src/features/reports/tabs.test.ts`

**Interfaces:**
- Produces:
  - `type TabKey = "cash_flow" | "spending" | "sankey" | "net_worth" | "compare"`
  - `TAB_KEYS: TabKey[]` (screen order)
  - `DEFAULT_TAB: TabKey = "cash_flow"`
  - `sectionsOf(tab: TabKey): SectionKey[]`
  - `tabOf(section: SectionKey): TabKey`
  - `parseTab(value: string | null | undefined): TabKey | null`
  - `tabForHash(hash: string): { tab: TabKey; section: SectionKey } | null` (hash as `location.hash`, e.g. `"#report-section-debt"`; uses `reportSectionId` from `@/lib/peers`)
  - `rememberedTab(): TabKey | null` and `rememberTab(tab: TabKey): void` (localStorage key `"reports-tab"`, every access in try/catch)

- [ ] **Step 1: Write the failing tests:**
  - `sectionsOfFollowsTheSpec`: `sectionsOf("cash_flow")` → `["income_spending"]`; `"sankey"` → `["cash_flow"]`; `"compare"` → `["compare","debt","assets"]`.
  - `everySectionHasExactlyOneTab`: for every `SECTION_KEYS` key, `sectionsOf(tabOf(key))` contains it.
  - `parseTabIgnoresUnknownValues`: `parseTab("sankey")` → `"sankey"`; `parseTab("nope")`, `parseTab(null)`, `parseTab("income")` → `null` (Income arrives in stage 3).
  - `tabForHashMapsEverySection`: `"#report-section-cash_flow"` → `{ tab: "sankey", section: "cash_flow" }`; `"#report-section-debt"` → `{ tab: "compare", section: "debt" }`; `"#elsewhere"` and `""` → `null`.
  - `rememberedTabFallsBackWithoutStorage`: with `localStorage.getItem`/`setItem` stubbed to throw, `rememberTab("spending")` doesn't throw and `rememberedTab()` is `null`; with storage, it round-trips; a stored unknown value reads as `null`.
- [ ] **Step 2:** `npx vitest run src/features/reports/tabs.test.ts` → FAIL (module missing).
- [ ] **Step 3:** Implement `tabs.ts` with the interfaces above.
- [ ] **Step 4:** Run again → PASS.
- [ ] **Step 5: Commit** `feat(web): map report tabs to sections and old links`

---

### Task 4: The tab in the URL and in saved reports (frontend)

**Files:**
- Modify: `frontend/src/features/reports/url-state.ts`, `saved.ts`, `layout.ts`
- Test: `url-state.test.ts`, `saved.test.ts`

**Interfaces:**
- Consumes: `TabKey`, `parseTab`, `rememberedTab`, `DEFAULT_TAB` (Task 3).
- Produces:
  - `url-state.ts`: `withTab(search: URLSearchParams, tab: TabKey | null): URLSearchParams` (null removes `tab`); `useReportTab(): readonly [TabKey | null, (tab: TabKey) => void]` (the URL's tab, and a setter that writes `?tab=` with `IN_PAGE` and calls `rememberTab`). `useReportParams`'s setter and `useReportId`'s `show` keep the current `tab`; `show` gains a 4th parameter `tab: TabKey | null` it writes.
  - `saved.ts`: `ReportState` gains `tab: TabKey | null`. `toSetup` writes `tab` (omits it when null). `fromSetup` reads it through `parseTab`. `isDirty` compares period, scope, filters, and views only (not tab, order, hidden). `savedReportPath` includes `tab` when the setup has one.
  - `layout.ts`: `sameViews(a: SectionState[], b: SectionState[]): boolean` (same keys' views equal, ignoring order and hidden).

- [ ] **Step 1: Write the failing tests:**
  - `url-state.test.ts` `setParamsKeepsTheTab`: render the hook at `/reports?tab=sankey`, call `setParams` with a new period; the search still has `tab=sankey` and the new period.
  - `url-state.test.ts` `showWritesTheSavedReportsTab`: `show("r1", params, "bars", "net_worth")` → search has `report=r1&tab=net_worth`; `show(null, params, "bars", null)` → no `tab`.
  - `saved.test.ts` `toSetupAndFromSetupKeepTheTab`: a state with `tab: "compare"` round-trips; `tab: null` writes no `tab` key.
  - `saved.test.ts` `switchingTabsIsNotAnEdit`: `isDirty({ ...state, tab: "sankey" }, toSetup({ ...state, tab: "compare" }, …))` is `false`.
  - `saved.test.ts` `orderAndHiddenNoLongerCount`: moving or hiding a section → not dirty; changing a section's view → dirty.
  - `saved.test.ts` `openingAnOldSavedReportOpensCashFlow`: `fromSetup(setupWithoutTab).tab` is `null` (the page then uses `DEFAULT_TAB`, not the remembered tab; Task 5 asserts the page).
  - `saved.test.ts` `savedReportPathIncludesTheTab`: a setup with `tab: "sankey"` → path contains `tab=sankey`.
- [ ] **Step 2:** `npx vitest run src/features/reports/url-state.test.ts src/features/reports/saved.test.ts` → FAIL.
- [ ] **Step 3:** Implement per the interfaces. Update existing callers of `show(…)` (ReportsPage's `openReport`) to pass the tab (`state.tab`, or `null` for your layout).
- [ ] **Step 4:** Run again plus `npx tsc -b` → PASS.
- [ ] **Step 5: Commit** `feat(web): keep the report tab in the url and saved reports`

---

### Task 5: Tabs on the page

**Files:**
- Create: `frontend/src/features/reports/ReportTabs.tsx` (tablist + panels)
- Modify: `ReportsPage.tsx`, `CompareSection.tsx` (scorecard links), `SectionCard.tsx` and `PeerSectionCard.tsx` (drop `dragHandle`/`menu` from `SectionFrame` and their render), `text.ts`, `frontend/src/lib/peers.ts` (`reportsSectionHref`), `frontend/src/features/reports/print-rows.ts` only if it reads hidden sections
- Delete: `SortableSections.tsx`, `HiddenSections.tsx` (and their text entries `text.layout.handle/menu/moveUp/moveDown/hide/drag/allHidden` if nothing else uses them)
- Test: `ReportsPage.test.tsx`, `frontend/src/features/home/CompareCard.test.tsx` (expected href)

**Interfaces:**
- Consumes: Task 3 and Task 4 exports.
- Produces: `ReportTabs({ tab, onChange, children }: { tab: TabKey; onChange: (tab: TabKey) => void; children: (tab: TabKey) => ReactNode })`. `CompareSection` replaces its `shown?: SectionKey[]` prop with `onGoTo: (section: SectionKey) => void`. `reportsSectionHref(key)` returns `/reports?tab=<tabOf(key)>#report-section-<key>` (import the mapping into `lib/` only if it doesn't break the feature-import rule; otherwise inline the five-entry map in `lib/peers.ts` with a comment pointing at `tabs.ts`).

Page behavior:
- Open tab = `useReportTab()`'s value ?? (open saved report's `tab` when one is open) ?? `rememberedTab()` ?? `DEFAULT_TAB`. A saved report with no tab uses `DEFAULT_TAB`, never the remembered one.
- The panel renders `sectionsOf(tab)` in order, each wrapped in the existing `id={sectionId(key)}` div, stacked with `gap-6`. Hidden flags are ignored.
- A `#report-section-<key>` hash (with or without `?tab=`) selects `tabForHash(hash).tab` once, then scrolls with `goToSection` once data has loaded (keep the existing once-per-link guard).
- Scorecard tiles: `onGoTo(key)` sets the tab to `tabOf(key)` and scrolls to the section after the panel renders.
- Tab labels in `text.tabs`: `{ cash_flow: "Cash flow", spending: "Spending", sankey: "Sankey", net_worth: "Net worth", compare: "Compare" }`, tablist label `"Reports"`. Rename card titles that now clash with tab names: `text.cashFlow.title` → `"Where your money went"`, `text.incomeSpending.title` → `"Income and spending by month"`.
- Print title adds the tab's name: `text.print.titleWith` style, e.g. "Ranked Finance report · Sankey". Only the open panel exists in the DOM, so print shows that tab only.

- [ ] **Step 1: Rewrite the layout tests in `ReportsPage.test.tsx`.** Delete `menuMovesASectionUpAndDown`, `keyboardDragMovesASection`, `hideAndShowASection`, `whenEverySectionIsHiddenTheLineAndAnEmptyStateShow`, and update tests that assert `order()` across all sections. Add:
  - `opensOnCashFlowByDefault`: `/reports` shows the tab "Cash flow" selected and the heading "Income and spending by month"; no "Where your money went" heading.
  - `arrowKeysMoveBetweenTabs`: focus "Cash flow", press → → the "Spending" tab is selected and focused and the URL has `tab=spending`; End → "Compare".
  - `tabInTheUrlOpensThatTab`: `/reports?tab=sankey` shows "Where your money went".
  - `oldSectionLinkOpensItsTab`: `/reports#report-section-debt` selects "Compare" and shows the Debt heading.
  - `scorecardTileOpensItsSectionsTab`: on Compare, clicking a tile that points to `net_worth` selects "Net worth".
  - `aSavedReportOpensOnItsTab`: opening a saved report whose setup has `tab: "sankey"` selects "Sankey"; switching to "Spending" shows no "Unsaved changes".
  - `openingAnOldSavedReportOpensCashFlow`: with `rememberTab("net_worth")` set, opening a saved report without `tab` selects "Cash flow".
  - `tabSwitchSendsNoLayoutSave`: switching tabs makes no `PUT` to the layout endpoint (assert on the fetch mock's calls).
- [ ] **Step 2:** `npx vitest run src/features/reports/ReportsPage.test.tsx` → the new tests FAIL.
- [ ] **Step 3:** Build `ReportTabs` (ARIA per Global Constraints; tabs styled as Monarch's: text buttons inline, active one `text-accent` with a 2px accent underline, inactive `text-ink/70`; scrolls sideways at phone width), wire it into `ReportsPage`, change `CompareSection`, delete `SortableSections`/`HiddenSections`, update `lib/peers.ts` and `CompareCard.test.tsx`.
- [ ] **Step 4:** `npx vitest run src/features && npx tsc -b && npm run lint` → PASS.
- [ ] **Step 5: Commit** `feat(web): show reports as tabs instead of a sortable page` (no `!`: the API is unchanged).

---

### Task 6: One header line with Filters ▾

**Files:**
- Create: `frontend/src/features/reports/FiltersButton.tsx` (button + popover)
- Modify: `ReportsPage.tsx`, `SavedReportsHeader.tsx` (accepts the tabs and right-side controls into its line), `FilterBar.tsx` (split: the pickers render inside the popover; the chips render under the header line), `PeriodPicker.tsx` (compact variant for the header), `text.ts`
- Test: `ReportsPage.test.tsx`

**Interfaces:**
- Produces: `FiltersButton({ count, children }: { count: number; children: ReactNode })`: a button labeled `text.filters.button(count)` ("Filters", or "Filters · 2"), opening a non-modal popover (Escape and outside click close it; focus returns to the button). The popover holds Household / Just me (when shown today) and the account, category, and merchant pickers. `FilterChips` (exported from `FilterBar.tsx`) renders the removable chips.

Layout: one line, left to right: title + Saved ▾, `ReportTabs`' tablist, then at the right Filters ▾, the period, Save (and "Unsaved changes" / Update / Save as new where they show today). It wraps at narrow widths: tabs get their own sideways-scrolling line under the title; the controls wrap under them. Chips sit under the line; the rank line under the chips.

- [ ] **Step 1: Write the failing tests:**
  - `filtersLiveBehindOneButton`: the account picker isn't visible until "Filters" is clicked; picking an account shows "Filters · 1" and a chip; removing the chip shows "Filters".
  - `escapeClosesFiltersAndReturnsFocus`.
- [ ] **Step 2:** Run → FAIL.
- [ ] **Step 3:** Implement.
- [ ] **Step 4:** `npx vitest run src/features && npx tsc -b && npm run format && npm run lint` → PASS. Run the app (`npm run dev`, backend in dev with `--seed-demo` data) and check at 1440 px with the accounts panel open, at 1024 px, and at phone width: one header line on desktop, tabs scroll on phone, the Sankey fits without a sideways scroll at 1024 px.
- [ ] **Step 5: Commit** `feat(web): put report filters behind one button on the header line`

---

### Task 7: Docs and the full check

**Files:**
- Modify: `docs/design.md` (the Reports bullets at "Reorder and hide sections; your layout" and "Saved reports")

- [ ] **Step 1:** Replace the reorder/hide text with: the tabs (stage 1's five; Income comes in stage 3), the header line and Filters ▾, `?tab=` and old-link mapping, saved reports remembering the tab and tab switches not being edits, the browser remembering the last tab, print showing the open tab. Link the spec. Dated Dec 24, 2026, the maintainer's choice.
- [ ] **Step 2:** Run `cd backend && ./mvnw test` and `cd frontend && npx tsc -b && npx vitest run && npm run lint`. Expected: all pass; paste the summary lines.
- [ ] **Step 3: Commit** `docs: describe the reports tabs`
