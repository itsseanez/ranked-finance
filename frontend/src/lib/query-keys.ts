/**
 * TanStack Query keys that more than one feature reads or invalidates. Linking a bank changes the
 * account list, and answering an account's question changes the connections' health.
 */
export const accountsQueryKey = ["accounts"] as const;
export const accountHealthQueryKey = ["accounts", "health"] as const;
export const connectionsQueryKey = ["connections"] as const;
/** Net worth and its history. Anything that changes a balance invalidates these. */
export const netWorthQueryKey = ["net-worth"] as const;
