# Reports: Your Layout and Saved Reports (Design)

**Date:** Dec 22, 2026
**Status:** Waiting for the maintainer's review.
**Branch:** `feature/reports-saved-views`, stacked on `feature/reports-page` (PR #69, not merged yet).
**Follow-up B**, the new sections (a summary row with change vs the previous period, spending vs normal, and biggest expenses), gets its own design after this one ships.

## Intent and why

The Reports page shows four sections in a fixed order: Cash flow, Spending, Income vs spending, Net worth. Everyone sees the same page. The maintainer wants it to be theirs:
- put the sections they care about first;
- hide the ones they don't use;
- save a whole setup under a name and reopen it later, the way finance apps with saved reports do.

Doing this before Follow-up B means every new section can be moved, hidden, and saved from its first day.

## Goals

- **Reorder** sections by dragging a handle in the section header, or with the keyboard. A ⋯ menu on each section also offers Move up and Move down.
- **Hide** a section from its ⋯ menu. Hidden sections collapse into one line at the bottom of the page, "2 hidden: Cash flow, Net worth · Show", and each one can be brought back.
- **Your layout:** with no saved report open, the page remembers your order, what's hidden, and each section's chart or table choice. It's stored on the server, so it follows you to every device.
- **Saved reports:**
  - **Save** names the current setup: period, filters, section order, hidden sections, and each section's view.
  - A **Saved reports ▾** menu beside the title lists them and opens one. The same menu has **Rename** and **Delete**.
  - When an open saved report is changed, the header shows **"Unsaved changes"** with **Update** and **Save as new**.
- **Period when saving:** a "Keep the current period" choice in the Save pop-up.
  - **Relative** ("this month", "this quarter", "this year") moves with the calendar. It is the default when the switch shows the current month, quarter, or year.
  - **Fixed** (for example "December 2026", or a custom range) never moves. It is the default for any past period and for custom dates.
  - The pop-up shows what the report will open to next time, for example "Opens to the current month" or "Always December 2026".

## Non-goals

- Choosing chart types per section beyond what each section already offers (Spending's views, chart or table), and new groupings.
- Customizing Home or any other page.
- Sharing saved reports with other people. v1 is single-user.
- Scheduled or emailed reports.
- Follow-up B's new sections.

## Anti-goals

- A layout that lives only in one browser.
- A saved report that breaks, or silently drops a section, when the app gains a section later.
- Losing changes without warning. Leaving or switching away from a saved report with unsaved changes asks first.
- Drag as the only way to reorder. Keyboard and menu paths must work too, and the order must never depend on color or position alone.

## Constraints

From CLAUDE.md:
- The API lives under `/api/v1/` and its TypeScript types are generated.
- Every query is scoped by `user_id`, parameterized, and run in a test against real Postgres.
- Schema changes go in new Flyway files: the next free number at build time, **V32** today on top of main's V31. If another branch takes V32 first, renumber this one before merging, as long as it hasn't run anywhere shared. Never edit a migration that has run. Its migration adds the indexes its queries need.
- The app works with no AI configured, and this feature uses no AI.
- Accessibility: keyboard use, visible focus, AA contrast.
- UI text lives in the feature's `text.ts`.
- Feature folders don't import each other.
- Never name another finance app in code, docs, or commits.

## Approaches

Storage is the same for every approach: a per-user default layout and a `saved_reports` table on the server. The approaches differ in how you rearrange and hide sections.

1. **Edit in place (picked by the maintainer).** Each section header gets a drag handle and a ⋯ menu (Move up, Move down, Hide). Hidden sections fold into a line at the bottom.
   - It changes the page where you see it.
   - It reuses the `@dnd-kit` drag-and-drop the Plan page already uses (ADR 0027), which gives keyboard reordering for free.
   - The cost is a little more in every section header.
2. **A "Customize" pop-up** listing sections with checkboxes and drag handles. The page stays clean, but you can't see the effect until you close it. Not picked.
3. **An edit mode** that turns handles on across the page. It's a mode you can forget you're in, and it needs the most code. Not picked.

Keeping the layout in the browser was ruled out because it must follow the user across devices.

## The design

### What a "report setup" is

One JSON shape, used both for the default layout and for each saved report:

```
{
  "sections": [ { "key": "spending", "hidden": false, "view": "bars" }, … ],   // in display order
  "period": { "kind": "relative", "unit": "month" }        // saved reports only
          | { "kind": "fixed", "range": "month:2026-12" } // or quarter:/year:/custom:from..to, as ReportRange accepts
  "filters": { "accounts": [...], "categories": [...], "merchants": [...] } // saved reports only
}
```

- **Section keys** are today's four: `cash_flow`, `spending`, `income_spending`, `net_worth`. The server owns the list of known keys, in default order.
- **Reconciling on read:** the server returns a setup with every known section in it.
  - A key it no longer knows is dropped.
  - A known key that's missing is appended at the end, not hidden.
  - That is how a saved report survives a new section.
- **`view`** is each section's own choice. Spending is `bars | donut | table`, as it is today (the month-by-month heatmap was removed Dec 22, 2026, so Bars is the group bars, top merchants, and the running total against the previous period, which replaced the monthly trend the same day). Net worth is `chart | by_type | table` (Dec 22, 2026; By type is the stacked groups with the net worth line on top, Chart is the line). The others are `chart | table`. An unknown view falls back to the section's default.
- **Validation:** the server checks the whole shape (known keys, no duplicates, valid views, a valid period, filter ids belonging to the user) and refuses anything else with a Problem Details error.
- **Filters** keep only ids and keys. An account id is checked against the user's accounts. An account that no longer exists is dropped on read, and the page says so ("1 filter no longer applies"). Closed and hidden accounts still exist, so they stay. Category and merchant keys are only checked to be well formed and are never dropped: merchants have no table, and a filter that matches nothing simply shows an empty report. *(Claude's call after the builder check.)*
- **Hidden sections are still computed.** The single `/api/v1/reports` response stays as it is, because all four sections together take well under the speed budget. Hiding is only on screen. *(Claude's call.)*
- **The rank line** at the top is not a section. It stays first and can't be moved or hidden.

### Backend

- **Package:** `reports` (or `reports.saved` if `ModularityTest` prefers it), with a controller, service, repository, and records.
- **V32 migration:**
  - `report_layouts(user_id uuid primary key references users, setup jsonb not null, updated_at timestamptz not null)`.
  - `saved_reports(id uuid primary key, user_id uuid not null references users, name text not null, setup jsonb not null, created_at, updated_at)`, with `unique (user_id, lower(name))` and an index on `(user_id, lower(name))` for listing by name.
  - Grants follow ADR 0015.
- **Endpoints:**
  - `GET /api/v1/reports/layout` returns the default layout, or the default order if none is saved. `PUT /api/v1/reports/layout` replaces it.
  - `GET /api/v1/reports/saved` lists `{id, name, updatedAt}` by name. `POST /api/v1/reports/saved` creates one, given `{name, setup}`.
  - `GET /api/v1/reports/saved/{id}` returns `{id, name, setup}`, reconciled.
  - `PUT /api/v1/reports/saved/{id}` updates the setup and/or name. `DELETE /api/v1/reports/saved/{id}` deletes one.
- **Rules:**
  - A name is 1–60 characters after trimming, and unique per user ignoring case. A clash returns a `409` Problem Details error with a clear message ("You already have a report called 'Monthly check-in'").
  - There's a cap of 50 saved reports per user, so the list stays usable.
- **Relative periods** resolve on the server against the user's today, in their time zone, through the existing `ReportRange` rules. "This month" becomes the current month, which ends today.

### Frontend

- **URL and saved setup** *(Claude's call after the builder check)*:
  - **The URL always shows the current period, filters, and Spending view.** It does today, and it keeps doing so, so bookmarks and reloads keep working.
  - **Opening a saved report** from the menu navigates to `/reports?report=<id>&…`, with that report's period, filters, and Spending view written into the URL. The report's section order, hidden sections, and the other sections' views are applied in memory.
  - **Changes on an open report** (a period step, a filter, a view) update the URL as usual. Reloading keeps them.
  - **"Unsaved changes"** compares the current state (URL plus in-memory layout) with the stored setup, using a relative period's resolved range. A pasted URL like `?report=X&period=…` that differs from what's stored therefore opens with "Unsaved changes", and the URL wins.
  - **Without `report`**, the default layout supplies the order, the hidden sections, and the views. A Spending view in the URL overrides the layout's when present; Bars stays the default.
- **Header:** the title and subtitle, then **Saved reports ▾**, **Save**, and **Print** on the right. With a saved report open, its name shows under the title, plus "Unsaved changes" with **Update** and **Save as new** when it differs from what's stored.
- **Section header:**
  - a drag handle (⠿, named "Move Spending");
  - the title;
  - the existing Chart/Table switch and CSV link;
  - a ⋯ menu with Move up, Move down, and Hide section. Move up is disabled on the first section and Move down on the last.
- **Drag:** `@dnd-kit/sortable`, with a pointer sensor and a keyboard sensor (Space to pick up, arrows to move, Space to drop), and its announcements in `text.ts` ("Picked up Spending. Position 2 of 4.").
- **Hidden line:** "2 hidden: Cash flow, Net worth" with a **Show** menu that brings each one back at its old position. If every section is hidden, the page shows that line and an empty-state sentence.
- **Saving the default layout:** with no saved report open, every reorder, hide, show, or view change is saved to `/layout` straight away, debounced so a drag sends one request. A failed save shows a quiet inline error with Retry, and the change stays on screen.
- **Save pop-up:** a name field, the period choice with its "Opens to …" line, and a **Save** button. It uses the standard pop-up (× close, Enter to save).
- **Saved reports menu:**
  - each saved report, the open one checked;
  - "Reports (your layout)" at the top, which returns to the default;
  - **Rename** and **Delete** for the open report. Delete asks for confirmation in the standard confirm pop-up.
- **Unsaved changes:** switching reports or leaving the page with unsaved changes asks "Leave without saving?" (Save / Leave). Closing the browser tab uses the browser's own prompt.
- **Print:** prints the current order and skips hidden sections. The printed title adds the saved report's name.
- **CSV:** unchanged, one export per section.

### Tests

These are test-first, because they protect user data and the API contract:
- The repository: SQL against real Postgres, including scoping by `user_id` (another user's reports are invisible and can't be updated or deleted) and the name clash ignoring case.
- Setup validation and reconciliation as a pure class:
  - unknown keys are dropped;
  - missing keys are appended;
  - duplicates and bad views are refused;
  - a filter on a deleted account is dropped.
- Relative vs fixed period resolution, including the user's today in their time zone.
- The frontend:
  - reordering by the menu and by the keyboard sensor;
  - hide and show;
  - the default layout saving after a change;
  - "Unsaved changes" appearing and clearing;
  - Update vs Save as new;
  - the leave-without-saving prompt;
  - a saved report opening its period, filters, and views.

There are no layout tests.

### Docs

- `docs/design.md`, Reports section: reordering, hiding, your layout, and saved reports.
- A short ADR only if storing the setup as JSON needs defending. It does: one `jsonb` column instead of child tables. Record it as **ADR 0029**.

## Left to the builder

- Exact icons; the ⋯ menu's component (reuse the app's existing menu).
- The debounce interval.
- Whether reconciliation runs in the repository or the service.
- Test structure, within CLAUDE.md.
