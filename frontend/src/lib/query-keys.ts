/**
 * TanStack Query keys that more than one feature reads or invalidates. Linking a bank changes the
 * account list, and answering an account's question changes the connections' health.
 */
export const accountsQueryKey = ["accounts"] as const;
export const accountHealthQueryKey = ["accounts", "health"] as const;
export const connectionsQueryKey = ["connections"] as const;
/** Net worth and its history. Anything that changes a balance invalidates these. */
export const netWorthQueryKey = ["net-worth"] as const;
/** The Review section on Money: its count, the uncategorized list, and the transfer cards. */
export const reviewQueryKey = ["review"] as const;
/** The category list, for every category select. */
export const categoriesQueryKey = ["categories"] as const;
/** Every account's transaction list; one account's (searched) list sits under [...key, id, q]. */
export const accountTransactionsQueryKey = ["account-transactions"] as const;
/** The rank ladder, progress, and history. Anything that changes a rank fact invalidates it. */
export const ranksQueryKey = ["ranks"] as const;
/** The plan's steps and dates. Anything that changes a rank fact changes the plan too. */
export const planQueryKey = ["plan"] as const;
/**
 * The household's income sources and the ones its deposits suggest (Settings, Income). It starts with
 * `planQueryKey` on purpose: whatever changes the plan (an account, a new deposit) can change what is
 * suggested, so invalidating the plan reads these again too.
 */
export const incomeSourcesQueryKey = ["plan", "income-sources"] as const;
/**
 * The Reports page: the report and merchant search. Its drill-down lists use their own key so a
 * category change doesn't reload an open list (see features/reports/api.ts).
 */
export const reportsQueryKey = ["reports"] as const;
/**
 * The drill-down lists on Reports and a tag's page. Outside `reportsQueryKey` on purpose: a category
 * change made in an open list refreshes the report behind it but not the list itself, so the changed
 * row, its "Always do this" offer, and keyboard focus stay put.
 */
export const reportDrillQueryKey = ["report-drill"] as const;
/** The household's tags, each with how many of its transactions this person can see. */
export const tagsQueryKey = ["tags"] as const;
/** How the household compares with U.S. peers. Editing About you or the household's group changes it. */
export const peersQueryKey = ["peers"] as const;
/** The person's card layouts (order and hidden cards) for Home and the Reports tabs. */
export const cardLayoutsQueryKey = ["card-layouts"] as const;
