# 0020. Sync jobs in Postgres, queued by webhooks and an hourly catch-up

- **Status:** Accepted
- **Date:** 2026-12-05

## Context
Plaid tells us about new data with a webhook and expects an answer within 10 seconds, but a sync (accounts, balances, a page of transactions) can take longer and can fail. Plaid updates a connection one to four times a day, and we have a single user and a single server process, with self-hosters in mind. Webhooks can repeat, arrive out of order, or be missed while the app is down. We need syncs that survive restarts, retry with care, and never run twice at once for one connection.

## Decision
- **Webhooks only queue.** The endpoint verifies the signature, then writes a flag or a `sync_jobs` row and answers `200`. The sync runs later in `SyncWorker`.
- **At most one queued job per connection.** A partial unique index (`connection_id` where `state = 'queued'`) makes a second insert a no-op, so a burst of webhooks makes one job. This replaces de-duplicating by webhook message id: the sync reads everything since its saved cursor, so one job covers all of them.
- **Claiming uses `SKIP LOCKED`.** A worker takes the oldest ready job with `for update skip locked`, so two workers never get the same one. `ConnectionSyncer` also locks the connection's row (`FOR NO KEY UPDATE`) for the whole run, so even a manual sync cannot overlap a queued one. That lock is the weaker kind on purpose: it blocks another sync but not a webhook inserting a job that references the row, so webhooks still answer at once while a sync runs.
- **A running and a queued job can coexist.** A webhook that arrives during a sync queues a second job. When the running one is retried (or requeued at startup) while a queued one exists, the running row is dropped and the queued one stays, taking the later start time. One statement does it (`delete ... returning` into `insert ... on conflict`), so the unique index is never violated.
- **Polling every 5 seconds, not `LISTEN/NOTIFY`.** With a few webhooks a day, a 5-second poll of one indexed table costs nothing, works through any connection pool, and needs no extra connection held open.
- **Backoff, then give up.** A failure (provider unavailable or any other error) retries after 1 minute, 5 minutes, 30 minutes, 2 hours, then 6 hours. The eighth failure marks the job `failed` and it stays for inspection. A login-required or revoked connection is not retried: the status change is the result, and the user must act.
- **Hourly catch-up.** Every hour, each active or reconnect-needed connection with no sync attempt in the last 24 hours gets a job, which covers missed webhooks. At startup, jobs left `running` by a crash go back to `queued` first. A database error at startup is logged and swallowed, so it can never stop the app from starting.

Considered and rejected: a message broker (an extra service for self-hosters to run and secure), and in-memory queues (lost on every restart, so a webhook could be dropped silently).

## Consequences
The queue, the connection data, and the sync results share one database and one backup. Jobs are not instant: a sync starts up to 5 seconds after its webhook. v1 assumes a single app instance. The startup step requeues every `running` job, including any another instance is still running, so a second instance would make some jobs run twice. That is harmless, not unsafe: the connection's row lock still stops two syncs of one connection from overlapping, and the second run resumes from the cursor the first saved. Running several instances properly (for example, a heartbeat or lease on each running job) is left for when it is needed. Failed jobs need a look in the database until the connections screen shows them. The webhook endpoint is the one unauthenticated, CSRF-exempt route; its security rests entirely on the signature check.
