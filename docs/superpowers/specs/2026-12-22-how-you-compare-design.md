# How You Compare (5C): Design

**Date:** Dec 22, 2026 (part 1); completed Dec 23, 2026 (part 2)
**Status:** Draft for approval. Part 1 paused for [Households](2026-12-22-households-design.md) (5H, merged in PR #75); part 2 settled the rest on Dec 23, 2026.
**Milestone:** 5C (ROADMAP.md). Spending by category vs peers is **5C-2** and out of scope here.

## Intent and why

Ranking is the point of the app, so comparing belongs on the Ranks page, not behind a tab. 5C shows how rare the household's position is among U.S. households like it, using public surveys processed offline by a script in the repo (design.md: "V2: How you compare", "How the comparison data stays current"). It is the shareable part of the game: "Gold · about 1 in 5 couples 35–44 have reached Gold."

Because peers can now see a rank as meaningful, the known rank loophole (parking money one day every two weeks holds a rank) is closed in the same milestone.

## Goals

- The Ranks page becomes one comparison screen: headline, ladder with per-rank peer shares, percentile cards, sources and group.
- An offline Python pipeline (`tools/peer-data/`) turns SCF, SIPP, and CPS public microdata into a small `peer_benchmarks` table that ships with the release.
- About you (per person) and the household's reference person and country, so the household is compared with the right group.
- The rank-loophole fix in the rank evaluator, test-first.
- A small rank-and-rarity header on Reports and the recaps.

## Non-goals

- Spending by category vs peers (5C-2).
- Peer numbers for Canada (U.S. data only for now).
- The starting-rank reveal's per-rank shares (M7).
- A joint "1 in N have both your income and net worth" line (see Decisions: the headline). Could return later if people ask, with a gross-income input.
- Downloading survey data inside the app, ever.
- The rest of Settings (M7). Only the Profile section's About you and the household settings fields below come now.

## Anti-goals (a failure even if it works)

- **Combining surveys into one figure, or multiplying percentages.** Each number comes from exactly one survey and names it.
- **Comparing unlike things:** take-home income against gross income, or 2024 dollars against 2026 balances without saying so.
- **A peer number that looks like the household's money moved** when only the survey data changed.
- **Leaking a person's About you.** Other household members see only the group name. *(Reversed in [5C-2](2026-12-24-peer-stats-design.md), Dec 24, 2026: About you is now visible to everyone in the same household, and only its owner edits it.)*
- **Anything the AI computes.** Shares and percentiles are lookups computed in code; the AI may only explain them.
- **A group silently changing** (reference person left, data fell back to a broader group) without the page naming the group it used.

## Constraints

- Every CLAUDE.md rule holds: money as `BigDecimal` / `numeric(14,2)`, ranks only from real numbers, rank thresholds are data, `/api/v1/`, RFC 9457 errors, generated API types, household-scoped queries with RLS, pages under 500 ms with the demo seed, every SQL statement run against real Postgres in a test.
- Survey licensing: SCF's public data is public domain; Census (SIPP, CPS) asks that the Census Bureau be cited. **IPUMS forbids redistribution, so the pipeline reads the Census and Fed files directly, never IPUMS extracts.** Only derived tables are committed; raw files and record-level extracts never are.
- Survey editions in use (Dec 2026): **SCF 2025** (released Oct 9, 2026; 4,360 households × 5 implicates), **SIPP 2025** (released July 15, 2026; ~14,000 households; wealth as of Dec 31, 2024; income for calendar 2024), **CPS ASEC 2026** (~45,500 households; income for 2025).
- All three surveys record **gross** income. Only CPS has Census-modeled taxes (`FEDTAX_AC`, `STATETAX_A` at the tax-unit head, `FICA` per person), so after-tax income can be computed from CPS only.
- SCF has total spending only from 2025 on (`TOTSPENDNH`, one recall question, which excludes rent, mortgage and loan payments, investing, and retirement contributions).
- SCF records the rate of one credit card only (the highest-balance card, `X7132`) and no separate student-loan rate.
- New dependencies must be AGPL-compatible (pandas, pytest, ruff: BSD/MIT).

## Approaches considered (for the pipeline)

- **A. TypeScript on Node.** The maintainer's strongest language; Node and Vitest are already in the repo. Weighted quantiles written by hand. Not chosen.
- **B. Python with pandas (chosen by the maintainer, Dec 23, 2026).** The standard tool for survey microdata; can fall back to SAS or Stata files if a CSV ever disappears. Cost: a third language and toolchain, for a script run about twice a year.
- **C. Java as a separate Maven module.** One backend language, but the most code for CSV and statistics work and the hardest to review. Not chosen.

**How the output reaches the app** (same for all): the pipeline writes a generated **repeatable Flyway migration**, `R__peer_benchmarks.sql`, that empties and refills `peer_benchmarks`. Flyway reruns a repeatable migration whenever its contents change, so a new edition is a reviewed change that ships with the next release. The alternative, a JSON file loaded at startup, is more app code for the same result. Recorded in a new ADR (below).

## Decisions

Each is the maintainer's unless marked "Claude's call."

### The Ranks page (part 1, Dec 22; headline changed Dec 23)

The Ladder / How you compare tabs go away (reversing the M4 two-tab decision). One page, top to bottom:

1. **Headline:** the held rank, how rare it is, and progress to the next rank: "Gold · about 1 in 5 couples 35–44 have reached Gold" with "82% to Platinum." **The rarity comes from SCF's per-rank share** (Dec 23, 2026; replaces part 1's SIPP "income and net worth" line, because SIPP has no after-tax income and the app's income is take-home).
2. **Ladder:** each rank with "X% of [group] have reached this" (SCF). Iron shows no share (everyone starts there). Under the next rank: "Reaching Platinum puts you among the 12% of [group] who have" (the next rank's share; this is "Where your plan takes you," Dec 23, 2026, replacing the projected-percentile idea, so no plan estimate mixes with survey data). The plan already gives the date.
3. **Where you stand:** separate cards, each naming its survey and group:
   - **Net worth** percentile from SIPP: household net worth from shared accounts against SIPP household net worth.
   - **Income after tax** percentile from CPS: the household's income deposits (see Income and dollars) against CPS after-tax household income. Note: "Deposits into shared accounts, after tax and payroll deductions like 401(k)."
4. **Sources and group:** "Based on the 2025 Survey of Consumer Finances, the 2025 SIPP, and the 2026 CPS, adjusted for inflation to 2026 dollars," the group name, "Edit about you" (to Settings → Profile), and for couples "Share joint accounts with the household for a fair comparison." Rank history stays below.

- **Never combine surveys, never multiply percentages** (unchanged).
- **No sixth rail item.** (Confirmed Dec 23.)
- **Phone** (Claude's call): the same sections stacked in the same order, cards one per row. Nothing new is designed.
- **Mockups 04 and 22** (Claude's call, Dec 23, 2026; no mockup of the merged page exists): keep their visual language and change their content.
  - The purple "How rare you are" hero holds the new headline (rank, its SCF rarity, progress to the next rank).
  - The ladder sits between the hero and the cards.
  - The percentile cards keep the track with a median marker, so the API returns each card's median (the stored p50).
  - The "Where your plan takes you" card holds the next-rank line instead of a projected percentile.
  - The "Where these numbers come from" card holds the sources.
  - **The chips row is replaced by one group chip ("Couples, 35–44") plus "Edit about you":** the mockup's age, sex, net worth, and income chips would show one person's details to the whole household.

### Who the household is compared with

- **Households are compared as households** (part 1), including couples.
- **How surveys group households:** money is the whole household's; the group (age band, single or couple, and sex for singles) comes from one **reference person**. SCF picks the single adult, or in a couple the man (the older partner in a same-sex couple); SIPP and CPS pick the householder (name on the lease or deed). Because the surveys disagree, the app uses a setting (Dec 23, 2026).
- **The reference person** (Dec 23, 2026): an admin picks any admin or member of the household (not a guest, who owns no money in it). Default: the first admin.
  - When that person leaves, is removed, or becomes a guest, the households package clears `reference_user_id` in the same transaction (Claude's call), and the household falls back to the longest-standing admin. A returning member doesn't silently become the reference again.
  - **Group-change line** (Claude's call): a per-viewer, client-side check. The page remembers the last group it showed (`localStorage`, wrapped in try/catch). When the group used differs for any reason (the reference person changed, About you was edited, an age band rolled over, a fallback started or ended), it shows once: "Your comparison group is now Couples, 35–44." No server state.
- **Single or couple:** a couple when the reference person's living situation is "with a partner"; otherwise single. Sex matters only for singles.
- **Age bands** (Claude's call, the SCF's standard bands): under 35, 35–44, 45–54, 55–64, 65–74, 75 and over. The household is placed by the reference person's age today (current year in the household's time zone minus birth year).
- **Groups:** 6 age bands × (couple, single man, single woman) = 18 groups, plus fallbacks.
- **Too-small groups fall back** (Dec 23, 2026): a rank share needs at least **100** SCF households and a percentile at least **200** survey records. Below that, in order: singles of both sexes in the age band → everyone in the age band → all U.S. households. The page names the group actually used. With SCF 2025 only single men 75+ (75 households) fall back, to singles 75+ (214).
- **Living with parents** (part 1): person-level figures where the survey has them: SIPP person net worth (`TNETWORTH`) and CPS person after-tax income, among unpartnered adults in the age band (and sex). SCF shares fall back to single adults in the age band, named. SIPP identifies adult children through `ERELRPE` and the parent links; the pipeline's first step confirms this.
- **"With roommates"** counts as single (the stored `living_situation` value `other`).
- **"Prefer not to say"** for sex uses the both-sexes singles group, named.
- **Empty About you** (Dec 23, 2026): the page still works, compared against all U.S. households (named as such), with "Add your age to compare with households like yours."
- **Canada** (confirmed Dec 23): a household whose country is Canada sees its rank and ladder with no peer numbers, and one line: the comparison data covers the U.S. only for now.

### About you (Dec 23, 2026)

- **Per person, in Settings → Profile** (each person fills in their own; ships in 5C): birth year, sex (male / female / prefer not to say), living situation (on my own / with a partner / with parents / with roommates). It shows the resulting group if this person were the reference person.
- **About you is per person, not per membership** (Claude's call): it describes the person's life. Someone in several households (their own and their parents') has one living situation; in their parents' household the reference person would normally be a parent anyway.
- **Marital status is dropped:** the surveys treat married and living together alike, so living situation covers it.
- **Household settings (admins):** country (US or CA) and the reference person. Country moves from `users` to `households`.
- **Privacy:** everyone in the household sees only the group name ("Couples, 35–44"). Birth year, sex, and living situation are visible only to their owner; admins included. Never given to the AI beyond the group name (design.md, unchanged).

### Income and dollars (Dec 23, 2026)

- **The survey's definition wins** (maintainer, Dec 23, 2026). The CPS figure stays as the survey defines it (money income after modeled taxes), and the app's side is built to match it, not the other way round.
- **The app's side:** every deposit into shared accounts under an Income category, **including** interest, dividends, and tax refunds. This differs from the plan's income (`FreeMoney`'s "not earned" exclusions) on purpose:
  - CPS counts interest and dividends.
  - A tax refund is over-withheld tax coming back, so take-home plus refunds is closest to income after tax.
  - The window is the **last 12 complete months**.
- **The remaining gap is named, not hidden:** payroll deductions (401(k) contributions, health premiums) never reach the bank, and CPS counts pay before them. The card says "Deposits after tax and payroll deductions like 401(k)." METHODS.md explains it.
- **Months of history:** with 3 to 11 complete months, annualize what's there and say "based on N months." With fewer than 3, no income card.
- **CPS after-tax household income** = the sum of members' `PTOTVAL` minus the household's tax units' `FEDTAX_AC` and `STATETAX_A` and every member's `FICA`. Person-level (living with parents) = `PTOTVAL` minus own `FICA`, minus the tax unit's federal and state tax when the person heads their tax unit. State credits aren't in the public file; noted in the method notes.
- **Inflation** (month choice is Claude's call): the pipeline adjusts each survey's dollar cut points with CPI-U from the survey's reference period to the latest published month at run time (not seasonally adjusted). The sources line names it: "adjusted for inflation to November 2026." `peer_benchmarks` stores that as `dollar_month` (a date, first of the month) instead of `dollar_year`. Rank shares are ratios and aren't adjusted.

### Per-rank shares from SCF (Dec 23, 2026)

A share is the weighted fraction of the group's households that meet **every rank's rule up to and including that rank** on the same household (ranks stack). Rules mirror design.md's rank rules as closely as SCF allows:

| Rank | SCF test |
| --- | --- |
| Iron | Everyone (no share shown) |
| Bronze | `LIQ` ≥ the Bronze threshold ($1,000). SCF's liquid savings is all checking and savings, broader than the app's marked emergency fund; method notes say so. |
| Silver | No debt over 8% APR: fails if `CCBAL` > 0 and the card rate (`X7132`) is over 8% or missing; fails if any line of credit, vehicle, or other installment loan with a balance has a rate over 8%. Student loans with no recorded rate count as not high-interest (method notes). |
| Gold | `LIQ` ≥ 3 months of **Gold spending**: (`TOTSPENDNH` + 12 × `RENT` + 12 × monthly debt payments excluding credit cards) / 12. This mirrors Gold's months, which include debt payments, and the app's treatment of card payments as transfers (card purchases are already spending). |
| Platinum | No non-mortgage debt, or every remaining non-mortgage loan is under 5% APR and `LIQ` minus 3 months of Gold spending covers their total balance (the covered-loan rule). A carried card balance fails. |
| Diamond / Master / Grandmaster / Legend | Investable assets ≥ 1× / 3× / 10× / 25× **annual independence spending**: `TOTSPENDNH` + 12 × `RENT` + 12 × mortgage payments (Legend's number leaves out non-mortgage debt payments; mortgage payments stay in). Investable assets mirror Legend's counted assets: retirement accounts, brokerage, cash, and equity in property other than the primary residence; never the home, vehicles, or belongings. |

- **Thresholds come from data.** The pipeline reads the rank thresholds (dollar amounts, months, multiples, APR cutoffs) from one config file, `tools/peer-data/rank_rules.toml`, mirrored from `rank_definitions`. The generated migration writes the thresholds it used into `peer_rank_basis`, and a backend test fails when they differ from `rank_definitions`, so the two can't drift.
- **Exact SCF variable mapping** (which payment components make up mortgage vs other debt payments, which `FIN` parts to exclude, such as cash-value life insurance and future pension values) is the pipeline's first step, recorded in `tools/peer-data/METHODS.md`. The table above is the intent; the builder fills in variable names and documents each choice.
- **Implicates:** SCF has 5 implicates per household. Compute each statistic on each implicate with `WGT` (already divided by 5) and average across implicates. Never treat implicates as separate households. Sample sizes count households, not records.

### Percentiles from SIPP and CPS (Dec 23, 2026)

- **SIPP net worth:** one record per household, the householder's December record, `THNETWORTH`, weighted by the householder's `WPFINWGT` (SIPP has no household weight; the first step confirms this is the documented approach). Couples are households where the householder's spouse or partner lives there. Person-level rows use `TNETWORTH` with the person weight.
- **CPS after-tax income:** one record per household, `HSUP_WGT`; person-level rows use `MARSUPWT`.
- Stored as cut points at percentiles 1–99 per group. The app finds the highest percentile whose cut point is at or below the household's value. The p50 cut point is the card's median marker.
- **Display** (Claude's call): "Your net worth is higher than about X% of [group]," capped at 1 and 99 ("higher than about 99%," "lower than about 99%"). A share under 50% reads "about 1 in N" (N = round(1 / share)); at 50% and over, "about X%."

### The pipeline (`tools/peer-data/`)

- **Python** (maintainer, Dec 23, 2026), with `uv` (`pyproject.toml` plus a committed `uv.lock`), pandas, pytest, and ruff for formatting and linting (consistent with "formatting is automatic").
- **Steps:** download each survey's public CSV into `tools/peer-data/raw/` (git-ignored) → build each survey's records and groups → compute shares and percentiles with weights → apply the fallback thresholds and CPI-U → write `backend/src/main/resources/db/migration/R__peer_benchmarks.sql` and `tools/peer-data/output/summary.md` (a readable table of every number, so a reviewer diffs one edition against the last).
- **Never runs in the app.** CI runs the pipeline's pytest suite against small fixture CSVs (only when `tools/peer-data/` changes). The real run is a human step; its output is reviewed and merged like any change.
- **A scheduled GitHub Action** (monthly) checks each source's download page and opens an issue when a new edition appears (design.md, unchanged). Included in 5C because it is small.
- **Method notes** (`tools/peer-data/METHODS.md`): each survey's variables, definitions, the approximations listed above, the citation text, and the step-by-step for a new edition.

### Data model

New Flyway files only (never edit a migration that ran).

- **`peer_benchmarks`** (install-level, outside row-level security, like `rank_definitions`; the app role gets `select` only):
  - `source` (`SCF`, `SIPP`, `CPS`), `survey_year`, `dollar_month`
  - `unit` (`household`, `person`)
  - `age_band` (`under_35`, `35_44`, …, `75_plus`, `all`), `household_type` (`couple`, `single_male`, `single_female`, `single`, `all`)
  - `metric` (`net_worth`, `income_after_tax`, `rank_share`)
  - `percentile` smallint (1–99, percentile rows), `rank` text references `rank_definitions` (share rows)
  - `value` numeric(14,2) (cut point) or `share` numeric(6,5)
  - `sample_size` int (unweighted households or persons)
  - Index on (`metric`, `unit`, `age_band`, `household_type`). About 6–7k rows.
- **`peer_rank_basis`** (install-level): the thresholds the shares were computed with, one row per rank, compared with `rank_definitions` by a test.
- **`peer_editions`** (install-level): one row per source with `survey_year` and `loaded_at` (set when the repeatable migration last changed it), for the sources line and the update notice.
- **`households`:** add `reference_user_id` (nullable; null means the fallback rule) and `country` (`US` or `CA`; backfilled from home currency: USD → US, CAD → CA).
- **`users`:** keep `birth_year`, `sex` (null = prefer not to say), and `living_situation` (`alone`, `partner`, `parents`, `other` = roommates). Drop `marital_status` and `country` in a new migration.
- **`rank_definitions`:** add `clear_days` int not null default 14 (the loophole fix, below).

### API (Claude's calls on shape)

- **`GET /api/v1/peers`** (new backend package `peers`, with a matching `features/peers` only if a page needs it; the Ranks page and Reports header use a shared component in `components/`): the group used (age band, type, unit, whether it fell back and from what), per-rank shares, the net worth and income cards (percentile, source, survey year, months used), the sources, the update notice if any, and a `us_only` flag for Canada. Reads the held rank and today's household facts from the ranks and networth packages' public APIs (Spring Modulith boundaries hold).
- **`GET` and `PUT /api/v1/me/about`:** birth year, sex, living situation. Owner only.
- **Household settings** (existing `households` package): add `referenceUserId` and `country`, admin only, validated (the reference person must be an admin or member of this household).
- Types regenerated with `npm run gen:api`.

### Data update notice (Dec 23, 2026)

When any source's edition changes (`peer_editions.loaded_at`), the Ranks page shows a dismissible line for 30 days: "Comparison data updated to the 2026 SIPP. Your numbers may shift for that reason alone." Dismissal is a per-viewer convenience in `localStorage` (wrapped in try/catch).

### Reports and recaps header (Dec 23, 2026)

Reports and both recaps lead with the household rank and its rarity line ("Gold · about 1 in 5 couples 35–44 have reached Gold"), from the same endpoint and shared component. It stays the household rank in both the Household and Just me views. Percentile movement over a year (design.md) waits for the yearly recap's data.

### The rank-loophole fix (part 1; details Dec 23, 2026)

Today `RankBuffer.countdown` counts the newest failing days in a row, so one met day resets the countdown to zero.

- **Pause, don't reset.** A met day pauses a rule's countdown. The countdown clears only after the rule has been met for `clear_days` days in a row (14, stored per rank in `rank_definitions`). A shorter met run leaves the count where it was, and the next failing day continues it. Unverified days count as failing, as today.
- **Example:** fail 13 days, met 1, fail again → the rank is lost the next day.
- **Re-earning:** promotion stays instant, but a rule re-met with a paused countdown already at or past its grace is lost on the next failing day, so one good day can't hold a rank for 14 more.
- **No trial period for a new rank** (maintainer, Dec 23, 2026). A countdown counts only failing days since the later of (1) the first day the rank was ever held (from `rank_history`) and (2) the end of the rule's latest run of `clear_days` met days. Reaching a rank for the first time starts its countdown at zero with the full grace. Re-earning a lost rank continues the countdown where it was.
- **On met days while paused,** the Ranks page shows a quiet note (not a warning): "Gold: met today. Keep it up 9 more days to clear the countdown (2 days left if it slips)." The at-risk view gains a paused state with both numbers.
- **Applies to stored days** (ADR 0024): the first evaluation after deploy reads stored day statuses with the new rule. Stored history is not rewritten; only today is evaluated.
- **How far back to read** is the builder's call (worst case is roughly grace × clear days of stored days; reading up to ~450 days of `rank_days` for one household is fine with its index), as long as the rule stays a pure function of the stored days and `RankRules`.
- **Test-first** in `RankBuffer` (pure JUnit), covering: pause and resume, clearing after exactly `clear_days`, re-earning with a spent countdown, Legend's 30-day grace with the 14-day clear, unverified days, and skipped days (still neither counting nor cancelling).

### ADR

**0032 Peer data from an offline Python pipeline, shipped as a repeatable migration:** why Python, why Census and Fed files rather than IPUMS, why a repeatable migration rather than a startup loader, and that only derived tables are committed.

## Testing (per CLAUDE.md)

- **TDD:** the loophole fix (`RankBuffer`); group resolution (pure: About you + household + sample sizes → group with fallbacks); the percentile lookup; income annualization (3, 11, 12+ months); the display rounding (1 in N vs percent, caps).
- **Pipeline (pytest, fixture CSVs):** weighted quantiles; implicate averaging; stacked rank shares on hand-built households (one per rule edge); fallback thresholds; CPS after-tax; CPI-U adjustment; the generated SQL parses (loaded into Postgres in the backend's migration test).
- **Backend:** `@JdbcTest` for the peer lookups and the household settings changes; a test that `peer_rank_basis` matches `rank_definitions`; `@WebMvcTest` for About you's owner-only access and the reference-person validation (admin-only, not a guest).
- **No tests** for page layout; check against the app.

## Docs to update when it ships

- design.md: "V2: How you compare" (headline change, rank shares definition, income after tax, groups, reference person), "About you" (fields, privacy), and the loophole "Known trade-off" note (now fixed).
- ROADMAP.md row 5C.

## Left to the builder

- Exact survey variable names and payment components (recorded in METHODS.md), and how the pipeline is split into modules.
- The `/api/v1/peers` response's exact fields, and where the peer lookups sit inside the `peers` package.
- How many stored days the evaluator reads for the loophole fix.
- UI text wording beyond the examples above (kept in each feature's `text.ts`).
- The GitHub Action's way of detecting a new edition (page hash or file date).
