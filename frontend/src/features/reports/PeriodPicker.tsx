import { ChevronLeft, ChevronRight, X } from "lucide-react";
import { useEffect, useId, useState } from "react";
import { SegmentedControl } from "@/components/SegmentedControl";
import { ghostButton, textLink } from "@/components/styles";
import {
  CURRENT_MONTH,
  describePeriod,
  isAfterToday,
  isCurrentPeriod,
  stepPeriod,
  switchUnit,
  type PeriodUnit,
  type ShownPeriod,
} from "@/features/reports/period";
import { text } from "@/features/reports/text";

/**
 * A date the report can use right away: whole (a date input gives "" until it is) and from 1900 on.
 * While a year is typed, the input passes through dates like 0002-03-01; those wait for blur or Enter.
 */
const isWholeDate = (value: string) =>
  /^\d{4}-\d{2}-\d{2}$/.test(value) && Number(value.slice(0, 4)) >= 1900;

const arrowButton = `${ghostButton} size-9 px-0 disabled:cursor-default disabled:opacity-40 disabled:hover:bg-transparent`;

/**
 * The report's dates: Month | Quarter | Year with ‹ › to step through them, or Custom… with two
 * dates. `today`, `from`, and `to` come from the server's last report: today is the user's date in
 * their time zone, and from/to start Custom where the report already is.
 */
export function PeriodPicker({
  period,
  from,
  to,
  today,
  error,
  onChange,
}: {
  period: ShownPeriod;
  from?: string;
  to?: string;
  today?: string;
  /** The server's message when it refused the period. */
  error?: string;
  onChange: (period: ShownPeriod) => void;
}) {
  const id = useId();
  const errorId = `${id}-error`;
  const isCustom = period.kind === "custom";
  const unit = period.kind === "period" ? period.unit : undefined;

  const units: { value: PeriodUnit | ""; label: string }[] = [
    { value: "month", label: text.period.month },
    { value: "quarter", label: text.period.quarter },
    { value: "year", label: text.period.year },
  ];

  // A link to a period after today can't be stepped out of (› stops at today): once the server's
  // today shows it, go to the current month.
  useEffect(() => {
    if (today && isAfterToday(period, today)) onChange(CURRENT_MONTH);
  }, [today, period, onChange]);

  const words = describePeriod(period, today);
  // After a refusal there may be no today to step from, so there's always this way back.
  const showBack =
    Boolean(error) &&
    period.kind === "period" &&
    !(period.unit === "month" && period.at === null);

  const startCustom = () => {
    if (from && to) onChange({ kind: "custom", from, to });
  };

  return (
    <div className="flex flex-col gap-3">
      {/* One live region for every change, whichever label is on screen (each is aria-hidden). */}
      <span data-testid="period-live" aria-live="polite" className="sr-only">
        {words}
      </span>
      {/* The switch, then the picker right beside it, and Custom at the far end. At phone width the
          switch spans the row and the picker and Custom wrap under it, at the two edges. */}
      <div className="flex flex-wrap items-center gap-x-4 gap-y-3">
        <SegmentedControl
          className="w-full sm:w-auto"
          legend={text.period.units}
          value={unit ?? ""}
          onChange={(next) => {
            if (next) onChange(switchUnit(period, next, today));
          }}
          options={units}
        />
        {unit ? (
          <div className="flex items-center gap-1">
            <button
              type="button"
              aria-label={text.period.previous[unit]}
              disabled={!today}
              onClick={() => today && onChange(stepPeriod(period, -1, today))}
              className={arrowButton}
            >
              <ChevronLeft className="size-5" aria-hidden />
            </button>
            <span
              data-testid="period-label"
              aria-hidden
              className="min-w-36 text-center text-[15px] font-semibold tabular-nums"
            >
              {words}
            </span>
            <button
              type="button"
              aria-label={text.period.next[unit]}
              disabled={!today || isCurrentPeriod(period, today)}
              onClick={() => today && onChange(stepPeriod(period, 1, today))}
              className={arrowButton}
            >
              <ChevronRight className="size-5" aria-hidden />
            </button>
          </div>
        ) : (
          // Custom: the two dates sit in the row themselves, so no chip repeats them, at the right
          // end where Custom… was.
          <div className="ml-auto flex flex-wrap items-center gap-2">
            {period.kind === "custom" && (
              <CustomDates
                period={period}
                today={today}
                errorId={error ? errorId : undefined}
                onChange={onChange}
              />
            )}
            <button
              type="button"
              aria-label={text.period.clearCustom}
              title={text.period.clearCustom}
              onClick={() => onChange(CURRENT_MONTH)}
              className={arrowButton}
            >
              <X className="size-4" aria-hidden />
            </button>
          </div>
        )}
        {!isCustom && (
          <button
            type="button"
            onClick={startCustom}
            disabled={!from || !to}
            className={`${ghostButton} ml-auto disabled:opacity-60`}
          >
            {text.period.custom}
          </button>
        )}
      </div>
      {error && (
        <div className="flex flex-wrap items-center gap-3">
          <p id={errorId} role="alert" className="text-sm text-debt">
            {error}
          </p>
          {showBack && (
            <button
              type="button"
              onClick={() => onChange(CURRENT_MONTH)}
              className={textLink}
            >
              {text.period.backToCurrent}
            </button>
          )}
        </div>
      )}
    </div>
  );
}

/** A date field the height of the toolbar buttons, sized to its date. */
const dateInput =
  "h-10 w-40 rounded-xl border border-line bg-card px-3 text-sm tabular-nums focus-visible:outline-2 focus-visible:outline-offset-1 focus-visible:outline-accent aria-invalid:border-debt";

/** The two dates of a custom range. Each applies on blur, Enter, or once both are whole dates. */
function CustomDates({
  period,
  today,
  errorId,
  onChange,
}: {
  period: ShownPeriod & { kind: "custom" };
  today?: string;
  errorId?: string;
  onChange: (period: ShownPeriod) => void;
}) {
  const id = useId();
  const [draft, setDraft] = useState<[string, string]>([
    period.from,
    period.to,
  ]);
  // The URL can change from outside (back button): follow it, keeping a half-typed draft otherwise.
  const key = `${period.from}..${period.to}`;
  const [seen, setSeen] = useState(key);
  if (key !== seen) {
    setSeen(key);
    setDraft([period.from, period.to]);
  }

  /** Sends the two dates, unless one is missing or nothing changed. */
  const apply = (dates: [string, string]) => {
    if (!dates[0] || !dates[1]) return;
    if (dates[0] === period.from && dates[1] === period.to) return;
    onChange({ kind: "custom", from: dates[0], to: dates[1] });
  };

  const editDate = (index: 0 | 1, value: string) => {
    const next: [string, string] =
      index === 0 ? [value, draft[1]] : [draft[0], value];
    setDraft(next);
    // Not on every keystroke: a half-typed year would send (and refuse) a range per digit.
    if (isWholeDate(next[0]) && isWholeDate(next[1])) apply(next);
  };

  return (
    <fieldset className="m-0 flex flex-wrap items-center gap-2 border-0 p-0">
      <legend className="sr-only">{text.period.customDates}</legend>
      {([0, 1] as const).map((index) => (
        <div key={index} className="flex items-center gap-2">
          <label htmlFor={`${id}-${index}`} className="text-sm text-ink/70">
            {index === 0 ? text.period.from : text.period.to}
          </label>
          <input
            id={`${id}-${index}`}
            type="date"
            value={draft[index]}
            max={today}
            onChange={(e) => editDate(index, e.target.value)}
            onBlur={() => apply(draft)}
            onKeyDown={(e) => {
              if (e.key === "Enter") apply(draft);
            }}
            aria-invalid={Boolean(errorId)}
            aria-describedby={errorId}
            className={dateInput}
          />
        </div>
      ))}
    </fieldset>
  );
}
