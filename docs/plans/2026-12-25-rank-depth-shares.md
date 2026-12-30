# Rank Depth Shares Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Every rank share is floored (at least 5 survey households) and widened along the group chain when thin, and the Ranks banner says how many hold the household's rank with at least its own months or years saved.

**Architecture:** The SCF pipeline adds an all-five-implicates household count to rank-share rows and writes new `rank_depth` rows (share at or above each whole month or year step). A new migration lets `peer_benchmarks` hold them. The backend picks, per rank, the first group in the chain that meets the floor (a pure class) and sends per-share groups and depth steps, additively. The frontend reads the household's whole months or years and picks the step.

**Tech Stack:** Python 3 (pandas, uv, pytest, ruff); Java 25, Spring Boot 4, JdbcClient, Flyway, Testcontainers; React 19, TypeScript, Vitest.

**Spec:** `docs/superpowers/specs/2026-12-25-rank-depth-shares-design.md` (approved Dec 25, 2026).

**Branch:** `feature/peer-curves` (continue on it; nothing pushed).

## Global Constraints

- Floor: a figure shows only when at least **5** survey households support it; one constant per side (`MIN_HOUSEHOLDS = 5` in `tools/peer-data/peerdata/groups.py` and `PeerFloor.MIN_HOUSEHOLDS` in the backend).
- A household counts only when it qualifies in **all five implicates**.
- Depth steps: Gold months **3 to 36**; Diamond years **1 to 100**, Master **3 to 100**, Grandmaster **10 to 100**, Legend **25 to 100** (each from the rank's own multiple in `ranks.json`, never hard-coded beyond the 36 and 100 caps).
- "Holds the rank" is the stacked flag from `scf.rank_flags`; months saved is `liq / (gold_spending / 12)`; years saved is `counted / fi_spending` (the same inputs the flags use).
- Additive API only (v1); a migration is a **new** file `V49__rank_depth.sql`, never an edit to V44 or V48.
- Rows with a null household count (legacy test fixtures) count as supported.
- Copy has no semicolons; figures are highlighted through `Figures`.

## Review Focus

1. A household above the top step (120 years, 40 months): uses the top step ("100 years or more"). → Task 6 `aboveTheTopStepUsesTheTop`.
2. Own step unsupported but lower steps supported: "Fewer than 1 in N", N from the highest supported step. → Task 6 `pastTheFloorSaysFewerThan`.
3. No group in the chain supports a rank: the rank is left out of shares (no "1 in 323" from one household). → Task 4 `aRankSupportedNowhereIsLeftOut`.
4. A household holding a rank in its grace period below its own bar (saved number under the lowest step): uses the lowest step. → Task 6 `belowTheLowestStepUsesTheLowest`.
5. A stacked failure (huge savings but a 24% card): never counts toward Legend's steps. → Task 1 `depthIsStacked`.

---

### Task 1: Household counts and depth rows in the pipeline

**Files:**
- Modify: `tools/peer-data/peerdata/scf.py` (`ShareRow` gains `households: int`; `share_rows` fills it; new `months_saved`, `years_saved`, `DepthRow`, `depth_rows`)
- Modify: `tools/peer-data/peerdata/groups.py` (`MIN_HOUSEHOLDS = 5`)
- Test: `tools/peer-data/tests/test_scf.py`

**Interfaces:**
- Produces:
  - `def months_saved(df: pd.DataFrame) -> pd.Series` and `def years_saved(df: pd.DataFrame, rules: RankThresholds) -> pd.Series` (years uses the same `counted` as `rank_flags`; 0 where spending is 0).
  - `ShareRow.households: int`: distinct households whose stacked flag is true in all five implicates.
  - `@dataclass(frozen=True, kw_only=True) class DepthRow: survey_year: int; age_band: str; household_type: str; rank: str; value: int; share: float; households: int; sample_size: int` (source "SCF", unit "household" like `ShareRow`).
  - `def depth_rows(df, rules, survey_year, *, min_sample=groups.MIN_SHARE_SAMPLE) -> list[DepthRow]`: for each group meeting `min_sample`, each savings rank, each step: share = implicate-averaged weighted share of (stacked flag & measure ≥ step); households = distinct households meeting it in all five implicates. Gold uses months, the rest years.

- [ ] **Step 1: Failing tests** in `test_scf.py`: `test_share_rows_count_households_in_all_five_implicates` (a household holding a rank in 4 of 5 implicates isn't counted); `test_months_and_years_saved_use_the_flags_inputs`; `test_depth_rows_steps` (Gold 3..36, Legend 25..100 from `rules`); `depthIsStacked` → `test_depth_is_stacked` (savings of 200 years with a card over 8% adds nothing to Legend's steps); `test_depth_shares_fall_as_steps_rise`; `test_depth_skips_small_groups`.
- [ ] **Step 2:** `cd tools/peer-data && uv run pytest -q tests/test_scf.py` → FAIL (names undefined).
- [ ] **Step 3:** Implement in `scf.py` and add `MIN_HOUSEHOLDS` to `groups.py`.
- [ ] **Step 4:** `uv run pytest -q && uv run ruff check peerdata tests && uv run ruff format --check peerdata tests` → PASS.
- [ ] **Step 5: Commit** `feat(peers): count households and measure depth in the rank shares pipeline`

---

### Task 2: Write depth rows and household counts to SQL

**Files:**
- Modify: `tools/peer-data/peerdata/output.py` (`write_sql` takes `depth_rows: Iterable[DepthRow]`; share and depth tuples write `households`; `_METRIC_ORDER` adds `"rank_depth": 0.5`; the insert column list gains `households`)
- Modify: `tools/peer-data/peerdata/__main__.py` (`build` calls `scf.depth_rows` and passes them)
- Modify: `tools/peer-data/METHODS.md` (the floor of 5, all five implicates, the steps)
- Test: `tools/peer-data/tests/test_output.py`

**Interfaces:**
- Consumes: `DepthRow`, `ShareRow.households` (Task 1).
- Produces: `rank_depth` rows `('SCF', year, null, 'household', band, type, 'rank_depth', null, <rank>, <value>, <share>, <sample_size>, null item, <households>)`, and rank-share rows with their `households`.

- [ ] **Step 1: Failing test** `test_depth_rows_and_household_counts_are_written`: the SQL contains a `'rank_depth'` tuple with the step as `value` and the count, and share tuples carry their count.
- [ ] **Step 2:** `uv run pytest -q tests/test_output.py` → FAIL.
- [ ] **Step 3:** Implement; `uv run python -m peerdata build --fixtures` writes without error.
- [ ] **Step 4:** `uv run pytest -q` and ruff → PASS.
- [ ] **Step 5: Commit** `feat(peers): write rank depth rows and household counts`

---

### Task 3: Store depth rows (migration and repository)

**Files:**
- Create: `backend/src/main/resources/db/migration/V49__rank_depth.sql`
- Modify: `backend/src/main/java/com/rankedfinance/peers/PeerRepository.java`
- Test: `backend/src/test/java/com/rankedfinance/peers/PeerRepositoryTest.java`

**Interfaces:**
- Produces:
  - Migration: `households int check (households >= 0)` (nullable); metric check adds `'rank_depth'`; row kind adds `(metric = 'rank_depth' and rank is not null and value is not null and share is not null and households is not null and percentile is null and item is null)`; the unique index (if one keys rows) includes `value` for `rank_depth`.
  - `record RankShare(BigDecimal share, Integer households)`; `Map<Rank, RankShare> shares(PeerGroup g)` (replaces the `BigDecimal` map; callers updated).
  - `record DepthStep(int value, BigDecimal share, int households)`; `List<DepthStep> depth(PeerGroup g, Rank rank)` ordered by `value`.

- [ ] **Step 1: Failing `@JdbcTest`s** `sharesCarryTheirHouseholdCount` and `depthStepsComeBackInOrder` (insert rows through the existing test builder, extended for `households` and `rank_depth`).
- [ ] **Step 2:** `cd backend && ./mvnw test -Dtest=PeerRepositoryTest` → FAIL.
- [ ] **Step 3:** Write the migration and the two queries (parameterized, scoped like `shares`).
- [ ] **Step 4:** `./mvnw test -Dtest='Peer*'` → PASS; `./mvnw spotless:apply`.
- [ ] **Step 5: Commit** `feat(peers): store rank depth rows and household counts`

---

### Task 4: Floor and widen each rank's share and depth (API)

**Files:**
- Create: `backend/src/main/java/com/rankedfinance/peers/PeerFloor.java` (pure)
- Modify: `PeerService.java` (`rankShares`), `PeersResponse.java`
- Test: `backend/src/test/java/com/rankedfinance/peers/PeerFloorTest.java`, `PeerControllerTest.java`
- Modify: `frontend/src/lib/api-schema.d.ts` (generated; run the backend on a free port and `npx openapi-typescript http://localhost:<port>/v3/api-docs -o src/lib/api-schema.d.ts`)

**Interfaces:**
- Consumes: `RankShare`, `DepthStep`, `PeerGroups.chain(requested, PeerGroups.RANK_SHARE)` (Task 3).
- Produces:
  - `final class PeerFloor { static final int MIN_HOUSEHOLDS = 5; static boolean supported(Integer households); static <T> Optional<Picked<T>> firstSupported(List<PeerGroup> chain, Function<PeerGroup, Optional<T>> supportedIn); record Picked<T>(PeerGroup group, T value, boolean fellBack) }` (null households → supported).
  - `RankShareView(String rank, String share, GroupView group, Integer households)`: `group` only when it differs from the view's group.
  - `record DepthStepView(int value, String share)`; `record RankDepthView(String rank, GroupView group, List<DepthStepView> steps)`; `RankSharesView` gains `List<RankDepthView> depth` (only supported steps; a rank with none is left out; null when no rank has any).

- [ ] **Step 1: Failing tests:** `PeerFloorTest`: `theFirstSupportedGroupWins`, `aNullCountIsSupported`, `aRankSupportedNowhereIsLeftOut` (empty). `PeerControllerTest`: a thin group (rank-share rows with `households` 1) falls back to a wider group's share with `group` and `fellBack` in the JSON; depth steps come back with their group, only supported steps.
- [ ] **Step 2:** `./mvnw test -Dtest='PeerFloorTest,PeerControllerTest'` → FAIL.
- [ ] **Step 3:** Implement `PeerFloor` and the per-rank pick in `PeerService.rankShares`; keep the view's `group` as today (the first group in the chain with any shares).
- [ ] **Step 4:** `./mvnw test -Dtest='Peer*'` → PASS; regenerate the API schema; `cd frontend && npx tsc -b` → clean.
- [ ] **Step 5: Commit** `feat(peers): floor and widen rank shares and send depth steps`

---

### Task 5: Rebuild the peer benchmarks

**Files:**
- Modify (generated): `backend/src/main/resources/db/migration/R__peer_benchmarks.sql`, `tools/peer-data/output/summary.md`

- [ ] **Step 1:** CE file in place: `ls tools/peer-data/raw/ce/intrvw25/fmli*.csv`; if missing, `unzip -o ~/Downloads/intrvw25.zip -d tools/peer-data/raw/ce` (ask the maintainer if the zip isn't there).
- [ ] **Step 2:** `cd tools/peer-data && uv run python -m peerdata build` → "Wrote … rows".
- [ ] **Step 3:** `git diff --stat` shows only `rank_share` rows changed (households added) and new `rank_depth` rows; `cd backend && ./mvnw test -Dtest='Peer*'` → PASS.
- [ ] **Step 4: Commit** `build(db): rebuild peer benchmarks with household counts and rank depth`

---

### Task 6: The banner's depth figure and per-share groups (frontend)

**Files:**
- Modify: `frontend/src/lib/rank-text.ts` (`savedAmount`), `frontend/src/lib/peers.ts` (`rankShareFor`, `depthFor`), `frontend/src/lib/peers-text.ts` (`rarityDepth`)
- Modify: `frontend/src/features/ranks/RarityHero.tsx`, `frontend/src/features/ranks/Ladder.tsx`, `frontend/src/components/PeerRarityLine.tsx`
- Modify: `docs/design.md` (rank shares: the floor, widening, and the banner's depth sentence; link the spec)
- Test: `frontend/src/lib/peers.test.ts`, `frontend/src/lib/rank-text.test.ts`, `frontend/src/features/ranks/RarityHero.test.tsx`, `frontend/src/features/ranks/Ladder.test.tsx`

**Interfaces:**
- Consumes: `RankShareView.group`, `RankSharesView.depth` (Task 4, generated types).
- Produces:
  - `savedAmount(rank: RankView): { value: number; unit: "months" | "years" } | null` (the whole number `savedLine` shows; `savedLine` uses it).
  - `rankShareFor(peers, rank): { share: string; group: GroupView } | undefined` (the share's own group, else the view's; replaces `shareFor` at the three call sites).
  - `depthFor(peers, rank, value): { share: string; group: GroupView; step: number; fewer: boolean } | undefined`: the step at `min(value, top)` clamped up to the lowest; if that step isn't in the supported list, the highest supported step with `fewer: true`.
  - `peersText.rarityDepth(amount: string, group: string, rank: string, step: number, unit: "months" | "years", fewer: boolean)`: "about 1 in 2,500 U.S. households hold Legend with 76 years or more"; fewer: "fewer than 1 in 2,500 …".

- [ ] **Step 1: Failing tests:** `depthFor`: `pickTheHouseholdsStep`, `aboveTheTopStepUsesTheTop`, `belowTheLowestStepUsesTheLowest`, `pastTheFloorSaysFewerThan` (N from the highest supported step); `rankShareFor` returns the share's own group when it fell back. `RarityHero`: "You've saved $3,656,798, 76 years of your expenses. About 1 in 2,500 U.S. households hold Legend with 76 years or more." (depth group named); without depth, today's "have done the same" sentence with the share's own group. `Ladder`: a fallen-back share names its own group ("21% of everyone under 35 have achieved this").
- [ ] **Step 2:** `cd frontend && npx vitest run src/lib src/features/ranks` → FAIL.
- [ ] **Step 3:** Implement; the banner prefers depth, then the floored share, then the saved line alone.
- [ ] **Step 4:** `npx tsc -b && npx vitest run && npm run format && npm run lint` → PASS.
- [ ] **Step 5: Commit** `feat(web): match the ranks banner's rarity to what you saved`
