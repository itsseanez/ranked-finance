/** Every piece of UI text for bank connections: linking, reviewing, reconnecting, disconnecting. */
export const text = {
  connect: {
    button: "Connect an account",
    phoneButton: "Connect",
  },
  link: {
    button: "Link a bank",
    phoneButton: "Link",
  },
  status: {
    connected: "Connected",
    needsReconnect: "Needs reconnect",
    reconnectBefore: (date: string) => `Reconnect before ${date}`,
    newAccounts: "New accounts available",
    revoked: "Access was turned off at the bank",
    revokedHint:
      "If Reconnect doesn't work, disconnect this bank and connect it as new.",
  },
  card: {
    updated: (relative: string) => `Updated ${relative}`,
    notUpdatedSince: (date: string) => `Not updated since ${date}`,
    reconnect: "Reconnect",
    add: "Add",
    disconnect: "Disconnect",
    menu: (name: string) => `More actions for ${name}`,
    /** No open accounts: all deleted or closed, or only other-currency ones (the review says why). */
    noAccounts: "No accounts",
  },
  disconnect: {
    title: (name: string) => `Disconnect ${name}?`,
    body: "The app stops syncing this bank login. Choose what happens to its accounts.",
    choices: "Its accounts",
    keep: "Keep its accounts (they become hand-entered)",
    keepHint: "They stay as accounts you can update yourself.",
    close: "Keep them and mark them closed",
    closeHint: "They count as zero from today. Their history stays.",
    delete: "Delete its accounts permanently",
    deleteHint:
      "This permanently deletes the accounts, their transactions, and their balance history. You lose any rank they earned you. This can't be undone.",
    deleteList: "Accounts that will be deleted",
    confirm: "Disconnect",
    /** The hint row's Enter key: "Enter to disconnect". */
    enterHint: "to disconnect",
  },
  review: {
    title: (institution: string) => `Accounts from ${institution}`,
    intro:
      "Check each account. Anything you leave unanswered stays on its card for later.",
    mask: (mask: string) => `•••• ${mask}`,
    type: "Type",
    confirmType: "Confirm type",
    chooseType: "Choose a type",
    sameQuestion: (name: string) => `Is this the same as ${name}?`,
    yes: "Yes",
    no: "No",
    sameAs: "Same as…",
    sameAsFor: (name: string) => `Same as… for ${name}`,
    pickLabel: (name: string) => `Hand-entered account that ${name} replaces`,
    pickPlaceholder: "Choose an account",
    pickConfirm: "Same account",
    pickCancel: "Cancel",
    skippedTitle: "Not added yet",
    skipped: (currency: string) =>
      `Accounts in ${currency} arrive with currency support.`,
  },
  limit: {
    title: "Bank connections",
    used: (used: number, limit: number) => `${used} of ${limit} used`,
    usedSentence: (used: number, limit: number) =>
      `${used} of ${limit} bank connections used`,
    note: "Reconnecting a broken login doesn't use a slot. Disconnecting doesn't give one back.",
  },
  oauth: {
    finishing: "Finishing your bank connection…",
    expired:
      "This bank connection can't be resumed. Start again from Settings.",
    back: "Back to Settings",
  },
};
