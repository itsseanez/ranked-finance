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
