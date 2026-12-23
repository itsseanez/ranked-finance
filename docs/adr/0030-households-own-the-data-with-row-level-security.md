# 0030. Households own the data, guarded by row-level security

- **Status:** Accepted
- **Date:** 2026-12-22

## Context
Ranked Finance was built for one user: every table carries `user_id`, and design.md ruled out shared accounts and household ranks (Dec 5, 2026). The maintainer now wants to use it with their family: several people, each with their own passkey, climbing one household rank, with accounts that are shared or private ([Households design](../superpowers/specs/2026-12-22-households-design.md)).

Options considered:
- **Keep `user_id` and treat the admin's id as the household.** Cheap at first, but private accounts and "who linked this" need a real owner, and 1.0 API tokens and audit trails would name the wrong person.
- **The household owns the data.** Household-owned tables move to `household_id`; personal things (passkeys, About you, chat) stay on `user_id`; accounts get an owner and a visibility. Scoping is enforced in application code.
- **The same, plus Postgres row-level security.** The database refuses rows outside the current household, so a forgotten `WHERE household_id = ?` returns nothing.

## Decision
The household owns the money, and every household-owned table has a row-level security policy that admits only rows whose `household_id` matches a setting the app puts on each pooled connection (and resets when it returns). With no setting, no rows are visible. Private-account visibility (shared accounts plus the viewer's own private ones) is enforced in application code, not in policies, because background jobs such as transfer matching and the rank evaluator must read every account in the household.

## Consequences
- A missing household filter fails closed. Policies apply to the app role because it doesn't own the tables (ADR 0015); migrations run as the owner and bypass them, so backfills work.
- Views over household tables must be `security_invoker`; a plain view runs as its owner and would skip the policy. `counted_accounts` is recreated that way.
- Background jobs loop over households and set each before working. Work that starts with no household (a Plaid webhook, claiming a sync job) goes through narrow `SECURITY DEFINER` lookups. `households` itself has no policy.
- `@JdbcTest` slices and other tests must set the household; a test proves no rows are visible without it.
- Starter category rules have no household, so the policy lets every household read them but the app can't write them through the table. StarterData reloads them at each startup through one `SECURITY DEFINER` function, `replace_starter_rules`, which can only swap the whole starter set. The trade-off is that the app role can still rewrite the install-wide starter rules, as it could before row-level security. The alternative was a repeatable Flyway migration that loads them as the owner, which would tie edits to `starter-rules.json` to migrations instead of a restart.
- Per-user locks and jobs become per household (`UserWriteLock` included).
- A later hosted version with many households needs signup and billing, not a data model change.
