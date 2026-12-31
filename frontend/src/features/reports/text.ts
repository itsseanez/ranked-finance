/** Every piece of UI text for the Reports page. */
import type { CardTab } from "@/features/reports/cards";
import type { TabKey } from "@/features/reports/tabs";

const plural = (n: number, one: string, many: string) =>
  `${n} ${n === 1 ? one : many}`;

/** "1 year" or "1.5 more years", from a number already formatted. */
const yearsOf = (years: string, more = "") =>
  `${years} ${more}${years === "1" ? "year" : "years"}`;

/** How much time a peer comparison's amounts cover. */
export type PeerPer = "month" | "quarter" | "year";
const perWords: Record<PeerPer, { ly: string; short: string }> = {
  month: { ly: "monthly", short: "mo" },
  quarter: { ly: "quarterly", short: "qtr" },
  year: { ly: "yearly", short: "yr" },
};

/** How you compare's groups: their headings, and their names in Customize. */
const compareGroupNames = {
  wealth: "Wealth",
  income_spending: "Income & spending",
  debt: "Debt",
};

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
    /** The printed title with the open tab: "Ranked Finance report · Spending". */
    withTab: (title: string, tab: string) => `${title} · ${tab}`,
    /** "Accounts: Checking, Savings"; one name reads "Account: Checking". */
    filter: (one: string, many: string, names: string[]) =>
      `${names.length === 1 ? one : many}: ${names.join(", ")}`,
    accounts: ["Account", "Accounts"],
    categories: ["Category", "Categories"],
    merchants: ["Merchant", "Merchants"],
    tags: ["Tag", "Tags"],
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
    /** The header's button: "Filters", or "Filters · 2" with two active. */
    button: (count: number) => (count ? `Filters · ${count}` : "Filters"),
    untagged: "Untagged",
    /** The chip for a tag that was deleted after this address was saved. */
    missingTag: "Deleted tag",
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
    saveFailed: "Your layout couldn't be saved.",
    retry: "Retry",
  },
  /** The cards inside each tab, as Customize and the hidden-card line name them. */
  cards: {
    names: {
      cash_flow: {
        cash_flow: "Where your money went",
        income_spending: "Income and spending",
      },
      spending: {
        where_it_went: "Where it went",
        merchants: "Top merchants",
        pace: "Spending pace",
        compared: "Compared with households like yours",
      },
      net_worth: { net_worth: "Net worth", assets: "Assets", debt: "Debt" },
      compare: { rank: "Your rank", ...compareGroupNames },
    } satisfies Record<CardTab, Record<string, string>>,
    allHidden: "All cards on this tab are hidden",
    /** A link pointed at a card that is hidden; Show brings it back. */
    isHidden: (name: string) => `${name} is hidden on this tab`,
    show: "Show",
  },
  tabs: {
    label: "Reports",
    names: {
      cash_flow: "Cash flow",
      spending: "Spending",
      income: "Income",
      net_worth: "Net worth",
      compare: "Compare",
    } satisfies Record<TabKey, string>,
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
    /** "1 filter no longer applies": filters on accounts or tags that were deleted. */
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
  compare: {
    title: "How you compare",
    /** After the chips: what's being compared. */
    scope: "Household, shared accounts",
    loading: "Loading the comparison…",
    loadFailed: "The comparison with other households couldn't be loaded.",
    empty: "Nothing to compare yet.",
    /** Flows need 3 complete months of history (spec, What the comparisons measure). */
    fewMonths:
      "Income, spending, and saving compare once the household has 3 complete months of history.",
    rows: {
      netWorth: "Net worth",
      income: "Income after tax",
      spending: "Compared spending",
      totalDebt: "Total debt",
      debtToIncome: "Debt-to-income",
      payments: "Debt payments",
      saved: "Saved last year",
    },
    /** A tile's big number for a percentile: "77th", then "percentile" beside it. */
    percentileUnit: "percentile",
    ofIncome: "of income",
    /** The spending verdict: "13% less" or "13% more" (in words, never color alone). */
    difference: (percent: number, less: boolean) =>
      `${percent}% ${less ? "less" : "more"}`,
    yes: "Yes",
    no: "No",
    /** Under Yes or No: "So did 58% of couples 35–44" / "58% of couples 35–44 did". */
    savedWords: (spentLess: boolean, percent: number, group: string) =>
      spentLess
        ? `So did ${percent}% of ${group}`
        : `${percent}% of ${group} did`,
    savedNoShareWords: "Spending against income, last 12 months",
    /** "9% of couples 35–44 pay over 40%". */
    over40Words: (percent: number, group: string) =>
      `${percent}% of ${group} pay over 40% of income`,
    /** "Higher than about 68% of couples 35–44" (net worth, income). */
    percentile: (kind: "higher" | "lower", percent: number, group: string) =>
      `${kind === "higher" ? "Higher" : "Lower"} than about ${percent}% of ${group}`,
    /** Under the cards: the time frame and the surveys. */
    when: "Last 12 months · balances today",
    sources: (surveys: string) => surveys,
    dollars: (month: string) => `${month} dollars`,
    /** The panels, in order (spec, Decided). */
    groups: compareGroupNames,
    /** A row's verdict: a short value on top, a few words under it. Never color alone. */
    verdict: {
      percentile: "percentile",
      less: (percent: number) => `Less than ${percent}%`,
      more: (percent: number) => `More than ${percent}%`,
      none: "None",
      ofGroup: "of the group",
      like: (percent: number) => `like ${percent}% of them`,
      thanAverage: "than the average",
      same: "Same",
      share: (percent: number) => `${percent}% of them did`,
    },
    /** An open row's link to the section behind it. */
    seeSection: (title: string) => `See ${title} →`,
    /** An open spending row: "You spend $3,410/mo on the categories the survey compares. The average is $3,900/mo." */
    spendingDetail: (mine: string, average: string) =>
      `You spend ${mine}/mo on the categories the survey compares. The average is ${average}/mo.`,
  },
  /** The peer comparison inside Spending, Income vs spending, and Net worth. */
  peerPart: {
    /** In Just me or with a filter, the part collapses to this (spec, What the comparisons measure). */
    collapsed: "Peer comparison shows for the whole household with no filters.",
    heading: "Compared with households like yours",
    source: (survey: string) => `Source: ${survey}`,
  },
  spendingPeers: {
    heading: "Compared with average households like yours",
    /** The comparison follows the period: a month's, a quarter's, or a year's worth. */
    label: (per: PeerPer) =>
      `Your ${perWords[per].ly} spending and the average, by comparison group`,
    /** "$900/mo", "$2,700/qtr", "$10,800/yr". */
    per: (amount: string, per: PeerPer) => `${amount}/${perWords[per].short}`,
    more: (amount: string) => `${amount} more`,
    less: (amount: string) => `${amount} less`,
    same: "About the same",
    columns: {
      group: "Comparison group",
      yours: (per: PeerPer) => `Yours per ${per}`,
      average: (per: PeerPer) => `Average per ${per}`,
      difference: "Difference",
    },
    /** "$1,840/mo isn't compared (mortgage, car payment, general merchandise, and others) because…". */
    notCompared: (amount: string, names: string) =>
      `${amount} isn't compared (${names}) because the survey counts it differently.`,
    others: "others",
    /** The verdict: "You spend 13% less than average for couples 35–44". */
    verdict: (percent: number, less: boolean, group: string) =>
      percent === 0
        ? `You spend about the same as average for ${group}`
        : `You spend ${percent}% ${less ? "less" : "more"} than average for ${group}`,
    /** "$3,410/mo on compared spending · average $3,900/mo" (amounts come with their "/mo"). */
    verdictDetail: (mine: string, average: string) =>
      `${mine} on compared spending · average ${average}`,
    /**
     * The comparison groups' names, keyed by the server's keys: each is named after the app
     * categories it covers, so it reads like the Spending list above it.
     */
    items: {
      groceries: "Groceries",
      eating_out: "Restaurants and coffee",
      alcohol: "Bars and alcohol",
      rent: "Rent",
      utilities: "Utilities",
      gas: "Gas",
      car_upkeep: "Car maintenance and parking",
      getting_around: "Transit, rideshare, and flights",
      car_home_insurance: "Car and home insurance",
      health_care: "Doctor, dental, and vision",
      clothing: "Clothing",
      home_electronics: "Home goods and electronics",
      entertainment: "Entertainment",
      personal_care: "Hair and beauty",
      childcare_education: "Childcare and education",
      pets: "Pets",
      giving: "Gifts and giving",
      lodging: "Lodging",
    } as Record<string, string>,
    /** Under a row whose spending an unlinked account may pay part of. */
    caveats: {
      health_care:
        "Spending paid from an FSA or HSA you haven't linked isn't counted on your side.",
      childcare_education:
        "Spending paid from a dependent-care FSA you haven't linked isn't counted on your side.",
    } as Record<string, string>,
  },
  incomePeers: {
    /** "Higher than about 52% of couples 35–44 (CPS)", under the Income after tax tile's label. */
    income: (
      kind: "higher" | "lower",
      percent: number,
      group: string,
      survey: string,
    ) =>
      `${kind === "higher" ? "Higher" : "Lower"} than about ${percent}% of ${group} (${survey})`,
    incomeLabel: "Income after tax",
    savedLabel: "Saved last year",
    /** The SCF has a third answer ("about the same"), so the other share is never 100 − share. */
    saved: (spentLess: boolean, percent: number, group: string) =>
      spentLess
        ? `You spent less than you brought in. So did ${percent}% of ${group}.`
        : `You spent more than you brought in. ${percent}% of ${group} spent less than they brought in.`,
    savedNoShare: (spentLess: boolean) =>
      spentLess
        ? "You spent less than you brought in."
        : "You spent more than you brought in.",
  },
  netWorthPeers: {
    /** "Higher than about 68% of couples 35–44 (SIPP)", under the Net worth tile's label. */
    line: (
      kind: "higher" | "lower",
      percent: number,
      group: string,
      survey: string,
    ) =>
      `${kind === "higher" ? "Higher" : "Lower"} than about ${percent}% of ${group} (${survey})`,
  },
  /** Labels shared by the Debt and Assets sections. */
  peers: {
    yours: "Yours",
    median: "Typical",
    /** For a household in Canada: its own amounts, with no peer columns. */
    amount: "Amount",
    showTable: "Show table",
    hideTable: "Hide table",
    /** The pill on a row: the gap between the two amounts shown. */
    more: (amount: string) => `${amount} more`,
    less: (amount: string) => `${amount} less`,
    same: "About the same",
  },
  debt: {
    title: "Debt",
    items: {
      card: "Credit cards",
      auto: "Car loans",
      student: "Student loans",
      mortgage: "Mortgage",
      other: "Other debt",
    } as Record<string, string>,
    total: "Total debt",
    /** "45% of couples 35–44 carry this". */
    carry: (percent: number, group: string) =>
      `${percent}% of ${group} carry this`,
    typical: (amount: string) => `typical balance for those who do: ${amount}`,
    /** The verdict at the top, from where the total stands. */
    verdictMore: (group: string) => `You have more debt than most ${group}`,
    verdictLess: (group: string) => `You have less debt than most ${group}`,
    verdictSame: (group: string) =>
      `You have about as much debt as most ${group}`,
    verdictNone: "You have no debt",
    /** "$292,604 total · more debt than about 78% of couples 35–44". */
    verdictDetail: (total: string, standing: string) =>
      `${total} total · ${standing.replace(/^./, (c) => c.toLowerCase())}`,
    donutLabel: "Your debt by type",
    donutTotal: "Total",
    cardNote: "A card paid in full each month counts as no debt.",
    ratiosHeading: "Against income before tax",
    over40: "Payments over 40% of income",
    yes: "Yes",
    no: "No",
    debtToIncome: "Debt-to-income",
    payments: "Debt payments to income",
    paymentsNote: "Payments over the last 12 complete months.",
    over40Yes: (percent: number, group: string) =>
      `Yours are over 40%, like ${percent}% of ${group}.`,
    over40No: (percent: number, group: string) =>
      `Yours aren't, but ${percent}% of ${group} put more than 40% of their income toward debt payments.`,
    over40YesNoShare: "Yours are over 40%.",
    over40NoNoShare: "Yours aren't over 40%.",
    /** "Based on Alex's income. Sam hasn't added theirs yet." The names come already joined. */
    basedOn: (included: string, missing: string | null, missingCount: number) =>
      `Based on ${included} income.${missing ? ` ${missing} ${missingCount === 1 ? "hasn't" : "haven't"} added theirs yet.` : ""}`,
    possessive: (name: string) => `${name}'s`,
    tableCaption: "Debt by type compared with other households",
    columns: {
      type: "Debt",
      share: "Share who carry it",
      typical: "Typical for those who do",
      compared: "Compared",
    },
  },
  assets: {
    title: "Assets",
    items: {
      cash: "Cash",
      retirement: "Retirement",
      investments: "Investments",
      home_equity: "Home equity",
    } as Record<string, string>,
    owners: "(owners)",
    ownersNote: "Home equity compares with homeowners only.",
    ownHome: "Your home",
    yes: "Yes",
    no: "No",
    youOwn: "Owned",
    youDontOwn: "Not owned",
    ownShare: (percent: number, group: string) =>
      `${percent}% of ${group} own their home`,
    notCompared: (kinds: string) =>
      `Not compared: ${kinds}. The survey counts them differently.`,
    kinds: {
      hsa: "HSA",
      crypto: "crypto",
      property: "property other than your home",
      other_asset: "other assets",
    } as Record<string, string>,
    verdictDetail: (total: string) => `${total} in savings and assets`,
    donutLabel: "Your savings and assets by type",
    donutTotal: "Total",
    tableCaption: "Savings and assets compared with other households",
    columns: { row: "Savings or asset", standing: "Compared" },
  },
  cashFlow: {
    title: "Where your money went",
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
    /** The four cards on the Spending tab. */
    everythingElse: "Everything else",
    merchantsDonutLabel:
      "Donut chart of each top merchant's share of all spending",
    merchantsDonutList: "Each top merchant's share of all spending",
    merchantsLeftOut: (count: number) =>
      count === 1
        ? "One merchant had more refunds than purchases, so it isn't a slice. Bars and Table show it."
        : `${count} merchants had more refunds than purchases, so they aren't slices. Bars and Table show them.`,
    leftOut: (count: number) =>
      count === 1
        ? "One group had more refunds than purchases, so it isn't a slice. Bars and Table show it."
        : `${count} groups had more refunds than purchases, so they aren't slices. Bars and Table show them.`,
  },
  /** The Income tab: where the money came from, by category or by payer. */
  income: {
    title: "Income",
    bars: "Bars",
    donut: "Donut",
    /** The split switch and its two choices. */
    byLegend: "Split income",
    byCategory: "By category",
    byPayer: "By payer",
    category: "Category",
    payer: "Payer",
    amount: "Amount",
    share: "Share",
    count: "Transactions",
    /** Income with no merchant on it. */
    noPayer: "No payer",
    other: "Other",
    otherNames: (names: string) => `Other: ${names}`,
    /** The share of a line whose income was reversed beyond what came in. */
    noShare: "—",
    /** Income minus anything reversed, the same as Cash flow's income. */
    netTotal: "Net income",
    /** Beside a line whose reversals beat what came in. */
    reversed: "Reversed",
    noIncome: "No income matches these filters.",
    noIncomeUnfiltered: "No income in this period.",
    drill: (name: string) => `Show the transactions for ${name}`,
    legendLabel: (by: "category" | "payer") =>
      by === "category"
        ? "Income categories in the chart. Choose one to show its transactions."
        : "Payers in the chart. Choose one to show its transactions.",
    chartLabel: (unit: string, by: "category" | "payer") =>
      `Stacked bar chart of income per ${unit}, split by ${by}`,
    donutLabel: (by: "category" | "payer") =>
      by === "category"
        ? "Donut chart of each income category's share of income"
        : "Donut chart of each payer's share of income",
    donutList: (by: "category" | "payer") =>
      by === "category"
        ? "Each income category's share of income"
        : "Each payer's share of income",
    tableCaption: (by: "category" | "payer") =>
      by === "category" ? "Income by category" : "Income by payer",
    /** Under the donut, when a line's reversals beat what came in. */
    reversedNote: (count: number, by: "category" | "payer") =>
      count === 1
        ? `One ${by} had more reversed than came in, so it isn't a slice and the slices add up to more than net income in the middle. It's listed above with its amount.`
        : `${count} ${by === "category" ? "categories" : "payers"} had more reversed than came in, so they aren't slices and the slices add up to more than net income in the middle. They're listed above with their amounts.`,
    allReversed:
      "More income was reversed than came in, so there's nothing to draw. The list shows each amount.",
    allZero:
      "Income in this period netted to zero, so there's nothing to draw. The list shows each amount.",
    /** Under the chart when a bar dips below zero. */
    belowZero: "Below zero: income that was reversed.",
  },
  incomeSpending: {
    title: "Income and spending",
    /** Under the title: how the period is split. */
    by: {
      day: "By day",
      week: "By week",
      month: "By month",
      year: "By year",
    } as Record<string, string>,
    /** The table's first column. */
    unit: {
      day: "Day",
      week: "Week",
      month: "Month",
      year: "Year",
    } as Record<string, string>,
    income: "Income",
    spending: "Spending",
    saved: "Saved",
    savedSoFar: "Saved so far",
    savingsRate: "Savings rate",
    noRate: "—",
    noIncome: "No income matches these filters.",
    noIncomeUnfiltered: "No income in this period.",
    chartLabel: {
      day: "Bar chart of income and spending per day, with the total saved so far as a line",
      week: "Bar chart of income and spending per week, with the total saved so far as a line",
      month:
        "Bar chart of income and spending per month, with the savings rate as a line",
      year: "Bar chart of income and spending per year, with the savings rate as a line",
    } as Record<string, string>,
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
  transactions: {
    heading: "Transactions",
    loading: "Loading transactions…",
    loadingMore: "Loading more…",
    empty: "No transactions in this period",
    failed: "Transactions couldn't be loaded.",
    removeNarrowing: (name: string) => `Remove ${name}`,
  },
  summary: {
    heading: "Summary",
    loading: "Loading summary…",
    failed: "Summary couldn't be loaded.",
    emptyValue: "–",
    totalTransactions: "Total transactions",
    largestTransaction: "Largest transaction",
    averageTransaction: "Average transaction",
    totalIncome: "Total income",
    totalSpending: "Total spending",
    totalInvested: "Total invested",
  },
  drill: {
    inPeriod: (name: string, period: string) => `${name}, ${period}`,
  },
  /** One tag's page (`/reports/tags/:id`). */
  tag: {
    back: "Reports",
    loading: "Loading this tag…",
    loadFailed: "This tag couldn't be loaded.",
    missing: "This tag doesn't exist. It may have been deleted or merged.",
    openInReports: "Open in Reports",
    exportLabel: (name: string) => `Export ${name} as CSV`,
    thisMonth: "This month",
    thisYear: "This year",
    /** The date is already formatted. */
    since: (date: string) => `Since ${date}`,
    spent: "spent",
    income: "Income",
    net: "Net",
    empty:
      "No spending or income has this tag yet. Add it to a transaction from an account or a report.",
    emptyMine:
      "Nothing in your own accounts has this tag. Switch to Household to see shared accounts.",
    trend: "Monthly trend",
    trendLabel: "Bar chart of spending with this tag, by month",
    trendLabelIncome:
      "Bar chart of spending and income with this tag, by month",
    month: "Month",
    spending: "Spending",
    byCategory: "By category",
    byMerchant: "By merchant",
    amount: "Amount",
    share: "Share",
    transactions: "Tagged transactions",
  },
  /** Monthly and yearly recaps (`/reports/recaps`). */
  recaps: {
    title: "Recaps",
    subtitle: "A look back at each month and year",
    back: "Reports",
    backToAll: "All recaps",
    loading: "Loading your recaps…",
    listFailed: "Your recaps couldn't be loaded.",
    empty:
      "No recaps yet. The first one shows up here when a month with transactions or balances is over.",
    yearsHeading: "Yearly recaps",
    monthsHeading: "Monthly recaps",
    yearToDate: "Year to date",
    /** The month or year is already formatted, here and below. */
    titleFor: (period: string) => `${period} recap`,
    loadingOne: "Loading this recap…",
    failed: "This recap couldn't be loaded.",
    unavailable:
      "There's no recap for this period. A month gets its recap once it's over, and a year from February.",
    previous: (period: string) => `Previous recap, ${period}`,
    next: (period: string) => `Next recap, ${period}`,
    openInReports: "Open in Reports",
    exportLabel: (period: string) => `Export the ${period} recap as CSV`,
    noValue: "—",
    rank: {
      title: "Rank",
      /** The date is already formatted. */
      asOf: (date: string) => `Rank on ${date}`,
      unranked: "No rank yet",
      startedAt: (rank: string) => `Started the year at ${rank}`,
      startedUnranked: "Started the year with no rank",
      changes: "Rank changes",
      noChanges: "No rank changes",
      /** Shown in Just me, where every other number is the viewer's own. */
      household: "The rank is the whole household's, from its shared accounts.",
    },
    summary: {
      title: "Income, spending, and savings",
      income: "Income",
      spending: "Spending",
      saved: "Saved",
      savingsRate: "Savings rate",
      invested: (amount: string) => `${amount} of it invested`,
      investedMore: (amount: string) => `${amount} invested`,
      averageOf: (months: number) => `the ${months}-month average`,
      /** "the same days in 2025", for a year that isn't over. */
      sameDays: (year: string) => `the same days in ${year}`,
      more: (amount: string, than: string) => `${amount} more than ${than}`,
      less: (amount: string, than: string) => `${amount} less than ${than}`,
      same: (than: string) => `Same as ${than}`,
      points: (n: number, than: string) =>
        `${plural(Math.abs(n), "point", "points")} ${n > 0 ? "higher" : "lower"} than ${than}`,
      noIncome: "No income",
      noPrevious: "Nothing earlier to compare with yet.",
    },
    netWorth: {
      title: "Net worth",
      up: (amount: string) => `Up ${amount}`,
      down: (amount: string) => `Down ${amount}`,
      same: "No change",
      fromTo: (start: string, end: string) => `${start} to ${end}`,
      type: "Type",
      change: "Change",
      empty: "No balances in this period.",
    },
    categories: {
      top: "Top categories",
      changes: "Biggest changes",
      changesNote: (average: string) => `Compared with ${average}.`,
      category: "Category",
      amount: "Amount",
      average: (months: number) =>
        months > 0 ? `${months}-month average` : "Average",
      change: "Change",
      percent: "Percent",
      noSpending: "No spending this month.",
      tooFewMonths:
        "Changes show up here once there are 2 complete months to average.",
      noChanges: "Nothing moved from the average this month.",
    },
    transactions: {
      title: "Largest transactions",
      date: "Date",
      name: "Name",
      category: "Category",
      tags: "Tags",
      amount: "Amount",
      empty: "No spending this month.",
    },
    tags: {
      title: "Tags",
      topTitle: "Top tags",
      empty: "No tagged spending in this period.",
      count: (n: number) => plural(n, "transaction", "transactions"),
      note: "A transaction with several tags counts under each one.",
    },
    legend: {
      title: "Progress toward Legend",
      /** Years of expenses saved, to one decimal. */
      years: (years: string) => yearsOf(years),
      headline: (years: string, target: number) =>
        `${years} of ${target} years of expenses saved`,
      gained: (years: string) => `${yearsOf(years, "more ")} than at the start`,
      lost: (years: string) => `${yearsOf(years, "fewer ")} than at the start`,
      same: "The same as at the start",
      bars: (target: number) =>
        `Years of expenses saved at the start and end, out of ${target}`,
      date: "Date",
      savings: "Savings",
      yearlySpending: "Yearly spending",
      covered: "Years saved",
      missing:
        "There isn't enough history yet to work this out. It needs balances and complete months of spending.",
      unknown: "Not enough history",
      /** Shown in Just me, where every other number is the viewer's own. */
      household:
        "Progress toward Legend is the whole household's, from its shared accounts.",
    },
    groups: {
      title: "Spending by category group",
      group: "Category group",
      change: "Change",
      percent: "Percent",
      share: "Share",
      key: (previous: string) =>
        `Solid bar: this year. Light bar: ${previous}.`,
      empty: "No spending in this period.",
    },
    months: {
      title: "Month by month",
      best: "Best month",
      worst: "Lowest month",
      soFar: "So far",
      callout: (month: string, rate: string) => `${month}, ${rate} saved`,
      open: (month: string) => `Open the ${month} recap`,
      empty: "No income or spending in this period.",
      month: "Month",
    },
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

/** A percent change with its sign ("+12%", "-8%"), or a dash when there is nothing to compare with. */
export const signedPercent = (n: number | null | undefined): string =>
  n == null ? text.recaps.noValue : `${n > 0 ? "+" : ""}${text.percent(n)}`;
