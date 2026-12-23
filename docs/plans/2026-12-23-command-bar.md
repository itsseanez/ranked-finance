# Command Bar Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Replace the top-right Ask button (and the empty Ask panel) with a Claude Code–style search and command bar: typing `/` lists commands with the word each expects, Tab autocompletes to the highlighted suggestion, and plain text searches pages, accounts, saved reports, and purchases.

**Architecture:** One new backend endpoint searches purchases within the viewer's visible accounts; the account transactions endpoint gains `around` so Account detail can open at a given row. Everything else is frontend: a pure command model (commands, parsing, matching, Tab completion, role gating) under unit tests, and a `CommandBar` component in the app shell that renders it as a dropdown under the bar on desktop and full width on phones. `/chat` is not registered; the AI work adds it later as one entry.

**Tech Stack:** Spring Boot 4, Java 25, `JdbcClient`, Testcontainers; React 19, TypeScript, TanStack Query, React Router, Vitest.

**Spec:** `docs/superpowers/specs/2026-12-23-command-bar-design.md` (approved by the maintainer, Dec 23, 2026). Read it first, including "Claude's calls". Where this plan is silent, the spec decides.

## Global Constraints

- Branch `feature/households`. No migration unless Task 1's timing proves one is needed (then V43, a trigram index only).
- Every account and transaction read is household-scoped and applies `Visibility.VISIBLE_TO_VIEWER`; RLS stays on; API additive under `/api/v1/`; Problem Details via `ErrorCode`; regenerate `frontend/src/lib/api-schema.d.ts` with a throwaway Postgres + backend on :8081, never by hand, never against the maintainer's :8080 backend or database.
- The app works with no AI: nothing mentions Ask or chat after this plan; `/chat` is not in the command list.
- Commands and who sees them, verbatim from the spec: `/transactions <merchant or keyword>` Find a purchase (everyone); `/accounts <account name>` Jump to an account (everyone); `/go <page>` Open a page (everyone); `/merchant <merchant>` Spending at one place (everyone); `/category <category>` Spending in a category (everyone); `/report <saved report>` Open a saved report (everyone); `/review` Uncategorized transactions waiting in Money (members and admins); `/add <account, bank, or asset>` Open the matching add dialog (members and admins); `/invite` Invite someone to the household (admins); `/household <household>` Switch households (people in 2+ households); `/theme <light, dark, or system>` Change the theme (everyone).
- Keys: `/` (when focus isn't in a text field) and `⌘K` / `Ctrl+K` focus the bar; ↑ ↓ move the highlight; Tab completes to the highlighted suggestion; Enter runs or opens the highlighted row; Esc closes and returns focus where it was. The first row is highlighted whenever there are results.
- Look (spec): command names in monospace, accent #5B3FD6 and semibold; the expected word in faint monospace in angle brackets; description right-aligned, muted; highlight row in the accent tint (#F1EEFC; dark-mode token equivalent); a footer of key hints "↑ ↓ move · Tab complete · ↵ run · esc"; after a command is chosen, the bar shows the expected word as faint hint text until typing starts.
- Purchase results show date, merchant, account (name ··mask), category, amount (account currency, `Intl`), and "Pending" for pending rows; the link at the bottom reads `Show '<merchant>' in Reports →` with no count.
- Phone width: top bar with a menu, never bottom tabs; a search icon in the phone top bar opens the same bar full width.
- Speed: purchase search on the demo seed answers in well under 100 ms (add a line to `DemoSeederFullSizeTest`); typing is debounced (≈150 ms) and stale requests are cancelled.
- UI text lives in one text file for the bar; accessibility: the bar is a combobox (`role="combobox"`, `aria-expanded`, `aria-controls`, `aria-activedescendant`) with a `listbox` of `option`s; visible focus; WCAG AA; color never the only signal.
- No attribution lines in commits; Conventional Commits; never `--no-verify`. The maintainer's dev backend runs on :8080: don't touch it, and never run `spring-boot:run` with devtools restart against their database.

## Review Focus

1. **A private account's purchase reaching a non-owner** through results or through Tab suggestions for `/merchant`. Expect it simply absent. Task 1 tests results; Task 3 tests that suggestions come from the same visible sets.
2. **Typing fast or deleting back past the "/"**: results from an older query must never replace newer ones, and backspacing out of a command returns to the full command list. Task 3 tests both.
3. **A query with SQL wildcards or odd characters** (`%`, `_`, `'`, emoji). Expect literal matching and no error. Task 1 tests `%` and `_`.
4. **No matches / empty household / a person in no household or a guest**: no 500s, a "No matches" row, and editing commands hidden for guests. Tasks 1 and 2 test these.
5. **Opening a purchase in an account whose transactions span years**: Account detail must land on that row without scanning every page. Task 1 tests `around`; Task 4 tests the highlight.

---

### Task 1: Backend — purchase search and transactions around a row

**Files:**
- Create: `backend/src/main/java/com/rankedfinance/categories/TransactionSearchController.java`, `TransactionSearchRepository.java`, `TransactionSearchResult.java`
- Modify: `categories/AccountTransactionsController.java`, `categories/AccountTransactionsRepository.java` (add `around`), `demo/DemoSeederFullSizeTest.java` (timing line)
- Test: `categories/TransactionSearchRepositoryTest.java`, `categories/TransactionSearchControllerTest.java`, `categories/AccountTransactionsRepositoryTest.java`

**Interfaces:**
- Produces: `GET /api/v1/search/transactions?q=<text>&limit=<1..20, default 8>` → `TransactionSearchResult { List<TransactionHit> hits; String merchantKey /* shared merchant key of the hits, or the key whose name equals q case-insensitively; else null */; String merchantName }`, where `TransactionHit(UUID id, UUID accountId, String accountName, String accountMask, LocalDate date, String merchantName, String description, String categoryName, BigDecimal amount, String currency, boolean pending)`. Newest first (`date desc, id desc`). Matches `merchant name` or `description` case-insensitively, with `%` and `_` escaped (literal). Blank or < 2 characters → empty hits (no query). Split purchases appear once as the purchase (exclude rows with `parent_transaction_id is not null`). Scoped by household and `Visibility.VISIBLE_TO_VIEWER`; hidden and closed accounts included; pending included.
- Produces: `GET /api/v1/accounts/{id}/transactions?around=<transactionId>&limit=` returns the page that contains that transaction (same `AccountTransactionPage` shape, cursors usable as today); an id not in that account or not visible → 404.

- [ ] **Step 1: Write the failing tests**: `findsByMerchantAndDescriptionNewestFirst`, `privateAccountsOfOthersNeverMatch` (owner sees theirs, another member doesn't), `otherHouseholdsNeverMatch`, `percentAndUnderscoreAreLiteral` (`q="50%"` matches only "50% off"), `pendingAndHiddenAccountsAreIncludedSplitLinesAreNot`, `shortOrBlankQueryReturnsNothing`, `sharedMerchantKeyIsReported`, `aroundReturnsThePageContainingTheRow`, `aroundForAnotherAccountsRowIs404`, and a controller test that a guest may search (200) and a person with no household gets 409 `no_household`.
- [ ] **Step 2: Run** `cd backend && ./mvnw -q test -Dtest='TransactionSearch*,AccountTransactionsRepositoryTest'` — expect failures (no endpoint / no `around`).
- [ ] **Step 3: Implement** the repository query (one parameterized SQL statement over `transactions t join counted_accounts a` with the visibility predicate, `lower(...) like lower(:pattern) escape '\'`), the controller, and `around` (locate the row's sort position, then reuse the existing cursor page query from there so the row sits within the returned page).
- [ ] **Step 4: Add timing** to `DemoSeederFullSizeTest`: search "amazon" (or a merchant the seed has) — budget 100 ms; print its query plan. Run `cd backend && ./mvnw -q test -Dtest=DemoSeederFullSizeTest -Ddemo.fullSize=true`. If over budget, add `V43__transaction_search_index.sql` (a `pg_trgm` GIN index on the searched expressions; `create extension if not exists pg_trgm` only if the migration role may) and re-measure; otherwise no migration.
- [ ] **Step 5: Run** `cd backend && ./mvnw -q verify` — exit 0.
- [ ] **Step 6: Commit** `feat(categories): search purchases and open transactions around a row`.

### Task 2: Frontend — the command model

**Files:**
- Create: `frontend/src/app/command-bar/commands.ts`, `frontend/src/app/command-bar/parse.ts`, `frontend/src/app/command-bar/text.ts`
- Test: `frontend/src/app/command-bar/commands.test.ts`, `frontend/src/app/command-bar/parse.test.ts`

**Interfaces:**
- Produces: `type CommandId = "transactions" | "accounts" | "go" | "merchant" | "category" | "report" | "review" | "add" | "invite" | "household" | "theme"`; `type Command = { id: CommandId; name: string /* "/transactions" */; arg: string | null /* "merchant or keyword" */; description: string; visible: (ctx: CommandContext) => boolean }`; `type CommandContext = { role: "admin" | "member" | "guest" | null; householdCount: number }`; `export const commands: Command[]` (order as in Global Constraints; copy in `text.ts`).
- Produces: `parse(input: string): ParsedInput`, where `ParsedInput = { kind: "empty" } | { kind: "text"; text: string } | { kind: "commandPrefix"; prefix: string /* "/tr" */ } | { kind: "command"; command: CommandId; arg: string /* may be "" */ }`; a `/word` that is not a known (or visible) command stays `commandPrefix`.
- Produces: `matchCommands(prefix: string, ctx: CommandContext): Command[]` (prefix match on name, visible only); `rank<T>(items: T[], query: string, label: (t: T) => string): T[]` (prefix matches before substring matches, then original order; case-insensitive; literal); `complete(input: string, highlighted: Suggestion | null): string` — Tab: with a `commandPrefix`, returns `"<command name> "`; with a `command` and a highlighted argument suggestion, returns `"<command name> <suggestion label>"`; otherwise returns the input unchanged. `type Suggestion = { kind: "command" | "page" | "account" | "report" | "merchant" | "category" | "household" | "theme" | "addKind" | "transaction"; id: string; label: string }`.

- [ ] **Step 1: Write the failing tests**: `slashListsVisibleCommandsInOrder`, `prefixNarrowsTheList` (`/tr` → only `/transactions`), `guestsDoNotSeeEditingCommands` (no review/add/invite), `invitesOnlyForAdmins`, `householdOnlyWithTwoOrMore`, `thereIsNoChatCommand`, `parseRecognisesCommandAndArgument` (`"/accounts ch"` → command accounts, arg "ch"), `unknownCommandStaysAPrefix`, `backspacingPastTheSlashIsText`, `tabCompletesTheCommand` (`"/tr"` → `"/transactions "`), `tabCompletesTheArgumentToTheHighlightedSuggestion` (`"/accounts ch"` + Chase checking → `"/accounts Chase checking"`), `rankPutsPrefixMatchesFirst`, `rankTreatsWildcardsLiterally`.
- [ ] **Step 2: Run** `cd frontend && npx vitest run src/app/command-bar` — FAIL (modules missing).
- [ ] **Step 3: Implement** the three files (pure; no React, no fetch).
- [ ] **Step 4: Run** the same command — PASS.
- [ ] **Step 5: Commit** `feat(web): add the command bar's commands and completion`.

### Task 3: Frontend — the bar, replacing Ask

**Files:**
- Create: `frontend/src/app/command-bar/CommandBar.tsx`, `frontend/src/app/command-bar/useCommandResults.ts`, `frontend/src/app/command-bar/CommandBar.test.tsx`
- Modify: `frontend/src/app/shell/AppShell.tsx` (remove `askOpen` and the Ask `<aside>`), `TopBar.tsx` (render the bar), `PhoneBar.tsx` (remove `onAsk` and the Ask button/menu item; add a search icon button that opens the bar full width), `app/shell/text.ts`, the shell tests that referenced Ask; regenerate `frontend/src/lib/api-schema.d.ts`
- Test: `CommandBar.test.tsx`, updated `AppShell.test.tsx`

**Interfaces:**
- Consumes: Task 2's `commands`, `parse`, `matchCommands`, `rank`, `complete`, `Suggestion`; Task 1's `GET /api/v1/search/transactions`. Data already in the app: `useMe()` (`role`, `households`), the accounts list hook, `useSavedReports` (features/reports api), `useCategories()` (lib/categories), `/api/v1/reports/merchants?q=` for merchant suggestions, `useSwitchHousehold` (features/households api), `useAddAccount` / `useAddAsset` / `useLinkBank` (lib/add-account), the invite dialog (features/households `InviteDialog`), `useThemeChoice` (lib/theme). (`app/` may import features; features never import each other.)
- Produces: `CommandBar({ variant }: { variant: "bar" | "sheet" })` — `bar` in the desktop top bar (dropdown under it), `sheet` full width for phones. `useCommandResults(parsed, ctx)` → `{ groups: { title: string; items: Suggestion[] }[]; loading: boolean; reportsLink: { merchantKey: string; merchantName: string } | null }` (debounced ≈150 ms, cancels stale requests via the query key / `AbortSignal`).
- What Enter does per kind: page → navigate; account → `/accounts/:id`; report → Reports with that saved report open; merchant → `/reports?merchantKey=`; category → `/reports?categoryKey=`; household → switch; theme → set; addKind → open that add dialog; transaction → `/accounts/:accountId?tx=<id>` (Task 4 handles `tx`); `/review` → `/money`; `/invite` → open the invite dialog. Plain text groups, in order: Pages, Accounts, Saved reports, Purchases (5 each; purchases from the server).

- [ ] **Step 1: Write the failing tests**: `slashShowsCommandsWithTheirExpectedWord` (row text includes `/transactions` and `<merchant or keyword>`), `typingNarrowsAndTabCompletes`, `afterChoosingACommandTheHintShows` (placeholder/hint "merchant or keyword"), `enterRunsTheHighlightedRow` (`/go rep` + Enter navigates to /reports), `transactionsShowsPurchasesAndTheReportsLink` (mock fetch: rows show date, merchant, account ··mask, amount, "Pending"; link text `Show 'Amazon' in Reports →`), `staleResultsNeverReplaceNewerOnes` (two queries resolve out of order; the newer stays), `guestsSeeNoEditingCommands`, `slashAndCmdKFocusTheBar` (and `/` inside a text input doesn't), `escapeClosesAndReturnsFocus`, `noMatchesShowsAMessage`, `merchantSuggestionsComeFromTheServerList` (no private merchant invented client-side), and `topBarHasOnlyTheSearchBar` / `phoneBarHasASearchButtonAndNoAsk` in `AppShell.test.tsx`.
- [ ] **Step 2: Run** `cd frontend && npx vitest run src/app/command-bar src/app/shell` — FAIL.
- [ ] **Step 3: Regenerate API types** (throwaway Postgres + backend on :8081; stop the exact PIDs).
- [ ] **Step 4: Implement** `useCommandResults`, `CommandBar` (combobox/listbox ARIA per Global Constraints, the look per Global Constraints, footer key hints), wire it into `TopBar` and `PhoneBar`, remove every Ask piece.
- [ ] **Step 5: Run** `cd frontend && npx vitest run && npx tsc -b && npm run format && npm run lint` — all pass.
- [ ] **Step 6: Commit** `feat(web): replace ask with a command bar`.

### Task 4: Frontend — open a purchase on Account detail; docs

**Files:**
- Modify: `frontend/src/features/accounts/AccountDetailPage.tsx` (and its transactions list/hook), `docs/design.md` (Navigation and the Ask mentions), `CLAUDE.md` (Design tokens: "Ask alone top right" → "a search and command bar alone top right")
- Test: `frontend/src/features/accounts/AccountDetailPage.test.tsx`

**Interfaces:**
- Consumes: Task 1's `around` parameter; Task 3 navigates to `/accounts/:accountId?tx=<transactionId>`.
- Produces: with `?tx=`, Account detail loads the page `around` that id, scrolls the row into view, highlights it (accent tint, ~2 s, plus `aria-current="true"` so it isn't color only), then removes `tx` from the URL (`replace`); an unknown id shows the normal list with no error.

- [ ] **Step 1: Write the failing tests**: `openingWithTxLoadsAroundThatRowAndHighlightsIt` (fetch called with `around=<id>`; the row has `aria-current="true"`), `unknownTxShowsTheListWithoutError`.
- [ ] **Step 2: Run** `cd frontend && npx vitest run src/features/accounts/AccountDetailPage` — FAIL.
- [ ] **Step 3: Implement** the `tx` handling in Account detail.
- [ ] **Step 4: Update docs**: design.md (Navigation: the bar replaces Ask; the command list; the AI chat comes later as `/chat`; replace "Ask panel on every page" statements with the bar and a note that AI chat arrives with the paid plans), and the CLAUDE.md design-tokens phrase above.
- [ ] **Step 5: Run** `cd frontend && npx vitest run && npx tsc -b && npm run format && npm run lint` and `cd backend && ./mvnw -q verify` — all pass.
- [ ] **Step 6: Commit** `feat(web): open a purchase where it sits in its account` and `docs: describe the command bar`.
