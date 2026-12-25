import { categoryLook } from "@/components/category-icons";
import { picture } from "@/components/pictures";
import type { ItemLook } from "@/features/reports/PeerVisuals";

/**
 * Colors and pictures for the Debt and Assets rows, shared with their donut slices so the
 * legend and the rows match. Four hues checked together for color-blind and dark-mode separation
 * (amber, blue, rose, green, in this order around the donut, so the two warm ones never touch),
 * with gray for "other".
 */
const AMBER = "#B45309";
const BLUE = "#2563EB";
const ROSE = "#E11D48";
const GREEN = "#65A30D";
const GRAY = "#6B7280";

const look = (name: string, color: string): ItemLook => ({
  picture: picture(name),
  color,
});

/** Debt types in donut order: mortgage, car loans, credit cards, student loans, other. */
export const debtOrder = ["mortgage", "auto", "card", "student", "other"];
export const debtLooks: Record<string, ItemLook> = {
  mortgage: look("house", AMBER),
  auto: look("automobile", BLUE),
  card: look("credit-card", ROSE),
  student: look("books", GREEN),
  other: look("receipt", GRAY),
};

/** Savings in donut order: home equity, investments, retirement, cash. */
export const assetOrder = ["home_equity", "investments", "retirement", "cash"];
export const assetLooks: Record<string, ItemLook> = {
  home_equity: look("house", AMBER),
  investments: look("chart-increasing", BLUE),
  retirement: look("money-bag", ROSE),
  cash: look("dollar-banknote", GREEN),
};
export const homeLook = look("house", GRAY);

/** The app category each spending comparison group mostly covers, for its picture and color. */
const spendingCategory: Record<string, string> = {
  groceries: "food.groceries",
  eating_out: "food.restaurants",
  alcohol: "food.alcohol",
  rent: "housing.rent",
  utilities: "utilities.electric_gas",
  gas: "transport.gas",
  car_upkeep: "transport.car_maintenance",
  getting_around: "transport.transit",
  car_home_insurance: "insurance.auto",
  health_care: "health.medical",
  clothing: "shopping.clothing",
  home_electronics: "shopping.home",
  entertainment: "entertainment.subscriptions",
  personal_care: "personal.care",
  childcare_education: "family.education",
  pets: "family.pets",
  giving: "giving.gifts",
  lodging: "travel.lodging",
};

/** A spending comparison group's look: its main app category's picture and group color. */
export function spendingLook(item: string | undefined): ItemLook {
  return categoryLook(spendingCategory[item ?? ""] ?? null);
}

export const fallbackLook = look("dollar-banknote", GRAY);

const GOLD = "#B8913F";

/** How you compare's rows that aren't one debt or asset type: a picture that says what they measure. */
const compareLooks: Record<string, ItemLook> = {
  netWorth: look("balance-scale", GOLD),
  income: look("purse", GREEN),
  spending: look("shopping-bags", AMBER),
  saved: look("money-bag", GREEN),
  totalDebt: look("bank", ROSE),
  debtToIncome: look("bar-chart", ROSE),
  payments: look("calendar", ROSE),
};

/** A How you compare row's look, by its key ("netWorth", "asset-cash", …). */
export function compareLook(key: string): ItemLook {
  if (key.startsWith("asset-"))
    return assetLooks[key.slice("asset-".length)] ?? fallbackLook;
  return compareLooks[key] ?? fallbackLook;
}
