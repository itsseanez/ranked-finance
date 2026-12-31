/** UI text for the app-level pages (Settings and its sections). */
export const text = {
  settings: {
    title: "Settings",
    /** Names the side panel's landmark, the phone button that opens it, and its sheet. */
    panelLabel: "Settings",
    sectionsLabel: "Settings sections",
    general: "General",
    accounts: "Accounts",
    institutions: "Institutions",
    income: "Income",
    tags: "Tags",
    household: "Household",
    you: "You",
    profile: "Profile",
    back: "Settings",
    backLabel: "Back to Settings",
  },
  accounts: {
    title: "Accounts",
    subtitle:
      "Every account, including hidden and closed ones. Open one to edit, hide, or close it.",
    loading: "Loading your accounts…",
    empty: "No accounts yet",
  },
  tags: {
    title: "Tags",
    subtitle:
      "Labels for a trip, a project, or taxes. Tags never change your categories, ranks, or plan.",
    add: "New tag",
    loading: "Loading your tags…",
    empty: "No tags yet",
    emptyHint:
      "Create one here, or add a tag to any transaction from an account or a report.",
    listLabel: "Tags",
    count: (n: number, shown: string) =>
      `${shown} ${n === 1 ? "transaction" : "transactions"}`,
    menu: (name: string) => `Actions for ${name}`,
    edit: "Edit",
    merge: "Merge into another tag",
    delete: "Delete",
    name: "Name",
    nameRequired: "Enter a name.",
    color: "Color",
    createTitle: "New tag",
    create: "Create tag",
    createHint: "to create",
    editTitle: (name: string) => `Edit ${name}`,
    save: "Save",
    saveHint: "to save",
    mergeTitle: (name: string) => `Merge ${name}`,
    mergeInto: "Merge into",
    mergeChoose: "Choose a tag",
    mergeBody: (name: string, count: string) =>
      `${count} move to the tag you choose, and so do its merchant rules. Then ${name} is deleted. This can't be undone.`,
    mergeConfirm: "Merge",
    mergeHint: "to merge",
    deleteTitle: (name: string) => `Delete ${name}?`,
    /** `count` reads "12 transactions". */
    deleteBody: (n: number, count: string) =>
      n === 0
        ? "No transactions you can see have this tag. This can't be undone."
        : `${count} will lose this tag. The transactions themselves stay. This can't be undone.`,
    deleteConfirm: "Delete",
    deleteHint: "to delete",
  },
  institutions: {
    title: "Institutions",
    subtitle: "Your bank logins: reconnect or disconnect them here.",
    loading: "Loading your banks…",
    accountsFailed:
      "Couldn't load the accounts for this bank. Reload to try again.",
    noBanks: "No banks linked yet.",
    /** Beside "Link a bank": the new bank's accounts are shared with the household unless this is on. */
    keepPrivate: "Keep this account private",
    keepPrivateHint:
      "Only you see the new bank's accounts. They count in your Just me view, not toward the household's net worth or rank.",
  },
};
