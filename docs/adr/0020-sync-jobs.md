# 0020. Sync jobs in Postgres, queued by webhooks and an hourly catch-up

- **Status:** Accepted
- **Date:** 2026-12-05

## Context
Plaid tells us about new data with a webhook and expects an answer within 10 seconds, but a sync (accounts, balances, a page of transactions) can take longer and can fail. Plaid updates a connection one to four times a day, and we have a single user and a single server process, with self-hosters in mind. Webhooks can repeat, arrive out of order, or be missed while the app is down. We need syncs that survive restarts, retry with care, and never run twice at once for one connection.

## Decision
- **Webhooks only queue.** The endpoint verifies the signature, then writes a flag or a `sync_jobs` row and answers `200`. The sync runs later in `SyncWorker`.
- **At most one queued job per connection.** A partial unique index (`connection_id` where `state = 'queued'`) makes a second insert a no-op, so a burst of webhooks makes one job. This replaces de-duplicating by webhook message id: the sync reads everything since its saved cursor, so one job covers all of them.
- **Claiming uses `SKIP LOCKED`.** A worker takes the oldest ready job with `for update skip locked`, so two workers never get the same one. `ConnectionSyncer` also locks the connection's row (`FOR UPDATE`) for the whole run, so even a manual sync cannot overlap a queued one.
- **Polling every 5 seconds, not `LISTEN/NOTIFY`.** With a few webhooks a day, a 5-second poll of one indexed table costs nothing, works through any connection pool, and needs no extra connection held open.
- **Backoff, then give up.** A failure (provider unavailable or any other error) retries after 1 minute, 5 minutes, 30 minutes, 2 hours, then 6 hours. The eighth failure marks the job `failed` and it stays for inspection. A login-required or revoked connection is not retried: the status change is the result, and the user must act.
- **Hourly catch-up.** Every hour, each active or reconnect-needed connection with no sync attempt in the last 24 hours gets a job, which covers missed webhooks. At startup, jobs left `running` by a crash go back to `queued` first.

Considered and rejected: a message broker (an extra service for self-hosters to run and secure), and in-memory queues (lost on every restart, so a webhook could be dropped silently).

## Consequences
The queue, the connection data, and the sync results share one database and one backup. Jobs are not instant: a sync starts up to 5 seconds after its webhook. Running several app instances is safe because of `SKIP LOCKED` and the row lock, but each instance runs its own catch-up, which only enqueues and is de-duplicated by the unique index. Failed jobs need a look in the database until the connections screen shows them. The webhook endpoint is the one unauthenticated, CSRF-exempt route; its security rests entirely on the signature check.
