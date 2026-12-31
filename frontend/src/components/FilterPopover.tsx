import { ChevronDown } from "lucide-react";
import { useEffect, useId, useRef, type ReactNode } from "react";
import { textLink } from "@/components/styles";

const text = {
  /** The button: "Accounts" or "Accounts (2)". */
  picker: (name: string, count: number) =>
    count ? `${name} (${count})` : name,
  done: "Done",
};

const triggerClass = (active: boolean) =>
  `inline-flex h-10 items-center gap-1.5 rounded-xl border px-3.5 text-sm font-medium focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-accent ${
    active
      ? "border-accent bg-accent-tint text-accent"
      : "border-line bg-card hover:bg-ink/5"
  }`;

const checkRow =
  "flex min-h-10 cursor-pointer items-center gap-3 rounded-lg px-2 text-[15px] hover:bg-ink/5 has-[:disabled]:cursor-default has-[:disabled]:opacity-60 has-[:focus-visible]:outline-2 has-[:focus-visible]:outline-accent";
const checkbox = "size-4 shrink-0 accent-accent";

/** A checkbox row in a filter panel. */
export function FilterCheck({
  label,
  detail,
  checked,
  disabled,
  onChange,
  indent,
}: {
  label: ReactNode;
  detail?: string;
  checked: boolean;
  disabled?: boolean;
  onChange: () => void;
  indent?: boolean;
}) {
  return (
    <label className={`${checkRow} ${indent ? "pl-8" : ""}`}>
      <input
        type="checkbox"
        className={checkbox}
        checked={checked}
        disabled={disabled}
        onChange={onChange}
      />
      <span className="min-w-0 flex-1 truncate">{label}</span>
      {detail && <span className="text-xs text-ink/70">{detail}</span>}
    </label>
  );
}

/**
 * A filter button and its panel of checkboxes (a disclosure, so Tab moves through the boxes).
 * Escape or Done closes it and returns focus to the button; a click outside closes it too. Its
 * parent must be `relative`: the panel hangs under the whole row, so it never runs off a phone.
 */
export function FilterPopover({
  name,
  count,
  open,
  onOpenChange,
  align = "start",
  children,
}: {
  name: string;
  count: number;
  open: boolean;
  onOpenChange: (open: boolean) => void;
  /** Which edge of the row around it the panel lines up with. */
  align?: "start" | "end";
  children: ReactNode;
}) {
  const panelId = useId();
  const button = useRef<HTMLButtonElement>(null);
  const panel = useRef<HTMLFieldSetElement>(null);

  // The parent passes a new function each render; read the latest without re-running the effects.
  const onOpenChangeRef = useRef(onOpenChange);
  useEffect(() => {
    onOpenChangeRef.current = onOpenChange;
  });

  useEffect(() => {
    if (!open) return;
    panel.current
      ?.querySelector<HTMLElement>("input, button")
      ?.focus({ preventScroll: true });
    const onPointerDown = (event: PointerEvent) => {
      const target = event.target as Node;
      if (!panel.current?.contains(target) && !button.current?.contains(target))
        onOpenChangeRef.current(false);
    };
    // Escape anywhere in the panel closes it and puts focus back on its button.
    const onKeyDown = (event: globalThis.KeyboardEvent) => {
      if (
        event.key === "Escape" &&
        panel.current?.contains(document.activeElement)
      ) {
        event.stopPropagation();
        onOpenChangeRef.current(false);
        button.current?.focus();
      }
    };
    document.addEventListener("pointerdown", onPointerDown);
    document.addEventListener("keydown", onKeyDown);
    return () => {
      document.removeEventListener("pointerdown", onPointerDown);
      document.removeEventListener("keydown", onKeyDown);
    };
  }, [open]);

  const close = () => {
    onOpenChange(false);
    button.current?.focus();
  };
  return (
    <>
      <button
        ref={button}
        type="button"
        aria-expanded={open}
        aria-controls={open ? panelId : undefined}
        onClick={() => onOpenChange(!open)}
        className={triggerClass(count > 0)}
      >
        {text.picker(name, count)}
        <ChevronDown
          className={`size-4 transition-transform motion-reduce:transition-none ${open ? "rotate-180" : ""}`}
          aria-hidden
        />
      </button>
      {open && (
        // Anchored to the whole filter row, so it never runs off a phone's right edge.
        <fieldset
          ref={panel}
          id={panelId}
          // Escape here closes this picker only, not Filters ▾ around it (see FiltersButton).
          data-filter-panel=""
          className={`absolute top-full ${align === "end" ? "right-0" : "left-0"} z-20 mt-2 flex w-[min(22rem,100%)] flex-col rounded-xl border border-line bg-card shadow-lg`}
        >
          <legend className="sr-only">{name}</legend>
          <div className="max-h-80 overflow-y-auto p-2">{children}</div>
          <div className="flex justify-end border-t border-line px-3 py-2">
            <button type="button" onClick={close} className={textLink}>
              {text.done}
            </button>
          </div>
        </fieldset>
      )}
    </>
  );
}

export function FilterMessage({ children }: { children: ReactNode }) {
  return <p className="px-2 py-2 text-sm text-ink/70">{children}</p>;
}
