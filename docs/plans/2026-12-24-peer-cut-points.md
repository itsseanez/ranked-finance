# Peer Strips With Real Numbers Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** `GET /api/v1/peers` sends p10, p90, and the household's own amount, and every How you compare row is drawn on one strip: "You $X" over the dot and the 10th · median · 90th (or spending's average) under it.

**Architecture:** Backend: `PeerRepository.Cuts` gains `low()`/`high()`; `PeerService` fills new fields on `PercentileCardView` (`mine`, `low`, `high`) and `PeerStandingView` (`low`, `high`). Frontend: regenerate the API types, `compare-rows.ts` builds one strip visual for every row (the bars go), `PeerTrack` draws labelled ticks.

**Tech Stack:** Java 25, Spring Boot 4, JUnit + MockMvc + Testcontainers; React 19, TypeScript, Vitest.

**Spec:** `docs/superpowers/specs/2026-12-24-peer-cut-points-design.md` (approved Dec 24, 2026).

**Branch:** `feature/peer-cut-points`, cut from `feature/compare-redesign`.

## Global Constraints

- Additive only: no v1 field removed or changed in meaning. New values are two-decimal strings like `median` (dollars for net worth, income, debt, assets; percent for the ratios).
- Axis points are p10, p50, p90 (index 9, 49, 89 of `p1to99`); never p1/p99.
- One strip for every row on How you compare; no bars (the maintainer, Dec 24, 2026).
- On How you compare a $0 median shows ("Median $0" with its tick). Other peer parts (`NetWorthPeers`, `IncomePeers`, Debt, Assets) keep `showsMedian`.
- Visuals stay `aria-hidden`; the row's name and open detail carry the same figures in words.
- API types come from `npm run gen:api`, never hand-edited.
- UI text in `features/reports/text.ts` (strip labels may reuse `text.compare.onStrip`/`bars`).

## Review Focus

1. Net worth negative (`mine` "-12000.00", p10 negative): "You −$12,000" and a negative 10th label format with a minus, no NaN. → Task 2 `negativeAmountsFormat`.
2. A standing with `low`/`high` absent (an older backend, or a group with cut points missing): the strip still draws with just the median and you. → Task 2 `missingAxisPointsAreLeftOut`.
3. Ratios (percent): `low`/`high` on the ratios are percents and must format as "40%", never "$40". → Task 2 `debtIsAStrip`.
4. Spending far above the average (you $9,000 vs $3,900): the scale grows with you, so both marks stay on the strip. → Task 2 `spendingOnTheSameStrip` covers the formula; eye check for extremes.
5. Narrow column: labels near each other (10th $0 and median $0) can crowd; the end labels align inward. Eye check only.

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

### Task 2: One strip for every row, with real numbers

**Files:**
- Modify: `frontend/src/lib/api-schema.d.ts` (generated: run the backend from this branch on a free port, then `npx openapi-typescript http://localhost:<port>/v3/api-docs -o src/lib/api-schema.d.ts`)
- Modify: `frontend/src/features/reports/compare-rows.ts`, `compare-rows.test.ts`, `peers-fixture.ts` (add `mine`, `low`, `high` to the fixture's cards and standings), `CompareGroups.tsx` (delete `Bars`), `text.ts` (drop `bars` if unused, keep `bars.you`-style words under new keys)
- Modify: `frontend/src/components/PeerTrack.tsx` (optional `ticks` prop)
- Test: `CompareSection.test.tsx` name assertions follow the new figures format

**Interfaces:**
- Consumes: Task 1's fields via the generated `PercentileCardView` / `PeerStandingView`.
- Produces:
```ts
export type Tick = { at: number; amount?: string; caption: string; strong: boolean };
export type Visual = { kind: "strip"; position: number; youAmount?: string; ticks: Tick[] };
```
  The bars variant is removed. `PeerTrack` gains `ticks?: Tick[]` (structurally the same shape; `components/` can't import a feature, so declare it there and have `compare-rows` import it from `@/components/PeerTrack`): a tick line for each `strong` tick, and under the strip each tick's amount with its caption beneath. With `ticks`, the `median` prop and old median label are ignored; `labels.you` still draws "You …" over the dot.
- Text: `text.compare.axis = { low: "10th", median: "Median", high: "90th", average: "Average" }`. Figures in words: `"You $292,605; median $135,000; 10th $4,800, 90th $1,200,000"`; spending `"You $3,410; average $3,900"`; parts left out when unknown.

Rules the tests pin:
- **Percentile rows** (net worth, income, assets, total debt, debt-to-income, debt payments): position as today (`percentile`, or `trackPosition(standing)`); ticks at 10 / 50 / 90 with `low` / `median` / `high` (only those present), the median strong. Money via `wholeMoney`, ratios via `formatRatio`. A $0 median is shown. `youAmount`: net worth/income `mine`, assets the row's `mine`, total debt `debts.total`, ratios the row's percent.
- **Spending:** scale = `max(mine, average) * 1.25`; position = `round(100 * mine / scale)`; ticks `[{ at: 0, amount: "$0", caption: "" }, { at: round(100 * average / scale), amount: average, caption: "Average", strong: true }]`. Both 0 → visual null.
- **Payments with no standing:** visual null, as today. **Saved:** visual null.

- [ ] **Step 1: Failing tests** in `compare-rows.test.ts` (fixture: net worth `mine` "292605.00", `low` "4800.00", `high` "1200000.00"; cash standing `low` "0.00", `high` "95000.00"; total debt standing `low` "0.00", `high` "210000.00"; ratios `low`/`high` "0.00"/"300.00" and "0.00"/"40.0"):
  - `everyRowIsAStrip`: every row's visual is `kind: "strip"` or `null`, and only `saved` is null in the full fixture.
  - `percentileTicks`: net worth ticks equal `[{at:10, amount: wholeMoney("4800.00"), caption:"10th", strong:false}, {at:50, amount: wholeMoney("135000.00"), caption:"Median", strong:true}, {at:90, amount: wholeMoney("1200000.00"), caption:"90th", strong:false}]`, `youAmount: wholeMoney("292605.00")`; figures `You $292,605; median $135,000; 10th $4,800, 90th $1,200,000` (built with `wholeMoney`).
  - `debtIsAStrip`: total debt position 39 (`trackPosition` of less 61), `youAmount: wholeMoney("12000.00")`, median tick `wholeMoney("40000.00")`; debt-to-income ticks use `formatRatio` ("0%", "40%", "300%"), `youAmount: "15%"`.
  - `spendingOnTheSameStrip`: scale 4875 → position 70, ticks `[{at:0, amount: formatMoney("0", "USD")…}, {at:80, amount: <average>, caption:"Average", strong:true}]`; figures `You …; average …`.
  - `aZeroMedianShows`: an asset with median "0.00" → a strong tick with `wholeMoney("0.00")`.
  - `negativeAmountsFormat`: net worth `mine` "-12000.00", `low` "-50000.00" → `youAmount`/first tick amount equal `wholeMoney` of those (no "NaN").
  - `missingAxisPointsAreLeftOut`: a standing without `low`/`high` → only the median tick; figures has no "10th".
  Delete `spendingBars`, `barsShareOneScale`, `barsHaveATextEquivalent`, `debtWithoutAMedianKeepsItsAmount`'s bar expectations (keep its "You $12,000" figure), `stripsCarryTheAmounts`, `aZeroMedianHasNoAmount`; keep every verdict/tone/detail test.
- [ ] **Step 2:** `cd frontend && npx vitest run src/features/reports/compare-rows.test.ts` → FAIL.
- [ ] **Step 3:** Implement in `compare-rows.ts`, `PeerTrack` ticks, and `CompareGroups`'s `RowVisual` (strip only).
- [ ] **Step 4:** `npx vitest run src/features && npx tsc -b && npm run format && npm run lint` → PASS. Update `docs/design.md`'s "How you compare's look" bullet (one strip for every row, 10th · median · 90th, "You $X", spending's average tick, $0 median shows) and link the spec.
- [ ] **Step 5: Commit** `feat(web): draw every how you compare row on one labelled strip`
