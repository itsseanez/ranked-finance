import {
  Banknote,
  CalendarClock,
  Car,
  CreditCard,
  GraduationCap,
  Home,
  Landmark,
  Percent,
  PiggyBank,
  Receipt,
  Scale,
  ShoppingBag,
  TrendingUp,
  Wallet,
} from "lucide-react";
import { categoryLook } from "@/components/category-icons";
import type { ItemLook } from "@/features/reports/PeerVisuals";

/**
 * Colors and icons for the Debt and Assets rows, shared with their donut slices so the
 * legend and the rows match. Four hues checked together for color-blind and dark-mode separation
 * (amber, blue, rose, green, in this order around the donut, so the two warm ones never touch),
 * with gray for "other".
 */
const AMBER = "#B45309";
const BLUE = "#2563EB";
const ROSE = "#E11D48";
const GREEN = "#65A30D";
const GRAY = "#6B7280";
const WHITE = "#FFFFFF";

const look = (Icon: ItemLook["Icon"], background: string): ItemLook => ({
  Icon,
  background,
  foreground: WHITE,
});

/** Debt types in donut order: mortgage, car loans, credit cards, student loans, other. */
export const debtOrder = ["mortgage", "auto", "card", "student", "other"];
export const debtLooks: Record<string, ItemLook> = {
  mortgage: look(Home, AMBER),
  auto: look(Car, BLUE),
  card: look(CreditCard, ROSE),
  student: look(GraduationCap, GREEN),
  other: look(Receipt, GRAY),
};

/** Savings in donut order: home equity, investments, retirement, cash. */
export const assetOrder = ["home_equity", "investments", "retirement", "cash"];
export const assetLooks: Record<string, ItemLook> = {
  home_equity: look(Home, AMBER),
  investments: look(TrendingUp, BLUE),
  retirement: look(PiggyBank, ROSE),
  cash: look(Banknote, GREEN),
};
export const homeLook = look(Landmark, GRAY);

/** The app category each spending comparison group mostly covers, for its icon and color. */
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

/** A spending comparison group's look: its main app category's icon and group color. */
export function spendingLook(item: string | undefined): ItemLook {
  const l = categoryLook(spendingCategory[item ?? ""] ?? null);
  return { Icon: l.Icon, background: l.background, foreground: l.foreground };
}

export const fallbackLook = look(Banknote, GRAY);

const VIOLET = "#5B3FD6";

/** How you compare's rows that aren't one debt or asset type: an icon that says what they measure. */
const compareLooks: Record<string, ItemLook> = {
  netWorth: look(Scale, VIOLET),
  income: look(Wallet, GREEN),
  spending: look(ShoppingBag, AMBER),
  saved: look(PiggyBank, GREEN),
  totalDebt: look(Landmark, ROSE),
  debtToIncome: look(Percent, ROSE),
  payments: look(CalendarClock, ROSE),
};

/** A How you compare row's look, by its key ("netWorth", "asset-cash", …). */
export function compareLook(key: string): ItemLook {
  if (key.startsWith("asset-"))
    return assetLooks[key.slice("asset-".length)] ?? fallbackLook;
  return compareLooks[key] ?? fallbackLook;
}
