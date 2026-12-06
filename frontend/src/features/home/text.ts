/** Every piece of UI text for the Home page. */
export const text = {
  page: { title: "Home" },
  netWorth: {
    label: "Net worth",
    loading: "Loading…",
    thisWeek: "this week",
  },
  chart: {
    label: "Net worth over time",
    rangeGroup: "Time range",
    ranges: { "30d": "30D", "1y": "1Y", all: "All" },
    scrubHint:
      "Use the left and right arrow keys to move through the chart, Home and End to jump to the ends.",
    derivedNote: "worked out from transactions",
    showTable: "Show as table",
    hideTable: "Hide table",
    tableCaption: "Net worth by day",
    dateColumn: "Date",
    valueColumn: "Net worth",
    loadingHistory: "Loading…",
    historyFailed: "The chart couldn't be loaded.",
    empty: "No history yet.",
  },
  groups: {
    cash: "Cash",
    investments: "Investments",
    liabilities: "Liabilities",
    property: "Property & other",
  } as Record<string, string>,
  card: {
    count: (n: number, group: string) =>
      group === "property"
        ? `${n} ${n === 1 ? "asset" : "assets"}`
        : `${n} ${n === 1 ? "account" : "accounts"}`,
    noAccounts: "No accounts yet",
    updated: (when: string) => `Updated ${when}`,
    enteredByHand: (when: string) => `Entered by hand · ${when}`,
    needsReconnect: "Needs reconnect",
    notInNetWorth: {
      currency: "Not in net worth until currency support",
      duplicate:
        "Not in net worth until you answer whether it's the same as another account",
    },
    equity: (amount: string) => `Equity ${amount}`,
    emptyProperty:
      "Your car, home, or valuables. They count toward net worth and ranks.",
    addAsset: "+ Add an asset",
    addAnother: "+ Add an asset",
    loadFailed: "Your accounts couldn't be loaded.",
  },
  asset: {
    title: "Add an asset",
    tabs: "Kind of asset",
    home: "Home",
    other: "Car or other",
    address: "Address",
    addressRequired: "Enter the home's address.",
    estimatedValue: "Estimated value",
    estimating: "Looking up an estimate…",
    range: (low: string, high: string) => `Range ${low} to ${high}`,
    estimateSource: "from nearby sales · updated monthly",
    estimateNotFound:
      "We couldn't find an estimate for that address. Enter the value yourself.",
    estimateUnavailable:
      "The estimate service can't be reached right now. Enter the value yourself.",
    mortgage: "Mortgage on this home",
    linkLoan: "Link a loan",
    noLoan: "No loan",
    name: "Name",
    nameHint: "For example, 2019 Honda Civic.",
    nameRequired: "Enter a name.",
    value: "Value",
    valueRequired: "Enter a value, like 18000.",
    footer:
      "Counts toward your net worth and ranks. You can override the estimate any time. Cars and other assets are entered by hand, and they count too.",
    cancel: "Cancel",
    addHome: "Add home",
    addOther: "Add asset",
    saving: "Adding…",
  },
};
