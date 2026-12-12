# 0027. Drag and drop with dnd-kit

- **Status:** Accepted
- **Date:** 2026-12-11

## Context

On the Plan page, personal goals sit in the gaps between rank sections, and the user moves them: within a gap, or into another gap, including an empty one between two ranks. Rank steps never move. Moving has to work by mouse, touch, and keyboard, and a screen reader has to hear what is happening (the app's accessibility rule: everything keyboard-usable, color never the only signal). The library must be AGPL-compatible and small.

Options considered:

- **dnd-kit** (`@dnd-kit/core` and `@dnd-kit/sortable`, MIT). Pointer, touch, and keyboard sensors; sortable lists across several containers; a live region with announcements and instructions we can write ourselves.
- **Native HTML drag and drop.** No dependency, but it has no keyboard or touch support, and its drag image and drop rules differ between browsers.
- **Move up / Move down buttons only.** Accessible and simple, but clumsy across many gaps: moving a goal past three ranks takes many presses and no sense of where it lands.

## Decision

Use dnd-kit, pinned to exact versions `@dnd-kit/core` 6.3.1 and `@dnd-kit/sortable` 10.0.0, for its keyboard sensor and screen-reader announcements. Licenses checked: MIT. Only goals are sortable; rank steps are neither draggable nor drop targets. The announcements and keyboard instructions come from `features/plan/text.ts`. Move up and Move down stay in each goal's menu as the fallback.

## Consequences

Keyboard drag works the same way as pointer drag: focus the handle, Space to lift, arrows to move, Space to drop, Escape to cancel. A drop is shown at once and rolled back if the server refuses it. The API sends only gaps that hold goals, so the page adds the empty gaps itself while dragging (`routeSlots` in `lib/plan.ts`). jsdom can't measure layout, so tests cover the menu moves and the pure gap helpers, not the drag gesture itself. Pinning the versions means upgrades are deliberate.
