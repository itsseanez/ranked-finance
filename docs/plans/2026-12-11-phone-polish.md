# Phone Polish Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** On a phone the app behaves and moves like a phone app. Safari no longer zooms, menus no longer close by themselves, the page no longer scrolls behind overlays, and the chart can be scrubbed with a finger. The menu, dialogs and the category picker slide in, and taps give feedback.

**Architecture:**
- **One shared scroll-lock hook.** `lib/use-scroll-lock.ts` is used by every overlay.
- **One shared bottom-sheet look.** Phone layout is below 640px, matched with Tailwind's `sm:`.
  - **Bottom sheet:** `Modal` and `CategorySelect` slide up from the bottom of the screen.
  - **From 640px up:** they keep today's centered dialog and floating menu.
- **Touch rules live in `styles/theme.css`.**
  - 16px inputs on coarse pointers.
  - Press feedback.
  - No grey tap flash.
- **Motion tokens.** Every enter animation uses the existing tokens (`menu-down`/`menu-up` at 200ms, plus a new `sheet-up` and `drawer-in` at 200ms), and every one has `motion-reduce:animate-none`.

**Tech Stack:** React 19, Tailwind v4, Vitest + Testing Library (jsdom), recharts 3.

**Spec:** `docs/design.md`:
- "Navigation" (phone width uses a top bar with a menu, never bottom tabs);
- the "Look" notes for motion, decided Dec 11, 2026: 150ms hovers, 200ms for things that open, close or move;
- "Accessibility".

## Global Constraints

- **Phone breakpoints:**
  - Below `sm` (640px), dialogs and the category picker are bottom sheets.
  - The phone shell (top bar and menu) is still everything below 900px.
- **Motion:**
  - Enter animations take 200ms, using `cubic-bezier(0.16, 1, 0.3, 1)` for the slide and the menu-open timing.
  - Exits are instant. A component that unmounts can't animate out without delaying every caller, so no exit animations.
  - Reduced motion turns every new animation off.
- **Sheets:**
  - Full width, pinned to the bottom, `rounded-t-2xl`.
  - `max-h-[85dvh]` with their own scroll.
  - A 36×4px grab bar centered at the top. It's decorative (`aria-hidden`) and has no drag-to-dismiss.
  - Bottom padding is `max(1.5rem, env(safe-area-inset-bottom))`.
  - The backdrop is the existing `bg-black/40` and fades in over 200ms.
- **Inputs:** on `(pointer: coarse)`, `input`, `select` and `textarea` get `font-size: 16px`, so iOS doesn't zoom. Desktop sizes are unchanged.
- **Press feedback:**
  - On `(hover: none)`: `a:active`, `button:active:not(:disabled)`, `[role="menuitem"]:active` and `label:active` get `opacity: 0.7`. It eases through the existing 150ms transition.
  - Globally: `-webkit-tap-highlight-color: transparent`.
- **Index viewport meta:** `width=device-width, initial-scale=1.0, viewport-fit=cover`, so `env(safe-area-inset-*)` works.
- **Keep what already works:** keyboard use, focus trapping in `Modal`, focus return, Escape to close, and visible focus rings. These don't change.
- **Tests:** test-first for the behavior in Tasks 1–3. No tests for styling or animation (CLAUDE.md).

## Review Focus

1. **A dialog opened from the phone menu, or a sheet inside a dialog.** Locks nest: closing the inner overlay must not unlock the page while the outer one is open. Pinned by `nestedLocksUnlockOnlyWhenTheLastCloses` (Task 1).
2. **iOS hides the address bar while the category picker is open.** That's a height-only resize, and it must not close the picker. A rotation, which changes the width, still closes it. Pinned by `heightOnlyResizeKeepsTheMenuOpen` (Task 2).
3. **A finger drag that's mostly vertical on the chart** still scrolls the page (`touch-action: pan-y`). A horizontal drag scrubs. Pinned by `pointIndexAt` tests for the edges, plus the browser check (Task 3).
4. **A sheet taller than the screen**, such as Add asset with an address lookup, scrolls inside the sheet, and its buttons stay reachable above the home indicator. Browser check (Task 4).
5. **Reduced motion.** No slide, fade or morph anywhere. Browser check with the OS setting on (Task 6).

---

### Task 1: Shared scroll lock

**Files:**
- Create: `frontend/src/lib/use-scroll-lock.ts`, `frontend/src/lib/use-scroll-lock.test.ts`
- Modify: `frontend/src/components/Modal.tsx`, `frontend/src/app/shell/PhoneBar.tsx` (the menu, while open)

**Interfaces:**
- Produces: `useScrollLock(active: boolean): void`.
  - While any caller is active, `document.documentElement.style.overflow === "hidden"`.
  - It keeps a module-level count, so locks nest, and it restores the previous value when the count returns to 0.

- [ ] **Step 1: Write the failing tests**
  - `locksWhileActive`: render a component calling `useScrollLock(true)`. The overflow is `"hidden"`. After unmount, the overflow is `""`.
  - `nestedLocksUnlockOnlyWhenTheLastCloses`: two locked components. Unmounting one keeps `"hidden"`. Unmounting both gives `""`.
  - `inactiveDoesNothing`: `useScrollLock(false)` leaves the overflow `""`.
- [ ] **Step 2: Run** `cd frontend && npx vitest run src/lib/use-scroll-lock.test.ts`. Expected: FAIL (module missing).
- [ ] **Step 3: Implement** the hook. Call `useScrollLock(true)` in `Modal`, and `useScrollLock(menuOpen)` in `PhoneBar`.
- [ ] **Step 4: Run** `npx vitest run`. Expected: PASS.
- [ ] **Step 5: Commit** `fix(web): stop the page scrolling behind dialogs and the phone menu`

### Task 2: The category picker survives iOS resizes and becomes a sheet on phones

**Files:**
- Modify: `frontend/src/components/CategorySelect.tsx`
- Test: `frontend/src/components/CategorySelect.test.tsx` (create it if it doesn't exist; otherwise extend the existing test file for this component)

**Interfaces:**
- Consumes: `useScrollLock` (Task 1), `useMediaQuery` (`lib/use-media-query.ts`).

- [ ] **Step 1: Write the failing tests**
  - `heightOnlyResizeKeepsTheMenuOpen`: open the menu, change `window.innerHeight`, and dispatch `resize`. The menu is still open.
  - `widthResizeClosesTheMenu`: open the menu, change `window.innerWidth`, and dispatch `resize`. The menu is closed.
- [ ] **Step 2: Run** the test file. Expected: FAIL on the first test.
- [ ] **Step 3: Implement.**
  - `onResize` closes the menu only when `window.innerWidth` differs from its value when the menu opened.
  - Below 640px (`useMediaQuery("(max-width: 639px)")`):
    - The menu renders as a bottom sheet over a fading backdrop. The backdrop is a click target that closes without a change.
    - It has a grab bar, the `sheet-up` animation, and `useScrollLock(open)`.
    - Page scroll can't happen while it's open, so the scroll listener doesn't close it.
    - Rows are at least 48px tall.
  - At 640px and up, the menu stays exactly as it is.
  - The two-step groups/subcategories flow, focus handling and keyboard behavior are the same in both layouts.
- [ ] **Step 4: Run** `npx vitest run`. Expected: PASS.
- [ ] **Step 5: Commit** `feat(web): show the category picker as a bottom sheet on phones`

### Task 3: Scrub the net worth chart with a finger

**Files:**
- Create: `frontend/src/features/home/chart-index.ts`, `frontend/src/features/home/chart-index.test.ts`
- Modify: `frontend/src/features/home/NetWorthChart.tsx`

**Interfaces:**
- Produces: `pointIndexAt(x: number, width: number, count: number, inset: number): number`. It returns the index of the point nearest to `x` (the pixel offset inside the chart box), given `inset` pixels of plot margin on each side. It's clamped to `[0, count - 1]`.

- [ ] **Step 1: Write the failing tests** (`chart-index.test.ts`):
  - `pointIndexAt(8, 216, 3, 8)` gives 0.
  - `pointIndexAt(108, 216, 3, 8)` gives 1.
  - `pointIndexAt(208, 216, 3, 8)` gives 2.
  - `pointIndexAt(-50, 216, 3, 8)` gives 0.
  - `pointIndexAt(9999, 216, 3, 8)` gives 2.
  - `pointIndexAt(100, 216, 1, 8)` gives 0.
- [ ] **Step 2: Run** the test file. Expected: FAIL (module missing).
- [ ] **Step 3: Implement**
  - Use `pointIndexAt`. On the slider `div`:
    - add `onPointerDown` and `onPointerMove` handlers that act only when `event.pointerType === "touch"`;
    - set `setPicked(pointIndexAt(event.clientX - box.left, box.width, points.length, 8))`, where `8` is the chart's existing horizontal margin;
    - add `onPointerUp` and `onPointerCancel` handlers that keep the picked point.
  - Add the class `touch-pan-y`, so vertical drags still scroll the page.
  - Mouse behavior is unchanged.
- [ ] **Step 4: Run** `npx vitest run`. Expected: PASS.
- [ ] **Step 5: Commit** `feat(web): scrub the net worth chart by dragging a finger`

### Task 4: Dialogs become bottom sheets on phones

**Files:**
- Modify: `frontend/src/components/Modal.tsx`, `frontend/src/styles/theme.css` (add the `sheet-up` and `fade-in` backdrop tokens if they're missing; `fade-in` already exists)

- [ ] **Step 1: Implement.**
  - Below `sm`, the panel is pinned to the bottom per the Sheets line in Global Constraints, with `animate-sheet-up`.
  - From `sm` up, the panel is centered as today, with the `menu-down`-style fade and scale.
  - The backdrop uses `animate-fade-in`.
  - Add `--animate-sheet-up: sheet-up 200ms cubic-bezier(0.16, 1, 0.3, 1)`, with keyframes from `translateY(100%)` to `0`.
  - Focus trap, Escape and focus return are unchanged.
- [ ] **Step 2: Run** `npx vitest run`. The existing dialog tests are the regression net. Expected: PASS.
- [ ] **Step 3: Commit** `feat(web): open dialogs as bottom sheets on phones`

### Task 5: The phone menu slides in, and the menu button morphs

**Files:**
- Modify: `frontend/src/app/shell/PhoneBar.tsx`, `frontend/src/styles/theme.css`

- [ ] **Step 1: Implement.**
  - **Phones (below 640px):** the full-screen menu panel animates with `menu-down`.
  - **Tablets (640px and up):** the 320px drawer animates with a new `drawer-in` (200ms, from `translateX(-100%)`), and its backdrop fades.
  - **Menu button:** both icons are always rendered, stacked. The inactive one is `opacity-0 rotate-90` (or `-rotate-90`), and they cross-fade and rotate over 200ms (`transition-[opacity,transform]`).
- [ ] **Step 2: Run** `npx vitest run`. Expected: PASS.
- [ ] **Step 3: Commit** `feat(web): animate the phone menu and its button`

### Task 6: Touch basics, and the phone browser check

**Files:**
- Modify: `frontend/src/styles/theme.css`, `frontend/index.html`, `docs/design.md`

- [ ] **Step 1: Implement**
  - The Inputs, Press feedback and viewport-meta lines from Global Constraints.
- [ ] **Step 2: Run** `cd frontend && npx vitest run && npx tsc --noEmit -p . && npm run format && npm run lint && npx vite build`. Expected: all clean.
- [ ] **Step 3: Browser check** on an iPhone over `npm run dev -- --host`, or Chrome's device toolbar at 375×812:
  - Tapping the transaction search doesn't zoom.
  - The category picker opens as a sheet and survives scrolling the list.
  - The page doesn't move behind the menu or a dialog.
  - Dragging across the chart scrubs, and a vertical drag scrolls.
  - The menu and the sheets slide in.
  - Taps dim briefly.
  - The Road to Legend ladder fits at 375px. If it doesn't, report it rather than redesigning it here.
  - With reduced motion on, nothing animates.

  If you can't sign in, say so.
- [ ] **Step 4:** Add the phone motion and touch rules to the "Look" notes in `docs/design.md`.
- [ ] **Step 5: Commit** `feat(web): touch feedback, no zoom on inputs, and safe-area support`
