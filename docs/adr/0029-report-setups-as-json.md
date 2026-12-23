# 0029. Report setups are stored as one JSON document

- **Status:** Accepted
- **Date:** 2026-12-22

## Context

The Reports page remembers a layout (section order, hidden sections, each section's view) and lets the user save named reports that also hold an optional period and filters. The shape is UI state: it changes with the page, is validated in code, and is always read and written whole.

Options considered:

- **Child tables** (section rows plus filter rows). Queryable by column, but every new section or filter needs a migration, and nothing ever queries inside a setup.
- **One `jsonb` column** per layout and per saved report.

## Decision

`report_layouts` (one row per person) and `saved_reports` (many per household, with a name unique per household ignoring case; per user until households, Dec 22, 2026) each hold the setup in a single `jsonb` column, mapped to the `ReportSetup` record. The setup also carries `scope` (`household` or `me`, for Just me); a saved report from before Just me reads as `household`. The database checks only that the document exists; the service validates it on write and reconciles it on read.

## Consequences

Adding a section, view, or filter needs no migration; older saved reports are reconciled on read. The database can't enforce what is inside a setup, so the service's validation is the only guard, and a stale account id is dropped when the report opens. Nothing can filter or sort saved reports by their contents, which no feature needs.
