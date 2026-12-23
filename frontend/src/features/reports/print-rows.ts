/**
 * Which net worth points a printed report lists, so paper gets a short table instead of one row
 * per day: every point for up to a month, one a week (and the last) for up to a quarter, and the
 * 1st of every month (plus the first and last points) beyond that. The screen's Table view keeps every row.
 */
export function printRows<T extends { date?: string }>(points: T[]): T[] {
  if (points.length <= 31) return points;
  if (points.length <= 92) {
    const rows = points.filter((_, i) => i % 7 === 0);
    const last = points[points.length - 1];
    return rows[rows.length - 1] === last ? rows : [...rows, last];
  }
  // The 1st of every month, plus the first and last points (a range can start or end mid-month).
  return points.filter(
    (p, i) => i === 0 || i === points.length - 1 || p.date?.endsWith("-01"),
  );
}
