# Two-Step Category Picker Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Replace the long native category `<select>` with a menu that lists main categories first, then only the chosen group's subcategories.

**Architecture:** `components/CategorySelect.tsx` keeps its props but becomes a menu button following the same ARIA menu-button pattern as `components/Menu.tsx`. The menu opens in a portal (`createPortal` to `document.body`), positioned from the trigger's bounding box, so the virtualized transaction list can't clip it. Callers (`features/accounts/TransactionList.tsx`, `features/money/UncategorizedRow.tsx`) don't change.

**Tech Stack:** React 19, TypeScript, Tailwind v4, `lucide-react`, Vitest with Testing Library and `user-event`.

**Spec:** `docs/superpowers/specs/2026-12-10-two-step-category-picker-design.md`

## Global Constraints

- Props stay the same: `categories: CategoryGroup[]`, `value: string`, `onChange(categoryKey: string)`, `placeholder: string`, plus the passthroughs callers use: `aria-label`, `className`, `disabled`.
- `categories` comes from `useCategories()` and already leaves Uncategorized out.
- A group with exactly one category is chosen in one click. Its row has no "›".
- The menu opens on the group list with the current group marked. The current subcategory has a check.
- Keys:
  - Enter, Space or ArrowDown on the trigger opens the menu.
  - ArrowUp and ArrowDown move, and Home and End jump.
  - Enter or Space opens a group or picks a subcategory. ArrowRight also opens a group.
  - ArrowLeft or "‹ Back" returns to the groups.
  - Escape closes without a change and returns focus to the trigger. Tab closes without a change.
  - Clicking outside closes without a change.
- ARIA: the trigger has `aria-haspopup="menu"`, `aria-expanded` and `aria-label` (from the caller). The list has `role="menu"` and each item has `role="menuitem"`. Focus is visible (`focus-visible:outline-accent`).
- Each group row shows its tile, using `categoryLook(group.key)` from `components/category-icons.ts` at a smaller size. The tile is `aria-hidden`.
- The menu fits at phone width: max width `min(18rem, 100vw - 2rem)`. It opens above the trigger when there isn't room below, and the list scrolls inside if it's taller than the space.
- Copy ("Back") lives in one place in the component file, as a `text` constant.
- No new dependencies. Tests cover behavior only, not layout.

## Review Focus

1. **The row's current category isn't in the list** (an unknown key, or `""`). The trigger shows the placeholder, and the menu opens on the groups with nothing marked. Pinned by `unknownValueShowsPlaceholder`.
2. **A disabled trigger** (a save in flight). Clicking it does nothing and no menu opens. Pinned by `disabledDoesNotOpen`.
3. **Picking the category the row already has** must not call `onChange`, so it doesn't send a pointless save. Pinned by `pickingTheCurrentCategoryDoesNotCallOnChange`.
4. **The page scrolls while the menu is open** (the virtualized list). The menu closes instead of floating away from its row. Pinned by `scrollingClosesTheMenu`.
5. **Two pickers on one page** (many rows). Opening one row's menu while another is open leaves only one open, because clicking outside closes the first. Covered by the outside-click rule and `outsideClickClosesWithoutChange`.

---

### Task 1: Two-step `CategorySelect`

**Files:**
- Modify: `frontend/src/components/CategorySelect.tsx` (rewrite the body, keep the exported name and props)
- Test: `frontend/src/components/CategorySelect.test.tsx` (new)

**Interfaces:**
- Consumes: `categoryLook(key)` from `@/components/category-icons`, and `CategoryGroup` from `@/lib/categories`. Each group has `key`, `name` and `categories?: { key, name }[]`.
- Produces: the same `CategorySelect` export, so callers are unchanged.

- [ ] **Step 1: Write the failing tests** in `CategorySelect.test.tsx`

Use a small fixture:
- `food` (Food and dining) with `food.groceries` (Groceries) and `food.coffee` (Coffee)
- `personal` (Personal care) with only `personal.care` (Personal care)
- `transport` (Transportation) with `transport.gas` (Gas)

Render with `aria-label="Category for Kroger"`, `placeholder="Uncategorized"` and a `vi.fn()` `onChange`. Use `userEvent` throughout.

| test | does | asserts |
|---|---|---|
| `showsCurrentCategoryOnTrigger` | `value="food.coffee"` | the button named "Category for Kroger" has text "Coffee" |
| `opensOnGroupsOnly` | click the trigger | menu items are exactly "Food and dining", "Personal care", "Transportation"; no "Groceries" |
| `groupThenSubcategoryCallsOnChange` | click trigger → "Food and dining" → "Groceries" | `onChange` called once with `"food.groceries"`; menu gone; trigger focused |
| `oneCategoryGroupPicksDirectly` | click trigger → "Personal care" | `onChange("personal.care")`; menu gone |
| `backReturnsToGroups` | open → "Food and dining" → "Back" | items are the three groups again |
| `keyboardFlow` | focus trigger, `{ArrowDown}` (opens, focus on Food and dining), `{Enter}` (focus on Groceries), `{ArrowDown}` (Coffee), `{Enter}` | `onChange("food.coffee")` |
| `arrowLeftGoesBack` | open, Enter on Food and dining, `{ArrowLeft}` | groups shown; focus on "Food and dining" |
| `escapeClosesWithoutChangeAndRefocuses` | open, `{Escape}` | no menu; `onChange` not called; trigger focused |
| `outsideClickClosesWithoutChange` | open, click `document.body` | no menu; `onChange` not called |
| `unknownValueShowsPlaceholder` | `value="nope"` | trigger text "Uncategorized"; open → no item has `aria-current`/check |
| `currentGroupAndSubcategoryAreMarked` | `value="food.coffee"`, open | "Food and dining" item has `aria-current="true"`; after opening it, "Coffee" has `aria-current="true"` |
| `pickingTheCurrentCategoryDoesNotCallOnChange` | `value="food.coffee"`, open → Food and dining → Coffee | `onChange` not called; menu closed |
| `disabledDoesNotOpen` | `disabled`, click trigger | no `role="menu"` in the document |
| `scrollingClosesTheMenu` | open, `fireEvent.scroll(window)` | no menu |

- [ ] **Step 2: Run the tests to verify they fail**

Run: `cd frontend && npx vitest run src/components/CategorySelect.test.tsx`
Expected: FAIL. The trigger is still a `<select>`, so there's no button or menu items.

- [ ] **Step 3: Rewrite `CategorySelect`**

- Copy the open, close, focus and keyboard handling from `components/Menu.tsx`, and add a `view` state: `{ kind: "groups" } | { kind: "group"; key: string }`.
- When a group opens, focus moves to its first subcategory, and "Back" is the item above it. When you go back, focus lands on the group you came from.
- The menu goes in `createPortal(..., document.body)` with `position: fixed`, at the trigger's `getBoundingClientRect()`. It flips above the trigger when the space below is less than the menu's height, and its height is capped by the available space with `overflow-y: auto`.
- Close the menu on `scroll` (capture phase, on `window`) and on `resize`.
- The trigger is a `<button type="button">` that takes the caller's `className` and `disabled`. It keeps a small `ChevronDown` icon so it still looks clickable.
- Mark current items with `aria-current="true"` and a `Check` icon. Group rows end in a `ChevronRight` unless the group has a single category.

- [ ] **Step 4: Run the tests, format and lint**

Run: `cd frontend && npx vitest run && npx tsc --noEmit -p . && npm run format && npm run lint`
Expected: all tests pass, including the existing `UncategorizedRow`/Money tests. If an existing test drove the old `<select>` with `selectOptions`, update it to click through the menu instead, and note that in the report.

- [ ] **Step 5: Check it in the browser**

Check Account detail and the Money uncategorized review, in light and dark mode and at phone width (≤ 400 px):
- The menu isn't clipped by the list.
- It flips upward near the bottom of the window.
- Focus rings are visible.

- [ ] **Step 6: Commit**

```bash
git add frontend/src/components frontend/src/features  # includes any existing test updated in Step 4
git commit -m "feat(web): pick a main category first, then its subcategory"
```
