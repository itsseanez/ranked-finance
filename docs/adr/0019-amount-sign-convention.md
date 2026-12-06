# 0019. Positive amounts mean money in

- **Status:** Accepted
- **Date:** 2026-12-05

## Context
Plaid reports a purchase as a positive `amount` and a deposit as negative, the opposite of a ledger. Bank files differ too: CSVs often have separate debit and credit columns, and OFX uses signed amounts. If each source keeps its own sign, every query has to know where a row came from, and a missed flip turns spending into income.

## Decision
In our tables and everywhere outside `sync/` and `imports/`, a positive transaction amount is money in and a negative one is money out. The flip from Plaid happens once, in `sync/plaid` (`PlaidTransactions.toProvider`). File imports normalize to the same rule. Debt balances (credit cards, loans) are stored as positive amounts owed, which matches what Plaid reports, and rank and net-worth code subtracts them.

## Consequences
Spending, refunds (a refund is negative spending), and income read the same way for every source. Each new provider or import format needs a test for its sign. Anyone reading raw Plaid data, such as the spike notes, must remember it is the opposite.
