# Reports, recaps, and tags

Decided Dec 13, 2026. Status: built. Recaps, the last part, were built Dec 30, 2026 (see the update notes below).

Builds on "Reports and monthly and yearly recaps" (Dec 12) and "Your financial rank in reports"
(Dec 13) in `docs/design.md`. Where this document and those sections differ, this document is the
newer decision for the first Reports milestone; the design doc is updated to match.

## Why

Reports are now the app's main feature: the reason to open it on an ordinary day. Ranks stay the
game and the headline of the climb, but what people most often ask a finance app for is a look
back at their own money: where it went, whether they saved, how net worth changed, and a
year-in-review they would actually read. The app already holds categorized transactions, daily
snapshots, and monthly totals, so it can answer those without anyone re-entering numbers.

Tags are the most requested addition to categories in other apps' communities. The maintainer's
own use: tagging expenses that belong to an ongoing project, to see what the project costs month
by month and in total, across whatever categories its spending falls in.

## Goals

- A **Reports** page in the sidebar, between Plan and Money, with a date range and filters by
  account, category, merchant, and tag:
  - **Cash flow:** income flowing to spending, investing, and savings, as a Sankey diagram.
  - **Spending:** by category and by merchant, as a month-by-category table (heatmap) plus a
    trend, with the period compared against the previous period and the 12-month average.
  - **Income vs spending over time,** with the savings rate per month.
  - **Net worth over time** by type (cash, investments, property, debt), and its change in the
    period per type.
  - A data table behind every chart, and CSV export of every report.
- **Monthly recap** for any complete month and **yearly recap** for any complete year, opened from
  the Reports page, computed when opened.
- **Rank at the top** of the Reports page and both recaps: your current rank, and the ranks earned
  (or lost) during the period.
- **Tags** with the features other apps share: create, rename, color, merge, delete; any number
  per transaction or split line; a picker with search and create-on-the-spot; bulk tagging;
  "Always do this for…" rules that add tags; a tag filter (with "Untagged") on every transaction
  list and on Reports; and a page for each tag.
- Pages under 500 ms against the full demo seed (10 years, ~50,000 transactions) in 1 GB of RAM.

## Non-goals (this milestone)

These wait for the data they need, and are added to Reports when it arrives:

- **Peer percentiles** (income, net worth, "about 1 in N", share who reached your rank): need
  `peer_benchmarks` from How you compare (v2).
- **New or changed recurring charges** in the monthly recap: needs recurring detection (Money
  screen, v2).
- **Net worth change split into what you added vs market moves:** needs contribution data
  (investment tracking, 6b). Until then the change is shown per type.
- **Recap delivery** as an inbox item on the 1st or in early January: needs the inbox (M7). Until
  then a recap is opened, not delivered.
- **AI narration** of recaps and "ask anything" over reports: Ask (AI) milestone. Report functions
  are built so the AI can call them later.
- **Budgets or targets per tag, tag groups, a "reimbursed" status:** not standard in other apps;
  budgets are designed once, with the Money screen in v2.
- **A PDF library.** Recaps get a print stylesheet; the browser's "Save as PDF" makes the PDF.

## Anti-goals (a failure even if it works)

- A report and a recap (or a report and a rank) disagreeing about the same number for the same
  period. One set of report functions feeds every surface.
- A tag changing any number outside tag views. Tags never decide what is spending or income, and
  never touch ranks, the plan, or monthly totals. Categories and transfer matching decide that.
- Reports that count transfers or pending transactions as spending, count refunds as income, or
  bucket dates in the server's time zone.
- The AI computing a report number.
- A report page that sums all of history per request for an unfiltered view.

## Constraints from the project

- Money is `BigDecimal` / `numeric(14,2)`; the API is under `/api/v1/` with generated TypeScript
  types; errors are Problem Details.
- Every query is scoped to `user_id` and parameterized; every SQL statement runs in a test against
  real Postgres; report math that feeds money gets `@JdbcTest` coverage.
- Spending rules are the existing ones: transfers (matched) and the Transfers group are never
  spending or income; pending never counts; refunds are negative spending in their category;
  uncategorized money out counts as spending under Uncategorized; income is every Income-group
  category, with interest, dividends, and tax refunds each shown as its own source (unlike free
  money, which leaves those three out; decided Dec 21, 2026); accounts outside the home currency are left out, exactly as
  `monthly_totals` leaves them out, until currency support (M8).
- Transaction dates are already local dates in the user's time zone; "this month", "last month",
  and "YTD" are computed from today in the user's time zone (inject a `Clock`).
- A data table behind every chart, color never the only signal, money and dates via `Intl`, UI
  text in one place per feature.
- Spring Modulith boundaries: `reports` reads other features only through their exposed APIs.

## Approaches considered (the data side)

How reports get totals filtered by any mix of account, category, merchant, and tag over any range
up to 10 years, in under 500 ms:

- **A. Hybrid (chosen).** Unfiltered (or category-only) views read the months wholly inside the
  range from `monthly_totals`, and sum only the in-range days of a partly covered first or last
  month (including the current month) from transactions. Views filtered by account, merchant, or
  tag sum only the transactions in range through indexes. Two code paths that must agree, proven
  by a test that runs both on the same data (ADR 0028).
- **B. A wider rollup table** (month × account × category × merchant, plus one for tags). Every
  report reads a rollup, but every write path (recategorize, tag, transfer match, pending posts,
  import) must maintain it, and with merchants in the key it is nearly as large as `transactions`.
  Rejected: much more write-side risk for little read-side gain.
- **C. Query transactions for everything.** Simplest, but sums all of history for the 10-year
  views and yearly recaps. Rejected by the speed rule.

Chosen by the maintainer: **A**. CLAUDE.md's speed rule gains one line: a filtered query over an
indexed date range is allowed; unfiltered views still read precomputed totals or snapshots.

## Decided in conversation

- **Placement:** the next milestone after M5a, before M5b. Reports is the app's main feature;
  `docs/design.md` records that and the roadmap moves it up.
- **Sidebar:** Home, Plan, **Reports**, Money, Accounts, Ranks.
- **First milestone scope:** only what today's data supports (Goals above); the rest waits for its
  data (Non-goals above).
- **Recaps are always current:** computed when opened from the same functions as the Reports page,
  so a later recategorization shows up in past recaps. Nothing is stored per recap.
- **PDF:** print stylesheet for recaps, no library.
- **Tags:** the standard set above, shaped for an ongoing project; tags never change any other
  number; no tag budgets until v2.
- **Data approach:** A (hybrid).
- **Filters apply everywhere (except Net worth)**, as Monarch does; income is whatever matches, so
  a project's own income shows. Empty income shows one line, not an empty chart.
- **Charts:** Recharts 3.11 (already a dependency) including its Sankey; no new chart library.

## The design

### Reports page

- **Route** `/reports`, sidebar item with a chart icon. Phone width: same order in the menu.
- **Header:** rank card (current rank badge; "Earned Gold on Mar 4" / "Dropped to Silver on …"
  for changes inside the range, from `rank_history`), then the range picker and filters.
- **Range:** This month, Last month, Year to date, Last 12 months, a calendar year, Custom (any two
  dates). Default: Last 12 months. Previous period = the same length immediately before.
- **Filters:** accounts, categories (pick a group or single categories), merchants (search), tags
  (with "Untagged"). Range and filters live in the URL so a view can be bookmarked and reloaded.
- **What filters do (decided Dec 13, following Monarch):** every filter applies to every section
  except Net worth, and income is whatever income matches. A tagged project that sold something
  shows that sale as income, with its savings rate and cash flow. When no matching transaction is
  income, Cash flow and Income vs spending each show one line ("No income matches these filters")
  instead of an empty chart. With an account filter, transfers between your own accounts still
  never count, even when one side is outside the filter. Net worth ignores filters and says so in
  a line when any are on.
- **Sections, top to bottom:** Cash flow, Spending, Income vs spending, Net worth. Each has a
  "Table" toggle that swaps the chart for its data table, and "Export CSV".
- **Cash flow (Sankey):** Income (by income category) on the left; on the right, spending by
  category group, Invested, and Kept in cash. Clicking a node filters the page to it. Table: each flow
  and amount. (Builder-check calls, Dec 13:)
  - **Invested** = the measure ranks already use (`RankFactsRepository.investedByDay`): outflows
    categorized `transfer.investment` from an account that isn't investment, retirement, or HSA,
    in the range. Income and spending still come from `monthly_totals` on unfiltered
    ranges; Invested is a query over transfer rows only (a few per month, an indexed subset), which
    counts as a filtered query under the speed rule. No new rollup. A line under the chart says
    payroll contributions (a 401(k) taken from pay) aren't shown, since they never arrive as
    transfers.
  - **Kept in cash** = income − spending − invested (what stayed in checking and savings).
    Transfers to a cash savings account are not a flow; that money is part of Kept in cash.
    "Saved" means income − spending (invested plus kept), which is what the savings rate uses.
    The section reads "You saved $2,000 (33%): $1,500 invested, $500 kept in cash."
  - When Kept in cash would be negative (spending plus investing exceed income), a "From savings" node
    on the left supplies the difference and Kept in cash is not drawn.
- **Spending:** totals by category group (expandable to categories) and by merchant (top 20, then
  "Other"), each with this period, previous period, change, and the 12-month average. A heatmap of
  months × category groups (cell shade plus the printed amount, so color isn't the only signal) and
  a monthly trend line.
- **Income vs spending:** monthly bars of income and spending with the savings rate per month,
  where savings rate = (income − spending) ÷ income, shown as "—" for a month with no income.
- **Net worth:** stacked area by type over the range from daily snapshots (sampled monthly for
  ranges over a year, as Home's chart does), plus the change in the range per type. Filters don't
  apply. The types are
  Home's four cards, with the same account mapping (Cash, Investments, Liabilities, Property), so
  the numbers always match Home. Liabilities shows its net change (paydown minus new borrowing),
  labeled "Debt paid down" when it fell and "New debt" when it rose. (Builder-check call.)
- **Drill-down:** any total opens the matching transactions in a server-paginated, virtualized
  list, reusing Account detail's row (category, tags, inline changes).

### Monthly recap

> **Updated Dec 30, 2026, when recaps were built.** This note wins where it differs from the two
> sections below; `docs/design.md` has the full rules.
>
> - A **Recaps** link in the Reports header opens the list at `/reports/recaps`. It isn't a tab.
> - The yearly heatmap became two sections: spending by category group against the year before
>   (Bars | Table), and income, spending, and savings rate by month (Chart | Table) with the best
>   and lowest months named. Both print their chart and their table.
> - Year to date compares with the same days last year.
> - Everything is computed live from the report's functions, with no new tables.
> - Print keeps a section whole on a page instead of breaking after every one.

For one complete month, from a "Recaps" list on the Reports page (newest first, back to the
first month with data). Contents, all computed from the report functions:

- Rank at the top: rank at month end and changes during the month (from `rank_history`). "Plan
  steps finished" waits: plan steps are computed live and nothing records when one finished, so
  it needs a step-completion history first (a later addition, no backfill). (Builder-check call.)
- Income, spending, and savings rate, each vs last month and vs the 12-month average.
- Net worth at month end and its change per type.
- Top 5 spending categories, and the 5 biggest changes vs the 12-month average.
- The 10 largest transactions (spending, by absolute amount).
- Tags with spending this month, with totals.

### Yearly recap

For any complete calendar year (the current year shows as "Year to date" once it has a complete
month, labeled as such):

- Rank at the top: rank on Dec 31, ranks earned and lost during the year with dates.
- Net worth Jan 1 to Dec 31 and the change per type.
- Total income, spending, and savings rate; vs the previous year when it has data.
- Spending by category group per month (the heatmap) and best and worst months by savings rate.
- Progress toward Legend: counted assets ÷ yearly spending, as "years of spending covered", at the
  start and end of the year. Computed the way the rank replay treats past days: balances and
  spending as of that date, with today's account settings and today's definitions. `ranks`
  exposes a Legend measure that takes a date, and is test-first like the rest of `ranks`.
  (Builder-check call.)
- Top tags by total.

Both recaps have a print stylesheet (one column, no sidebar, no buttons, page breaks between
sections) and CSV export of their tables.

### Tags

> **Updated Dec 30, 2026, when tags were built.** Households (ADR 0030, Dec 22, 2026) came after
> this design, so where the two differ, this note wins:
>
> - **The household owns tags, not a person.** Read `user_id` below as `household_id`: names are
>   unique per household ignoring case, the index is `transaction_tags (household_id, tag_id,
>   transaction_id)`, and all four tag tables have row-level security (`V53__tags.sql`).
> - **Private accounts don't leak.** Tags and tag rules apply across shared and private accounts,
>   but counts (Settings → Tags, the merge and delete confirmations), totals, and lists cover only
>   accounts the viewer can see, and tagging someone else's private transaction answers 404. A
>   delete or merge still applies to the whole household, so it can touch rows the count leaves out.
> - **Guests look but don't change:** they can see tags, filter by them, and open tag pages.
> - **A tag removed by hand** is stored in `transaction_tag_removals`, which rules check.
> - **A rule with no category** (`category_rules.category_id` is now nullable) only adds tags.
> - **Moving an account** to another household maps its tags to that household's tags by name and
>   drops its removals; rules stay behind.
> - **Packages:** tags live in `categories`; the tag page's totals live in `reports`
>   (`GET /api/v1/reports/tags/{id}`, and `.csv`). The shared picker and chips are in the
>   frontend's `components/`.

- **Data:** `tags` (id, user_id, name, color, created_at; unique per user on lower(name)) and
  `transaction_tags` (transaction_id, tag_id, user_id, source `user` or `rule`; primary key
  transaction_id + tag_id; index on user_id, tag_id). Rules: `category_rule_tags` (rule_id,
  tag_id), so "Always do this for [merchant]" can set a category, add tags, or both.
- **Which row carries tags:** the row that counts. No code path splits a transaction yet (the
  split screen is M8), so this milestone tags transaction rows and the tag queries follow the same
  "row that counts" rule as `monthly_totals`. The M8 plan adds: splitting copies the parent's tags
  onto each line, and Account detail shows the lines' tags. (Builder-check call.)
- **Managing (Settings → Tags):** list with counts; create, rename, recolor (from a fixed palette
  with AA contrast in both themes), merge (A into B: every A becomes B, A is deleted), delete (with
  a confirm naming how many transactions lose it). Names are unique per user, case-insensitively.
- **Tagging:** a tag picker on each transaction row (type to search, Enter creates), shown as
  chips with name and color. Multi-select rows on Account detail and in Reports drill-downs to add
  or remove a tag in bulk.
- **Rules:** a rule's tags are added when it applies (on sync and when the rule is saved, to past
  transactions from that merchant). A rule never removes tags, and a tag removed by hand from a
  transaction is not re-added by the rule (store that removal, or skip rows whose tags were set
  by the user — builder's call, tested).
- **Filtering:** every transaction list accepts a tag filter, including "Untagged".
- **Tag page** (`/reports/tags/:id`): total this month, this year, and since the first tagged
  transaction; monthly trend; by category and by merchant; the tagged transactions; CSV export.
  It is the Reports page with the tag filter set, plus the since-first total, so it reuses the same
  functions.
- **Tags never change numbers elsewhere,** and tagged transfers or pending transactions still don't
  count as spending in tag totals.

### API (sketch; the builder settles names)

- `GET /api/v1/reports/{cash-flow|spending|income-spending|net-worth}` with `from`, `to`,
  `accountId[]`, `categoryId[]`, `merchantKey[]`, `tagId[]` (and `untagged`). The same with
  `Accept: text/csv` returns the CSV.
- `GET /api/v1/reports/recaps`, `GET /api/v1/reports/recaps/monthly/{yyyy-MM}`,
  `GET /api/v1/reports/recaps/yearly/{yyyy}`.
- `GET|POST /api/v1/tags`, `PATCH|DELETE /api/v1/tags/{id}`, `POST /api/v1/tags/{id}/merge`,
  `PUT /api/v1/transactions/{id}/tags`, `POST /api/v1/transactions/tags` (bulk add/remove).

### Speed

- The full-size demo test prints query plans for the slowest cases: 10-year unfiltered spending
  (must read `monthly_totals` for its whole months), 10-year spending filtered by one merchant, and
  one tag's since-first total. Each report endpoint returns in under 500 ms on that data. Top
  merchants is an indexed range scan of the selected range even unfiltered (`monthly_totals` has
  no merchant column); ADR 0028 records its measured worst case.
- New indexes: `transaction_tags (user_id, tag_id)`, and whatever the plans show the filtered
  paths need (likely `(user_id, account_id, date)` coverage).

### Tests that matter (TDD)

- Report money math: cash-flow balancing (including spending > income), savings rate, period
  comparisons, 12-month average, per-type net worth change.
- The two paths agree: the same unfiltered whole-month range totals the same from
  `monthly_totals` and from transactions, on seeded data with transfers, pending, refunds, splits,
  uncategorized, and an other-currency account.
- Range math in the user's time zone (month boundaries, YTD, previous period).
- Tags: rules add but never remove; hand-removed tags stay removed; merge and delete; tag totals
  exclude transfers and pending; "Untagged" filter.
- Every new SQL statement against real Postgres.

## Left to the builder

- Package layout: new `reports` and `tags` backend packages (with matching frontend features), or
  tags inside `categories`; how `reports` reaches `categories`, `networth`, and `ranks` through
  their exposed APIs so `ModularityTest` stays green. The tag picker lives in shared
  `components/` since Account detail and Reports both use it.
- Exact chart styling, following the design tokens and the dataviz guidance; there is no mockup
  for Reports, so the frontend-design skill applies to the page.
- How "hand-removed tag stays removed" is stored.
- Splitting the milestone into plan parts (likely Reports page, then recaps, then tags).
