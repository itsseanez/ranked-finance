import { useRef, type KeyboardEvent, type ReactNode } from "react";
import { TAB_KEYS, type TabIds, type TabKey } from "@/features/reports/tabs";
import { text } from "@/features/reports/text";

const tabClass = (selected: boolean) =>
  `-mb-px shrink-0 border-b-2 px-1 py-2 text-[15px] font-medium whitespace-nowrap focus-visible:rounded-md focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-accent ${
    selected
      ? "border-accent text-accent"
      : "border-transparent text-ink/70 hover:text-ink"
  }`;

/**
 * The Reports tabs, fixed and in order, following the WAI-ARIA tabs pattern: one tab in the Tab
 * order (roving tabindex), ←/→ move between tabs and Home/End jump to the ends, each activating
 * the tab it lands on. Scrolls sideways when the line is too narrow (phone width).
 */
export function ReportTablist({
  tab,
  onChange,
  ids,
}: {
  tab: TabKey;
  onChange: (tab: TabKey) => void;
  ids: TabIds;
}) {
  const refs = useRef(new Map<TabKey, HTMLButtonElement>());
  const select = (next: TabKey) => {
    onChange(next);
    refs.current.get(next)?.focus();
  };
  const onKeyDown = (event: KeyboardEvent) => {
    const at = TAB_KEYS.indexOf(tab);
    const last = TAB_KEYS.length - 1;
    const to =
      event.key === "ArrowRight"
        ? at === last
          ? 0
          : at + 1
        : event.key === "ArrowLeft"
          ? at === 0
            ? last
            : at - 1
          : event.key === "Home"
            ? 0
            : event.key === "End"
              ? last
              : null;
    if (to === null) return;
    event.preventDefault();
    select(TAB_KEYS[to]);
  };
  return (
    <div
      role="tablist"
      aria-label={text.tabs.label}
      className="flex min-w-0 flex-1 gap-5 overflow-x-auto border-b border-line print:hidden"
    >
      {TAB_KEYS.map((key) => {
        const selected = key === tab;
        return (
          <button
            key={key}
            ref={(el) => {
              if (el) refs.current.set(key, el);
              else refs.current.delete(key);
            }}
            type="button"
            role="tab"
            id={ids.tab(key)}
            aria-selected={selected}
            aria-controls={ids.panel}
            tabIndex={selected ? 0 : -1}
            onClick={() => onChange(key)}
            onKeyDown={onKeyDown}
            className={tabClass(selected)}
          >
            {text.tabs.names[key]}
          </button>
        );
      })}
    </div>
  );
}

/** The open tab's content, labelled by its tab. */
export function ReportTabPanel({
  tab,
  ids,
  children,
}: {
  tab: TabKey;
  ids: TabIds;
  children: ReactNode;
}) {
  return (
    <div
      role="tabpanel"
      id={ids.panel}
      aria-labelledby={ids.tab(tab)}
      className="flex flex-col gap-6"
    >
      {children}
    </div>
  );
}
