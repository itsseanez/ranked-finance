# How You Compare, part 2 (5C-2): Peer Stats on Reports and Home

**Date:** Dec 24, 2026
**Status:** Draft for approval. Everything automatic after joining (reference person picked by the app, setting removed) and About you shared inside the household and every view shown only when its field is used (maintainer, Dec 24, 2026). Savings yes/no and debt-to-income with an income-before-tax input added Dec 24, 2026 (maintainer). Builder check done Dec 24, 2026; its four questions are settled below as Claude's calls (insurance and health, card balance, one-person households with private accounts, home equity lines).
**Builds on:** [How You Compare (5C)](2026-12-22-how-you-compare-design.md) (PR #78), [Reports layout and saved reports](2026-12-22-reports-layout-and-saved-reports-design.md). 5C named "spending by category vs peers" as 5C-2; this design is 5C-2, widened to every peer statistic the public surveys can support.

## Intent and why

The maintainer wants Reports to be as descriptive as Status Money's "compare to people like you": every statistic a user would want to know about how their household stands, shown by default from the first sign-in, and every piece movable and hideable because Reports is customizable. 5C put the rank rarity, a net worth percentile, and an income percentile on the Ranks page; Reports got one rarity line. This adds spending, debt, savings and assets comparisons, a scorecard that summarizes all of them, and a Home card.

Status compares users against other users' live data. Ranked Finance compares against public surveys processed offline (5C's pipeline), so nothing about a household ever leaves its install. The cost is that peer numbers refresh about yearly, not live.

## Goals

- **Reports:** a new **How you compare** scorecard section, new **Debt** and **Savings & assets** sections, and a peer comparison inside the existing **Spending**, **Income vs spending**, and **Net worth** sections. Every piece is its own movable, hideable part of the layout and is shown by default.
- **Home:** one **How you compare** card (Home's layout is fixed until customizable Home ships after 1.0; then it becomes a movable card like the others).
- **Pipeline:** add the **BLS Consumer Expenditure Survey (CE)** public-use microdata for spending, and extend the **SCF** step to debts and assets by type.
- **API:** `GET /api/v1/peers` gains the new statistics (additive fields only, so v1 is unchanged for existing clients).

## Non-goals

- **Credit score.** No public survey we use has it, and the app doesn't track it.
- **A peer savings rate as a percentage.** CE's after-tax income counts pay before 401(k) and health premiums, CE spending counts retirement and Social Security contributions while leaving out loan principal, and BLS warns that CE under-reports income. Savings is compared as a yes/no instead (below; maintainer, Dec 24, 2026).
- Peer numbers for Canada (U.S. data only, as in 5C).
- Percentile movement over a year (waits for the yearly recap, as in 5C).
- Customizable Home itself (after 1.0, design.md).
- Changing the app's spending categories. They follow money leaving a bank account, which is what providers see and what budgeting needs; CE's are built for a different definition of spending (below).

## Anti-goals (a failure even if it works)

Every 5C anti-goal holds (one survey per number and named, never multiply percentages, never compare unlike things, nothing the AI computes, no silent group change). Added here:

- **A spending comparison that looks bad or good because of a definition gap.** Mortgage principal, car loan principal, and unmatched categories (General merchandise, Cash and ATM, Sent to people, Uncategorized) must never be compared against CE groups that define spending differently. What isn't compared is said, with its amount.
- **Calling a mean "typical."** CE spending numbers are averages; the UI says "average." Medians are "typical."
- **A comparison that changes with the report's filters in a way the user can't see.** Peer pieces say what period and accounts they use.

## Constraints

- Every CLAUDE.md rule and every 5C constraint holds: money as `BigDecimal` / `numeric(14,2)`, `/api/v1/`, generated API types, household-scoped queries with RLS, pages under 500 ms with the demo seed, every SQL statement run against real Postgres in a test, a data table behind every chart, color never the only signal, UI text in each feature's text file, Intl formatting.
- **CE licensing:** BLS public-use microdata is public domain; cite the BLS. Only derived tables are committed; raw files stay in the git-ignored `tools/peer-data/raw/`.
- **CE edition** (builder confirms on the BLS site): the latest PUMD release, expected **CE 2025** (released Sept 2026). The Interview Survey's quarterly family files (FMLI) carry per-quarter summary expenditure variables and demographics; the detailed expenditure files (MTBI) carry UCC-level amounts.
- **The Reports layout rules hold** (layout spec): the server owns the list of section keys and their default order; a saved layout or report missing a known key gets it appended at the end; unknown keys are dropped; hidden sections are hidden on screen only.
- **The 5C account rule holds:** peer figures come from the household's **shared accounts** (the same money the household rank uses), and the comparison group comes from the reference person, exactly as in 5C. *(Claude's call to keep it for a one-person household too, so the rank, the net worth card, and the new stats always describe the same money.)*

## Approaches (chosen with the maintainer, Dec 24, 2026)

1. **One big "How you compare" section** holding every statistic. Simplest, but it can only be shown or hidden as a whole, against Reports' customizability. Not chosen.
2. **A scorecard section plus peer comparisons in the related sections, and new Debt and Savings & assets sections** — every piece movable and hideable, all on by default. **Chosen** (maintainer, Dec 24, 2026).
3. **A separate comparison page.** Pulls the stats away from the household's own numbers and away from Reports. Not chosen.

**Why CE rather than reusing an existing source for spending:** SCF 2025 has one recall question for total spending (`TOTSPENDNH`) and no categories; SIPP and CPS have none. CE is the only public U.S. survey of spending by category.

## Decisions

Each is the maintainer's unless marked "Claude's call."

### About you is shared inside the household (maintainer, Dec 24, 2026)

- **Reverses 5C's owner-only rule.** A household exists because its people trust each other with their finances, so each person's About you (birth year, sex, living situation, and the new income before tax) is visible to everyone in the same household: admins, members, and guests. Only its owner edits it. Nobody outside the household sees it, and the AI still gets only the group name (5C, unchanged).
- **Every About you field stays optional,** and a view that needs a field appears only once it's filled in (no prompts or empty rows).
- **Where others see it** (maintainer, Dec 24, 2026): on Settings → Household's People list, hovering over a person (their avatar or name) opens a small card with their About you: age, sex, living situation, and income before tax, only the fields they filled in (a person with none shows "Hasn't added About you"). Keyboard focus on the row opens the same card and Escape closes it; on a phone, tapping the person opens it (hover doesn't exist there). The card isn't shown on your own row; your own is in Settings → Profile. *(Claude's calls: focus, tap, and the empty-state line, for keyboard and phone users.)* The Ranks page's group chip names the reference person ("Couples, 35–44 · based on Alex").
- **Docs:** design.md's About you privacy line and 5C's anti-goal change with it.

### Everything automatic after joining (maintainer, Dec 24, 2026)

- **Each person builds their own About you** once, after joining; the app does the rest. Nothing is set at the household level.
- **The reference person is picked automatically:** the oldest admin or member with a birth year (ties: the longest-standing). **The admin's reference-person setting from 5C is removed** (Settings → Household field, `referenceUserId` in the household settings API, and `households.reference_user_id` dropped in a new migration; the API change is a removal of an optional field the app alone uses, recorded in the PR). With no birth year from anyone, the household compares with all U.S. households, named, as in 5C.
- **Couple or single:** a couple when the reference person lives with a partner, or when two admins or members both say they live with a partner; otherwise single, with the reference person's sex as in 5C.
- **It follows changes on its own:** age bands roll over with birthdays (household time zone), and joining, leaving, a role change, or an About you edit changes the group the next time it's read. 5C's one-time "Your comparison group is now…" line announces any change.
- **No prompts for empty fields:** 5C's "Add your age to compare with households like yours" line on Ranks is removed, since every view appears only when its field is used and the page already names the group it used. *(Claude's call, recommended to the maintainer.)*

### What the comparisons measure (Claude's calls)

- **Peer pieces don't follow the report's period or filters.** Survey figures are yearly, so every peer comparison uses the household's **last 12 complete months** for flows (spending, income) and **today's balances** for stocks (debts, assets, net worth), from shared accounts. With 3–11 complete months, flows are annualized and say "based on N months" (5C's income rule); with fewer than 3, flow comparisons are hidden with a one-line reason.
- **Every peer piece carries a small caption:** "Household · last 12 months · shared accounts" (or "· today" for balances) and the group ("Couples, 35–44"). So when the report is set to March or to one account, it is plain that the peer piece isn't.
- **Just me and filters:** the scorecard and the Debt and Savings & assets sections are household-level and show in every view. The peer comparison **inside** Spending, Income vs spending, and Net worth shows only when the report is in the Household view (or the household has one person **and no private accounts**; *Claude's call*: a one-person household's Reports includes private accounts while peer figures use shared ones, so with a private account the two would describe different money) with no account, merchant, or tag filter; otherwise that part collapses to one line, "Peer comparison shows for the whole household with no filters," so the section's own numbers and the peer numbers never describe different money side by side.
- **Canada:** every peer piece shows 5C's one line ("Comparison data covers the U.S. only for now"); the Debt and Savings & assets sections still show the household's own numbers. A non-USD home currency hides dollar comparisons, as in 5C.

### Spending vs peers (CE)

- **The statistic is the group's average monthly spending** (CE's annual mean ÷ 12, CPI-U adjusted to the same month as 5C's other figures). Averages are what BLS publishes and are stable for categories many households spend nothing on in a given quarter (a median would often be $0). The UI says "average households like yours." *(Claude's call.)*
- **A CE couple** is a consumer unit whose reference person has a spouse or unmarried partner in it, with or without children or other relatives, matching 5C's "with a partner"; everyone else is single. *(Claude's call.)*
- **Groups from CE microdata, same as 5C:** age band × couple / single man / single woman from the CE reference person's age, sex, and family type, with 5C's fallbacks (singles of both sexes → the age band → all U.S. households) when fewer than **200** consumer units are in a group. *(Claude's call: reuse 5C's percentile threshold.)*
- **Only groups whose definitions match are compared.** The app's categories map onto these comparison groups (builder confirms each against CE's UCC lists and records it in METHODS.md, like 5C's SCF variables):

| Comparison group | App categories | CE (intent) |
| --- | --- | --- |
| Groceries | Groceries | Food at home |
| Eating out | Restaurants, Coffee | Food away from home |
| Alcohol | Bars and alcohol | Alcoholic beverages |
| Rent | Rent | Rented dwellings (rent paid); **renters only** on both sides |
| Utilities | Electricity and gas, Water, Phone, Internet and cable, Other utilities | Utilities, fuels, public services, plus internet/cable wherever CE files them |
| Gas | Gas | Gasoline and motor oil |
| Car upkeep and fees | Car maintenance, Parking and tolls | Vehicle maintenance and repairs; rental, leases, licenses, other charges |
| Getting around | Transit, Rideshare and taxis, Flights | Public and other transportation |
| Car and home insurance | Auto, Home and renters | Vehicle insurance; homeowners and renters insurance (where separable) |
| Health care (out of pocket) | Doctor and hospital, Dental and vision | Medical services; caveat line: "Spending paid from an FSA or HSA you haven't linked isn't counted on your side" |
| Clothing | Clothing | Apparel and services |
| Entertainment | Streaming and subscriptions, Events and activities, Hobbies and games, Gym and fitness | Entertainment (fees, admissions, audio/visual services, hobbies) |
| Childcare and education | Childcare, Education | Child care; education; same caveat for a dependent-care FSA |
| Giving | Donations, Gifts | Cash contributions |
| Travel lodging | Lodging | Other lodging |

The CE Interview leaves out what BLS collects only in its Diary, so these app categories aren't compared (ruling, Dec 24, 2026; evidence in tools/peer-data/METHODS.md): **Pharmacy** (no nonprescription drugs, so health spending ran 14% under BLS's published figure; medical services alone match), **Home goods** and **Electronics** (no small housewares or household equipment; 24% under), **Pets** (no pet food), and **Hair and beauty** (no personal care products).

- **Not compared, and said with their amount:** Mortgage, HOA dues, Home maintenance, Property tax (CE counts owners' housing as interest, taxes, and upkeep, not the payment; *Claude's call: leave owners' housing out entirely rather than half-match it*), Car payment (CE counts the car's price when bought, not loan payments), **Health, Life, and Other insurance** (most premiums are taken from pay before it reaches the bank, so the app sees only part of them; *Claude's call, Dec 24, after the builder check*), Pharmacy, Home goods, Electronics, Pets, Hair and beauty (the CE Interview misses part of each; see the note under the table), Debt payments, Taxes and government, General merchandise, Other services, Cash and ATM, Sent to people, Other travel, Uncategorized. The section says, for example, "$1,840/mo isn't compared (mortgage, car payment, general merchandise, cash, and others) because the survey counts it differently."
- **Categories added later** (custom categories, M8) are not compared until mapped. *(Claude's call.)*
- **Total:** "Compared spending" is the sum of the compared groups on both sides, never all spending. If a group in the table above has no CE match after the builder's mapping, it moves to "not compared."
- **Spending section's peer part** (view-independent; Bars, Donut, and Table keep their own content): a paired bar per comparison group, yours and the average, largest of yours first, with the difference ("$120 more"), and a table behind it; then the not-compared line. Colors aren't the only signal (labels and the table).

### Debt vs peers (SCF)

New **Debt** section (section key `debt`; Claude's call on the name and key).

- **Rows by type, matching the app's debt types** (design.md: card, mortgage, auto loan, student loan, other): **Credit cards**, **Car loans**, **Student loans**, **Mortgage** (primary residence, **including home equity lines and loans**, because the app files a home equity line under its mortgage type; the pipeline folds SCF's HELOC balances into this row to match; *Claude's call*), **Other debt** (other lines of credit and installment loans; investment-property loans count here, as in 5C's Platinum rule). Builder maps SCF variables in METHODS.md.
- **A credit card's balance is the carried balance, as ranks count it** (*Claude's call*): SCF's `CCBAL` is what's left after the last payment, so a card paid in full counts as $0 on the app's side (the ranks package's pays-in-full / carries-a-balance facts, read through its public API), never the current statement balance.
- **Per row:** your balance today; "X% of [group] carry this" (weighted share with a balance > 0); "typical balance for those who do: $Y" (weighted median among holders). A row for a debt you don't have still shows the peer share ("You don't carry one; 38% of couples 35–44 do").
- **Total debt:** your total vs the group's percentile cut points over **all** households (including those with no debt). Display: "Less debt than about X% of [group]" when your total is below the median, "more debt than about X%" above it; zero debt reads "No debt, like X% of [group]." *(Claude's call on wording; lower is better here, so the direction flips from net worth.)*
- A data table behind the rows; no chart required beyond the per-row comparison.

### Debt-to-income with income before tax (SCF; maintainer, Dec 24, 2026)

- **New optional About you field: your yearly income before tax** (per person, beside birth year, sex, and living situation). SCF records gross household income, so the app asks for the same thing instead of estimating it from deposits. Help text: "Before taxes and payroll deductions. If your partner isn't in this household, include their income too."
- **The household's income before tax** is the sum of whatever its admins and members have entered (guests own no money in it). The ratio rows appear as soon as anyone has entered theirs and say whose income is included: "Based on Alex's income; Sam hasn't added theirs." (Maintainer, Dec 24, 2026.)
- **Rows it unlocks** (in the Debt section and on the scorecard):
  - **Debt-to-income:** total debt today (the Debt section's total) ÷ gross income, vs SCF's debt-to-income percentile cut points (`DEBT2INC` or its components; builder confirms). Lower is better; same less/more wording as total debt.
  - **Debt payments to income:** the last 12 complete months of debt payments from shared accounts (Mortgage, Car payment, Student loan payment, Personal loan payment, and card interest and fees; builder matches SCF's payment components and records it) × 12 / months ÷ gross income, vs SCF's payment-to-income percentiles (`PIRTOTAL` or components).
  - **Payments over 40% of income:** "X% of [group] put more than 40% of their income toward debt payments" (SCF's `PIR40` or computed), with whether the household does.
- **Without the input the rows don't appear at all** (maintainer, Dec 24, 2026: every field is optional, and a view appears only when its field is used). No placeholder row or "Add your…" prompt; the field is found in Settings → Profile. Shares and percentiles are ratios, not inflation-adjusted.
- **Data model:** `users.gross_income_yearly numeric(14,2)` nullable, check ≥ 0, in a new migration; `GET`/`PUT /api/v1/me/about` gain it. New metrics `debt_to_income`, `payment_to_income` (percentile cut points) and `payment_over_40_share` (share).

### Savings & assets vs peers (SCF)

New **Savings & assets** section (section key `assets`; Claude's call).

- **Rows:** **Cash** (checking, savings, money market; SCF `LIQ` plus CDs where the app holds them as cash), **Retirement** (401(k), IRA and similar; SCF quasi-liquid retirement), **Investments** (taxable brokerage; SCF stocks, funds, bonds outside retirement), **Home equity** (property value minus its mortgage; owners only), and **Own their home** (share of the group who own).
- **Per row:** your amount today and your percentile in the group over **all** households (including zeros), with the median marker as on 5C's cards. Zero reads "None yet, like X% of [group]." Home equity's percentile is among owners only and says so. Home equity is the property's value minus every loan linked to it, home equity lines included, matching SCF's houses minus mortgages and home equity loans.
- **Mapping the app's accounts to rows:** by account type and subtype (cash accounts → Cash; investment accounts flagged retirement → Retirement, others → Investments; property minus the mortgage linked to it → Home equity). The builder lists the exact types; anything that fits no row (vehicles, other assets) isn't compared and is named.
- **Net worth** stays SIPP (5C); SCF net worth isn't added, so the app never shows two net worth percentiles.

### Income vs spending and Net worth sections

- **Income vs spending:** a peer line, "Income after tax: higher than about X% of [group] (CPS)" — 5C's income card, moved into context.
- **Saved last year, as a yes/no (SCF; maintainer, Dec 24, 2026):** the SCF asks whether the household's spending was less than its income over the past year (builder confirms the summary variable, e.g. `WSAVED` / `SAVED`, in METHODS.md). The app answers the same question from the last 12 complete months of shared accounts: income (every Income-group deposit, as in Reports) minus spending (as Reports counts it). Display: "You spent less than you brought in. So did 58% of couples 35–44." or "You spent more than you brought in; 42% of couples 35–44 say the same." With 3–11 months it says "based on N months"; under 3, hidden. Stored as a share per group (metric `saved_share`). Shown in Income vs spending and on the scorecard.
- **Net worth:** a peer line with 5C's net worth percentile and median marker (SIPP).

### The How you compare scorecard

New section (key `compare`; Claude's call). One row per statistic, each linking (scrolling) to its detail section, or to Ranks for the rank:

```
How you compare · Couples, 35–44 · household, shared accounts
Rank             Gold · about 1 in 5 have reached it          SCF
Net worth        ▓▓▓▓▓▓▓░░░ higher than about 68%             SIPP
Income after tax ▓▓▓▓▓░░░░░ higher than about 52%             CPS
Compared spending $3,410/mo · average $3,900/mo               CE
Total debt       less debt than about 61%                     SCF
Debt-to-income   lower than about 55% (needs income before tax) SCF
Debt payments    18% of income · over 40%: 9% of peers        SCF
Saved last year  yes · so did 58%                             SCF
Cash             ▓▓▓▓▓▓▓░░░ more than about 72%               SCF
Retirement       ▓▓▓▓░░░░░░ more than about 44%               SCF
Investments      ...                                          SCF
Home equity      ... (owners)                                 SCF
Sources: 2025 SCF, 2025 SIPP, 2026 CPS, 2025 CE · 2026 dollars (Nov)
```

- **A row appears only when it can be computed** (maintainer, Dec 24, 2026): no placeholder rows. Canada and a household with fewer than 3 months of history show 5C's one line at the top instead of rows; with no About you, the rows compare against all U.S. households, named as such, as in 5C.
- The sources line extends 5C's and names CE.

### Layout and defaults

- **New section keys** `compare`, `debt`, `assets` join the server's list. **Default order** for someone with no saved layout: `compare`, `cash_flow`, `spending`, `income_spending`, `net_worth`, `debt`, `assets` — the scorecard first so a new user sees every comparison at first sign-in. *(Claude's call.)* Existing layouts and saved reports get the three new keys appended at the end (layout spec rule), so nobody's order is rearranged.
- **The rank line stays first and fixed** (unchanged). Its rarity text now duplicates the scorecard's rank row; keep both (the rank line is always visible, the scorecard can be hidden). *(Claude's call.)*
- **Views:** the new sections have one view each (no view switcher). *(Claude's call.)*
- **Print:** each new section prints with its table, like the others.
- **Phone:** the same sections stacked; scorecard rows stack label over value.

### Home

- **One How you compare card** at the end of Home's fixed order (after This month): the group, then three lines — net worth percentile, compared spending vs average, and total debt — and "See how you compare" linking to Reports scrolled to the scorecard. *(Claude's call on which three and placement; customizable Home will later let it move or hide, and may split it into a card per statistic.)*
- Canada shows 5C's one line instead; with no About you the card compares with all U.S. households, named (maintainer, Dec 24, 2026). A U.S. household with nothing to compare yet (no line present) gets no card. *(Claude's call: the U.S.-only line would be untrue there.)*

### Pipeline (`tools/peer-data/`)

- **CE step** (new module): download the PUMD Interview files for the edition into `raw/`; build consumer units with the reference person's age, sex, and family type; annualize per-CU spending per comparison group from the quarterly files using BLS's documented method (builder records it: e.g., weight-adjusted means of quarterly spending × 4, with the PUMD's `FINLWT21` weights and the months-in-scope adjustment BLS describes); compute group means; apply fallbacks and CPI-U; record the UCC mapping in METHODS.md. Renters-only rent mean uses CE's tenure variable.
- **SCF step** (extend): per debt type, the weighted holder share and the holder median; total-debt percentile cut points 1–99; per asset row, percentile cut points 1–99 over all households (home equity over owners); homeownership share. Implicates and weights exactly as 5C.
- **Output:** the same `R__peer_benchmarks.sql` and `output/summary.md`, with new metrics. The editions Action watches CE's release page too.
- **Fixture tests** for each new computation, as in 5C.

### Data model

New Flyway files only.

- **`peer_benchmarks`:** widen the `source` check to add `CE`; widen the `metric` check with the new metrics; add a nullable `item` text column (the debt type, asset row, or spending comparison group) with its own check list, included in the index. New metrics (Claude's call on names): `spending_mean` (value = monthly average; per `item`), `debt_holder_share` (share; per `item`), `debt_holder_median` (value; per `item`), `debt_total` (percentile cut points), `asset` (percentile cut points; per `item`), `home_ownership` (share). Update the row-kind constraint accordingly. The builder confirms the final shape keeps 5C's existing rows valid.
- **`peer_editions`:** a `CE` row.
- The server's Reports section-key list gains `compare`, `debt`, `assets` (code, not schema; layouts are JSON per ADR 0029).

### API (Claude's calls on shape)

- **`GET /api/v1/peers`** gains, additively: `spending` (per comparison group: yours and the average; the not-compared total and the categories in it; months used), `debts` (per type: your balance, holder share, holder median; total-debt percentile), `assets` (per row: your amount, percentile, median; homeownership share), and the CE edition in `sources`. Existing fields are unchanged.
- The household's own figures (last 12 complete months by category, balances by type) come from the existing reports, networth, and accounts packages' public APIs (Spring Modulith boundaries hold), read from indexed ranges and snapshots, never by summing all history.
- Reports and Home read `/api/v1/peers` (one request, cached by TanStack Query and shared with Ranks); the Reports response is unchanged.

## Testing (per CLAUDE.md)

- **TDD (pure JUnit):** the category → comparison-group mapping and the not-compared total; debt-to-income and payment-to-income from gross income (missing input, zero income, months annualized); the saved-last-year yes/no; annualizing 3–11 months; the debt direction wording (less/more/none); percentile lookups over distributions with many zeros; the "peer part shows only in Household view with no filters" rule (frontend behavior test).
- **Pipeline (pytest, fixtures):** CE annualization and weighting on hand-built consumer units; renters-only rent; SCF holder share and holder median per type; asset percentiles with zeros; home equity among owners; the generated SQL loads in the backend's migration test.
- **Auth (test-first):** About you (including income before tax) is readable by everyone in the same household and by nobody outside it; only its owner can change it; it never appears in another household's responses.
- **Backend:** `@JdbcTest` for the new peer lookups and the household's 12-month-by-category read; `@WebMvcTest` for the additive response; the demo seed timing for `/api/v1/peers` stays well under budget.
- **Frontend:** new section keys appended to an old saved layout; default order for a new user; Canada and too-few-months states.
- **No tests** for layout and styling; check in the app.

## Docs to update when it ships

- design.md: "V2: How you compare" (the new statistics, CE, what isn't compared and why), Reports (the three new sections, default order, the peer parts inside existing sections), Home (the new card).
- ROADMAP.md: a 5C-2 row.
- `tools/peer-data/METHODS.md`: CE variables, the UCC mapping, annualization, the SCF debt and asset variables.

## Left to the builder

- Exact CE and SCF variables, the UCC mapping per comparison group, and BLS's annualization method (all recorded in METHODS.md).
- Exact metric and item names in the schema, and the response's field names.
- Which app account types map to each asset row.
- UI wording beyond the examples (in each feature's text file).
- How the Home card and scorecard bars are drawn, within the 5C visual language (purple accent, track with a median marker).
