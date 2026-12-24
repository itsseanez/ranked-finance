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
    /** By scope: Household counts the shared accounts, Just me the accounts you own. */
    netWorthIgnoresFilters: {
      household: "Net worth always covers all the household's shared accounts.",
      me: "Net worth always covers all the accounts you own.",
    },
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
  period: {
    units: "Period",
    month: "Month",
    quarter: "Quarter",
    year: "Year",
    previous: {
      month: "Previous month",
      quarter: "Previous quarter",
      year: "Previous year",
    },
    next: {
      month: "Next month",
      quarter: "Next quarter",
      year: "Next year",
    },
    /** "Q4 2026"; the year is already formatted. */
    quarterLabel: (quarter: number, year: string) => `Q${quarter} ${year}`,
    custom: "Custom…",
    customDates: "Custom dates",
    /** The custom range's chip, dates already formatted. */
    customRange: (from: string, to: string) => `${from} – ${to}`,
    clearCustom: "Clear custom dates",
    backToCurrent: "Back to the current month",
    from: "From",
    to: "To",
  },
  print: {
    button: "Print",
    title: "Ranked Finance report",
    /** The printed title with a saved report open: "Ranked Finance report: Monthly check-in". */
    titleWith: (name: string) => `Ranked Finance report: ${name}`,
    /** "Accounts: Checking, Savings"; one name reads "Account: Checking". */
    filter: (one: string, many: string, names: string[]) =>
      `${names.length === 1 ? one : many}: ${names.join(", ")}`,
    accounts: ["Account", "Accounts"],
    categories: ["Category", "Categories"],
    merchants: ["Merchant", "Merchants"],
    separator: " · ",
    /** Printed first in Just me, so a reader knows only your accounts are counted. */
    justMe: "Just me",
  },
  scope: {
    legend: "Whose accounts",
    household: "Household",
    me: "Just me",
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
    byType: "By type",
    table: "Table",
    exportCsv: "Export CSV",
    exportCsvLabel: (title: string) => `Export ${title} as CSV`,
    empty: "Nothing in this range.",
  },
  layout: {
    handle: (title: string) => `Move ${title}`,
    menu: (title: string) => `More for ${title}`,
    moveUp: "Move up",
    moveDown: "Move down",
    hide: "Hide section",
    show: "Show",
    hidden: (names: string[]) => `${names.length} hidden: ${names.join(", ")}`,
    allHidden: "Every section is hidden. Use Show to bring one back.",
    saveFailed: "Your layout couldn't be saved.",
    retry: "Retry",
    drag: {
      instructions:
        "To move a section, press Space to pick it up. Use the arrow keys to move it, Space to drop it, or Escape to cancel.",
      start: (name: string, place: number, count: number) =>
        `Picked up ${name}. Position ${place} of ${count}.`,
      over: (name: string, place: number, count: number) =>
        `${name} moved to position ${place} of ${count}.`,
      drop: (name: string, place: number, count: number) =>
        `${name} dropped at position ${place} of ${count}.`,
      cancel: (name: string) =>
        `Moving cancelled. ${name} is back where it was.`,
    },
  },
  saved: {
    menu: "Saved reports",
    yourLayout: "Reports (your layout)",
    rename: "Rename",
    delete: "Delete",
    save: "Save",
    update: "Update",
    saveAsNew: "Save as new",
    unsaved: "Unsaved changes",
    loadFailed: "This saved report couldn't be opened.",
    updateFailed: "Your changes couldn't be saved.",
    /** "1 filter no longer applies": account filters on accounts that were deleted. */
    dropped: (n: number) =>
      n === 1 ? "1 filter no longer applies" : `${n} filters no longer apply`,
    saveTitle: "Save report",
    renameTitle: "Rename report",
    name: "Name",
    keepPeriod: "Keep the current period",
    opensTo: {
      month: "Opens to the current month",
      quarter: "Opens to the current quarter",
      year: "Opens to the current year",
    },
    /** "Always November 2026"; the period is already in words. */
    always: (period: string) => `Always ${period}`,
    /** The hint row's Enter key: "Enter to save". */
    saveHint: "to save",
    renameHint: "to rename",
    remove: {
      title: (name: string) => `Delete ${name}?`,
      body: "This deletes the saved report. Your accounts and transactions aren't touched. It can't be undone.",
      confirm: "Delete",
      enterHint: "to delete",
    },
    leave: {
      title: "Leave without saving?",
      body: (name: string) => `Your changes to ${name} aren't saved.`,
      save: "Save",
      leave: "Leave",
    },
  },
  compare: { title: "How you compare" },
  debt: { title: "Debt" },
  assets: { title: "Assets" },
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
    noIncomeUnfiltered: "No income in this period.",
    /** The middle node every flow passes through. */
    total: "Total",
    chartLabel:
      "Cash flow diagram: money in on the left, where it went on the right",
    /** "You saved $2,000 (33%): $1,500 invested, $500 kept in cash". */
    savedLine: (saved: string, rate: string, invested: string, kept: string) =>
      `You saved ${saved} (${rate}): ${invested} invested, ${kept} kept in cash`,
    savedFromSavings: (
      saved: string,
      rate: string,
      invested: string,
      fromSavings: string,
    ) =>
      `You saved ${saved} (${rate}) and invested ${invested}, ${fromSavings} of it from savings`,
    overspent: (over: string, rate: string, fromSavings: string) =>
      `You spent ${over} more than came in (${rate}): ${fromSavings} came from savings`,
    payrollNote:
      "Payroll contributions, like a 401(k) taken from your pay, aren't shown: they never pass through your bank.",
    nodeAmount: (name: string, amount: string) => `${name}, ${amount}`,
    nodeDrill: (name: string, amount: string) =>
      `${name}, ${amount}. Show these transactions`,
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
    change: "Change",
    count: "Transactions",
    groups: "By category group",
    expand: (name: string) => `Show the categories in ${name}`,
    collapse: (name: string) => `Hide the categories in ${name}`,
    drill: (name: string) => `Show the transactions for ${name}`,
    /** The running total of spending through the period against the previous period's. */
    pace: {
      heading: "Running total",
      chartLabel:
        "Line chart of spending's running total through this period, with the previous period as a dashed line",
      tableCaption:
        "Running total of spending, this period and the previous one",
      date: "Date",
      previousDate: "Date in the previous period",
      noValue: "—",
      /**
       * Legend and table names, this period's line then the previous one's, for periods that
       * aren't named by their dates (months, quarters, and years are: "October", "Q3 2026", "2025").
       */
      names: {
        last_12_months: ["Last 12 months", "The 12 months before"],
        custom: ["This period", "Previous period"],
      } as Record<string, [string, string]>,
      /** A quarter's name with its year, "Q3 2026"; the year comes formatted. */
      quarterName: (quarter: number, year: string) => `Q${quarter} ${year}`,
      /** What the previous period is called in the summary: "November", "Q3", "2025". */
      than: {
        month: (monthName: string) => monthName,
        quarter: (quarter: number) => `Q${quarter}`,
        year: (year: number) => String(year),
        last_12_months: () => "the 12 months before",
        custom: (days: number) =>
          days === 1 ? "the day before" : `the ${days} days before`,
      },
      /** "$1,240 by Dec 12, $180 less than November by then". */
      summary: (total: string, by: string) => `${total} by ${by}`,
      less: (total: string, by: string, amount: string, than: string) =>
        `${total} by ${by}, ${amount} less than ${than} by then`,
      more: (total: string, by: string, amount: string, than: string) =>
        `${total} by ${by}, ${amount} more than ${than} by then`,
      same: (total: string, by: string, than: string) =>
        `${total} by ${by}, the same as ${than} by then`,
    },
    bars: "Bars",
    donut: "Donut",
    /** A group's share of spending; under half a percent reads "<1%". */
    share: (share: number) =>
      share > 0 && share < 0.005 ? "<1%" : `${Math.round(share * 100)}%`,
    barsLabel: "Spending by category group, largest first",
    barsKey: "Solid bar: this period. Light bar: the previous period.",
    netRefund: "More refunds than purchases",
    merchantsLabel: "Top merchants by spending",
    donutLabel: "Donut chart of each category group's share of spending",
    donutTotal: "Spent",
    other: "Other",
    otherGroups: (names: string) => `Other: ${names}`,
    leftOut: (count: number) =>
      count === 1
        ? "One group had more refunds than purchases, so it isn't a slice. Bars and Table show it."
        : `${count} groups had more refunds than purchases, so they aren't slices. Bars and Table show them.`,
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
    noIncomeUnfiltered: "No income in this period.",
    chartLabel:
      "Bar chart of income and spending per month, with the savings rate as a line",
    /** "Show the transactions for Income, March 2026". */
    drill: (what: string) => `Show the transactions for ${what}`,
  },
  netWorth: {
    title: "Net worth",
    date: "Date",
    total: "Total",
    change: "Change in this range",
    chartLabel:
      "Stacked area chart of net worth by type, with credit cards and loans below zero, and a line for net worth",
    lineChartLabel: "Line chart of net worth over the period",
    debtPaidDown: (amount: string) => `Debt paid down ${amount}`,
    newDebt: (amount: string) => `New debt ${amount}`,
    noDebtChange: "No change in debt",
  },
  drill: {
    loading: "Loading transactions…",
    loadingMore: "Loading more…",
    empty: "No transactions are behind this number.",
    failed: "These transactions couldn't be loaded.",
    total: "Total",
    inMonth: (name: string, month: string) => `${name}, ${month}`,
  },
  /** Keys the report sends that aren't categories. */
  flowNames: {
    invested: "Invested",
    kept_in_cash: "Kept in cash",
    from_savings: "From savings",
    net_refunds: "Refunds beyond purchases",
    income_reversed: "Income reversed",
    uncategorized: "Uncategorized",
  } as Record<string, string>,
  percent: (n: number) => `${n}%`,
};
