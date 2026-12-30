# One Peer Strip Everywhere Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** `GET /api/v1/peers` sends p10, p90, and the household's own amount, and every comparison with other households, on Reports and Home, is drawn on one strip: "You $X" over the dot and the 10th · median · 90th (or the average, or a median alone) under it.

**Architecture:** Backend: `PeerRepository.Cuts` gains `low()`/`high()`; `PeerService` fills new fields on `PercentileCardView` (`mine`, `low`, `high`) and `PeerStandingView` (`low`, `high`). Frontend: regenerate the API types; a pure `lib/peer-strip.ts` builds strips (ticks + figures in words) and `PeerTrack` draws them; then the Compare tab, the Net worth / Income / Spending peer parts, the Debt and Assets sections, and Home's card switch to it, and the paired bars and the payments meter go.

**Tech Stack:** Java 25, Spring Boot 4, JUnit + MockMvc + Testcontainers; React 19, TypeScript, Vitest.

**Spec:** `docs/superpowers/specs/2026-12-24-peer-cut-points-design.md` (approved Dec 24, 2026).

**Branch:** `feature/peer-cut-points`, cut from `feature/compare-redesign`.

## Global Constraints

- Additive only: no v1 field removed or changed in meaning. New values are two-decimal strings like `median` (dollars for net worth, income, debt, assets; percent for the ratios).
- Axis points are p10, p50, p90 (index 9, 49, 89 of `p1to99`); never p1/p99.
- One strip for every comparison with other households: How you compare, the peer parts in Net worth, Income, and Spending, the Debt and Assets sections, and Home's How you compare card. No paired bars, no payments meter (the maintainer, Dec 24–25, 2026). Shares ("45% carry card debt") are words, no chart. The Debt and Assets donuts (your own split by type, not a comparison) stay. The Spending section's own category bars (not a peer comparison) stay.
- A $0 median shows ("Median $0" with its tick). (everywhere a strip draws it; `showsMedian` stays only for sentences like "typical $X").
- Visuals stay `aria-hidden`; the row's name and open detail carry the same figures in words.
- API types come from `npm run gen:api`, never hand-edited.
- UI text in `features/reports/text.ts` (strip labels may reuse `text.compare.onStrip`/`bars`).

## Review Focus

1. Net worth negative (`mine` "-12000.00", p10 negative): "You −$12,000" and a negative 10th label format with a minus, no NaN. → Task 2 `negativeAmounts`.
2. A standing with `low`/`high` absent (an older backend, or a group with cut points missing): the strip still draws with just the median and you. → Task 2 `missingPointsAreLeftOut`.
3. Ratios (percent): `low`/`high` on the ratios are percents and must format as "40%", never "$40". → Task 2 `debtIsAStrip`.
4. Spending far above the average (you $9,000 vs $3,900): the scale grows with you, so both marks stay on the strip. → Task 2 `figureStripScale` covers the formula; eye check for extremes.
5. Narrow column or Home's three-across card: labels near each other (10th $0 and median $0) can crowd; end labels align inward. Eye check only.

---

### Task 1: Backend cut points and the household's amount

**Files:**
- Modify: `backend/src/main/java/com/rankedfinance/peers/PeerRepository.java` (`Cuts.low()`, `Cuts.high()`)
- Modify: `backend/src/main/java/com/rankedfinance/peers/PeersResponse.java` (`PercentileCardView` + `mine`, `low`, `high`; `PeerStandingView` + `low`, `high`, with Javadoc `@param`s)
- Modify: `backend/src/main/java/com/rankedfinance/peers/PeerService.java` (`card(...)`, `lowerIsBetter`, `higherIsBetter`)
- Test: `PeerRepositoryTest.cutsByItem` (add asserts), `PeerControllerTest` (add asserts to the net worth/income test near line 262 and `ratiosNeedGrossIncome` near line 492)

**Interfaces:**
- Produces JSON: `netWorth.mine|low|high`, `income.mine|low|high`, `debts.totalStanding.low|high`, `debts.ratios.debtToIncome.low|high`, `debts.ratios.paymentToIncome.low|high`, `assets.rows[i].standing.low|high`.
- Record shapes: `PercentileCardView(GroupView group, int percentile, String median, String low, String high, String mine, String currency, String source, int surveyYear, Integer monthsUsed)`; `PeerStandingView(String kind, int percent, String median, String low, String high)`.

- [ ] **Step 1: Failing tests.** In `cutsByItem`: `cash.low()` = 100, `cash.high()` = 900 (`cutRows` writes base + 10·p). In `PeerControllerTest`: `$.netWorth.low` = `netWorthCuts.get(9).toPlainString()`, `$.netWorth.high` = `netWorthCuts.get(89)…`, `$.netWorth.mine` = the household's net worth with two decimals; `$.income.low/high` likewise; in `ratiosNeedGrossIncome`, `$.debts.totalStanding.low` and `.high` are the p10/p90 of `DEBT_CUTS` (use or add `PeerRows.cut(DEBT_CUTS, 10)` beside `PeerRows.median`), and `$.assets.rows[0].standing.low` is a string.
- [ ] **Step 2:** `cd backend && ./mvnw test -Dtest='PeerRepositoryTest,PeerControllerTest'` → compile error / FAIL.
- [ ] **Step 3:** Implement. `low()` is `p1to99.get(9)`, `high()` is `p1to99.get(89)`; `mine` is `money(value)` in `card(...)`; standings pass `money(cuts.low())`, `money(cuts.high())`. Fix any other constructor callers (`grep -rn "new PeerStandingView\|new PercentileCardView" backend/src`).
- [ ] **Step 4:** `./mvnw test -Dtest='Peer*'` → PASS; `./mvnw spotless:apply`.
- [ ] **Step 5: Commit** `feat(peers): send the 10th and 90th percentiles and the household's amount`

---

### Task 2: The shared strip, and the Compare tab on it

**Files:**
- Modify: `frontend/src/lib/api-schema.d.ts` (generated: run the backend from this branch on a free port, then `npx openapi-typescript http://localhost:<port>/v3/api-docs -o src/lib/api-schema.d.ts`)
- Create: `frontend/src/lib/peer-strip.ts`, `frontend/src/lib/peer-strip.test.ts`
- Modify: `frontend/src/components/PeerTrack.tsx` (optional `ticks`), `frontend/src/lib/peers-text.ts` (strip words)
- Modify: `frontend/src/features/reports/compare-rows.ts` (+ test), `peers-fixture.ts` (`mine`, `low`, `high`), `CompareGroups.tsx` (delete `Bars`), `CompareSection.test.tsx`, `text.ts` (drop `compare.bars` once unused)

**Interfaces:**
- Produces (`lib/peer-strip.ts`, pure, used by every later task; `lib` because Home can't import a feature):
```ts
export type Tick = { at: number; amount: string; caption: string; strong: boolean };
export type Strip = { position: number; youAmount?: string; ticks: Tick[]; figures: string };
/** Percentile rows: ticks at 10 / 50 / 90 for whichever of low, median, high are present; median strong. */
export function percentileStrip(position: number, points: { mine?: string; low?: string; median?: string; high?: string }, format: (raw: string) => string): Strip;
/** One group figure, no spread (CE averages, holder medians): scale = max(mine, theirs) * 1.25; ticks $0 and the figure (strong). Null when both are 0. */
export function figureStrip(mine: string, theirs: string, caption: "average" | "median" | "medianHolders", format: (raw: string) => string, extra?: Tick): Strip | null;
```
  `figures` in words: `"You $292,605; median $135,000; 10th $4,800, 90th $1,200,000"`, `"You $3,410; average $3,900"`; unknown parts left out. Captions from `peersText.strip = { low: "10th", median: "Median", high: "90th", average: "Average", medianHolders: "Median (holders)" }`.
- `PeerTrack` gains `ticks?: Tick[]` (draws a tick line for `strong` ticks and each tick's amount with its caption under the strip, end labels aligned inward) and keeps `labels.you` for "You …" over the dot; with `ticks` the `median` prop and old median label are ignored. `compare-rows`'s `Visual` becomes `{ kind: "strip" } & Strip`-shaped (bars removed); rows take `figures` from the strip.

Rules for the Compare tab's rows: percentile rows (net worth, income, assets, total debt, debt-to-income, debt payments) use `percentileStrip` at today's position (`percentile`, or `trackPosition(standing)`), money via `wholeMoney`, ratios via `formatRatio`; `mine` is the card's `mine`, the asset row's `mine`, `debts.total`, or the ratio's percent. Spending uses `figureStrip(comparedMine, comparedAverage, "average", money)`. Payments with no standing and Saved: visual null.

- [ ] **Step 1: Failing tests.** `peer-strip.test.ts`:
  - `percentileTicks`: `percentileStrip(68, { mine: "292605.00", low: "4800.00", median: "135000.00", high: "1200000.00" }, fmt)` → ticks `[{at:10, caption:"10th", strong:false}, {at:50, caption:"Median", strong:true}, {at:90, caption:"90th", strong:false}]` with `fmt` amounts; `youAmount: fmt("292605.00")`; figures `You …; median …; 10th …, 90th …`.
  - `aZeroMedianShows`: median "0.00" → a strong tick with `fmt("0.00")`.
  - `missingPointsAreLeftOut`: only `median` → one tick; figures has no "10th".
  - `negativeAmounts`: `mine` "-12000.00", `low` "-50000.00" → amounts equal `fmt` of those (no "NaN").
  - `figureStripScale`: `figureStrip("3410.00", "3900.00", "average", fmt)` → position 70, ticks `[{at:0, amount: fmt("0")}, {at:80, caption:"Average", strong:true}]`; figures `You …; average …`; both "0.00" → null; `extra` tick is appended.
  `compare-rows.test.ts`: `everyRowIsAStrip` (only `saved` null in the full fixture); `debtIsAStrip` (total debt position 39, `youAmount` `wholeMoney("12000.00")`; debt-to-income amounts "0%", "40%", "300%", `youAmount` "15%"). Remove the bar tests (`spendingBars`, `barsShareOneScale`, `barsHaveATextEquivalent`, `stripsCarryTheAmounts`, `aZeroMedianHasNoAmount`); keep verdict/tone/detail tests; update row-name assertions in `CompareSection.test.tsx` to the new figures.
- [ ] **Step 2:** `cd frontend && npx vitest run src/lib/peer-strip.test.ts src/features/reports/compare-rows.test.ts` → FAIL.
- [ ] **Step 3:** Implement `peer-strip.ts`, `PeerTrack` ticks, `compare-rows`, `CompareGroups`.
- [ ] **Step 4:** `npx vitest run src && npx tsc -b && npm run lint` → PASS.
- [ ] **Step 5: Commit** `feat(web): draw every how you compare row on one labelled strip`

---

### Task 3: Net worth, Income, and Spending peer parts

**Files:**
- Modify: `frontend/src/features/reports/NetWorthPeers.tsx`, `IncomePeers.tsx`, `SpendingPeers.tsx` (+ their tests if they assert bars), `PeerVisuals.tsx` (delete `BarRow`/`BarList` once Task 4 also stops using them; here only stop using them)

**Interfaces:**
- Consumes: `percentileStrip`, `figureStrip`, `Tick` (Task 2); `PeerTrack` `ticks`.

- [ ] **Step 1: Failing tests** (Testing Library, on text, since strips are `aria-hidden` but carry an sr-only `figures` line):
  - `NetWorthPeers.test`: `netWorthStripReadsItsNumbers`: the part's text contains the figures `You …; median …; 10th …, 90th …` for the fixture card.
  - `IncomePeers.test`: same for income.
  - `SpendingPeers.test`: `eachGroupIsAStrip`: for the groceries row (mine 900, average 800) the row's text contains `You $900; average $800` (via `formatMoney`), and no element has the old bar class (assert `container.querySelectorAll("[data-peer-bar]")` is empty if bars carried one; otherwise assert the row's figures only).
- [ ] **Step 2:** Run those three files → FAIL.
- [ ] **Step 3:** Net worth and Income: the `StatTile` keeps its big number; its `PeerTrack` takes `percentileStrip` ticks and "You …", with the figures in an sr-only line. Spending: each CE group row becomes name + `figureStrip(mine, average, "average", money)` (+ sr-only figures); a row with no average shows its amount alone, as today. Keep `SeriesKey` only if something still needs a key (a strip labels itself: remove it).
- [ ] **Step 4:** `npx vitest run src/features/reports && npx tsc -b` → PASS.
- [ ] **Step 5: Commit** `feat(web): put the net worth, income, and spending comparisons on the shared strip`

---

### Task 4: Debt and Assets sections

**Files:**
- Modify: `frontend/src/features/reports/DebtSection.tsx`, `AssetsSection.tsx` (+ tests), `PeerVisuals.tsx` (delete `BarRow`, `BarList`, `SeriesKey` if now unused)

**Interfaces:**
- Consumes: Task 2's builders; `standing.low/high` from Task 1.

Rules:
- **Debt:** the total gets `percentileStrip` (position `trackPosition(totalStanding)`, `mine` `debts.total`) under its verdict. Each debt type row: `figureStrip(row.mine, row.holderMedian, "medianHolders", money)` when `holderMedian` is present (holder medians have no spread); the holder share stays in the row's words ("45% of couples 35–44 carry one"). Debt-to-income: `percentileStrip` with `formatRatio`. Debt payments: `percentileStrip` with `formatRatio` plus a non-strong tick at the position of 40% (`{ at: <payment percentile of 40, else omitted>, amount: "40%", caption: <peersText.strip.over40 = "Over 40%">, strong: false }`) only when that position is derivable — **ruling for the implementer:** the API sends no cut point lookup for 40%, so omit the tick and keep the over-40 share in words; the meter goes. The donut stays.
- **Assets:** each row: `percentileStrip(trackPosition(standing), { mine, low, median, high }, money)`; home equity keeps "(owners)". Home ownership share stays words. The donut stays.

- [ ] **Step 1: Failing tests:** `DebtSection.test` `debtRowsAreStrips` (card row text contains `You $0; median (holders) $3,000` for the fixture; total contains `10th`), `paymentsHaveNoMeter` (no `role="meter"`/meter element; the over-40 sentence still shows); `AssetsSection.test` `assetRowsAreStrips` (cash row text contains `You $20,000; median $8,000; 10th …, 90th …`).
- [ ] **Step 2:** Run those files → FAIL.
- [ ] **Step 3:** Implement; delete `PaymentMeter` and the now-unused `PeerVisuals` exports.
- [ ] **Step 4:** `npx vitest run src/features/reports && npx tsc -b && npm run lint` → PASS (lint catches dead exports via unused imports only; grep for `BarRow|PaymentMeter` → none).
- [ ] **Step 5: Commit** `feat(web): put the debt and assets comparisons on the shared strip`

---

### Task 5: Home's How you compare card, and the docs

**Files:**
- Modify: `frontend/src/features/home/CompareCard.tsx` (+ `CompareCard.test.tsx`)
- Modify: `docs/design.md` (Home's How you compare card; Reports' peer parts, Debt, Assets; How you compare's look), link the spec

**Interfaces:**
- Consumes: `percentileStrip`, `figureStrip` from `@/lib/peer-strip`; `PeerTrack`.

- [ ] **Step 1: Failing test** `CompareCard.test` `eachLineHasAStrip`: the net worth line's text contains `median …; 10th …, 90th …`, spending's `You …; average …`, debt's `10th`.
- [ ] **Step 2:** Run it → FAIL.
- [ ] **Step 3:** Each `Line` gets a compact `PeerTrack` with the strip's ticks and "You …" (money formatting via `formatMoney` rounded to whole dollars in `lib` or a local helper; `lib` can't import `features/reports/peer-figures`). Update the docs: one strip everywhere you're compared, shares as words, donuts stay as your own split, $0 medians show.
- [ ] **Step 4:** `cd frontend && npx tsc -b && npx vitest run && npm run format && npm run lint` → all pass; paste the summary lines. Run the app and look at Compare, Net worth, Cash flow, Spending, and Home at desktop and phone width (ledger it if sign-in blocks it).
- [ ] **Step 5: Commit** `feat(web): draw home's how you compare card on the shared strip`
