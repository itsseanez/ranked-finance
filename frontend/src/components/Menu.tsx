import { Check, Ellipsis } from "lucide-react";
import {
  useEffect,
  useId,
  useRef,
  useState,
  type KeyboardEvent,
  type ReactNode,
} from "react";

export type MenuItem<K extends string> = {
  id: K;
  label: string;
  danger?: boolean;
  /** Shown but not selectable (for example Move up on the first item). */
  disabled?: boolean;
  /**
   * For a pick-one item (which saved report is open): true shows a check. Set it, true or false, on
   * every item of the group; the item is then a menuitemradio, so the check is also read out.
   */
  checked?: boolean;
};

type MenuProps<K extends string> = {
  /** Names the menu; also the button's accessible name when it shows only the ··· icon. */
  label: string;
  items: MenuItem<K>[];
  onSelect: (id: K) => void;
  /** Visible button content. Without it the button is the ··· icon. */
  children?: ReactNode;
  buttonClassName?: string;
  /** Which edge of the button the menu lines up with: its right (default) or its left edge. */
  align?: "start" | "end";
};

const iconButton =
  "grid size-11 place-items-center rounded-xl border border-line bg-card text-accent hover:bg-accent-tint focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-accent";

/**
 * A menu button following the ARIA menu-button pattern: Enter, Space, or the arrow keys open it;
 * arrows, Home, and End move; Escape closes it and returns focus to the button.
 */
export function Menu<K extends string>({
  label,
  items,
  onSelect,
  children,
  buttonClassName = iconButton,
  align = "end",
}: MenuProps<K>) {
  const menuId = useId();
  const hasChecks = items.some((item) => item.checked !== undefined);
  const [open, setOpen] = useState(false);
  const [initialFocus, setInitialFocus] = useState<"first" | "last">("first");
  const button = useRef<HTMLButtonElement>(null);
  const menu = useRef<HTMLDivElement>(null);
  const menuItems = () => [
    ...(menu.current?.querySelectorAll<HTMLElement>('[role^="menuitem"]') ??
      []),
  ];

  useEffect(() => {
    if (!open) return;
    const all = menuItems();
    (initialFocus === "last" ? all[all.length - 1] : all[0])?.focus();
    // A click anywhere outside the menu closes it.
    const onPointerDown = (event: PointerEvent) => {
      const target = event.target as Node;
      if (!menu.current?.contains(target) && !button.current?.contains(target))
        setOpen(false);
    };
    document.addEventListener("pointerdown", onPointerDown);
    return () => document.removeEventListener("pointerdown", onPointerDown);
  }, [open, initialFocus]);

  const close = () => {
    setOpen(false);
    button.current?.focus();
  };

  const onButtonKeyDown = (event: KeyboardEvent) => {
    if (event.key === "ArrowDown" || event.key === "ArrowUp") {
      event.preventDefault();
      setInitialFocus(event.key === "ArrowUp" ? "last" : "first");
      setOpen(true);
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
      case "Escape":
        close();
        break;
      case "Tab":
        setOpen(false);
        return;
      default:
        return;
    }
    event.preventDefault();
    event.stopPropagation();
  };

  return (
    <div className="relative">
      <button
        ref={button}
        type="button"
        // A visible label names the button itself; aria-label would hide it from voice control.
        aria-label={children ? undefined : label}
        aria-haspopup="menu"
        aria-expanded={open}
        aria-controls={open ? menuId : undefined}
        onClick={() => {
          setInitialFocus("first");
          setOpen((o) => !o);
        }}
        onKeyDown={onButtonKeyDown}
        className={buttonClassName}
      >
        {children ?? <Ellipsis className="size-4" aria-hidden />}
      </button>
      {open && (
        <div
          ref={menu}
          id={menuId}
          role="menu"
          tabIndex={-1}
          aria-label={label}
          onKeyDown={onMenuKeyDown}
          className={`absolute top-full ${align === "start" ? "left-0" : "right-0"} z-20 mt-1 min-w-44 rounded-xl border border-line bg-card py-1 shadow-lg`}
        >
          {items.map((item) => (
            <button
              key={item.id}
              type="button"
              role={item.checked === undefined ? "menuitem" : "menuitemradio"}
              aria-checked={item.checked}
              tabIndex={-1}
              // aria-disabled, not disabled, so arrow keys still land on it and it can be read out.
              aria-disabled={item.disabled || undefined}
              onClick={() => {
                if (item.disabled) return;
                close();
                onSelect(item.id);
              }}
              className={`block w-full px-4 py-2.5 text-left text-[15px] whitespace-nowrap hover:bg-ink/5 focus:bg-accent-tint focus:outline-2 focus:-outline-offset-2 focus:outline-accent ${
                item.danger ? "text-debt" : ""
              } ${item.disabled ? "text-ink/40" : ""}`}
            >
              {hasChecks && (
                <Check
                  aria-hidden
                  className={`mr-2 inline size-4 align-[-3px] ${item.checked ? "" : "invisible"}`}
                />
              )}
              {item.label}
            </button>
          ))}
        </div>
      )}
    </div>
  );
}
