/** Every piece of UI text for the Reports page. */

const plural = (n: number, one: string, many: string) =>
  `${n} ${n === 1 ? one : many}`;

export const text = {
  page: {
    title: "Reports",
    loading: "Loading your report…",
    loadFailed: "Your report couldn't be loaded.",
    /** The dates the report covers, already formatted. */
    covers: (from: string, to: string) => `${from} – ${to}`,
    netWorthIgnoresFilters:
      "Net worth always shows every account. Filters don't apply to it.",
  },
  rank: {
    label: "Your rank",
    held: (name: string) => `You hold ${name}`,
    unranked: "No rank yet",
    noChanges: "No rank changes in this range.",
    changesLabel: "Rank changes in this range",
    earned: (name: string, date: string) => `Earned ${name} on ${date}`,
    dropped: (name: string | null, date: string) =>
      name ? `Dropped to ${name} on ${date}` : `Dropped below Iron on ${date}`,
  },
  range: {
    label: "Date range",
    presets: {
      this_month: "This month",
      last_month: "Last month",
      ytd: "Year to date",
      last_12_months: "Last 12 months",
    } as Record<string, string>,
    years: "Calendar year",
    custom: "Custom dates",
    from: "From",
    to: "To",
  },
  filters: {
    label: "Filters",
    accounts: "Accounts",
    categories: "Categories",
    merchants: "Merchants",
    /** The button's text: "Accounts" or "Accounts (2)". */
    button: (name: string, count: number) =>
      count ? `${name} (${count})` : name,
    noAccounts: "No accounts yet.",
    noCategories: "No categories yet.",
    accountsFailed: "Accounts couldn't be loaded.",
    categoriesFailed: "Categories couldn't be loaded.",
    merchantsFailed: "Merchants couldn't be loaded.",
    loading: "Loading…",
    wholeGroup: (group: string) => `All of ${group}`,
    searchMerchants: "Search merchants",
    noMerchants: "No merchants match.",
    merchantCount: (n: number) => plural(n, "transaction", "transactions"),
    remove: (name: string) => `Remove filter: ${name}`,
    clear: "Clear filters",
    done: "Done",
    active: "Active filters",
  },
  section: {
    view: (title: string) => `${title} view`,
    chart: "Chart",
    table: "Table",
    exportCsv: "Export CSV",
    exportCsvLabel: (title: string) => `Export ${title} as CSV`,
    empty: "Nothing in this range.",
  },
  cashFlow: {
    title: "Cash flow",
    sources: "Money in",
    uses: "Money out",
    side: "Side",
    flow: "Flow",
    amount: "Amount",
    income: "Income",
    spending: "Spending",
    invested: "Invested",
    saved: "Saved",
    keptInCash: "Kept in cash",
    fromSavings: "From savings",
    savingsRate: "Savings rate",
    noIncome: "No income matches these filters.",
  },
  spending: {
    title: "Spending",
    group: "Category group",
    amount: "This period",
    previous: "Previous period",
    monthlyAverage: "12-month average",
    total: "Total",
    topMerchants: "Top merchants",
    merchant: "Merchant",
  },
  incomeSpending: {
    title: "Income vs spending",
    month: "Month",
    income: "Income",
    spending: "Spending",
    saved: "Saved",
    savingsRate: "Savings rate",
    noRate: "—",
    noIncome: "No income matches these filters.",
  },
  netWorth: {
    title: "Net worth",
    date: "Date",
    total: "Total",
    change: "Change in this range",
  },
  /** Keys the report sends that aren't categories. */
  flowNames: {
    invested: "Invested",
    kept_in_cash: "Kept in cash",
    from_savings: "From savings",
    net_refunds: "Net refunds",
    income_reversed: "Income reversed",
    uncategorized: "Uncategorized",
  } as Record<string, string>,
  netWorthGroups: {
    cash: "Cash",
    investments: "Investments",
    liabilities: "Liabilities",
    property: "Property",
  } as Record<string, string>,
  percent: (n: number) => `${n}%`,
};
