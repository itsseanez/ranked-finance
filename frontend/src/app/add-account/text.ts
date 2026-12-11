import type { AddAccountKind } from "@/lib/add-account";

/** Every piece of UI text for the add-account pop-up. */
export const text = {
  title: (kind?: AddAccountKind) =>
    kind === "cash"
      ? "Add a cash account"
      : kind === "investment"
        ? "Add an investment"
        : kind === "debt"
          ? "Add a liability"
          : "Add an account",
  plaid: {
    label: "Link with Plaid",
    description:
      "Connect your bank securely. Balances and transactions update on their own.",
  },
  manual: {
    label: "Add manually",
    description:
      "Enter the account and its balance yourself. You update it when it changes.",
  },
  cancel: "Cancel",
};
