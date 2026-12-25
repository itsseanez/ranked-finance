# Peer Curves Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Every peer comparison built on percentiles draws the group's real distribution (a curve from its p1–p99 cut points, on a dollar axis) in the same box as today's line; comparisons built on an average keep the line.

**Architecture:** The API adds `cuts` (99 decimal strings) to `PeerStandingView` and `PercentileCardView`. A pure `lib/peer-curve.ts` turns cuts into an axis and a curve; `percentileStrip` uses it whenever its points carry `cuts` (every caller already spreads the standing or card into its points, so `cuts` flows through), and `Strip` gains an optional `curve`. `PeerTrack` draws the curve as inline SVG in a band of the same height the line uses.

**Tech Stack:** Java 25, Spring Boot 4, MockMvc, Testcontainers; React 19, TypeScript, Vitest, Testing Library.

**Spec:** `docs/superpowers/specs/2026-12-25-peer-curves-design.md` (approved Dec 25, 2026).

**Branch:** `feature/peer-curves`, stacked on `feature/spending-cards`.

## Global Constraints

- Additive API only: `cuts` is new on `PeerStandingView` and `PercentileCardView`; nothing removed or changed in meaning. `over40Position` stays.
- `cuts` comes from the `Cuts.p1to99()` each view is already built from: no new query.
- No averages on curves. `figureStrip` (CE averages, "Median (holders)") is untouched and keeps the line.
- Axis: from `min(p1, mine)` to p95; a dot or tick beyond the axis sits at the nearest end (kept 1–99 like today's dot). A degenerate axis (p95 ≤ from) widens to p99, then to `from + 1`.
- Zero bar: only for a run of exact-zero cut points starting at p1; its share is that run's length ÷ 100. Zero cut points elsewhere are joined like any equal cut points.
- A $0 median still shows its tick.
- 40% mark on curve rows: placed where 40 falls on the axis; left off when 40 is past the axis end.
- Same box: PeerTrack's track band is one shared height (`h-8`, 32px) in both line and curve modes; the "You $X" row above and labels row below are unchanged.
- The curve is drawn only (`aria-hidden`); `Strip.figures` (the words) don't change.
- API types come from the generated schema: run this branch's backend on a free port and `npx openapi-typescript http://localhost:<port>/v3/api-docs -o src/lib/api-schema.d.ts` (8080 may be the maintainer's older backend). Type-check with `npx tsc -b`.
- No tests for the curve's look, colours, or spacing.

## Review Focus

1. An asset almost nobody holds (cuts all 0 through p99): no NaN or Infinity anywhere; the bar draws, no hill. → Task 2 `allZeroCutsAreOnlyABar`.
2. A household far above p95 (net worth $40M): the dot sits at the right end, ticks stay in order, "You $40,000,000" stays inside the card (existing edge rule). → Task 2 `mineAboveTheAxisSitsAtTheEnd`.
3. Negative net worth below p1: the axis starts at the household's amount, the dot at the left end, $0 inside the axis. → Task 2 `mineBelowP1StartsTheAxis`.
4. Two cut points a cent apart in a dense middle: one huge density spike must not flatten the rest of the hill. → Task 2 `aTinyGapDoesNotFlattenTheHill`.
5. A response without `cuts` (older server, a group with none): today's strip, unchanged. → Task 3 `noCutsKeepsTheLine`.

---

### Task 1: Cut points in the peers API

**Files:**
- Modify: `backend/src/main/java/com/rankedfinance/peers/PeersResponse.java` (`PeerStandingView`, `PercentileCardView`: `List<String> cuts` last, Javadoc `@param`)
- Modify: `backend/src/main/java/com/rankedfinance/peers/PeerService.java` (the two `new PeerStandingView` in `lowerIsBetter`/`higherIsBetter` ~488–494, `new PercentileCardView` ~542)
- Test: `backend/src/test/java/com/rankedfinance/peers/PeerControllerTest.java`
- Modify: `frontend/src/lib/api-schema.d.ts` (generated)

**Interfaces:**
- Produces JSON `cuts: string[]` (length 99, p1 first, the same `money()` formatting as `median`) on `netWorth`, `income`, `debts.totalStanding`, `debts.ratios.debtToIncome`, `debts.ratios.paymentToIncome`, `assets.rows[].standing`.

- [ ] **Step 1: Failing tests.** In the test that asserts `$.netWorth.low` (~line 272): `$.netWorth.cuts.length()` is 99, `$.netWorth.cuts[0]` equals `netWorthCuts.get(0).toPlainString()`, `$.netWorth.cuts[98]` equals `netWorthCuts.get(98).toPlainString()`; same for `$.income.cuts`. Near line 499: `$.debts.totalStanding.cuts.length()` is 99 and `$.debts.totalStanding.cuts[9]` equals `PeerRows.cut(DEBT_CUTS, 10)`; `$.assets.rows[0].standing.cuts.length()` is 99. In `ratiosNameWhoseIncome`: `$.debts.ratios.paymentToIncome.cuts[39]` is `"40.00"`.
- [ ] **Step 2:** `cd backend && ./mvnw test -Dtest=PeerControllerTest` → FAIL (no such path / compile errors).
- [ ] **Step 3:** Add the field; build it once per `Cuts` with the existing `money()` helper.
- [ ] **Step 4:** `./mvnw test -Dtest='Peer*'` → PASS; `./mvnw spotless:apply`.
- [ ] **Step 5:** Regenerate `frontend/src/lib/api-schema.d.ts` (Global Constraints); `cd frontend && npx tsc -b` → clean.
- [ ] **Step 6: Commit** `feat(peers): send each group's percentile cut points`

---

### Task 2: The curve from real percentiles

**Files:**
- Create: `frontend/src/lib/peer-curve.ts`, `frontend/src/lib/peer-curve.test.ts`

**Interfaces:**
- Produces:
```ts
/** What PeerTrack draws for a distribution: x is 0–100 along the axis, y is 0–1 of the box. */
export type Curve = {
  /** The hill, left to right, as a polyline; empty when the group is only zeros. */
  points: [x: number, y: number][];
  /** The share of the group at exactly $0 below the hill (a run of zero cut points from p1), or null. */
  zero: { at: number; share: number } | null;
};
export type CurveAxis = { from: number; to: number; at: (value: number) => number };
/** The axis and curve for 99 cut points (p1 first) and the household's amount. Pure. */
export function peerCurve(cuts: number[], mine: number): { axis: CurveAxis; curve: Curve };
```
- `axis.at(v)` is `100 * (v - from) / (to - from)` clamped to 1–99.

Algorithm (the spec leaves smoothing to the builder within these limits): drop the leading zero run into `zero` (`share` = run length ÷ 100, `at` = `axis.at(0)`); merge equal neighbouring cut points; treat the rest as cumulative points `(cut_i, (i+1)/100)`; sample about 48 x positions across the axis, take the slope of a monotone (Fritsch–Carlson) interpolant of the cumulative points at each (never negative), smooth the samples with a 3-wide moving average, then scale y so the 95th percentile of the samples is 1 and cap at 1 (so one tiny gap can't flatten the hill).

- [ ] **Step 1: Failing tests** (fixtures are arrays of 99 numbers built in the test):
  - `skewedGroupPeaksLeft`: cuts `p => 1000 * p ** 2` (long right tail) → the highest point's x < 50, and `axis.at(cut 50) < 50`.
  - `symmetricGroupPeaksInTheMiddle`: a symmetric fixture (e.g. inverse-normal-shaped `p => 50 + 15 * z(p/100)` with a small helper) → highest point x within 40–60.
  - `zeroRunIsABar`: cuts 0 for p1–p40, then `p => (p - 40) * 100` → `zero.share` 0.4, `zero.at` 1, and every hill point's x ≥ `zero.at`.
  - `allZeroCutsAreOnlyABar`: 99 zeros, mine 0 → `points` empty, `zero.share` 0.99, every number finite.
  - `zerosInsideTheHillAreJoined`: net-worth-like cuts from -20000 up through several exact 0s to 900000 → `zero` null, no NaN/Infinity.
  - `mineAboveTheAxisSitsAtTheEnd`: mine 40,000,000 on a net worth fixture → `axis.to` equals p95 and `axis.at(mine)` is 99.
  - `mineBelowP1StartsTheAxis`: mine -50000, p1 -20000 → `axis.from` -50000, `axis.at(mine)` 1, `axis.at(0)` between 1 and 99.
  - `aTinyGapDoesNotFlattenTheHill`: a smooth fixture with p50 and p51 one cent apart → at least 10 points have y > 0.2.
  - `equalCutPointsStayFinite`: cuts with runs of equal values mid-range → every x, y finite and y in 0–1.
- [ ] **Step 2:** `cd frontend && npx vitest run src/lib/peer-curve.test.ts` → FAIL (module missing).
- [ ] **Step 3:** Implement `peerCurve` in `lib/peer-curve.ts`.
- [ ] **Step 4:** Same command → PASS.
- [ ] **Step 5: Commit** `feat(web): shape a peer curve from real percentile cut points`

---

### Task 3: Curve rows in the strip

**Files:**
- Modify: `frontend/src/lib/peer-strip.ts` (+ `peer-strip.test.ts`)
- Modify: `frontend/src/features/reports/compare-rows.ts` (`paymentsStrip`) (+ `compare-rows.test.ts`), `frontend/src/features/reports/peers-fixture.ts` (add `cuts` to the fixture's percentile cards and standings)

**Interfaces:**
- Consumes: `peerCurve`, `Curve` (Task 2); `cuts` on standings and cards (Task 1).
- Produces (`lib/peer-strip.ts`):
  - `Strip` gains `curve?: Curve` and `axis?: CurveAxis`.
  - `percentileStrip(position, points: { mine?; low?; median?; high?; cuts?: string[] | null }, format)`: with 99 `cuts` and a `mine`, returns `position = axis.at(mine)`, ticks at `axis.at(low|median|high)` (same amounts, captions, and `strong` as today), `curve`, `axis`; `figures` identical to today's. Without them, today's strip (the `position` argument used as now).
  - `markValue(strip, value: number, amount, caption): Strip`: on a curve strip, `markTick` at `axis.at(value)` unless `value > axis.to` (then the strip unchanged); on a line strip, unchanged strip.
  - `compare-rows.ts` `paymentsStrip(strip, over40Position?)`: curve strip → `markValue(strip, 40, …)`; line strip → today's `markTick` at `over40Position`.

- [ ] **Step 1: Failing tests.** `peer-strip.test.ts`:
  - `cutsMakeACurveRow`: `percentileStrip(68, { mine: "292605", low, median, high, cuts }, fmt)` with a skewed 99-cut fixture → `curve` defined, `position === axis.at(292605)`, the median tick's `at` < 50, and `figures` equals the same call without `cuts`.
  - `noCutsKeepsTheLine`: without `cuts` (and with `cuts: null`) → no `curve`, `position` 68, ticks at 10 / 50 / 90.
  - `markValuePastTheAxisIsLeftOff`: a ratio curve strip whose p95 is 30 → `markValue(s, 40, "40%", "Stretched").ticks` has the same length as `s.ticks`; with p95 60 → a tick at `axis.at(40)`.
  `compare-rows.test.ts` `paymentsCurveMarks40`: with the fixture's payments `cuts` (p95 above 40) the payments row's visual has `curve` and a tick at its `axis.at(40)`.
- [ ] **Step 2:** `npx vitest run src/lib/peer-strip.test.ts src/features/reports/compare-rows.test.ts` → FAIL.
- [ ] **Step 3:** Implement; parse `cuts` with `Number`. Existing callers need no change beyond what flows through the spread points (verify `grep -rn "percentileStrip(" src`).
- [ ] **Step 4:** `npx vitest run src && npx tsc -b && npm run lint` → PASS (update any existing assertion that pinned a percentile-spaced position on a fixture that now carries `cuts`; ledger each).
- [ ] **Step 5: Commit** `feat(web): put percentile rows on a dollar axis with their curve`

---

### Task 4: PeerTrack draws the curve in the same box

**Files:**
- Modify: `frontend/src/components/PeerTrack.tsx`
- Modify the five render sites to pass `curve={strip.curve}`: `features/reports/PeerVisuals.tsx` (`StripRow`, `TileStrip`), `features/reports/CompareGroups.tsx` (`RowVisual`), `features/home/CompareCard.tsx`, `features/ranks/PercentileCard.tsx`
- Test: `features/reports/DebtSection.test.tsx` (or the nearest existing render test per family: Compare, Home, Ranks)
- Modify: `docs/design.md` (V2 How you compare: "One strip everywhere" gains the curve rows; link the spec)

**Interfaces:**
- Consumes: `Curve` (Task 2), `Strip.curve` (Task 3).
- Produces: `PeerTrack` prop `curve?: Curve`. With it: an `<svg data-peer-curve viewBox="0 0 100 100" preserveAspectRatio="none">` in the band, the hill as a filled path (`fill` the accent track token, `stroke` the accent), the zero bar as a rect at `zero.at` with height `zero.share` scaled to the band; the dot on the baseline, tick lines from the baseline. Without it: today's line, centred in the same `h-8` band.

- [ ] **Step 1: Failing tests:** `curveRowsDrawTheCurve`: rendering How you compare's net worth row, Home's card, a Ranks `PercentileCard`, and the Debt section's total-debt tile with `cuts` present finds `[data-peer-curve]` in each; the same renders without `cuts` find none; the sr-only words are unchanged.
- [ ] **Step 2:** Run those test files → FAIL.
- [ ] **Step 3:** Implement the SVG and the shared band; pass `curve` at the five sites.
- [ ] **Step 4:** `cd frontend && npx tsc -b && npx vitest run && npm run format && npm run lint`, and `cd backend && ./mvnw test -Dtest='Peer*'` → all pass. Eye check (ledger it if sign-in blocks it): How you compare, Home, Ranks, Net worth, Income, Debt, Assets at desktop and phone, light and dark; a line row and a curve row are the same height.
- [ ] **Step 5: Commit** `feat(web): draw peer curves from real percentiles in the strip's box`
