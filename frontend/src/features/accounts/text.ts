import { debtTypeLabels, kindLabels } from "@/lib/account-kinds";

/** Every piece of UI text for the accounts feature and the Accounts page. */
export const text = {
  page: {
    title: "Accounts",
    subtitle:
      "Connections, hand-entered balances, and which goal each account funds.",
    connect: "Connect an account",
    phoneConnect: "Connect",
  },
  list: {
    loading: "Loading accounts…",
    empty:
      "No accounts yet. Connect one, or enter a balance by hand, to start counting your net worth.",
  },
  card: {
    enteredByHand: "Entered by hand",
    updated: (relative: string) => `updated ${relative}`,
    separator: " · ",
    accountCount: (n: number) => `${n} accounts`,
    hidden: "Hidden",
    needsUpdate: "Needs an update",
    closed: (date: string) => `Closed ${date}`,
    unhideAccount: (name: string) => `Unhide ${name}`,
    confirmType: "Confirm type",
    confirmTypeFor: (name: string) => `Confirm the type of ${name}`,
    sameQuestion: (name: string) => `Is this the same as ${name}?`,
    yes: "Yes",
    no: "No",
    enterApr: "Enter APR",
    enterAprFor: (name: string) => `Enter the APR for ${name}`,
    closedByBank: (date: string) => `Closed by bank ${date}`,
    reopen: "Reopen",
    reopenAccount: (name: string) => `Reopen ${name}`,
    reopenHint:
      "The bank no longer sends this account. Reopening keeps it as a hand-entered account at its last balance.",
  },
  balanceForm: {
    label: "Balance today",
    debtLabel: "Amount owed today",
    debtHint: "Enter what you owe as a positive amount.",
    update: "Update",
    updating: "Updating…",
    updated: "Balance updated.",
  },
  menu: {
    open: (name: string) => `More actions for ${name}`,
    rename: "Rename",
    editDetails: "Edit details",
    hide: "Hide",
    unhide: "Unhide",
    markClosed: "Mark closed",
    reopen: "Reopen",
    delete: "Delete",
  },
  kinds: kindLabels,
  debtTypes: debtTypeLabels,
  reminders: {
    two_weeks: "Every 2 weeks",
    monthly: "Monthly",
    quarterly: "Quarterly",
    never: "Never",
  } as Record<string, string>,
  form: {
    name: "Account name",
    institution: "Institution (optional)",
    last4: "Last 4 (optional)",
    last4Hint:
      "The last 4 digits of the account number. Helps spot duplicates.",
    institutionHint: "Accounts at the same institution share a card.",
    kind: "Type",
    balance: "Balance today",
    balanceHint: "For a debt, enter what you owe as a positive amount.",
    apr: "Interest rate (APR %)",
    minimumPayment: "Minimum payment (optional)",
    reminder: "Remind me to update it",
    cancel: "Cancel",
    save: "Save",
    saving: "Saving…",
    nameRequired: "Enter a name.",
    invalidAmount: "Enter an amount like 1,250.00.",
    aprRequired: "A debt needs an interest rate.",
    debtType: "Type of debt",
    debtTypeChoose: "Choose…",
    debtTypeRequired: "Choose the type of debt.",
    emergencyFund: "This is my emergency fund",
    emergencyFundHint: "Bronze and Gold count only the accounts you mark.",
    linkedLoan: "Mortgage",
    chooseLoan: "Choose a loan",
    primaryResidence: "Primary residence",
    primaryResidenceHint:
      "Where you live. Ranks leave it out and count the equity in your other property.",
    paysInFull: "I pay this card in full every month",
    paysInFullHint:
      "A card you pay in full isn't debt. Turn this off if you carry a balance.",
    paysInFullLinkedHint:
      "Used only when your bank doesn't report your statements.",
    monthlyContribution: "Monthly contribution from your paycheck or employer",
    monthlyContributionHint:
      "Payroll deductions and employer match that don't pass through your bank. Leave transfers from your bank out; they're counted already.",
    roth: "Roth (after-tax)",
    rothHint:
      "Roth money is already taxed, so it counts in full toward your rank; other retirement money counts at 85% for the tax due when you take it out.",
  },
  add: {
    title: "Add an account by hand",
    submit: "Add account",
    checking: "Checking…",
    duplicateQuestion: (name: string) => `Is this the same as ${name}?`,
    duplicateHint:
      "If it is, its balance is updated instead, so nothing is counted twice.",
    yes: "Yes",
    no: "No, add it",
  },
  detail: {
    funds: (parts: string[]) => `Funds: ${parts.join(" · ")}`,
    fundsStep: (n: number) => `step ${n} of your plan`,
    back: "Back",
    loading: "Loading…",
    titleSeparator: " · ",
    status: {
      connected: "Connected",
      needsReconnect: "Needs reconnect",
      manual: "Entered by hand",
      closed: "Closed",
    },
    emergencyFund: "Emergency fund",
    updated: (relative: string) => `Updated ${relative}`,
    balance: "Balance",
    // Same group names as the sections on Accounts.
    groups: {
      cash: "Cash",
      investments: "Investments",
      credit_cards: "Credit cards",
      loans: "Loans",
      property: "Property & other",
    } as Record<string, string>,
    countedIn: (group: string, total: string) =>
      `Counted in ${group} · part of your ${total} net worth`,
    notInNetWorth: {
      currency: "Not in net worth until currency support",
      duplicate:
        "Not in net worth until you answer whether it's the same as another account.",
      answer: "Answer the question above.",
    },
    range: (low: string, high: string) => `Range ${low} to ${high}`,
    valued: (date: string) => `valued ${date}`,
    equity: (amount: string) => `Equity ${amount}`,
    revalue: "Use the estimate again",
    revaluing: "Looking up the estimate…",
    search: "Search transactions",
  },
  transactions: {
    loading: "Loading transactions…",
    loadingMore: "Loading more…",
    empty: "No transactions yet.",
    noMatches: (q: string) => `No transactions match “${q}”.`,
    monthFlow: { in: "In", out: "Out", separator: " · " },
    pending: "Pending",
    uncategorized: "Uncategorized",
    categoryFor: (name: string) => `Category for ${name}`,
    alwaysPrompt: (name: string) => `Do this for every “${name}”?`,
    always: "Always do this",
    dismiss: "Dismiss",
    alwaysDone: (name: string, category: string) =>
      `Done: every “${name}” is now ${category}.`,
  },
  rename: { title: "Rename account" },
  edit: {
    title: "Edit details",
    aprTitle: (name: string) => `Enter the APR for ${name}`,
  },
  close: {
    title: (name: string) => `Mark ${name} closed`,
    body: "A closed account counts as zero from the day it closes. Its history stays, and you can reopen it.",
    date: "Closed on",
    confirm: "Mark closed",
  },
  remove: {
    title: (name: string) => `Delete ${name}?`,
    body: "This removes the account and its balance. It can't be undone.",
    confirm: "Delete",
  },
  filter: {
    legend: "Account type",
    all: "All",
  },
  netWorth: {
    label: "Net worth",
    loading: "Loading…",
  },
  summary: {
    title: "Summary",
    assets: "Assets",
    liabilities: "Liabilities",
  },
  hiddenAndClosed: {
    title: "Hidden and closed",
    count: (n: number) => `${n} ${n === 1 ? "account" : "accounts"}`,
    hidden: "Hidden",
    closed: "Closed",
  },
  typeGroups: {
    cash: "Cash",
    investments: "Investments",
    credit_cards: "Credit cards",
    loans: "Loans",
    property: "Property & other",
  } as Record<string, string>,
  typeCard: {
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
      "Your car, home, or valuables. They count toward net worth; a rental or second home also counts toward your rank.",
    /** The add button beside each section's name: a short label, and the full one for screen readers. */
    addShort: "Add",
    add: {
      cash: "Add a cash account",
      investments: "Add an investment",
      credit_cards: "Add a credit card",
      loans: "Add a loan",
      property: "Add an asset",
    } as Record<string, string>,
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
      "Counts toward your net worth, and toward your rank if it's a rental or second home. You can override the estimate any time. Cars and other assets are entered by hand.",
    cancel: "Cancel",
    addHome: "Add home",
    addOther: "Add asset",
    saving: "Adding…",
  },
};
