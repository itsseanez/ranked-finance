import type { AddAccountKind, AddAccountPreset } from "@/lib/add-account";

/** Every piece of UI text for the add-account pop-up. */
export const text = {
  title: (kind?: AddAccountKind, liability?: AddAccountPreset["liability"]) =>
    liability === "card"
      ? "Add a credit card"
      : liability === "loan"
        ? "Add a loan"
        : kind === "cash"
          ? "Add a cash account"
          : kind === "investment"
            ? "Add an investment"
            : kind === "debt"
              ? "Add a liability"
              : "Add an account",
  carPlaceholder: "Car",
  methodTitle: "How would you like to add it?",
  back: "Back",
  /** The keyboard hints at the bottom of the pop-up; each reads "keys label", e.g. "↑ ↓ to navigate". */
  keys: {
    label: "Keyboard shortcuts",
    hints: [
      { keys: ["↑", "↓"], label: "to navigate" },
      { keys: ["Enter"], label: "to select" },
      { keys: ["Esc"], label: "to close" },
    ],
  },
  chooseTitle: {
    all: "New account",
    asset: "New asset",
    debt: "New debt",
  },
  types: {
    cash: { label: "Cash", description: "Checking and savings accounts." },
    investment: {
      label: "Investment",
      description: "Brokerage, retirement and other investment accounts.",
    },
    property: {
      label: "Property",
      description: "A home or other real estate.",
    },
    vehicle: { label: "Vehicle", description: "A car or other vehicle." },
    otherAsset: {
      label: "Other asset",
      description: "Anything else you own that has a value.",
    },
    card: { label: "Credit card", description: "A card with a balance owed." },
    loan: {
      label: "Loan",
      description: "A mortgage, car, student or other loan.",
    },
  },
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
};
