/**
 * Account kinds, in the order the Type menu lists them (values the API accepts), and their labels.
 * Shared because both the accounts and connections features let the owner pick a kind.
 */
export const KINDS = [
  "cash",
  "investment",
  "retirement",
  "hsa",
  "crypto",
  "debt",
] as const;

export const kindLabels: Record<string, string> = {
  cash: "Cash",
  investment: "Investment",
  retirement: "Retirement",
  hsa: "HSA",
  crypto: "Crypto",
  debt: "Debt",
};
