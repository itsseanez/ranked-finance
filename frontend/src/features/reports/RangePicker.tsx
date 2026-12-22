import { useId, useState } from "react";
import { inputClass } from "@/components/styles";
import { text } from "@/features/reports/text";

const PRESETS = ["this_month", "last_month", "ytd", "last_12_months"];
const YEARS_BACK = 10;
const CUSTOM = "custom";

const isoToday = () => {
  const d = new Date();
  const pad = (n: number) => String(n).padStart(2, "0");
  return `${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(d.getDate())}`;
};

/**
 * A date the report can use right away: whole (a date input gives "" until it is) and from 1900 on.
 * While a year is typed, the input passes through dates like 0002-03-01; those wait for blur or Enter.
 */
const isWholeDate = (value: string) =>
  /^\d{4}-\d{2}-\d{2}$/.test(value) && Number(value.slice(0, 4)) >= 1900;

/** "custom:2026-01-01..2026-03-31" as its two dates, or null for any other range. */
function customDates(range: string): [string, string] | null {
  if (!range.startsWith("custom:")) return null;
  const [from = "", to = ""] = range.slice(7).split("..");
  return [from, to];
}

/**
 * The report's dates: a preset, a calendar year, or Custom with two dates. `from` and `to` are the
 * dates the server resolved for the current range, used to start Custom where the report already is.
 */
export function RangePicker({
  range,
  from,
  to,
  error,
  onChange,
}: {
  range: string;
  from?: string;
  to?: string;
  /** The server's message when it refused the range. */
  error?: string;
  onChange: (range: string) => void;
}) {
  const id = useId();
  const errorId = `${id}-error`;
  const custom = customDates(range);
  const [draft, setDraft] = useState<[string, string]>(
    custom ?? [from ?? "", to ?? ""],
  );
  // The URL can change from outside (back button, Clear): follow it, keeping a half-typed draft.
  const [seenRange, setSeenRange] = useState(range);
  if (range !== seenRange) {
    setSeenRange(range);
    if (custom) setDraft(custom);
  }
  // Read once: the page needn't tick over at midnight.
  const [{ thisYear, today }] = useState(() => ({
    thisYear: new Date().getFullYear(),
    today: isoToday(),
  }));
  const years = Array.from({ length: YEARS_BACK }, (_, i) => thisYear - i);
  const selected = custom ? CUSTOM : range;

  const choose = (value: string) => {
    if (value !== CUSTOM) {
      onChange(value);
      return;
    }
    // Start where the report is; before it has loaded (or after a refused range), this month so far.
    const start: [string, string] = [
      from ?? `${today.slice(0, 8)}01`,
      to ?? today,
    ];
    setDraft(start);
    onChange(`custom:${start[0]}..${start[1]}`);
  };

  /** Sends the two dates as the range, unless one is missing or nothing changed. */
  const apply = (dates: [string, string]) => {
    if (!dates[0] || !dates[1]) return;
    const next = `custom:${dates[0]}..${dates[1]}`;
    if (next !== range) onChange(next);
  };

  const editDate = (index: 0 | 1, value: string) => {
    const next: [string, string] =
      index === 0 ? [value, draft[1]] : [draft[0], value];
    setDraft(next);
    // Not on every keystroke: a half-typed year would send (and refuse) a range per digit.
    if (isWholeDate(next[0]) && isWholeDate(next[1])) apply(next);
  };

  const describedBy = error ? errorId : undefined;
  return (
    <div className="flex flex-col gap-1.5">
      <div className="flex flex-wrap items-end gap-3">
        <div className="flex w-full flex-col gap-1.5 sm:w-56">
          <label htmlFor={`${id}-range`} className="text-sm font-medium">
            {text.range.label}
          </label>
          <select
            id={`${id}-range`}
            value={selected}
            onChange={(e) => choose(e.target.value)}
            aria-invalid={Boolean(error) && !custom}
            aria-describedby={custom ? undefined : describedBy}
            className={inputClass}
          >
            {PRESETS.map((key) => (
              <option key={key} value={key}>
                {text.range.presets[key]}
              </option>
            ))}
            <optgroup label={text.range.years}>
              {years.map((year) => (
                <option key={year} value={`year:${year}`}>
                  {year}
                </option>
              ))}
            </optgroup>
            <option value={CUSTOM}>{text.range.custom}</option>
          </select>
        </div>
        {custom && (
          <>
            {([0, 1] as const).map((index) => (
              <div
                key={index}
                className="flex min-w-0 flex-1 flex-col gap-1.5 sm:w-44 sm:flex-none"
              >
                <label
                  htmlFor={`${id}-${index}`}
                  className="text-sm font-medium"
                >
                  {index === 0 ? text.range.from : text.range.to}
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
                  aria-invalid={Boolean(error)}
                  aria-describedby={describedBy}
                  className={inputClass}
                />
              </div>
            ))}
          </>
        )}
      </div>
      {error && (
        <p id={errorId} role="alert" className="text-sm text-debt">
          {error}
        </p>
      )}
    </div>
  );
}
