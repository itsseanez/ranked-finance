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
  // Not in KINDS: homes and other assets are added through their own form, not the Type menu.
  property: "Home",
  other_asset: "Other asset",
};

/** Types of debt, in the order the Type of debt menu lists them (values the API accepts). */
export const DEBT_TYPES = [
  "card",
  "mortgage",
  "auto",
  "student",
  "other",
] as const;

export const debtTypeLabels: Record<string, string> = {
  card: "Credit card",
  mortgage: "Mortgage",
  auto: "Auto loan",
  student: "Student loan",
  other: "Other",
};
