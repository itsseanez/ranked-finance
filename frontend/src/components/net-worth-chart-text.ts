/**
 * NetWorthChart's text, shared by every page that draws it (Home and Accounts). It sits in its own
 * file so the component file exports only components (fast refresh).
 */
export const netWorthChartText = {
  label: (series: string) => `${series} over time`,
  rangeGroup: "Time range",
  ranges: { "30d": "30D", ytd: "YTD", "1y": "1Y", all: "All" },
  scrubHint:
    "Use the left and right arrow keys to move through the chart, Home and End to jump to the ends.",
  derivedNote: "worked out from transactions",
  showTable: "Show as table",
  hideTable: "Hide table",
  tableCaption: (series: string) => `${series} by day`,
  dateColumn: "Date",
  netWorth: "Net worth",
  loadingHistory: "Loading…",
  historyFailed: "The chart couldn't be loaded.",
  empty: "No history yet.",
};
