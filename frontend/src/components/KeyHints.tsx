import { keyHintsText as t } from "@/components/key-hints-text";

/**
 * Which keys a pop-up lists: "close" (only Escape works), "list" (an option list the arrow keys
 * move through), or `{ enter }` for a form where Enter submits, with the dialog's own verb.
 */
export type KeyHintSet = "close" | "list" | { enter: string };

/** The row of keys at the bottom of a pop-up. Hidden at phone width, where there are no keys. */
export function KeyHints({ hints }: { hints: KeyHintSet }) {
  const rows =
    hints === "list"
      ? [t.navigate, t.select, t.close]
      : hints === "close"
        ? [t.close]
        : [{ keys: t.enter, label: hints.enter }, t.close];
  return (
    <ul
      aria-label={t.label}
      className="mt-5 hidden flex-wrap gap-x-4 gap-y-1 border-t border-line pt-3 text-xs text-ink/70 sm:flex"
    >
      {rows.map((row) => (
        <li key={row.label}>
          {row.keys.map((key, i) => (
            <span key={key}>
              {i > 0 && " "}
              <kbd className="rounded border border-line bg-page px-1.5 py-0.5 font-mono text-xs">
                {key}
              </kbd>
            </span>
          ))}{" "}
          {row.label}
        </li>
      ))}
    </ul>
  );
}
