/** Every piece of UI text for the Money page and the review count. */
export const text = {
  page: { title: "Money" },
  review: {
    title: "Review",
    loading: "Loading…",
    categoriesFailed: "The categories couldn't be loaded. Reload the page.",
    empty: "Nothing to review",
    count: (n: number) => `${n} to review`,
  },
  uncategorized: {
    title: "Uncategorized",
    loadMore: "Show more",
    loadingMore: "Loading…",
    categoryFor: (description: string) => `Category for ${description}`,
    choose: "Choose a category",
    always: (merchant: string) => `Always do this for ${merchant}`,
    save: "Save",
    saving: "Saving…",
    pending: "Pending",
  },
  transfers: {
    title: "Possible transfers",
    loadMore: "Show more",
    loadingMore: "Loading…",
    one: (account: string) => `Is this the transfer to ${account}?`,
    several: "Which account did this money go to?",
    confirm: "Confirm",
    confirming: "Confirming…",
    notATransfer: "Not a transfer",
    noneOfThese: "None of these",
  },
};
