# Command bar: Design

**Date:** Dec 23, 2026
**Status:** Agreed with the maintainer in conversation (Dec 23, 2026); builder-checked; waiting for the maintainer's approval of this document.
**Branch:** `feature/households` (it replaces the top-right Ask button that branch introduced).

## Intent and why

The top-right Ask button becomes a search bar that works like Claude Code's slash commands. The maintainer wants two things from it day to day: **getting somewhere fast** and **finding a specific purchase**. AI chat comes later, on paid plans the maintainer plans to build, so **everything here works with no AI**; the AI chat window is built on top of the bar later as one more command (`/chat`). It should look as good as Claude Code's command menu, themed for Ranked Finance.

## Goals

- A search bar at the top right of every page (replacing Ask), focused from anywhere with `/` or `⌘K` / `Ctrl+K`. *(Changed Dec 23: the placeholder is "Search or Type /" with a ⌘K / Ctrl K chip at rest and stays on focus; focusing the empty bar opens nothing.)*
- Typing `/` lists commands. *(Changed Dec 23: the list opens only after typing "/", not on focus.)* Each row shows the command, the word it expects after it in angle brackets, and what it does, like Claude Code: `/transactions <merchant or keyword>   Find a purchase`.
- Typing narrows the list (`/tr` leaves `/transactions`). Before anything is typed after a chosen command, the bar shows the expected word as faint hint text (`/transactions merchant or keyword`).
- **Tab autocompletes to the closest recommendation:** while typing a command it completes the command (`/tr` → `/transactions `); while typing the word after it, it completes that word to the top suggestion (`/accounts ch` → `/accounts Chase checking`, `/go rep` → `/go Reports`). The top suggestion is the highlighted row; ↓/↑ move the highlight first, so Tab can take another.
- Results for purchases show date, merchant, account (name ··mask), category, and amount, with a link to Reports (see Claude's calls).
- Typing without `/` searches everything at once, in groups: pages, accounts, saved reports, purchases.
- Keyboard first: ↑ ↓ move, Tab completes, Enter runs or opens, Esc closes and returns focus to where it was.

## Commands (agreed)

| Command | Expects | Does | Who sees it |
|---|---|---|---|
| `/transactions` | `<merchant or keyword>` | Find a purchase; picking one opens its account with that row highlighted | everyone |
| `/accounts` | `<account name>` | Jump to an account | everyone |
| `/go` | `<page>` | Home, Plan, Reports, Money, Ranks, Notifications, or a Settings section | everyone |
| `/merchant` | `<merchant>` | Spending at one place, in Reports | everyone |
| `/category` | `<category>` | Spending in a category, in Reports | everyone |
| `/report` | `<saved report>` | Open a saved report | everyone |
| `/review` | (nothing) | Uncategorized transactions waiting in Money | members and admins |
| `/add` | `<account, bank, or asset>` | Open the matching add dialog | members and admins |
| `/invite` | (nothing) | Invite someone to the household | admins |
| `/household` | `<household>` | Switch households | people in 2 or more households |
| `/theme` | `<light, dark, or system>` | Change the theme | everyone |
| `/chat` | `<question>` | AI chat | only when AI is available (paid plans); hidden otherwise |

## Non-goals

- Building AI chat, paid plans, or billing. `/chat` is designed in (the command list is data, and the chat window will hang off it) but is hidden until AI exists.
- A full search results page (rejected approach C).
- Searching across households, or anything a person can't already see.
- Changing what Reports, Money, or Account detail show; the bar only navigates to them with filters.

## Anti-goals (a failure even if it works)

- A private account's transactions, name, or existence showing to anyone but its owner, through results, counts ("See all N"), or suggestions.
- The bar being slow to answer while typing (it must feel instant; see Constraints).
- `/chat` or any AI dependency appearing when no AI is configured (CLAUDE.md: the app works fully with no AI).
- A guest seeing commands that change things (`/review`, `/add`, `/invite`).

## Constraints

- Every CLAUDE.md rule: household scoping plus the visibility rule (`Visibility.VISIBLE_TO_VIEWER`) on every account and transaction read; RLS stays on; API additive under `/api/v1/`; Problem Details; generated API types; features never import each other; UI text in one place; accessibility (keyboard, visible focus, WCAG AA, color never the only signal); Intl formatting; pages under 500 ms with 10 years of data.
- Speed: a purchase search over the demo seed (about 50,000 transactions) answers in well under 100 ms. Never sum all history; a filtered, indexed, limited query is allowed (Dec 13 rule). Typing is debounced; old requests are cancelled.
- Phone width: top bar with a menu, never bottom tabs. A search icon in the phone top bar opens the same bar full width with the same commands.
- Design tokens: accent #5B3FD6 (tint #F1EEFC), Inter; dark mode supported; the Claude Code look is: monospace command names in the accent color, the expected word in faint monospace, description right-aligned and muted, a tinted highlight row, a footer of key hints (↑ ↓ move · Tab complete · ↵ run · esc).

## Approaches

- **A. Bar in the top right; the list drops under it** (chosen by the maintainer). Always visible where Ask was; results open below so the page stays in view; covers both goals in one place and leaves an obvious slot for `/chat`.
- B. A compact "Search or type /" button opening a centered panel (⌘K palette). More room for results, but hides the page and is a step slower.
- C. A full search results page on Enter. Good for long lists, slower for "get somewhere fast", adds a page.

## Decided (with the maintainer)

- Approach A, in Claude Code's style, with the argument hint after each command and the hint repeated faintly in the bar after a command is chosen (mockup reviewed in the browser, Dec 23, 2026).
- Tab autocompletes to the closest (highlighted) recommendation, for both the command and the word after it.
- The command list above, including role and situation gating; `/chat` hidden until AI exists.
- Typing without `/` searches pages, accounts, saved reports, and purchases together.
- Picking a purchase opens its account with that row highlighted; the link at the bottom opens Reports filtered by that merchant.

## Claude's calls (from the builder check; the maintainer can overrule)

- **The Ask panel goes away now.** The bar replaces the Ask button, the empty Ask panel, and every "Ask" entry point (desktop top bar, phone bar, phone menu). The chat window comes back with `/chat` when AI is built. Until then nothing in the app mentions Ask.
- **`/chat` isn't registered at all yet.** There is no AI in the app today, so no availability flag is added now; the AI work adds `/chat` to the command list together with whatever "AI is available on this plan" signal it needs. The command list is built so that's a one-entry change.
- **Gating uses what `/me` already has:** `role` (admin, member, guest; guest is a household role) and `households`. Hiding a command is a convenience; the server already refuses what a role can't do, and typing a hidden command out does nothing (it isn't recognised).
- **Enter runs the highlighted row**, and the first row is highlighted as soon as there are results, like Claude Code. With free text, Enter opens the top result (a page, an account, a saved report, or a purchase).
- **Which transactions the purchase search covers:** every transaction in the accounts the viewer can see, including pending ones (shown with a "Pending" label, since a purchase just made is often the one you're looking for), transfers, uncategorized rows, and hidden or closed accounts; split purchases show as the purchase, not its lines. Amounts show in the account's own currency (formatted with Intl). Because this differs from what Reports counts, the link at the bottom has no number: "Show '<merchant>' in Reports →" (shown when the results share a merchant, or the typed text matches one).

## Left to the builder

- The search endpoint's shape. Suggested: `GET /api/v1/search/transactions?q=&limit=8` returning the top matches (newest first) plus a total count, matching merchant name and description case-insensitively within the viewer's visible accounts; and a light suggestions endpoint for merchants and categories for Tab completion (Reports already has `/api/v1/reports/merchants`; reuse it if it fits). Whether a trigram index is needed is decided by measuring against the demo seed (a new migration only if so).
- Pages, accounts, saved reports, households, and commands can be searched in the browser from data already loaded (`/me`, accounts list, saved reports list); only purchases (and merchant/category suggestions if not already loaded) need the server.
- How Account detail highlights a row: it already pages transactions by cursor and accepts a search `q`; opening it with the transaction's id (and date) so the row is fetched, scrolled to, and briefly highlighted. An additive backend parameter (such as `around=<transactionId>` on the account transactions endpoint) is fine if scanning pages would be slow.
- Reports deep links: Reports' URL state already takes `merchantKey` and `categoryKey`; `/merchant`, `/category`, and the Reports link use them (suggestions resolve names to keys; reuse `/api/v1/reports/merchants` and the existing category list).
- Saved reports, merchants, and categories may be fetched lazily the first time the bar opens.
- `/go` targets come from the existing routes and settings sections (router and nav), not a separate hand-kept list.
- Matching and ranking rules (prefix before substring, recent before old), debounce timing, and how many results per group (suggested 5–8).
- Empty states ("No purchases match 'xyz'"), loading state, and errors, all in the feature's text file.
- Where the command definitions live (one list, with role/situation filters, so `/chat` can be added later by AI work without touching the bar).
- Tests: the protective and behavioral parts are tested (no private rows for non-owners, guests don't see editing commands, `/chat` hidden with no AI, Tab completion, keyboard flow, Esc returns focus); layout isn't.
