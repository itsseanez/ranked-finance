# Households: Design

**Date:** Dec 22, 2026
**Status:** Approach C chosen by the maintainer. Waiting for the maintainer's review.
**Milestone:** proposed **5H Households**, before 5C (How you compare). 5C's own decisions are in [2026-12-22-how-you-compare-design.md](2026-12-22-how-you-compare-design.md).

## Intent and why

The maintainer wants to use Ranked Finance with their own family now, not after 1.0. Couples and families share money, so the app has to stop being one person's tool and become a household's: several people sign in, each with their own passkey, and climb **one household rank** together. A person can belong to **several households**, like circles in Life360 (maintainer, Dec 22, 2026), and switches between them. The model is Sure's (sure.am), the open-source finance app: a family owns the accounts; people are invited as admin, member, or guest; each account has an owner and can be shared or private.

It comes before 5C because 5C compares "you" with peers, and the surveys it uses (SIPP, SCF) measure households. Once the household is the unit, 5C compares the household.

This reverses design.md's Dec 5, 2026 decision "No shared accounts… no joint-account splits, household ranks, or partner access, now or later" (Ranks section), and replaces the "Several users per install" entry under Later (separate logins with private accounts, ranks, and plans, no sharing). The maintainer's family shares money, so the household owns it. design.md text that changes with this: that "No shared accounts" bullet (a joint account now counts once, for the household), the Time zone bullet in Gaps closed (the household's time zone), the Data model `users` row ("the one user…"; now households plus people), and the Later entry.

## Goals

- **Several households per install; a person can be in several** (maintainer, Dec 22, 2026), with a role in each. Each household owns its money: accounts, connections, transactions, snapshots, category rules, tags (once built), plan, ranks, and reports. One net worth, one emergency fund, one debt list, one rank, one plan.
- **People join by invitation** and sign in with their own passkey. Roles are admin, member, and guest (see Roles).
- **Each account has an owner** (the person who linked or added it) and is **shared** or **private**. Shared accounts count toward the household's totals, rank, and plan. A private account is seen only by its owner and counts toward nothing in the household.
- **Money moving between a private and a shared account is a transfer,** never spending or income. Other people see it labeled "Moved to a private account" (or "From a private account"), with no account name or balance.
- **When someone leaves or is removed,** the shared accounts they linked stay with the household (an admin becomes the owner) and their private accounts are deleted from the install (superseded Dec 23, 2026: they move to a household of the person's own; see below).
- **Household scoping is enforced twice:** in application code and by Postgres row-level security, so a forgotten `WHERE household_id = ?` returns nothing instead of another household's rows.
- **The existing install becomes a household** with no data loss: today's owner becomes its first admin.
- **Each account belongs to exactly one household** (maintainer, Dec 22, 2026). You pick the household when you link or add it, and its owner can move it to another household they're a member (or admin) of. An account never counts in two households at once.

## Non-goals

- Signing up without an invite. New people still arrive only through first-run setup or an invite; anyone already signed in can create a household.
- An account counting in more than one household (decided against: option B, accounts owned by the person and shared into several households, was rejected because transactions and history would stop belonging to a household).
- Per-person ranks or plans. Decided: one household rank only.
- Personal budgets, and a personal net worth on Home. Outside Reports' "Just me" view (below), private accounts show only in their owner's accounts panel and on Account detail.
- Email delivery of invites. Self-hosters usually have no mail set up; the admin copies the link.
- Exporting a leaving person's data. Noted as a later need: someone who leaves keeps nothing from accounts they linked.
- How you compare (5C) and spending vs peers (5C-2).

## Anti-goals (a failure even if it works)

- **A private account leaking.** Its name, balance, transactions, or existence-beyond-the-transfer-label reaching anyone but its owner, through any page, total, report, export, CSV, rank explanation, or API response. Admins included.
- **A query that crosses households.** A person in two households must never see one household's data while working in the other, through any page, total, export, or background job.
- **Household history silently changing for reasons other than visibility.** Removing a person must not change net worth history or rank history.
- **A guest changing anything** other than their own passkeys, profile, and sign-out.

## Constraints

- Every CLAUDE.md rule still holds: money as `BigDecimal`, ranks only from real numbers, dates in the household's time zone, pages under 500 ms with the demo seed, every query scoped (now to the household), SQL parameterized and run against real Postgres in a test.
- **Schema changes are new Flyway files.** Existing migrations (through V33) have run locally and must not be edited.
- **ADR 0015 roles:** migrations run as the schema owner; the app runs as `rankedfinance_app`. Row-level security applies to the app role because it doesn't own the tables (no `FORCE` needed; the owner bypasses on purpose, so migrations can backfill).
- **The API is versioned and becomes public at 1.0.** Changes here are additive (new endpoints, new fields such as `household` and `role` on `/api/v1/me`, `owner` and `visibility` on accounts). Existing endpoints keep their shapes; their scope moves from user to household, which for today's single owner returns the same data.
- **Plaid Sandbox only, 10 lifetime connections.** Several people linking banks spends the trial faster; nothing changes about that rule.
- **Module boundaries:** households live in the existing `user` package or a new `households` package (builder's call, see Left to the builder); `ModularityTest` must pass.

## Approaches

- **A. The household owns the data.** A `households` table; household-owned tables move from `user_id` to `household_id`; accounts get `owner_user_id` and `visibility`; personal things stay on `user_id`; `CurrentUser` carries household, user, and role; one shared "accounts this person may see" rule. Honest model, matches the one-household-rank decision; touches every feature.
- **B. Keep `user_id`, make the admin's id mean "household."** Cheap at first, but private accounts and "who linked this" need a real owner anyway, and 1.0 API tokens and audit trails would carry the wrong person. Ruled out.
- **C. A plus Postgres row-level security.** **Chosen by the maintainer.** The database also refuses rows outside the current household, a second check against a forgotten `WHERE`. Costs: every database session must carry the household, background jobs must set it, and slice tests must too. Recorded in a new ADR (see Decided).

## Decided

### The household

- A `households` table: id, name (defaults to "<admin's display name>'s household", editable by admins), time zone, home currency, created at. (5C adds the comparison reference person; it isn't part of 5H.)
- **Time zone and home currency move from `users` to `households`.** Spending dates, rank days, and monthly totals are computed in the household's time zone. The household's time zone is set from the first admin's browser at first sign-in, as today's user time zone is (nullable until then, V6), and admins can change it. **Home currency stays set-once at setup until M8** (Claude's call: changing it would flip which accounts count and rebuild every total; M8 brings conversion).
- **Memberships:** a `household_members` table (household id, user id, role, joined at; one row per person per household) holds roles; `users` has no role. First-run setup (ADR 0010, 0013) creates the first household and its first admin; the `users_single_owner` index (V2) is dropped.
- **The current household** (Claude's calls): every request works in one household. The person's last-used household is stored on `users` (`current_household_id`) and becomes the session's current household at sign-in; a switcher at the top of the rail (and in the phone menu) changes it, which reloads the page's data. A request in a household the person isn't a member of is refused (403) and the session falls back to another of their households.
- **Creating a household:** any signed-in person can create one ("New household", in the switcher); they become its admin. It starts empty, with its own time zone (from their browser) and home currency (their choice, set once).
- **A person with no household** (left or removed from all of them) can still sign in, and sees only "Create a household" until they create one or accept an invite.
- **Invites to someone who already has a login:** if the invitee's email already belongs to a person, accepting adds the membership after they sign in with their existing passkey; no new passkey.
- **Moving an account to another household** (its owner, who must be a member or admin of both): the account, its transactions, snapshots, and transfer suggestions move together; both households' monthly totals for the months it touches are recomputed and both re-evaluate today's rank. Neither household's stored rank history is rewritten. A matched transfer whose other half stays behind keeps its transfer category on both sides, as permanent delete does. A connection with accounts in two households stays with the household it was linked in; the moved account keeps syncing through it.
- **Migration of existing data:** new Flyway migrations create one household, attach today's owner as admin, copy their time zone and home currency to it, add `household_id` to household-owned tables filled from each row's `user_id`, set every existing account's owner to the owner and visibility to shared, rename `connections.user_id` to `linked_by_user_id`, then drop `user_id` where it no longer belongs. The `counted_accounts` view is dropped and recreated in the migration that changes `accounts` (the V16 pattern).

### What belongs to whom

| Owner | Tables (today's names) |
| --- | --- |
| Household | connections, accounts, deleted_provider_accounts, transactions, balance_snapshots, monthly_totals, transfer_suggestions, category_rules (user rules), tags and tag rules (once built), plan_settings, plan_goals, plan_loan_routes, rank_days, rank_state, rank_history, saved_reports, sync_jobs (its own `household_id`), merchant_logos (per user today, V24) |
| Person | users (display name, email, About you, current household), household_members (role per household), user_credentials and user_entities (passkeys), report_layouts, Ask chat history (M6), notification read state (M7) |
| Install | households (outside row-level security), rank_definitions, categories (starter set) |

- **Saved reports are shared** in the household; the Reports layout is per person. (Claude's call: a family wants the same saved reports; layout is taste.)
- **Rules and tags are household-wide** and apply to private accounts' transactions too, so categorization is the same everywhere. Only the owner sees those transactions.

### Roles

| | Admin | Member | Guest |
| --- | --- | --- | --- |
| See household net worth, rank, plan, reports, shared accounts | ✓ | ✓ | ✓ read-only |
| Own private accounts | ✓ | ✓ | – |
| Link banks, add accounts, reconnect | ✓ | ✓ | – |
| Recategorize, rules, tags, goals, saved reports | ✓ | ✓ | – |
| Change an account's visibility | its owner | its owner | – |
| Invite, remove, change roles | ✓ | – | – |
| Household settings (name, time zone, currency, reference person) | ✓ | – | – |
| Own profile, About you, passkeys, sign out, leave | ✓ | ✓ | ✓ |

- Spring Security roles become `ROLE_ADMIN`, `ROLE_MEMBER`, `ROLE_GUEST` (replacing `ROLE_OWNER`). **Role and membership are read from the database on every request**, not frozen into the 30-day session at sign-in, so a removal or role change takes effect on the person's next request; a removed person's requests get 401. Guests are refused every non-GET request except their own profile, passkeys, Ask (when it exists; it reads only), and sign-out, with a 403 Problem Details response.
- **Every household always has at least one admin.** Its last admin can't be removed or demoted, and can leave only after making someone else admin, or, when they are its only member, by deleting the household (which permanently deletes its accounts and history, after typing its name to confirm).
- Hiding, closing, renaming, and deleting a shared account: admins and members, as today. Deleting a private account: its owner only.

### Invites

- An admin creates an invite with a role and an optional name; the app shows a link once (copy button). No email is sent.
- **The token is random, shown once, stored only as a hash,** and expires after 3 days. Several pending invites may exist at once; an admin can revoke any of them. Expired and used invites can't be reopened.
- **Every person has an email** (maintainer, Dec 22, 2026). The invite asks the invitee for their email; it stays required and unique, as `users.email` is today, and remains the passkey's user name, so M7 email notifications and later single sign-on work for everyone.
- Opening the link starts an **invite session**, the same pattern as the setup session in ADR 0013: it can only register a passkey (and sign out). The person enters their display name and email, registers a passkey, then signs in with it and lands on Home. The invite is marked used and the session ID and CSRF token rotate.
- Invites are rate-limited and failures never say whether a token existed.

### Accounts: owner and visibility

- `accounts.owner_user_id` and `accounts.visibility` (`shared` or `private`). Connections also record who linked them.
- **New accounts are shared by default.** The add flow (Plaid Link and hand entry) has a "Keep this account private" switch; Account detail's menu has "Make private" / "Share with household", available only to the owner. (Claude's call: no household-level default setting, unlike Sure; one rule is easier to trust.)
- **One rule decides what a person sees:** shared accounts in the household, plus their own private ones. Every account, transaction, snapshot, and Account detail read goes through it. Household totals (net worth, Home cards, rank, plan, Reports, recaps, monthly totals) use shared accounts only.
- **Private accounts in the UI:** they show in their owner's accounts panel in their usual group with a "Private" label and "Not in household totals"; nowhere else.
- **Changing visibility moves the account's whole history** into or out of household totals: the net worth chart and Reports recompute as if it had always been that way (the months the account touches are recomputed, as permanent delete does). **Stored past rank days and rank history are not rewritten;** today is re-evaluated at once, as after any account change, under the normal 14-day rules. (Claude's call; flagged for review.)
- **Transfers across the line:** transfer matching runs over all of the household's accounts, private ones included, on the server. A matched pair with one private side is a transfer (never spending or income). Anyone but the owner sees only the shared side, labeled "Moved to a private account" or "From a private account." It does lower shared net worth and can lower the emergency fund, because that money really left the shared pool.
- **Suggested transfers that touch a private account** (maintainer, Dec 22, 2026): only the private account's owner sees and answers the suggestion. Until it's answered, the shared side stays in Review for everyone as a normal uncategorized outflow. A person may also hand-pair a shared transaction with one of their own private transactions; once paired it shows to others with the "Moved to a private account" label.
- **Monthly totals must exclude private accounts.** Today `monthly_totals` is keyed by user, month, and category, with no account. It holds shared accounts only (Claude's call), and every reader that goes to `transactions` directly (`MonthlyTotalsRepository.COUNTED_ROWS`, filtered Reports, `RankFactsRepository`) applies the same shared-only rule. `COUNTED_ROWS` reads home currency from `households`.
- **Edits are serialized per household:** today's per-user advisory lock (`common/UserWriteLock`, which prevents the Review/sync deadlock) becomes a per-household lock, since two people can now edit the same transactions.

### Leaving and removal

- A person can leave; an admin can remove anyone except the last admin.
- **Shared accounts they own stay**, and the removing admin (or, when someone leaves, the longest-standing admin) becomes the owner. Their connections stay with the household too.
- **Superseded Dec 23, 2026:** their private accounts now move to a new household of their own (or to another household of theirs they choose), never deleted; demotion to guest moves them the same way. See design.md, Households. *Original:* Their private accounts in that household are deleted with the permanent account delete that already exists (transactions, snapshots, provider items removed; Plaid item removed for a private-only connection), unless they first move them to another household they belong to; someone leaving is offered that move. The person is told before confirming.
- Their access to that household ends on their next request (their sessions move to another of their households, or to "Create a household"). In that household they show as "Former member" in the "linked by" history; their login and other households are untouched.
- Household net worth history and rank history do not change on removal.

### Row-level security

- Every household-owned table gets a policy: rows are visible and writable only where `household_id` equals the current household setting. With no setting, nothing is visible.
- The app sets the household on the database connection when it's taken from the pool (a connection-level setting, since much of the JDBC code runs outside transactions) and resets it when it goes back. `@JdbcTest` slices set it through a test helper.
- **`households` itself has no policy.** Background jobs (`RankDaily`, `SnapshotFill`, `PendingCleanup`, `PropertyRefresh`, sync catch-up, the demo seed) loop over households, not users, set each one, and do their work, so they run once per household rather than once per person.
- **Work that starts without a household:** a Plaid webhook finds its household through a narrow `SECURITY DEFINER` lookup by provider and item id; the sync worker claims a job (`sync_jobs` carries `household_id` and is claimed through a similar narrow function), sets that household, then syncs.
- **The `counted_accounts` view is recreated `with (security_invoker = true)`.** A plain view runs with its owner's rights, and the owner (the migration role) bypasses row-level security, so without this every read through it would skip the policy.
- Private-account visibility is enforced in application code (the one rule above), not in the policies, because background jobs such as transfer matching and the rank evaluator must read every account in the household.
- A test proves a household-owned table returns no rows with no household set, and none from a second household.
- New ADR: **0030 Households own the data, guarded by row-level security** (the model, the table split, how the setting is carried, why private visibility stays in code).

### Reports: Household | Just me

Added by the maintainer at approval (Dec 22, 2026): people can see their own report statistics if they choose.

- **A switch at the top of Reports, Household | Just me.** Household (the default) is the shared accounts. **Just me** is the accounts the viewer owns: their private accounts plus the shared accounts they linked. Every card, chart, table, and CSV export follows the switch; the monthly and yearly recaps have the same switch.
- **Computed on request,** as a filtered-by-account query over an indexed date range (allowed by the Dec 13, 2026 performance rule), never from `monthly_totals`, which stays household-only. Nothing new is stored. Must still meet the 500 ms target with the demo seed.
- **Transfers stay transfers** in Just me: money between the viewer's accounts and anyone else's is never spending or income, same as the household view.
- **Saved reports remember the view;** a shared saved report in Just me shows each viewer their own accounts (Claude's call).
- The rank header at the top of Reports stays the household rank in both views.
- Guests own no accounts, so they see Household only, with no switch.
- Not shown in Just me: anything from a private account the viewer doesn't own (the one visibility rule still applies).

### Screens

- **Household switcher** at the top of the rail and in the phone menu: your households, the current one checked, and "New household".
- **Settings → Household** (admins, for the current household): name, time zone, home currency; People: each person with role, change role, remove; pending invites with revoke; "Invite someone". Members and guests see the list of people, read-only, and "Leave household".
- **Reports:** the Household | Just me switch (segmented control), remembered in the browser.
- **Settings → Profile** (everyone): display name, About you (5C), passkeys.
- **Accounts panel:** "Private" label on your own private accounts. Account detail shows "Linked by <name>" on shared accounts.
- **Add flows:** the "Keep this account private" switch.
- **Guests** see the same pages with every editing control hidden (not disabled).
- The rest of Settings (appearance, income, notifications) stays in M7.

## Testing (test first)

Auth and security, so test-first per CLAUDE.md: invite tokens (hash only, expiry, single use, revoke, invite session can only register a passkey), role checks per row of the Roles table (guest 403s), last-admin rule, row-level security (no setting → no rows; second household → no rows), private-account visibility through every read path (accounts, transactions, snapshots, Account detail, net worth, monthly totals, Reports, recaps, CSV export, rank inputs, plan inputs), the private-transfer label and its never-spending rule, visibility changes recomputing totals but not rank history, removal keeping shared and deleting private accounts, and the data migration on a copy of the demo seed. The demo seed still meets the 500 ms target.

## Left to the builder

- Whether households live in `user` or a new `households` package, and the backend/frontend feature names that follow.
- The exact mechanism for setting and resetting the household on pooled connections, and the narrow lookup functions' shapes.
- The order of migrations and when `user_id` columns are dropped.
- The invite rate limiter (none exists in `auth/` yet): in memory, roughly 10 failures per IP per 15 minutes.
- The demo seed's "refuses when the owner already has any account" becomes "when the household already has any account".
- Exact UI copy, kept in each feature's text file.
