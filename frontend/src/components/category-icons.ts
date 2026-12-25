import { picture } from "@/components/pictures";

export type CategoryLook = {
  /** The address of its picture, for IconTile. */
  picture: string;
  /** The group's plain color, for charts, which can't draw a picture. */
  color: string;
};

/** One color and picture per group; neighbors in the list get clearly different colors. */
const groups: Record<string, CategoryLook> = {
  income: { color: "#16A34A", picture: picture("dollar-banknote") },
  transfer: { color: "#0E7490", picture: picture("bank") },
  housing: { color: "#B45309", picture: picture("house") },
  utilities: { color: "#CA8A04", picture: picture("light-bulb") },
  food: { color: "#EA580C", picture: picture("fork-and-knife-with-plate") },
  transport: { color: "#2563EB", picture: picture("automobile") },
  insurance: { color: "#475569", picture: picture("shield") },
  health: { color: "#DC2626", picture: picture("red-heart") },
  debt: { color: "#9F1239", picture: picture("credit-card") },
  shopping: { color: "#C026D3", picture: picture("shopping-bags") },
  entertainment: { color: "#7C3AED", picture: picture("clapper-board") },
  travel: { color: "#0284C7", picture: picture("luggage") },
  personal: { color: "#DB2777", picture: picture("lotion-bottle") },
  family: { color: "#65A30D", picture: picture("teddy-bear") },
  giving: { color: "#E11D48", picture: picture("wrapped-gift") },
  gov: { color: "#1E3A8A", picture: picture("classical-building") },
  services: { color: "#0D9488", picture: picture("toolbox") },
  cash: { color: "#15803D", picture: picture("money-with-wings") },
  other: { color: "#6B7280", picture: picture("label") },
};

/** Pictures for categories that have a clearer one than their group's. */
const categoryPictures: Record<string, string> = {
  "income.interest": picture("coin"),
  "income.dividends": picture("chart-increasing"),
  "transfer.card_payment": picture("credit-card"),
  "transfer.investment": picture("chart-increasing"),
  "transfer.payment_received": picture("money-bag"),
  "transfer.loan_received": picture("money-bag"),
  "housing.rent": picture("key"),
  "housing.hoa": picture("houses"),
  "housing.maintenance": picture("hammer-and-wrench"),
  "housing.property_tax": picture("receipt"),
  "utilities.electric_gas": picture("high-voltage"),
  "utilities.water": picture("droplet"),
  "utilities.internet": picture("globe-with-meridians"),
  "utilities.phone": picture("mobile-phone"),
  "food.groceries": picture("red-apple"),
  "food.coffee": picture("hot-beverage"),
  "food.alcohol": picture("wine-glass"),
  "transport.gas": picture("fuel-pump"),
  "transport.parking_tolls": picture("ticket"),
  "transport.transit": picture("bus"),
  "transport.rideshare": picture("taxi"),
  "transport.car_maintenance": picture("wrench"),
  "insurance.home": picture("umbrella"),
  "health.medical": picture("stethoscope"),
  "health.pharmacy": picture("pill"),
  "health.dental_vision": picture("tooth"),
  "health.fitness": picture("running-shoe"),
  "debt.student_loan": picture("books"),
  "debt.interest_fees": picture("receipt"),
  "shopping.clothing": picture("t-shirt"),
  "shopping.electronics": picture("laptop"),
  "shopping.home": picture("couch-and-lamp"),
  "entertainment.subscriptions": picture("television"),
  "entertainment.events": picture("admission-tickets"),
  "entertainment.hobbies": picture("video-game"),
  "travel.flights": picture("airplane"),
  "travel.lodging": picture("hotel"),
  "family.childcare": picture("baby-bottle"),
  "family.education": picture("books"),
  "family.pets": picture("dog-face"),
  "giving.donations": picture("heart-with-ribbon"),
  "gov.taxes": picture("receipt"),
  "gov.fees": picture("scroll"),
  "cash.atm": picture("dollar-banknote"),
};

const NEUTRAL = "#6B7280";
const generic: CategoryLook = { picture: picture("label"), color: NEUTRAL };
const uncategorized: CategoryLook = {
  picture: picture("red-question-mark"),
  color: NEUTRAL,
};

/**
 * The picture and color for a category key like `food.groceries`: its own picture when it has one,
 * else its group's, else a neutral label. Uncategorized is a question mark.
 */
export function categoryLook(
  categoryKey: string | null | undefined,
): CategoryLook {
  if (!categoryKey) return generic;
  if (categoryKey === "uncategorized") return uncategorized;
  const group = groups[categoryKey.split(".")[0]];
  if (!group) return generic;
  return {
    picture: categoryPictures[categoryKey] ?? group.picture,
    color: group.color,
  };
}
