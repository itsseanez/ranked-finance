# 0023. Store each day's qualifying rank

- **Status:** Superseded by [0024](0024-store-each-days-rank-statuses.md)
- **Date:** 2026-12-06

## Context
A rank is held through a 14-day buffer: it is earned after 14 days at or above it and lost after 14 days below it. Two ways to know the held rank were considered.

- **Recompute the last 14 days from snapshots on every read.** Rejected. Balances are stored per day, but spending, APRs, and card status are not, so a recompute would rewrite history whenever a rule's inputs change (a new APR, a recategorized transaction).
- **Store only streak counters** (days up, days down). Rejected. Counters can't be audited or replayed, and a bug in them can't be found afterwards.

## Decision
Store one qualifying rank per user per day (`rank_days`), and derive the held rank from the stored days. `rank_state` caches the current rank and `rank_history` records each change. The thresholds and buffer lengths live in `rank_definitions`, loaded from `ranks/ranks.json`.

## Consequences
- A past day's rank never changes after the fact.
- A change to a threshold applies from the next day, not backwards.
- The demo has no real history, so it needs a replay that writes its stored days.
- Reading the rank never replays history; it reads stored rows and today's facts.
