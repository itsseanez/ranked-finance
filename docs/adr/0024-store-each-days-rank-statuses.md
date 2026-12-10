# 0024. Store each day's rank statuses

- **Status:** Accepted
- **Date:** 2026-12-09

## Context
Each rank now has its own timing policy (a grace period and a measure) instead of one 14-day earn and drop buffer, so a single qualifying rank per day (ADR 0023) no longer says enough. The buffer needs to know each rank's outcome that day: met, failed, or unverified (a stale account or missing data means it can't be checked). A whole day can also be skipped, when there was no usable data at all. Options considered:

- **A `rank_day_statuses` table with nine rows per day.** Rejected. A replay over years writes about 33,000 rows per user, and the buffer reads whole days anyway, so it gains nothing from row-level access.
- **Per-rule streak counters.** Rejected for the same reasons as in ADR 0023: counters can't be audited or replayed.

## Decision
Store one `statuses` map per user per day, holding each rank's status. Skipped days are stored as explicit entries, not left out.

## Consequences
- Rows per day stay at one, and the buffer reads whole days in a single query.
- Skipped days are explicit, so a gap in data is visible and never counts as met or failed.
- The backfill of days stored under ADR 0023 is approximate, because those days kept only the highest qualifying rank.
- A change to a rank's policy applies from the next day, not backwards.
