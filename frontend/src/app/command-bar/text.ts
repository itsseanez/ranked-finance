// All user-facing copy for the command bar's commands, in one place.
export const commandText = {
  transactions: { arg: "merchant or keyword", description: "Find a purchase" },
  accounts: { arg: "account name", description: "Jump to an account" },
  go: { arg: "page", description: "Open a page" },
  merchant: { arg: "merchant", description: "Spending at one place" },
  category: { arg: "category", description: "Spending in a category" },
  report: { arg: "saved report", description: "Open a saved report" },
  review: {
    arg: null,
    description: "Uncategorized transactions waiting in Money",
  },
  add: {
    arg: "account, bank, or asset",
    description: "Open the matching add dialog",
  },
  invite: { arg: null, description: "Invite someone to the household" },
  household: { arg: "household", description: "Switch households" },
  theme: { arg: "light, dark, or system", description: "Change the theme" },
} as const;

// All user-facing copy for the bar itself, in one place.
export const barText = {
  label: "Search or run a command",
  placeholder: "Search or Type /",
  /** The key chip at rest: the shortcut that focuses the bar. */
  shortcutMac: "⌘K",
  shortcutOther: "Ctrl K",
  /** The phone top bar's button that opens the bar full width. */
  open: "Search",
  close: "Close search",
  keyHints: "↑ ↓ move · Tab complete · ↵ run · esc",
  loading: "Searching…",
  failed: "Couldn't search right now. Try again.",
  /** Beside other results, while plain text's purchase search is still loading or has failed. */
  purchasesLoading: "Searching purchases…",
  purchasesFailed: "Couldn't search purchases right now.",
  groups: {
    commands: "Commands",
    pages: "Pages",
    accounts: "Accounts",
    reports: "Saved reports",
    purchases: "Purchases",
    merchants: "Merchants",
    categories: "Categories",
    households: "Households",
    themes: "Themes",
    add: "Add",
  },
  pending: "Pending",
  /** A Settings section, as /go lists it. */
  settingsSection: (section: string) => `${section} settings`,
  mask: (mask: string) => `··${mask}`,
  /** Between an account's bank and its mask: "Chase · ··1234". */
  detailSeparator: " · ",
  reportsLink: (merchant: string) => `Show '${merchant}' in Reports →`,
  noCommands: (typed: string) => `No commands match '${typed}'`,
  noPurchases: (typed: string) => `No purchases match '${typed}'`,
  noMatches: (typed: string) => `Nothing matches '${typed}'`,
  typeMore: "Type at least 2 letters to search purchases",
  themes: { light: "Light", dark: "Dark", system: "System" },
  addKinds: { account: "Account", bank: "Bank", asset: "Asset" },
};
