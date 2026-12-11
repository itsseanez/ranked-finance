# Two-step category picker

Decided Dec 10, 2026. Status: awaiting approval. Size: a small change.

## Why
Changing a transaction's category opens one long browser list (19 groups, about 64 categories).
That's too much at once. The maintainer wants the main category first, then only its subcategories.

## Goals
- Clicking a row's category opens a menu that lists only the main categories (groups), each with
  its colored tile icon from `category-icons.ts`.
- Choosing a group shows only that group's subcategories, with "‹ Back" at the top to return.
- A group with exactly one category is chosen in one click (Personal care, Services, Uncategorized).
- Used everywhere `CategorySelect` is used today: Account detail rows and the Money screen's
  uncategorized review, so both behave the same.

## Non-goals
- Search inside the picker; creating or renaming categories; changing the "Always do this" flow.

## Anti-goals
- Losing keyboard use or screen-reader labels that the native select gave for free.
- A menu that can't fit at phone width or gets cut off by the transaction list's scrolling.

## Approaches
1. **Two-step menu (chosen).** A custom popover that switches from groups to subcategories.
   Compact in a row and matches the icons; more work because it's custom.
2. Two dropdowns side by side (group, then subcategory). Simple and natively accessible, but two
   controls per row is cramped and shows more, not less. Not chosen.

## Design
- `components/CategorySelect.tsx` keeps its props (`categories`, `value`, `onChange`, `placeholder`,
  `aria-label`, `className`, `disabled`), so callers don't change. The trigger is a button showing
  the current category's name (or the placeholder), styled by the caller's `className` as today.
- The menu opens below the trigger (above it when there's no room), on top of the page so the
  virtualized list doesn't clip it. It opens on the group list with the current group marked;
  a group row ends in "›" unless it has one category; the current subcategory has a check.
- Choosing a subcategory calls `onChange(key)` and closes the menu. Escape, clicking outside, or
  Tab closes it without changing anything; focus returns to the trigger.
- Keyboard: arrow keys move, Enter/Space open a group or pick, Left arrow or "‹ Back" returns to the
  groups, Home/End jump. ARIA menu pattern (`aria-haspopup`, `aria-expanded`, `role="menu"`,
  `menuitem`), visible focus ring, labels from the caller's `aria-label`.
- Copy ("Back") lives in the component's text, one place.

## Left to the builder
- Whether to build the popover by hand or with a small headless library already in the project
  (no new dependency unless one is AGPL-compatible and justified).
- Tests: a few behavior tests with Testing Library (pick group then subcategory calls onChange;
  one-category group picks directly; Escape closes without a change and returns focus; Back
  returns). No layout tests.
