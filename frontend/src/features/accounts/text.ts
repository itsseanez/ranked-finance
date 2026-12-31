import { netWorthCardText } from "@/components/net-worth-card-text";
import { debtTypeLabels, kindLabels } from "@/lib/account-kinds";
import { formatPercent } from "@/lib/percent";

/** Every piece of UI text for the accounts feature. */
export const text = {
  /** Account detail's prompts and actions (AccountActions). */
  card: {
    unhideAccount: (name: string) => `Unhide ${name}`,
    sameQuestion: (name: string) => `Is this the same as ${name}?`,
    yes: "Yes",
    no: "No",
    enterApr: "Enter APR",
    enterAprFor: (name: string) => `Enter the APR for ${name}`,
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
    makePrivate: "Make private",
    share: "Share with household",
    move: "Move to another household…",
    delete: "Delete",
  },
  move: {
    title: (name: string) => `Move ${name} to another household`,
    body: "Its transactions and balance history move with it. It stops counting here and starts counting there. Past ranks in both households stay as they were.",
    household: "Household",
    confirm: "Move account",
    /** The hint row's Enter key: "Enter to move". */
    enterHint: "to move",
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
    back: "Back",
    save: "Save",
    /** The hint row's Enter key: "Enter to save". */
    enterHint: "to save",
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
      "Payroll deductions and employer match that don't pass through your bank. Leave transfers from your bank out, since they're counted already.",
    roth: "Roth (after-tax)",
    rothHint:
      "Roth money is already taxed, so it counts in full toward your rank. Other retirement money counts at 85% for the tax due when you take it out.",
  },
  /** The add forms' switch: a new account is shared with the household unless this is on. */
  keepPrivate: {
    label: "Keep this account private",
    hint: "Only you see it. It counts in your Just me view, not toward the household's net worth or rank.",
  },
  add: {
    title: "Add an account by hand",
    submit: "Add account",
    checking: "Checking…",
    enterHint: "to add",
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
    private: "Private",
    addedBy: (name: string) => `Added by ${name}`,
    addedByFormerMember: "Added by a former member",
    notInHouseholdTotals:
      "Not in household totals. Only you can see this account.",
    updated: (relative: string) => `Updated ${relative}`,
    balance: "Balance",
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
    showLatest: "Show latest transactions",
    empty: "No transactions yet.",
    noMatches: (q: string) => `No transactions match “${q}”.`,
    noTagMatches: "No transactions match this tag filter.",
    monthFlow: { in: "In", out: "Out", separator: " · " },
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
    /** The hint row's Enter key: "Enter to mark closed". */
    enterHint: "to mark closed",
  },
  remove: {
    title: (name: string) => `Delete ${name}?`,
    body: (name: string) =>
      `This permanently deletes ${name}, its transactions, and its balance history. Your net worth chart will no longer include it. This can't be undone.`,
    /** A shared account counts toward the ranks; a private one never did. */
    ranks:
      "Your ranks are worked out again without it, so you lose any rank it earned you.",
    closeInstead: "To keep those ranks, mark it closed instead.",
    linked: (institution: string) =>
      `It won't come back when ${institution} syncs.`,
    confirmLabel: (name: string) => `Type ${name} to confirm`,
    confirm: "Delete permanently",
  },
  hiddenAndClosed: {
    title: "Hidden and closed",
    count: (n: number) => `${n} ${n === 1 ? "account" : "accounts"}`,
    hidden: "Hidden",
    closed: "Closed",
  },
  typeGroups: netWorthCardText.typeGroups,
  panel: {
    tabsLegend: "Account type",
    tabs: { all: "All", assets: "Assets", debts: "Debts" },
    /** The "+" button, by tab. */
    newAccount: { all: "New account", assets: "New asset", debts: "New debt" },
    expandAll: "Expand all",
    collapseAll: "Collapse all",
    /** The button at the foot of each open group, by group key. */
    newInGroup: {
      cash: "New cash account",
      investments: "New investment",
      credit_cards: "New credit card",
      loans: "New loan",
      property: "New property",
    } as Record<string, string>,
    empty: "No accounts yet",
    loading: "Loading accounts…",
  },
  /** An account row's warning line (AccountRow). */
  row: {
    enteredByHand: (when: string) => `Entered by hand · ${when}`,
    needsReconnect: "Needs reconnect",
    /** The link's name: "Checking, $3,100.00, down 24.0% in 30 days". `change` is formatted. */
    trend: {
      up: (change: string) => `up ${change} in 30 days`,
      down: (change: string) => `down ${change} in 30 days`,
      none: "no change in 30 days",
    },
    notInNetWorth: {
      currency: "Not in net worth until currency support",
      duplicate:
        "Not in net worth until you answer whether it's the same as another account",
    },
    /** On your own private account: only you see it, and it counts toward nothing shared. */
    private: "Private",
    notInHouseholdTotals: "Not in household totals",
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
      "Counts toward the household's net worth, and toward its rank if it's a rental or second home. You can override the estimate any time. Cars and other assets are entered by hand.",
    /** The footer with "Keep this account private" on. */
    footerPrivate:
      "Kept private: only you see it, and it counts toward nothing in the household. You can override the estimate any time. Cars and other assets are entered by hand.",
    enterHint: "to add",
    addHome: "Add home",
    addOther: "Add asset",
    saving: "Adding…",
  },
};

/** "up 12.3% in 30 days": the direction is the sign of the server's percent, for debts too. */
export function trendPhrase(percent: string): string {
  const n = Number(percent);
  if (n === 0) return text.row.trend.none;
  const change = formatPercent(percent.replace(/^-/, ""));
  return n > 0 ? text.row.trend.up(change) : text.row.trend.down(change);
}
