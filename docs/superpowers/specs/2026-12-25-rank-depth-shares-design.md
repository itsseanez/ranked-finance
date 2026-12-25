# Rank Shares That Match What You Saved (Design)

**Date:** Dec 25, 2026
**Status:** Approved Dec 25, 2026.
**Builds on:** the Ranks banner's saved line ("You've saved $3,656,798, 76 years of your expenses.", Dec 25) and the peer data pipeline (ADR 0032, `tools/peer-data`).
**Size:** a project. Pipeline output, a new Flyway migration widening `peer_benchmarks`, a rebuilt `R__peer_benchmarks.sql`, an additive API field, and the banner's math.

## Intent and why

The banner leads with what the household has saved in its own expenses, then says how rare that is: "About 1 in 323 single men under 35 have done the same." Today that figure is the share who reach the rank's bar (Legend: 25 years), so a Legend with 76 years is told the same number as one with 25. The maintainer wants the rarity to match the household's actual amount, and to stay true: "done the same" means **holding the same rank with at least as much saved** (the maintainer, Dec 25, 2026).

## Decided (the maintainer, Dec 25, 2026)

- **Who counts:** a group household counts when it holds the rank (stacked: every lower rank met, exactly like the existing rank shares) **and** has saved at least the household's own amount, measured the same way (years of expenses for Diamond to Legend, months for Gold).
- **Thin data widens the group** (Dec 25, after the builder check): when the household's own group has too few survey households for a figure, the figure steps out along the existing group chain (for example single men under 35 → everyone under 35 → all U.S. households) to the first group that supports it, and the sentence names that group. Always a real figure, honestly labelled.
- **The same rule everywhere:** every rank share (the ladder's "x% have achieved this", the Compare card's rarity line, the banner) follows the same minimum and widening, not only the new figure. No part of the app shows a figure built from one or two survey households.
- **Approach B:** the pipeline stores, per group and rank, the share at or above every whole step; the banner reads the household's whole number. (A, p1 to p99 cut points, can't tell apart anything rarer than 1 in 100, so every Legend would read "fewer than 1 in 100"; C, computing live from raw survey rows, would ship the raw survey and compute per request. Both dropped.)

## Goals

- "About 1 in 1,400 single men under 35 hold Legend with 76 years or more." for a Legend at 76 years; the same for Gold (months), Diamond, Master, Grandmaster (years).
- True in the thin tail: never a precise-looking figure built from one or two survey households.
- Measured exactly as the existing rank shares are (same stacking, same savings and spending definitions in `scf.py`).

## Non-goals

- Depth for Bronze, Silver, Platinum (not a savings amount; their banner keeps "have no debt…" wording, under the same floor and widening).
- Depth on the Compare card and the ladder (they show the per-rank share, now floored and widened, naming its group).
- Canada and non-USD households (no peer comparisons, as today).

## Anti-goals

- A figure that claims more precision than the survey supports.
- A sentence that reads as if others saved your dollar amount (the reason for "years/months of expenses").

## Design

### Measures (pipeline, `scf.py`)

Per household, beside the existing rank flags (no new survey variables):

- **Months saved** (Gold): `liq / (gold_spending / 12)`, the same cash and spending Gold's flag uses.
- **Years saved** (Diamond to Legend): `counted / fi_spending`, the same counted savings (investable minus the 15% pre-tax discount on retirement) and spending the scaled ranks use.

### What's stored

For each comparison group (the same groups and `MIN_SHARE_SAMPLE` floor as rank shares) and each savings rank:

- **Gold:** for each whole month m from 3 to 36, the weighted share of the group that holds Gold (stacked) with months saved ≥ m.
- **Diamond, Master, Grandmaster, Legend:** for each whole year y from the rank's own multiple (1, 3, 10, 25) to 100, the weighted share that holds the rank with years saved ≥ y.
- Each row also records how many distinct survey households sit at or above that step (the floor below).
- Averaged over the five implicates like every SCF figure; shares rounded to 5 decimals (`numeric(6,5)` reaches 1 in 100,000).
- Steps past the top end (36 months, 100 years) read the top step ("100 years or more").

### Why the floor matters (the builder check, real 2025 SCF)

Survey households holding the rank stacked in all five implicates: single men under 35 (138 households) have **1** Legend and 2 Grandmasters; everyone under 35 (628) has 4 and 6; single women under 35 have 0 of either. Today's "1 in 323" for single men under 35 comes from a single household, so the floor and the widening apply to today's shares too.

### The floor for thin data

A figure (a rank share, or a depth step) is shown only when at least **5 survey households** support it (builder: tune the number in one constant, document it in METHODS.md). A household counts only when it qualifies in **all five implicates** (builder's call, Dec 25: the conservative reading, matching "never more precise than the data supports"; recorded in METHODS.md). Every row records its household count so the server can apply the floor.

**Choosing the group.** For each rank, the server walks the existing group chain for rank shares (`PeerGroups.chain`) from the household's group and uses the first group whose figure meets the floor; that group, and whether it fell back, travel with the figure. For depth, the same walk picks the first group whose step at the household's number meets the floor. Past the last group in the chain (all U.S. households) with no support, the figure is left out and the sentence falls back as in "The banner" below.

### Storage (a new Flyway migration; never edit V44)

`peer_benchmarks` gains a row kind for these steps: metric `rank_depth`, with `rank`, `value` (the step: months for Gold, years otherwise), `share`, and the at-or-above household count (builder: a new nullable column, or `sample_size` re-read for this kind, whichever keeps the row-kind check clear). The migration widens the metric and row-kind checks. `R__peer_benchmarks.sql` is rebuilt with the new rows (the maintainer re-downloads the CE file when the build needs it).

### API (additive to v1)

`GET /api/v1/peers`, additive:

- Each `RankShareView` gains an optional `group` (with `fellBack`) when the share comes from a wider group than the view's, and an optional household `count`. A rank whose share meets the floor in no group is left out of `shares` (as a rank with no share is today).
- Each savings rank gains an optional `depth`: its ordered steps `{ value, share }`, only those that meet the floor, with their group and `fellBack`. Null where no group supports any step. Nothing existing changes meaning.
  - **Steps carry their own group** (clarified Dec 25, after the final review): the group is picked per step, not per rank, so each step comes from the first group with 5 households at that step. The depth's `group` is its lowest step's, and a step from another group carries its own optional `group` (with `fellBack`). A step no group supports is left out.

### The banner

For the held rank (Gold, Diamond to Legend) with a saved line:

- Its whole number (the same floor the saved line shows: 76 years, 6 months) picks the step; a number above the top step uses the top step. While the rank is at risk, the rarity is for the rank the household would fall to: "About 1 in N ... who hold Silver or lower have achieved this", the share of households at that rank or lower with your amount saved, from `savings_depth` rows (the maintainer, Dec 25, 2026).
- The step comes with its own group, named in the sentence: "You've saved $3,656,798, 76 years of your expenses. About 1 in 2,500 U.S. households hold Legend with 76 years or more."
- When no group supports the household's own step but lower steps are supported: "Fewer than 1 in N … hold Legend with 76 years or more", N from the highest supported step.
- Without depth at all: the per-rank share (itself floored and widened), "About 1 in N … have done the same"; with no share either, the saved line alone.
- The "1 in N" and the years are highlighted like other figures; the sentence stays one line on wide screens and wraps cleanly on phones.

## Tests (TDD)

- Pipeline (`pytest`, fixtures): months and years measures match the flags' inputs; depth shares are stacked (a household that fails Silver never counts toward Legend's steps); shares fall as steps rise; the household counts and the floor flag; groups under `MIN_SHARE_SAMPLE` write nothing; output SQL rows.
- Backend: the migration runs and accepts the new rows; `PeerControllerTest` returns `depth` for a group with rows and null without; the repository query has a `@JdbcTest`.
- Backend: the group walk (a pure function): the first group meeting the floor is used; the walk stops at all households; a rank supported nowhere is left out.
- Frontend: the ladder and Compare card name the share's own group when it fell back; the banner picks the right step, uses the top step above 100 years, says "Fewer than 1 in N" past the floor with N from the last supported step, and falls back to today's sentence without depth.

## Left to the builder

- The floor's exact number (start at 5), recorded in METHODS.md.
- Column choice for the at-or-above count.
- The exact JSON names, within "additive, optional".
