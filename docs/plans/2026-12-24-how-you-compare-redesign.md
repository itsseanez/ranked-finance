# How You Compare Redesign Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Replace the How you compare tile grid with a rank hero (merged with the rank card) and grouped one-line rows in soft panels, each row a disclosure with its sentence and a link to its tab.

**Architecture:** Frontend only. A pure `compare-rows.ts` turns `PeersView` into groups of rows (visual, verdict, tone, detail), replacing `scorecardRows`. `CompareHero.tsx` takes over `RankLine.tsx` (rank, rarity, rank changes) and sits at the top of the card; the page passes the report's `rank` line into `CompareSection` and stops rendering `RankLine`. `CompareGroups.tsx` draws the panels, rows, strips (existing `PeerTrack`), and bars.

**Tech Stack:** React 19, TypeScript, Tailwind v4, TanStack Query, Vitest + Testing Library.

**Spec:** `docs/superpowers/specs/2026-12-24-how-you-compare-redesign-design.md` (approved Dec 24, 2026). Read it first.

**Branch:** `feature/compare-redesign`, cut from `feature/reports-tabs` (its PR stacks on that one).

## Global Constraints

- No API, data, or rule changes. Rows appear only when today's `scorecardRows` would show them (same conditions); a row with no figure is left out.
- Groups, in order, each shown only if it has a row: **Wealth** (Net worth, then asset items in server order), **Income & spending** (Income after tax, Compared spending, Saved last year), **Debt** (Total debt, Debt-to-income, Debt payments).
- Color never the only signal: every verdict has words. Visuals are `aria-hidden`; each row's button name reads "label, value words" (e.g. "Net worth, 68th percentile").
- Survey sources and the group stay visible without a click (spec anti-goal): the footer lists the surveys inline, no Sources toggle.
- UI text lives in `features/reports/text.ts` (`compare` and `rank` blocks). Design tokens only (accent, gain, debt, ink, line, card; accent tint for the hero; a light accent wash for panels).
- Commits: Conventional Commits, no Claude attribution lines.

## Review Focus

1. Peers fail to load or are still loading, but the report has a rank: the hero still shows "You hold Gold" and the rank changes, with the load error or loading line under it. → Task 3 `heroShowsWhilePeersFail`.
2. Canada (`usOnly`): the hero shows, then the one U.S.-only line, no groups. → Task 3 `canadaShowsTheHeroAndOneLine`.
3. Bars with a zero or a huge value (no debt: mine `0.00`; payments 1000% vs a 12% median) draw without dividing by zero and keep both bars on one scale. → Task 1 `barsShareOneScale`.
4. A row whose standing is `none` (no debt, no investments) reads "None" with words, not "1st percentile". → Task 1 `noneReadsAsNone`.
5. Opening a row by keyboard leaves focus on its button and puts the "See … →" link next in the Tab order; the link switches tabs through `onGoTo`. → Task 3 `rowOpensByKeyboardAndLinksToItsTab`.

---

### Task 1: `compare-rows.ts`, the pure row builder

**Files:**
- Create: `frontend/src/features/reports/compare-rows.ts`, `frontend/src/features/reports/compare-rows.test.ts`
- Modify: `frontend/src/features/reports/text.ts` (`compare` block: add `groups`, `verdict`, `bars`)

**Interfaces:**
- Produces:
```ts
export type CompareGroupKey = "wealth" | "income_spending" | "debt";
export type Tone = "good" | "bad" | "neutral";
export type Visual =
  | { kind: "strip"; position: number; median: boolean }
  | {
      kind: "bars";
      mine: string;          // formatted: "$3,410", "$12,000", "18%"
      theirs: string;
      theirsLabel: "average" | "median";
      mineWidth: number;     // 0–100, share of the larger of the two
      theirsWidth: number;
    };
export type CompareRow = {
  key: string;               // "netWorth", "income", "spending", "saved", "totalDebt", "debtToIncome", "payments", "asset-<item>"
  label: string;
  visual: Visual | null;
  value: string;             // the verdict's top line: "68th", "12% less", "Less than 61%", "Yes", "None"
  words: string;             // under it: "percentile", "than the average", "of the group", "like 40% of them"
  tone: Tone;
  detail: string;            // the sentence today's tile carries (plus the owners-only note for assets)
  survey: string;            // "SIPP", "CPS", "CE", "SCF"
  to: SectionKey;
};
export type CompareGroup = { key: CompareGroupKey; rows: CompareRow[] };
export function compareGroups(peers: PeersView, currency: string): CompareGroup[];
```
- Text (`text.compare`): `groups: { wealth: "Wealth", income_spending: "Income & spending", debt: "Debt" }`; `verdict: { percentile: "percentile", less: (p) => \`Less than ${p}%\`, more: (p) => \`More than ${p}%\`, none: "None", ofGroup: "of the group", like: (p) => \`like ${p}% of them\`, thanAverage: "than the average", same: "Same", share: (p) => \`${p}% of them did\` }`; `bars: { you: "You", average: "Average", median: "Median" }`. Keep `difference`, `yes`, `no`, `ofIncome`, and every sentence builder the detail uses.

Rules the tests pin (the implementer moves the conditions and sentences from `scorecardRows` in `CompareSection.tsx`, minus the rank row):
- **Percentile rows** (net worth, income): strip at the percentile, median from `showsMedian(view.median)`; value `ordinal(clamp(p, 1, 99))`, words `percentile`.
- **Asset items:** strip at `trackPosition(standing)`; value `ordinal(position)` and words `percentile`, except `kind: "none"` → value `None`, words `like(percent)`. Detail is `standingText(…, "assets", group)` plus `text.assets.owners` when `ownersOnly`.
- **Spending:** bars, mine `comparedMine` vs theirs `comparedAverage` (`formatMoney`), `theirsLabel: "average"`; value `difference(|diff|, diff < 0)` or `same`, words `thanAverage`.
- **Total debt, Debt-to-income, Debt payments:** bars mine vs the standing's `median` (`wholeMoney` for debt, `formatRatio` for ratios), `theirsLabel: "median"`; value `less(p)` / `more(p)` / `none`, words `ofGroup` (or `like(p)` for none). Debt payments uses `ratios.paymentToIncome`; with no standing or no median the visual is `null`, and with no standing the value is `formatRatio(paymentToIncomePercent)`, words `ofIncome`, tone neutral.
- **Saved last year:** visual `null`; value `yes`/`no`; words `share(p)` when `usableShare`, else "".
- **Tone** (green good, red bad, grey neutral for around the middle of the group; the maintainer's rule, Dec 24, 2026): higher-is-better rows (percentiles, assets): position ≥ 60 good, ≤ 40 bad, else neutral. Lower-is-better rows (debt and both ratios): position ≤ 40 good, ≥ 60 bad, where position is `trackPosition(standing)`. Spending: diff < 0 good, > 0 bad, 0 neutral. Saved: yes good, no bad.
- **Bar widths:** `Math.round(100 * x / max(mine, theirs))`; both 0 → visual `null`.

- [ ] **Step 1: Write the failing tests** in `compare-rows.test.ts`, reusing the `peers()` fixture shape from `CompareSection.test.tsx` (copy it into a small shared `peers-fixture.ts` test helper beside the tests, exported as `fullPeers(over?)`, and import it in both test files):
  - `groupsAndRowsInOrder`: `compareGroups(fullPeers(), "USD").map(g => [g.key, g.rows.map(r => r.key)])` equals `[["wealth", ["netWorth", "asset-cash"]], ["income_spending", ["income", "spending", "saved"]], ["debt", ["totalDebt", "debtToIncome", "payments"]]]`.
  - `emptyGroupsAreLeftOut`: with `debts: undefined`, no `debt` group; with too few months (`income`, `spending`, `saved` undefined) the `income_spending` group is gone.
  - `percentileRow`: net worth row → `visual: { kind: "strip", position: 68, median: true }`, `value: "68th"`, `words: "percentile"`, `tone: "good"`, `survey: "SIPP"`, `to: "net_worth"`.
  - `spendingBars`: spending row → bars mine `"$3,410.00"` theirs `"$3,900.00"` (whatever `formatMoney` gives), `theirsLabel: "average"`, `mineWidth: 87`, `theirsWidth: 100`, `value: "13% less"`, `tone: "good"`.
  - `debtVerdicts`: total debt (`{ kind: "less", percent: 61, median: "40000.00" }`, total `12000.00`) → value `"Less than 61%"`, words `"of the group"`, `tone: "good"`, `mineWidth: 30`; payments (`{ kind: "more", percent: 52, median: "12.0" }`, 18%) → value `"More than 52%"`, `tone: "neutral"` (position 52).
  - `barsShareOneScale`: payments 1000% vs median 12 → `mineWidth: 100`, `theirsWidth: 1`; total debt `0.00` vs median `40000.00` → `mineWidth: 0`, `theirsWidth: 100`; both 0 → `visual: null`.
  - `noneReadsAsNone`: an asset item `{ kind: "none", percent: 40 }` → `value: "None"`, `words: "like 40% of them"`, strip at position 1, `tone: "bad"`.
  - `ownersOnlyGoesInTheDetail`: a home equity item with `ownersOnly: true` → `detail` ends with `text.assets.owners`.
  - `savedVerdict`: saved `{ spentLess: true, share: "0.58" }` → `visual: null`, `value: "Yes"`, `words: "58% of them did"`, `tone: "good"`.
- [ ] **Step 2:** `cd frontend && npx vitest run src/features/reports/compare-rows.test.ts` → FAIL (module missing).
- [ ] **Step 3:** Implement `compareGroups` and the text entries.
- [ ] **Step 4:** Run again → PASS. `npx tsc -b` passes.
- [ ] **Step 5: Commit** `feat(web): group the how you compare rows with verdicts and visuals`

---

### Task 2: `CompareHero`, the rank card inside How you compare

**Files:**
- Create: `frontend/src/features/reports/CompareHero.tsx`, `frontend/src/features/reports/CompareHero.test.tsx`
- Delete: `frontend/src/features/reports/RankLine.tsx` (its parts move into the hero)
- Modify: `frontend/src/features/reports/ReportsPage.tsx` (pass `data.rank` to `CompareSection`; remove the `RankLine` render), `frontend/src/features/reports/CompareSection.tsx` (accept `rankLine?: RankLineView` and render the hero first; Task 3 rebuilds the rest), `frontend/src/features/reports/ReportsPage.test.tsx` (`theRankLineShowsOnlyOnCompare`)

**Interfaces:**
- Produces: `CompareHero({ line }: { line: RankLineView })`: a `section` with `aria-label={text.rank.label}` ("Your rank") on `bg-accent-tint`, rounded, containing what `RankLine` shows today: `RankMedal` + "You hold Gold" / "No rank yet" linking to `/ranks`, `PeerRarityLine`, and the changes list (or `text.rank.noChanges`). `CompareSection` gains `rankLine?: RankLineView`; with none it renders no hero.
- Consumes: `RankLineView` from `features/reports/api`.

- [ ] **Step 1: Write the failing tests** in `CompareHero.test.tsx` (render with a `QueryClient` seeded like `CompareSection.test.tsx`'s `renderScorecard`):
  - `heroNamesTheRankAndLinksToRanks`: `line = { held: "gold", changes: [] }` → link "You hold Gold" with `href="/ranks"`, text "No rank changes in this range.".
  - `heroWithoutARank`: `{ held: undefined, changes: [] }` → "No rank yet".
  - `heroListsRankChanges`: one earned and one dropped change → both labels from `text.rank.earned` / `text.rank.dropped` are present.
  - `heroRarityNeedsAShare`: peers with `rankShares` for gold → the rarity line shows; with `rankShares: undefined` → no rarity line, hero still shows.
  
  In `ReportsPage.test.tsx`, change `theRankLineShowsOnlyOnCompare` to also assert the "Your rank" region is inside the "How you compare" region, and that exactly one "Your rank" region exists.
- [ ] **Step 2:** `npx vitest run src/features/reports/CompareHero.test.tsx src/features/reports/ReportsPage.test.tsx` → the new tests FAIL.
- [ ] **Step 3:** Build `CompareHero`, wire `rankLine` through `CompareSection` and `ReportsPage`, delete `RankLine.tsx`.
- [ ] **Step 4:** `npx vitest run src/features/reports && npx tsc -b` → PASS.
- [ ] **Step 5: Commit** `feat(web): merge the rank card into how you compare`

---

### Task 3: Panels and rows on the card

**Files:**
- Create: `frontend/src/features/reports/CompareGroups.tsx`
- Modify: `frontend/src/features/reports/CompareSection.tsx` (render hero → groups or the U.S.-only / empty / few-months lines → footer, which keeps today's key (You / Median, shown when any row has a strip), `text.compare.when`, and the surveys with the dollar month, now inline instead of behind the Sources toggle; delete `Row`, `scorecardRows`, `RowContent`, the tile classes, and `destinations` if unused), `text.ts` (drop entries nothing uses any more: `rowsLabel` if replaced, `average`, `percentile`, `perMonth`, `sourcesToggle`, `goTo`, `ranksPage` — only those with no remaining reference)
- Test: `frontend/src/features/reports/CompareSection.test.tsx` (rewrite on the new structure)

**Interfaces:**
- Consumes: `compareGroups`, `CompareGroup`, `CompareRow`, `Visual` (Task 1); `CompareHero` (Task 2); `PeerTrack` from `@/components/PeerTrack` for strips.
- Produces: `CompareGroups({ groups, onGoTo }: { groups: CompareGroup[]; onGoTo: (section: SectionKey) => void })`. Each group is a `section` labelled by its heading (`text.compare.groups[key]`) in a panel (`rounded-xl` with a light accent wash and border). Each row is an `li` holding a `button` with `aria-expanded` and `aria-controls`, accessible name `${label}, ${value} ${words}`, laid out as label · visual · verdict (value over words, colored by tone: green `text-gain`, red `text-debt`, grey `text-ink/60`, always with its words) · chevron. Open, it shows `detail`, the survey, and a link `text.compare.seeSection(sectionTitle)` ("See Net worth →") whose click calls `onGoTo(row.to)`. Rows toggle independently. At phone width the visual wraps under the label and verdict.
- Text: `seeSection: (title: string) => \`See ${title} →\``.

- [ ] **Step 1: Rewrite the tests** in `CompareSection.test.tsx` (keep `fullPeers` from Task 1's helper; read row names from the row buttons):
  - `rowsOnlyForPresentData`: with no ratios, the row buttons' names start with, in order, "Net worth", "Cash", "Income after tax", "Compared spending", "Saved last year", "Total debt".
  - `groupsAreLabelledPanels`: regions "Wealth", "Income & spending", "Debt" exist in that order.
  - `canadaShowsTheHeroAndOneLine`: `usOnly: true` with `rankLine={{ held: "gold", changes: [] }}` → "You hold Gold" and `peersText.usOnly` show; no "Wealth" region.
  - `heroShowsWhilePeersFail`: peers query errors, `rankLine` given → "You hold Gold" and `text.compare.loadFailed` both show.
  - `rowOpensByKeyboardAndLinksToItsTab`: focus the "Net worth" row button, press Enter → `aria-expanded="true"`, focus still on the button, the detail sentence shows; Tab → focus on "See Net worth →"; Enter → `onGoTo` was called with `"net_worth"` (assert on a recorded array, not a mock call count).
  - `sourcesShowWithoutAClick`: the footer text contains "SCF" and "CE" with nothing clicked.
  - Keep `allHouseholdsNamedWithoutAboutYou`, `fewMonthsLineWhenNothingElseToCompare`, `tooFewMonthsHidesFlowRows` with their assertions moved to row buttons.
- [ ] **Step 2:** `npx vitest run src/features/reports/CompareSection.test.tsx` → the new tests FAIL.
- [ ] **Step 3:** Build `CompareGroups` and rebuild `CompareSection` around it.
- [ ] **Step 4:** `npx vitest run src/features && npx tsc -b && npm run format && npm run lint` → PASS. Run the app and look at the Compare tab at desktop and phone width against the A2 mockup (`.superpowers/brainstorm/*/content/compare-a.html`); note in the ledger if the maintainer's sign-in blocks it.
- [ ] **Step 5: Commit** `feat(web): draw how you compare as grouped rows with a rank hero`

---

### Task 4: Docs and the full check

**Files:**
- Modify: `docs/design.md` (the How you compare description under V2 "Where it shows", and the Reports "Peer comparisons" bullet)

- [ ] **Step 1:** Describe the new card: hero merged with the rank card (rank, rarity, changes in the period), groups Wealth / Income & spending / Debt in soft panels, one-line rows with strips or bars and a worded verdict, rows open to their sentence and a link to their tab, sources inline. Link the spec. Dated Dec 24, 2026, the maintainer's choice.
- [ ] **Step 2:** `cd frontend && npx tsc -b && npx vitest run && npm run lint`. Expected: all pass; paste the summary lines.
- [ ] **Step 3: Commit** `docs: describe the how you compare redesign`
