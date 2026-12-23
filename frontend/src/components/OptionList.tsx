import { useEffect, useRef, type ReactNode } from "react";

/**
 * A column of option buttons that the arrow keys move through: Up and Down wrap at the ends, Home
 * and End jump to them. Enter and Space are the buttons' own. The keys are heard on the whole
 * dialog, so the first Down from its heading reaches the first option; inside a text field or
 * another control they are left alone.
 */
export function OptionList({
  className,
  children,
}: {
  className?: string;
  children: ReactNode;
}) {
  const list = useRef<HTMLDivElement>(null);

  useEffect(() => {
    const container = list.current;
    if (!container) return;
    const scope: HTMLElement = container.closest("dialog") ?? container;

    const onKey = (event: KeyboardEvent) => {
      if (event.altKey || event.ctrlKey || event.metaKey) return;
      if (!["ArrowDown", "ArrowUp", "Home", "End"].includes(event.key)) return;
      const items = [
        ...container.querySelectorAll<HTMLButtonElement>(
          "button:not([disabled])",
        ),
      ];
      if (items.length === 0) return;
      const active = document.activeElement;
      const index = items.indexOf(active as HTMLButtonElement);
      // Outside the list, only the heading or the dialog itself hands the keys to it.
      if (
        index === -1 &&
        !(active instanceof HTMLHeadingElement || active === scope)
      ) {
        return;
      }
      event.preventDefault();
      const last = items.length - 1;
      const next =
        event.key === "Home"
          ? 0
          : event.key === "End"
            ? last
            : event.key === "ArrowDown"
              ? index === -1 || index === last
                ? 0
                : index + 1
              : index <= 0
                ? last
                : index - 1;
      items[next].focus();
    };
    scope.addEventListener("keydown", onKey);
    return () => scope.removeEventListener("keydown", onKey);
  }, []);

  return (
    <div ref={list} className={className}>
      {children}
    </div>
  );
}
