# "Always do this" on Account detail

Decided Dec 10, 2026. Status: awaiting approval. Size: a small change.

## Why
`docs/design.md` says changing a category offers "Always do this for [merchant]", which saves a user
rule that re-files every past and future transaction from that merchant (except rows set by hand).
Only the Money page's Uncategorized review offers it. On Account detail the picker changes one row,
so fixing a repeated mistake (24 Sandbox "AUTOMATIC PAYMENT - THANK" rows filed as Personal loan)
means 24 edits.

## Approaches
1. **Ask after the pick (chosen).** The row saves at once; a prompt under the row offers
   "Always do this". Out of the way for one-offs, next to the change for keyboard and screen readers.
2. A checkbox at the bottom of the picker's subcategory list. One step, but you decide before
   picking, it clutters the menu just made shorter, and it's easy to miss. Not chosen.

## Design
- After a category change succeeds on an Account detail row whose `merchantKey` isn't blank, a
  line appears under that row: `Do this for every "<name>"?` with an **Always do this** button and a
  **✕** dismiss button (`<name>` is the merchant, or the description when there's no merchant, as
  the row already shows it).
- **Always do this** re-sends the same category with `alwaysForMerchant: true` (the existing
  `PATCH /api/v1/transactions/{id}/category`; no backend change). While it runs, the button is
  disabled; on success the prompt is replaced by a short confirmation (`Done: every "<name>" is now
  <category>.`) that clears with the next change; on failure the row's existing error line shows the
  message.
- Only one prompt at a time: it belongs to the most recently changed row and goes away when another
  row changes, on ✕, or when the row scrolls out of the virtualized list.
- `role="status"` on the prompt line so screen readers hear it; both buttons keyboard-usable with
  visible focus. Copy lives in `features/accounts/text.ts`.
- No count of affected rows (the API doesn't return one).

## Non-goals
- The prompt on the Money review (it already has its checkbox); editing or deleting saved rules.

## Tests
Behavior tests for the row: the prompt appears after a change; Always sends
`alwaysForMerchant: true` with the same category; ✕ hides it without a request; no prompt when the
row has no merchant key; a second row's change moves the prompt.
