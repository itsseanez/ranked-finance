/** "2026-11-28" as a local date (new Date("2026-11-28") would be UTC midnight). */
function localDate(isoDate: string): Date {
  const [year, month, day] = isoDate.split("-").map(Number);
  return new Date(year, month - 1, day);
}

const relativeFormatter = new Intl.RelativeTimeFormat(undefined, {
  numeric: "auto",
});

/** "today", "yesterday", "3 days ago", "2 months ago", in the user's locale. */
export function relativeDay(isoDate: string, today: Date = new Date()): string {
  const start = new Date(
    today.getFullYear(),
    today.getMonth(),
    today.getDate(),
  );
  // The server dates snapshots in the user's time zone; never show "tomorrow" if this browser lags.
  const days = Math.max(
    0,
    Math.round((start.getTime() - localDate(isoDate).getTime()) / 86_400_000),
  );
  if (days < 30) return relativeFormatter.format(-days, "day");
  if (days < 365)
    return relativeFormatter.format(-Math.floor(days / 30), "month");
  return relativeFormatter.format(-Math.floor(days / 365), "year");
}
