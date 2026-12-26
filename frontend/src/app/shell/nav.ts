import {
  Bell,
  ChartColumn,
  ChartPie,
  House,
  List,
  Settings,
  Trophy,
  type LucideIcon,
} from "lucide-react";
import { shellText } from "@/app/shell/text";

export type NavItem = { to: string; label: string; icon: LucideIcon };

/** Main navigation, in the order the rail and the phone menu show it. */
export const navItems: NavItem[] = [
  { to: "/", label: "Home", icon: House },
  { to: "/plan", label: "Plan", icon: List },
  { to: "/reports", label: "Reports", icon: ChartPie },
  { to: "/money", label: "Money", icon: ChartColumn },
  { to: "/ranks", label: "Ranks", icon: Trophy },
];

/** Kept apart from the pages: at the rail's foot above your profile, and under them in the phone menu. */
export const NOTIFICATIONS_PATH = "/notifications";
export const footItems: NavItem[] = [
  { to: NOTIFICATIONS_PATH, label: shellText.notifications, icon: Bell },
  { to: "/settings", label: shellText.settings, icon: Settings },
];

/** The side panel's own words: its default label, and the edge tab's two labels. */
export const panelText = {
  accounts: "Accounts",
  hide: "Hide accounts",
  show: "Show accounts",
};
