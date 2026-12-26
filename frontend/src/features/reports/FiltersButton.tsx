import { ChevronDown, SlidersHorizontal } from "lucide-react";
import { useEffect, useId, useRef, useState, type ReactNode } from "react";
import { text } from "@/features/reports/text";

const buttonClass = (active: boolean) =>
  `inline-flex h-10 items-center gap-1.5 rounded-xl border px-3.5 text-sm font-medium focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-accent ${
    active
      ? "border-accent bg-accent-tint text-accent"
      : "border-line bg-card hover:bg-ink/5"
  }`;

/**
 * Filters ▾ on the header line: one button ("Filters", or "Filters · 2") opening a non-modal
 * popover with everything that narrows the report. Escape or a click outside closes it, and Escape
 * puts focus back on the button; Escape inside one of its pickers closes only that picker.
 */
export function FiltersButton({
  count,
  children,
}: {
  count: number;
  children: ReactNode;
}) {
  const [open, setOpen] = useState(false);
  const panelId = useId();
  const button = useRef<HTMLButtonElement>(null);
  const panel = useRef<HTMLDivElement>(null);

  useEffect(() => {
    if (!open) return;
    const onPointerDown = (event: PointerEvent) => {
      const target = event.target as Node;
      if (!panel.current?.contains(target) && !button.current?.contains(target))
        setOpen(false);
    };
    const onKeyDown = (event: KeyboardEvent) => {
      if (event.key !== "Escape") return;
      const focused = document.activeElement;
      const inside =
        panel.current?.contains(focused) || button.current === focused;
      // A picker's own Escape closes the picker; this one waits for the next.
      // FilterBar marks each picker's panel with data-filter-panel.
      if (!inside || focused?.closest("[data-filter-panel]")) return;
      setOpen(false);
      button.current?.focus();
    };
    document.addEventListener("pointerdown", onPointerDown);
    document.addEventListener("keydown", onKeyDown);
    return () => {
      document.removeEventListener("pointerdown", onPointerDown);
      document.removeEventListener("keydown", onKeyDown);
    };
  }, [open]);

  return (
    <div className="relative">
      <button
        ref={button}
        type="button"
        aria-expanded={open}
        aria-controls={open ? panelId : undefined}
        onClick={() => setOpen(!open)}
        className={buttonClass(count > 0)}
      >
        <SlidersHorizontal className="size-4" aria-hidden />
        {text.filters.button(count)}
        <ChevronDown
          className={`size-4 transition-transform motion-reduce:transition-none ${open ? "rotate-180" : ""}`}
          aria-hidden
        />
      </button>
      {open && (
        <div
          ref={panel}
          id={panelId}
          className="absolute top-full right-0 z-30 mt-2 flex w-[min(24rem,calc(100vw-2rem))] flex-col gap-4 rounded-xl border border-line bg-card p-4 shadow-lg"
        >
          {children}
        </div>
      )}
    </div>
  );
}
