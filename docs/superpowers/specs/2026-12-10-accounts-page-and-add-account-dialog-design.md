# Accounts page and the add-account pop-up

Decided Dec 10, 2026. Status: awaiting approval. Size: a project (about four tasks).

## Why
- Adding a bank account from Home sends you away to Settings, and linking with Plaid is hidden in a
  small menu there. The maintainer wants a pop-up like Wealthfront's: from Home, click
  "+ Add a cash account" and choose **Link with Plaid** or **Add manually**, finishing either without
  leaving Home.
- "Settings & accounts" is one page behind the gear. The maintainer wants a separate **Accounts**
  page in the main navigation and a separate **Settings** page behind the gear.

## Goals
1. **Add-account pop-up.** Home's "+ Add a cash account", "+ Add an investment", and
   "+ Add a liability" open a pop-up on Home titled for the card ("Add a cash account", …) with two
   options:
   - **Link with Plaid**: "Connect your bank securely. Balances and transactions update on their own."
     Runs the existing Plaid flow (link token → Plaid Link → exchange → the review-linked-accounts
     dialog), all over the current page. Plaid brings in every account at that bank, whatever card
     was clicked.
   - **Add manually**: "Enter the account and its balance yourself. You update it when it changes."
     Swaps to the existing manual form (`AddManualAccountDialog`) set to the card's kind
     (cash, investment, debt).
   - Without Plaid configured (`plaidConfigured` false) the pop-up is skipped and the manual form
     opens directly, as today.
   - Errors from creating the link token or the exchange show inside the pop-up (or, once Plaid Link
     is open, in the place the existing flow shows them).
2. **The same pop-up on the Accounts page.** Its "Connect an account" button opens the pop-up
   (title "Add an account", manual form opening on its default kind) instead of the small
   Bank/Manual menu.
3. **Accounts page.** `/accounts` shows everything the "Settings & accounts" page shows today (bank
   logins with status and Reconnect, hand-entered accounts, the connect button, the item limit card,
   the emergency-fund marking). Title "Accounts". It's the fifth item in the sidebar and the phone
   menu: Home, Plan, Money, **Accounts**, Ranks (icon: lucide `Wallet`).
4. **Settings page.** The gear opens `/settings`, a new page titled "Settings". For now it holds a
   short note that settings are coming (About you, appearance, time zone, AI) and a link to Accounts
   ("Looking for your accounts? They're on the Accounts page.") *(controller's call: no theme switch
   yet, because the app has no dark color tokens; building Light/Dark is its own piece of work)*.
5. **Links move.** Every link that meant the accounts page goes to `/accounts`:
   Home's card links (now the pop-up instead), Account detail's links, the Plaid OAuth return page,
   and the rank warning's reconnect link (`lib/connection-link.ts`, `/accounts#connection-<id>`).
   Old URLs keep working: `/settings?add=<kind>` and `/settings#connection-<id>` redirect to the
   matching `/accounts` URL (an old bookmark or an email link still lands right).
6. **Docs.** `docs/design.md` records the split (decided Dec 10, 2026): the page list, navigation
   (five sidebar items), "Settings & accounts" passages pointing at Accounts, and the pop-up.

## Settled details (from the builder check; controller's calls)
- **`/accounts?add=<kind>`** opens the add-account pop-up on that kind (same as a Home card link),
  then removes `add` from the URL so a refresh doesn't reopen it. `/settings?add=<kind>` redirects
  there.
- **Item limit.** When the server sets a limit and `itemsUsed >= itemLimit` (both already in the
  connections response), the Plaid option is shown disabled with the limit text from
  `features/connections/text.ts` ("Bank connections: N of N used"); Add manually still works. The
  server's own refusal stays handled as an error in the pop-up.
- **Lifetime.** The pop-up's host is mounted once at the app level (an app context exposing
  `openAddAccount(kind?)`), not inside Home, so the Plaid flow outlives the pop-up: choosing Link
  with Plaid closes the pop-up and Plaid Link opens; the exchange and the review dialog then run in
  the host and show over whatever page you're on. Closing Plaid Link ends the flow (existing exit
  handling). Home refreshes: the exchange also invalidates the net-worth query (Home's cards and
  total), not only connections, accounts, and ranks.
- **Entry points.** Only Home's three card links and the Accounts page's Connect button open the
  pop-up. Every other link that meant the accounts page (Account detail, the rank warning's
  reconnect link, the Plaid OAuth return) just goes to `/accounts`.
- **Mockups.** The Accounts page keeps the existing Settings & accounts layout (mockups 05 and 23,
  minus the old title). There's no mockup for the pop-up or the Settings page; they use the existing
  `Modal`, card, and type styles (follow the frontend-design guidance only where those don't cover it).

## Non-goals
- Light/Dark/Match-system theme, About you, time zone or AI settings (later).
- SimpleFIN or file import as pop-up options (not built yet; the pop-up should make room for more
  options later, but ships with two).
- Changing what Plaid imports or the review dialog itself.
- "+ Add an asset" (keeps its own pop-up).

## Anti-goals
- Leaving Home to add an account from a Home card.
- A dead link or a 404 for any old `/settings` URL.
- Breaking the feature-folder rule (a feature never imports another feature): the pop-up is put
  together in `app/`, the same way the Settings page combines connections and accounts today.
- Losing keyboard use: the pop-up uses the existing `Modal` (focus trap, Escape, focus return).

## Approaches considered
1. **A shared pop-up composed in `app/` (chosen).** `app/AddAccountDialog.tsx` combines the
   connections feature's Plaid flow and the accounts feature's manual form. Home gets it through a
   prop or a small app-level provider so `features/home` doesn't import other features.
2. Home's links keep going to the Accounts page, which opens the pop-up there. Simple, but you leave
   Home, which is what the maintainer asked to avoid. Rejected.
3. Move the Plaid flow and manual form into `components/`. Breaks feature ownership (they own API
   hooks and copy). Rejected.

Navigation: the maintainer picked Accounts as a fifth sidebar item over a gear menu with
Accounts + Settings.

## Constraints
- Feature folders never import each other (Oxlint `no-restricted-imports`); a new `app/` file is fine.
- The Plaid flow's pieces stay in `features/connections` (`useCreateLinkToken`, `useExchange`,
  `PlaidLinkOpener`, `ReviewLinkedAccountsDialog`, `link-session`); the pop-up drives them. The
  Bank/Manual logic in `ConnectBankButton` is replaced, not duplicated.
- Plaid OAuth: banks that use OAuth return to `/plaid/oauth`, which today sends you to `/settings`
  afterwards; it goes to `/accounts`. (Starting the link from Home and coming back on the Accounts
  page after an OAuth bank is acceptable for v1.)
- UI copy lives in each feature's `text.ts` (the pop-up's copy in an `app/` text file).
- Accessible: the pop-up is a `Modal` with a heading; the two options are buttons with a visible
  label and description; keyboard-usable with visible focus.
- Phone width: the pop-up fits a 360 px screen; the fifth nav item appears in the phone menu.

## Left to the builder
- How Home receives the pop-up (a prop from the route element in `app/router.tsx`, or an app-level
  context with `openAddAccount(kind)`), as long as `features/home` imports nothing from other
  features.
- The pop-up's exact look within the existing `Modal` and design tokens.
- Tests: behavior tests for the pop-up (Plaid option starts a link token request; Manual opens the
  form on the card's kind; without Plaid the form opens directly; an error shows) and for the
  redirects (`/settings?add=cash` → `/accounts?add=cash`, `/settings#connection-c1` →
  `/accounts#connection-c1`). Update existing tests that assert `/settings` hrefs.
