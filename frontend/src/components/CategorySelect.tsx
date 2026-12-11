import { Check, ChevronDown, ChevronLeft, ChevronRight } from "lucide-react";
import {
  useEffect,
  useId,
  useLayoutEffect,
  useRef,
  useState,
  type CSSProperties,
  type KeyboardEvent,
  type Ref,
} from "react";
import { createPortal } from "react-dom";
import { categoryLook } from "@/components/category-icons";
import type { CategoryGroup } from "@/lib/categories";
import { useMediaQuery } from "@/lib/use-media-query";
import { useScrollLock } from "@/lib/use-scroll-lock";

const text = {
  back: "Back",
};

type CategorySelectProps = {
  categories: CategoryGroup[];
  /** The chosen category's key; "" (or a key not in the list) shows the placeholder. */
  value: string;
  /** Called with the chosen category's key; never called for the category already chosen. */
  onChange: (categoryKey: string) => void;
  /** Shown while nothing that can be chosen is selected ("Choose a category", "Uncategorized"). */
  placeholder: string;
  "aria-label"?: string;
  className?: string;
  disabled?: boolean;
  /** The trigger button, so a caller can move focus back to it. */
  ref?: Ref<HTMLButtonElement>;
};

type View = { kind: "groups" } | { kind: "group"; key: string };

const MENU_WIDTH = "min(18rem, calc(100vw - 2rem))";
const GAP = 4;
const item =
  "flex w-full items-center gap-3 px-3 py-2 text-left text-sm hover:bg-ink/5 focus-visible:bg-ink/5 focus-visible:outline-2 focus-visible:-outline-offset-2 focus-visible:outline-accent";

/**
 * A category picker in two steps: the menu lists the main categories, and choosing one lists only
 * its subcategories (a group with a single category is chosen in one click). Keyboard use follows
 * the ARIA menu-button pattern, as Menu does; Left arrow or Back returns to the main categories.
 * The menu is drawn over the page (a portal) so a scrolling list can't clip it.
 */
export function CategorySelect({
  categories,
  value,
  onChange,
  placeholder,
  "aria-label": ariaLabel,
  className,
  disabled,
  ref,
}: CategorySelectProps) {
  const menuId = useId();
  const [open, setOpen] = useState(false);
  const [view, setView] = useState<View>({ kind: "groups" });
  // Which item gets focus after the view changes: the first one, or a group's row on Back.
  const [focusKey, setFocusKey] = useState<string | null>(null);
  const [position, setPosition] = useState<CSSProperties>({});
  const trigger = useRef<HTMLButtonElement>(null);
  const menu = useRef<HTMLDivElement>(null);
  const backdrop = useRef<HTMLDivElement>(null);
  // Above or below the trigger, decided once per opening: switching between the main list and a
  // shorter subcategory list must not flip the menu to the other side.
  const opensUp = useRef<boolean | null>(null);
  // The window width when the menu opened: only a width change (rotating, resizing a desktop
  // window) closes it. iOS changes the height alone when its address bar or keyboard moves.
  const openWidth = useRef(0);
  // Phones get a bottom sheet instead of a floating menu, and the page behind it can't scroll.
  const sheet = useMediaQuery("(max-width: 639px)");
  useScrollLock(open && sheet);
  const row = sheet ? `${item} min-h-12 text-base` : item;

  const currentGroup = categories.find((group) =>
    group.categories?.some((category) => category.key === value),
  );
  const current = currentGroup?.categories?.find((c) => c.key === value);
  const shownGroup =
    view.kind === "group"
      ? categories.find((group) => group.key === view.key)
      : undefined;

  const menuItems = () => [
    ...(menu.current?.querySelectorAll<HTMLElement>('[role="menuitem"]') ?? []),
  ];

  const close = (refocus: boolean) => {
    setOpen(false);
    if (refocus) trigger.current?.focus();
  };

  const openMenu = () => {
    opensUp.current = null;
    openWidth.current = window.innerWidth;
    setView({ kind: "groups" });
    setFocusKey(null);
    setOpen(true);
  };

  // Place the menu under the trigger, or above it when there isn't room below.
  useLayoutEffect(() => {
    if (!open || sheet || !trigger.current || !menu.current) return;
    const box = trigger.current.getBoundingClientRect();
    const below = window.innerHeight - box.bottom - GAP * 2;
    const above = box.top - GAP * 2;
    const height = menu.current.scrollHeight;
    const up = opensUp.current ?? (height > below && above > below);
    opensUp.current = up;
    setPosition({
      left: Math.max(
        GAP * 4,
        Math.min(
          box.left,
          window.innerWidth - menu.current.offsetWidth - GAP * 4,
        ),
      ),
      maxHeight: up ? above : below,
      ...(up
        ? { bottom: window.innerHeight - box.top + GAP }
        : { top: box.bottom + GAP }),
    });
  }, [open, view, sheet]);

  // Move focus into the menu whenever it opens or its view changes.
  useEffect(() => {
    if (!open) return;
    const all = menuItems();
    const target =
      (focusKey && all.find((element) => element.dataset.key === focusKey)) ||
      all.find((element) => element.dataset.key !== "back") ||
      all[0];
    target?.focus();
  }, [open, view, focusKey]);

  // Clicking outside, scrolling, or resizing closes the menu without a change.
  useEffect(() => {
    if (!open) return;
    const onPointerDown = (event: PointerEvent) => {
      const target = event.target as Node;
      // The phone backdrop handles its own tap (below): closing on pointerdown would unmount it
      // before the click, and iOS would deliver that click to whatever sits underneath.
      if (backdrop.current?.contains(target)) return;
      if (!menu.current?.contains(target) && !trigger.current?.contains(target))
        setOpen(false);
    };
    const onScroll = (event: Event) => {
      // Scrolling inside the menu's own list keeps it open; the page scrolling (target: the
      // document or window, which aren't elements in the menu) closes it. A phone's sheet locks
      // the page, so a stray scroll there (iOS's bounce) never closes it.
      if (sheet) return;
      const target = event.target;
      if (target instanceof Node && menu.current?.contains(target)) return;
      setOpen(false);
    };
    const onResize = () => {
      if (window.innerWidth !== openWidth.current) setOpen(false);
    };
    document.addEventListener("pointerdown", onPointerDown);
    window.addEventListener("scroll", onScroll, true);
    window.addEventListener("resize", onResize);
    return () => {
      document.removeEventListener("pointerdown", onPointerDown);
      window.removeEventListener("scroll", onScroll, true);
      window.removeEventListener("resize", onResize);
    };
  }, [open, sheet]);

  const choose = (categoryKey: string) => {
    close(true);
    if (categoryKey !== value) onChange(categoryKey);
  };

  const openGroup = (group: CategoryGroup) => {
    const only = group.categories?.length === 1 ? group.categories[0] : null;
    if (only?.key) {
      choose(only.key);
      return;
    }
    setFocusKey(null);
    setView({ kind: "group", key: group.key ?? "" });
  };

  const backToGroups = () => {
    setFocusKey(view.kind === "group" ? view.key : null);
    setView({ kind: "groups" });
  };

  const onTriggerKeyDown = (event: KeyboardEvent) => {
    if (event.key === "ArrowDown" || event.key === "ArrowUp") {
      event.preventDefault();
      openMenu();
    }
  };

  const onMenuKeyDown = (event: KeyboardEvent) => {
    const all = menuItems();
    const index = all.indexOf(document.activeElement as HTMLElement);
    const focusAt = (i: number) => all[(i + all.length) % all.length]?.focus();
    switch (event.key) {
      case "ArrowDown":
        focusAt(index + 1);
        break;
      case "ArrowUp":
        focusAt(index - 1);
        break;
      case "Home":
        focusAt(0);
        break;
      case "End":
        focusAt(all.length - 1);
        break;
      case "ArrowRight": {
        const key = (document.activeElement as HTMLElement)?.dataset.group;
        const group = categories.find((g) => g.key === key);
        if (view.kind === "groups" && group) openGroup(group);
        break;
      }
      case "ArrowLeft":
        if (view.kind === "group") backToGroups();
        break;
      case "Escape":
        close(true);
        break;
      case "Tab":
        // The menu sits at the end of the page (a portal), so focus the trigger first and let
        // the browser's Tab carry on from there to the next field.
        close(true);
        return;
      default:
        return;
    }
    event.preventDefault();
    event.stopPropagation();
  };

  const tile = (key: string | undefined) => {
    const look = categoryLook(key);
    return (
      <span
        aria-hidden
        className="grid size-7 shrink-0 place-items-center rounded-md"
        style={{ background: look.background, color: look.foreground }}
      >
        <look.Icon className="size-4" />
      </span>
    );
  };

  return (
    <>
      <button
        ref={(element) => {
          trigger.current = element;
          if (typeof ref === "function") ref(element);
          else if (ref) ref.current = element;
        }}
        type="button"
        // The name carries the value too ("Category for Kroger, Coffee"): an aria-label replaces
        // the visible text, and screen readers and voice control need the current category.
        aria-label={
          ariaLabel
            ? `${ariaLabel}, ${current?.name ?? placeholder}`
            : undefined
        }
        aria-haspopup="menu"
        aria-expanded={open}
        aria-controls={open ? menuId : undefined}
        disabled={disabled}
        className={`inline-flex items-center gap-1 ${className ?? ""}`}
        onClick={() => (open ? close(false) : openMenu())}
        onKeyDown={onTriggerKeyDown}
      >
        <span className="truncate">{current?.name ?? placeholder}</span>
        <ChevronDown
          aria-hidden
          className={`size-3.5 shrink-0 opacity-60 transition-transform duration-200 motion-reduce:transition-none ${
            open ? "rotate-180" : ""
          }`}
        />
      </button>
      {open &&
        createPortal(
          <>
            {/* On phones a dimmed backdrop; a tap closes without a change and refocuses the trigger. */}
            {sheet && (
              <div
                ref={backdrop}
                aria-hidden
                data-sheet-backdrop
                onClick={() => close(true)}
                className="fixed inset-0 z-50 animate-fade-in bg-black/40 motion-reduce:animate-none"
              />
            )}
            <div
              ref={menu}
              id={menuId}
              role="menu"
              tabIndex={-1}
              aria-label={ariaLabel}
              onKeyDown={onMenuKeyDown}
              className={
                sheet
                  ? "fixed inset-x-0 bottom-0 z-50 max-h-[85dvh] animate-sheet-up overflow-y-auto overscroll-contain rounded-t-2xl border-t border-line bg-card pt-2 text-ink shadow-xl motion-reduce:animate-none"
                  : `fixed z-50 overflow-y-auto rounded-xl border border-line bg-card py-1 text-ink shadow-lg motion-reduce:animate-none ${
                      "bottom" in position
                        ? "origin-bottom animate-menu-up"
                        : "origin-top animate-menu-down"
                    }`
              }
              style={
                sheet
                  ? {
                      paddingBottom: "max(1.5rem, env(safe-area-inset-bottom))",
                    }
                  : { width: MENU_WIDTH, ...position }
              }
            >
              {sheet && (
                <div
                  aria-hidden
                  className="mx-auto mb-2 h-1 w-9 rounded-full bg-ink/20"
                />
              )}
              {/* Keyed by the step, so the list cross-fades when you open a group or go back. */}
              <div
                key={view.kind === "group" ? view.key : "groups"}
                className="animate-fade-in motion-reduce:animate-none"
              >
                {shownGroup ? (
                  <>
                    <button
                      type="button"
                      role="menuitem"
                      tabIndex={-1}
                      data-key="back"
                      className={`${row} font-medium text-accent`}
                      onClick={backToGroups}
                    >
                      <ChevronLeft aria-hidden className="size-4" />
                      {text.back}
                    </button>
                    <div
                      aria-hidden
                      className="px-3 pt-1 pb-1 text-xs font-semibold text-ink/60 uppercase"
                    >
                      {shownGroup.name}
                    </div>
                    {shownGroup.categories?.map((category) => {
                      const isCurrent = category.key === value;
                      return (
                        <button
                          key={category.key}
                          type="button"
                          role="menuitem"
                          tabIndex={-1}
                          data-key={category.key}
                          aria-current={isCurrent ? "true" : undefined}
                          className={row}
                          onClick={() => category.key && choose(category.key)}
                        >
                          <span className="flex-1">{category.name}</span>
                          {isCurrent && (
                            <Check aria-hidden className="size-4 text-accent" />
                          )}
                        </button>
                      );
                    })}
                  </>
                ) : (
                  categories.map((group) => {
                    const isCurrent = group.key === currentGroup?.key;
                    const many = (group.categories?.length ?? 0) > 1;
                    return (
                      <button
                        key={group.key}
                        type="button"
                        role="menuitem"
                        tabIndex={-1}
                        data-key={group.key}
                        data-group={group.key}
                        aria-current={isCurrent ? "true" : undefined}
                        aria-haspopup={many ? "menu" : undefined}
                        className={row}
                        onClick={() => openGroup(group)}
                      >
                        {tile(group.key)}
                        <span className="flex min-w-0 flex-1 flex-col">
                          <span
                            className={isCurrent ? "font-semibold" : undefined}
                          >
                            {group.name}
                          </span>
                          {/* The current subcategory, so the current group isn't marked by color
                          alone; aria-current already tells screen readers. */}
                          {isCurrent && many && current?.name && (
                            <span aria-hidden className="text-xs text-ink/70">
                              {current.name}
                            </span>
                          )}
                        </span>
                        {isCurrent && !many && (
                          <Check aria-hidden className="size-4 text-accent" />
                        )}
                        {many && (
                          <ChevronRight
                            aria-hidden
                            className={`size-4 ${isCurrent ? "text-accent" : "opacity-50"}`}
                          />
                        )}
                      </button>
                    );
                  })
                )}
              </div>
            </div>
          </>,
          document.body,
        )}
    </>
  );
}
