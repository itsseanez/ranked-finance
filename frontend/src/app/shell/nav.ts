import {
  ChartColumn,
  House,
  List,
  Trophy,
  Wallet,
  type LucideIcon,
} from "lucide-react";

export type NavItem = { to: string; label: string; icon: LucideIcon };

/** Main navigation, in the order the sidebar and the phone menu show it. */
export const navItems: NavItem[] = [
  { to: "/", label: "Home", icon: House },
  { to: "/plan", label: "Plan", icon: List },
  { to: "/money", label: "Money", icon: ChartColumn },
  { to: "/accounts", label: "Accounts", icon: Wallet },
  { to: "/ranks", label: "Ranks", icon: Trophy },
];

/** The desktop sidebar's own words. */
export const sidebarText = {
  collapse: "Collapse sidebar",
  expand: "Expand sidebar",
};
