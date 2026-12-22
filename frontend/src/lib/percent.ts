const formatters = new Map<string, Intl.NumberFormat>();

/**
 * The server's percent string ("-24.0", "12.3") as text: one decimal, a minus sign when negative,
 * never a plus. The server did the math; this only formats it.
 */
export function formatPercent(value: string, locale?: string): string {
  const key = locale ?? "";
  let formatter = formatters.get(key);
  if (!formatter) {
    formatter = new Intl.NumberFormat(locale, {
      style: "percent",
      minimumFractionDigits: 1,
      maximumFractionDigits: 1,
    });
    formatters.set(key, formatter);
  }
  return formatter.format(Number(value) / 100);
}
