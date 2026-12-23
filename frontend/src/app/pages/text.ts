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
