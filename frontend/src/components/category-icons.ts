import { picture } from "@/components/pictures";

export type CategoryLook = {
  /** The address of its picture, for IconTile. */
  picture: string;
  /** The group's plain color, for charts, which can't draw a picture. */
  color: string;
};

/**
 * One color and picture per group. The colors are theme tokens with a light and a dark version
 * (styles/theme.css), spelled out because Tailwind keeps only the names it finds in the source.
 */
const groups: Record<string, CategoryLook> = {
  income: {
    color: "var(--color-cat-income)",
    picture: picture("dollar-banknote"),
  },
  transfer: { color: "var(--color-cat-transfer)", picture: picture("bank") },
  housing: { color: "var(--color-cat-housing)", picture: picture("house") },
  utilities: {
    color: "var(--color-cat-utilities)",
    picture: picture("light-bulb"),
  },
  food: {
    color: "var(--color-cat-food)",
    picture: picture("fork-and-knife-with-plate"),
  },
  transport: {
    color: "var(--color-cat-transport)",
    picture: picture("automobile"),
  },
  insurance: {
    color: "var(--color-cat-insurance)",
    picture: picture("shield"),
  },
  health: { color: "var(--color-cat-health)", picture: picture("red-heart") },
  debt: { color: "var(--color-cat-debt)", picture: picture("credit-card") },
  shopping: {
    color: "var(--color-cat-shopping)",
    picture: picture("shopping-bags"),
  },
  entertainment: {
    color: "var(--color-cat-entertainment)",
    picture: picture("clapper-board"),
  },
  travel: { color: "var(--color-cat-travel)", picture: picture("luggage") },
  personal: {
    color: "var(--color-cat-personal)",
    picture: picture("lotion-bottle"),
  },
  family: { color: "var(--color-cat-family)", picture: picture("teddy-bear") },
  giving: {
    color: "var(--color-cat-giving)",
    picture: picture("wrapped-gift"),
  },
  gov: {
    color: "var(--color-cat-gov)",
    picture: picture("classical-building"),
  },
  services: { color: "var(--color-cat-services)", picture: picture("toolbox") },
  cash: {
    color: "var(--color-cat-cash)",
    picture: picture("money-with-wings"),
  },
  other: { color: "var(--color-cat-other)", picture: picture("label") },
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

const NEUTRAL = "var(--color-cat-other)";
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
