import {
  Banknote,
  Baby,
  Bus,
  Car,
  CircleHelp,
  Coffee,
  CreditCard,
  Droplet,
  Film,
  Fuel,
  Gift,
  GraduationCap,
  HandCoins,
  Heart,
  HeartHandshake,
  Home,
  Landmark,
  Plane,
  Pill,
  Receipt,
  Repeat,
  Shirt,
  ShoppingBag,
  ShoppingCart,
  Shield,
  Smartphone,
  Sparkles,
  Tag,
  Utensils,
  Wifi,
  Wine,
  Wrench,
  Zap,
  PawPrint,
  PiggyBank,
  Dumbbell,
  Stethoscope,
  type LucideIcon,
} from "lucide-react";

export type CategoryLook = {
  Icon: LucideIcon;
  /** Tile color, from the category's group. */
  background: string;
  /** Icon color: white or near-black, whichever contrasts more with the background. */
  foreground: string;
};

const WHITE = "#FFFFFF";
const INK = "#0A0A0A";

function channel(hex: string, start: number): number {
  const value = parseInt(hex.slice(start, start + 2), 16) / 255;
  return value <= 0.03928 ? value / 12.92 : ((value + 0.055) / 1.055) ** 2.4;
}

function luminance(hex: string): number {
  const h = hex.replace("#", "");
  return (
    0.2126 * channel(h, 0) + 0.7152 * channel(h, 2) + 0.0722 * channel(h, 4)
  );
}

/** WCAG contrast ratio between two `#RRGGBB` colors, from 1 to 21. */
export function contrastRatio(a: string, b: string): number {
  const [light, dark] = [luminance(a), luminance(b)].sort((x, y) => y - x);
  return (light + 0.05) / (dark + 0.05);
}

function foregroundFor(background: string): string {
  return contrastRatio(background, WHITE) >= contrastRatio(background, INK)
    ? WHITE
    : INK;
}

/** One color and icon per group; neighbors in the list get clearly different colors. */
const groups: Record<string, { color: string; Icon: LucideIcon }> = {
  income: { color: "#16A34A", Icon: Banknote },
  transfer: { color: "#0E7490", Icon: Repeat },
  housing: { color: "#B45309", Icon: Home },
  utilities: { color: "#CA8A04", Icon: Zap },
  food: { color: "#EA580C", Icon: Utensils },
  transport: { color: "#2563EB", Icon: Car },
  insurance: { color: "#475569", Icon: Shield },
  health: { color: "#DC2626", Icon: Heart },
  debt: { color: "#9F1239", Icon: CreditCard },
  shopping: { color: "#C026D3", Icon: ShoppingBag },
  entertainment: { color: "#7C3AED", Icon: Film },
  travel: { color: "#0284C7", Icon: Plane },
  personal: { color: "#DB2777", Icon: Sparkles },
  family: { color: "#65A30D", Icon: Baby },
  giving: { color: "#E11D48", Icon: HeartHandshake },
  gov: { color: "#1E3A8A", Icon: Landmark },
  services: { color: "#0D9488", Icon: Wrench },
  cash: { color: "#15803D", Icon: HandCoins },
  other: { color: "#6B7280", Icon: Tag },
};

/** Icons for categories that have a clearer picture than their group's. */
const categoryIcons: Record<string, LucideIcon> = {
  "transfer.investment": PiggyBank,
  "transfer.card_payment": CreditCard,
  "income.interest": PiggyBank,
  "housing.maintenance": Wrench,
  "utilities.water": Droplet,
  "utilities.internet": Wifi,
  "utilities.phone": Smartphone,
  "food.groceries": ShoppingCart,
  "food.restaurants": Utensils,
  "food.coffee": Coffee,
  "food.alcohol": Wine,
  "transport.gas": Fuel,
  "transport.transit": Bus,
  "transport.car_maintenance": Wrench,
  "health.medical": Stethoscope,
  "health.pharmacy": Pill,
  "health.fitness": Dumbbell,
  "shopping.clothing": Shirt,
  "shopping.home": Home,
  "family.education": GraduationCap,
  "family.pets": PawPrint,
  "giving.gifts": Gift,
  "gov.taxes": Receipt,
  "cash.atm": Banknote,
};

const NEUTRAL = "#6B7280";

function look(Icon: LucideIcon, background: string): CategoryLook {
  return { Icon, background, foreground: foregroundFor(background) };
}

/**
 * The icon and colors for a category key like `food.groceries`: its own icon when it has one,
 * else its group's, else a neutral tag. Uncategorized is a neutral question mark.
 */
export function categoryLook(
  categoryKey: string | null | undefined,
): CategoryLook {
  if (!categoryKey) return look(Tag, NEUTRAL);
  if (categoryKey === "uncategorized") return look(CircleHelp, NEUTRAL);
  const group = groups[categoryKey.split(".")[0]];
  if (!group) return look(Tag, NEUTRAL);
  return look(categoryIcons[categoryKey] ?? group.Icon, group.color);
}
