# 0026. Generate rank steps on every read

- **Status:** Accepted
- **Date:** 2026-12-11

## Context
The Plan page shows an ordered route of steps. Some come from the ladder (add an account, pay off a debt, build the emergency fund) and some are the user's own goals. Options considered:

- **A `plan_steps` table holding the rank steps.** Rejected. It would need syncing on every account, balance, and rule change, and a stale row could show a step for a debt that is already paid off, which breaks the rule that ranks and plan use only real numbers.

## Decision
Rank steps are generated from today's rank snapshot on every read. Only the user's own choices are stored: goals, the payoff order, and loan routes (`plan_goals`, `plan_settings`, `plan_loan_routes`).

## Consequences
- A step is never stale: it exists exactly while its rank rule fails today.
- Steps can't carry history, so step ids are stable strings built from the rank, the action, and the account, and goals anchor to a rank gap (`after_rank`), not to a step id.
- Each read recomputes steps from the facts the rank pages already read, so the plan must stay within the same fact windows to keep its speed budget.
