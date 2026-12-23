/**
 * Which net worth points a printed report lists, so paper gets a short table instead of one row
 * per day: every point for up to a month, one a week (and the last) for up to a quarter, and the
 * first point plus each month's last point beyond that. The screen's Table view keeps every row.
 */
export function printRows<T extends { date?: string }>(points: T[]): T[] {
  if (points.length <= 31) return points;
  if (points.length <= 92) {
    const rows = points.filter((_, i) => i % 7 === 0);
    const last = points[points.length - 1];
    return rows[rows.length - 1] === last ? rows : [...rows, last];
  }
  return points.filter((p, i) => {
    if (i === 0 || i === points.length - 1) return true;
    // The last point of its month: the next point is in another month.
    return points[i + 1].date?.slice(0, 7) !== p.date?.slice(0, 7);
  });
}
