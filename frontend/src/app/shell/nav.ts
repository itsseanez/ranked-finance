import {
  ChartColumn,
  ChartPie,
  House,
  List,
  Trophy,
  type LucideIcon,
} from "lucide-react";

export type NavItem = { to: string; label: string; icon: LucideIcon };

/** Main navigation, in the order the rail and the phone menu show it. */
export const navItems: NavItem[] = [
  { to: "/", label: "Home", icon: House },
  { to: "/plan", label: "Plan", icon: List },
  { to: "/reports", label: "Reports", icon: ChartPie },
  { to: "/money", label: "Money", icon: ChartColumn },
  { to: "/ranks", label: "Ranks", icon: Trophy },
];

/** The side panel's own words: its default label, and the edge tab's two labels. */
export const panelText = {
  accounts: "Accounts",
  hide: "Hide accounts",
  show: "Show accounts",
};
