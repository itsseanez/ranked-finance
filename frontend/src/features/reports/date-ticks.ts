/**
 * Where a daily chart puts its date labels, so they fall on real calendar days instead of every
 * N points: once a week from the first day for up to a month, the 1st and 15th for up to a
 * quarter, and the 1st of every month beyond that. `unit` says how to write them ("Dec 8" or "Jan").
 */
export function dateTicks(dates: string[]): {
  ticks: string[];
  unit: "day" | "month";
} {
  if (dates.length <= 31)
    return { ticks: dates.filter((_, i) => i % 7 === 0), unit: "day" };
  if (dates.length <= 92)
    return {
      ticks: dates.filter((d) => d.endsWith("-01") || d.endsWith("-15")),
      unit: "day",
    };
  return { ticks: dates.filter((d) => d.endsWith("-01")), unit: "month" };
}
