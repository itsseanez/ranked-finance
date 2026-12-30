# Spending Cards Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** The Spending tab becomes four labelled cards (Where it went, Top merchants with its own remembered Bars | Donut | Table switch and a new donut, Spending pace, Compared with households like yours); the debt payments strip gets its 40% mark back; the Ranks page's "Where you stand" cards use the shared peer strip.

**Architecture:** Backend: two additive fields, `RatiosView.over40Position` (peers) and `SectionSetup.cardViews` (report setups, jsonb, no migration). Frontend: `markTick` in `lib/peer-strip.ts` for the 40% tick; a pure `merchantSlices` beside `donutSlices`; a small `ViewCard` (h3 card with an optional view switch) that Spending's cards use; the merchants view mirrors the Spending view's path through the URL, layout, and saved reports.

**Tech Stack:** Java 25, Spring Boot 4, JUnit, MockMvc, Testcontainers; React 19, TypeScript, Vitest, Testing Library.

**Spec:** `docs/superpowers/specs/2026-12-25-spending-cards-design.md` (approved Dec 25, 2026).

**Branch:** `feature/spending-cards`, stacked on `feature/peer-cut-points`.

## Global Constraints

- Additive API only: no v1 field removed or changed in meaning (`/api/v1/peers`, `/api/v1/report-setups` layouts and saved reports).
- `cardViews` is accepted only on the `spending` section, one key `merchants`, values `bars | donut | table`; unknown keys or values are refused on save and dropped on read. Missing means `bars`. No Flyway migration (jsonb).
- Merchants view precedence: `?merchantsView=` in the URL, then the open saved report's, then your layout's, else `bars`. `bars` is left out of the URL, like `spendingView`.
- The merchants donut is out of all spending: top merchants with a positive net amount plus a grey "Everything else" slice (total spending − those merchants, when positive); net-refund merchants are left out and counted in a "left out" line; "Everything else" doesn't drill.
- 40% tick: amount "40%", caption "Stretched", not strong; within 10 of another tick it draws its line only (no label); clamped to 1–99 like the dot.
- Cards are border-only (`card` style), no purple tint; each card's `h3` labels it (`aria-labelledby`). UI text in `features/reports/text.ts`; strip text in `lib/peers-text.ts`.
- API types come from the generated schema: run this branch's backend on a free port and `npx openapi-typescript http://localhost:<port>/v3/api-docs -o src/lib/api-schema.d.ts` (port 8080 may be the maintainer's older backend).
- Type-check with `npx tsc -b`. No tests for spacing or styling.

## Review Focus

1. A saved report or layout stored before this change (no `cardViews`) opens with merchants on Bars, and saving it again round-trips cleanly. → Task 2 `missingCardViewsReadAsBars`.
2. The 40% position at an end (40% above the group's 99th, or below its 1st): the tick stays on the strip and labels don't overlap. → Task 3 `over40AtTheEnd`.
3. Every top merchant is a net refund, or there are no merchants: the donut shows the empty line, never a lone "Everything else" at 100% pretending to be a breakdown. → Task 4 `noPositiveMerchantsIsEmpty`.
4. Opening a saved report puts its merchants view in the URL, and "Unsaved changes" appears when only the merchants view changed. → Task 6 `merchantsViewCountsAsAChange`.
5. Print: with merchants on Donut, the merchants table still prints after it (as every chart prints its table). → Task 5, eye check (print preview).

---

### Task 1: The 40% position in the peers API

**Files:**
- Modify: `backend/src/main/java/com/rankedfinance/peers/PeersResponse.java` (`RatiosView` + `Integer over40Position`, Javadoc `@param`)
- Modify: `backend/src/main/java/com/rankedfinance/peers/PeerService.java` (the ratios builder near line 385)
- Test: `backend/src/test/java/com/rankedfinance/peers/PeerControllerTest.java` (`ratiosNameWhoseIncome`, `ratiosNeedGrossIncome`)

**Interfaces:**
- Produces JSON `debts.ratios.over40Position`: int 0–99, `PeerPercentiles.standing(paymentToIncomeCuts.p1to99(), new BigDecimal("40"))`; null when there's no payments standing.

- [ ] **Step 1: Failing tests.** In `ratiosNameWhoseIncome` (PTI_CUTS is `p -> p`): `.andExpect(jsonPath("$.debts.ratios.over40Position").value(PeerPercentiles.standing(PeerRows.all(PTI_CUTS), new BigDecimal("40"))))` (40). In `ratiosNeedGrossIncome` (no payments): `$.debts.ratios.over40Position` is null.
- [ ] **Step 2:** `cd backend && ./mvnw test -Dtest=PeerControllerTest` → FAIL (no such path / compile error after the record changes).
- [ ] **Step 3:** Add the field after `over40Share`; compute it from the same `peers.cuts(PeerGroups.PAYMENT_TO_INCOME, group)` the payments standing reads (one lookup, not two).
- [ ] **Step 4:** `./mvnw test -Dtest='Peer*'` → PASS; `./mvnw spotless:apply`.
- [ ] **Step 5: Commit** `feat(peers): send where 40% of income falls among the group's debt payments`

---

### Task 2: Remember a card's view in report setups

**Files:**
- Modify: `backend/src/main/java/com/rankedfinance/reports/ReportSetup.java` (`SectionSetup(String key, boolean hidden, String view, Map<String, String> cardViews)`)
- Modify: `backend/src/main/java/com/rankedfinance/reports/ReportSetups.java` (`validate`, `reconcile`, `defaultLayout`)
- Test: `ReportSetupsTest.java`, `ReportSetupRepositoryTest.java` (fix the 3-arg constructor calls: pass `null`)

**Interfaces:**
- Produces JSON on each section: optional `cardViews` object, e.g. `{"key":"spending","hidden":false,"view":"donut","cardViews":{"merchants":"table"}}`; null/absent when none.

- [ ] **Step 1: Failing tests** in `ReportSetupsTest`:
  - `acceptsMerchantsCardView`: `validate` keeps `cardViews` `{merchants: "donut"}` on `spending`.
  - `refusesCardViewsElsewhere`: `cardViews` on `cash_flow` → refused ("That view isn't available for this section.").
  - `refusesUnknownCardViewKeyOrValue`: `{pace: "bars"}` and `{merchants: "pie"}` on `spending` → refused.
  - `reconcileDropsUnknownCardViews`: a stored `spending` section with `{merchants: "pie", other: "x"}` reads back with `cardViews` null (or empty: pick one and assert it).
  - `missingCardViewsReadAsBars`: a stored section with `cardViews` null reconciles with `cardViews` null (the client defaults to bars).
  In `ReportSetupRepositoryTest`: `cardViewsRoundTrip`: save a layout whose spending section has `{merchants: "table"}`, load it, assert equal.
- [ ] **Step 2:** `./mvnw test -Dtest='ReportSetup*'` → FAIL.
- [ ] **Step 3:** Implement. Allowed card views: `Map.of("spending", Map.of("merchants", SPENDING_VIEWS))`. `validate` refuses a non-empty `cardViews` that isn't allowed; `reconcile` keeps only allowed entries (null when none remain). Update `defaultLayout` and every other constructor call (`grep -rn "new SectionSetup" backend/src`).
- [ ] **Step 4:** `./mvnw test -Dtest='Report*'` → PASS; `./mvnw spotless:apply`.
- [ ] **Step 5: Commit** `feat(reports): remember a card's view inside a report section`

---

### Task 3: The 40% tick on the payments strips

**Files:**
- Modify: `frontend/src/lib/api-schema.d.ts` (generated, after Tasks 1–2)
- Modify: `frontend/src/lib/peer-strip.ts` (+ test), `frontend/src/lib/peers-text.ts`, `frontend/src/components/PeerTrack.tsx`
- Modify: `frontend/src/features/reports/compare-rows.ts` (payments row), `DebtSection.tsx` (payments tile), `peers-fixture.ts` (`over40Position: 93`), `compare-rows.test.ts`, `DebtSection.test.tsx`

**Interfaces:**
- Produces (`lib/peer-strip.ts`):
```ts
/** Adds a light tick at `at` (clamped 1–99). Within 10 of an existing tick it keeps only its line: amount and caption become "". */
export function markTick(strip: Strip, at: number, amount: string, caption: string): Strip;
```
- `peersText.strip.over40 = { amount: "40%", caption: "Stretched" }`.
- `PeerTrack` draws a tick's label only when its `amount` is non-empty.

- [ ] **Step 1: Failing tests.** `peer-strip.test.ts`:
  - `markTickAddsALabelledTick`: on `percentileStrip(50, { median: "12.0" }, fmt)`, `markTick(s, 70, "40%", "Stretched").ticks.at(-1)` equals `{ at: 70, amount: "40%", caption: "Stretched", strong: false }`; `figures` unchanged.
  - `over40AtTheEnd`: at 99 with a 90th tick present → `{ at: 99, amount: "", caption: "" }` (crowded); at 150 → `at` 99; at -5 → `at` 1.
  `compare-rows.test.ts` `paymentsStripMarks40`: the payments row's visual has a tick `{ at: 93, caption: "" }` (93 is within 10 of the 90th tick) and with `over40Position: 70` a tick `{ at: 70, amount: "40%", caption: "Stretched" }`; with `over40Position` absent, no extra tick. `DebtSection.test.tsx` `paymentsTileMarks40`: with `over40Position: 70` the page text contains "Stretched".
- [ ] **Step 2:** `cd frontend && npx vitest run src/lib/peer-strip.test.ts src/features/reports/compare-rows.test.ts src/features/reports/DebtSection.test.tsx` → FAIL.
- [ ] **Step 3:** Implement `markTick`; apply it to the payments strip in `ratioRow` (only for `payments`) and in DebtSection's payments `TileStrip` when `ratios.over40Position != null`.
- [ ] **Step 4:** `npx vitest run src && npx tsc -b && npm run lint` → PASS.
- [ ] **Step 5: Commit** `feat(web): mark 40% of income on the debt payments strip`

---

### Task 4: Merchants donut slices

**Files:**
- Modify: `frontend/src/features/reports/spending-chart.ts` (+ `spending-chart.test.ts`)

**Interfaces:**
- Produces:
```ts
export type MerchantSlice = { key: string | null; name: string; amount: string; cents: number; share: number };
/** Top merchants with a positive net amount, then "Everything else" (key null, name ""): total spending (positive groups' cents) minus those merchants, when positive. Empty slices when no merchant is positive. */
export function merchantSlices(merchants: Merchant[], groups: Group[]): { slices: MerchantSlice[]; leftOut: number };
```
  `Merchant` is the report's top-merchant row (`merchantKey`, `merchant`, `spending`, `count`); `share` is of total spending; `amount` is a two-decimal string; `name` falls back to `merchantKey`.

- [ ] **Step 1: Failing tests:**
  - `merchantsThenEverythingElse`: groups totalling 1000.00, merchants Costco 300.00 and Shell 100.00 → slices `[Costco 30000 cents share 0.3, Shell 0.1, { key: null, cents: 60000, share: 0.6 }]`.
  - `netRefundMerchantsAreLeftOut`: a merchant at -20.00 → not a slice, `leftOut` 1.
  - `noPositiveMerchantsIsEmpty`: all merchants ≤ 0, or none → `slices` `[]`.
  - `noEverythingElseWhenMerchantsCoverIt`: merchants summing to the total → no null slice.
- [ ] **Step 2:** `npx vitest run src/features/reports/spending-chart.test.ts` → FAIL.
- [ ] **Step 3:** Implement with the file's `cents` helper.
- [ ] **Step 4:** Same command → PASS.
- [ ] **Step 5: Commit** `feat(web): build the top merchants donut out of all spending`

---

### Task 5: Spending as four cards, with the merchants donut

**Files:**
- Create: `frontend/src/features/reports/ViewCard.tsx`
- Modify: `frontend/src/features/reports/SpendingSection.tsx`, `SpendingPeers.tsx` (only if its heading must move into the card), `text.ts`, `SpendingSection.test.tsx`

**Interfaces:**
- Consumes: `merchantSlices` (Task 4).
- Produces:
```tsx
/** A card with an h3 that labels it and an optional Bars/Donut/Table-style switch; the table view also prints after a chart view, as SectionCard does. */
export function ViewCard(props: { title: string; views?: SectionView[]; view?: string; onViewChange?: (view: string) => void; children?: ReactNode }): JSX.Element;
```
- `SectionFrame` gains `cardViews?: Record<string, string>` and `onCardViewChange?: (card: string, view: string) => void`. `SpendingSection` reads the merchants view from `frame.cardViews?.merchants` (else `bars`) and reports changes through `onCardViewChange("merchants", view)`; with no frame it holds the view in local state (Task 6 wires the page).
- Text: `text.spending.cards = { whereItWent: "Where it went", merchants: "Top merchants", pace: "Spending pace", compared: "Compared with households like yours" }`, `text.spending.everythingElse = "Everything else"`, `text.spending.merchantsDonutLabel`.

Layout: an outer `<section data-section="spending" aria-labelledby>` with the h2 "Spending" and Export CSV link (no card chrome), then the four `ViewCard`s in order. Where it went: the section's view (Bars | Donut | Table) as today. Top merchants: Bars (existing `MerchantBars`), Donut (new `MerchantDonut`, same look and drill behaviour as `Donut`, "Everything else" grey `#D4D4D4`, colours from a 10-colour palette in `chart-style.ts`), Table (existing `MerchantsTable`). Pace: chart, then `TableToggle` with the pace table. Compared: `SpendingPeers` inside the card (its own heading becomes the card's).

- [ ] **Step 1: Failing tests** in `SpendingSection.test.tsx`:
  - `fourLabelledCards`: regions named "Where it went", "Top merchants", "Spending pace", "Compared with households like yours" (the last when peers data is present).
  - `merchantsSwitchShowsTheDonut`: choosing Donut in the Top merchants switch shows a list labelled `merchantsDonutLabel` containing "Everything else"; Where it went's view is unchanged.
- [ ] **Step 2:** `npx vitest run src/features/reports/SpendingSection.test.tsx` → FAIL.
- [ ] **Step 3:** Implement `ViewCard`, `MerchantDonut`, the restructure.
- [ ] **Step 4:** `npx vitest run src && npx tsc -b && npm run lint` → PASS.
- [ ] **Step 5: Commit** `feat(web): split spending into cards and give top merchants a donut`

---

### Task 6: Remember the merchants view

**Files:**
- Modify: `frontend/src/features/reports/url-state.ts` (+ test), `layout.ts` (+ test), `saved.ts` (+ test), `ReportsPage.tsx`, `useOpenReport.ts` if it compares views

**Interfaces:**
- Consumes: `cardViews` (Task 2, generated types), `SectionFrame.cardViews` / `onCardViewChange` (Task 5).
- Produces (`url-state.ts`): `parseMerchantsView(search): SpendingView`, `hasMerchantsView(search): boolean`, `withMerchantsView(search, view): URLSearchParams` (key `merchantsView`, `bars` left out). `SectionState` gains `cardViews?: Record<string, string>`; `layout.ts` gains `setCardView(sections, key, card, view)`; `sameViews` also compares `cardViews` (missing = `bars`). `saved.ts` `toSetup`/`fromSetup` carry `cardViews`.

Mirror the Spending view everywhere `ReportsPage.tsx` handles it (`viewOf`, `asSpendingView`, `spendingViewOf`, `openReport`/`showReport`, `changeView`): the URL's merchants view beats the layout's or saved report's; opening a saved report writes its merchants view to the URL; changing it saves the layout (or marks the saved report changed).

- [ ] **Step 1: Failing tests:**
  - `url-state.test.tsx` `merchantsViewInTheUrl`: parse/has/with round-trip; `bars` and unknown values leave the key out / read as bars.
  - `layout.test.ts` `merchantsViewCountsAsAChange`: `sameViews` is false when only `cardViews.merchants` differs, true for `undefined` vs `{ merchants: "bars" }`.
  - `saved.test.ts` `cardViewsRoundTrip`: `fromSetup(toSetup(state))` keeps `{ merchants: "donut" }`.
  - `ReportsPage.test.tsx` `urlMerchantsViewBeatsTheLayout`: layout says `table`, URL says `donut` → the merchants switch shows Donut.
- [ ] **Step 2:** Run those four files → FAIL.
- [ ] **Step 3:** Implement.
- [ ] **Step 4:** `npx vitest run src && npx tsc -b && npm run lint` → PASS.
- [ ] **Step 5: Commit** `feat(web): remember the top merchants view in the url, layout, and saved reports`

---

### Task 7: Ranks cards on the strip, and the docs

**Files:**
- Modify: `frontend/src/features/ranks/PercentileCard.tsx` (+ its test, or `RanksPage.test.tsx` if that's where cards are asserted)
- Modify: `docs/design.md` (Reports: Spending cards and the merchants donut and view; V2 How you compare: the 40% tick; Ranks: Where you stand uses the shared strip), link the spec

**Interfaces:**
- Consumes: `percentileStrip`, `PeerTrack` `ticks`, `peersText.strip.you`.

- [ ] **Step 1: Failing test** `whereYouStandHasTheStrip`: rendering a card with `mine: "292605.00"`, `low: "4800.00"`, `median: "135000.00"`, `high: "1200000.00"` puts "You $292,605; median $135,000; 10th $4,800, 90th $1,200,000" in its text (sr-only).
- [ ] **Step 2:** Run it → FAIL.
- [ ] **Step 3:** Replace the median-only track with the strip (whole dollars via a local formatter; `features/ranks` can't import `features/reports`); keep the sentences. Update `docs/design.md`.
- [ ] **Step 4:** `cd frontend && npx tsc -b && npx vitest run && npm run format && npm run lint` and `cd backend && ./mvnw test -Dtest='Peer*,Report*'` → all pass; paste the summary lines. Eye check (ledger it if sign-in blocks it): Spending tab at desktop and phone width, the merchants donut, print preview of Spending with merchants on Donut, Ranks cards, the payments strip's 40% tick.
- [ ] **Step 5: Commit** `feat(web): draw the ranks page's where you stand cards on the shared strip`
