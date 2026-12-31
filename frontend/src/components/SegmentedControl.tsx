import type { LucideIcon } from "lucide-react";
import { useId } from "react";

export type SegmentOption<T extends string> = {
  value: T;
  /** Visible text; with an icon and no text, label is the option's accessible name only. */
  label: string;
  /** Accessible name when the visible label is shortened for a narrow control. */
  ariaLabel?: string;
  icon?: LucideIcon;
  /** Small text after the label, e.g. "Coming later". */
  note?: string;
  disabled?: boolean;
};

/**
 * A row of options with one white pill that slides to the chosen one (200ms; instant with reduced
 * motion). Built on native radio buttons, so arrow keys move between options and screen readers
 * hear a group. Every option is the same width, which is what lets the pill slide by whole steps.
 * `iconOnly` shows icons and keeps each label as its accessible name and tooltip.
 */
export function SegmentedControl<T extends string>({
  legend,
  options,
  value,
  onChange,
  iconOnly = false,
  className = "",
}: {
  legend: string;
  options: SegmentOption<T>[];
  value: T;
  onChange: (value: T) => void;
  iconOnly?: boolean;
  className?: string;
}) {
  const name = useId();
  // A value that isn't an option (Reports' custom dates) selects nothing, and the pill hides.
  const index = options.findIndex((option) => option.value === value);
  const selected = Math.max(0, index);
  return (
    <fieldset
      className={`relative m-0 inline-grid min-w-0 auto-cols-fr grid-flow-col rounded-[10px] border-0 bg-ink/5 p-1 ${className}`}
    >
      <legend className="sr-only">{legend}</legend>
      <span
        aria-hidden
        className={`absolute inset-y-1 left-1 rounded-lg bg-card shadow-sm transition-transform duration-200 ease-out motion-reduce:transition-none ${index < 0 ? "invisible" : ""}`}
        style={{
          width: `calc((100% - 0.5rem) / ${options.length})`,
          transform: `translateX(${selected * 100}%)`,
        }}
      />
      {options.map(
        ({ value: option, label, ariaLabel, icon: Icon, note, disabled }) => (
          <label
            key={option}
            title={iconOnly ? label : undefined}
            className={disabled ? "cursor-default" : "cursor-pointer"}
          >
            <input
              type="radio"
              name={name}
              value={option}
              checked={value === option}
              disabled={disabled}
              onChange={() => onChange(option)}
              aria-label={ariaLabel ?? (iconOnly ? label : undefined)}
              className="peer sr-only"
            />
            <span
              className={`relative flex h-8 items-center justify-center gap-1.5 rounded-lg px-2 text-sm font-medium whitespace-nowrap text-ink/70 peer-checked:text-ink peer-focus-visible:outline-2 peer-focus-visible:outline-offset-1 peer-focus-visible:outline-accent ${
                disabled ? "opacity-60" : "hover:text-ink"
              }`}
            >
              {Icon && <Icon className="size-4" aria-hidden />}
              {!iconOnly && label}
              {note && <span className="text-xs font-normal">{note}</span>}
            </span>
          </label>
        ),
      )}
    </fieldset>
  );
}
