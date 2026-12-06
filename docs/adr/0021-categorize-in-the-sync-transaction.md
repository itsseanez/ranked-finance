# 0021. Categorize transactions inside the sync's transaction

- **Status:** Accepted
- **Date:** 2026-12-05

## Context
Every transaction needs a category from one pipeline (hand-set, your rules, starter rules, the provider's category mapped, then Uncategorized). Spending, bill cards, and Gold's target all read categories, so a transaction without one gives wrong numbers. Transfer suggestions and monthly totals (later in M3a) depend on the same rows. The categorizing code lives in the `categories` module, and the code that saves synced rows lives in `sync`. Spring Modulith's `ModularityTest` fails on a cycle between modules, and `categories` already needs to know about the normalized tables `sync` writes.

## Decision
Categorize before the sync commits, so a sync never leaves uncategorized rows and a failure rolls both back.

- `sync` publishes a `TransactionsChanged` event (the user, the ids it added or modified, and the months of every added, modified, or removed row) inside its `TransactionTemplate`.
- `categories` handles it with `@TransactionalEventListener(phase = BEFORE_COMMIT)`: it categorizes the rows, then (Tasks 5 and 4) makes transfer suggestions and recomputes the touched months' totals, all on the sync's connection.
- A posted row that replaces a pending one is saved first, takes a hand-set category from the pending row, and only then is the pending row deleted. The provider upsert never writes the category columns, so your category survives a provider update.
- Rows saved before this existed, or while the category list wasn't loaded, are categorized by a startup backfill in batches of 1,000. A failure there is logged with a fixed message and never stops startup.

Considered and rejected:
- **An after-commit, asynchronous listener.** Rows would be briefly uncategorized, and an event lost to a crash between commit and handling would leave them that way, so it needs an event-publication registry (Spring Modulith's, with its own table and retries) to be reliable.
- **Calling `categories` from `sync` directly.** `categories` reads `sync` types, so this is a module cycle that `ModularityTest` rejects, and it would tie the sync to every module that cares about transactions.

## Consequences
Categorization, transfer suggestions, and totals commit or roll back with the sync, so readers never see half of it. Categorization time adds to the sync transaction, and to how long the connection's row lock is held. That's fine at 500 rows per page: one query loads the rows' facts and one batch writes the changes. Anything else that changes transactions (the 14-day pending cleanup, imports, the demo seed) must publish `TransactionsChanged` inside a transaction too; an event published with no transaction open is silently dropped.
