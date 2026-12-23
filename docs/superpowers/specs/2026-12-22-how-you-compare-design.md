# How You Compare (5C): Design, Part 1

**Date:** Dec 22, 2026
**Status:** In progress. These decisions are the maintainer's; the brainstorm paused here so [Households](2026-12-22-households-design.md) (5H) could go first, because 5C compares the household. The rest of 5C is brainstormed after 5H's design is approved.

## Intent and why

Ranking is the point of the app, so comparing belongs on the Ranks page, not behind a tab. 5C shows how rare the household's position is among households like it, using public U.S. surveys processed offline (design.md: "V2: How you compare", "How the comparison data stays current").

## Decided

- **The Ranks page becomes the comparison screen** (maintainer, Dec 22, 2026). The Ladder / How you compare tabs go away, reversing the M4 two-tab decision. One page, top to bottom:
  1. **Headline:** the rank plus how rare it is, from SIPP ("Silver · about 1 in 6 [group] have your income and net worth"), keeping the progress to the next rank.
  2. **Ladder** with each rank's "X% of [group] have reached this" (SCF), falling back to a broader, named group when a group is too small.
  3. **Where you stand:** separate percentile cards (net worth from SIPP, income from CPS, others only where one survey supports them), each naming its survey and group.
  4. **Sources and group** ("Based on the 2025 Survey of Consumer Finances", "Edit about you"); rank history stays.
- **Spending by category vs peers is 5C-2,** not 5C (maintainer). 5C covers rank and position.
- **The rank loophole is fixed in 5C** (maintainer): a cancelled countdown resumes where it left off if the rule fails again within 14 days, so parking money for one day every two weeks no longer holds a rank. Test-first in the rank evaluator.
- **Households are compared as households** (maintainer), couples included in 5C:
  - Single, living alone: single-adult households in the age group.
  - Couple: couple households, with a note to share joint accounts with the household for a fair comparison.
  - Living with parents: person-level figures where the survey has them (SIPP wealth, CPS income); SCF shares fall back to single adults in the age group, named. Confirm against the SIPP and SCF documentation in the pipeline's first step (design.md's open SIPP question).
- Never combine surveys into one figure, never multiply percentages (unchanged).

## Claude's calls (not objected to; confirm when 5C resumes)

- **About you comes into 5C**: its API and a Settings → Profile section (each person fills in their own). The rest of Settings stays in M7.
- **The household's group** comes from a reference person (the admin by default, changeable in household settings) plus whether two adults live as partners, matching how the surveys define households. The page names the group it used.
- **Canada:** Canadian households see their rank and ladder with no peer numbers, and one line saying the comparison data covers the U.S. only for now.
- No sixth rail item.

## Still to brainstorm

- The pipeline (`tools/peer-data/`): sources, group definitions, group-size thresholds, output format, `peer_benchmarks` loading.
- "Where your plan takes you" (the projected percentile after the next goal) and how it's computed.
- How a data update is announced, the per-rank shares for the starting-rank reveal (M7), and the Reports/recaps rank header (design.md "Your financial rank in reports").
- Phone layout of the one-page Ranks screen.
- The reference person: who can be chosen (guests?), and what happens when that person leaves the household. 5C adds the column to `households`.
